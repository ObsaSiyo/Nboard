package com.nboard.ime

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatButton

/** Usable before credential-protected settings are available; never reads or learns input. */
internal fun NboardImeService.buildBasicKeyboardView(): View {
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(uiColor(R.color.keyboard_bg))
        setPadding(dp(4), dp(6), dp(4), dp(6))
    }
    var uppercase = false
    var symbols = false

    fun addRow(): LinearLayout = LinearLayout(this).also { row ->
        row.orientation = LinearLayout.HORIZONTAL
        root.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    fun addKey(row: LinearLayout, label: String, weight: Float = 1f, action: () -> Unit) {
        row.addView(AppCompatButton(this).apply {
            text = label
            contentDescription = label
            setAllCaps(false)
            textSize = 14f
            gravity = Gravity.CENTER
            minWidth = 0
            minimumWidth = 0
            setPadding(0, 0, 0, 0)
            setTextColor(uiColor(R.color.key_text))
            background = uiDrawable(R.drawable.bg_key)
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(0, dp(48), weight).also {
            it.setMargins(dp(1), dp(2), dp(1), dp(2))
        })
    }

    fun render() {
        root.removeAllViews()
        val rows = if (symbols) {
            listOf("1234567890", "!@#$%^&*()", "-_=+[]{}\\|", ";:'\",.<>/?", "`~")
        } else {
            listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
        }
        rows.forEach { keys ->
            val row = addRow()
            keys.forEach { char ->
                val value = if (uppercase && !symbols) char.uppercaseChar().toString() else char.toString()
                addKey(row, value) { currentInputConnection?.commitText(value, 1) }
            }
        }
        val controls = addRow()
        addKey(controls, if (symbols) "ABC" else "#+=") { symbols = !symbols; render() }
        addKey(controls, if (uppercase) "SHIFT" else "Shift") { uppercase = !uppercase; render() }
        addKey(controls, "Space", 2f) { currentInputConnection?.commitText(" ", 1) }
        addKey(controls, "Delete") {
            currentInputConnection?.let { connection ->
                if (!connection.getSelectedText(0).isNullOrEmpty()) connection.commitText("", 1)
                else deletePreviousGrapheme(connection)
            }
        }
        addKey(controls, "Enter") { sendOrEnter() }
    }

    render()
    return root
}
