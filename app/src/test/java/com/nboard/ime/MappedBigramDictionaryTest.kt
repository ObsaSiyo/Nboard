package com.nboard.ime

import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.StandardOpenOption
import org.junit.Assert.assertEquals
import org.junit.Test

class MappedBigramDictionaryTest {
    @Test
    fun realBundledBigramsPreserveNextWordAndPrefixOrder() {
        val directory = File("src/main/assets/dictionaries")
        FileChannel.open(File(directory, "english_bigrams.txt").toPath(), StandardOpenOption.READ).use { channel ->
            val dictionary = MappedBigramDictionary(channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()))
            assertEquals(listOf("the", "a", "this"), dictionary.topMatches("of", "", 3).map { it.first })
            assertEquals(listOf("be", "buy", "build"), dictionary.topMatches("to", "b", 3).map { it.first })
            assertEquals(emptyList<String>(), dictionary.topMatches("notaword", "", 3).map { it.first })
        }
        FileChannel.open(File(directory, "french_bigrams.txt").toPath(), StandardOpenOption.READ).use { channel ->
            val dictionary = MappedBigramDictionary(channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()))
            assertEquals(listOf("voudrais", "pense", "suis"), dictionary.topMatches("je", "", 3).map { it.first })
            assertEquals(listOf("la", "ce", "une"), dictionary.topMatches("à", "", 3).map { it.first })
        }
    }

    @Test
    fun unicodeWordsAndFrequencyTiesDoNotLeakAcrossContexts() {
        val bytes = ("je suis 1000\nde la 900\nde l'été 800\nje vais 700\nje joue 700\n" +
            "à école 650\nde la 500\nje jardin 400\n").toByteArray(StandardCharsets.UTF_8)
        val dictionary = MappedBigramDictionary(ByteBuffer.wrap(bytes).asReadOnlyBuffer())
        assertEquals(listOf("joue", "jardin"), dictionary.topMatches("je", "j", 3).map { it.first })
        assertEquals(listOf("la", "l'été"), dictionary.topMatches("de", "l", 3).map { it.first })
        assertEquals(listOf("école"), dictionary.topMatches("à", "é", 3).map { it.first })
    }

    @Test
    fun outOfOrderSourceStillReturnsHighestFrequencyWords() {
        val bytes = "of this 10\nof the 100\nof a 90\n".toByteArray(StandardCharsets.UTF_8)
        val dictionary = MappedBigramDictionary(ByteBuffer.wrap(bytes))
        assertEquals(listOf("the", "a"), dictionary.topMatches("of", "", 2).map { it.first })
    }

}
