package com.nboard.ime

import java.io.File

/** Tool behavior depends on contracts, not a service, view, or SDK implementation. */
internal class KeyboardToolsController(
    private val host: KeyboardToolsHost,
    private val onState: (KeyboardToolsState) -> Unit
) : KeyboardToolsActions {
    private val handoff = MediaHandoff(host.keyboardPackage)
    private var target = host.environment().target
    private var panel: ToolPanel? = null
    private var panelSession = 0L
    private var stickers: List<File> = emptyList()
    private var disposed = false
    val isPanelOpen: Boolean get() = panel != null

    fun onStartInput(target: EditorTarget?) {
        panel = null
        this.target = target
        handoff.editorChanged(target)
        updateVisibility()
    }

    fun onFinishInputView() {
        panel = null
        updateVisibility()
    }

    fun close() {
        disposed = true
        handoff.clear()
        panel = null
    }

    fun updateVisibility() {
        val environment = host.environment()
        if (!environment.toolbarAvailable) panel = null
        onState(KeyboardToolsState(environment.toolbarAvailable, panel, environment.oneHandMode,
            environment.voiceActive, environment.selecting, handoff.readyFor(target), stickers))
    }

    override fun tool(tool: KeyboardTool) {
        // Dismissing is never gated on the editor: it must work in password and restricted fields too.
        if (tool == KeyboardTool.HIDE) {
            if (!disposed) host.hideKeyboard()
            return
        }
        if (disposed || !host.environment().editorAllowed) return
        when (tool) {
            KeyboardTool.TOOLS -> if (panel == ToolPanel.TOOLS) closePanel() else openPanel(ToolPanel.TOOLS)
            KeyboardTool.LAYOUT -> openPanel(ToolPanel.LAYOUT)
            KeyboardTool.EDIT -> openPanel(ToolPanel.EDIT)
            KeyboardTool.HANDWRITE -> openPanel(ToolPanel.HANDWRITING)
            KeyboardTool.STICKERS -> openPanel(ToolPanel.STICKERS)
            KeyboardTool.TRANSLATE -> openPanel(ToolPanel.TRANSLATION)
            KeyboardTool.GIFS -> openPanel(ToolPanel.GIFS)
            KeyboardTool.CREATE_STICKER -> openPanel(ToolPanel.CREATION)
            KeyboardTool.LANGUAGE -> openPanel(ToolPanel.LANGUAGE)
            KeyboardTool.GEOMETRY -> openPanel(ToolPanel.GEOMETRY)
            KeyboardTool.SYNC -> openPanel(ToolPanel.SYNC)
            KeyboardTool.CODES -> openPanel(ToolPanel.CODES)
            KeyboardTool.SCAN -> launchMedia(sticker = false)
            KeyboardTool.IMPORT_STICKER -> launchMedia(sticker = true)
            KeyboardTool.DICTATE -> { closePanel(); host.toggleDictation() }
            KeyboardTool.VOICE_MODEL -> host.requestVoiceModel()
            KeyboardTool.SETTINGS -> host.openSettings()
            KeyboardTool.CONFIRM_MEDIA -> confirmMedia()
            KeyboardTool.HIDE -> Unit
        }
    }

    override fun layout(mode: OneHandMode) = host.setOneHandMode(mode)

    override fun edit(action: EditorAction) {
        if (!host.environment().editorAllowed) return
        if (!host.performEdit(action)) {
            host.message("This editor does not support ${action.name.lowercase().replace('_', ' ')}")
        }
        updateVisibility()
    }

    override fun handwriting(text: String) {
        val environment = host.environment()
        if (panel != ToolPanel.HANDWRITING || panelSession != environment.sessionId || !environment.editorAllowed) return
        if (!host.insertText(text)) host.message("This editor could not insert the recognized text")
    }

    override fun sticker(file: File) {
        if (host.environment().editorAllowed && host.insertSticker(file)) closePanel()
    }

    override fun deleteSticker(file: File) {
        if (host.deleteSticker(file)) {
            stickers = host.listStickers()
            updateVisibility()
        } else host.message("Unable to delete sticker")
    }

    override fun closePanel() {
        panel = null
        host.refreshKeyboard()
    }

    private fun openPanel(next: ToolPanel) {
        host.stopDictation()
        panel = next
        panelSession = host.environment().sessionId
        if (next == ToolPanel.STICKERS) stickers = host.listStickers()
        host.refreshKeyboard()
    }

    private fun confirmMedia() {
        when (val value = handoff.readyFor(target)) {
            is MediaValue.Text -> {
                if (host.insertText(value.text)) handoff.complete(target)
                else host.message("This editor could not insert the scanned text")
            }
            is MediaValue.Sticker -> {
                handoff.complete(target)
                openPanel(ToolPanel.STICKERS)
            }
            null -> return
        }
        updateVisibility()
    }

    private fun launchMedia(sticker: Boolean) {
        val editor = target ?: return
        val request = handoff.begin(editor)
        closePanel()
        host.acquireMedia(sticker) { value ->
            if (!disposed) {
                if (value == null) handoff.cancel(request) else handoff.accept(request, value)
                updateVisibility()
            }
        }
    }
}
