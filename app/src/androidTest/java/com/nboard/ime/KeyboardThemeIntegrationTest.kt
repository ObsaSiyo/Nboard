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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class KeyboardThemeIntegrationTest {
    @Test fun largeTextKeepsTypingAndToolsUsableAcrossThemes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val ime = "${context.packageName}/.NboardImeService"
        val oldIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val oldEnabled = device.executeShellCommand("settings get secure enabled_input_methods").trim()
        val oldScale = device.executeShellCommand("settings get system font_scale").trim()
        val otherIme = device.executeShellCommand("ime list -s").lineSequence().map(String::trim).first { '/' in it && it != ime }
        val originalTheme = KeyboardModeSettings.loadThemeMode(context)
        val originalFont = KeyboardModeSettings.loadFontMode(context)
        val originalTyping = KeyboardModeSettings.loadTypingFeatures(context)
        val originalGeometry = loadKeyboardGeometry(context)
        var scenario: ActivityScenario<AutofillFixtureActivity>? = null
        fun editor(action: (EditText) -> Unit) {
            scenario!!.onActivity { activity ->
                val views = ArrayList<View>()
                activity.window.decorView.findViewsWithText(views, "Message", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                action(views.filterIsInstance<EditText>().single())
            }
        }
        fun closePanel() {
            requireNotNull(device.wait(Until.findObject(By.text("Close")), 3_000)).click()
            device.waitForIdle()
        }
        try {
            device.executeShellCommand("settings put system font_scale 1.3")
            KeyboardModeSettings.saveFontMode(context, KeyboardFontMode.GEIST)
            KeyboardModeSettings.saveTypingFeatures(context, originalTyping.copy(oneHandMode = OneHandMode.CENTER))
            saveKeyboardGeometry(context, SavedKeyboardGeometry(0f, 0.5f, 0.84f, 0.38f, false))
            for (theme in listOf(AppThemeMode.LIGHT, AppThemeMode.DARK, AppThemeMode.AMOLED, AppThemeMode.WALLPAPER)) {
                device.executeShellCommand("ime enable $otherIme")
                device.executeShellCommand("ime set $otherIme")
                KeyboardModeSettings.saveThemeMode(context, theme)
                device.executeShellCommand("ime enable $ime")
                device.executeShellCommand("ime set $ime")
                scenario = ActivityScenario.launch(Intent(context, AutofillFixtureActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                device.waitForIdle()
                editor {
                    it.setText("")
                    it.requestFocus()
                    it.context.getSystemService(InputMethodManager::class.java).showSoftInput(it, InputMethodManager.SHOW_IMPLICIT)
                }
                assertTrue(device.wait(Until.hasObject(By.res(context.packageName, "spaceButton")), 5_000))
                val key = requireNotNull(device.findObject(By.text(Pattern.compile("^[aA]$"))))
                val expected = key.text
                key.click()
                device.waitForIdle()
                editor { assertEquals(expected, it.text.toString()) }
                device.executeShellCommand("screencap -p /data/local/tmp/nboard-theme-${theme.value}.png")
                requireNotNull(device.findObject(By.desc("Tools"))).click()
                device.waitForIdle()
                device.executeShellCommand("screencap -p /data/local/tmp/nboard-grid-${theme.value}.png")
                closePanel()
                device.openKeyboardTool("Sync dictionary")
                assertTrue(device.wait(Until.hasObject(By.text("HTTPS WebDAV file URL")), 3_000))
                closePanel()
                assertTrue(device.wait(Until.hasObject(By.res(context.packageName, "spaceButton")), 3_000))
                editor { assertEquals("Opening tools must not change the editor", expected, it.text.toString()) }
                requireNotNull(device.findObject(By.res(context.packageName, "spaceButton"))).click()
                device.waitForIdle()
                editor { assertEquals("$expected ", it.text.toString()) }
                scenario?.close()
                scenario = null
            }
        } finally {
            scenario?.close()
            device.pressHome()
            device.executeShellCommand("ime set $otherIme")
            KeyboardModeSettings.saveThemeMode(context, originalTheme)
            KeyboardModeSettings.saveFontMode(context, originalFont)
            KeyboardModeSettings.saveTypingFeatures(context, originalTyping)
            if (originalGeometry == null) context.getSharedPreferences("keyboard_geometry", Context.MODE_PRIVATE).edit().clear().commit()
            else saveKeyboardGeometry(context, originalGeometry)
            if (oldScale == "null" || oldScale.isBlank()) device.executeShellCommand("settings delete system font_scale")
            else device.executeShellCommand("settings put system font_scale $oldScale")
            if (oldEnabled == "null" || oldEnabled.isBlank()) device.executeShellCommand("settings delete secure enabled_input_methods")
            else device.executeShellCommand("settings put secure enabled_input_methods $oldEnabled")
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }
}
