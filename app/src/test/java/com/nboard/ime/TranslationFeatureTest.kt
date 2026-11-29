package com.nboard.ime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TranslationFeatureTest {
    private val languages = listOf(TranslationLanguage("en", "English"), TranslationLanguage("es", "Spanish"),
        TranslationLanguage("fr", "French"))
    private val ready = TranslationState(languages = languages, installedModels = setOf("en", "es", "fr"), sourceText = "hello")

    @Test fun languageChangesAndEditsInvalidateInFlightResultsWithoutStartingTranslation() {
        val started = reduceTranslation(ready, TranslationAction.Translate)
        val request = started.effects.single() as TranslationEffect.Translate
        val changed = reduceTranslation(started.state, TranslationAction.SelectTarget("fr"))
        assertTrue(changed.effects.isEmpty())
        assertFalse(changed.state.translating)
        assertNull(reduceTranslation(changed.state, TranslationAction.Translated(request.revision, "hola")).state.preview)
        val edited = reduceTranslation(started.state, TranslationAction.EditSource("goodbye"))
        assertTrue(edited.effects.isEmpty())
        assertNull(reduceTranslation(edited.state, TranslationAction.Translated(request.revision, "hola")).state.preview)
        val swapped = reduceTranslation(started.state, TranslationAction.SwapLanguages)
        assertTrue(swapped.effects.isEmpty())
        assertNull(reduceTranslation(swapped.state, TranslationAction.TranslationFailed(request.revision)).state.error)
    }

    @Test fun modelManagementIsExplicitAndIgnoresStaleModelResults() {
        val initial = TranslationState()
        val first = reduceTranslation(initial, TranslationAction.RefreshModels)
        val second = reduceTranslation(first.state, TranslationAction.RefreshModels)
        assertEquals(second.state, reduceTranslation(second.state,
            TranslationAction.ModelsLoaded(first.state.modelRequest, languages, setOf("en", "es"))).state)
        val loaded = reduceTranslation(second.state,
            TranslationAction.ModelsLoaded(second.state.modelRequest, languages, setOf("en"))).state
        val download = reduceTranslation(loaded, TranslationAction.DownloadModels)
        assertEquals(setOf("es"), (download.effects.single() as TranslationEffect.Download).tags)
        val changed = reduceTranslation(download.state,
            TranslationAction.ModelsChanged(download.state.modelRequest, setOf("en", "es"), "Downloaded")).state
        assertTrue("es" in changed.installedModels)
        assertTrue(reduceTranslation(changed, TranslationAction.DeleteModel("en")).effects.isEmpty())
        assertEquals("es", (reduceTranslation(changed, TranslationAction.DeleteModel("es")).effects.single() as TranslationEffect.Delete).tag)
    }

    @Test fun previewDoesNotInsertWithoutExplicitActionAndUsesCapturedEditorGuard() = runBlocking {
        val translated = reduceTranslation(ready, TranslationAction.Translate)
        val shown = reduceTranslation(translated.state,
            TranslationAction.Translated(translated.state.revision, "hola"))
        assertTrue(shown.effects.isEmpty())
        assertEquals("hola", shown.state.preview)
        var captured = 0
        var inserted: Pair<FeatureEditorSnapshot, String>? = null
        val snapshot = FeatureEditorSnapshot(42, "before", "", "after")
        val ports = TranslationPorts(
            listModels = { languages to setOf("en", "es") }, downloadModels = { setOf("en", "es") },
            deleteModel = { setOf("en") }, translate = { _, _, _ -> "hola" },
            editor = FeatureEditorPorts(capture = { captured++; snapshot },
                insertText = { editor, text -> inserted = editor to text; false },
                insertMedia = { _, _ -> false }, pickImage = { null }, readClipboard = { null }),
            isCurrentPreview = { revision, text -> revision == shown.state.revision && text == shown.state.preview })
        val insert = reduceTranslation(shown.state, TranslationAction.InsertPreview).effects.single() as TranslationEffect.Insert
        assertEquals(0, captured)
        val result = runTranslationEffect(insert, ports) as TranslationAction.Inserted
        assertEquals(snapshot to "hola", inserted)
        assertFalse(result.success)
        assertNotNull(reduceTranslation(shown.state, result).state.error)
        assertNull(reduceTranslation(shown.state, TranslationAction.EditSource("new")).state.preview)
        val stale = ports.copy(isCurrentPreview = { _, _ -> false })
        assertEquals(TranslationAction.Inserted(insert.revision, false), runTranslationEffect(insert, stale))
        assertEquals(1, captured)
    }

    @Test fun missingModelsNeverTranslateOrDownloadWithoutRequest() {
        val state = ready.copy(installedModels = setOf("en"))
        val denied = reduceTranslation(state, TranslationAction.Translate)
        assertTrue(denied.effects.isEmpty())
        assertNotNull(denied.state.error)
        assertTrue(reduceTranslation(state, TranslationAction.SelectTarget("fr")).effects.isEmpty())
    }
}
