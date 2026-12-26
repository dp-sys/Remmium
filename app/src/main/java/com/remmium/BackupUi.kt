package com.remmium

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

class BackupUi(private val activity: MainActivity) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun export() {
        activity.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_TITLE, "Remmium-backup.json"), 951)
    }
    fun import() {
        activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 952)
    }

    fun result(code: Int, status: Int, data: Intent?) {
        if (code !in listOf(951, 952) || status != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        if (code == 951) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val backup = BackupCodec.encode(activity)
                    activity.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(backup) } ?: error("Cannot open backup file")
                }
            }
            activity.notice(if (result.isSuccess) "Backup saved" else "Backup could not be saved")
        } else scope.launch {
            val backup = withContext(Dispatchers.IO) { runCatching { BackupCodec.decode(read(uri)) } }.getOrNull()
            if (backup == null) { activity.notice("Invalid or unsupported Remmium backup"); return@launch }
            AlertDialog.Builder(activity).setTitle("Restore backup")
                .setMessage("Replace bookmarks, shortcuts, settings, filter lists and blocked elements?\n\n${backup.bookmarks.size} bookmarks · ${backup.shortcuts.size} shortcuts · ${backup.filters.size} filter lists")
                .setNegativeButton("Cancel", null).setPositiveButton("Restore") { _, _ ->
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { BackupCodec.apply(activity, backup) } }
                        if (result.isSuccess) { activity.notice("Backup restored"); activity.persist(); activity.recreate() }
                        else activity.notice("Backup restore failed")
                    }
                }.show()
        }
    }
    private fun read(uri: Uri): String {
        return activity.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(out.size() + count <= 5_000_000) { "Backup too large" }
                out.write(buffer, 0, count)
            }
            out.toString("UTF-8")
        } ?: error("Cannot read backup")
    }
    fun close() { scope.cancel() }
}
