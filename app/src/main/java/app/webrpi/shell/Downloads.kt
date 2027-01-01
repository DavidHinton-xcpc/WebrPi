package app.webrpi.shell

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import javax.net.ssl.SSLException

/**
 * Downloads rpi-web attachments inside the app.
 *
 * Not Android's DownloadManager: that runs in the system's download provider
 * process, which trusts only the system store. A private self-signed gateway
 * whose CA is installed in the device's system/user trust store would not be
 * trusted there, and the WebView's session cookie would have to be handed to
 * another process. The shell already talks to the node with HttpURLConnection
 * (probe, session watch), which uses this app's trust anchors, so the download
 * does too: same trust, same process, cookie never leaves it.
 *
 * The file is saved under app-private storage and shared out through
 * [DownloadProvider] when the user opens or shares it. Nothing is written to
 * public storage and no storage permission is requested.
 */
class Downloads private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, DIRECTORY)
    private val notifications = DownloadNotifications(appContext)
    private val lock = Any()
    private val items = LinkedHashMap<String, DownloadEntry>()
    private val listeners = LinkedHashSet<() -> Unit>()
    private val queue = ArrayList<String>()
    private val jobs = HashMap<String, Job>()
    private var workers = 0
    private val notifiedAt = HashMap<String, Long>()
    /** Guards index writes: two workers settling at once must not interleave. */
    private val persistLock = Any()

    private class Job {
        @Volatile var cancelled = false
        @Volatile var connection: HttpURLConnection? = null
    }

    private class Failure(val code: String) : Exception(code)

    private class Saved(val bytes: Long, val total: Long, val name: String, val mime: String)

    init {
        directory.mkdirs()
        load()
        notifications.ensureChannel()
    }

    /** Every download, newest first. */
    fun list(): List<DownloadEntry> = synchronized(lock) {
        items.values.sortedByDescending { it.createdAt }
    }

    fun subscribe(listener: () -> Unit): () -> Unit {
        synchronized(lock) { listeners.add(listener) }
        return { synchronized(lock) { listeners.remove(listener) } }
    }

    /**
     * Starts a download of [url], which must lie within [origin]. Returns the
     * new entry, or null when the URL is not the trusted site's.
     */
    fun enqueue(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long,
        origin: String,
    ): DownloadEntry? {
        if (!OriginPolicy.isInternal(url, origin)) return null
        val entry = DownloadEntry(
            id = UUID.randomUUID().toString().replace("-", ""),
            url = url,
            name = DownloadNames.resolve(contentDisposition, url),
            mimeType = mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream",
            totalBytes = contentLength.takeIf { it > 0 } ?: -1L,
            bytes = 0,
            state = DownloadState.QUEUED,
            error = "",
            createdAt = System.currentTimeMillis(),
            disposition = contentDisposition.orEmpty(),
            userAgent = userAgent.orEmpty(),
            origin = origin,
        )
        val dropped = synchronized(lock) {
            val evicted = trimLocked()
            items[entry.id] = entry
            queue.add(entry.id)
            evicted
        }
        dropped.forEach { deleteFiles(it) }
        persist()
        notifyListeners()
        pump()
        return entry
    }

    /** Stops an active download; the part file is discarded. */
    fun cancel(id: String) {
        val job = synchronized(lock) { jobs[id] }
        job?.let {
            it.cancelled = true
            it.connection?.disconnect()
        }
        val changed = synchronized(lock) {
            val entry = items[id] ?: return@synchronized false
            if (!entry.isActive) return@synchronized false
            items[id] = entry.copy(state = DownloadState.CANCELLED, error = "")
            queue.remove(id)
            true
        }
        if (changed) {
            partFile(id).delete()
            notifications.clear(id)
            persist()
            notifyListeners()
        }
        synchronized(lock) { notifiedAt.remove(id) }
    }

    /** Starts a failed, cancelled or interrupted download again. */
    fun retry(id: String) {
        val entry = synchronized(lock) {
            val entry = items[id] ?: return
            if (entry.isActive) return
            // An entry stored before its origin was kept cannot be trusted to
            // reach the site again; retrying would send the cookie nowhere.
            if (entry.origin.isBlank() || !OriginPolicy.isInternal(entry.url, entry.origin)) return
            val next = entry.copy(state = DownloadState.QUEUED, bytes = 0, totalBytes = -1L, error = "")
            items[id] = next
            queue.add(id)
            next
        }
        partFile(id).delete()
        persist()
        notifyListeners()
        pump()
    }

    /** Forgets a download and deletes its file. An active one is cancelled first. */
    fun remove(id: String) {
        cancel(id)
        val removed = synchronized(lock) {
            queue.remove(id)
            items.remove(id)
        }
        deleteFiles(removed ?: return)
        persist()
        notifyListeners()
    }

    /** The finished file, or null when it is not there (any more). */
    fun fileFor(id: String): File? = File(directory, id).takeIf { it.isFile }

    /** The mime type recorded for [id], for the content provider. */
    fun mimeType(id: String): String = synchronized(lock) {
        val entry = items[id] ?: return "application/octet-stream"
        val stored = entry.mimeType.takeIf { it.isNotBlank() }
        // The site answers every attachment as octet-stream; when that is all
        // we have, the name's extension is the better answer.
        if (stored == null || MimeTypes.isOpaque(stored)) MimeTypes.forName(entry.name) else stored
    }

    /** The name recorded for [id], for the content provider's display name. */
    fun displayName(id: String): String? = synchronized(lock) { items[id]?.name }

    /**
     * A read-only content URI for opening or sharing the file.
     *
     * The name is repeated as the URI's last segment: share targets on some
     * devices take the file name from there instead of asking the provider for
     * `DISPLAY_NAME`, and without it the user saw the bare id.
     */
    fun uriFor(id: String): Uri {
        val builder = Uri.Builder()
            .scheme("content")
            .authority(appContext.packageName + PROVIDER_SUFFIX)
            .appendPath("download")
            .appendPath(id)
        displayName(id)?.takeIf { it.isNotBlank() }?.let { builder.appendPath(it) }
        return builder.build()
    }

    // ---- the worker side ----------------------------------------------------

    private fun pump() {
        while (true) {
            val id: String
            synchronized(lock) {
                if (workers >= MAX_PARALLEL) return
                val next = queue.firstOrNull { items[it]?.state == DownloadState.QUEUED } ?: return
                queue.remove(next)
                workers++
                id = next
            }
            Thread({ run(id) }, "rpi-download").apply { isDaemon = true; start() }
        }
    }

    private fun run(id: String) {
        val job = Job()
        // Only a still-queued entry starts: a cancel that landed between the
        // pump picking the id and this thread running must not be undone.
        val entry = synchronized(lock) {
            val entry = items[id]
            if (entry == null || entry.state != DownloadState.QUEUED) null
            else {
                jobs[id] = job
                items[id] = entry.copy(state = DownloadState.RUNNING, bytes = 0, error = "")
                entry
            }
        }
        if (entry == null) {
            finishWorker()
            return
        }
        notifyListeners()
        try {
            val saved = fetch(id, entry, job)
            // A cancel that arrived while the last bytes were being written
            // wins: the file is discarded instead of being announced as done.
            val completed = synchronized(lock) {
                val current = items[id]
                if (current == null || current.state != DownloadState.RUNNING) null
                else {
                    val next = current.copy(
                        state = DownloadState.DONE, bytes = saved.bytes,
                        totalBytes = saved.total, name = saved.name, mimeType = saved.mime,
                    )
                    items[id] = next
                    next
                }
            }
            if (completed == null) {
                deleteFiles(entry)
                settle(id, DownloadState.CANCELLED, "")
            } else {
                persist()
                notifyListeners()
                notifications.finished(completed)
            }
        } catch (failure: Failure) {
            partFile(id).delete()
            if (failure.code == "cancelled") {
                // cancel() already recorded the state; make sure it is there
                // even if the cancel raced ahead of the RUNNING update.
                settle(id, DownloadState.CANCELLED, "")
            } else {
                settle(id, DownloadState.FAILED, failure.code)
            }
        } catch (_: Exception) {
            partFile(id).delete()
            settle(id, DownloadState.FAILED, "network")
        } finally {
            job.connection?.disconnect()
            synchronized(lock) { if (jobs[id] === job) jobs.remove(id) }
            finishWorker()
        }
    }

    private fun finishWorker() {
        synchronized(lock) { workers-- }
        pump()
    }

    /** Records a terminal state unless the user already cancelled it. */
    private fun settle(id: String, state: DownloadState, error: String) {
        val entry = synchronized(lock) {
            val entry = items[id] ?: return
            if (entry.state == DownloadState.CANCELLED && state != DownloadState.CANCELLED) return
            if (state == DownloadState.CANCELLED && entry.state != DownloadState.CANCELLED) return
            val next = entry.copy(state = state, error = error)
            items[id] = next
            notifiedAt.remove(id)
            next
        }
        notifications.clear(id)
        if (state == DownloadState.FAILED) notifications.failed(entry)
        persist()
        notifyListeners()
    }

    private fun fetch(id: String, entry: DownloadEntry, job: Job): Saved {
        var target = entry.url
        var hops = 0
        while (true) {
            // Checked again here, not only at enqueue: a redirect must never
            // carry the session cookie to another origin.
            if (!OriginPolicy.isInternal(target, entry.origin)) throw Failure("origin")
            val connection = try {
                (URL(target).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    setRequestProperty("accept", "*/*")
                    setRequestProperty("x-rpi-web", "1")
                    if (entry.userAgent.isNotBlank()) setRequestProperty("User-Agent", entry.userAgent)
                    CookieManager.getInstance().getCookie(target)?.let { setRequestProperty("cookie", it) }
                }
            } catch (_: Exception) {
                throw Failure("network")
            }
            job.connection = connection
            try {
                val code = try {
                    connection.responseCode
                } catch (_: SSLException) {
                    throw Failure("tls")
                } catch (_: IOException) {
                    throw Failure("network")
                }
                if (code in 300..399) {
                    val location = connection.getHeaderField("location")
                    connection.disconnect()
                    if (location.isNullOrBlank() || ++hops > MAX_REDIRECTS) throw Failure("network")
                    target = try {
                        URL(URL(target), location).toString()
                    } catch (_: Exception) {
                        throw Failure("network")
                    }
                    continue
                }
                if (code == 401 || code == 403) throw Failure("auth")
                if (code !in 200..299) throw Failure("http:$code")
                val headerTotal = connection.contentLengthLong
                val total = if (headerTotal > 0) headerTotal else entry.totalBytes
                // The response is authoritative for the name; the WebView's
                // Content-Disposition is the fallback when it sends none.
                val disposition = connection.getHeaderField("content-disposition")?.takeIf { it.isNotBlank() }
                    ?: entry.disposition.takeIf { it.isNotBlank() }
                val name = DownloadNames.resolve(disposition, target)
                // The site answers every attachment as octet-stream so the page
                // cannot render it; the name's extension has to speak instead.
                val mime = MimeTypes.resolve(name, connection.contentType)
                update(id, persistNow = false) { it.copy(name = name, mimeType = mime, totalBytes = total) }
                directory.mkdirs()
                val part = partFile(id)
                val copied = copy(id, connection, part, total, job)
                val file = File(directory, id)
                if (file.exists()) file.delete()
                if (!part.renameTo(file)) {
                    part.delete()
                    throw Failure("storage")
                }
                reportProgress(id, copied, if (total > 0) total else copied)
                return Saved(copied, if (total > 0) total else copied, name, mime)
            } finally {
                job.connection = null
                connection.disconnect()
            }
        }
    }

    private fun copy(id: String, connection: HttpURLConnection, part: File, total: Long, job: Job): Long {
        val input = try {
            connection.inputStream
        } catch (_: SSLException) {
            throw Failure("tls")
        } catch (_: IOException) {
            throw Failure("network")
        }
        input.use { stream ->
            val output = try {
                FileOutputStream(part)
            } catch (_: IOException) {
                throw Failure("storage")
            }
            output.use { out ->
                val buffer = ByteArray(BUFFER_BYTES)
                var copied = 0L
                var lastReport = 0L
                while (true) {
                    if (job.cancelled) throw Failure("cancelled")
                    val read = try {
                        stream.read(buffer)
                    } catch (_: SSLException) {
                        throw Failure("tls")
                    } catch (_: IOException) {
                        throw Failure("network")
                    }
                    if (read < 0) break
                    try {
                        out.write(buffer, 0, read)
                    } catch (_: IOException) {
                        throw Failure("storage")
                    }
                    copied += read
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= PROGRESS_MS) {
                        lastReport = now
                        reportProgress(id, copied, total)
                    }
                }
                try {
                    out.flush()
                } catch (_: IOException) {
                    throw Failure("storage")
                }
                return copied
            }
        }
    }

    private fun reportProgress(id: String, bytes: Long, total: Long) {
        val snapshot: DownloadEntry
        val watchers: List<() -> Unit>
        synchronized(lock) {
            val entry = items[id] ?: return
            if (!entry.isActive) return
            val next = entry.copy(bytes = bytes, totalBytes = if (total > 0) total else entry.totalBytes)
            items[id] = next
            snapshot = next
            watchers = listeners.toList()
        }
        val now = System.currentTimeMillis()
        val last = synchronized(lock) { notifiedAt[id] ?: 0L }
        if (now - last >= NOTIFY_MS) {
            synchronized(lock) { notifiedAt[id] = now }
            notifications.progress(snapshot)
        }
        watchers.forEach { it() }
    }

    private fun update(id: String, persistNow: Boolean, change: (DownloadEntry) -> DownloadEntry) {
        val changed = synchronized(lock) {
            val entry = items[id] ?: return@synchronized false
            items[id] = change(entry)
            true
        }
        if (!changed) return
        if (persistNow) persist()
        notifyListeners()
    }

    private fun notifyListeners() {
        val watchers = synchronized(lock) { listeners.toList() }
        watchers.forEach { it() }
    }

    // ---- persistence --------------------------------------------------------

    private fun load() {
        val file = File(directory, INDEX)
        val text = try {
            if (file.isFile) file.readText() else ""
        } catch (_: IOException) {
            ""
        }
        val stored = DownloadStore.decode(text)
        // A download that was running when the process went away did not
        // finish; it is reported as interrupted instead of pretending.
        val recovered = stored.map { entry ->
            if (entry.isActive) entry.copy(state = DownloadState.FAILED, error = "interrupted", bytes = 0L) else entry
        }
        synchronized(lock) {
            recovered.forEach { items[it.id] = it }
        }
        // Part files belong to downloads that will never resume.
        directory.listFiles()?.forEach { if (it.name.endsWith(PART_SUFFIX)) it.delete() }
        if (recovered != stored) persist()
    }

    private fun persist() {
        synchronized(persistLock) {
            val snapshot = synchronized(lock) { items.values.toList() }
            try {
                directory.mkdirs()
                val temp = File(directory, "$INDEX.tmp")
                temp.writeText(DownloadStore.encode(snapshot))
                val target = File(directory, INDEX)
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) temp.delete()
            } catch (_: IOException) {
                // The list is a convenience; a failed write must not fail a download.
            }
        }
    }

    /** Drops the oldest finished entries to keep the list bounded. */
    private fun trimLocked(): List<DownloadEntry> {
        if (items.size < MAX_ENTRIES) return emptyList()
        val evicted = items.values
            .filter { !it.isActive }
            .sortedBy { it.createdAt }
            .take(items.size - MAX_ENTRIES + 1)
        evicted.forEach { items.remove(it.id) }
        return evicted
    }

    private fun deleteFiles(entry: DownloadEntry) {
        File(directory, entry.id).delete()
        partFile(entry.id).delete()
        synchronized(lock) { notifiedAt.remove(entry.id) }
        // An evicted entry can still carry a settled notification with open /
        // share actions bound to this now-deleted private file.
        notifications.clear(entry.id)
    }

    private fun partFile(id: String) = File(directory, id + PART_SUFFIX)

    companion object {
        /** The directory under the app's private files. */
        const val DIRECTORY = "downloads"
        const val PROVIDER_SUFFIX = ".downloads"

        private const val INDEX = "index.json"
        private const val PART_SUFFIX = ".part"
        private const val MAX_ENTRIES = 50
        private const val MAX_PARALLEL = 2
        private const val MAX_REDIRECTS = 3
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val BUFFER_BYTES = 64 * 1024
        /** How often the list is told about progress. */
        private const val PROGRESS_MS = 150L
        /** How often the progress notification is re-posted. */
        private const val NOTIFY_MS = 1_000L

        @Volatile private var shared: Downloads? = null

        /** One instance per process: a download must survive the activity. */
        fun of(context: Context): Downloads = shared ?: synchronized(this) {
            shared ?: Downloads(context.applicationContext).also { shared = it }
        }
    }
}
