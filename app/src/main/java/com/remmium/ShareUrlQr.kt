package com.remmium

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

fun MainActivity.shareUrlQr() {
    val url = current.url
    if (url.isBlank() || url == "about:blank") return
    val matrix = runCatching { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 640, 640, mapOf(EncodeHintType.MARGIN to 4, EncodeHintType.CHARACTER_SET to "UTF-8")) }.getOrElse {
        notice("URL is too long for a QR code"); return
    }
    val pixels = IntArray(matrix.width * matrix.height) { i -> if (matrix.get(i % matrix.width, i / matrix.width)) Color.BLACK else Color.WHITE }
    val bitmap = Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(12, 12, 12, 12) }
    val edge = minOf(resources.displayMetrics.widthPixels - (64 * dp).toInt(), (350 * dp).toInt()).coerceAtLeast(1)
    panel.addView(ImageView(this).apply { setImageBitmap(bitmap); setBackgroundColor(Color.WHITE); scaleType = ImageView.ScaleType.FIT_CENTER; contentDescription = "QR code for current URL" }, LinearLayout.LayoutParams(edge, edge))
    panel.addView(TextView(this).apply { text = url; setTextIsSelectable(true); gravity = Gravity.CENTER; setPadding(8, 12, 8, 8) })
    AlertDialog.Builder(this).setTitle("Share url qr").setView(ScrollView(this).apply { addView(panel) }).setPositiveButton("Close", null).show()
}
