package com.remmium

import android.app.NotificationManager
import android.app.Service
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.*

class TransferJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var task: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        if (params.extras.getString("profile", "main") != ProfileStorage.id(this)) return false
        Downloads.init(this)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            setNotification(params, Downloads.NOTIFICATION_ID, Downloads.notification(), JOB_END_NOTIFICATION_POLICY_REMOVE)
        }
        task = scope.launch {
            Downloads.work { getSystemService(NotificationManager::class.java).notify(Downloads.NOTIFICATION_ID, it) }
            jobFinished(params, false)
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        if (task == null) return false
        Downloads.interrupt(DownloadNetwork.offline(this) || android.os.Build.VERSION.SDK_INT >= 31 && params.stopReason == JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY)
        task?.cancel()
        return Downloads.db.queued().isNotEmpty()
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var task: Job? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getStringExtra("profile") != ProfileStorage.id(this)) { stopSelf(); return START_NOT_STICKY }
        Downloads.init(this)
        startForeground(Downloads.NOTIFICATION_ID, Downloads.notification())
        if (task?.isActive != true) task = scope.launch {
            Downloads.work { getSystemService(NotificationManager::class.java).notify(Downloads.NOTIFICATION_ID, it) }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { if (task != null) Downloads.interrupt(); scope.cancel(); super.onDestroy() }
}
