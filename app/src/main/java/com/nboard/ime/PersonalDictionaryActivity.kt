package com.nboard.ime

import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog

/** Edit, search, import and export the words, pairs and replacements the keyboard has learned. */
class PersonalDictionaryActivity : NboardSettingsActivity() {
    private var data = DictionaryData()
    private var query = ""
    private var failed = false

    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) writeExport(uri)
    }
    private val import = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readImport(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        query = savedInstanceState?.getString("query").orEmpty()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("query", query)
    }

    override fun onResume() {
        super.onResume()
        load()
        refresh()
    }

    private fun load() {
        try {
            data = KeyboardModeSettings.readDictionaryLocal(this).data
            failed = false
        } catch (_: Exception) {
            data = DictionaryData()
            failed = true
        }
    }

    /** Edits are applied against the data the user saw; a concurrent keyboard write asks for a retry. */
    private fun commit(updated: DictionaryData) {
        if (failed || !KeyboardModeSettings.replaceDictionaryLocal(this, data, updated)) {
            Toast.makeText(this, "Dictionary changed or is unreadable. Try again.", Toast.LENGTH_LONG).show()
            load()
        } else data = updated
        refresh()
    }

    private fun refresh() {
        rows.removeAllViews()
        addButton("‹  Personal dictionary") { finish() }
        rows.addView(NboardUi.label(this, "${data.words.size} words, ${data.bigrams.size} word pairs. Removing a word also removes its pairs."))
        val search = EditText(this).apply {
            hint = "Search words"
            setSingleLine(true)
            setText(query)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { view, _, _ ->
                query = view.text.toString(); refresh(); true
            }
        }
        rows.addView(search, LinearLayout.LayoutParams(-1, -2))
        addButton("Add word", primary = true) { editWord(null) }
        personalWords(data, query).take(200).forEach { (word, count) ->
            addButton("$word   ·   $count") { editWord(word) }
        }
        addButton("Export dictionary (unencrypted JSON)") { export.launch("nboard-dictionary.json") }
        addButton("Import dictionary") { import.launch(arrayOf("application/json", "text/plain", "*/*")) }
    }

    private fun editWord(existing: String?) {
        val input = EditText(this).apply {
            hint = "Word"
            setSingleLine(true)
            setText(existing.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val container = LinearLayout(this).apply {
            val pad = NboardUi.dp(this@PersonalDictionaryActivity, 20)
            setPadding(pad, 0, pad, 0)
            addView(input, LinearLayout.LayoutParams(-1, -2))
        }
        val builder = AlertDialog.Builder(this).setTitle(if (existing == null) "Add word" else "Edit word")
            .setView(container).setPositiveButton("Save", null).setNegativeButton("Cancel", null)
        if (existing != null) builder.setNeutralButton("Delete") { _, _ -> commit(removePersonalWord(data, existing)) }
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val word = normalizePersonalWord(input.text.toString())
                when {
                    word == null -> input.error = "Use 2–40 letters, apostrophes or hyphens"
                    existing == null -> { commit(addPersonalWord(data, word)); dialog.dismiss() }
                    else -> { commit(if (word == existing) data else renamePersonalWord(data, existing, word)); dialog.dismiss() }
                }
            }
        }
        dialog.show()
    }

    private fun writeExport(uri: Uri) {
        try {
            val bytes = encodeDictionary(KeyboardModeSettings.readDictionaryLocal(this).data)
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
            Toast.makeText(this, "Dictionary exported", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Export failed", Toast.LENGTH_LONG).show()
        }
    }

    private fun readImport(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)!!.use { it.readNBytes(MAX_IMPORT_BYTES + 1) }
            require(bytes.size <= MAX_IMPORT_BYTES) { "too large" }
            val imported = decodeDictionary(bytes)
            load()
            commit(mergeImportedDictionary(data, imported))
            Toast.makeText(this, "Imported ${imported.words.size} words", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Not a valid Nboard dictionary file", Toast.LENGTH_LONG).show()
        }
    }

    private companion object { const val MAX_IMPORT_BYTES = 524_288 }
}
