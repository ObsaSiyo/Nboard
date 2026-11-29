package com.nboard.ime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

@Composable
internal fun StickerCreationScreen(state: StickerCreationState, onAction: (StickerCreationAction) -> Unit, onClose: () -> Unit) {
    FeatureSurface("Create sticker", onClose = {
        onAction(StickerCreationAction.Dismiss)
        onClose()
    }) {
        StickerCreationMode.entries.forEach { mode ->
            TextButton(onClick = { onAction(StickerCreationAction.Mode(mode)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text((if (state.mode == mode) "✓ " else "") + when (mode) {
                    StickerCreationMode.SUBJECT -> "Cut out photo subject"
                    StickerCreationMode.AVATAR -> "Make avatar"
                    StickerCreationMode.EMOJI_MIX -> "Combine emojis"
                    StickerCreationMode.PROMPT -> "Generate with configured provider"
                })
            }
        }
        when (state.mode) {
            StickerCreationMode.SUBJECT -> {
                Text("On-device ML Kit subject segmentation. Model requires an explicit download through Google Play services.")
                Button(onClick = { onAction(StickerCreationAction.InstallModel) }, enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(if (state.modelInstalled) "Recheck subject model" else "Download subject model") }
                Button(onClick = { onAction(StickerCreationAction.ChooseSource) }, enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Choose imported image") }
                state.source?.let { Text("Selected: ${it.name}") }
            }
            StickerCreationMode.AVATAR -> {
                Text("Original, locally rendered avatar. Change features before creating a preview.")
                StickerAvatarStepper("Skin", state.avatar.skin, 5) { onAction(StickerCreationAction.AvatarChanged(state.avatar.copy(skin = it))) }
                StickerAvatarStepper("Hair", state.avatar.hair, 5) { onAction(StickerCreationAction.AvatarChanged(state.avatar.copy(hair = it))) }
                StickerAvatarStepper("Eyes", state.avatar.eyes, 4) { onAction(StickerCreationAction.AvatarChanged(state.avatar.copy(eyes = it))) }
                StickerAvatarStepper("Mouth", state.avatar.mouth, 4) { onAction(StickerCreationAction.AvatarChanged(state.avatar.copy(mouth = it))) }
                StickerAvatarStepper("Accessory", state.avatar.accessory, 4) { onAction(StickerCreationAction.AvatarChanged(state.avatar.copy(accessory = it))) }
                StickerAvatarStepper("Background", state.avatar.background, 5) { onAction(StickerCreationAction.AvatarChanged(state.avatar.copy(background = it))) }
            }
            StickerCreationMode.EMOJI_MIX -> {
                Text("Locally draw your device’s emoji glyphs in a new composition; no Google sticker assets.")
                OutlinedTextField(value = state.firstEmoji, onValueChange = { onAction(StickerCreationAction.EmojisChanged(it, state.secondEmoji)) },
                    label = { Text("First emoji") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = state.secondEmoji, onValueChange = { onAction(StickerCreationAction.EmojisChanged(state.firstEmoji, it)) },
                    label = { Text("Second emoji") }, modifier = Modifier.fillMaxWidth())
            }
            StickerCreationMode.PROMPT -> {
                Text("Your prompt goes to the provider you configure. Generating can cost money under your provider’s pricing. No request is sent until you press Generate.")
                OutlinedTextField(state.endpoint, { onAction(StickerCreationAction.ProviderChanged(it, state.model)) },
                    label = { Text("HTTPS images/generations URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(state.model, { onAction(StickerCreationAction.ProviderChanged(state.endpoint, it)) },
                    label = { Text("Provider image model") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Text(if (state.keySaved) "API key saved on this device; leave blank to keep it." else "No API key saved.")
                OutlinedTextField(state.apiKeyInput, { onAction(StickerCreationAction.KeyChanged(it)) },
                    label = { Text("New API key") }, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                Button(onClick = { onAction(StickerCreationAction.SaveConfiguration) }, enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Save provider settings") }
                TextButton(onClick = { onAction(StickerCreationAction.ClearKey) }, enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Clear API key on next save") }
                OutlinedTextField(state.prompt, { onAction(StickerCreationAction.PromptChanged(it)) },
                    label = { Text("Describe a sticker") }, modifier = Modifier.fillMaxWidth())
            }
        }
        Button(onClick = { onAction(StickerCreationAction.Generate) }, enabled = !state.busy,
            modifier = Modifier.heightIn(min = 48.dp)) { Text(if (state.mode == StickerCreationMode.PROMPT) "Generate preview (may incur charges)" else "Create preview") }
        state.status?.let { Text(it) }
        state.preview?.let { file ->
            AsyncImage(model = file, contentDescription = "Sticker preview", modifier = Modifier.size(160.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onAction(StickerCreationAction.Save) }, enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Save to Stickers") }
                Button(onClick = { onAction(StickerCreationAction.Insert) }, enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Insert") }
            }
        }
    }
}

@Composable
private fun StickerAvatarStepper(label: String, value: Int, options: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("$label: ${value + 1}")
        TextButton(onClick = { onChange((value + options - 1) % options) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Previous $label") }
        TextButton(onClick = { onChange((value + 1) % options) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Next $label") }
    }
}
