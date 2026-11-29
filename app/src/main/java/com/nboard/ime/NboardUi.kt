package com.nboard.ime

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat

/** Presentation primitives shared by keyboard panels and settings. */
internal object NboardUi {
    private val toggleStates = arrayOf(intArrayOf(-android.R.attr.state_enabled),
        intArrayOf(android.R.attr.state_checked), intArrayOf())

    fun styleWindow(activity: Activity) {
        val background = color(activity, R.attr.colorKeyboardBg)
        activity.window.setBackgroundDrawable(ColorDrawable(background))
        val light = ColorUtils.calculateLuminance(background) > 0.5
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    fun toggle(context: Context, label: String, checked: Boolean, onChange: (Boolean) -> Unit): SwitchCompat =
        SwitchCompat(context).apply {
            text = label
            isChecked = checked
            minHeight = resources.getDimensionPixelSize(R.dimen.design_system_target)
            setTextAppearance(R.style.TextAppearance_Nboard_Label)
            thumbTintList = ColorStateList(toggleStates, intArrayOf(color(context, R.attr.colorActionDisabledText),
                color(context, R.attr.colorActionPrimaryBg), color(context, R.attr.colorKeyBg)))
            trackTintList = ColorStateList.valueOf(color(context, R.attr.colorKeySpecialBg))
            setOnCheckedChangeListener { _, value -> onChange(value) }
        }

    fun action(context: Context, label: String, primary: Boolean = false, onClick: () -> Unit): AppCompatButton {
        val overlay = if (primary) R.style.ThemeOverlay_Nboard_Action_Primary else R.style.ThemeOverlay_Nboard_Action
        return AppCompatButton(ContextThemeWrapper(context, overlay)).apply {
            text = label
            contentDescription = label
            setOnClickListener { onClick() }
        }
    }

    fun label(context: Context, text: String, heading: Boolean = false): TextView = TextView(context).apply {
        setTextAppearance(if (heading) R.style.TextAppearance_Nboard_Label_Heading else R.style.TextAppearance_Nboard_Label)
        this.text = text
        val verticalGap = resources.getDimensionPixelSize(R.dimen.design_system_gap)
        setPadding(0, verticalGap, 0, verticalGap)
    }

    fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    fun color(context: Context, attr: Int): Int {
        val value = TypedValue()
        require(context.theme.resolveAttribute(attr, value, true)) { "Unresolved theme color attribute: $attr" }
        return if (value.resourceId != 0) ContextCompat.getColor(context, value.resourceId) else value.data
    }
}
