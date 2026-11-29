package com.nboard.ime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun LanguageScreen(state: LanguageState, onAction: (LanguageAction) -> Unit, onClose: () -> Unit) {
    FeatureSurface("Languages", onClose) {
        Text("Download dictionaries explicitly. Conversion stays on device; no input is sent to model sources.")
        if (state.selectedId.isNotEmpty()) {
            TextButton(onClick = { onAction(LanguageAction.SelectModel("")) }, enabled = !state.busy,
                modifier = Modifier.heightIn(min = 48.dp)) { Text("Use keyboard defaults (French/English)") }
        }
        for (source in state.sources) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(source.title, style = MaterialTheme.typography.titleSmall)
                Text(source.attribution, style = MaterialTheme.typography.bodySmall)
                Text(source.licenseUrl, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (source.id in state.installed) {
                        TextButton(onClick = { onAction(LanguageAction.SelectModel(source.id)) }, enabled = !state.busy,
                            modifier = Modifier.heightIn(min = 48.dp)) { Text(if (state.selectedId == source.id) "Active" else "Use") }
                        TextButton(onClick = { onAction(LanguageAction.Delete(source.id)) }, enabled = !state.busy,
                            modifier = Modifier.heightIn(min = 48.dp)) { Text("Delete") }
                    }
                    TextButton(onClick = { onAction(LanguageAction.Download(source.id)) }, enabled = !state.busy,
                        modifier = Modifier.heightIn(min = 48.dp)) { Text(if (source.id in state.installed) "Update" else "Download") }
                }
            }
        }
        Text("Additional Latin-language word list (public HTTPS URL, no credentials; one word per line in frequency order)")
        OutlinedTextField(state.customCode, { onAction(LanguageAction.CustomCode(it)) }, label = { Text("Language code (e.g. nl, sv)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(state.customUrl, { onAction(LanguageAction.CustomUrl(it)) }, label = { Text("List URL") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(state.customAttribution, { onAction(LanguageAction.CustomAttribution(it)) }, label = { Text("Author and licence attribution") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(state.customLicense, { onAction(LanguageAction.CustomLicense(it)) }, label = { Text("Licence URL") }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { onAction(LanguageAction.AddLatinSource) }, enabled = !state.busy,
            modifier = Modifier.heightIn(min = 48.dp)) { Text("Add source") }
        if (state.preedit.isNotEmpty()) Text("Composing: ${state.preedit}")
        if (state.message.isNotEmpty()) Text(state.message)
    }
}

@Composable
internal fun LanguageCandidates(
    preedit: String,
    candidates: List<LanguageCandidate>,
    busy: Boolean,
    onAction: (LanguageAction) -> Unit
) {
    if (preedit.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(preedit, modifier = Modifier.padding(12.dp))
        for (candidate in candidates) {
            TextButton(onClick = { onAction(LanguageAction.Choose(candidate)) }, enabled = !busy,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(candidate.text) }
        }
    }
}
