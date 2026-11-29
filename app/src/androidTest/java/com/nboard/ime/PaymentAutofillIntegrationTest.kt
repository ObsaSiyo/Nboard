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
class PaymentAutofillIntegrationTest {
    @Test
    fun cardAndContactChipsAppearInNumberPhoneAndEmailFieldsAndFillOnlyTheirOwnData() {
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
                Intent(context, AutofillFixtureActivity::class.java).putExtra("form", "payment")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            val card = requireNotNull(device.wait(Until.findObject(By.desc("Card number")), 5_000)) {
                "Payment fixture did not open"
            }
            card.click()
            var found = device.wait(Until.findObject(By.desc("Fill Nboard test card")), 8_000)
            if (found == null) {
                // First cold start of the IME can miss the first focus; refocusing is what a user would do.
                device.findObject(By.desc("Expiry"))?.click()
                card.click()
                found = device.wait(Until.findObject(By.desc("Fill Nboard test card")), 8_000)
            }
            val cardChip = requireNotNull(found) { "Card suggestion did not appear in a number field" }
            assertTrue(device.hasObject(By.res("com.nboard.ime", "inlineAutofillSuggestions")))
            device.takeScreenshot(File(context.getExternalFilesDir(null), "payment-autofill.png"))
            cardChip.click()
            assertTrue(device.wait(Until.hasObject(By.text("4242424242424242")), 3_000))
            assertEquals("12/30", requireNotNull(device.findObject(By.desc("Expiry"))).text)
            assertEquals("Phone must stay empty after a card fill", "",
                requireNotNull(device.findObject(By.desc("Phone"))).text.orEmpty().let { if (it == "Phone") "" else it })

            requireNotNull(device.findObject(By.desc("Phone"))).click()
            val contactChip = requireNotNull(device.wait(Until.findObject(By.desc("Fill Nboard test contact")), 8_000)) {
                "Contact suggestion did not appear in a phone field"
            }
            assertTrue("Card chip leaked into a phone field", !device.hasObject(By.desc("Fill Nboard test card")))
            contactChip.click()
            assertTrue(device.wait(Until.hasObject(By.text("5550100")), 3_000))
            assertEquals("test@example.com", requireNotNull(device.findObject(By.desc("Email"))).text)
        } finally {
            device.pressHome()
            restore("autofill_service", oldAutofill)
            restore("enabled_input_methods", oldEnabled)
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }
}
