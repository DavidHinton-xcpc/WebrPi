package app.webrpi.shell

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Hands a finished download to the app the user picks to open or share it.
 *
 * The file stays in the app's private directory; this provider is the only
 * door to it, and it is not exported: the shell grants a one-off read
 * permission on the URI it hands to the chooser or to a viewer. Only an id
 * that exists in the download list is served, and only as a plain file
 * inside that directory.
 */
class DownloadProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun downloads(): Downloads = Downloads.of(requireNotNull(context))

    /**
     * The id from `content://<app>.downloads/download/<id>` or
     * `…/download/<id>/<name>`, or null for any other shape.
     *
     * The trailing name is a hint for share targets that read the file name
     * off the URI; the entry itself is still looked up by the id alone.
     */
    private fun idOf(uri: Uri): String? {
        val segments = uri.pathSegments
        if (segments.size !in 2..3 || segments[0] != SEGMENT) return null
        val id = segments[1]
        return id.takeIf { ID.matches(it) }
    }

    private fun fileOf(uri: Uri): File? {
        val id = idOf(uri) ?: return null
        return downloads().fileFor(id)
    }

    override fun getType(uri: Uri): String {
        val id = idOf(uri) ?: return "application/octet-stream"
        return downloads().mimeType(id)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val id = idOf(uri) ?: return null
        val file = downloads().fileFor(id) ?: return null
        val wanted = projection?.filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }
        // A projection that asks for neither column is answered with none; a
        // MatrixCursor with no columns cannot carry a row.
        val columns = wanted?.toTypedArray() ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns)
        if (columns.isEmpty()) return cursor
        cursor.addRow(columns.map { column ->
            when (column) {
                OpenableColumns.DISPLAY_NAME -> downloads().displayName(id) ?: file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        })
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Downloads are read-only")
        val file = fileOf(uri) ?: throw FileNotFoundException("No such download")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Downloads are read-only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Downloads are read-only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Downloads are read-only")

    companion object {
        private const val SEGMENT = "download"
        private val ID = Regex("[a-f0-9]{32}")
    }
}
