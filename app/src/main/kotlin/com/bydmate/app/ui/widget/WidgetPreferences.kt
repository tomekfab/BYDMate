package com.bydmate.app.ui.widget

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Thin wrapper around the "bydmate_widget" SharedPreferences file.
 * Keeps the keys in one place and exposes a Flow so Settings UI can react
 * live to the drag-to-trash gesture flipping `enabled` off.
 */
class WidgetPreferences(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    init { removeRetiredKeys() }

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getX(): Int = prefs.getInt(KEY_X, 0)
    fun getY(): Int = prefs.getInt(KEY_Y, 0)

    fun savePosition(x: Int, y: Int) {
        prefs.edit().putInt(KEY_X, x).putInt(KEY_Y, y).apply()
    }

    fun resetPosition() {
        prefs.edit().remove(KEY_X).remove(KEY_Y).apply()
    }

    fun enabledFlow(): Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == KEY_ENABLED) {
                trySend(isEnabled())
            }
        }
        trySend(isEnabled())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun getAlpha(): Float = prefs.getFloat(KEY_ALPHA, 1.0f)

    fun setAlpha(alpha: Float) {
        val clamped = alpha.coerceIn(0.3f, 1.0f)
        prefs.edit().putFloat(KEY_ALPHA, clamped).apply()
    }

    fun alphaFlow(): Flow<Float> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == KEY_ALPHA) trySend(getAlpha())
        }
        trySend(getAlpha())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun getScale(): Float = prefs.getFloat(KEY_SCALE, 1.0f)

    fun setScale(scale: Float) {
        val clamped = scale.coerceIn(SCALE_MIN, SCALE_MAX)
        prefs.edit().putFloat(KEY_SCALE, clamped).apply()
    }

    fun scaleFlow(): Flow<Float> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == KEY_SCALE) trySend(getScale())
        }
        trySend(getScale())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /**
     * Transient flag: when true, widget stays hidden until user opens MainActivity.
     * Triggered by long-press on the widget. Cleared in onActivityResumed.
     */
    fun isHiddenUntilAppLaunch(): Boolean = prefs.getBoolean(KEY_HIDDEN_UNTIL_LAUNCH, false)

    fun setHiddenUntilAppLaunch(hidden: Boolean) {
        prefs.edit().putBoolean(KEY_HIDDEN_UNTIL_LAUNCH, hidden).apply()
    }

    fun isHideOnYoutube(): Boolean = prefs.getBoolean(KEY_HIDE_ON_YOUTUBE, false)

    fun setHideOnYoutube(hide: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_ON_YOUTUBE, hide).apply()
    }

    fun hideOnYoutubeFlow(): Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == KEY_HIDE_ON_YOUTUBE) trySend(isHideOnYoutube())
        }
        trySend(isHideOnYoutube())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Show the widget only over the home screen (launcher); hide it in every other app. */
    fun isHomeOnly(): Boolean = prefs.getBoolean(KEY_HOME_ONLY, false)

    fun setHomeOnly(homeOnly: Boolean) {
        prefs.edit().putBoolean(KEY_HOME_ONLY, homeOnly).apply()
    }

    fun homeOnlyFlow(): Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == KEY_HOME_ONLY) trySend(isHomeOnly())
        }
        trySend(isHomeOnly())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /**
     * Packages the widget hides itself over, chosen by the user in Settings.
     * SharedPreferences hands out its own live Set instance — copy on read and
     * on write so callers can never mutate the stored value.
     */
    fun getHideInApps(): Set<String> =
        prefs.getStringSet(KEY_HIDE_IN_APPS, null)?.toSet() ?: emptySet()

    fun setHideInApps(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_HIDE_IN_APPS, packages.toSet()).apply()
    }

    fun hideInAppsFlow(): Flow<Set<String>> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == KEY_HIDE_IN_APPS) trySend(getHideInApps())
        }
        trySend(getHideInApps())
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /**
     * 6.9 removed the left-tap zone and the slide-out button panel. Their saved values are
     * deleted once; an install that never had them writes nothing.
     */
    private fun removeRetiredKeys() {
        val present = RETIRED_KEYS.filter(prefs::contains)
        if (present.isEmpty()) return
        val editor = prefs.edit()
        present.forEach(editor::remove)
        editor.apply()
    }

    companion object {
        const val PREFS_NAME = "bydmate_widget"
        const val KEY_ENABLED = "floating_widget_enabled"
        const val KEY_X = "widget_x"
        const val KEY_Y = "widget_y"
        const val KEY_ALPHA = "widget_alpha"
        const val KEY_SCALE = "widget_scale"
        const val KEY_HIDDEN_UNTIL_LAUNCH = "widget_hidden_until_launch"
        const val KEY_HIDE_ON_YOUTUBE = "widget_hide_on_youtube"
        const val KEY_HIDE_IN_APPS = "widget_hide_in_apps"
        const val KEY_HOME_ONLY = "widget_home_only"
        /** Settings of the left-tap zone and the button panel, both removed in 6.9. */
        private val RETIRED_KEYS = listOf(
            "widget_left_tap_navigator",
            "widget_left_tap_zoning",
            "widget_left_tap_app_pkg",
            "widget_left_tap_app_label",
            "widget_left_tap_mode",
            "widget_buttons_enabled",
            "widget_button_icon_1",
            "widget_button_icon_2",
            "widget_button_icon_3",
            "widget_button_icon_4",
        )
        const val SCALE_MIN = 0.7f
        const val SCALE_MAX = 2.0f
    }
}
