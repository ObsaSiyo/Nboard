package com.nboard.ime

internal data class EditorTarget(val packageName: String, val fieldId: Int, val inputType: Int)

internal sealed interface MediaValue {
    data class Text(val text: String) : MediaValue
    data class Sticker(val uri: String) : MediaValue
}

/** Acquisition may cross app boundaries; insertion always requires the original target and a tap. */
internal class MediaHandoff(private val keyboardPackage: String) {
    private data class Request(val id: Long, val target: EditorTarget, var value: MediaValue? = null)
    private var nextId = 0L
    private var request: Request? = null

    fun begin(target: EditorTarget): Long {
        val id = ++nextId
        request = Request(id, target)
        return id
    }

    fun accept(id: Long, value: MediaValue): Boolean {
        val current = request ?: return false
        if (current.id != id) return false
        current.value = value
        return true
    }

    fun cancel(id: Long) {
        if (request?.id == id) request = null
    }

    fun editorChanged(target: EditorTarget?) {
        val current = request ?: return
        if (current.value != null && target?.packageName != keyboardPackage && target != current.target) {
            request = null
        }
    }

    fun readyFor(target: EditorTarget?): MediaValue? = request?.takeIf { it.target == target }?.value

    fun complete(target: EditorTarget?) {
        if (request?.target == target) request = null
    }

    fun clear() { request = null }
}

