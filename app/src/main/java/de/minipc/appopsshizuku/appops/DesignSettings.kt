package de.minipc.appopsshizuku.appops

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.color.DynamicColors

/**
 * Design-Einstellung: Systemfarben (Material You) oder feste Petrol-Palette.
 * Standard: Systemfarben AN. Wirkt nur auf Android 12+ (sonst gilt immer Petrol).
 */
object DesignSettings {

    private const val KEY = "dynamic_color"

    /** Ablage der Design-Einstellungen; die Sternenhimmel-View hoert darauf, um sofort zu reagieren. */
    const val PREFS = "design"
    const val KEY_STAR_ANIMATION = "star_animation"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Bewegter Sternenhimmel (Funkeln, Sternschnuppe). Standard: AN; stoppt zusaetzlich automatisch bei Energiesparmodus. */
    fun isStarAnimationEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_STAR_ANIMATION, true)

    fun setStarAnimationEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_STAR_ANIMATION, enabled).apply()
    }

    const val KEY_THEME_MODE = "theme_mode"

    /** Hell/Dunkel: System folgen (Standard), immer hell oder immer dunkel. */
    enum class ThemeMode(val nightMode: Int) {
        SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
        LIGHT(AppCompatDelegate.MODE_NIGHT_NO),
        DARK(AppCompatDelegate.MODE_NIGHT_YES);

        companion object {
            /** Unbekannte/alte Werte fallen sicher auf SYSTEM zurueck. */
            fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.name == key } ?: SYSTEM
        }
    }

    fun getThemeMode(context: Context): ThemeMode =
        ThemeMode.fromKey(prefs(context).getString(KEY_THEME_MODE, null))

    /** Speichert die Wahl und wendet sie sofort an (AppCompat erzeugt offene Activities neu). */
    fun setThemeMode(context: Context, mode: ThemeMode) {
        prefs(context).edit().putString(KEY_THEME_MODE, mode.name).apply()
        applyThemeMode(context)
    }

    /** Einmal beim App-Start (Application.onCreate) aufrufen. */
    fun applyThemeMode(context: Context) {
        AppCompatDelegate.setDefaultNightMode(getThemeMode(context).nightMode)
    }

    fun isDynamicColorEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY, true)

    fun setDynamicColorEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY, enabled).apply()
    }

    /** In onCreate NACH super.onCreate und VOR setContentView aufrufen. */
    fun applyDynamicColorsIfEnabled(activity: Activity) {
        if (isDynamicColorEnabled(activity)) DynamicColors.applyToActivityIfAvailable(activity)
    }
}
