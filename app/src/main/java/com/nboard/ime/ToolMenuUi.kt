package com.nboard.ime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private data class ToolTile(val label: String, val icon: Int, val tool: KeyboardTool)

private val toolRows = listOf(
    ToolTile("Edit", R.drawable.ic_text_cursor_lucide, KeyboardTool.EDIT),
    ToolTile("Handwrite", R.drawable.ic_edit_tool, KeyboardTool.HANDWRITE),
    ToolTile("Scan", R.drawable.ic_scan_tool, KeyboardTool.SCAN),
    ToolTile("Stickers", R.drawable.ic_sticker_lucide, KeyboardTool.STICKERS),
    ToolTile("Create sticker", R.drawable.ic_wand_lucide, KeyboardTool.CREATE_STICKER),
    ToolTile("GIFs", R.drawable.ic_gif_tool, KeyboardTool.GIFS),
    ToolTile("Translate", R.drawable.ic_languages_lucide, KeyboardTool.TRANSLATE),
    ToolTile("Languages", R.drawable.ic_globe_lucide, KeyboardTool.LANGUAGE),
    ToolTile("Codes", R.drawable.ic_hash_lucide, KeyboardTool.CODES),
    ToolTile("Size & position", R.drawable.ic_resize_tool, KeyboardTool.GEOMETRY),
    ToolTile("Layout", R.drawable.ic_panel_bottom_lucide, KeyboardTool.LAYOUT),
    ToolTile("Sync dictionary", R.drawable.ic_sync_tool, KeyboardTool.SYNC),
    ToolTile("Dictate", R.drawable.ic_mic_lucide, KeyboardTool.DICTATE),
    ToolTile("Voice model", R.drawable.ic_arrow_down_lucide, KeyboardTool.VOICE_MODEL),
    ToolTile("Settings", R.drawable.ic_wrench_lucide, KeyboardTool.SETTINGS)
).chunked(4)
/** Stateless presentation: all navigation and editor effects belong to the caller. */
@Composable
internal fun ToolMenuScreen(onTool: (KeyboardTool) -> Unit, onClose: () -> Unit) {
    FeatureSurface("Tools", onClose) {
        for (row in toolRows) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (tile in row) {
                    Surface(onClick = { onTool(tile.tool) }, shape = MaterialTheme.shapes.medium,
                        color = androidx.compose.ui.graphics.Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 64.dp)) {
                        Column(Modifier.padding(horizontal = 2.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                            Icon(painterResource(tile.icon), contentDescription = null, modifier = Modifier.size(22.dp))
                            Text(tile.label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                                maxLines = 2)
                        }
                    }
                }
                // Keep the last row's cells the same width as full rows.
                repeat(4 - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private val layoutOptions = listOf("Full width" to OneHandMode.CENTER,
    "Left hand" to OneHandMode.LEFT, "Right hand" to OneHandMode.RIGHT)

@Composable
internal fun KeyboardLayoutScreen(mode: OneHandMode, onSelect: (OneHandMode) -> Unit, onClose: () -> Unit) {
    FeatureSurface("Layout", onClose) {
        for ((label, option) in layoutOptions) {
            OutlinedButton(onClick = { onSelect(option) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { role = Role.RadioButton; selected = mode == option }) {
                Text(if (mode == option) "$label · Active" else label)
            }
        }
    }
}
