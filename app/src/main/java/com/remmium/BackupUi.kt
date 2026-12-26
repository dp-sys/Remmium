package com.remmium

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

class BackupUi(private val activity: MainActivity) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var exportParts: Set<BackupPart>? = null

    fun export() {
        val parts = BackupPart.entries
        val checked = BooleanArray(parts.size) { parts[it] != BackupPart.HISTORY }
        val dialog = AlertDialog.Builder(activity).setTitle("Export backup")
            .setMultiChoiceItems(parts.map { it.label }.toTypedArray(), checked) { d, index, value ->
                checked[index] = value
                (d as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = checked.any { it }
            }.setNegativeButton("Cancel", null).setPositiveButton("Export") { _, _ ->
                exportParts = parts.filterIndexed { index, _ -> checked[index] }.toSet()
                activity.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE, "Remmium-backup.json"), 951)
            }.create()
        dialog.show()
    }
    fun import() {
        activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 952)
    }

    fun result(code: Int, status: Int, data: Intent?) {
        if (code !in listOf(951, 952) || status != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        if (code == 951) scope.launch {
            val parts = exportParts ?: return@launch
            exportParts = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val backup = BackupCodec.encode(activity, parts)
                    activity.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(backup) } ?: error("Cannot open backup file")
                }
            }
            activity.notice(if (result.isSuccess) "Backup saved" else "Backup could not be saved")
        } else scope.launch {
            val backup = withContext(Dispatchers.IO) { runCatching { BackupCodec.decode(read(uri)) } }.getOrNull()
            if (backup == null) { activity.notice("Invalid or unsupported Remmium backup"); return@launch }
            AlertDialog.Builder(activity).setTitle("Restore backup")
                .setMessage("Restore the following categories?\n\n${backup.parts().joinToString("\n") { it.label }}")
                .setNegativeButton("Cancel", null).setPositiveButton("Restore") { _, _ ->
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { BackupCodec.apply(activity, backup) } }
                        if (result.isSuccess) {
                            Downloads.schedule(); activity.notice("Backup restored"); activity.persist()
                            if (backup.settings != null) activity.recreate()
                            else { activity.updateSuggestions(); activity.libraryUi.renderShortcuts(); activity.tabs.forEach { it.applyCosmetic() } }
                        }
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
                require(out.size() + count <= 50_000_000) { "Backup too large" }
                out.write(buffer, 0, count)
            }
            out.toString("UTF-8")
        } ?: error("Cannot read backup")
    }
    fun close() { scope.cancel() }
}
