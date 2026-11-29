package com.nboard.ime

import android.content.pm.PackageManager

/** Turn autocorrect off or on for apps where the keyboard has recently been used. */
class AppCorrectionsActivity : NboardSettingsActivity() {
    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun label(packageName: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    private fun refresh() {
        rows.removeAllViews()
        addButton("‹  Corrections per app") { finish() }
        val disabled = AppCorrections.disabled(this)
        val apps = (AppCorrections.recent(this) + disabled).distinct()
        if (apps.isEmpty()) {
            rows.addView(NboardUi.label(this, "Apps appear here after you type in them with this keyboard."))
            return
        }
        rows.addView(NboardUi.label(this, "Autocorrect is on unless you turn it off for an app. Predictions and learning are unchanged."))
        apps.forEach { pkg ->
            rows.addView(NboardUi.toggle(this, label(pkg), pkg !in disabled) { enabled ->
                AppCorrections.setCorrections(this, pkg, enabled)
            })
        }
    }
}
