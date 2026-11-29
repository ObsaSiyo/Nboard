package com.nboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.text.TextUtils
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText

/** Debug host app exercising the opt-in protocol; preview text is never part of Editable. */
internal class InlinePreviewFixtureEditor(context: Context) : EditText(context) {
    internal var inlinePreview: String? = null
        private set

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs) ?: return null
        outAttrs.extras = (outAttrs.extras ?: Bundle()).apply { putBoolean(INLINE_COMPLETION_CAPABILITY, true) }
        return object : InputConnectionWrapper(connection, false) {
            override fun performPrivateCommand(action: String?, data: Bundle?): Boolean {
                if (action != INLINE_COMPLETION_COMMAND) return super.performPrivateCommand(action, data)
                val suffix = data?.getString("suffix").orEmpty()
                inlinePreview = suffix.takeIf {
                    it.isNotEmpty() && it.length <= 256 && selectionStart == selectionEnd &&
                        data?.getInt("selectionStart", -1) == selectionStart &&
                        data?.getInt("selectionEnd", -1) == selectionEnd
                }
                invalidate()
                return true
            }
        }
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        inlinePreview = null
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        inlinePreview = null
        invalidate()
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        if (!focused) inlinePreview = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val preview = inlinePreview ?: return
        val textLayout = layout ?: return
        if (selectionStart !in 0..text.length || selectionStart != selectionEnd) return
        val line = textLayout.getLineForOffset(selectionStart)
        val x = compoundPaddingLeft + textLayout.getPrimaryHorizontal(selectionStart) - scrollX
        val y = extendedPaddingTop + textLayout.getLineBaseline(line) - scrollY
        val remaining = width - compoundPaddingRight - x
        if (remaining <= 0) return
        val color = paint.color
        try {
            paint.color = Color.DKGRAY
            val visible = TextUtils.ellipsize(preview, paint, remaining, TextUtils.TruncateAt.END)
            canvas.drawText(visible.toString(), x, y.toFloat(), paint)
        } finally {
            paint.color = color
        }
    }
}
