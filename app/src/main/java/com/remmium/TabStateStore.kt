package com.remmium

import android.content.Context
import android.os.Bundle
import android.os.Parcel
import android.util.AtomicFile
import android.webkit.WebBackForwardList
import java.io.File

internal class TabStateStore(context: Context) {
    private val directory = File(ProfileStorage.directory(context, context.noBackupFilesDir), "tab-states")
    private fun file(id: String) = AtomicFile(File(directory, id))
    fun exists(id: String): Boolean {
        val target = file(id).baseFile
        return target.exists() || File(target.path + ".bak").exists()
    }

    fun save(tab: BrowserTab) {
        if (tab.privateTab || tab.awaitingReload || !tab.saveStateAllowed) return
        val web = tab.liveWeb ?: return
        runCatching {
            val state = Bundle()
            if ((web.saveState(state)?.size ?: 0) == 0) return
            val parcel = Parcel.obtain()
            val bytes = try { parcel.writeBundle(state); parcel.marshall() } finally { parcel.recycle() }
            directory.mkdirs()
            val target = file(tab.id)
            val output = target.startWrite()
            try {
                output.write(bytes)
                target.finishWrite(output)
            } catch (e: Exception) {
                target.failWrite(output)
                throw e
            }
        }
    }

    fun restore(tab: BrowserTab): WebBackForwardList? {
        if (tab.privateTab || !tab.saveStateAllowed) return null
        val web = tab.liveWeb ?: return null
        val target = file(tab.id)
        if (!exists(tab.id)) return null
        val restored = runCatching {
            val bytes = target.readFully()
            val parcel = Parcel.obtain()
            val state = try {
                parcel.unmarshall(bytes, 0, bytes.size)
                parcel.setDataPosition(0)
                parcel.readBundle(javaClass.classLoader)
            } finally { parcel.recycle() }
            state?.let { web.restoreState(it) }?.takeIf { it.currentItem != null }
        }.getOrNull()
        if (restored == null) {
            target.delete()
            web.clearHistory()
        }
        return restored
    }

    fun delete(id: String) = file(id).delete()

    fun clear() { directory.listFiles()?.forEach { if (it.isFile) it.delete() } }
}
