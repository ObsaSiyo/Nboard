package com.nboard.ime

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** Licences, privacy statement and manual update check. */
class AboutActivity : NboardSettingsActivity() {
    private fun asset(path: String) = assets.open(path).bufferedReader().use { it.readText() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra(EXTRA_SCREEN) ?: SCREEN_MENU
        addButton("‹  About Nboard") { finish() }
        when (screen) {
            SCREEN_PRIVACY -> rows.addView(NboardUi.label(this, asset("PRIVACY.txt")))
            SCREEN_LICENSES -> {
                rows.addView(NboardUi.label(this, asset("licenses/THIRD_PARTY.txt")))
                rows.addView(NboardUi.label(this, "Fonts", heading = true))
                listOf("geist_ofl.txt", "inter_ofl.txt", "dotgothic16_ofl.txt").forEach {
                    rows.addView(NboardUi.label(this, asset("font_licenses/$it")))
                }
                rows.addView(NboardUi.label(this, "sqlite-vec (Apache-2.0)", heading = true))
                rows.addView(NboardUi.label(this, asset("licenses/sqlite-vec-LICENSE-APACHE.txt")))
            }
            else -> {
                rows.addView(NboardUi.label(this, "Version ${BuildConfig.VERSION_NAME}"))
                addButton("Privacy") { open(SCREEN_PRIVACY) }
                addButton("Libraries and licences") { open(SCREEN_LICENSES) }
                addButton("Check for updates") { checkUpdates() }
            }
        }
    }

    private fun open(screen: String) =
        startActivity(Intent(this, AboutActivity::class.java).putExtra(EXTRA_SCREEN, screen))

    private fun checkUpdates() {
        Toast.makeText(this, "Checking…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            when (val result = checkForUpdate(BuildConfig.VERSION_NAME)) {
                is UpdateResult.Available -> {
                    Toast.makeText(this@AboutActivity, "${result.version} is available", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(result.url)))
                }
                UpdateResult.UpToDate -> Toast.makeText(this@AboutActivity, "You have the latest version", Toast.LENGTH_LONG).show()
                UpdateResult.Failed -> Toast.makeText(this@AboutActivity, "Could not check for updates", Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        const val EXTRA_SCREEN = "screen"
        const val SCREEN_MENU = "menu"
        const val SCREEN_PRIVACY = "privacy"
        const val SCREEN_LICENSES = "licenses"
    }
}
