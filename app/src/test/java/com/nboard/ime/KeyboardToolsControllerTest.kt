package com.nboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KeyboardToolsControllerTest {
    private val source = EditorTarget("chat.app", 7, 1)

    @Test fun pickerRoundTripNeverInsertsBeforeUserConfirmation() {
        val host = RecordingHost(source)
        val controller = KeyboardToolsController(host) {}
        host.refresh = controller::updateVisibility
        controller.tool(KeyboardTool.SCAN)
        val picker = EditorTarget("documents.app", 4, 1)
        host.environment = host.environment.copy(target = picker)
        controller.onStartInput(picker)
        host.result!!(MediaValue.Text("local scan"))
        host.environment = host.environment.copy(target = source)
        controller.onStartInput(source)
        assertTrue(host.inserted.isEmpty())
        controller.tool(KeyboardTool.CONFIRM_MEDIA)
        assertEquals(listOf("local scan"), host.inserted)
        controller.tool(KeyboardTool.CONFIRM_MEDIA)
        assertEquals(listOf("local scan"), host.inserted)
    }

    @Test fun staleConfirmationCannotWriteIntoARestrictedEditor() {
        val host = RecordingHost(source)
        val controller = KeyboardToolsController(host) {}
        host.refresh = controller::updateVisibility
        controller.tool(KeyboardTool.SCAN)
        host.result!!(MediaValue.Text("private scan"))
        host.environment = host.environment.copy(editorAllowed = false, toolbarAvailable = false)
        controller.tool(KeyboardTool.CONFIRM_MEDIA)
        assertTrue(host.inserted.isEmpty())
    }

    @Test fun handwritingCannotCommitAfterEditorSessionChanges() {
        val host = RecordingHost(source)
        val controller = KeyboardToolsController(host) {}
        host.refresh = controller::updateVisibility
        controller.tool(KeyboardTool.HANDWRITE)
        host.environment = host.environment.copy(sessionId = 2)
        controller.handwriting("stale handwriting")
        assertTrue(host.inserted.isEmpty())
    }

    @Test fun hideWorksEvenWhereTheEditorIsRestricted() {
        val host = RecordingHost(source)
        val controller = KeyboardToolsController(host) {}
        host.environment = host.environment.copy(editorAllowed = false, toolbarAvailable = false)
        controller.tool(KeyboardTool.HIDE)
        assertEquals(1, host.hidden)
    }

    private class RecordingHost(target: EditorTarget) : KeyboardToolsHost {
        override val keyboardPackage = "keyboard.app"
        var environment = KeyboardToolsEnvironment(target, 1, true, true, OneHandMode.CENTER, false, false)
        val inserted = mutableListOf<String>()
        var hidden = 0
        var result: ((MediaValue?) -> Unit)? = null
        lateinit var refresh: () -> Unit
        override fun environment() = environment
        override fun stopDictation() { environment = environment.copy(voiceActive = false) }
        override fun refreshKeyboard() = refresh()
        override fun acquireMedia(sticker: Boolean, complete: (MediaValue?) -> Unit) { result = complete }
        override fun insertText(text: String): Boolean { inserted.add(text); return true }
        override fun toggleDictation() = error("Unexpected dictation action")
        override fun requestVoiceModel() = error("Unexpected model request")
        override fun openSettings() = error("Unexpected settings navigation")
        override fun hideKeyboard() { hidden++ }
        override fun setOneHandMode(mode: OneHandMode) = error("Unexpected layout action")
        override fun performEdit(action: EditorAction): Boolean = error("Unexpected editor action")
        override fun insertSticker(file: File): Boolean = error("Unexpected sticker insertion")
        override fun listStickers(): List<File> = error("Unexpected sticker listing")
        override fun deleteSticker(file: File): Boolean = error("Unexpected sticker deletion")
        override fun message(text: String) = error("Unexpected error: $text")
    }
}
