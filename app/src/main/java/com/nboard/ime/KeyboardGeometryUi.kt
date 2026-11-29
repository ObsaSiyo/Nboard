package com.nboard.ime

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** This handle belongs to the floating input window, not a separate non-typing overlay. */
@Composable
internal fun KeyboardGeometryDragHandle(
    onAction: (KeyboardGeometryAction) -> Unit
) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).heightIn(min = 48.dp)
        .pointerInput(onAction) {
            detectDragGestures(onDragEnd = { onAction(KeyboardGeometryAction.GestureFinished) },
                onDragCancel = { onAction(KeyboardGeometryAction.GestureFinished) }) { change, delta ->
                change.consume()
                onAction(KeyboardGeometryAction.Dragged(delta.x.roundToInt(), delta.y.roundToInt()))
            }
        }.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Drag keyboard", color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp))
        Text("Resize", color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 12.dp)
                .pointerInput(onAction) {
                    detectDragGestures(
                        onDragEnd = { onAction(KeyboardGeometryAction.GestureFinished) },
                        onDragCancel = { onAction(KeyboardGeometryAction.GestureFinished) }
                    ) { change, delta ->
                        change.consume()
                        onAction(KeyboardGeometryAction.Resized(delta.x.roundToInt(), delta.y.roundToInt()))
                    }
                })
        TextButton(onClick = { onAction(KeyboardGeometryAction.Dock) },
            modifier = Modifier.heightIn(min = 48.dp)) { Text("Dock") }
    }
}

@Composable
internal fun KeyboardGeometryScreen(
    state: KeyboardGeometryState,
    onAction: (KeyboardGeometryAction) -> Unit,
    onClose: () -> Unit
) {
    FeatureSurface("Size & position", onClose) {
        if (state.mode == KeyboardGeometryMode.DOCKED) {
            Text("The keyboard is docked. Your full-width or one-handed placement stays unchanged.")
            TextButton(onClick = {
                onAction(KeyboardGeometryAction.FloatKeyboard(
                    (state.viewport.width * 0.84f).roundToInt(),
                    (state.viewport.usableHeight * 0.38f).roundToInt()))
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Float keyboard") }
        } else {
            val density = state.viewport.density.takeIf { it.isFinite() && it > 0f } ?: 1f
            Text("Saved floating size: ${(state.rectangle.width / density).roundToInt()} × " +
                "${(state.rectangle.height / density).roundToInt()} dp")
            if (state.contentExpanded)
                Text("Tools fill the safe screen while open. Resizing here changes the saved floating size; closing tools restores it.")
            else Text("Drag the bar above the keys to move or resize the keyboard.")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { onAction(KeyboardGeometryAction.Resized(-step(state), 0));
                    onAction(KeyboardGeometryAction.GestureFinished) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Narrower") }
                TextButton(onClick = { onAction(KeyboardGeometryAction.Resized(step(state), 0));
                    onAction(KeyboardGeometryAction.GestureFinished) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wider") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { onAction(KeyboardGeometryAction.Resized(0, -step(state)));
                    onAction(KeyboardGeometryAction.GestureFinished) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Shorter") }
                TextButton(onClick = { onAction(KeyboardGeometryAction.Resized(0, step(state)));
                    onAction(KeyboardGeometryAction.GestureFinished) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Taller") }
            }
            TextButton(onClick = { onAction(KeyboardGeometryAction.Dock) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Dock keyboard") }
        }
    }
}

private fun step(state: KeyboardGeometryState): Int = (24 * state.viewport.density).roundToInt().coerceAtLeast(1)
