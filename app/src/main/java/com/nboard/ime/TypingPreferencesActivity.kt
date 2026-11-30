package com.nboard.ime

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class TypingPreferencesActivity : AppCompatActivity() {
    private fun themeStyleFor(mode: AppThemeMode): Int = when (mode) {
        AppThemeMode.AMOLED -> R.style.Theme_Nboard_Amoled
        AppThemeMode.WALLPAPER -> R.style.Theme_Nboard_Wallpaper
        else -> R.style.Theme_Nboard
    }

    private fun applyThemePreference(mode: AppThemeMode) {
        val nightMode = when (mode) {
            AppThemeMode.SYSTEM, AppThemeMode.WALLPAPER -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            AppThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            AppThemeMode.DARK, AppThemeMode.AMOLED -> AppCompatDelegate.MODE_NIGHT_YES
        }
        if (AppCompatDelegate.getDefaultNightMode() != nightMode) {
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }

    private lateinit var rows: LinearLayout
    private var features = TypingFeatures()
    private lateinit var preferences: TypingPreferencesStore

    override fun onCreate(savedInstanceState: Bundle?) {
        val themeMode = KeyboardFeatureComposition.theme(this)
        setTheme(themeStyleFor(themeMode))
        AccentSetting.apply(this, theme)
        applyThemePreference(themeMode)
        super.onCreate(savedInstanceState)
        NboardUi.styleWindow(this)
        preferences = KeyboardFeatureComposition.typingPreferences(this)
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(rows) })
    }

    override fun onResume() {
        super.onResume()
        features = preferences.load()
        refresh()
    }

    private fun save(value: TypingFeatures) {
        features = value
        preferences.save(value)
        refresh()
    }

    private fun refresh() {
        rows.removeAllViews()
        addButton("‹  Typing settings") { finish() }
        toggle("Double-space period", features.doubleSpacePeriod) { save(features.copy(doubleSpacePeriod = it)) }
        toggle("Smart punctuation", features.smartPunctuation) { save(features.copy(smartPunctuation = it)) }
        toggle("Keyboard sounds", features.keyboardSounds) { save(features.copy(keyboardSounds = it)) }
        toggle("Phrase suggestions", features.phraseSuggestions) { save(features.copy(phraseSuggestions = it)) }
        toggle("On-device dictation", preferences.voiceEnabled()) { enabled ->
            preferences.setVoiceEnabled(enabled)
            if (enabled && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41)
            }
        }
        addButton("One-handed keyboard: ${features.oneHandMode.name.lowercase().replaceFirstChar { it.titlecase() }}") {
            val options = OneHandMode.entries
            AlertDialog.Builder(this).setTitle("One-handed keyboard")
                .setSingleChoiceItems(arrayOf("Center", "Left", "Right"), options.indexOf(features.oneHandMode)) { dialog, which ->
                    save(features.copy(oneHandMode = options[which]))
                    dialog.dismiss()
                }.setNegativeButton("Cancel", null).show()
        }
        addButton("Dictation language: ${features.dictationLanguageTag}") { chooseDictationLanguage() }
        val model = voskModelForLanguage(features.dictationLanguageTag)
        addButton("Offline speech model: ${model?.let { if (VoskModelStore.isInstalled(this, it)) "${it.label} installed" else "${it.label} not installed" } ?: "language unsupported"}") {
            manageOfflineSpeechModel()
        }
        rows.addView(NboardUi.label(this, "Text replacements", heading = true))
        features.textReplacements.toSortedMap().forEach { (shortcut, phrase) ->
            addButton("$shortcut  →  $phrase") { editReplacement(shortcut) }
        }
        addButton("Add text replacement") { editReplacement(null) }
        addButton("Personal dictionary") { startActivity(android.content.Intent(this, PersonalDictionaryActivity::class.java)) }
        addButton("Key height: ${KeyHeightSetting.choices.first { it.second == KeyHeightSetting.load(this) }.first}") {
            val choices = KeyHeightSetting.choices
            AlertDialog.Builder(this).setTitle("Key height")
                .setSingleChoiceItems(choices.map { it.first }.toTypedArray(), choices.indexOfFirst { it.second == KeyHeightSetting.load(this) }) { dialog, which ->
                    KeyHeightSetting.save(this, choices[which].second)
                    dialog.dismiss()
                    refresh()
                }.setNegativeButton("Cancel", null).show()
        }
        addButton("Emoji skin tone: ${SkinToneSetting.load(this).label}") {
            val tones = SkinTone.entries
            AlertDialog.Builder(this).setTitle("Emoji skin tone")
                .setSingleChoiceItems(tones.map { it.label }.toTypedArray(), tones.indexOf(SkinToneSetting.load(this))) { dialog, which ->
                    SkinToneSetting.save(this, tones[which])
                    dialog.dismiss()
                    refresh()
                }.setNegativeButton("Cancel", null).show()
        }
        addButton("Split keyboard: ${SplitSetting.load(this).label}") {
            val modes = SplitMode.entries
            AlertDialog.Builder(this).setTitle("Split keyboard")
                .setSingleChoiceItems(modes.map { it.label }.toTypedArray(), modes.indexOf(SplitSetting.load(this))) { dialog, which ->
                    SplitSetting.save(this, modes[which])
                    dialog.dismiss()
                    refresh()
                }.setNegativeButton("Cancel", null).show()
        }
        addButton("Accent colour: ${AccentSetting.load(this).label}") {
            val accents = AccentTheme.entries
            AlertDialog.Builder(this).setTitle("Accent colour")
                .setSingleChoiceItems(accents.map { it.label }.toTypedArray(), accents.indexOf(AccentSetting.load(this))) { dialog, which ->
                    AccentSetting.save(this, accents[which])
                    dialog.dismiss()
                    recreate()
                }.setNegativeButton("Cancel", null).show()
        }
        addButton("Corrections per app") { startActivity(android.content.Intent(this, AppCorrectionsActivity::class.java)) }
        addButton("About, privacy and licences") { startActivity(android.content.Intent(this, AboutActivity::class.java)) }
        addButton("Reset options") { chooseResets() }
        rows.addView(NboardUi.label(this,
            "Voice model downloads a free English or French model from alphacephei.com only when you choose Download. Dictation then runs entirely on your device. Handwriting and image recognition run locally using ML Kit, which collects SDK diagnostic and usage metadata; it does not upload the ink or image content."))
    }

    private fun toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        rows.addView(NboardUi.toggle(this, label, checked, onChange),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun addButton(label: String, action: () -> Unit) {
        rows.addView(NboardUi.action(this, label, onClick = action).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun manageOfflineSpeechModel() {
        val model = voskModelForLanguage(features.dictationLanguageTag)
        if (model == null) {
            AlertDialog.Builder(this).setTitle("Offline speech model")
                .setMessage("Free offline models are currently available for English and French. Choose one as the dictation language first.")
                .setPositiveButton("OK", null).show()
            return
        }
        if (VoskModelStore.isInstalled(this, model)) {
            AlertDialog.Builder(this).setTitle("${model.label} speech model")
                .setMessage("Installed. Dictation uses this model on-device without a network connection.")
                .setPositiveButton("Keep", null)
                .setNegativeButton("Delete model") { _, _ ->
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) { VoskModelStore.delete(this@TypingPreferencesActivity, model) }
                        refresh()
                    }
                }.show()
            return
        }
        AlertDialog.Builder(this).setTitle("Download ${model.label} speech model?")
            .setMessage("Free Apache-2.0 model (${model.bytes / 1_000_000} MB). Download once from alphacephei.com; speech and transcripts stay on this device. No account or API key.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Download") { _, _ -> downloadOfflineSpeechModel(model) }
            .show()
    }

    private fun downloadOfflineSpeechModel(model: VoskModel) {
        val progress = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Downloading ${model.label} speech model")
            .setView(progress)
            .setCancelable(false)
            .create()
        dialog.show()
        lifecycleScope.launch {
            val result = runCatching {
                VoskModelStore.install(this@TypingPreferencesActivity, model) { bytes ->
                    progress.post {
                        progress.isIndeterminate = false
                        progress.progress = (bytes * 100 / model.bytes).toInt().coerceIn(0, 100)
                    }
                }
            }
            dialog.dismiss()
            if (result.isFailure) {
                AlertDialog.Builder(this@TypingPreferencesActivity)
                    .setTitle("Download failed")
                    .setMessage(result.exceptionOrNull()?.message ?: "Unable to install model")
                    .setPositiveButton("OK", null).show()
            }
            refresh()
        }
    }

    private fun chooseDictationLanguage() {
        val candidates = listOf(features.dictationLanguageTag, Locale.getDefault().toLanguageTag(),
            "en-US", "en-GB", "fr-FR", "es-ES", "de-DE", "it-IT", "pt-BR", "ja-JP", "ko-KR", "zh-CN")
            .distinct()
        val choices = candidates + "Other language tag…"
        AlertDialog.Builder(this).setTitle("Dictation language")
            .setItems(choices.toTypedArray()) { _, index ->
                if (index < candidates.size) save(features.copy(dictationLanguageTag = candidates[index]))
                else {
                    val input = EditText(this).apply {
                        setText(features.dictationLanguageTag)
                        setSelection(text.length)
                        hint = "e.g. en-US"
                        inputType = InputType.TYPE_CLASS_TEXT
                    }
                    val dialog = AlertDialog.Builder(this).setTitle("Language tag")
                        .setView(input).setPositiveButton("Save", null)
                        .setNegativeButton("Cancel", null).create()
                    dialog.setOnShowListener {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                            val tag = input.text.toString().trim()
                            val locale = Locale.forLanguageTag(tag)
                            if (locale.language.isBlank() || locale.language == "und" || tag.isBlank()) {
                                input.error = "Enter a valid language tag"
                            } else {
                                save(features.copy(dictationLanguageTag = locale.toLanguageTag()))
                                dialog.dismiss()
                            }
                        }
                    }
                    dialog.show()
                }
            }.show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41) {
            preferences.setVoiceEnabled(grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
            refresh()
        }
    }

    private fun editReplacement(existing: String?) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, 0, pad, 0)
        }
        val shortcut = EditText(this).apply {
            hint = "Shortcut (no spaces)"
            setSingleLine(true)
            setText(existing.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val phrase = EditText(this).apply {
            hint = "Replacement phrase"
            setText(existing?.let { features.textReplacements[it] }.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        container.addView(shortcut)
        container.addView(phrase)
        val builder = AlertDialog.Builder(this).setTitle(if (existing == null) "Add replacement" else "Edit replacement")
            .setView(container).setPositiveButton("Save", null).setNegativeButton("Cancel", null)
        if (existing != null) builder.setNeutralButton("Delete") { _, _ ->
            save(features.copy(textReplacements = features.textReplacements - existing))
        }
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val key = shortcut.text.toString().trim()
                val value = phrase.text.toString().trim()
                when (validateTextReplacement(key, value, existing, features.textReplacements)) {
                    ReplacementValidation.INVALID_SHORTCUT -> shortcut.error = "Use a nonempty shortcut without spaces"
                    ReplacementValidation.EMPTY_PHRASE -> phrase.error = "Enter replacement text"
                    ReplacementValidation.DUPLICATE_SHORTCUT -> shortcut.error = "Shortcut already exists"
                    ReplacementValidation.VALID -> {
                        save(features.copy(textReplacements = (features.textReplacements - listOfNotNull(existing)) + (key to value)))
                        dialog.dismiss()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun chooseResets() {
        val options = ResetOption.entries
        val chosen = BooleanArray(options.size)
        AlertDialog.Builder(this).setTitle("Reset")
            .setMultiChoiceItems(options.map { "${it.label}\n${it.detail}" }.toTypedArray(), chosen) { _, which, checked ->
                chosen[which] = checked
            }
            .setPositiveButton("Reset") { _, _ ->
                val selected = options.filterIndexed { index, _ -> chosen[index] }.toSet()
                if (selected.isEmpty()) return@setPositiveButton
                AlertDialog.Builder(this).setTitle("Reset ${selected.size} item(s)?")
                    .setMessage(selected.joinToString("\n") { "• ${it.label}" } + "\n\nThis cannot be undone.")
                    .setPositiveButton("Reset") { _, _ ->
                        val saved = preferences.reset(selected)
                        features = preferences.load()
                        refresh()
                        Toast.makeText(this, if (saved) "Reset complete" else "Unable to reset", Toast.LENGTH_LONG).show()
                    }.setNegativeButton("Cancel", null).show()
            }.setNegativeButton("Cancel", null).show()
    }
}
