package com.nboard.ime

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal fun VerificationCodeScreen(state: VerificationCodeState, onAction: (VerificationCodeAction) -> Unit, onClose: () -> Unit) {
    FeatureSurface("Codes", onClose) {
        Text("Paste a code or message. No SMS or notification access; codes are not saved.")
        Button(onClick = { onAction(VerificationCodeAction.Paste) }, enabled = !state.reading) { Text("Paste code") }
        OutlinedTextField(value = state.source, onValueChange = { onAction(VerificationCodeAction.Edit(it)) },
            label = { Text("Code or message") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
        state.codes.forEach { code ->
            Button(onClick = { onAction(VerificationCodeAction.Choose(code)) }, enabled = state.editor != null) { Text("Insert $code") }
        }
        state.status?.let { Text(it) }
    }
}
