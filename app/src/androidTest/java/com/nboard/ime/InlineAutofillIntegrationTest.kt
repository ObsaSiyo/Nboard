package com.nboard.ime

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 30)
class InlineAutofillIntegrationTest {
    @Test
    fun fillsCredentialsAndClearsSuggestionsOnUnrelatedField() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val fixturePackage = instrumentation.targetContext.packageName
        val ime = "${instrumentation.targetContext.packageName}/.NboardImeService"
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
                "settings put secure autofill_service $fixturePackage/com.nboard.ime.AutofillFixtureService"
            )
            instrumentation.targetContext.startActivity(
                Intent(instrumentation.targetContext, AutofillFixtureActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            val username = requireNotNull(device.wait(Until.findObject(By.desc("Username")), 5_000)) {
                "Fixture login form did not open"
            }
            username.click()
            val suggestion = requireNotNull(device.wait(
                Until.findObject(By.desc("Fill Nboard test account")), 8_000
            )) { "Provider credential did not appear inline" }
            assertTrue(device.hasObject(By.res("com.nboard.ime", "inlineAutofillSuggestions")))
            device.takeScreenshot(File(instrumentation.targetContext.getExternalFilesDir(null), "inline-autofill.png"))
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
        } finally {
            device.pressHome()
            restore("autofill_service", oldAutofill)
            restore("enabled_input_methods", oldEnabled)
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }
}
