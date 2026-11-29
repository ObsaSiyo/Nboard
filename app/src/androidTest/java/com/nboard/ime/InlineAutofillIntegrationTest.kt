package com.nboard.ime

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 30)
class InlineAutofillIntegrationTest {
    private fun withFixture(block: (UiDevice, File) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val context = instrumentation.targetContext
        val ime = "${context.packageName}/.NboardImeService"
        val oldIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val oldEnabled = device.executeShellCommand("settings get secure enabled_input_methods").trim()
        val oldAutofill = device.executeShellCommand("settings get secure autofill_service").trim()
        fun restore(key: String, value: String) {
            if (value == "null" || value.isBlank()) device.executeShellCommand("settings delete secure $key")
            else device.executeShellCommand("settings put secure $key $value")
        }
        try {
            device.executeShellCommand("ime enable $ime")
            device.executeShellCommand("ime set $ime")
            device.executeShellCommand(
                "settings put secure autofill_service ${context.packageName}/com.nboard.ime.AutofillFixtureService"
            )
            context.startActivity(
                Intent(context, AutofillFixtureActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            block(device, requireNotNull(context.getExternalFilesDir(null)))
        } finally {
            device.pressHome()
            restore("autofill_service", oldAutofill)
            restore("enabled_input_methods", oldEnabled)
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }

    /** A cold IME start can miss the first inline request; refocusing is what a user would do. */
    private fun focusUntilChip(device: UiDevice, field: String, other: String, chip: String): UiObject2 {
        requireNotNull(device.wait(Until.findObject(By.desc(field)), 5_000)) { "Fixture did not open" }.click()
        var found = device.wait(Until.findObject(By.desc(chip)), 8_000)
        if (found == null) {
            requireNotNull(device.findObject(By.desc(other))).click()
            requireNotNull(device.findObject(By.desc(field))).click()
            found = device.wait(Until.findObject(By.desc(chip)), 8_000)
        }
        return requireNotNull(found) { "$chip did not appear inline" }
    }

    @Test
    fun fillsCredentialsAndClearsSuggestionsOnUnrelatedField() = withFixture { device, files ->
        val suggestion = focusUntilChip(device, "Username", "Message", "Fill Nboard test account")
        assertTrue(device.hasObject(By.res("com.nboard.ime", "inlineAutofillSuggestions")))
        device.takeScreenshot(File(files, "inline-autofill.png"))
        suggestion.click()
        assertTrue(device.wait(Until.hasObject(By.text("nboard-test-user")), 3_000))
        assertEquals("test-only-secret", requireNotNull(device.findObject(By.desc("Password"))).text)
        val message = requireNotNull(device.findObject(By.desc("Message")))
        val originalMessage = message.text
        message.click()
        assertTrue("Credential leaked into unrelated field", device.wait(
            Until.gone(By.res("com.nboard.ime", "inlineAutofillSuggestions")), 3_000
        ))
        assertEquals(originalMessage, requireNotNull(device.findObject(By.desc("Message"))).text)
    }

    @Test
    fun suggestionsReturnAfterAToolPanelIsOpenedAndClosed() = withFixture { device, _ ->
        focusUntilChip(device, "Username", "Message", "Fill Nboard test account")
        requireNotNull(device.wait(Until.findObject(By.desc("Tools")), 3_000)).click()
        requireNotNull(device.wait(Until.findObject(By.text("Close")), 3_000)).click()
        assertTrue("Chip did not return after closing the tools panel",
            device.wait(Until.hasObject(By.desc("Fill Nboard test account")), 5_000))
    }
}
