package com.remmium

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.*

fun Context.dips(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
fun Context.uiColor(attr: Int): Int = TypedValue().let { value ->
    theme.resolveAttribute(attr, value, true)
    if (value.resourceId != 0) getColor(value.resourceId) else value.data
}

object Ui {
    fun rounded(context: Context, color: Int, radius: Int = 16, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = context.dips(radius).toFloat()
        if (stroke != null) setStroke(context.dips(1), stroke)
    }

    fun ripple(context: Context, color: Int = Color.TRANSPARENT, radius: Int = 14) = RippleDrawable(
        ColorStateList.valueOf(context.uiColor(R.attr.uiAccent) and 0x00ffffff or 0x22000000), rounded(context, color, radius), rounded(context, Color.WHITE, radius))

    fun column(context: Context, padding: Int = 0) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; setPadding(context.dips(padding), context.dips(padding), context.dips(padding), context.dips(padding))
    }

    fun text(context: Context, value: String, size: Float = 16f, color: Int = context.uiColor(R.attr.uiText)) = TextView(context).apply {
        text = value; textSize = size; setTextColor(color)
    }

    fun icon(context: Context, resource: Int, color: Int = context.uiColor(R.attr.uiText)) = ImageView(context).apply {
        setImageResource(resource); setColorFilter(color); scaleType = ImageView.ScaleType.CENTER_INSIDE
        layoutParams = LinearLayout.LayoutParams(context.dips(24), context.dips(24))
    }

    fun iconButton(context: Context, resource: Int, label: String, color: Int = context.uiColor(R.attr.uiText), action: () -> Unit) = ImageButton(context).apply {
        setImageResource(resource); setColorFilter(color); contentDescription = label
        background = ripple(context); scaleType = ImageView.ScaleType.CENTER_INSIDE
        layoutParams = LinearLayout.LayoutParams(context.dips(48), context.dips(48))
        setOnClickListener { action() }
    }

    fun button(context: Context, label: String, color: Int = context.uiColor(R.attr.uiAccent), action: () -> Unit) = Button(context).apply {
        text = label; isAllCaps = false; textSize = 14f; setTextColor(color)
        background = ripple(context); minHeight = context.dips(48); minimumWidth = 0; minWidth = 0
        setPadding(context.dips(12), context.dips(8), context.dips(12), context.dips(8))
        setOnClickListener { action() }
    }

    fun row(context: Context, title: String, subtitle: String? = null, resource: Int = iconFor(title), destructive: Boolean = false, singleLine: Boolean = false, action: () -> Unit): LinearLayout {
        val color = context.uiColor(if (destructive) R.attr.uiDelete else R.attr.uiText)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = context.dips(56)
            setPadding(context.dips(16), context.dips(10), context.dips(16), context.dips(10)); background = ripple(context)
            addView(icon(context, resource, color))
            addView(column(context).apply {
                setPadding(context.dips(16), 0, 0, 0)
                addView(text(context, title, 16f, color).apply {
                    if (singleLine) { setSingleLine(true); ellipsize = android.text.TextUtils.TruncateAt.END }
                })
                if (!subtitle.isNullOrBlank() || singleLine) addView(text(context, subtitle.orEmpty(), 12f, context.uiColor(R.attr.uiSecondary)).apply {
                    if (singleLine) setSingleLine(true) else maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { action() }
        }
    }

    fun section(context: Context, title: String) = text(context, title, 13f, context.uiColor(R.attr.uiAccent)).apply {
        setTypeface(null, Typeface.BOLD); setPadding(context.dips(16), context.dips(20), context.dips(16), context.dips(6))
    }

    fun field(context: Context, hintText: String = "") = EditText(context).apply {
        hint = hintText; minHeight = context.dips(48); textSize = 16f
        background = rounded(context, context.uiColor(R.attr.uiMuted), 16)
        setPadding(context.dips(14), context.dips(10), context.dips(14), context.dips(10))
    }

    fun fieldPanel(context: Context, field: View) = column(context, 16).apply { addView(field) }

    fun empty(context: Context, label: String, resource: Int) = column(context, 28).apply {
        gravity = Gravity.CENTER; addView(icon(context, resource, context.uiColor(R.attr.uiSecondary)), LinearLayout.LayoutParams(context.dips(40), context.dips(40)))
        addView(text(context, label, 15f, context.uiColor(R.attr.uiSecondary)).apply { gravity = Gravity.CENTER; setPadding(0, context.dips(12), 0, 0) })
    }

    fun scroll(context: Context, content: View) = ScrollView(context).apply { isFillViewport = false; addView(content); isVerticalScrollBarEnabled = false }

    fun actionDialog(activity: Activity, title: String, actions: List<Pair<String, () -> Unit>>, cancel: String? = null) {
        val panel = column(activity, 4)
        val builder = BrowserAlert(activity).setTitle(title).setView(scroll(activity, panel))
        if (cancel != null) builder.setNegativeButton(cancel, null)
        val dialog = builder.create()
        actions.forEach { (label, action) -> panel.addView(row(activity, label, destructive = label.startsWith("Delete") || label.startsWith("Remove")) { dialog.dismiss(); action() }) }
        dialog.show()
    }

    fun bottom(activity: Activity, content: View): Dialog = Dialog(activity).apply {
        (activity as? MainActivity)?.incognitoLock?.track(this)
        requestWindowFeature(Window.FEATURE_NO_TITLE); setContentView(content)
        content.background = rounded(activity, activity.uiColor(R.attr.uiSurface), 26)
        content.clipToOutline = true
        window?.setBackgroundDrawableResource(android.R.color.transparent)
        window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.setDimAmount(.32f)
        setCanceledOnTouchOutside(true)
    }

    fun showBottom(dialog: Dialog, animate: Boolean = true) {
        dialog.window?.apply { setGravity(Gravity.BOTTOM); setWindowAnimations(if (animate) R.style.SheetWindowAnimation else 0) }
        dialog.show()
        dialog.window?.apply { setGravity(Gravity.BOTTOM); setLayout(-1, -2); setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
    }

    fun insets(view: View) {
        view.setOnApplyWindowInsetsListener { v, value ->
            if (Build.VERSION.SDK_INT >= 30) {
                val fixed = android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
                val types = fixed or android.view.WindowInsets.Type.ime()
                val safe = value.getInsets(types)
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                // Native padding already reserves these areas. Dispatch zeroes so the WebView
                // can clear its CSS safe-area and keyboard insets on every layout change.
                android.view.WindowInsets.Builder(value).setInsets(types, android.graphics.Insets.NONE)
                    .setInsetsIgnoringVisibility(fixed, android.graphics.Insets.NONE).setDisplayCutout(null).build()
            } else {
                v.setPadding(value.systemWindowInsetLeft, value.systemWindowInsetTop, value.systemWindowInsetRight, value.systemWindowInsetBottom)
                if (Build.VERSION.SDK_INT >= 29) android.view.WindowInsets.Builder(value).setSystemWindowInsets(android.graphics.Insets.NONE)
                    .setStableInsets(android.graphics.Insets.NONE).setDisplayCutout(null).build()
                else value.replaceSystemWindowInsets(0, 0, 0, 0).consumeStableInsets().let { if (Build.VERSION.SDK_INT >= 28) it.consumeDisplayCutout() else it }
            }
        }
        view.requestApplyInsets()
    }

    fun iconFor(label: String): Int = when (label) {
        "Incognito", "Incognito tab", "Open in incognito tab", "New incognito tab" -> R.drawable.ic_incognito
        "Bookmarks" -> R.drawable.ic_bookmark
        "Bookmark page", "Add to start page" -> R.drawable.ic_add_bookmark
        "History", "Reopen closed tab" -> R.drawable.ic_history
        "Add shortcut", "Add", "New folder" -> R.drawable.ic_plus
        "Clear data", "Clear browsing data", "Clear", "Delete", "Remove", "Remove folder", "Close all incognito tabs" -> R.drawable.ic_trash
        "Block element", "Blocked elements" -> R.drawable.ic_block
        "Filters", "Filter lists" -> R.drawable.ic_filter
        "Site settings", "Site options", "Reset site permissions" -> R.drawable.ic_sliders
        "Downloads", "Download link", "Save image", "Export backup" -> R.drawable.ic_download
        "Media", "Open", "Resume", "Retry" -> R.drawable.ic_play
        "New tab", "Open in new tab", "Open image in new tab" -> R.drawable.ic_tab
        "Open in background tab" -> R.drawable.ic_background
        "Find" -> R.drawable.ic_search
        "Desktop", "Set as default browser" -> R.drawable.ic_desktop
        "Share", "Share image" -> R.drawable.ic_share
        "Share url qr", "Scan QR" -> R.drawable.ic_qr
        "Copy link", "Copy link text", "Copy image address" -> R.drawable.ic_copy
        "Settings" -> R.drawable.ic_settings
        "Exit" -> R.drawable.ic_exit
        "Edit", "Rename" -> R.drawable.ic_edit
        "Pause" -> R.drawable.ic_pause
        "Cancel", "Close", "Stop recording" -> R.drawable.ic_close
        "Refresh link from page", "Update", "Restore backup" -> R.drawable.ic_reload
        "About" -> R.drawable.ic_info
        else -> if (label.startsWith("Download folder")) R.drawable.ic_folder else R.drawable.ic_info
    }
}

/** Framework full-screen dialog with a persistent toolbar, scrollable body and optional footer. */
class UiPage(private val activity: MainActivity, title: String, private val back: (() -> Unit)? = null) {
    val dialog = Dialog(activity, if (activity.darkTheme) R.style.AppThemeDark else R.style.AppTheme)
    val body = Ui.column(activity)
    val footer = LinearLayout(activity).apply { gravity = Gravity.END; setPadding(activity.dips(8), 0, activity.dips(8), 0) }
    private val root = Ui.column(activity).apply { setBackgroundColor(activity.uiColor(R.attr.uiBackground)) }
    private val bodyScroll = Ui.scroll(activity, body)

    val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = activity.dips(56)
            addView(Ui.iconButton(activity, R.drawable.ic_arrow_left, "Back") { leave() })
            addView(Ui.text(activity, title, 20f).apply { setTypeface(null, Typeface.BOLD); setPadding(activity.dips(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
    }
    init {
        activity.incognitoLock.track(dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        root.addView(header)
        root.addView(View(activity).apply { setBackgroundColor(activity.uiColor(R.attr.uiOutline)) }, LinearLayout.LayoutParams(-1, activity.dips(1)))
        root.addView(bodyScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(footer)
        dialog.setContentView(root)
        dialog.setOnCancelListener { back?.invoke() }
        Ui.insets(root)
    }

    fun show() {
        dialog.window?.setWindowAnimations(R.style.SoftWindowAnimation)
        dialog.show()
        dialog.window?.apply {
            setLayout(-1, -1); clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    fun leave() { dialog.dismiss(); back?.invoke() }
    fun action(label: String, callback: () -> Unit) { footer.addView(Ui.button(activity, label, action = callback), LinearLayout.LayoutParams(0, -2, 1f)) }
    fun list(view: ListView) {
        val index = root.indexOfChild(bodyScroll)
        root.removeView(bodyScroll)
        root.addView(view, index, LinearLayout.LayoutParams(-1, 0, 1f))
    }
}
