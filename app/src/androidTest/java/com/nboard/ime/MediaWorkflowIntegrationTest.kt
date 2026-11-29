package com.nboard.ime

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Environment
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class MediaWorkflowIntegrationTest {
    @Test
    fun scanSurvivesDocumentPickerAndRequiresExplicitInsertion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val oldIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val oldEnabled = device.executeShellCommand("settings get secure enabled_input_methods").trim()
        val name = "nboard-local-scan-${System.nanoTime()}.png"
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/NboardTests")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }))
        var scenario: ActivityScenario<AutofillFixtureActivity>? = null
        fun click(text: String) = requireNotNull(device.wait(Until.findObject(By.text(text)), 5_000)) {
            "Missing visible control: $text"
        }.click()
        try {
            val bitmap = Bitmap.createBitmap(1000, 180, Bitmap.Config.ARGB_8888)
            try {
                Canvas(bitmap).apply {
                    drawColor(Color.WHITE)
                    drawText("LOCAL SCAN 123", 30f, 115f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.BLACK
                        textSize = 80f
                        typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    })
                }
                context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally { bitmap.recycle() }
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            device.executeShellCommand("ime enable ${context.packageName}/.NboardImeService")
            device.executeShellCommand("ime set ${context.packageName}/.NboardImeService")
            scenario = ActivityScenario.launch(Intent(context, AutofillFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            val message = requireNotNull(device.wait(Until.findObject(By.desc("Message")), 3_000))
            val originalText = message.text
            message.click()
            device.openKeyboardTool("Scan")
            click("Choose image")
            requireNotNull(device.wait(Until.findObject(By.desc("Show roots")), 3_000)).click()
            device.waitForIdle()
            val roots = device.findObject(UiSelector().resourceIdMatches(".*:id/roots_list"))
            assertTrue("Document roots did not open", roots.waitForExists(3_000))
            roots.getChild(UiSelector().resourceId("android:id/title").text("Recent")).click()
            device.waitForIdle()
            requireNotNull(device.wait(Until.findObject(By.descStartsWith(name)), 5_000)) {
                "Generated image was not offered by the document picker"
            }.click()
            assertTrue(device.wait(Until.hasObject(By.text("LOCAL SCAN 123")), 5_000))
            click("Use text")
            assertTrue(device.wait(Until.hasObject(By.desc("Message")), 3_000))
            assertEquals("Scan inserted without confirmation", originalText,
                requireNotNull(device.findObject(By.desc("Message"))).text)
            click("Insert scanned text")
            assertTrue(device.wait(Until.hasObject(By.desc("Message").text("LOCAL SCAN 123")), 3_000))
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-scan-inserted.png")
        } finally {
            device.pressBack()
            scenario?.close()
            device.pressHome()
            context.contentResolver.delete(uri, null, null)
            if (oldEnabled != "null" && oldEnabled.isNotBlank()) {
                device.executeShellCommand("settings put secure enabled_input_methods $oldEnabled")
            } else device.executeShellCommand("settings delete secure enabled_input_methods")
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }
}
