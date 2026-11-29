package com.nboard.ime

import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.ContextThemeWrapper
import android.view.View
import android.view.inspector.WindowInspector
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class RenderingReuseIntegrationTest {
    @Test
    fun reusesUnchangedPresentationWithoutLosingNewContentOrThemeUpdates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val ime = "${context.packageName}/.NboardImeService"
        val otherIme = device.executeShellCommand("ime list -s").lineSequence().map(String::trim)
            .first { '/' in it && it != ime }
        val oldIme = device.executeShellCommand("settings get secure default_input_method").trim()
        val oldEnabled = device.executeShellCommand("settings get secure enabled_input_methods").trim()
        var scenario: ActivityScenario<AutofillFixtureActivity>? = null
        var restore: (() -> Unit)? = null
        val sharedPrefix = "Same clipboard preview ".repeat(3)
        val currentPayload = sharedPrefix + "new payload"
        try {
            device.executeShellCommand("ime enable $otherIme")
            device.executeShellCommand("ime set $otherIme")
            device.executeShellCommand("ime enable $ime")
            device.executeShellCommand("ime set $ime")
            scenario = ActivityScenario.launch(Intent(context, AutofillFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            requireNotNull(device.wait(Until.findObject(By.desc("Message")), 3_000)).click()
            assertTrue(device.wait(Until.hasObject(By.res(context.packageName, "spaceButton")), 5_000))
            instrumentation.runOnMainSync {
                val service = WindowInspector.getGlobalWindowViews().asSequence()
                    .flatMap { root -> generateSequence(root.context) { (it as? ContextWrapper)?.baseContext } }
                    .filterIsInstance<NboardImeService>().first()
                val originalContext = service.keyboardUiContext
                val originalText = service.latestClipboardText
                val originalUri = service.latestClipboardImageUri
                val originalMime = service.latestClipboardImageMimeType
                val originalPreview = service.latestClipboardImagePreview
                val originalTime = service.latestClipboardAtMs
                val originalDismissed = service.latestClipboardDismissed
                restore = {
                    service.keyboardUiContext = originalContext
                    service.isEmojiMode = false
                    service.isEmojiSearchMode = false
                    service.emojiSearchInput.text?.clear()
                    service.latestClipboardText = originalText
                    service.latestClipboardImageUri = originalUri
                    service.latestClipboardImageMimeType = originalMime
                    service.latestClipboardImagePreview = originalPreview
                    service.latestClipboardAtMs = originalTime
                    service.latestClipboardDismissed = originalDismissed
                    service.renderKeyRows()
                    service.renderEmojiGrid()
                    service.refreshUi()
                }
                fun letterKey(): Button {
                    val matches = ArrayList<View>()
                    service.keyboardRoot.findViewsWithText(matches, "q", View.FIND_VIEWS_WITH_TEXT)
                    return matches.filterIsInstance<Button>().first { it.text.toString().equals("q", ignoreCase = true) }
                }
                service.latestClipboardText = sharedPrefix + "old payload"
                service.latestClipboardImageUri = null
                service.latestClipboardImagePreview = null
                service.latestClipboardAtMs = System.currentTimeMillis()
                service.latestClipboardDismissed = false
                service.refreshUi()
                val key = letterKey()
                val icon = service.aiModeButton.drawable
                val clipboardIcon = service.recentClipboardChip.compoundDrawablesRelative[0]
                repeat(100) {
                    service.renderKeyRows()
                    service.refreshUi()
                }
                assertSame("Unchanged typing keys must not be rebuilt", key, letterKey())
                assertSame("Unchanged mode icons must not be reallocated", icon, service.aiModeButton.drawable)
                assertSame(clipboardIcon, service.recentClipboardChip.compoundDrawablesRelative[0])
                val previewText = service.recentClipboardChip.text.toString()
                service.latestClipboardText = currentPayload
                service.renderRecentClipboardRow()
                assertEquals(previewText, service.recentClipboardChip.text.toString())
                assertSame(clipboardIcon, service.recentClipboardChip.compoundDrawablesRelative[0])

                service.latestClipboardText = null
                service.latestClipboardImageUri = Uri.parse("content://com.nboard.ime.rendering/preview")
                service.renderRecentClipboardRow()
                val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
                service.latestClipboardImagePreview = bitmap
                service.renderRecentClipboardRow()
                assertSame(bitmap, (service.recentClipboardChip.compoundDrawablesRelative[0] as BitmapDrawable).bitmap)
                assertEquals("Paste recent clipboard image", service.recentClipboardChip.contentDescription)

                service.toggleEmojiMode()
                service.isEmojiSearchMode = true
                val firstEmoji = service.allEmojiCatalog.first()
                service.emojiSearchInput.setText(firstEmoji)
                service.renderEmojiSuggestions()
                val suggestion = service.emojiMostUsedRow.getChildAt(0)
                val recent = service.emojiRecentColumn.getChildAt(0)
                assertEquals(firstEmoji, (suggestion as Button).text.toString())
                repeat(100) {
                    service.renderEmojiGrid()
                    service.renderEmojiSuggestions()
                }
                assertSame(suggestion, service.emojiMostUsedRow.getChildAt(0))
                assertSame(recent, service.emojiRecentColumn.getChildAt(0))
                val nextEmoji = service.allEmojiCatalog.last()
                service.emojiSearchInput.setText(nextEmoji)
                service.renderEmojiSuggestions()
                assertEquals(nextEmoji, (service.emojiMostUsedRow.getChildAt(0) as Button).text.toString())
                val oldSuggestion = service.emojiMostUsedRow.getChildAt(0)
                val oldPreview = service.recentClipboardChip.compoundDrawablesRelative[0]
                service.keyboardUiContext = ContextThemeWrapper(originalContext, originalContext.theme)
                service.renderKeyRows()
                service.renderEmojiGrid()
                service.refreshUi()
                assertNotSame(key, letterKey())
                assertNotSame(recent, service.emojiRecentColumn.getChildAt(0))
                assertNotSame(oldSuggestion, service.emojiMostUsedRow.getChildAt(0))
                assertNotSame(oldPreview, service.recentClipboardChip.compoundDrawablesRelative[0])

                service.latestClipboardText = currentPayload
                service.latestClipboardImageUri = null
                service.latestClipboardImagePreview = null
                service.toggleEmojiMode()
            }
            requireNotNull(device.wait(Until.findObject(By.res(context.packageName, "recentClipboardChip")), 3_000)).click()
            assertTrue("A reused preview must paste the current payload, not the previous one",
                device.wait(Until.hasObject(By.desc("Message").text(currentPayload)), 3_000))
            device.executeShellCommand("screencap -p /data/local/tmp/nboard-rendering-reuse.png")
        } finally {
            instrumentation.runOnMainSync { restore?.invoke() }
            scenario?.close()
            device.pressHome()
            if (oldEnabled != "null" && oldEnabled.isNotBlank()) {
                device.executeShellCommand("settings put secure enabled_input_methods $oldEnabled")
            } else device.executeShellCommand("settings delete secure enabled_input_methods")
            if (oldIme != "null" && oldIme.isNotBlank()) device.executeShellCommand("ime set $oldIme")
        }
    }
}
