package com.remmium

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

internal object PermissionUi {
    fun openSettings(activity: Activity) {
        runCatching {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))
        }.onFailure {
            Toast.makeText(activity, "Open Android Settings > Apps > Remmium > Permissions", Toast.LENGTH_LONG).show()
        }
    }

    fun notificationsEnabled(activity: Activity) =
        activity.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    fun guidance(permission: String) = if (permission == "Notifications")
        "Open App info > Notifications (or Permissions > Notifications) and enable them."
    else "Open App info > Permissions > $permission and allow access."

    fun denied(activity: Activity, permission: String, reason: String, dismissed: () -> Unit = {}): AlertDialog {
        val dialog = BrowserAlert(activity).setTitle("$permission permission needed")
            .setMessage("$reason\n\nTry the action again to request permission. If Android no longer prompts, use the following steps.\n${guidance(permission)}")
            .setNegativeButton("Close", null)
            .setPositiveButton("App info") { _, _ -> openSettings(activity) }.create()
        dialog.setOnDismissListener { dismissed() }
        dialog.show()
        return dialog
    }

    fun notificationsDenied(activity: Activity) = denied(activity, "Notifications",
        "Downloads and update checks can continue. Enable notifications to see progress and update alerts.")
}
