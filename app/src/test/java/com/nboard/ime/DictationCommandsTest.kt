package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DictationCommandsTest {
    @Test fun partialResultsNeverExecuteCommands() {
        assertEquals(DictationResult.Text("delete last word"), DictationCommands.parse("delete last word", "en-US", false, true))
        assertEquals(DictationResult.Text("undo"), DictationCommands.parse("undo", "en-US", true, false))
    }

    @Test fun finalCommandsRequireExplicitWholeUtterance() {
        assertEquals(DictationResult.DeleteLastWord, DictationCommands.parse("delete last word", "en-US", true, true))
        assertEquals(DictationResult.Select("hello world"), DictationCommands.parse("select phrase hello world", "en-US", true, true))
        assertEquals(DictationResult.Delete("bonjour"), DictationCommands.parse("supprime bonjour", "fr-FR", true, true))
        assertEquals(DictationResult.Text("please undo"), DictationCommands.parse("please undo", "en-US", true, true))
    }

    @Test fun languageAndRecognizerFormattingDoNotInventCommands() {
        assertEquals(DictationResult.Undo, DictationCommands.parse("Undo.", "en-US", true, true))
        assertEquals(DictationResult.Text("undo period"), DictationCommands.parse("undo period", "de-DE", true, true))
    }

    @Test fun punctuationEmojiAndLineBreakAreLocalFormatting() {
        assertEquals("Hello, world.\n😊", DictationCommands.format("Hello comma world period new line smiley emoji", false))
        assertEquals("Bonjour, toi!\n❤️", DictationCommands.format("Bonjour virgule toi point d'exclamation nouvelle ligne emoji coeur", true))
    }

    @Test fun editsRequireBoundedPhraseAtCursor() {
        assertEquals(5, DictationCommands.suffixToEdit("say hello", "hello"))
        assertNull(DictationCommands.suffixToEdit("say shello", "hello"))
        assertNull(DictationCommands.suffixToEdit("hello there", "hello"))
        assertEquals(6, DictationCommands.lastWordLength("hello world "))
    }
}
