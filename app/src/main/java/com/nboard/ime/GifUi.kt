package com.nboard.ime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest

@Composable
internal fun GifScreen(state: GifState, onAction: (GifAction) -> Unit, onClose: () -> Unit) {
    FeatureSurface("GIFs", onClose) {
        Text("Powered By GIPHY", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        state.status?.let { Text(it) }
        Text("Only a search you submit is sent to GIPHY. Browsing loads trending GIFs. Editor text is never sent. GIPHY receives your network address and may process usage under its privacy policy: giphy.com/privacy.")
        state.error?.let { Text(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.configured) TextButton(onClick = { onAction(GifAction.ChangeKey) },
                modifier = Modifier.height(48.dp)) { Text("Change API key") }
            TextButton(onClick = { onAction(GifAction.RemoveKey) },
                modifier = Modifier.height(48.dp)) { Text("Remove saved API key") }
        }
        if (!state.configured) {
            OutlinedTextField(value = state.keyEntry, onValueChange = { onAction(GifAction.KeyChanged(it)) },
                label = { Text("Your GIPHY API key") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Button(onClick = { onAction(GifAction.SaveKey) }, modifier = Modifier.height(48.dp)) { Text("Save API key securely") }
            Text("Create an Android API key at developers.giphy.com/dashboard. The key is stored encrypted on this device.")
        } else {
            OutlinedTextField(value = state.query, onValueChange = { onAction(GifAction.QueryChanged(it)) },
                label = { Text("Search GIFs") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onAction(GifAction.Search) }, enabled = !state.loading && state.query.isNotBlank(),
                    modifier = Modifier.height(48.dp)) { Text("Search") }
                TextButton(onClick = { onAction(GifAction.Browse) }, enabled = !state.loading,
                    modifier = Modifier.height(48.dp)) { Text("Browse trending") }
            }
            if (state.loading || state.inserting) CircularProgressIndicator()
            state.items.forEach { gif ->
                TextButton(onClick = { onAction(GifAction.Choose(gif.id)) }, enabled = !state.inserting,
                    modifier = Modifier.fillMaxWidth().height(96.dp)) {
                    AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(gif.thumbnail)
                        .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build(),
                        contentDescription = gif.title.ifBlank { "GIF preview" },
                        modifier = Modifier.size(80.dp))
                    Text(gif.title.ifBlank { "Select GIF" }, maxLines = 2)
                }
            }
            if (state.items.isEmpty() && !state.loading && state.error == null) Text("Search or browse trending GIFs.")
            if (state.nextOffset != null) TextButton(onClick = { onAction(GifAction.More) }, enabled = !state.loading,
                modifier = Modifier.height(48.dp)) { Text("Load more") }
        }
    }
}
