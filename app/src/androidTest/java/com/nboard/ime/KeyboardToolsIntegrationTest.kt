package com.nboard.ime

import android.content.Intent
import android.view.View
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
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class KeyboardToolsIntegrationTest {
    @Test
    fun expandsShortcutsAddsPeriodsAndSupportsSelectionAndOneHandedTyping() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val original = KeyboardModeSettings.loadTypingFeatures(context)
        val ime = "${context.packageName}/.NboardImeService"
        val otherIme = device.executeShellCommand("ime list -s").lineSequence().map(String::trim)
            .first { '/' in it && it != ime }
        val oldIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val oldEnabled = device.executeShellCommand("settings get secure enabled_input_methods").trim()
        KeyboardModeSettings.saveTypingFeatures(context, TypingFeatures(textReplacements = mapOf("brb" to "be right back")))
        var scenario: ActivityScenario<AutofillFixtureActivity>? = null
        fun field(action: (EditText) -> Unit) {
            scenario!!.onActivity { activity ->
                val matches = ArrayList<View>()
                activity.window.decorView.findViewsWithText(matches, "Message", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                action(matches.filterIsInstance<EditText>().single())
            }
        }
        fun setText(text: String) {
            field { it.setText(text); it.setSelection(text.length) }
            device.waitForIdle()
        }
        fun clickText(text: String) {
            device.waitForIdle()
            val control = device.wait(Until.findObject(By.text(text)), 3_000)
            if (control == null) {
                device.executeShellCommand("screencap -p /data/local/tmp/nboard-tools-failure.png")
                device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "tools-failure.xml"))
            }
            requireNotNull(control) { "Missing control: $text" }.click()
            device.waitForIdle()
        }
        try {
            // Rebind the service after the APK replacement preceding instrumentation.
            device.executeShellCommand("ime enable $otherIme")
            device.executeShellCommand("ime set $otherIme")
            device.executeShellCommand("ime enable $ime")
            device.executeShellCommand("ime set $ime")
            scenario = ActivityScenario.launch(Intent(context, AutofillFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            device.waitForIdle()
            requireNotNull(device.wait(Until.findObject(By.desc("Message")), 3_000)).click()
            val space = requireNotNull(device.wait(Until.findObject(By.res(context.packageName, "spaceButton")), 5_000).also {
                if (it == null) {
                    device.executeShellCommand("screencap -p /data/local/tmp/nboard-tools-failure.png")
                    device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "tools-failure.xml"))
                }
            }) { "Missing space key in the ordinary editor" }
            setText("brb")
            space.click()
            assertTrue(device.wait(Until.hasObject(By.desc("Message").text("be right back ")), 3_000))

            setText("hello")
            val center = space.visibleCenter
            device.click(center.x, center.y)
            device.click(center.x, center.y)
            assertTrue(device.wait(Until.hasObject(By.desc("Message").text("hello. ")), 3_000))

            setText("hello")
            requireNotNull(device.findObject(By.desc("Edit"))).click()
            clickText("Select: Off")
            assertTrue(device.wait(Until.hasObject(By.text("Select: On")), 3_000))
            clickText("Left")
            field { assertEquals(1, abs(it.selectionEnd - it.selectionStart)) }
            clickText("Keyboard")
            field { it.setSelection(it.text.length) }
            device.waitForIdle()
            val trackpad = requireNotNull(device.findObject(By.res(context.packageName, "spaceButton"))).visibleBounds
            device.swipe(trackpad.centerX(), trackpad.centerY(), trackpad.left + 8, trackpad.centerY(), 40)
            device.waitForIdle()
            field {
                assertEquals("hello", it.text.toString())
                assertTrue("Spacebar drag did not select text", it.selectionStart != it.selectionEnd)
            }
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-trackpad.png")

            val rootWidth = requireNotNull(device.findObject(By.res(context.packageName, "keyboardRoot"))).visibleBounds.width()
            device.openKeyboardTool("Layout")
            clickText("Left hand")
            val narrowWidth = requireNotNull(device.findObject(By.res(context.packageName, "keyboardRoot"))).visibleBounds.width()
            assertTrue("One-handed layout did not narrow the keyboard", narrowWidth < rootWidth)
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-one-hand.png")
            requireNotNull(device.findObject(By.desc("Restore full-width keyboard"))).click()
            device.waitForIdle()
            assertEquals(rootWidth, requireNotNull(device.findObject(By.res(context.packageName, "keyboardRoot"))).visibleBounds.width())

            device.openKeyboardTool("Handwrite")
            val drawing = requireNotNull(device.wait(
                Until.findObject(By.descStartsWith("Handwriting drawing area")), 3_000)).visibleBounds
            device.swipe(drawing.left + 40, drawing.top + 40, drawing.right - 40, drawing.bottom - 40, 20)
            field { assertEquals("Drawing must not insert unrecognized text", "hello", it.text.toString()) }
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-handwriting.png")
            clickText("Close")
            device.openKeyboardTool("Stickers")
            assertTrue(device.hasObject(By.text("Import sticker")))
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-stickers.png")
            clickText("Keyboard")
            requireNotNull(device.findObject(By.desc("Password"))).click()
            assertTrue("Typing tools must be hidden in password fields",
                device.wait(Until.gone(By.res(context.packageName, "typingTools")), 3_000))
        } finally {
            scenario?.close()
            device.pressHome()
            KeyboardModeSettings.saveTypingFeatures(context, original)
            if (oldEnabled != "null" && oldEnabled.isNotBlank()) {
                device.executeShellCommand("settings put secure enabled_input_methods $oldEnabled")
            } else device.executeShellCommand("settings delete secure enabled_input_methods")
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }
}
