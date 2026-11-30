package com.nboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** A horizontal rule made of evenly spaced dots, the dot-matrix divider used in Nothing's own apps. */
class DotRule @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val typed = context.obtainStyledAttributes(intArrayOf(R.attr.colorSpaceText))
        color = typed.getColor(0, 0xFF666666.toInt())
        typed.recycle()
    }
    private val radius = resources.displayMetrics.density
    private val pitch = radius * 5f

    override fun onDraw(canvas: Canvas) {
        var x = radius
        val y = height / 2f
        while (x < width) {
            canvas.drawCircle(x, y, radius, paint)
            x += pitch
        }
    }
}
