package com.remmium

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.*

class SitePermissions(private val activity: MainActivity) {
    private val privateDecisions = mutableMapOf<String, String>()
    private var pending: ((Boolean) -> Unit)? = null
    private var requested = emptyList<String>()
    private var upload: ValueCallback<Array<Uri>>? = null
    private var activeRequest: PermissionRequest? = null
    private var dialog: AlertDialog? = null

    private fun decision(tab: BrowserTab, origin: String, kind: String) = if (tab.privateTab) privateDecisions["$origin:$kind"].orEmpty() else activity.store.text("perm:$origin:$kind")
    private fun save(tab: BrowserTab, origin: String, kind: String, value: String) {
        if (tab.privateTab) privateDecisions["$origin:$kind"] = value else activity.store.put("perm:$origin:$kind", value)
    }

    fun media(tab: BrowserTab, request: PermissionRequest) {
        val recognized = request.resources.filter { it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }
        if (recognized.isEmpty() || activity.current !== tab || tab.privateTab && activity.incognitoLock.locked || !request.origin.toString().startsWith("https://")) { request.deny(); return }
        activeRequest?.deny()
        activeRequest = request
        val origin = request.origin.toString()
        val allowed = mutableListOf<String>()
        fun next(index: Int) {
            if (activeRequest !== request) return
            if (index == recognized.size) {
                activeRequest = null
                if (allowed.isEmpty()) request.deny() else request.grant(allowed.toTypedArray())
                return
            }
            val resource = recognized[index]
            val camera = resource == PermissionRequest.RESOURCE_VIDEO_CAPTURE
            val kind = if (camera) "camera" else "microphone"
            val permission = if (camera) Manifest.permission.CAMERA else Manifest.permission.RECORD_AUDIO
            ask(tab, origin, kind, listOf(permission)) { yes ->
                if (yes) allowed.add(resource)
                next(index + 1)
            }
        }
        next(0)
    }

    fun cancel(request: PermissionRequest) {
        if (activeRequest === request) {
            activeRequest = null
            dialog?.dismiss()
            pending = null
        }
    }

    fun location(tab: BrowserTab, origin: String, callback: GeolocationPermissions.Callback) {
        if (activity.current !== tab || tab.privateTab && activity.incognitoLock.locked || !origin.startsWith("https://")) { callback.invoke(origin, false, false); return }
        ask(tab, origin, "location", listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { allowed ->
            callback.invoke(origin, allowed, false)
        }
    }

    private fun ask(tab: BrowserTab, origin: String, kind: String, permissions: List<String>, result: (Boolean) -> Unit) {
        val stored = decision(tab, origin, kind)
        when (stored) {
            "deny" -> result(false)
            "allow" -> runtime(permissions, result)
            else -> {
                dialog?.dismiss()
                dialog = BrowserAlert(activity).setTitle("Site permission")
                    .setMessage("$origin wants to use your $kind.")
                    .setNegativeButton("Block") { _, _ -> save(tab, origin, kind, "deny"); result(false) }
                    .setPositiveButton("Allow") { _, _ -> save(tab, origin, kind, "allow"); runtime(permissions, result) }
                    .setOnCancelListener { result(false) }.show()
            }
        }
    }

    private fun runtime(permissions: List<String>, result: (Boolean) -> Unit) {
        if (permissions.any { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) { result(true); return }
        pending?.invoke(false)
        pending = result
        requested = permissions
        activity.requestPermissions(permissions.toTypedArray(), 930)
    }

    fun permissionResult(code: Int, grants: IntArray) {
        if (code != 930) return
        val callback = pending
        pending = null
        val permissions = requested
        requested = emptyList()
        if (callback == null) return
        if (permissions.any { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
            callback(true)
        } else {
            val kind = when (permissions.firstOrNull()) {
                Manifest.permission.CAMERA -> "Camera"
                Manifest.permission.RECORD_AUDIO -> "Microphone"
                else -> "Location"
            }
            dialog = PermissionUi.denied(activity, kind, "Android permission is required before a website can use your ${kind.lowercase()}.") { callback(false) }
        }
    }

    fun chooser(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        upload?.onReceiveValue(null)
        upload = callback
        val intent = runCatching { params.createIntent() }.getOrElse { Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE) }
        return try { activity.startActivityForResult(intent, 931); true }
        catch (_: Exception) { upload?.onReceiveValue(null); upload = null; false }
    }

    fun activityResult(code: Int, result: Int, data: Intent?) {
        if (code != 931) return
        val uris = WebChromeClient.FileChooserParams.parseResult(result, data)?.filter { it.scheme == "content" }?.toTypedArray()
        upload?.onReceiveValue(uris)
        upload = null
    }

    fun clearPrivate() = privateDecisions.clear()
    fun clearForSite() {
        val host = AdBlocker.host(activity.current.url)
        if (host.isBlank()) return
        val editor = activity.store.prefs.edit()
        activity.store.prefs.all.keys.filter { it.startsWith("perm:") && AdBlocker.host(it.removePrefix("perm:").substringBeforeLast(':')) == host }.forEach { editor.remove(it) }
        editor.apply()
        privateDecisions.keys.removeAll { AdBlocker.host(it.substringBeforeLast(':')) == host }
        activity.notice("Site permission decisions cleared")
    }
}
