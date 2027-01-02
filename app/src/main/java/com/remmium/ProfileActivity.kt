package com.remmium

import android.app.Activity
import android.app.AlertDialog
import android.app.ActivityManager
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Gravity
import android.view.WindowManager
import android.widget.*
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.View
import java.io.File
import java.util.UUID

internal fun Activity.profilePin(id: String, success: () -> Unit, cancel: () -> Unit = {}) {
    val profiles = Profiles(this)
    if (!profiles.get(id).protected) { success(); return }
    val input = Ui.field(this, "4-digit PIN").apply {
        gravity = Gravity.CENTER
        setSingleLine()
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        filters = arrayOf(InputFilter.LengthFilter(4))
        importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    }
    val dialog = AlertDialog.Builder(this).setTitle("PIN for ${profiles.get(id).name}")
        .setView(Ui.fieldPanel(this, input)).setPositiveButton("Unlock", null)
        .setNegativeButton("Cancel") { _, _ -> cancel() }.setOnCancelListener { cancel() }.create()
    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    dialog.show()
    dialog.getButton(-1).setOnClickListener {
        val remaining = profiles.get(id).until - System.currentTimeMillis()
        if (remaining > 0) input.error = "Try again in ${(remaining + 999) / 1000}s"
        else if (input.text.length != 4 || !profiles.verify(id, input.text.toString())) {
            input.text.clear(); input.error = "Incorrect PIN"
        } else { dialog.dismiss(); success() }
    }
}

internal fun Activity.profileIcon(profile: BrowserProfile, size: Int = 48) = ImageView(this).apply {
    layoutParams = LinearLayout.LayoutParams(dips(size), dips(size))
    background = Ui.rounded(this@profileIcon, profile.color, size / 2)
    clipToOutline = true
    scaleType = ImageView.ScaleType.CENTER_CROP
    if (profile.image) setImageBitmap(BitmapFactory.decodeFile(Profiles(this@profileIcon).icon(profile.id).path))
    contentDescription = profile.name
}

internal const val PROFILE_OPEN_RESULT = "com.remmium.PROFILE_OPEN_RESULT"
internal const val PROFILE_UNSUPPORTED = "Your device does not support multi-profile WebView browsing. Update Android System WebView and try again."

