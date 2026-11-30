package com.nboard.ime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal data class KeyboardPanelContent(val view: View, val close: () -> Unit)

internal fun interface HandwritingPanelFactory {
    fun create(context: Context, onCommit: (String) -> Unit, onClose: () -> Unit): KeyboardPanelContent
}

/** Renders tool state and emits user actions; never chooses an editor or performs an edit. */
internal class KeyboardToolsView(
    root: View,
    private val scope: CoroutineScope,
    private val actions: KeyboardToolsActions,
    private val handwritingFactory: HandwritingPanelFactory,
    private val featureFactory: (Context, ToolPanel, () -> Unit) -> KeyboardPanelContent
) {

    private val context = root.context
    private val toolbar = root.findViewById<LinearLayout>(R.id.typingTools)
    private val row = root.findViewById<LinearLayout>(R.id.typingToolsRow)
    private val panel = root.findViewById<LinearLayout>(R.id.inputToolsPanel)
    private val pendingButton: AppCompatButton
    private val toolsButton: AppCompatImageButton
    private val editButton: AppCompatImageButton
    private val translateButton: AppCompatImageButton
    private val dictateButton: AppCompatImageButton
    private var selectionButton: AppCompatButton? = null
    private var handwriting: KeyboardPanelContent? = null
    private var shownPanel: ToolPanel? = null
    private var shownStickers: List<File> = emptyList()
    private var generation = 0L
    private var renderedState: KeyboardToolsState? = null

    private val toolCells = mutableListOf<View>()

    init {
        row.removeAllViews()
        row.gravity = Gravity.END
        toolsButton = addIcon("Tools", R.drawable.ic_tools_grid, KeyboardTool.TOOLS)
        editButton = addIcon("Edit", R.drawable.ic_text_cursor_lucide, KeyboardTool.EDIT)
        translateButton = addIcon("Translate", R.drawable.ic_languages_lucide, KeyboardTool.TRANSLATE)
        dictateButton = addIcon("Dictate", R.drawable.ic_mic_lucide, KeyboardTool.DICTATE)
        // Stays visible in every mode (emoji, clipboard, AI, password fields) so the keyboard can always be dismissed.
        addIcon("Hide keyboard", R.drawable.ic_chevron_down_lucide, KeyboardTool.HIDE, always = true)
        pendingButton = button("Insert scanned text") { actions.tool(KeyboardTool.CONFIRM_MEDIA) }.also {
            it.visibility = View.GONE
            toolbar.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    fun render(state: KeyboardToolsState) {
        if (state == renderedState) return
        toolbar.isVisible = true
        toolCells.forEach { it.isVisible = state.available }
        val desiredPanel = state.panel.takeIf { state.available }
        if (shownPanel != desiredPanel || desiredPanel == ToolPanel.STICKERS && shownStickers != state.stickers) {
            hidePanel()
            shownPanel = desiredPanel
            when (desiredPanel) {
                ToolPanel.EDIT -> showEditingPanel()
                ToolPanel.HANDWRITING -> showHandwriting()
                ToolPanel.STICKERS -> showStickers(state.stickers)
                null -> Unit
                else -> showFeature(desiredPanel)
            }
        }
        panel.isVisible = desiredPanel != null
        toolsButton.isSelected = desiredPanel == ToolPanel.TOOLS
        editButton.isSelected = desiredPanel == ToolPanel.EDIT
        translateButton.isSelected = desiredPanel == ToolPanel.TRANSLATION
        if (dictateButton.isSelected != state.voiceActive) {
            dictateButton.isSelected = state.voiceActive
            dictateButton.contentDescription = if (state.voiceActive) "Stop voice" else "Dictate"
            dictateButton.tooltipText = dictateButton.contentDescription
        }
        selectionButton?.apply {
            if (isSelected != state.selecting) {
                text = if (state.selecting) "Select: On" else "Select: Off"
                contentDescription = text
                isSelected = state.selecting
            }
        }
        pendingButton.apply {
            isVisible = state.available && state.pendingMedia != null
            val label = if (state.pendingMedia is MediaValue.Text) "Insert scanned text" else "Open imported sticker"
            if (!text.contentEquals(label)) {
                text = label
                contentDescription = label
            }
        }
        renderedState = state
    }

    fun hidePanel() {
        renderedState = null
        generation++
        handwriting?.close()
        handwriting = null
        selectionButton = null
        panel.removeAllViews()
        panel.isVisible = false
        shownPanel = null
        shownStickers = emptyList()
    }

    fun close() {
        hidePanel()
        row.removeAllViews()
        toolbar.removeView(pendingButton)
    }

    private fun dp(value: Int) = NboardUi.dp(context, value)

    private fun button(label: String, action: () -> Unit): AppCompatButton =
        NboardUi.action(context, label, onClick = action).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).also { it.marginEnd = dp(4) }
        }

    private fun addIcon(label: String, icon: Int, tool: KeyboardTool, always: Boolean = false): AppCompatImageButton {
        val control = AppCompatImageButton(context).apply {
            setImageResource(icon)
            setBackgroundResource(R.drawable.nboard_tool_background)
            imageTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
                intArrayOf(ContextCompat.getColor(context, R.color.ai_text),
                    NboardUi.color(context, R.attr.colorKeyText)))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = label
            tooltipText = label
            setOnClickListener { actions.tool(tool) }
        }
        val cell = FrameLayout(context).apply {
            addView(control, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        }
        if (always) {
            row.addView(cell, LinearLayout.LayoutParams(dp(56), dp(48), 0f))
        } else {
            toolCells.add(cell)
            row.addView(cell, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        return control
    }

    private fun showEditingPanel() {
        listOf("Select all" to EditorAction.SELECT_ALL, "Copy" to EditorAction.COPY,
            "Cut" to EditorAction.CUT, "Paste" to EditorAction.PASTE,
            "Undo" to EditorAction.UNDO, "Redo" to EditorAction.REDO).chunked(3).forEach { group ->
            panel.addView(LinearLayout(context).apply {
                group.forEach { (label, action) -> addView(button(label) { actions.edit(action) }) }
            })
        }
        val cursorRow = LinearLayout(context)
        selectionButton = button("Select: Off") { actions.edit(EditorAction.TOGGLE_SELECTION) }
        cursorRow.addView(selectionButton)
        listOf("Left" to EditorAction.LEFT, "Right" to EditorAction.RIGHT,
            "Up" to EditorAction.UP, "Down" to EditorAction.DOWN).forEach { (label, action) ->
            cursorRow.addView(button(label) { actions.edit(action) })
        }
        panel.addView(HorizontalScrollView(context).apply { addView(cursorRow) })
        val jumpRow = LinearLayout(context)
        listOf("Word ‹" to EditorAction.WORD_LEFT, "Word ›" to EditorAction.WORD_RIGHT,
            "Line start" to EditorAction.LINE_START, "Line end" to EditorAction.LINE_END).forEach { (label, action) ->
            jumpRow.addView(button(label) { actions.edit(action) })
        }
        jumpRow.addView(button("Translate EN ⇄ FR") { actions.edit(EditorAction.TRANSLATE_INLINE) })
        panel.addView(HorizontalScrollView(context).apply { addView(jumpRow) })
        panel.addView(NboardUi.label(context,
            "Hold Space to move the cursor. Add a second finger on Space to select text."))
        panel.addView(button("Keyboard", actions::closePanel))
    }

    private fun showHandwriting() {
        val content = handwritingFactory.create(context, actions::handwriting, actions::closePanel)
        handwriting = content
        panel.addView(ScrollView(context).apply { addView(content.view) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                minOf(dp(480), (context.resources.displayMetrics.heightPixels * 0.6f).toInt())))
    }

    private fun showFeature(kind: ToolPanel) {
        val content = featureFactory(context, kind, actions::closePanel)
        handwriting = content
        val height = if (kind == ToolPanel.TOOLS) minOf(dp(480),
            (context.resources.displayMetrics.heightPixels * 0.6f).toInt())
        else minOf(dp(360), (context.resources.displayMetrics.heightPixels * 0.4f).toInt())
        panel.addView(content.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
    }

    private fun showStickers(files: List<File>) {
        shownStickers = files
        val imageGeneration = generation
        panel.addView(LinearLayout(context).apply {
            addView(button("Import sticker") { actions.tool(KeyboardTool.IMPORT_STICKER) })
            addView(button("Keyboard", actions::closePanel))
        })
        val gallery = LinearLayout(context)
        panel.addView(HorizontalScrollView(context).apply { addView(gallery) })
        if (files.isEmpty()) gallery.addView(NboardUi.label(context, "Import an image to create a sticker."))
        files.forEach { file ->
            val card = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val image = ImageView(context).apply {
                contentDescription = "Insert sticker"
                scaleType = ImageView.ScaleType.FIT_CENTER
                isFocusable = true
                setOnClickListener { actions.sticker(file) }
            }
            card.addView(image, LinearLayout.LayoutParams(dp(112), dp(112)))
            card.addView(button("Delete") { actions.deleteSticker(file) })
            gallery.addView(card)
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 8 })
                }
                if (generation == imageGeneration && shownPanel == ToolPanel.STICKERS) image.setImageBitmap(bitmap)
            }
        }
    }
}
