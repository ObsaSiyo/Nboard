package com.nboard.ime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import coil.compose.AsyncImage
import java.io.File
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Presentation only: the caller supplies state and all user-intent callbacks. */
@Composable
internal fun FeatureSurface(
    title: String,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("Close") }
        }
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun ImportedImageScreen(images: List<File>, onChoose: (File?) -> Unit) {
    FeatureSurface("Choose imported image", { onChoose(null) }) {
        Text("Import photos through Stickers → Import sticker, then choose one here. Images stay on this device.")
        if (images.isEmpty()) Text("No imported images yet.")
        images.forEachIndexed { index, image ->
            TextButton(onClick = { onChoose(image) }, modifier = Modifier.fillMaxWidth()) {
                AsyncImage(model = image, contentDescription = "Imported image ${index + 1}",
                    modifier = Modifier.size(72.dp))
                Text("Choose image ${index + 1}")
            }
        }
    }
}
