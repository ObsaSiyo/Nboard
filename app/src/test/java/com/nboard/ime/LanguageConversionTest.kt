package com.nboard.ime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class LanguageConversionTest {
    private val snapshot = FeatureEditorSnapshot(3, "before", "", "after")

    @Test fun pinyinAndRomajiChooseInstalledDictionaryCandidates() {
        val chinese = conversionCandidates(LanguageModelKind.CHINESE, "nihao") { reading, _ ->
            if (reading == "nihao") listOf("你好") else if (reading == "ni") listOf("你") else emptyList()
        }
        assertEquals(LanguageCandidate("你好", 5, "nihao"), chinese.first())
        val japanese = conversionCandidates(LanguageModelKind.JAPANESE, "nihongo") { reading, _ ->
            if (reading == "にほんご") listOf("日本語") else emptyList()
        }
        assertEquals(LanguageCandidate("日本語", 7, "にほんご"), japanese.first())
        assertEquals("がっこう", romajiToKana("gakkou"))
        assertEquals("しんよう", romajiToKana("shin'you"))
        assertEquals("lv", normalizePinyin("lü4"))
        assertEquals("lv", normalizePinyin("lu:4"))
    }

    @Test fun prefixSelectionConsumesRomajiCharactersNotKanaCharacters() {
        val candidates = conversionCandidates(LanguageModelKind.JAPANESE, "nihongoz") { reading, _ ->
            if (reading == "にほんご") listOf("日本語") else emptyList()
        }
        assertEquals(7, candidates.first().consumed)
        val state = LanguageState(installed = setOf("ja"), selectedId = "ja", preedit = "nihongoz",
            editor = snapshot, candidates = candidates)
        assertEquals("日本語z", (reduceLanguage(state, LanguageAction.Choose(candidates.first()))
            .effects.single() as LanguageEffect.Insert).text)
    }

    @Test fun parsersReadRealFormatsAndRejectIrrelevantLines() {
        val chinese = mutableListOf<Pair<String, String>>()
        parseCedict(ByteArrayInputStream("# comment\n中國 中国 [Zhong1 guo2] /China/\n".toByteArray())) { key, value, _ ->
            chinese += key to value
        }
        assertEquals(listOf("zhongguo" to "中国", "zhongguo" to "中國"), chinese)
        val japanese = mutableListOf<Pair<String, String>>()
        val xml = "<?xml version=\"1.0\"?><JMdict><entry><k_ele><keb>日本語</keb></k_ele>" +
            "<r_ele><reb>にほんご</reb></r_ele></entry></JMdict>"
        parseJmdict(ByteArrayInputStream(xml.toByteArray())) { key, value, _ -> japanese += key to value }
        assertTrue(("にほんご" to "日本語") in japanese)
        val restricted = mutableListOf<Pair<String, String>>()
        val restrictedXml = "<JMdict><entry><k_ele><keb>紙</keb></k_ele><k_ele><keb>神</keb></k_ele>" +
            "<r_ele><reb>かみ</reb><re_restr>紙</re_restr></r_ele></entry></JMdict>"
        parseJmdict(ByteArrayInputStream(restrictedXml.toByteArray())) { key, value, _ ->
            restricted += key to value
        }
        assertTrue(("かみ" to "紙") in restricted)
        assertFalse(("かみ" to "神") in restricted)
        val latin = mutableListOf<Pair<String, String>>()
        parseLatinWords(ByteArrayInputStream("casa 500\n# comment\nmañana\t12\n".toByteArray())) { key, value, _ ->
            latin += key to value
        }
        assertEquals(listOf("casa" to "casa", "mañana" to "mañana"), latin)
    }

    @Test fun malformedUnboundedWordListLineIsRejected() {
        try {
            parseLatinWords(ByteArrayInputStream(("a".repeat(300) + "\n").toByteArray())) { _, _, _ -> }
            org.junit.Assert.fail("Oversized input must not be buffered")
        } catch (_: IllegalArgumentException) {
            return
        }
    }

    @Test fun staleLookupAndSelectionCannotMutateNewEditor() {
        val initial = LanguageState(installed = setOf("zh"), selectedId = "zh")
        val typed = reduceLanguage(initial, LanguageAction.Type("ni", snapshot)).state
        val stale = reduceLanguage(typed, LanguageAction.Type("hao", snapshot)).state
        assertTrue(reduceLanguage(stale, LanguageAction.Results(typed.generation,
            listOf(LanguageCandidate("你", 2, "ni")))).state.candidates.isEmpty())
        val result = reduceLanguage(stale, LanguageAction.Results(stale.generation,
            listOf(LanguageCandidate("你好", 5, "nihao")))).state
        assertFalse(reduceLanguage(result, LanguageAction.Choose(LanguageCandidate("别", 5, "nihao"))).state.busy)
        val chosen = reduceLanguage(result, LanguageAction.Choose(result.candidates.first())).state
        assertTrue(chosen.busy)
        assertEquals("nihao", reduceLanguage(chosen, LanguageAction.Inserted(chosen.generation - 1, true)).state.preedit)
        assertTrue(reduceLanguage(chosen, LanguageAction.ContextChanged).state.preedit.isEmpty())
    }

    @Test fun failedModelUpdatePreservesExistingInstallation() {
        val state = LanguageState(installed = setOf("ja"), selectedId = "ja")
        val downloading = reduceLanguage(state, LanguageAction.Download("ja")).state
        val failed = reduceLanguage(downloading,
            LanguageAction.ModelChanged(downloading.modelRequestId, "ja", null, "Download failed")).state
        assertTrue(failed.active)
        assertEquals("ja", failed.selectedId)
    }
    @Test fun editorChangeDoesNotCancelAnInFlightModelOperation() {
        val first = reduceLanguage(initialLanguageState(), LanguageAction.Download("zh")).state
        val editorChanged = reduceLanguage(first, LanguageAction.ContextChanged).state
        assertTrue(editorChanged.busy)
        assertEquals("zh", editorChanged.pendingModelId)
        assertTrue(editorChanged.preedit.isEmpty())
        assertTrue(reduceLanguage(editorChanged, LanguageAction.Download("zh")).effects.isEmpty())
        assertTrue(reduceLanguage(editorChanged, LanguageAction.Delete("zh")).effects.isEmpty())
        val stale = reduceLanguage(editorChanged,
            LanguageAction.ModelChanged(first.modelRequestId + 1, "zh", true, "stale")).state
        assertEquals(editorChanged, stale)
        val completed = reduceLanguage(editorChanged,
            LanguageAction.ModelChanged(first.modelRequestId, "zh", true, "installed")).state
        assertFalse(completed.busy)
        assertTrue("zh" in completed.installed)
        assertTrue(completed.preedit.isEmpty())
        assertEquals(null, completed.pendingModelId)
    }

    @Test fun lookupAndDeleteFailuresBecomeActions() = runBlocking {
        val ports = LanguagePorts(
            lookup = { _, _, _, _ -> throw IllegalStateException("broken SQLite") },
            install = { throw AssertionError("unexpected install") },
            delete = { throw IllegalStateException("storage unavailable") },
            insert = { _, _, _ -> throw AssertionError("unexpected insertion") },
            saveSources = { throw AssertionError("unexpected save") },
            saveSelection = { throw AssertionError("unexpected selection save") }
        )
        val lookup = runLanguageEffect(LanguageEffect.Lookup(9, DEFAULT_LANGUAGE_MODELS.first(), "ni"), ports)
        assertEquals(LanguageAction.LookupFailed(9), lookup)
        val remove = runLanguageEffect(LanguageEffect.Remove(4, "zh"), ports)
        assertEquals(LanguageAction.ModelChanged(4, "zh", null, "Could not delete dictionary."), remove)
    }

    @Test fun additionalLatinSourcesRequireAttributionAndSupportMultipleLanguages() {
        var state = initialLanguageState()
        state = reduceLanguage(state, LanguageAction.CustomCode("nl")).state
        state = reduceLanguage(state, LanguageAction.CustomUrl("https://example.org/nl.txt.gz")).state
        state = reduceLanguage(state, LanguageAction.AddLatinSource).state
        assertEquals(DEFAULT_LANGUAGE_MODELS.size, state.sources.size)
        state = reduceLanguage(state, LanguageAction.CustomAttribution("Licensed corpus © author")).state
        state = reduceLanguage(state, LanguageAction.CustomLicense("https://example.org/license")).state
        state = reduceLanguage(state, LanguageAction.AddLatinSource).state
        assertEquals("nl", state.sources.last().id)
        assertTrue(state.busy)
        assertTrue(reduceLanguage(state, LanguageAction.Download("nl")).effects.isEmpty())
        state = reduceLanguage(state, LanguageAction.SourcesSaved(state.sourceRequestId, true)).state
        assertFalse(state.busy)
        state = reduceLanguage(state, LanguageAction.CustomCode("sv")).state
        state = reduceLanguage(state, LanguageAction.AddLatinSource).state
        state = reduceLanguage(state, LanguageAction.SourcesSaved(state.sourceRequestId, true)).state
        assertEquals(DEFAULT_LANGUAGE_MODELS.map { it.id }.toSet() + setOf("nl", "sv"),
            state.sources.map { it.id }.toSet())
    }

    @Test fun sourcePersistenceFailureRestoresPreviousConfigurationAcrossEditorSwitch() {
        var state = initialLanguageState()
        state = reduceLanguage(state, LanguageAction.CustomCode("nl")).state
        state = reduceLanguage(state, LanguageAction.CustomUrl("https://example.org/nl.txt.gz")).state
        state = reduceLanguage(state, LanguageAction.CustomAttribution("Example corpus, CC BY")).state
        state = reduceLanguage(state, LanguageAction.CustomLicense("https://example.org/license")).state
        val pending = reduceLanguage(state, LanguageAction.AddLatinSource)
        assertEquals(LanguageEffect.SaveSources(pending.state.sourceRequestId, pending.state.sources), pending.effects.single())
        val changed = reduceLanguage(pending.state, LanguageAction.ContextChanged).state
        assertTrue(changed.busy)
        val failed = reduceLanguage(changed, LanguageAction.SourcesSaved(changed.sourceRequestId, false)).state
        assertEquals(DEFAULT_LANGUAGE_MODELS, failed.sources)
        assertFalse(failed.busy)
    }

    @Test fun selectedLanguagePersistsAcrossEditorChangesAndDeletionClearsIt() {
        val installed = setOf("zh", "ja")
        assertEquals("zh", initialLanguageState(installed, selectedId = "zh").selectedId)
        assertEquals("", initialLanguageState(emptySet(), selectedId = "zh").selectedId)
        val selection = reduceLanguage(initialLanguageState(installed), LanguageAction.SelectModel("ja"))
        val selectionSave = selection.effects.single() as LanguageEffect.SaveSelection
        assertEquals("ja", selectionSave.id)
        val changed = reduceLanguage(selection.state, LanguageAction.ContextChanged).state
        assertTrue(changed.busy)
        assertEquals("ja", changed.selectedId)
        val saved = reduceLanguage(changed, LanguageAction.SelectionSaved(selectionSave.requestId, true)).state
        assertFalse(saved.busy)
        assertEquals("ja", saved.selectedId)
        val deleting = reduceLanguage(saved, LanguageAction.Delete("ja")).state
        val deleted = reduceLanguage(deleting,
            LanguageAction.ModelChanged(deleting.modelRequestId, "ja", false, "deleted"))
        val clear = deleted.effects.single() as LanguageEffect.SaveSelection
        assertEquals("", clear.id)
        assertTrue(deleted.state.busy)
        val persisted = reduceLanguage(deleted.state, LanguageAction.SelectionSaved(clear.requestId, true)).state
        assertEquals("", persisted.selectedId)
        assertFalse(persisted.busy)
        assertEquals(setOf("zh"), persisted.installed)
    }

    @Test fun failedSelectedLanguagePersistenceRestoresInstalledPreviousChoice() {
        val state = initialLanguageState(setOf("zh", "ja"), selectedId = "zh")
        val pending = reduceLanguage(state, LanguageAction.SelectModel("ja")).state
        val failed = reduceLanguage(pending,
            LanguageAction.SelectionSaved(pending.selectionRequestId, false)).state
        assertEquals("zh", failed.selectedId)
        assertFalse(failed.busy)
    }

    @Test fun nonComposingKeysFlushPreeditWithoutLosingPunctuationDigitsOrEmoji() {
        for (input in listOf(".", "3", "-", "🙂", "!?", "-".repeat(20), "\n")) {
            var state = LanguageState(installed = setOf("zh"), selectedId = "zh", preedit = "ni",
                editor = snapshot, candidates = listOf(LanguageCandidate("你", 2, "ni")))
            var effect: LanguageEffect.Insert? = null
            val adapter = languageInputAdapter({ state }, { snapshot }) { action ->
                val transition = reduceLanguage(state, action)
                state = transition.state
                effect = transition.effects.single() as LanguageEffect.Insert
            }
            assertTrue("Input should be consumed: $input", adapter.type(input))
            assertEquals("你" + (if (input == "\n") "" else input), effect!!.text)
        }
    }

    @Test fun changedEditorDropsStalePreeditWithoutConsumingNewInput() {
        var state = LanguageState(installed = setOf("zh"), selectedId = "zh",
            preedit = "ni", editor = snapshot)
        val changed = snapshot.copy(before = "other")
        val adapter = languageInputAdapter({ state }, { changed }) { action ->
            state = reduceLanguage(state, action).state
        }
        assertFalse(adapter.type("9"))
        assertTrue(state.preedit.isEmpty())
    }

}
