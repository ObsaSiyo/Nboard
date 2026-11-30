package com.nboard.ime

import java.io.File

internal enum class KeyboardTool {
    EDIT, HANDWRITE, SCAN, STICKERS, IMPORT_STICKER, DICTATE, VOICE_MODEL, SETTINGS, CONFIRM_MEDIA,
    TRANSLATE, GIFS, CREATE_STICKER, LANGUAGE, GEOMETRY, SYNC, CODES, TOOLS, LAYOUT, HIDE
}
internal enum class ToolPanel { EDIT, HANDWRITING, STICKERS, TRANSLATION, GIFS, CREATION, LANGUAGE, GEOMETRY, SYNC, CODES, TOOLS, LAYOUT }
internal enum class EditorAction { SELECT_ALL, COPY, CUT, PASTE, UNDO, REDO, TOGGLE_SELECTION, LEFT, RIGHT, UP, DOWN, WORD_LEFT, WORD_RIGHT, LINE_START, LINE_END, TRANSLATE_INLINE }

internal data class KeyboardToolsState(
    val available: Boolean,
    val panel: ToolPanel?,
    val oneHandMode: OneHandMode,
    val voiceActive: Boolean,
    val selecting: Boolean,
    val pendingMedia: MediaValue?,
    val stickers: List<File>
)

internal data class KeyboardToolsEnvironment(
    val target: EditorTarget?,
    val sessionId: Long,
    val editorAllowed: Boolean,
    val toolbarAvailable: Boolean,
    val oneHandMode: OneHandMode,
    val voiceActive: Boolean,
    val selecting: Boolean
)

/** User intent emitted by any presentation implementation. */
internal interface KeyboardToolsActions {
    fun tool(tool: KeyboardTool)
    fun layout(mode: OneHandMode)
    fun edit(action: EditorAction)
    fun handwriting(text: String)
    fun sticker(file: File)
    fun deleteSticker(file: File)
    fun closePanel()
}

/** Platform operations, injected by the composition root; no Android or widget types. */
internal interface KeyboardToolsHost {
    val keyboardPackage: String
    fun environment(): KeyboardToolsEnvironment
    fun stopDictation()
    fun toggleDictation()
    fun requestVoiceModel()
    fun openSettings()
    fun hideKeyboard()
    fun setOneHandMode(mode: OneHandMode)
    fun performEdit(action: EditorAction): Boolean
    fun insertText(text: String): Boolean
    fun insertSticker(file: File): Boolean
    fun listStickers(): List<File>
    fun deleteSticker(file: File): Boolean
    fun acquireMedia(sticker: Boolean, complete: (MediaValue?) -> Unit)
    fun message(text: String)
    fun refreshKeyboard()
}
