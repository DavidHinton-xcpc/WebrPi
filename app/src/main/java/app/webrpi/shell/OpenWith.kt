package app.webrpi.shell

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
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
    /**
     * The intents that open "the file manager" on whatever this device is.
     *
     * Discovered by intent, never by package name: on Android 11+ an app
     * cannot see a package it has not declared under `<queries>`, and the
     * manifest deliberately carries no `<queries>` block (some vendor
     * installers refuse to parse it). Intent queries with a MIME type or a
     * well-known category still see every matching app.
     */
    @Suppress("QueryPermissionsNeeded") // deliberate: see the class comment
    private fun fileManagerIntents(context: Context): List<Intent> {
        val pm = context.packageManager
        val found = ArrayList<Intent>()
        // API 29+: the platform's own "files" category; every file manager
        // that wants to be the system one registers it. Spelled out rather
        // than read from Intent.CATEGORY_APP_FILES, which is a constant the
        // API 26 build would inline fine but lint flags; on a device that
        // predates the category the query simply matches nothing.
        val filesCategory = Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_FILES")
        for (info in pm.queryIntentActivities(filesCategory, PackageManager.MATCH_DEFAULT_ONLY)) {
            found += Intent(filesCategory).setClassName(info.activityInfo.packageName, info.activityInfo.name)
        }
        // The AOSP DocumentsUI root (the "Files" app on Pixel and most
        // vendor images), opened at the Downloads root.
        val documents = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(
                Uri.parse("content://com.android.externalstorage.documents/root/primary"),
                DocumentsContract.Root.MIME_TYPE_ITEM,
            )
        }
        for (info in pm.queryIntentActivities(documents, PackageManager.MATCH_DEFAULT_ONLY)) {
            found += Intent(documents).setClassName(info.activityInfo.packageName, info.activityInfo.name)
        }
        return found.distinctBy { it.component }
    }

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
    @Suppress("QueryPermissionsNeeded") // deliberate: see the class comment
    fun apps(context: Context, uri: Uri, mime: String): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
    }

    /**
     * Saves a copy of [source] under the public Downloads collection so a
     * file manager can show it, and returns the URI the copy was written
     * through. On Android 10+ that is a row in `MediaStore.Downloads`; on
     * older releases it is a file in the shared Downloads directory, which
     * on API 26-28 requires WRITE_EXTERNAL_STORAGE (requested by MainActivity
     * before the export starts).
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
            } catch (error: Throwable) {
                // A runtime exception from ContentResolver must roll back the
                // pending row too, or it stays orphaned in MediaStore.
                try {
                    resolver.delete(inserted, null, null)
                } catch (_: Throwable) {
                    // Keep the original failure as the cause.
                }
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
     * The intents to try, in order, to show [exported] in a file manager:
     * every manager that can view this very file, then every manager that
     * only opens at its root. Only apps discovered as file managers are
     * tried — the mail clients and text viewers that also match the MIME
     * type belong to the app rows, not here. The caller tries each until
     * one starts.
     */
    @Suppress("QueryPermissionsNeeded") // deliberate: see the class comment
    fun showInFileManager(context: Context, exported: Uri, mime: String): List<Intent> {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(exported, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val managers = fileManagerIntents(context)
        val candidates = ArrayList<Intent>()
        for (manager in managers) {
            val component = manager.component ?: continue
            // No resolveActivity() here: it answers null for a package the
            // app cannot see, which is exactly the case on Android 11+.
            // The component came from a query the system did answer, so it
            // is launched as-is and startActivity() reports the failures.
            candidates += Intent(view).setClassName(component.packageName, component.className)
        }
        candidates += managers
        return candidates.distinctBy { it.component }
    }
}
