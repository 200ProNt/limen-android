package app.limen.chat.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PackageManager.*
import android.os.Build
import app.limen.chat.R

internal enum class LauncherIcon(val symbol: String, val label: String, val mark: Int) {
    Harmony("✦", "Гармония", R.drawable.harmony_mark),
    Orbit("◐", "Орбита", R.drawable.orbit_mark),
    Wave("☾", "Волна", R.drawable.wave_mark),
    Lotus("✿", "Лотос", R.drawable.lotus_mark),
    Prism("🪐", "Призма", R.drawable.prism_mark);

    fun component(context: Context) = ComponentName(context, context.packageName + ".Launcher" + name)

    fun applyTo(context: Context) {
        val pm = context.packageManager
        val changes = (listOf(this) + (entries - this)).map { icon ->
            icon.component(context) to if (icon == this) COMPONENT_ENABLED_STATE_ENABLED else COMPONENT_ENABLED_STATE_DISABLED
        }
        if (Build.VERSION.SDK_INT >= 33) {
            pm.setComponentEnabledSettings(changes.map { (component, state) ->
                PackageManager.ComponentEnabledSetting(component, state, DONT_KILL_APP)
            })
        } else {
            // Enable the new launcher before disabling the old one.
            changes.forEach { (component, state) ->
                pm.setComponentEnabledSetting(component, state, DONT_KILL_APP)
            }
        }
    }

    companion object {
        fun current(context: Context) = entries.firstOrNull {
            context.packageManager.getComponentEnabledSetting(it.component(context)) == COMPONENT_ENABLED_STATE_ENABLED
        } ?: Harmony
    }
}
