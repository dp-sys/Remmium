package com.remmium

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import java.util.WeakHashMap

/** Device-local access control; authentication is performed only by Android. */
internal class IncognitoLock(private val activity: MainActivity) {
    private var unlocked = false
    private var requesting = false
    private var leaving = false
    private val dialogs = WeakHashMap<Dialog, Unit>()
    @Suppress("DEPRECATION")
    private fun prefs() = activity.getSharedPreferences(ProfileStorage.name(activity, "incognito_lock"), Context.MODE_PRIVATE or Context.MODE_MULTI_PROCESS)
    val enabled get() = prefs().getBoolean("enabled", false)
    val locked get() = enabled && !unlocked

    fun track(dialog: Dialog) {
        dialogs[dialog] = Unit
        if (activity.profileProtected() || enabled && activity.hasPrivateSelection()) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    internal fun dismissProfileDialogs() = dialogs.keys.toList().forEach { if (it.isShowing) it.dismiss() }
    private fun dismissPrivateDialogs() = dialogs.keys.toList().forEach { if (it.isShowing) it.cancel() }

    fun selected(privateMode: Boolean) {
        if (!privateMode) unlocked = false
        val protected = privateMode && enabled
        if (protected || activity.profileProtected()) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!protected && !activity.profileProtected())
        if (protected || activity.profileProtected()) dialogs.keys.toList().forEach { it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        activity.binding.root.visibility = if (activity.profileNeedsUnlock() || protected && locked) View.INVISIBLE else View.VISIBLE
        if (protected && locked && activity.isForeground) activity.binding.root.post { requestIfLocked() }
    }

    fun background() {
        leaving = false
        unlocked = false
        if (activity.hasPrivateSelection() && enabled) {
            dismissPrivateDialogs()
            activity.current.liveWeb?.onPause()
            selected(true)
        }
    }

    fun requestIfLocked() {
        if (!activity.isForeground || activity.isFinishing || activity.isDestroyed || requesting || leaving || !activity.hasPrivateSelection() || !locked) return
        dismissPrivateDialogs()
        requesting = true
        activity.startActivityForResult(Intent(activity, IncognitoGateActivity::class.java), UNLOCK)
    }

    fun configure() {
        if (requesting) return
        val enable = !enabled
        if (!activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            activity.notice("Set an Android screen lock first, then return here")
            return
        }
        requesting = true
        activity.startActivityForResult(Intent(activity, IncognitoGateActivity::class.java).putExtra("configure", if (enable) "enable" else "disable"), if (enable) ENABLE else DISABLE)
    }

    fun result(code: Int, result: Int): Boolean {
        if (code !in listOf(UNLOCK, ENABLE, DISABLE)) return false
        requesting = false
        if (result == Activity.RESULT_OK) {
            if (code != UNLOCK && !prefs().edit().putBoolean("enabled", code == ENABLE).commit()) {
                activity.notice("Incognito lock setting could not be saved")
                return true
            }
            unlocked = activity.hasPrivateSelection()
            if (code != UNLOCK) activity.notice(if (code == ENABLE) "Incognito lock enabled" else "Incognito lock disabled")
        } else if (code == UNLOCK) {
            dismissPrivateDialogs()
            if (result == CLOSE_ALL) activity.closeAllIncognito() else {
                leaving = activity.privateWindow
                activity.leaveLockedIncognito()
            }
        }
        selected(activity.hasPrivateSelection())
        return true
    }

    companion object {
        private const val UNLOCK = 960
        private const val ENABLE = 961
        private const val DISABLE = 962
        const val CLOSE_ALL = Activity.RESULT_FIRST_USER
    }
}

/** A real, opaque Activity covers every browser window while private access is locked. */
class IncognitoGateActivity : Activity() {
    private var authenticating = false
    private var cancellation: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = when (BrowserStore(this).text("theme", "system")) {
            "dark" -> true
            "light" -> false
            else -> resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        setTheme(if (dark) R.style.AppThemeDark else R.style.AppTheme)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val configure = intent.getStringExtra("configure")
        val title = when (configure) { "enable" -> "Enable incognito lock"; "disable" -> "Disable incognito lock"; else -> "Incognito locked" }
        val panel = Ui.column(this, 24).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(uiColor(R.attr.uiBackground))
            addView(Ui.empty(this@IncognitoGateActivity, title, R.drawable.ic_lock))
            addView(Ui.button(this@IncognitoGateActivity, if (configure == null) "Unlock" else "Confirm") { authenticate() })
            if (Build.VERSION.SDK_INT >= 30) addView(Ui.button(this@IncognitoGateActivity, "Use screen lock") { authenticate(screenLockOnly = true) })
            addView(Ui.button(this@IncognitoGateActivity, if (configure == null) "Normal tabs" else "Cancel") { finish() })
            if (configure == null) addView(Ui.button(this@IncognitoGateActivity, "Close all incognito tabs", uiColor(R.attr.uiDelete)) { setResult(IncognitoLock.CLOSE_ALL); finish() })
        }
        setContentView(Ui.scroll(this, panel).apply { isFillViewport = true; setBackgroundColor(uiColor(R.attr.uiBackground)); Ui.insets(this) })
        if (savedInstanceState == null) panel.post { authenticate() }
        else authenticating = savedInstanceState.getBoolean("credentialPending")
    }

    @Suppress("DEPRECATION")
    private fun authenticate(screenLockOnly: Boolean = false) {
        if (authenticating || isFinishing) return
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isDeviceSecure) { android.widget.Toast.makeText(this, "Set an Android screen lock first", android.widget.Toast.LENGTH_LONG).show(); return }
        authenticating = true
        if (Build.VERSION.SDK_INT >= 30 && !screenLockOnly) {
            val signal = CancellationSignal().also { cancellation = it }
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            runCatching {
                BiometricPrompt.Builder(this).setTitle("Remmium incognito").setAllowedAuthenticators(authenticators).build()
                    .authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { authenticated() }
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            authenticating = false; cancellation = null
                        }
                    })
            }.onSuccess { return }
        }
        cancellation = null
        val confirm = keyguard.createConfirmDeviceCredentialIntent("Remmium incognito", "Confirm your Android screen lock")
        if (confirm == null) { authenticating = false; return }
        runCatching { startActivityForResult(confirm, 1) }.onFailure { authenticating = false }
    }

    private fun authenticated() { if (!isFinishing) { setResult(RESULT_OK); finish() } }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1) { authenticating = false; if (resultCode == RESULT_OK) authenticated() }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("credentialPending", authenticating && cancellation == null)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() { cancellation?.cancel(); super.onDestroy() }
}

/** Tracks browser dialogs so a backgrounded private page cannot leave one visible over the lock. */
internal class BrowserAlert(private val activity: Activity) : AlertDialog.Builder(activity) {
    override fun create(): AlertDialog = super.create().also { (activity as? MainActivity)?.incognitoLock?.track(it) }
    override fun show(): AlertDialog = create().apply { show() }
}
