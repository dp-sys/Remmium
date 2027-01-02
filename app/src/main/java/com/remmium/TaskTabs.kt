package com.remmium

import android.app.Activity
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Private recovery belongs to an Android task, never to the browser's persistent tab store. */
internal object TaskTabs {
    data class PrivateTabs(val urls: List<String>, val selected: Int, val active: Boolean, val session: PrivateSession.State)

    private fun alias(activity: Activity) = "remmium-task-${ProfileStorage.id(activity).takeUnless { it == "main" }?.plus("-").orEmpty()}${activity.taskId}-${if (activity is PrivateActivity) "private" else "normal"}"
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(activity: Activity, create: Boolean): SecretKey? {
        val name = alias(activity)
        (keys().getKey(name, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun save(activity: Activity, state: Bundle, tabs: PrivateTabs): Boolean = runCatching {
        val session = tabs.session
        val elements = JSONObject().apply { session.elements.forEach { (host, rules) -> put(host, JSONArray(rules)) } }
        val json = JSONObject().apply {
            put("urls", JSONArray(tabs.urls)); put("selected", tabs.selected); put("active", tabs.active)
            put("profile", session.profileName.orEmpty()); put("flags", JSONObject(session.flags))
            put("elements", elements); put("downloads", session.downloadSession)
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(activity, true))
        val encrypted = cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        state.putByteArray("privateTabs", encrypted)
        state.putByteArray("privateTabsIv", cipher.iv)
        true
    }.getOrDefault(false)

    fun restore(activity: Activity, state: Bundle?): PrivateTabs? = runCatching {
        val encrypted = state?.getByteArray("privateTabs") ?: return null
        val iv = state.getByteArray("privateTabsIv") ?: return null
        val secret = key(activity, false) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, iv))
        val json = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        val flags = json.getJSONObject("flags")
        val elements = json.getJSONObject("elements")
        fun strings(array: JSONArray) = List(array.length()) { array.getString(it) }
        PrivateTabs(strings(json.getJSONArray("urls")), json.getInt("selected"), json.getBoolean("active"),
            PrivateSession.State(json.getString("profile").ifBlank { null },
                flags.keys().asSequence().associateWith { flags.getBoolean(it) },
                elements.keys().asSequence().associateWith { strings(elements.getJSONArray(it)) }, json.getString("downloads")))
    }.getOrNull()

    fun clear(activity: Activity) { runCatching { keys().deleteEntry(alias(activity)) } }
}
