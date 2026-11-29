package com.nboard.ime

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException

class StickerCreationFeatureTest {
    @Test fun requestChangesDiscardStalePreviewAndDeleteItsFile() {
        val first = reduceStickerCreation(initialStickerCreationState().copy(mode = StickerCreationMode.AVATAR), StickerCreationAction.Generate)
        val second = reduceStickerCreation(first.state, StickerCreationAction.AvatarChanged(StickerAvatar(hair = 2)))
        val obsolete = File("/cache/obsolete.png")
        val result = reduceStickerCreation(second.state, StickerCreationAction.Generated(first.state.requestId, obsolete, null))
        assertNull(result.state.preview)
        assertEquals(listOf(StickerCreationEffect.DeletePreview(obsolete)), result.effects)
        assertFalse(result.state.busy)
    }

    @Test fun changingParametersDropsPreviewAndCleanupDoesNotChangeCurrentState() {
        val image = File("/cache/previous.png")
        val change = reduceStickerCreation(initialStickerCreationState().copy(preview = image), StickerCreationAction.Mode(StickerCreationMode.EMOJI_MIX))
        assertNull(change.state.preview)
        assertEquals(listOf(StickerCreationEffect.DeletePreview(image)), change.effects)
        assertEquals(change.state, reduceStickerCreation(change.state, StickerCreationAction.CleanupFinished).state)
    }

    @Test fun subjectCannotPreviewWithoutExplicitModelAndImportedSource() {
        val first = reduceStickerCreation(initialStickerCreationState(), StickerCreationAction.Generate)
        assertTrue(first.effects.isEmpty())
        assertTrue(first.state.status!!.contains("Install"))
        val second = reduceStickerCreation(first.state.copy(modelInstalled = true), StickerCreationAction.Generate)
        assertTrue(second.effects.isEmpty())
        assertTrue(second.state.status!!.contains("Choose"))
    }

    @Test fun promptRequiresHttpsImageEndpointAndExplicitAction() {
        assertFalse(validStickerEndpoint("http://api.example/v1/images/generations"))
        assertFalse(validStickerEndpoint("https://key@api.example/v1/images/generations"))
        assertFalse(validStickerEndpoint("https://api.example/v1/images/generations?token=secret"))
        assertTrue(validStickerEndpoint("https://api.example/v1/images/generations"))
        val input = initialStickerCreationState().copy(mode = StickerCreationMode.PROMPT,
            endpoint = "https://api.example/v1/images/generations", model = "image-model", prompt = "a bright cat")
        assertEquals(StickerCreationEffect.GenerateRemote(1, input.endpoint, input.model, input.prompt),
            reduceStickerCreation(input, StickerCreationAction.Generate).effects.single())
    }

    @Test fun credentialsDoNotRemainInStateAfterConfigurationSave() {
        val entered = reduceStickerCreation(initialStickerCreationState(), StickerCreationAction.KeyChanged("private-key")).state
        val update = reduceStickerCreation(entered.copy(endpoint = "https://api.example/v1/images/generations", model = "image-model"),
            StickerCreationAction.SaveConfiguration)
        assertEquals("", update.state.apiKeyInput)
        assertEquals(StickerCreationEffect.SaveConfiguration(1, "https://api.example/v1/images/generations",
            "image-model", "private-key"), update.effects.single())
        assertFalse(update.effects.single().toString().contains("private-key"))
        assertFalse(update.state.toString().contains("private-key"))
    }

    @Test fun reopeningLoadsSettingsWithTaggedResultAndNeverLoadsKeyIntoUi() {
        val opened = reduceStickerCreation(initialStickerCreationState(), StickerCreationAction.Open)
        assertEquals(StickerCreationEffect.LoadConfiguration(opened.state.requestId), opened.effects.single())
        val ready = reduceStickerCreation(opened.state, StickerCreationAction.Opened(opened.state.requestId,
            "https://api.example/v1/images/generations", "saved-model", true, true, null))
        assertEquals("saved-model", ready.state.model)
        assertTrue(ready.state.keySaved)
        assertTrue(ready.state.modelInstalled)
        assertEquals("", ready.state.apiKeyInput)
        val stale = reduceStickerCreation(ready.state, StickerCreationAction.Opened(0, "", "", false, false, null))
        assertEquals(ready.state, stale.state)
    }

    @Test fun clearingKeyRequiresExplicitSave() {
        val cleared = reduceStickerCreation(initialStickerCreationState().copy(keySaved = true), StickerCreationAction.ClearKey).state
        val saved = reduceStickerCreation(cleared, StickerCreationAction.SaveConfiguration)
        assertEquals(StickerCreationEffect.SaveConfiguration(saved.state.requestId, "", "", ""), saved.effects.single())
    }

    @Test fun invalidAvatarValuesAndMalformedProviderDataAreRejected() {
        assertFalse(validStickerEmoji("abc"))
        assertTrue(validStickerEmoji("🌸"))
        assertArrayEquals(byteArrayOf(1, 2, 3), parseStickerProviderImage("""{"data":[{"b64_json":"AQID"}]}"""))
        try {
            parseStickerProviderImage("""{"data":[{"b64_json":"!"}]}""")
            fail("Expected invalid base64 to fail")
        } catch (_: IOException) { }
    }

    @Test fun insertionRequiresAvailablePreview() {
        val action = reduceStickerCreation(initialStickerCreationState(), StickerCreationAction.Insert)
        assertTrue(action.effects.isEmpty())
        val preview = File("/cache/sticker.png")
        val insertion = reduceStickerCreation(initialStickerCreationState().copy(preview = preview), StickerCreationAction.Insert)
        assertEquals(StickerCreationEffect.InsertPreview(insertion.state.requestId, preview), insertion.effects.single())
    }
}
