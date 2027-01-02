package com.remmium

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Camera
import android.os.Bundle
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.*
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Suppress("DEPRECATION")
class QrActivity : Activity(), SurfaceHolder.Callback {
    private lateinit var surface: SurfaceView
    private var camera: Camera? = null
    private var ready = false
    private var resolved = false
    private var pausedAt = 0L
    private val busy = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor()

    override fun onCreate(state: Bundle?) {
        setTheme(R.style.AppThemeDark)
        super.onCreate(state)
        if (Profiles(this).get(ProfileStorage.id(this)).protected) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        }
        surface = SurfaceView(this)
        val root = FrameLayout(this).apply { addView(surface, FrameLayout.LayoutParams(-1, -1)) }
        root.addView(Ui.column(this, 16).apply {
            gravity = Gravity.CENTER_HORIZONTAL; background = Ui.rounded(this@QrActivity, 0xdd23272f.toInt(), 18)
            addView(Ui.icon(this@QrActivity, R.drawable.ic_qr, android.graphics.Color.WHITE))
            addView(Ui.text(this@QrActivity, "Point at a QR code. Tap to focus.", 16f, android.graphics.Color.WHITE).apply { gravity = Gravity.CENTER; setPadding(0, dips(8), 0, 0) })
        }, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(dips(12), dips(12), dips(12), 0) })
        val guide = minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels, dips(250)) - dips(32)
        root.addView(android.view.View(this).apply { background = Ui.rounded(this@QrActivity, android.graphics.Color.TRANSPARENT, 24, android.graphics.Color.WHITE); importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO }, FrameLayout.LayoutParams(guide, guide, Gravity.CENTER))
        root.addView(Ui.button(this, "Cancel", android.graphics.Color.WHITE) { finish() }.apply { background = Ui.rounded(this@QrActivity, 0xdd23272f.toInt(), 18) }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dips(12), 0, dips(12), dips(12)) })
        setContentView(root)
        Ui.insets(root)
        surface.setOnClickListener { focusCamera() }
        surface.holder.addCallback(this)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.CAMERA), 941)
    }

    override fun surfaceCreated(holder: SurfaceHolder) { ready = true; startCamera() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { ready = false; stopCamera() }
    override fun onResume() {
        super.onResume()
        if (pausedAt > 0 && android.os.SystemClock.elapsedRealtime() - pausedAt >= 60_000 && Profiles(this).get(ProfileStorage.id(this)).protected) finish()
        else startCamera()
    }
    override fun onPause() { pausedAt = android.os.SystemClock.elapsedRealtime(); stopCamera(); super.onPause() }
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grants)
        if (requestCode != 941) return
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else PermissionUi.denied(this, "Camera", "Camera access is required to scan QR codes.") { finish() }
    }

    private fun startCamera() {
        if (!ready || camera != null || resolved || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        try {
            val id = (0 until Camera.getNumberOfCameras()).firstOrNull { index ->
                val info = Camera.CameraInfo().also { Camera.getCameraInfo(index, it) }
                info.facing == Camera.CameraInfo.CAMERA_FACING_BACK
            } ?: 0
            val info = Camera.CameraInfo().also { Camera.getCameraInfo(id, it) }
            val instance = Camera.open(id)
            camera = instance
            val rotation = when (windowManager.defaultDisplay.rotation) { Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }
            instance.setDisplayOrientation((info.orientation - rotation + 360) % 360)
            val params = instance.parameters
            params.supportedPreviewSizes.minByOrNull { kotlin.math.abs(it.width * it.height - 1280 * 720) }?.let { params.setPreviewSize(it.width, it.height) }
            params.previewFormat = android.graphics.ImageFormat.NV21
            if (Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in params.supportedFocusModes) params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
            instance.parameters = params
            val size = instance.parameters.previewSize
            instance.setPreviewDisplay(surface.holder)
            instance.setPreviewCallback { bytes, _ ->
                if (bytes == null || !busy.compareAndSet(false, true) || resolved) return@setPreviewCallback
                val copy = bytes.copyOf()
                worker.execute {
                    try {
                        val source = PlanarYUVLuminanceSource(copy, size.width, size.height, 0, 0, size.width, size.height, false)
                        val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)) }
                        val result = reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
                        runOnUiThread { if (!resolved && !isFinishing) showResult(result.text) }
                    } catch (_: ReaderException) {} finally { busy.set(false) }
                }
            }
            instance.startPreview()
        } catch (_: Exception) {
            stopCamera()
            Toast.makeText(this, "Camera unavailable", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun stopCamera() {
        camera?.let { runCatching { it.setPreviewCallback(null); it.stopPreview(); it.release() } }
        camera = null
    }

    private fun focusCamera() {
        val active = camera ?: return
        try {
            active.autoFocus { success, _ ->
                if (!success && !resolved && !isFinishing) runOnUiThread {
                    Toast.makeText(this, "Unable to focus camera", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (_: RuntimeException) {
            Toast.makeText(this, "Unable to focus camera", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showResult(text: String) {
        resolved = true
        stopCamera()
        object : AlertDialog.Builder(this) {
            override fun create(): AlertDialog = super.create().also { dialog ->
                if (Profiles(this@QrActivity).get(ProfileStorage.id(this@QrActivity)).protected) dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
            override fun show(): AlertDialog = create().apply { show() }
        }.setTitle("QR result").setMessage(text.take(8000))
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setNeutralButton("Copy") { _, _ ->
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("QR result", text))
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setPositiveButton("Open") { _, _ -> setResult(RESULT_OK, Intent().putExtra("qr", text.take(8192))); finish() }
            .setOnCancelListener { finish() }.show()
    }
}
