package app.webrpi.shell

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * "Open with" for a finished download: the shell's own picker instead of the
 * system's.
 *
 * The system chooser lists whatever app registered an `ACTION_VIEW` filter
 * for the file's MIME type. That is the right list for a PDF or a
 * spreadsheet, where the office suites and viewers register the exact type,
 * but it is wrong for everything else: for `text/markdown` or `text/x-python`
 * the apps with a matching filter are mail clients and "anything that can
 * display text" (their filters name the `text` type with a wildcard), while
 * the file manager, which registers concrete archive and document types and
 * not the `text` wildcard, is left out entirely — so the user cannot get at
 * the file from the place that can always show it. The shell's picker keeps
 * two things the system cannot offer on top: the device's file manager, and
 * the file itself in a place every file manager can reach.
 */
object OpenWith {
    /** File managers by package, most specific first. All are launched by their launcher intent. */
    private val FILE_MANAGERS = listOf(
        "com.huawei.hidisk",            // Huawei / HarmonyOS 4.x 文件管理
        "com.hihonor.filemanager",      // Honor 文件管理
        "com.mi.android.globalFileexpl",// Xiaomi 文件管理
        "com.coloros.filemanager",      // OPPO 文件管理
        "com.vivo.filemanager",         // vivo 文件管理
        "com.sec.android.app.myfiles",  // Samsung My Files
        "com.google.android.apps.nbu.files", // Google Files by Google
        "com.android.documentsui",      // AOSP Files
    )

    /** One thing the picker can do with the file. */
    sealed interface Target {
        /** Show the file in the device's file manager, after saving it where that manager can see it. */
        data object FileManager : Target

        /** Hand the private copy to an app the system would have offered. */
        data class App(val info: ResolveInfo) : Target
    }

    /**
     * The rows of the picker, in display order: the file manager first (it is
     * the one target that works for every file), then the apps the system
     * would have listed, in the system's own order.
     *
     * Pure decision over [resolve]: no Android call, so the ordering is
     * unit-tested without a device.
     */
    fun targets(resolve: () -> List<ResolveInfo>): List<Target> =
        listOf(Target.FileManager) + resolve().map(Target::App)

    /** The label the picker shows for a target. */
    fun label(context: Context, target: Target): CharSequence = when (target) {
        Target.FileManager -> Strings[ShellLanguage.current, "open_with_file_manager"]
        is Target.App -> target.info.loadLabel(context.packageManager)
    }

    /**
     * Every activity that can view [uri] typed [mime], the same query the
     * system resolver runs: `MATCH_DEFAULT_ONLY` so disabled and
     * non-exported handlers stay out, which is what the chooser would show.
     */
    fun apps(context: Context, uri: Uri, mime: String): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
    }

    /**
     * The file manager to open, as a launchable intent, or null when the
     * device has none the shell knows. [exclude] drops the system picker
     * when it is the only thing installed, since a bare DocumentsUI on a
     * vendor image is worse than nothing.
     */
    fun fileManagerIntent(context: Context): Intent? {
        val pm = context.packageManager
        for (package_ in FILE_MANAGERS) {
            val intent = pm.getLaunchIntentForPackage(package_) ?: continue
            if (intent.resolveActivity(pm) != null) return intent
        }
        return null
    }

    /**
     * Saves a copy of [source] under the public Downloads collection so a
     * file manager can show it, and returns the URI the copy was written
     * through. On Android 10+ that is a row in `MediaStore.Downloads`; on
     * older releases it is a file in the shared Downloads directory, which
     * needs no permission.
     *
     * A copy the shell made earlier under the same name is replaced instead
     * of joined by "name (1).ext": the row is "show this file", not "keep a
     * copy", and the private original is untouched either way. Only rows this
     * app owns are considered, which is every row it can delete at all.
     */
    fun exportToDownloads(context: Context, source: File, name: String, mime: String): Uri? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            resolver.delete(
                collection,
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                arrayOf(name, "${Environment.DIRECTORY_DOWNLOADS}/"),
            )
            val values = android.content.ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                // A file the shell just wrote is fully written: do not leave it
                // pending in the MediaStore for a scanner that may never come.
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val inserted = resolver.insert(collection, values) ?: return null
            try {
                write(resolver.openOutputStream(inserted) ?: throw IOException("open"), source)
                resolver.update(inserted, android.content.ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (error: IOException) {
                resolver.delete(inserted, null, null)
                throw error
            }
            return inserted
        }
        @Suppress("DEPRECATION")
        val directory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        val target = File(directory, name)
        source.copyTo(target, overwrite = true)
        return Uri.fromFile(target)
    }

    private fun write(output: OutputStream, source: File) {
        output.use { stream -> source.inputStream().use { it.copyTo(stream) } }
    }

    /**
     * The intent that shows the exported copy in the file manager. Vendor
     * managers take a plain view of the exported file (they register for
     * their own content and for any type on external storage URIs); when that
     * fails the launcher intent opens the manager at its root, which is still
     * "in the file manager" for the user.
     */
    fun showInFileManager(context: Context, exported: Uri, mime: String): List<Intent> {
        val pm = context.packageManager
        val candidates = ArrayList<Intent>(2)
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(exported, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        for (package_ in FILE_MANAGERS) {
            if (pm.getLaunchIntentForPackage(package_) == null) continue
            val specific = Intent(view).setPackage(package_)
            if (specific.resolveActivity(pm) != null) candidates += specific
        }
        fileManagerIntent(context)?.let { candidates += it }
        return candidates
    }
}
