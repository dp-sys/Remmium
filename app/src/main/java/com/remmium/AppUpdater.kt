package com.remmium

import android.Manifest
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.*
import okhttp3.Call
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

internal enum class UpdateFrequency(val key: String, val label: String) {
    DAILY("daily", "Daily"),
    WEEKLY("weekly", "Once a week"),
    MONTHLY("monthly", "Once a month");

    fun due(lastCheck: Long, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
        if (this == DAILY || lastCheck <= 0) return true
        val last = Instant.ofEpochMilli(lastCheck).atZone(now.zone)
        val next = when (this) {
            DAILY -> last
            WEEKLY -> last.plusWeeks(1)
            MONTHLY -> last.plusMonths(1)
        }
        return last > now || now >= next
    }

    companion object {
        const val KEY = "appUpdateFrequency"
        fun from(key: String) = entries.firstOrNull { it.key == key } ?: DAILY
    }
}

internal class AppUpdater(private val activity: MainActivity) {
    private val prefs = activity.getSharedPreferences(ProfileStorage.name(activity, "app_updates"), Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var checkCall: Call? = null
    private var checkJob: Job? = null
    private var downloadCall: Call? = null
    private var popup: AlertDialog? = null
    private var pendingAnnouncement: AppRelease? = null
    private var openRequested = false
    private var waitingForStorage: AppRelease? = null
    var changed: (() -> Unit)? = null
    val installed: String get() = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
    var available: AppRelease? = runCatching {
        val tag = prefs.getString("latestTag", null) ?: return@runCatching null
        val name = prefs.getString("latestName", null) ?: return@runCatching null
        val url = prefs.getString("latestUrl", null) ?: return@runCatching null
        if (ReleaseClient.compare(tag, installed) > 0) AppRelease(tag, name, url) else null
    }.getOrNull()
        private set
    var status = available?.let { "Version ${it.tag} is available." } ?: "Check for the latest GitHub release."
        private set
    val checking get() = checkCall != null
    val downloading get() = downloadCall != null
    val frequency get() = UpdateFrequency.from(activity.store.text(UpdateFrequency.KEY, UpdateFrequency.DAILY.key))

    fun allowed() = activity.isForeground && !activity.privateWindow && !activity.hasPrivateSelection() &&
        !activity.isFinishing && !activity.isDestroyed

    fun frequency(value: UpdateFrequency) {
        if (activity.privateWindow || activity.hasPrivateSelection()) return
        activity.store.put(UpdateFrequency.KEY, value.key)
    }

    fun resume(appOpened: Boolean = false) {
        if (!allowed()) { suspendChecks(); return }
        if (openRequested) {
            openRequested = false
            UpdateUi(activity).show()
            if (available == null) check()
        }
        waitingForStorage?.let { release ->
            waitingForStorage = null
            if (activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) startDownload(release)
            else PermissionUi.denied(activity, "Storage", "Storage access is required to save the update on this Android version.")
        }
        pendingAnnouncement?.let { announce(it) }
        if (appOpened) {
            if (frequency.due(prefs.getLong("lastCheck", 0))) check()
            else available?.let { announce(it) }
        }
        changed?.invoke()
    }

    fun suspendChecks() {
        checkCall?.cancel()
        checkCall = null
        checkJob?.cancel()
        checkJob = null
        popup?.dismiss()
        popup = null
        if (status == "Checking for update…") status = available?.let { "Version ${it.tag} is available." } ?: "Check for the latest GitHub release."
        changed?.invoke()
    }

    fun requestOpen() {
        openRequested = true
        if (allowed()) resume()
    }

    fun check() {
        if (!allowed() || checking || downloading) return
        val call = ReleaseClient.checkCall()
        checkCall = call
        status = "Checking for update…"
        changed?.invoke()
        val version = installed
        checkJob = scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { ReleaseClient.latest(call, version) } }
            if (checkCall !== call || !allowed()) return@launch
            checkCall = null
            checkJob = null
            prefs.edit().putLong("lastCheck", System.currentTimeMillis()).apply()
            result.onSuccess { release ->
                available = release
                prefs.edit().putString("latestTag", release?.tag).putString("latestName", release?.name)
                    .putString("latestUrl", release?.url).apply()
                status = if (release == null) "You're up to date." else "Version ${release.tag} is available."
                if (release != null) announce(release)
            }.onFailure { status = "Check failed: ${it.message ?: "Network error"}" }
            changed?.invoke()
        }
    }

    private fun announce(release: AppRelease) {
        if (!allowed()) return
        pendingAnnouncement = null
        if (prefs.getString("ignoredDay", "") == LocalDate.now().toString() ||
            prefs.getString("announced", "") == release.tag) return
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!prefs.getBoolean("notificationAsked", false) || activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) &&
            prefs.getString("notificationAskedFor", "") != release.tag) {
            prefs.edit().putBoolean("notificationAsked", true).putString("notificationAskedFor", release.tag).apply()
            pendingAnnouncement = release
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_PERMISSION)
            return
        }
        notify(release)
        val notifications = PermissionUi.notificationsEnabled(activity)
        val builder = BrowserAlert(activity).setTitle("Update available")
            .setMessage("Remmium ${release.tag} is ready to download." + if (notifications) "" else "\n\nNotifications are disabled. ${PermissionUi.guidance("Notifications")}")
            .setNegativeButton("Ignore today") { _, _ ->
                prefs.edit().putString("ignoredDay", LocalDate.now().toString()).remove("announced").apply()
                activity.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            }
            .setPositiveButton("Update") { _, _ -> if (allowed() && changed == null) UpdateUi(activity).show() }
        if (!notifications) builder.setNeutralButton("App info") { _, _ -> PermissionUi.openSettings(activity) }
        val dialog = builder.create()
        popup = dialog
        dialog.setOnDismissListener { if (popup === dialog) popup = null }
        dialog.show()
        prefs.edit().putString("announced", release.tag).apply()
    }

    private fun notify(release: AppRelease) {
        val manager = activity.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        manager.createNotificationChannel(NotificationChannel("app_updates", "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(activity, MainActivity::class.java).setAction(OPEN_UPDATE)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(activity, NOTIFICATION_ID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            manager.notify(NOTIFICATION_ID, Notification.Builder(activity, "app_updates")
                .setSmallIcon(R.drawable.ic_download).setContentTitle("Remmium update available")
                .setContentText("Version ${release.tag} is available.").setContentIntent(pending).setAutoCancel(true).build())
        }
    }

    fun updateNow() {
        val release = available ?: return
        if (!allowed() || checking || downloading) return
        val saved = prefs.getString("savedApk", null)
        if (saved != null && prefs.getString("savedTag", "") == release.tag && exists(saved)) {
            install(saved)
            return
        }
        if (Build.VERSION.SDK_INT <= 28 && activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            waitingForStorage = release
            activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), STORAGE_PERMISSION)
            return
        }
        startDownload(release)
    }

    private fun exists(value: String) = runCatching {
        activity.contentResolver.openInputStream(DownloadStorage.shareUri(activity, value))?.use { true } == true
    }.getOrDefault(false)

    private fun startDownload(release: AppRelease) {
        if (!allowed() || downloading) return
        val call = ReleaseClient.downloadCall(release)
        downloadCall = call
        status = "Downloading update to Downloads…"
        changed?.invoke()
        scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { ReleaseClient.download(activity.applicationContext, release, call) } }
            if (downloadCall !== call) return@launch
            downloadCall = null
            result.onSuccess { value ->
                prefs.edit().putString("savedApk", value).putString("savedTag", release.tag).apply()
                status = "Update saved to Downloads."
                if (allowed()) install(value)
            }.onFailure { status = "Download failed: ${it.message ?: "Network error"}" }
            changed?.invoke()
        }
    }

    private fun install(value: String) {
        if (!allowed()) return
        if (!activity.packageManager.canRequestPackageInstalls()) {
            status = "APK saved to Downloads. Allow installs from Remmium to install it."
            val dialog = BrowserAlert(activity).setTitle("Installation permission required").setMessage(status)
                .setNegativeButton("Later", null)
                .setPositiveButton("Allow installs") { _, _ ->
                    runCatching { activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))) }
                        .onFailure { activity.notice("Open Android settings to allow installs") }
                }.create()
            popup = dialog
            dialog.setOnDismissListener { if (popup === dialog) popup = null }
            dialog.show()
            changed?.invoke()
            return
        }
        runCatching {
            val uri = DownloadStorage.shareUri(activity, value)
            activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { activity.notice("APK saved to Downloads. Open it to install the update.") }
    }

    fun permissionResult(requestCode: Int) {
        if (requestCode == STORAGE_PERMISSION && allowed()) resume()
        if (requestCode == NOTIFICATION_PERMISSION && allowed()) pendingAnnouncement?.let { announce(it) }
    }

    fun close() {
        suspendChecks()
        downloadCall?.cancel()
        downloadCall = null
        changed = null
        scope.cancel()
    }

    companion object {
        const val OPEN_UPDATE = "com.remmium.OPEN_UPDATE"
        private const val NOTIFICATION_ID = 963
        private const val NOTIFICATION_PERMISSION = 964
        private const val STORAGE_PERMISSION = 965
    }
}
