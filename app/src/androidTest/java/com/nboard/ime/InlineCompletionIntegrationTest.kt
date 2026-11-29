package com.nboard.ime

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InlineCompletionIntegrationTest {
    @Test fun previewsWithoutChangingTheDocumentAndCommitsOnlyAfterAcceptance() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val ime = "${context.packageName}/.NboardImeService"
        val oldIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val oldEnabled = device.executeShellCommand("settings get secure enabled_input_methods").trim()
        val otherIme = device.executeShellCommand("ime list -s").lineSequence().map(String::trim)
            .first { it.contains('/') && it != ime }
        val prefs = context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE)
        val oldFeatures = KeyboardModeSettings.loadTypingFeatures(context)
        var oldTrigrams: String? = null
        var scenario: ActivityScenario<AutofillFixtureActivity>? = null
        fun editor(action: (InlinePreviewFixtureEditor) -> Unit) {
            scenario!!.onActivity { activity ->
                val matches = ArrayList<View>()
                activity.window.decorView.findViewsWithText(matches, "Message", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                action(matches.filterIsInstance<InlinePreviewFixtureEditor>().single())
            }
        }
        try {
            device.executeShellCommand("ime enable $otherIme")
            device.executeShellCommand("ime set $otherIme")
            device.waitForIdle()
            instrumentation.runOnMainSync {
                oldTrigrams = prefs.getString(KEY_LEARNED_TRIGRAM_COUNTS_JSON, null)
                prefs.edit().putString(KEY_LEARNED_TRIGRAM_COUNTS_JSON,
                    "{\"see|you|tomorrow\":6,\"you|tomorrow|morning\":6}").commit()
                KeyboardModeSettings.saveTypingFeatures(context, oldFeatures.copy(phraseSuggestions = true))
            }
            device.executeShellCommand("ime enable $ime")
            device.executeShellCommand("ime set $ime")
            scenario = ActivityScenario.launch(Intent(context, AutofillFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            device.waitForIdle()
            editor {
                it.setText("see you ")
                it.setSelection(it.length())
                it.requestFocus()
                it.context.getSystemService(InputMethodManager::class.java).showSoftInput(it, InputMethodManager.SHOW_IMPLICIT)
            }
            assertTrue("Keyboard did not open",
                device.wait(Until.hasObject(By.res(context.packageName, "spaceButton")), 5_000))
            device.waitForIdle()
            // A recent clipboard preview takes precedence over the prediction strip.
            device.findObject(By.res(context.packageName, "recentClipboardChevronButton"))?.let {
                it.click()
                device.waitForIdle()
                assertTrue(device.wait(Until.gone(By.res(context.packageName, "recentClipboardRow")), 3_000))
            }
            if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
            val accept = requireNotNull(device.wait(Until.findObject(By.text("Accept completion")), 5_000)) {
                device.executeShellCommand("screencap -p /data/local/tmp/nboard-inline-completion-failure.png")
                device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "inline-completion-failure.xml"))
                "Missing Accept completion"
            }
            device.waitForIdle()
            editor {
                assertEquals("see you ", it.text.toString())
                assertEquals("tomorrow morning", it.inlinePreview)
            }
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-inline-preview.png")
            accept.click()
            assertTrue(device.wait(Until.hasObject(By.desc("Message").text("see you tomorrow morning ")), 3_000))
            editor { assertNull(it.inlinePreview) }
        } finally {
            scenario?.close()
            device.pressHome()
            device.executeShellCommand("ime set $otherIme")
            device.waitForIdle()
            instrumentation.runOnMainSync {
                if (oldTrigrams == null) prefs.edit().remove(KEY_LEARNED_TRIGRAM_COUNTS_JSON).commit()
                else prefs.edit().putString(KEY_LEARNED_TRIGRAM_COUNTS_JSON, oldTrigrams).commit()
                KeyboardModeSettings.saveTypingFeatures(context, oldFeatures)
            }
            if (oldEnabled != "null" && oldEnabled.isNotBlank()) device.executeShellCommand("settings put secure enabled_input_methods $oldEnabled")
            else device.executeShellCommand("settings delete secure enabled_input_methods")
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }
}
