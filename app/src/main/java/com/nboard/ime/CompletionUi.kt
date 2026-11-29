package com.nboard.ime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

@Composable
internal fun CompletionScreen(offer: CompletionOffer?, error: String?, onAction: (CompletionAction) -> Unit) {
    if (offer == null && error == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        if (offer != null) {
            val previewColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
            val preview = remember(offer.editor.before, offer.suffix, previewColor) {
                buildAnnotatedString {
                    append(offer.editor.before.takeLast(72))
                    withStyle(SpanStyle(color = previewColor)) { append(offer.suffix) }
                }
            }
            Text(preview, maxLines = 3)
            Row {
                TextButton(onClick = { onAction(CompletionAction.Accept) }) { Text("Accept completion") }
                TextButton(onClick = { onAction(CompletionAction.Dismiss) }) { Text("Dismiss") }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
