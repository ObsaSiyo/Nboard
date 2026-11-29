package com.nboard.ime

import android.content.ClipData
import android.content.ClipboardManager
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
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class FunctionalKeyboardIntegrationTest {
    @Test fun typesInsideAFunctionalPanelAndInsertsOnlyTheChosenCode() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val oldIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val oldEnabled = device.executeShellCommand("settings get secure enabled_input_methods").trim()
        var scenario: ActivityScenario<AutofillFixtureActivity>? = null
        fun editor(action: (EditText) -> Unit) {
            scenario!!.onActivity { activity ->
                val matches = ArrayList<View>()
                activity.window.decorView.findViewsWithText(matches, "Message", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                action(matches.filterIsInstance<EditText>().single())
            }
        }
        fun click(text: String) {
            requireNotNull(device.wait(Until.findObject(By.text(text)), 3_000)) { "Missing $text" }.click()
            device.waitForIdle()
        }
        try {
            device.executeShellCommand("ime enable ${context.packageName}/.NboardImeService")
            device.executeShellCommand("ime set ${context.packageName}/.NboardImeService")
            scenario = ActivityScenario.launch(Intent(context, AutofillFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            device.waitForIdle()
            editor {
                it.setText("target ")
                it.setSelection(it.length())
                it.requestFocus()
                it.context.getSystemService(InputMethodManager::class.java).showSoftInput(it, InputMethodManager.SHOW_IMPLICIT)
            }
            device.openKeyboardTool("Codes")
            editor { assertEquals("target ", it.text.toString()) }
            val featureInput = By.clazz("android.widget.EditText")
                .hasAncestor(By.res(context.packageName, "inputToolsPanel"))
            val input = requireNotNull(device.wait(Until.findObject(featureInput), 3_000))
            input.click()
            device.waitForIdle()
            requireNotNull(device.wait(Until.findObject(By.text(Pattern.compile("^[aA]$"))), 3_000).also {
                if (it == null) {
                    device.executeShellCommand("screencap -p /data/local/tmp/nboard-functional-failure.png")
                    device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "functional-failure.xml"))
                }
            }) { "Missing letter keys while editing a feature field" }.click()
            device.waitForIdle()
            editor { assertEquals("Typing a feature query must not change the app", "target ", it.text.toString()) }
            // Compose does not publish change events when UI Automator is the only accessibility client.
            if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
            val typed = device.wait(Until.hasObject(By.copy(featureInput).text("a")), 3_000)
            if (!typed) {
                device.executeShellCommand("screencap -p /data/local/tmp/nboard-functional-failure.png")
                device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "functional-failure.xml"))
            }
            assertTrue("Nboard keys must edit the focused feature field", typed)
            instrumentation.runOnMainSync {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("test code", "Verification code: 001234"))
            }
            click("Paste code")
            editor { assertEquals("Reading a code must not insert it", "target ", it.text.toString()) }
            click("Insert 001234")
            editor { assertEquals("target 001234", it.text.toString()) }
            assertTrue(device.wait(Until.hasObject(By.text("Code inserted.")), 3_000))
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-functional-codes.png")
        } finally {
            scenario?.close()
            device.pressHome()
            if (oldEnabled != "null" && oldEnabled.isNotBlank()) device.executeShellCommand("settings put secure enabled_input_methods $oldEnabled")
            else device.executeShellCommand("settings delete secure enabled_input_methods")
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }
}
