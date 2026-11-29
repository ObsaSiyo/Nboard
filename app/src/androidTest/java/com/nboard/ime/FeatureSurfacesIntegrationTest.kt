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
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class FeatureSurfacesIntegrationTest {
    @Test fun floatingKeyboardStillTypesAndToolsRestoreItsSize() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val ime = "${context.packageName}/.NboardImeService"
        val oldIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val oldEnabled = device.executeShellCommand("settings get secure enabled_input_methods").trim()
        val otherIme = device.executeShellCommand("ime list -s").lineSequence().map(String::trim).first { '/' in it && it != ime }
        val saved = loadKeyboardGeometry(context)
        var scenario: ActivityScenario<AutofillFixtureActivity>? = null
        fun field(action: (EditText) -> Unit) {
            scenario!!.onActivity { activity ->
                val views = ArrayList<View>()
                activity.window.decorView.findViewsWithText(views, "Message", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                action(views.filterIsInstance<EditText>().single())
            }
        }
        fun click(text: String) {
            requireNotNull(device.wait(Until.findObject(By.text(text)), 3_000).also {
                if (it == null) device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "feature-surfaces-failure.xml"))
            }) { "Missing $text" }.click()
            device.waitForIdle()
        }
        fun rootBounds() = requireNotNull(device.findObject(By.res(context.packageName, "keyboardRoot"))).visibleBounds
        fun refreshAccessibility() {
            device.waitForIdle()
            // Query fresh Compose semantics; UI Automator alone does not receive its change events.
            if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        }
        try {
            device.executeShellCommand("ime enable $otherIme")
            device.executeShellCommand("ime set $otherIme")
            saveKeyboardGeometry(context, SavedKeyboardGeometry(0f, 0.5f, 0.84f, 0.38f, false))
            device.executeShellCommand("ime enable $ime")
            device.executeShellCommand("ime set $ime")
            scenario = ActivityScenario.launch(Intent(context, AutofillFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            device.waitForIdle()
            field {
                it.setText("")
                it.requestFocus()
                it.context.getSystemService(InputMethodManager::class.java).showSoftInput(it, InputMethodManager.SHOW_IMPLICIT)
            }
            requireNotNull(device.wait(Until.findObject(By.desc("Tools")), 3_000)).click()
            device.waitForIdle()
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-tools-grid.png")
            requireNotNull(device.findObject(By.desc("Tools"))).click()
            assertTrue("Closing the tools grid must restore typing",
                device.wait(Until.hasObject(By.res(context.packageName, "spaceButton")), 3_000))
            device.openKeyboardTool("Size & position")
            click("Float keyboard")
            click("Close")
            val floating = rootBounds()
            assertTrue("Floating keyboard must be narrower than the display", floating.width() < device.displayWidth)
            val key = requireNotNull(device.findObject(By.text(Pattern.compile("^[aA]$"))))
            val letter = key.text
            key.click()
            device.waitForIdle()
            field { assertEquals(letter, it.text.toString()) }
            val handle = requireNotNull(device.findObject(By.text("Drag keyboard"))).visibleBounds
            device.swipe(handle.centerX(), handle.centerY(), handle.centerX() + 40, handle.centerY() - 100, 20)
            device.waitForIdle()
            assertTrue("Drag must move the typing surface", rootBounds().top < floating.top)
            val resize = requireNotNull(device.findObject(By.text("Resize"))).visibleBounds
            device.swipe(resize.centerX(), resize.centerY(), resize.centerX() - 60, resize.centerY(), 20)
            device.waitForIdle()
            val moved = rootBounds()
            assertTrue("Resize must narrow the actual typing surface", moved.width() < floating.width())
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-floating.png")
            for ((tool, heading) in listOf("Translate" to "Translate", "GIFs" to "Powered By GIPHY",
                "Languages" to "Languages", "Sync dictionary" to "Sync dictionary")) {
                device.openKeyboardTool(tool)
                assertTrue(device.wait(Until.hasObject(By.text(heading)), 3_000))
                assertTrue("Open tools must expand the floating surface", rootBounds().width() > moved.width())
                device.executeShellCommand("screencap -p /data/local/tmp/nboard-${tool.lowercase().replace(' ', '-')}.png")
                click("Close")
                assertEquals(moved.width(), rootBounds().width())
                assertEquals(moved.top, rootBounds().top)
            }
            device.openKeyboardTool("Create sticker")
            click("Make avatar")
            val panel = requireNotNull(device.findObject(By.res(context.packageName, "inputToolsPanel")))
            val scroller = requireNotNull(panel.findObject(By.scrollable(true)))
            scroller.scrollUntil(Direction.DOWN, Until.findObject(By.text("Create preview")))
            refreshAccessibility()
            click("Create preview")
            scroller.scrollUntil(Direction.DOWN, Until.findObject(By.text("Save to Stickers")))
            refreshAccessibility()
            assertTrue(device.wait(Until.hasObject(By.desc("Sticker preview")), 3_000))
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-avatar.png")
            scroller.scrollUntil(Direction.UP, Until.findObject(By.text("Close")))
            refreshAccessibility()
            click("Close")
            click("Dock")
            assertEquals(device.displayWidth, rootBounds().width())
        } finally {
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-feature-surface-final.png")
            scenario?.close()
            device.pressHome()
            device.executeShellCommand("ime set $otherIme")
            device.waitForIdle()
            if (saved == null) context.getSharedPreferences("keyboard_geometry", Context.MODE_PRIVATE).edit().clear().commit()
            else saveKeyboardGeometry(context, saved)
            if (oldEnabled != "null" && oldEnabled.isNotBlank()) device.executeShellCommand("settings put secure enabled_input_methods $oldEnabled")
            else device.executeShellCommand("settings delete secure enabled_input_methods")
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }
}
