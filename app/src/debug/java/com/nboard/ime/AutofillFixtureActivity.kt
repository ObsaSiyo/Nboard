package com.nboard.ime

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

class AutofillFixtureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 80, 24, 24)
            isFocusableInTouchMode = true
        }
        root.addView(TextView(this).apply {
            text = "Nboard autofill integration test"
            textSize = 20f
        })
        fun field(label: String, hint: String?, type: Int): EditText {
            return (if (label == "Message") InlinePreviewFixtureEditor(this) else EditText(this)).apply {
                id = View.generateViewId()
                contentDescription = label
                this.hint = label
                inputType = type
                imeOptions = EditorInfo.IME_ACTION_NEXT
                if (hint != null) {
                    setAutofillHints(hint)
                    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
                } else {
                    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                }
                root.addView(this)
            }
        }
        if (intent.getStringExtra("form") == "payment") {
            field("Card number", View.AUTOFILL_HINT_CREDIT_CARD_NUMBER, InputType.TYPE_CLASS_NUMBER)
            field("Expiry", View.AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_DATE, InputType.TYPE_CLASS_DATETIME)
            field("Phone", View.AUTOFILL_HINT_PHONE, InputType.TYPE_CLASS_PHONE)
            field("Email", View.AUTOFILL_HINT_EMAIL_ADDRESS,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        } else {
            field("Username", View.AUTOFILL_HINT_USERNAME, InputType.TYPE_CLASS_TEXT)
            // Visible only so the test can assert the filled dummy value; still a password input type.
            field("Password", View.AUTOFILL_HINT_PASSWORD,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
            field("Message", null, InputType.TYPE_CLASS_TEXT)
        }
        setContentView(root)
        root.requestFocus()
    }
}
