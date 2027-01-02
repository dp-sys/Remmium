package com.remmium

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView

object LauncherIcons {
    private val images = listOf(
        R.mipmap.icon_1, R.mipmap.icon_2, R.mipmap.icon_3, R.mipmap.icon_4,
        R.mipmap.icon_5, R.mipmap.icon_6, R.mipmap.icon_7, R.mipmap.icon_8,
        R.mipmap.icon_9, R.mipmap.icon_10, R.mipmap.icon_11, R.mipmap.icon_12, R.mipmap.icon_13
    )
    val count get() = images.size
    fun image(context: Context) = images[selected(context) - 1]
    private fun component(context: Context, number: Int) = ComponentName(context.packageName, "${context.packageName}.LauncherIcon$number")

    private fun enabled(context: Context, number: Int): Boolean = when (context.packageManager.getComponentEnabledSetting(component(context, number))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> number == 1
        else -> false
    }

    private fun installed(context: Context): Int = (1..images.size).firstOrNull { enabled(context, it) } ?: 1
    fun selected(context: Context): Int = BrowserStore(context).prefs.getInt("profileLauncherIcon",
        if (ProfileStorage.id(context) == "main") installed(context) else 1).coerceIn(1, images.size)
    fun captureLegacy(context: Context) {
        if (ProfileStorage.id(context) != "main") return
        val prefs = BrowserStore(context).prefs
        if (!prefs.contains("profileLauncherIcon")) prefs.edit().putInt("profileLauncherIcon", installed(context)).commit()
    }
    fun restore(context: Context) = set(context, selected(context))

    @Synchronized fun set(context: Context, number: Int) {
        require(number in 1..images.size)
        BrowserStore(context).prefs.edit().putInt("profileLauncherIcon", number).commit()
        val pm = context.packageManager
        val previous = (1..images.size).filter { enabled(context, it) }
        if (previous == listOf(number)) return
        val flags = PackageManager.DONT_KILL_APP
        if (Build.VERSION.SDK_INT >= 33) {
            pm.setComponentEnabledSettings((1..images.size).map {
                PackageManager.ComponentEnabledSetting(component(context, it), if (it == number) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
            })
        } else {
            // Enable the selected entry before removing the previous one.
            try {
                pm.setComponentEnabledSetting(component(context, number), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
                (1..images.size).filter { it != number }.forEach {
                    pm.setComponentEnabledSetting(component(context, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
                }
            } catch (error: Exception) {
                val restore = previous.ifEmpty { listOf(1) }
                restore.forEach { runCatching { pm.setComponentEnabledSetting(component(context, it), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags) } }
                (1..images.size).filterNot { it in restore }.forEach { runCatching { pm.setComponentEnabledSetting(component(context, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags) } }
                throw error
            }
        }
    }

    fun show(activity: MainActivity, onChanged: (Int) -> Unit) {
        val choices = RadioGroup(activity).apply {
            orientation = RadioGroup.VERTICAL
            setPadding((16 * activity.dp).toInt(), (8 * activity.dp).toInt(), (16 * activity.dp).toInt(), (8 * activity.dp).toInt())
        }
        val ids = images.mapIndexed { index, resource ->
            val button = RadioButton(activity).apply {
                id = View.generateViewId()
                text = if (index == 0) "Icon 1 (default)" else "Icon ${index + 1}"
                isAllCaps = false
                minHeight = (72 * activity.dp).toInt()
                compoundDrawablePadding = (16 * activity.dp).toInt()
                val size = (56 * activity.dp).toInt()
                val drawable = activity.getDrawable(resource)?.apply { setBounds(0, 0, size, size) }
                setCompoundDrawablesRelative(drawable, null, null, null)
            }
            choices.addView(button, RadioGroup.LayoutParams(-1, -2))
            button.id
        }
        choices.check(ids[selected(activity) - 1])
        BrowserAlert(activity).setTitle("App icon").setView(ScrollView(activity).apply { addView(choices) })
            .setNegativeButton("Cancel", null).setPositiveButton("Apply") { _, _ ->
                val choice = ids.indexOf(choices.checkedRadioButtonId) + 1
                activity.persist()
                runCatching { set(activity, choice) }.onSuccess {
                    onChanged(choice)
                    activity.notice("App icon updated. Launcher may take a moment.")
                }.onFailure { activity.notice("App icon could not be changed") }
            }.show()
    }
}