class ProfileActivity : Activity() {
    private val profiles by lazy { Profiles(this) }
    private lateinit var panel: LinearLayout
    private var picked: ((Bitmap) -> Unit)? = null
    private var opening = false
    private var openingToken: String? = null
    private var autoOpen = false
    private var handedOff = false
    private var leftForBrowser = false
    private val resultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val token = intent.getStringExtra("token") ?: return
            if (token != openingToken) return
            if (intent.getBooleanExtra("unsupported", false)) profiles.markUnsupported()
            if (!opening) return
            if (intent.getBooleanExtra("success", false)) {
                opening = false
                finish()
            } else {
                failedOpen(intent.getStringExtra("message") ?: PROFILE_UNSUPPORTED)
            }
        }
    }
    private val management get() = intent.getBooleanExtra("manage", false)
    private val switching get() = intent.getBooleanExtra("switch", false)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) {
            setRecentsScreenshotEnabled(false)
            registerReceiver(resultReceiver, IntentFilter(PROFILE_OPEN_RESULT), Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(resultReceiver, IntentFilter(PROFILE_OPEN_RESULT))
        }
        autoOpen = !management && (!switching || intent.getBooleanExtra("external", false)) && !profiles.showStartup
        render()
    }

    override fun onPause() {
        if (opening && handedOff) leftForBrowser = true
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (opening && leftForBrowser) {
            failedOpen("The selected profile could not open. Your device may not support multi-profile WebView browsing.")
        } else if (autoOpen) {
            autoOpen = false
            panel.post { if (!isFinishing && !isDestroyed) choose(profiles.default) }
        }
    }

    @Deprecated("Back navigation during profile transition")
    override fun onBackPressed() {
        if (!opening) super.onBackPressed()
    }

    override fun onDestroy() {
        unregisterReceiver(resultReceiver)
        super.onDestroy()
    }

    private fun failedOpen(message: String) {
        opening = false
        handedOff = false
        leftForBrowser = false
        intent.putExtra("forceRestart", true)
        render()
        secureAlert().setTitle("Profile unavailable").setMessage(message).setPositiveButton("OK", null).show()
    }

    private fun secureAlert() = object : AlertDialog.Builder(this) {
        override fun create(): AlertDialog = super.create().also { it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        override fun show(): AlertDialog = create().apply { show() }
    }

    private fun render() {
        val root = Ui.column(this)
        panel = Ui.column(this, 12)
        if (management) {
            root.addView(Ui.text(this, "Profiles", 24f).apply {
                setPadding(dips(20), dips(12), dips(20), dips(8))
            })
            renderManagement()
        } else {
            panel.gravity = Gravity.CENTER
            panel.addView(Ui.text(this, "Choose profile", 24f).apply {
                gravity = Gravity.CENTER
                setPadding(0, dips(12), 0, dips(20))
            }, LinearLayout.LayoutParams(-1, -2))
            renderChooser()
        }
        root.addView(Ui.scroll(this, panel).apply {
            isFillViewport = !management
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = Ui.column(this, 8).apply { gravity = Gravity.CENTER_HORIZONTAL }
        footer.addView(CheckBox(this).apply {
            text = "Show at startup"; isChecked = profiles.showStartup
            minHeight = dips(48)
            setPadding(dips(8), 0, dips(8), 0)
            setOnCheckedChangeListener { _, checked -> profiles.showStartup = checked }
        }, LinearLayout.LayoutParams(-2, -2))
        if (switching || management) footer.addView(Ui.button(this, "Close") { finish() },
            LinearLayout.LayoutParams(-1, -2))
        root.addView(footer)
        setContentView(root)
        Ui.insets(root)
    }

    private fun renderChooser() {
        (profiles.all.map<BrowserProfile, BrowserProfile?> { it } + listOf(null)).chunked(4).forEach { group ->
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
                weightSum = 4f
            }
            group.forEach { profile ->
                val tile = Ui.column(this).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dips(3), dips(8), dips(3), dips(8))
                    background = Ui.ripple(this@ProfileActivity)
                    val icon = if (profile != null) profileIcon(profile, 56) else FrameLayout(this@ProfileActivity).apply {
                        background = Ui.rounded(this@ProfileActivity, uiColor(R.attr.uiMuted), 28)
                        addView(Ui.icon(this@ProfileActivity, R.drawable.ic_plus, uiColor(R.attr.uiAccent)),
                            FrameLayout.LayoutParams(dips(28), dips(28), Gravity.CENTER))
                    }
                    icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    addView(icon, LinearLayout.LayoutParams(dips(56), dips(56)))
                    addView(Ui.text(this@ProfileActivity, profile?.name ?: "Add", 14f).apply {
                        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        minLines = 2; maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dips(8), 0, 0)
                    }, LinearLayout.LayoutParams(-1, -2))
                    setOnClickListener { if (profile == null) addProfile() else choose(profile.id) }
                }
                row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f))
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun renderManagement() {
        profiles.all.forEach { profile ->
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dips(68)
                setPadding(dips(8), dips(6), dips(8), dips(6))
            }
            row.addView(profileIcon(profile))
            row.addView(Ui.column(this).apply {
                setPadding(dips(12), 0, dips(8), 0)
                addView(Ui.text(this@ProfileActivity, profile.name, 16f).apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
                if (profile.id == profiles.default) addView(Ui.text(this@ProfileActivity, "Default", 12f,
                    uiColor(R.attr.uiSecondary)))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Ui.button(this, "Edit") { editOptions(profile.id) })
            panel.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        panel.addView(Ui.button(this, "Add profile") { addProfile() }, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dips(8)
        })
    }

    private fun addProfile() {
        if (!profiles.canAdd()) {
            secureAlert().setMessage("Your device does not support multi-profile WebView browsing. Update Android System WebView and try again.")
                .setPositiveButton("OK", null).show(); return
        }
        edit(BrowserProfile(UUID.randomUUID().toString(), "", randomColor()), true)
    }

    private fun editOptions(id: String) {
        val profile = profiles.get(id)
        val options = mutableListOf("Edit name and icon", if (profile.protected) "Change PIN" else "Set PIN")
        if (profile.protected) options.add("Remove PIN")
        if (id != profiles.default) options.add("Make default")
        if (id != "main" && id != profiles.default && id != profiles.active) options.add("Remove profile")
        secureAlert().setTitle(profile.name).setItems(options.toTypedArray()) { _, index ->
            when (options[index]) {
                "Edit name and icon" -> edit(profile, false)
                "Change PIN", "Set PIN" -> profilePin(id, { setPin(profiles.get(id), false) { render() } })
                "Remove PIN" -> profilePin(id, { profiles.save(profiles.withPin(profiles.get(id), "")); render() })
                "Make default" -> { profiles.setDefault(id); render() }
                "Remove profile" -> {
                    fun confirm() {
                        secureAlert().setTitle("Remove ${profile.name}?").setMessage("All private app data for this profile will be deleted.")
                            .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ ->
                                runCatching { profiles.remove(id) }.onFailure {
                                    Toast.makeText(this, "Could not remove all profile data. Try again.", Toast.LENGTH_LONG).show()
                                }
                                render()
                            }.show()
                    }
                    val defaultProfile = profiles.get(profiles.default)
                    val gates = listOf(profile, defaultProfile).filter { it.protected }
                    when (gates.size) {
                        0 -> confirm()
                        1 -> profilePin(gates.first().id, { confirm() })
                        else -> secureAlert().setTitle("Authorize removal").setItems(gates.map { "Use ${it.name} PIN" }.toTypedArray()) { _, choice ->
                            profilePin(gates[choice].id, { confirm() })
                        }.show()
                    }
                }
            }
        }.show()
    }

    private fun randomColor() = Color.HSVToColor(floatArrayOf(kotlin.random.Random.nextFloat() * 360, .65f, .85f))

    private fun edit(profile: BrowserProfile, creating: Boolean) {
        var color = profile.color
        var image: Bitmap? = null
        var useImage = profile.image
        val body = Ui.column(this, 16)
        val name = Ui.field(this, "Name").apply { filters = arrayOf(InputFilter.LengthFilter(8)); setText(profile.name); setSingleLine() }
        val preview = profileIcon(profile, 72)
        body.addView(name, LinearLayout.LayoutParams(-1, -2))
        body.addView(preview, LinearLayout.LayoutParams(dips(72), dips(72)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dips(16); bottomMargin = dips(16)
        })
        fun refresh() {
            preview.background = Ui.rounded(this, color, 36)
            if (useImage) preview.setImageBitmap(image ?: BitmapFactory.decodeFile(profiles.icon(profile.id).path))
            else preview.setImageDrawable(null)
        }
        body.addView(Ui.text(this, "Hue", 14f, uiColor(R.attr.uiSecondary)))
        val hue = SeekBar(this).apply {
            max = 359
            minHeight = dips(48)
            val hsv = FloatArray(3); Color.colorToHSV(color, hsv); progress = hsv[0].toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, user: Boolean) {
                    if (user) { color = Color.HSVToColor(floatArrayOf(value.toFloat(), .65f, .85f)); useImage = false; refresh() }
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        body.addView(hue, LinearLayout.LayoutParams(-1, -2))
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        actions.addView(Ui.button(this, "Random") {
            color = randomColor(); useImage = false
            val hsv = FloatArray(3); Color.colorToHSV(color, hsv); hue.progress = hsv[0].toInt()
            refresh()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dips(4) })
        actions.addView(Ui.button(this, "Choose image") {
            picked = { image = it; useImage = true; refresh() }
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 1)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dips(4) })
        body.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dips(8) })
        val dialog = secureAlert().setTitle(if (creating) "Create profile" else "Edit profile")
            .setView(body).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        dialog.show()
        dialog.getButton(-1).setOnClickListener {
            val value = name.text.toString().trim()
            if (value.isEmpty()) { name.error = "Name required"; return@setOnClickListener }
            val updated = (if (creating) profile else profiles.get(profile.id)).copy(name = value, color = color, image = useImage)
            fun saveIcon() {
                if (useImage) image?.let { bitmap ->
                    val file = profiles.icon(profile.id); file.parentFile?.mkdirs()
                    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                } else profiles.icon(profile.id).delete()
            }
            dialog.dismiss()
            if (creating) setPin(updated, true) { saveIcon(); render() }
            else { saveIcon(); profiles.save(updated); render() }
        }
    }

    private fun setPin(profile: BrowserProfile, optional: Boolean, done: () -> Unit) {
        val body = Ui.column(this, 16)
        fun field(hint: String) = Ui.field(this, hint).apply {
            gravity = Gravity.CENTER
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(4))
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            body.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dips(12) })
        }
        val first = field("4-digit PIN")
        val second = field("Repeat PIN")
        val dialog = secureAlert().setTitle("Set PIN for ${profile.name}").setView(body)
            .setPositiveButton("Save", null).setNegativeButton(if (optional) "Skip" else "Cancel") { _, _ ->
                if (optional) { profiles.save(profile); done() }
            }.create()
        dialog.show()
        dialog.getButton(-1).setOnClickListener {
            val pin = first.text.toString()
            if (!pin.matches(Regex("[0-9]{4}")) || pin != second.text.toString()) second.error = "Enter matching 4-digit PINs"
            else { profiles.save(profiles.withPin(profile, pin)); dialog.dismiss(); done() }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val options = BitmapFactory.Options().apply {
                inSampleSize = maxOf(minOf(bounds.outWidth, bounds.outHeight) / 128, maxOf(bounds.outWidth, bounds.outHeight) / 1024, 1)
            }
            val source = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: error("Image unavailable")
            val side = minOf(source.width, source.height)
            picked?.invoke(Bitmap.createScaledBitmap(Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side), 128, 128, true))
        }.onFailure { Toast.makeText(this, "Image unavailable", Toast.LENGTH_SHORT).show() }
    }

    private fun choose(id: String) {
        if (opening) return
        if (id != "main" && !profiles.canAdd()) {
            render()
            secureAlert().setMessage("Your device does not support multi-profile WebView browsing. Update Android System WebView and try again.")
                .setPositiveButton("OK", null).show()
            return
        }
        profilePin(id, { open(id) }, { if (!switching) render() })
    }

    private fun open(id: String) {
        if (opening) return
        opening = true
        val previousId = profiles.active
        val changed = previousId != id
        val restart = changed || intent.getBooleanExtra("forceRestart", false)
        val manager = getSystemService(ActivityManager::class.java)
        fun browserProcesses() = manager.runningAppProcesses.orEmpty()
            .filter { it.processName == packageName || it.processName == "$packageName:private" }
            .map { it.pid }
        val sourcePid = intent.getIntExtra("sourcePid", -1)
        val oldProcesses = if (restart) (browserProcesses() + listOf(sourcePid).filter { it > 0 && it != Process.myPid() }).distinct() else emptyList()
        if (restart) {
            val stopped = runCatching {
                getSystemService(JobScheduler::class.java).cancelAll()
                stopService(Intent(this, TransferService::class.java))
                getSystemService(NotificationManager::class.java).cancelAll()
                profiles.activate(id)
                oldProcesses.forEach { Process.killProcess(it) }
            }
            if (stopped.isFailure) {
                android.util.Log.w("RemmiumProfiles", "Browser restart failed", stopped.exceptionOrNull())
                failedOpen("Could not restart the browser. Try again.")
                return
            }
        }

        val token = UUID.randomUUID().toString()
        openingToken = token
        val target = Intent(this, MainActivity::class.java).setAction(intent.getStringExtra("originalAction"))
            .setData(intent.data).putExtra(android.app.SearchManager.QUERY, intent.getStringExtra(android.app.SearchManager.QUERY))
            .putExtra("profileApproved", true).putExtra("profileId", id).putExtra("profileSwitch", switching || restart)
            .putExtra("profileLaunchToken", token)
            .putExtra("downloads", intent.getBooleanExtra("downloads", false))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                if (restart) Intent.FLAG_ACTIVITY_CLEAR_TASK else Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val handler = Handler(Looper.getMainLooper())
        val deadline = android.os.SystemClock.elapsedRealtime() + 5_000
        fun launchWhenStopped() {
            if (isDestroyed || !opening || openingToken != token) return
            if (oldProcesses.any { it in browserProcesses() }) {
                if (android.os.SystemClock.elapsedRealtime() >= deadline) failedOpen("Could not restart the browser. Try again.")
                else handler.postDelayed({ launchWhenStopped() }, 100)
            } else {
                if (changed) File(applicationInfo.dataDir, "app_webview_${ProfileStorage.privateSuffix(previousId)}").deleteRecursively()
                handedOff = true
                runCatching { startActivity(target) }.onFailure { failedOpen("Could not open the profile. Try again.") }
                handler.postDelayed({
                    if (opening && openingToken == token && !leftForBrowser && !isDestroyed)
                        failedOpen("Could not open the profile. Try again.")
                }, 8_000)
            }
        }
        launchWhenStopped()
    }
}
