package com.remmium

import android.app.*
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

object Downloads {
    const val JOB_ID = 812
    const val NOTIFICATION_ID = 812
    private const val CHANNEL = "transfers"
    private lateinit var context: Context
    lateinit var db: DownloadDb
        private set
    private val active = mutableMapOf<Long, Job>()
    private var queueRunning = false

    @Synchronized fun init(value: Context, recover: Boolean = true) {
        if (::db.isInitialized) return
        context = value.applicationContext
        db = DownloadDb(context)
        if (recover) {
            db.recover()
            cleanupPrivateHistory()
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
    }

    fun enqueue(spec: TransferSpec, refresh: Long? = null): Long {
        val eligible = eligibleRefresh(refresh, spec)
        val id = if (eligible != null) {
            db.replace(eligible, spec); eligible
        } else db.insert(spec)
        schedule()
        return id
    }

    private fun eligibleRefresh(refresh: Long?, spec: TransferSpec): Long? = refresh?.takeIf { id ->
        db.get(id)?.let { it.spec.privateDownload == spec.privateDownload && (!spec.privateDownload || it.spec.privateSession == spec.privateSession) && it.state in listOf("failed", "expired", "paused", "canceled") } == true
    }

    fun inlineImage(name: String, bytes: ByteArray, mime: String, privateTab: Boolean = false, session: String = "") {
        val spec = TransferSpec(name, MediaResource("about:blank", MediaKind.BLOB, size = bytes.size.toLong(), mime = mime), privateDownload = privateTab, privateSession = session)
        val id = db.insert(spec, "receiving")
        val directory = DownloadStorage.folder(context, id)
        try {
            DownloadFolder.preflight(context, directory, bytes.size.toLong(), 1, DownloadFolder.destination(context))
            File(directory, "blob").writeBytes(bytes)
            db.progress(id, bytes.size.toLong(), bytes.size.toLong()); db.state(id, "queued"); schedule()
        } catch (e: Exception) {
            if (DownloadFolder.storageFull(e)) pauseWithNotice(id, if (e is SpaceUnavailable) e.message.orEmpty() else "Storage filled up. Free space and retry.")
            else db.state(id, "failed", "Image could not be saved")
        }
    }

    fun blob(detector: MediaDetector, selection: MediaSelection, refresh: Long? = null, privateTab: Boolean = false, session: String = "") {
        val spec = TransferSpec.from(selection, privateTab).copy(privateSession = session)
        val eligible = eligibleRefresh(refresh, spec)
        val id = if (eligible != null) { db.replace(eligible, spec, "receiving"); eligible } else db.insert(spec, "receiving")
        val token = UUID.randomUUID().toString()
        val file = File(DownloadStorage.folder(context, id), "blob")
        file.delete()
        var total = -1L
        detector.registerBlob(selection.player.frame, token, receiver@ { message ->
            if (db.get(id)?.state != "receiving") return@receiver
            try {
                when (message.optString("type")) {
                    "chunk" -> {
                        val size = message.optLong("total", -1)
                        val offset = message.optLong("offset", -1)
                        val bytes = Base64.decode(message.optString("data"), Base64.DEFAULT)
                        check(size >= 0 && offset == file.length() && bytes.size <= 49152 && offset <= size - bytes.size)
                        if (total < 0) { total = size; DownloadFolder.preflight(context, file.parentFile!!, size, 1, DownloadFolder.destination(context)) }
                        check(total == size)
                        FileOutputStream(file, true).use { it.write(bytes) }
                        db.progress(id, file.length(), total)
                        detector.acknowledge(selection.player.frame, token, offset)
                    }
                    "complete" -> {
                        check(file.isFile && file.length() == total && total == message.optLong("total"))
                        detector.endBlob(token)
                        db.state(id, "queued")
                        schedule()
                    }
                    "blobError" -> error("Blob unavailable")
                }
            } catch (e: Exception) {
                if (DownloadFolder.storageFull(e)) pauseWithNotice(id, if (e is SpaceUnavailable) e.message.orEmpty() else "Storage filled up. Free space and retry.")
                else db.state(id, "failed", "Blob could not be read from source page")
                detector.endBlob(token)
            }
        }) { if (db.get(id)?.state == "receiving") db.state(id, "failed", "Blob source page closed") }
        if (!detector.requestBlob(selection.player, token)) {
            db.state(id, "failed", "Blob source frame unavailable")
            detector.endBlob(token)
        }
    }

    fun schedule() {
        if (DownloadNetwork.offline(context)) pauseOfflineQueue()
        cleanupPrivateHistory()
        if (db.queued().isEmpty()) return
        if (Build.VERSION.SDK_INT >= 34) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB_ID) != null || queueRunning) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, TransferJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setUserInitiated(true)
                .setExtras(android.os.PersistableBundle().apply { putString("profile", ProfileStorage.id(context)) }).build()
            runCatching {
                check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS)
            }.onFailure {
                db.queued().forEach { db.state(it.id, "paused", "Open Downloads and resume while Remmium is visible") }
            }
        } else {
            runCatching { context.startForegroundService(Intent(context, TransferService::class.java).putExtra("profile", ProfileStorage.id(context))) }
                .onFailure { db.queued().forEach { db.state(it.id, "paused", "Open Downloads and resume") } }
        }
    }

    suspend fun work(notify: (Notification) -> Unit) = supervisorScope {
        if (queueRunning) return@supervisorScope
        queueRunning = true
        try {
            while (isActive) {
                active.entries.removeAll { (id, job) ->
                    if (job.isCompleted && db.stateOf(id) in listOf(null, "canceled")) DownloadStorage.folder(context, id).deleteRecursively()
                    job.isCompleted
                }
                cleanupPrivateHistory()
                val limit = BrowserStore(context).prefs.getInt("simultaneous", 3).coerceIn(0, 10)
                val slots = if (limit == 0) Int.MAX_VALUE else limit - active.size
                if (slots > 0) db.queued().filterNot { active.containsKey(it.id) }.take(slots).forEach { record ->
                    if (db.claim(record.id)) active[record.id] = launch(Dispatchers.IO) { Transfers.run(context, db, record) }
                }
                notify(notification())
                if (active.isEmpty() && db.queued().isEmpty()) break
                delay(700)
            }
        } finally {
            interrupt()
            queueRunning = false
        }
    }

    fun interrupt(offline: Boolean = ::context.isInitialized && DownloadNetwork.offline(context)) {
        active.forEach { (id, job) ->
            val record = db.get(id)
            if (record?.state in listOf("running", "stopping")) {
                if (offline && record?.spec?.resource?.kind != MediaKind.BLOB) pauseWithNotice(id, OfflineTransfer().message.orEmpty())
                else db.state(id, "queued")
            }
            job.cancel()
        }
        active.clear()
        if (offline) pauseOfflineQueue()
        cleanupPrivateHistory()
    }
    private fun pauseOfflineQueue() {
        db.queued().filter { it.spec.resource.kind != MediaKind.BLOB }.forEach { pauseWithNotice(it.id, OfflineTransfer().message.orEmpty()) }
    }

    fun pause(id: Long) { db.pauseIfActive(id, "") }
    fun pauseWithNotice(id: Long, reason: String) {
        if (!db.pauseIfActive(id, reason)) return
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(context, reason, android.widget.Toast.LENGTH_LONG).show()
            runCatching {
                val pending = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).putExtra("downloads", true), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val alert = Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_warning).setContentTitle("Download paused")
                    .setStyle(Notification.BigTextStyle().bigText(reason)).setContentText(reason).setAutoCancel(true).setContentIntent(pending).build()
                context.getSystemService(NotificationManager::class.java).notify(10000 + (id % 100000).toInt(), alert)
            }
        }
    }
    fun resume(id: Long) { db.queueIfRetryable(id); schedule() }
    fun stop(id: Long) { if (db.get(id)?.state == "running") db.state(id, "stopping") }
    fun cancel(id: Long) {
        db.state(id, "canceled")
        if (id !in active) DownloadStorage.folder(context, id).deleteRecursively()
    }
    fun remove(record: DownloadRecord) {
        if (record.state in listOf("running", "stopping", "receiving") || record.id in active) return
        record.result.forEach { DownloadStorage.delete(context, it) }
        DownloadStorage.folder(context, record.id).deleteRecursively()
        db.delete(record.id)
    }

    fun endPrivateSession(session: String) {
        if (!::db.isInitialized || session.isBlank()) return
        db.closePrivateSessions(session)
        cleanupPrivateHistory()
    }

    fun endAbandonedPrivateSessions(keep: String?) {
        db.closePrivateSessions(except = keep)
        cleanupPrivateHistory()
    }

    private fun cleanupPrivateHistory() {
        db.all().filter { record -> record.spec.privateDownload && (record.state == "completed" || record.spec.privateSession.isBlank() && record.state in listOf("paused", "failed", "expired", "canceled")) && record.id !in active }
            .forEach { record -> if (db.deletePrivateTerminal(record.id)) DownloadStorage.folder(context, record.id).deleteRecursively() }
    }

    fun notification(): Notification {
        val jobs = db.all().filter { it.state in listOf("running", "stopping", "queued", "receiving") }
        val work = jobs.filter { it.state == "running" || it.state == "stopping" }
        val total = work.sumOf { it.total.coerceAtLeast(0) }
        val done = work.sumOf { it.done.coerceAtLeast(0) }
        val intent = Intent(context, MainActivity::class.java).putExtra("downloads", true)
        val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Remmium downloads").setContentText("${work.size} active · ${jobs.count { it.state == "queued" }} queued")
            .setProgress(100, if (total > 0) (100.0 * done / total).toInt().coerceIn(0, 100) else 0, total <= 0)
            .setContentIntent(pending).setOngoing(true).setOnlyAlertOnce(true).build()
    }
}
