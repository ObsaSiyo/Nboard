package com.nboard.ime

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

/** Themed, scrolling column of rows; subclasses rebuild [rows] from their own state. */
abstract class NboardSettingsActivity : AppCompatActivity() {
    protected lateinit var rows: LinearLayout
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        val mode = KeyboardFeatureComposition.theme(this)
        setTheme(when (mode) {
            AppThemeMode.AMOLED -> R.style.Theme_Nboard_Amoled
            AppThemeMode.WALLPAPER -> R.style.Theme_Nboard_Wallpaper
            else -> R.style.Theme_Nboard
        })
        val nightMode = when (mode) {
            AppThemeMode.SYSTEM, AppThemeMode.WALLPAPER -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            AppThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            AppThemeMode.DARK, AppThemeMode.AMOLED -> AppCompatDelegate.MODE_NIGHT_YES
        }
        AccentSetting.apply(this, theme)
        if (AppCompatDelegate.getDefaultNightMode() != nightMode) AppCompatDelegate.setDefaultNightMode(nightMode)
        super.onCreate(savedInstanceState)
        NboardUi.styleWindow(this)
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = NboardUi.dp(this@NboardSettingsActivity, 20)
            setPadding(padding, padding, padding, padding)
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(rows) })
    }

    protected fun addButton(label: String, primary: Boolean = false, action: () -> Unit) {
        rows.addView(NboardUi.action(this, label, primary, action).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}
