package com.nboard.ime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import javax.crypto.AEADBadTagException

class DictionarySyncFeatureTest {
    @Test fun wrongPassphraseAndTamperedCiphertextNeverDecode() {
        val source = DictionaryData(words = mapOf("bonjour" to 3), replacements = mapOf("brb" to "be right back"))
        val encrypted = encryptDictionary(source, "a strong independent passphrase")
        assertEquals(source, decryptDictionary(encrypted, "a strong independent passphrase"))
        try {
            decryptDictionary(encrypted, "a different independent passphrase")
            fail("Wrong passphrase accepted")
        } catch (_: AEADBadTagException) { }
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
        try {
            decryptDictionary(encrypted, "a strong independent passphrase")
            fail("Tampered ciphertext accepted")
        } catch (_: AEADBadTagException) { }
    }

    @Test fun divergentEditsNeedExplicitDecision() {
        val original = DictionaryData(replacements = mapOf("brb" to "be right back"))
        val local = original.copy(replacements = mapOf("brb" to "return soon"))
        val remote = original.copy(replacements = mapOf("brb" to "back shortly"))
        val unresolved = mergeDictionary(original, local, remote)
        assertEquals(listOf(DictionaryConflict("Text replacements", "brb")), unresolved.conflicts)
        assertEquals("return soon", mergeDictionary(original, local, remote, true).data.replacements["brb"])
        assertEquals("back shortly", mergeDictionary(original, local, remote, false).data.replacements["brb"])
    }

    @Test fun resetAndDeletedShortcutsDoNotResurrect() {
        val baseline = DictionaryData(words = mapOf("private" to 5), bigrams = mapOf("a|private" to 3),
            replacements = mapOf("old" to "old phrase"))
        val deletedLocal = DictionaryData()
        val result = mergeDictionary(baseline, deletedLocal, baseline)
        assertEquals(DictionaryData(), result.data)
        assertTrue(result.conflicts.isEmpty())
        val deletedRemote = mergeDictionary(baseline, baseline, DictionaryData())
        assertEquals(DictionaryData(), deletedRemote.data)
        assertTrue(deletedRemote.conflicts.isEmpty())
        val editedRemote = baseline.copy(words = mapOf("private" to 9))
        assertEquals(DictionaryConflict("Learned words", "private"),
            mergeDictionary(baseline, deletedLocal, editedRemote).conflicts.single())
    }

    @Test fun etagRaceDoesNotApplyOrAdvanceBaseline() = runBlocking {
        val original = DictionaryLocal(DictionaryData(words = mapOf("bonjour" to 2)), DictionaryData())
        var applied = false
        var etagSeen: String? = null
        val ports = DictionarySyncPorts(
            capture = { original }, apply = { _, _ -> applied = true; true },
            read = { WebDavRead.Found(encryptDictionary(DictionaryData(), "independent password phrase"), "\"revision-1\"") },
            write = { _, _, etag -> etagSeen = etag; WebDavWrite.PRECONDITION_FAILED },
            savedPassword = { "webdav-password" }, saveSettings = { _, _, _ -> fail("Saved settings on failed PUT") }
        )
        val action = runDictionarySyncEffect(DictionarySyncEffect.Execute(1,
            DictionarySyncConfig("https://example.org/sync.enc", "person", ""), "independent password phrase"), ports)
        assertEquals("\"revision-1\"", etagSeen)
        assertFalse(applied)
        assertTrue((action as DictionarySyncAction.Completed).message.contains("changed during upload"))
    }

    @Test fun staleRequestResultsDoNotReplaceActiveConflict() {
        val state = DictionarySyncState(request = 3, busy = true)
        assertEquals(state, reduceDictionarySync(state, DictionarySyncAction.Completed(2, "stale")).state)
    }
}
