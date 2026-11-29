package com.nboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import android.widget.ArrayAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner

/** Transient handwriting input; the view owns only drawing and presentation. */
internal class HandwritingPanel(
    context: Context,
    initialState: HandwritingState,
    private val actions: HandwritingActions,
    private val onCommit: (String) -> Unit,
    private val onClose: () -> Unit
) : LinearLayout(context) {
    private val backgroundColor = NboardUi.color(context, R.attr.colorKeyboardBg)
    private val foregroundColor = NboardUi.color(context, R.attr.colorKeyText)
    private val keyColor = NboardUi.color(context, R.attr.colorKeyBg)
    private val modelPicker = Spinner(context)
    private val status = NboardUi.label(context, "")
    private val download = NboardUi.action(context, "Download model") { actions.download() }
    private val delete = NboardUi.action(context, "Delete model") { actions.delete() }
    private val recognize = NboardUi.action(context, "Recognize", primary = true) { actions.recognize(drawing.strokes()) }
    private val clear = NboardUi.action(context, "Clear") { drawing.clearStrokes() }
    private val undo = NboardUi.action(context, "Undo") { drawing.undoStroke() }
    private val candidates = LinearLayout(context)
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        isIndeterminate = true
        visibility = View.GONE
        contentDescription = "Handwriting operation in progress"
    }
    private val drawing = InkCanvas(context)
    private var selectedIndex = initialState.selectedIndex
    private var inputClosed = initialState.closed
    private var closed = false
    private var renderedCandidateVersion = -1L

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
        setBackgroundColor(backgroundColor)
        contentDescription = "Handwriting input panel. Draw letters, recognize, then choose a suggestion. Models are downloaded only when requested."
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(row().apply {
            addView(NboardUi.label(context, "Handwriting", heading = true), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(NboardUi.action(context, "Close", onClick = onClose))
        })
        val modelRow = row()
        modelRow.addView(NboardUi.label(context, "Language"))
        modelRow.addView(modelPicker, LayoutParams(0, dp(48), 1f))
        addView(modelRow)
        addView(row().apply {
            addView(download, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(delete, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        })
        addView(progress, LayoutParams(LayoutParams.MATCH_PARENT, dp(3)))
        addView(status)
        addView(drawing, LayoutParams(LayoutParams.MATCH_PARENT, dp(140)))
        addView(row().apply {
            addView(undo, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(clear, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(recognize, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        })
        val suggestions = HorizontalScrollView(context).apply {
            isFillViewport = true
            addView(candidates)
        }
        addView(suggestions, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        candidates.orientation = HORIZONTAL
        modelPicker.contentDescription = "Handwriting recognition language"

        if (initialState.models.isNotEmpty()) {
            modelPicker.adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                initialState.models.map { it.label }
            )
            modelPicker.setSelection(initialState.selectedIndex)
            modelPicker.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (closed || inputClosed || position == selectedIndex) return
                    drawing.clearStrokes()
                    actions.selectLanguage(position)
                }
            }
        }
        render(initialState)
    }

    fun close() {
        if (closed) return
        closed = true
        modelPicker.onItemSelectedListener = null
        candidates.removeAllViews()
        drawing.clearStrokes(notify = false)
    }

    fun render(state: HandwritingState) {
        if (closed) return
        selectedIndex = state.selectedIndex
        inputClosed = state.closed
        if (state.selectedIndex >= 0 && modelPicker.selectedItemPosition != state.selectedIndex) {
            modelPicker.setSelection(state.selectedIndex)
        }
        status.text = state.status
        progress.visibility = if (state.busy) View.VISIBLE else View.GONE
        modelPicker.isEnabled = !state.closed && state.models.isNotEmpty()
        download.isEnabled = !state.closed && !state.busy && state.selectedIndex >= 0 && !state.downloaded
        delete.isEnabled = !state.closed && !state.busy && state.downloaded
        recognize.isEnabled = !state.closed && !state.busy && state.downloaded && state.hasInk
        clear.isEnabled = !state.closed && state.hasInk
        undo.isEnabled = !state.closed && state.hasInk
        if (renderedCandidateVersion != state.candidateVersion) {
            renderedCandidateVersion = state.candidateVersion
            candidates.removeAllViews()
            state.candidates.forEachIndexed { index, text ->
                candidates.addView(NboardUi.action(context, text) {
                    val chosen = actions.candidateAt(index, state.candidateVersion)
                    if (chosen != null) {
                        onCommit(chosen)
                        drawing.clearStrokes()
                    }
                }.apply { contentDescription = "Insert $text" })
            }
        }
    }

    private fun row() = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }


    private fun dp(value: Int) = NboardUi.dp(context, value)

    private inner class InkCanvas(context: Context) : View(context) {
        private val completed = mutableListOf<List<HandwritingPoint>>()
        private var current: MutableList<HandwritingPoint>? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = foregroundColor
            strokeWidth = dp(3).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }
        private val path = Path()

        init {
            setBackgroundColor(keyColor)
            contentDescription = "Handwriting drawing area. Draw with a finger or stylus."
        }

        fun strokes(): List<List<HandwritingPoint>> = completed

        fun clearStrokes(notify: Boolean = true) {
            current = null
            completed.clear()
            invalidate()
            if (notify) actions.inkChanged(false)
        }

        fun undoStroke() {
            if (completed.isNotEmpty()) {
                completed.removeAt(completed.lastIndex)
                inkChanged()
            }
        }

        private fun inkChanged() {
            invalidate()
            actions.inkChanged(completed.isNotEmpty())
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            for (points in completed) drawStroke(canvas, points)
            current?.let { drawStroke(canvas, it) }
        }

        private fun drawStroke(canvas: Canvas, points: List<HandwritingPoint>) {
            if (points.isEmpty()) return
            path.reset()
            path.moveTo(points[0].x, points[0].y)
            if (points.size == 1) canvas.drawPoint(points[0].x, points[0].y, paint) else {
                for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
                canvas.drawPath(path, paint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (closed || inputClosed) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    current = mutableListOf(HandwritingPoint(event.x, event.y, event.eventTime))
                    inkChanged()
                }
                MotionEvent.ACTION_MOVE -> {
                    val points = current ?: return false
                    for (i in 0 until event.historySize) {
                        points.add(HandwritingPoint(event.getHistoricalX(i), event.getHistoricalY(i), event.getHistoricalEventTime(i)))
                    }
                    points.add(HandwritingPoint(event.x, event.y, event.eventTime))
                    inkChanged()
                }
                MotionEvent.ACTION_UP -> {
                    val points = current ?: return false
                    points.add(HandwritingPoint(event.x, event.y, event.eventTime))
                    completed.add(points)
                    current = null
                    inkChanged()
                    performClick()
                }
                MotionEvent.ACTION_CANCEL -> {
                    current = null
                    inkChanged()
                }
                else -> return false
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}
