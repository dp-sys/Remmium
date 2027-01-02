package com.remmium

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest

/** Small, local favicon cache populated only by normal WebView icon callbacks. */
object ShortcutIcons {
    private const val limit = 64
    private val memory = LruCache<String, Bitmap>(limit)
    private val writes = CoroutineScope(Dispatchers.IO.limitedParallelism(1))

    private fun key(url: String): String? = AdBlocker.host(url).takeIf { it.isNotBlank() }?.let { host ->
        MessageDigest.getInstance("SHA-256").digest(host.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun directory(context: Context) = File(ProfileStorage.directory(context, context.cacheDir), "shortcut-icons")

    fun get(context: Context, url: String): Bitmap? {
        val key = key(url) ?: return null
        return memory.get(key) ?: runCatching { BitmapFactory.decodeFile(File(directory(context), "$key.png").path) }.getOrNull()?.also { memory.put(key, it) }
    }

    fun remember(context: Context, url: String, icon: Bitmap) {
        val key = key(url) ?: return
        val bitmap = Bitmap.createScaledBitmap(icon, 64, 64, true).copy(Bitmap.Config.ARGB_8888, false) ?: return
        memory.put(key, bitmap)
        val app = context.applicationContext
        writes.launch {
            runCatching {
                val folder = directory(app).apply { mkdirs() }
                val file = AtomicFile(File(folder, "$key.png"))
                val stream = file.startWrite()
                try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)); file.finishWrite(stream) }
                catch (error: Exception) { file.failWrite(stream); throw error }
                folder.listFiles()?.filter { it.extension == "png" }?.sortedByDescending { it.lastModified() }?.drop(limit)?.forEach { it.delete() }
            }
        }
    }

    fun clear(context: Context) {
        memory.evictAll()
        val app = context.applicationContext
        writes.launch { directory(app).listFiles()?.filter { it.extension == "png" }?.forEach { it.delete() } }
    }
}
