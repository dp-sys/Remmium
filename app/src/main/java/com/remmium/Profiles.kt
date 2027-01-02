package com.remmium

import android.content.Context
import android.os.Build
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import android.util.Base64

internal data class BrowserProfile(val id: String, val name: String, val color: Int, val image: Boolean = false,
    val salt: String = "", val hash: String = "", val failures: Int = 0, val until: Long = 0) {
    val protected get() = hash.isNotEmpty()
}

internal class Profiles(private val context: Context) {
    companion object { private val lock = Any() }
    private val file = android.util.AtomicFile(File(context.filesDir, "profiles.json"))
    private fun <T> access(write: Boolean = false, operation: (JSONObject) -> T): T = synchronized(lock) {
        java.io.RandomAccessFile(File(context.filesDir, "profiles.lock"), "rw").use { handle ->
            handle.channel.lock().use {
                val data = if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists())
                    JSONObject(String(file.readFully(), Charsets.UTF_8)) else JSONObject()
                val result = operation(data)
                if (write) {
                    val output = file.startWrite()
                    try { output.write(data.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(output) }
                    catch (error: Exception) { file.failWrite(output); throw error }
                }
                result
            }
        }
    }
    private fun entries(data: JSONObject): List<BrowserProfile> {
        val array = data.optJSONArray("entries") ?: JSONArray()
        return if (array.length() == 0) listOf(BrowserProfile("main", "Main", 0xff426bc2.toInt())) else
            List(array.length()) { i -> array.getJSONObject(i).let {
                BrowserProfile(it.getString("id"), it.getString("name"), it.getInt("color"), it.optBoolean("image"),
                    it.optString("salt"), it.optString("hash"), it.optInt("failures"), it.optLong("until"))
            } }
    }
    val all get() = access { entries(it) }
    fun canAdd() = Build.VERSION.SDK_INT >= 28 || androidx.webkit.WebViewFeature.isStartupFeatureSupported(context, androidx.webkit.WebViewFeature.STARTUP_FEATURE_SET_DATA_DIRECTORY_SUFFIX)
    val active get() = access { it.optString("active", "main") }
    val default get() = access { it.optString("default", "main") }
    var showStartup: Boolean
        get() = access { it.optBoolean("show", true) }
        set(value) { access(true) { it.put("show", value) } }
    fun activate(id: String) { access(true) { require(entries(it).any { profile -> profile.id == id }); it.put("active", id) } }
    fun setDefault(id: String) { access(true) { require(entries(it).any { profile -> profile.id == id }); it.put("default", id) } }
    fun get(id: String) = all.first { it.id == id }
    fun save(profile: BrowserProfile) { access(true) { replace(it, profile) } }
    private fun replace(data: JSONObject, profile: BrowserProfile) {
        val items = entries(data).toMutableList()
        val index = items.indexOfFirst { it.id == profile.id }
        if (index < 0) items.add(profile) else items[index] = profile
        saveAll(data, items)
    }
    private fun saveAll(data: JSONObject, items: List<BrowserProfile>) {
        data.put("entries", JSONArray(items.map {
            JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("image", it.image)
                .put("salt", it.salt).put("hash", it.hash).put("failures", it.failures).put("until", it.until)
        }))
    }
    fun icon(id: String) = File(context.filesDir, "profile-icons/$id.png")
    fun remove(id: String) {
        require(id != "main" && id != active && id != default)
        val prefix = "p_${id}_"
        val prefs = File(context.applicationInfo.dataDir, "shared_prefs")
        listOf("browser", "incognito_lock", "app_updates").forEach {
            context.deleteSharedPreferences(prefix + it)
            check(!File(prefs, prefix + it + ".xml").exists())
        }
        listOf("library.db", "downloads.db").forEach {
            context.deleteDatabase(prefix + it)
            check(!context.getDatabasePath(prefix + it).exists())
        }
        listOf(context.filesDir, context.cacheDir, context.noBackupFilesDir).forEach { check(File(it, "profile_$id").deleteRecursively()) }
        val root = File(context.applicationInfo.dataDir)
        listOf("app_webview_$id", "app_webview_remmium_private_$id").forEach { check(File(root, it).deleteRecursively()) }
        check(File(context.cacheDir, "shared_images/profile_$id").deleteRecursively())
        check(!icon(id).exists() || icon(id).delete())
        runCatching {
            val keys = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            keys.aliases().toList().filter { it.startsWith("remmium-task-$id-") }.forEach { keys.deleteEntry(it) }
        }
        access(true) { saveAll(it, entries(it).filterNot { profile -> profile.id == id }) }
    }

    fun withPin(profile: BrowserProfile, pin: String): BrowserProfile {
        if (pin.isEmpty()) return profile.copy(salt = "", hash = "", failures = 0, until = 0)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return profile.copy(salt = encode(salt), hash = encode(derive(pin, salt)), failures = 0, until = 0)
    }
    fun verify(id: String, pin: String): Boolean = access(true) { data ->
        val profile = entries(data).first { it.id == id }
        if (!profile.protected) return@access true
        val now = System.currentTimeMillis()
        if (now < profile.until) return@access false
        val ok = MessageDigest.isEqual(derive(pin, Base64.decode(profile.salt, Base64.NO_WRAP)), Base64.decode(profile.hash, Base64.NO_WRAP))
        val failures = if (ok) 0 else profile.failures + 1
        val delay = if (failures < 5) 0L else 30_000L * (1L shl (failures - 5).coerceAtMost(16))
        replace(data, profile.copy(failures = failures, until = if (delay == 0L) 0 else now + delay))
        ok
    }
    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
}

internal object ProfileStorage {
    private var loaded: String? = null
    private var configured = false
    fun id(context: Context): String = synchronized(this) { loaded ?: Profiles(context).active.also { loaded = it } }
    fun name(context: Context, name: String) = id(context).let { if (it == "main") name else "p_${it}_$name" }
    fun directory(context: Context, root: File) = id(context).let { if (it == "main") root else File(root, "profile_$it").apply { mkdirs() } }
    fun configure(context: Context, privateWindow: Boolean) {
        if (configured) return
        val id = id(context)
        val suffix = if (privateWindow) privateSuffix(id) else id.takeUnless { it == "main" }
        if (suffix != null) {
            if (Build.VERSION.SDK_INT >= 28) WebView.setDataDirectorySuffix(suffix)
            else if (androidx.webkit.WebViewFeature.isStartupFeatureSupported(context, androidx.webkit.WebViewFeature.STARTUP_FEATURE_SET_DATA_DIRECTORY_SUFFIX))
                androidx.webkit.ProcessGlobalConfig.apply(androidx.webkit.ProcessGlobalConfig().setDataDirectorySuffix(context, suffix))
            else error("WebView profile isolation unavailable")
        }
        configured = true
    }
    fun privateSuffix(id: String) = if (id == "main") "remmium_private" else "remmium_private_$id"
}
