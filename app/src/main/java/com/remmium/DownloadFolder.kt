package com.remmium

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.text.format.Formatter
import java.io.File

class SpaceUnavailable(message: String) : java.io.IOException(message)

object DownloadFolder {
    private const val KEY = "downloadTree"
    private const val REQUEST = 953
    private const val RESERVE = 8_388_608L

    fun tree(context: Context): Uri? = BrowserStore(context).text(KEY).takeIf { it.isNotBlank() }?.let(Uri::parse)
    fun label(context: Context): String = tree(context)?.let { uri ->
        runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfter(':').ifBlank { "Selected folder" } }.getOrDefault("Selected folder")
    } ?: "Downloads"

    fun choose(activity: MainActivity) {
        BrowserAlert(activity).setTitle("Download folder").setMessage("Current folder: ${label(activity)}")
            .setNegativeButton("Cancel", null).setNeutralButton("Use Downloads") { _, _ ->
                activity.store.prefs.edit().remove(KEY).commit(); activity.notice("Download folder: Downloads")
            }.setPositiveButton("Choose folder") { _, _ ->
                activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION), REQUEST)
            }.show()
    }

    fun result(activity: MainActivity, code: Int, status: Int, data: Intent?) {
        if (code != REQUEST || status != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        runCatching {
            require(DocumentsContract.isTreeUri(uri))
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            require(flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
            activity.contentResolver.takePersistableUriPermission(uri, flags)
            check(activity.store.prefs.edit().putString(KEY, uri.toString()).commit())
        }.onSuccess { activity.notice("Download folder: ${label(activity)}") }
            .onFailure { activity.notice("Folder permission unavailable") }
    }

    fun document(tree: Uri): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    fun destination(context: Context): Uri? = tree(context)?.also { uri ->
        if (context.contentResolver.persistedUriPermissions.none { it.uri == uri && it.isWritePermission }) throw SpaceUnavailable("Download folder access lost. Choose a folder and resume.")
    }

    private fun destinationPath(context: Context, tree: Uri?): File? {
        if (tree == null) return Environment.getExternalStorageDirectory()
        if (tree.authority != "com.android.externalstorage.documents") return null
        val id = DocumentsContract.getTreeDocumentId(tree)
        val volume = id.substringBefore(':')
        if (volume.equals("primary", true)) return Environment.getExternalStorageDirectory()
        if (Build.VERSION.SDK_INT >= 30) {
            return context.getSystemService(StorageManager::class.java).storageVolumes.firstOrNull { it.uuid.equals(volume, true) }?.directory
        }
        return context.getExternalFilesDirs(null).filterNotNull().firstOrNull { it.absolutePath.contains("/$volume/", true) }
            ?.let { File(it.absolutePath.substringBefore("/Android/")) }
    }

    private fun available(path: File) = runCatching { StatFs(path.absolutePath).availableBytes }.getOrNull()
    private fun sameVolume(context: Context, first: File, second: File): Boolean {
        val manager = context.getSystemService(StorageManager::class.java)
        return runCatching { manager.getUuidForPath(first) == manager.getUuidForPath(second) }.getOrElse { second == Environment.getExternalStorageDirectory() && Environment.isExternalStorageEmulated() }
    }
    private fun requireSpace(context: Context, where: String, needed: Long, available: Long?) {
        if (available != null && available < needed) throw SpaceUnavailable("Insufficient space in $where. Required ${Formatter.formatFileSize(context, needed)}, available ${Formatter.formatFileSize(context, available)}.")
    }

    fun preflight(context: Context, directory: File, bytes: Long, workingCopies: Int, tree: Uri?, verifiedBytes: Long? = null) {
        val size = bytes.coerceIn(0, Long.MAX_VALUE / 8)
        val existing = verifiedBytes ?: if (workingCopies > 0) directory.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
        val working = (size * workingCopies - existing).coerceAtLeast(0)
        val target = destinationPath(context, tree)
        if (target != null && sameVolume(context, directory, target)) requireSpace(context, "download storage", working + size + RESERVE, available(directory))
        else {
            requireSpace(context, "temporary storage", working + RESERVE, available(directory))
            if (target != null) requireSpace(context, "download folder", size + RESERVE, available(target))
        }
    }

    fun storageFull(error: Throwable): Boolean = generateSequence(error) { it.cause }.any {
        it is SpaceUnavailable || it is android.database.sqlite.SQLiteFullException || it is android.system.ErrnoException && (it.errno == android.system.OsConstants.ENOSPC || it.errno == android.system.OsConstants.EDQUOT) ||
            listOf("no space left", "enospc", "disk full", "quota exceeded", "not enough space", "insufficient free space", "storage full").any { word -> it.message?.contains(word, true) == true }
    }
}
