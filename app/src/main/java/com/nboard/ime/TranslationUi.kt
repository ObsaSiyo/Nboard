package com.nboard.ime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun TranslationScreen(
    state: TranslationState,
    onAction: (TranslationAction) -> Unit,
    onClose: () -> Unit
) {
    FeatureSurface("Translate", onClose) {
        Text("Translate on this device. Download models when needed, then review before inserting.")
        TranslationLanguageSelector("From", state.sourceLanguage, state.languages,
            state.openMenu == TranslationMenu.SOURCE, { onAction(TranslationAction.OpenMenu(TranslationMenu.SOURCE)) },
            { onAction(TranslationAction.DismissMenu) }, { onAction(TranslationAction.SelectSource(it)) })
        TranslationLanguageSelector("To", state.targetLanguage, state.languages,
            state.openMenu == TranslationMenu.TARGET, { onAction(TranslationAction.OpenMenu(TranslationMenu.TARGET)) },
            { onAction(TranslationAction.DismissMenu) }, { onAction(TranslationAction.SelectTarget(it)) })
        OutlinedButton(onClick = { onAction(TranslationAction.SwapLanguages) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Swap languages")
        }
        OutlinedTextField(value = state.sourceText, onValueChange = { onAction(TranslationAction.EditSource(it)) },
            label = { Text("Text to translate") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        val needed = setOf(state.sourceLanguage, state.targetLanguage) - state.installedModels
        if (state.languages.isEmpty()) {
            Text("Load available languages and downloaded models to begin.")
        } else {
            Text(if (needed.isEmpty()) "Selected language models are on this device." else
                "Selected models not on this device: ${needed.joinToString { tag -> state.languages.firstOrNull { it.tag == tag }?.name ?: tag }}")
        }
        OutlinedButton(onClick = { onAction(TranslationAction.RefreshModels) },
            enabled = !state.managingModels, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Refresh models") }
        if (needed.isNotEmpty() && state.languages.isNotEmpty()) {
            Button(onClick = { onAction(TranslationAction.DownloadModels) },
                enabled = !state.managingModels, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Download on Wi-Fi") }
        }
        setOf(state.sourceLanguage, state.targetLanguage).forEach { tag ->
            if (tag != "en" && tag in state.installedModels) {
                OutlinedButton(onClick = { onAction(TranslationAction.DeleteModel(tag)) },
                    enabled = !state.managingModels, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Delete ${state.languages.firstOrNull { it.tag == tag }?.name ?: tag} model")
                }
            }
        }
        if (state.managingModels) Text("Checking or updating on-device models…")
        Button(onClick = { onAction(TranslationAction.Translate) },
            enabled = state.languages.isNotEmpty() && needed.isEmpty() && !state.translating && !state.managingModels &&
                state.sourceText.isNotBlank() && state.sourceLanguage != state.targetLanguage,
            modifier = Modifier.heightIn(min = 48.dp)) { Text("Translate on device") }
        if (state.translating) Text("Translating on this device…")
        state.preview?.let { preview ->
            Text("Translation preview")
            SelectionContainer { Text(preview, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) }
            Button(onClick = { onAction(TranslationAction.InsertPreview) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Insert translation")
            }
        }
        state.error?.let { Text(it) }
        state.status?.let { Text(it) }
    }
}

@Composable
private fun TranslationLanguageSelector(
    label: String,
    selected: String,
    languages: List<TranslationLanguage>,
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val name = languages.firstOrNull { it.tag == selected }?.name ?: selected
    Column {
        Text(label)
        OutlinedButton(onClick = onOpen, enabled = languages.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("$name ($selected)") }
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
            languages.forEach { language ->
                DropdownMenuItem(text = { Text("${language.name} (${language.tag})") },
                    onClick = { onSelect(language.tag) }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
    }
}
