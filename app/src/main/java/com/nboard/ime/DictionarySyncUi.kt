package com.nboard.ime

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun DictionarySyncScreen(state: DictionarySyncState, onAction: (DictionarySyncAction) -> Unit, onClose: () -> Unit) {
    FeatureSurface("Sync dictionary", onClose) {
        Text("Manual HTTPS WebDAV sync of learned words and text replacements. Choose a separate encryption passphrase; it is never saved.")
        OutlinedTextField(state.url, { onAction(DictionarySyncAction.Url(it)) }, label = { Text("HTTPS WebDAV file URL") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(state.username, { onAction(DictionarySyncAction.Username(it)) }, label = { Text("WebDAV username") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(state.password, { onAction(DictionarySyncAction.Password(it)) },
            label = { Text("WebDAV password") }, supportingText = { Text("Leave blank to use the saved password.") },
            visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(state.passphrase, { onAction(DictionarySyncAction.Passphrase(it)) },
            label = { Text("Encryption passphrase") }, supportingText = { Text("Separate from your WebDAV password. Never saved.") },
            visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = { onAction(DictionarySyncAction.Sync) }, enabled = !state.busy,
            modifier = Modifier.heightIn(min = 48.dp)) { Text("Sync now") }
        Text(state.status)
        state.pending?.let { pending ->
            Text("${pending.conflicts.size} conflicts: deletion or changed content differs on both devices.")
            pending.conflicts.take(30).forEach { Text("${it.category}: ${it.key}") }
            if (pending.conflicts.size > 30) Text("${pending.conflicts.size - 30} additional conflicts")
            TextButton(onClick = { onAction(DictionarySyncAction.Resolve(true)) }, enabled = !state.busy,
                modifier = Modifier.heightIn(min = 48.dp)) { Text("Keep this device’s conflicting entries") }
            TextButton(onClick = { onAction(DictionarySyncAction.Resolve(false)) }, enabled = !state.busy,
                modifier = Modifier.heightIn(min = 48.dp)) { Text("Keep remote conflicting entries") }
        }
    }
}
