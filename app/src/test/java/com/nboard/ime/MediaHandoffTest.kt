package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class MediaHandoffTest {
    private val source = EditorTarget("chat.app", 7, 1)
    private val other = EditorTarget("other.app", 7, 1)
    private val picker = EditorTarget("documents.app", 2, 1)
    private val preview = EditorTarget("keyboard.app", 0, 1)

    @Test fun acquisitionSurvivesPickerButIsOnlyAvailableInOriginalEditor() {
        val handoff = MediaHandoff("keyboard.app")
        val request = handoff.begin(source)
        handoff.editorChanged(picker)
        val text = MediaValue.Text("scanned text")
        handoff.accept(request, text)
        handoff.editorChanged(preview)
        assertNull(handoff.readyFor(preview))
        assertNull(handoff.readyFor(other))
        assertEquals(text, handoff.readyFor(source))
        handoff.complete(source)
        assertNull(handoff.readyFor(source))
    }

    @Test fun changingEditorsAfterAResultDiscardsIt() {
        val handoff = MediaHandoff("keyboard.app")
        handoff.accept(handoff.begin(source), MediaValue.Text("private scan"))
        handoff.editorChanged(other)
        assertNull(handoff.readyFor(source))
    }

    @Test fun lateResultsCannotReplaceANewerRequest() {
        val handoff = MediaHandoff("keyboard.app")
        val old = handoff.begin(source)
        val current = handoff.begin(other)
        assertFalse(handoff.accept(old, MediaValue.Text("old")))
        handoff.cancel(old)
        handoff.accept(current, MediaValue.Text("new"))
        assertEquals(MediaValue.Text("new"), handoff.readyFor(other))
    }

    @Test fun cancelledRequestsRejectLateResultsAndChangedFieldTypes() {
        val handoff = MediaHandoff("keyboard.app")
        val request = handoff.begin(source)
        handoff.cancel(request)
        assertFalse(handoff.accept(request, MediaValue.Text("late")))
        handoff.accept(handoff.begin(source), MediaValue.Text("safe"))
        assertNull(handoff.readyFor(source.copy(inputType = 129)))
        assertNull(handoff.readyFor(source.copy(fieldId = 8)))
    }
}
