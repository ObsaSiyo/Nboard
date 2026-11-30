package com.nboard.ime

import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.view.ViewCompat
import java.util.WeakHashMap

internal class IconPresentation(
    val theme: android.content.Context,
    val resource: Int,
    val tint: Int
)

data class HapticEffectSpec(
    val durationMs: Long,
    val amplitude: Int
)

private val lightHaptic = HapticEffectSpec(6L, 60)
private val mediumHaptic = HapticEffectSpec(10L, 120)
private val strongHaptic = HapticEffectSpec(16L, 200)
private val lightVibration by lazy { VibrationEffect.createOneShot(lightHaptic.durationMs, lightHaptic.amplitude) }
private val mediumVibration by lazy { VibrationEffect.createOneShot(mediumHaptic.durationMs, mediumHaptic.amplitude) }
private val strongVibration by lazy { VibrationEffect.createOneShot(strongHaptic.durationMs, strongHaptic.amplitude) }

internal fun hapticEffectSpec(mode: HapticMode): HapticEffectSpec? = when (mode) {
    HapticMode.LIGHT -> lightHaptic
    HapticMode.MEDIUM -> mediumHaptic
    HapticMode.STRONG -> strongHaptic
    HapticMode.OFF, HapticMode.SYSTEM -> null
}

private fun hapticVibration(mode: HapticMode): VibrationEffect? = when (mode) {
    HapticMode.LIGHT -> lightVibration
    HapticMode.MEDIUM -> mediumVibration
    HapticMode.STRONG -> strongVibration
    HapticMode.OFF, HapticMode.SYSTEM -> null
}

internal fun NboardImeService.bindPressAction(view: View, onTap: () -> Unit) {
    configureKeyTouch(view, repeatOnHold = false, longPressAction = null, tapOnDown = false, onTap = onTap)
}

internal fun NboardImeService.configureSpacebarTouch() {
    var lastX = 0f
    var lastY = 0f
    var downX = 0f
    var downY = 0f
    var accumulatedX = 0f
    var accumulatedY = 0f
    var cursorMode = false
    var selecting = false
    var dragEnabled = false
    var pointerId = 0
    var session = 0L
    var baseAlpha = 1f
    var originalLabel: CharSequence = ""
    var longPress: Runnable? = null
    val stepX = dp(SPACEBAR_CURSOR_STEP_DP).toFloat()
    val stepY = dp(24).toFloat()
    val deadzone = dp(SPACEBAR_CURSOR_DEADZONE_DP).toFloat()

    fun enterCursorMode() {
        if (!dragEnabled || session != editorSessionId) return
        stopVoiceInput(forceCancel = true)
        cursorMode = true
        spaceButton.text = if (selecting) "Select text" else "Move cursor"
    }

    fun release(view: View) {
        longPress?.let(view::removeCallbacks)
        longPress = null
        view.isPressed = false
        view.alpha = baseAlpha
        KeyboardMotion.release(view)
        spaceButton.text = originalLabel
    }

    spaceButton.contentDescription = "Space. Hold and drag to move cursor; add a second finger to select."
    spaceButton.setOnClickListener { handleSpaceTap() }
    spaceButton.setOnTouchListener { view, event ->
        if (!view.isEnabled) return@setOnTouchListener false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                session = editorSessionId
                pointerId = event.getPointerId(0)
                dragEnabled = !isAiPromptInputActive() && !isEmojiSearchInputActive() && !isClipboardOpen
                cursorMode = false
                selecting = trackpadSelectionEnabled
                downX = event.x
                downY = event.y
                lastX = downX
                lastY = downY
                accumulatedX = 0f
                accumulatedY = 0f
                originalLabel = spaceButton.text
                baseAlpha = view.alpha
                view.isPressed = true
                view.alpha = (baseAlpha * KEY_PRESSED_ALPHA).coerceAtLeast(MIN_PRESSED_ALPHA)
                KeyboardMotion.press(view)
                performKeyHaptic(view)
                longPress = Runnable { if (view.isPressed) enterCursorMode() }
                view.postDelayed(longPress!!, ViewConfiguration.getLongPressTimeout().toLong())
                true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (dragEnabled) {
                    selecting = true
                    enterCursorMode()
                }
                true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointerId) {
                    val remaining = if (event.actionIndex == 0) 1 else 0
                    pointerId = event.getPointerId(remaining)
                    lastX = event.getX(remaining)
                    lastY = event.getY(remaining)
                }
                true
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointerId)
                if (dragEnabled && session == editorSessionId && index >= 0) {
                    val x = event.getX(index)
                    val y = event.getY(index)
                    if (!cursorMode && (kotlin.math.abs(x - downX) >= deadzone ||
                            kotlin.math.abs(y - downY) >= deadzone)) enterCursorMode()
                    if (cursorMode) {
                        accumulatedX += x - lastX
                        accumulatedY += y - lastY
                        while (accumulatedX >= stepX) {
                            sendTrackpadKey(KeyEvent.KEYCODE_DPAD_RIGHT, selecting)
                            accumulatedX -= stepX
                        }
                        while (accumulatedX <= -stepX) {
                            sendTrackpadKey(KeyEvent.KEYCODE_DPAD_LEFT, selecting)
                            accumulatedX += stepX
                        }
                        while (accumulatedY >= stepY) {
                            sendTrackpadKey(KeyEvent.KEYCODE_DPAD_DOWN, selecting)
                            accumulatedY -= stepY
                        }
                        while (accumulatedY <= -stepY) {
                            sendTrackpadKey(KeyEvent.KEYCODE_DPAD_UP, selecting)
                            accumulatedY += stepY
                        }
                    }
                    lastX = x
                    lastY = y
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                release(view)
                if (!cursorMode && session == editorSessionId) view.performClick()
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                release(view)
                true
            }
            else -> false
        }
    }
}

internal fun NboardImeService.sendTrackpadKey(keyCode: Int, selecting: Boolean, extraMeta: Int = 0) {
    val connection = currentInputConnection ?: return
    val metaState = (if (selecting) KeyEvent.META_SHIFT_ON else 0) or extraMeta
    // TextView movement methods also consult the editor's held-key state.
    if (selecting) connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT))
    connection.sendKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
    connection.sendKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0, metaState))
    if (selecting) connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT))
}

internal fun NboardImeService.handleSpaceTap() {
    if (isAiPromptInputActive()) {
        appendPromptText(" ")
    } else if (isEmojiSearchInputActive()) {
        appendEmojiSearchText(" ")
    } else {
        val inputConnection = currentInputConnection
        val charBeforeSpace = inputConnection
            ?.getTextBeforeCursor(1, 0)
            ?.toString()
            ?.lastOrNull()
        commitKeyText(" ")
        if (isNumbersMode &&
            charBeforeSpace?.isDigit() == true &&
            returnToLettersAfterNumberSpaceEnabled &&
            smartTypingBehavior.shouldReturnToLettersAfterNumberSpace()
        ) {
            isNumbersMode = false
            isSymbolsSubmenuOpen = false
            renderKeyRows()
            refreshUi()
        }
    }
}


internal fun NboardImeService.setIcon(button: ImageButton, drawableRes: Int, tintColorRes: Int) {
    val resolvedTint = if (drawableRes == R.drawable.ic_ai_custom) R.color.ai_text else tintColorRes
    val previous = iconPresentations[button]
    if (previous != null && previous.theme === keyboardUiContext && previous.resource == drawableRes &&
        previous.tint == resolvedTint
    ) return
    val drawable = uiDrawable(drawableRes)?.mutate() ?: return
    drawable.setTint(uiColor(resolvedTint))
    button.setImageDrawable(drawable)
    describeIcon(button, button.resources.getResourceEntryName(drawableRes))
    button.scaleType = ImageView.ScaleType.CENTER_INSIDE
    button.setPadding(dp(8), dp(8), dp(8), dp(8))
    iconPresentations[button] = IconPresentation(keyboardUiContext, drawableRes, resolvedTint)
}

internal fun NboardImeService.recordLetterKeyTouch(view: View, letter: Char, rawX: Float, rawY: Float) {
    val location = typingSession.touchLocation
    view.getLocationOnScreen(location)
    val centerX = location[0] + view.width / 2f
    val centerY = location[1] + view.height / 2f
    val dx = rawX - centerX
    val dy = rawY - centerY
    val ownDistanceSquared = dx * dx + dy * dy
    var nearest: Char? = null
    var nearestDistanceSquared = Float.POSITIVE_INFINITY
    swipeLetterKeyByView.forEach { (other, token) ->
        if (other === view || !other.isShown || other.width == 0 || other.height == 0) return@forEach
        val candidate = token.singleOrNull() ?: return@forEach
        other.getLocationOnScreen(location)
        val otherDx = rawX - location[0] - other.width / 2f
        val otherDy = rawY - location[1] - other.height / 2f
        val distanceSquared = otherDx * otherDx + otherDy * otherDy
        if (distanceSquared < nearestDistanceSquared) {
            nearest = candidate
            nearestDistanceSquared = distanceSquared
        }
    }
    val keySize = minOf(view.width, view.height).toFloat()
    val alternative = nearest.takeIf {
        nearestDistanceSquared <= ownDistanceSquared * 1.35f * 1.35f &&
            nearestDistanceSquared <= keySize * keySize
    }
    typingSession.recordLetterTouch(letter, alternative)
}

internal fun NboardImeService.configureKeyTouch(
    view: View,
    repeatOnHold: Boolean,
    longPressAction: ((View, Float, Float) -> Unit)?,
    swipeToken: String? = null,
    tapOnDown: Boolean = true,
    onLongPressEnd: (() -> Unit)? = null,
    onTap: () -> Unit
) {
    var longPressTriggered = false
    var currentRawX = 0f
    var currentRawY = 0f
    var longPressStartX = 0f
    var longPressStartY = 0f
    var baseAlpha = 1f
    var repeatRunnable: Runnable? = null
    var longPressRunnable: Runnable? = null
    var swipeActiveForThisPointer = false

    fun tap() {
        swipeToken?.singleOrNull()?.let { letter ->
            recordLetterKeyTouch(view, letter, longPressStartX, longPressStartY)
        }
        onTap()
    }

    // Switch Access and TalkBack scan only clickable, focusable nodes.
    view.isClickable = true
    view.isFocusable = true
    // Screen readers activate keys with accessibility actions instead of raw touches.
    ViewCompat.setAccessibilityDelegate(view, object : androidx.core.view.AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            if (longPressAction != null) info.addAction(androidx.core.view.accessibility.AccessibilityNodeInfoCompat.ACTION_LONG_CLICK)
        }

        override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean = when {
            !host.isEnabled -> super.performAccessibilityAction(host, action, args)
            action == androidx.core.view.accessibility.AccessibilityNodeInfoCompat.ACTION_CLICK -> { tap(); true }
            action == androidx.core.view.accessibility.AccessibilityNodeInfoCompat.ACTION_LONG_CLICK && longPressAction != null -> {
                val where = IntArray(2).also(host::getLocationOnScreen)
                longPressAction.invoke(host, where[0] + host.width / 2f, where[1] + host.height / 2f)
                true
            }
            else -> super.performAccessibilityAction(host, action, args)
        }
    })

    view.setOnTouchListener { touchedView, event ->
        if (!touchedView.isEnabled) {
            return@setOnTouchListener false
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                currentRawX = event.rawX
                currentRawY = event.rawY
                longPressStartX = event.rawX
                longPressStartY = event.rawY
                longPressTriggered = false
                baseAlpha = touchedView.alpha
                swipeActiveForThisPointer = swipeToken != null &&
                    shouldHandleSwipeTyping() &&
                    beginSwipeTyping(touchedView, swipeToken, event.rawX, event.rawY)

                touchedView.isPressed = true
                touchedView.alpha = (baseAlpha * KEY_PRESSED_ALPHA).coerceAtLeast(MIN_PRESSED_ALPHA)
                KeyboardMotion.press(touchedView)
                performKeyHaptic(touchedView)

                if (repeatOnHold) {
                    tap()
                    repeatRunnable = object : Runnable {
                        override fun run() {
                            tap()
                            touchedView.postDelayed(this, KEY_REPEAT_INTERVAL_MS)
                        }
                    }
                    touchedView.postDelayed(repeatRunnable!!, KEY_REPEAT_START_DELAY_MS)
                } else if (longPressAction != null) {
                    if (tapOnDown) {
                        tap()
                    }
                    longPressRunnable = Runnable {
                        longPressTriggered = true
                        swipeActiveForThisPointer = false
                        cancelSwipeTyping()
                        longPressAction.invoke(touchedView, currentRawX, currentRawY)
                    }
                    val longPressDelay = minOf(
                        ViewConfiguration.getLongPressTimeout().toLong(),
                        VARIANT_LONG_PRESS_TIMEOUT_MS
                    )
                    touchedView.postDelayed(longPressRunnable!!, longPressDelay)
                } else if (tapOnDown) {
                    tap()
                }
                true
            }

            MotionEvent.ACTION_MOVE -> {
                currentRawX = event.rawX
                currentRawY = event.rawY
                if (swipeActiveForThisPointer) {
                    val isSwipingNow = updateSwipeTyping(currentRawX, currentRawY)
                    if (isSwipingNow) {
                        longPressRunnable?.let { touchedView.removeCallbacks(it) }
                        longPressRunnable = null
                    }
                }
                if (longPressTriggered) {
                    val dx = currentRawX - longPressStartX
                    val dy = currentRawY - longPressStartY
                    val distance = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    if (distance < dp(HOLD_SELECTION_DEADZONE_DP).toFloat()) {
                        return@setOnTouchListener true
                    }
                    if (activeVariantSession != null) {
                        updateVariantSelection(currentRawX, currentRawY)
                    } else if (activeSwipePopupSession != null) {
                        updateSwipePopupSelection(currentRawX, currentRawY)
                    }
                }
                true
            }

            MotionEvent.ACTION_UP -> {
                touchedView.isPressed = false
                touchedView.alpha = baseAlpha
                KeyboardMotion.release(touchedView)

                repeatRunnable?.let { touchedView.removeCallbacks(it) }
                repeatRunnable = null
                longPressRunnable?.let { touchedView.removeCallbacks(it) }
                longPressRunnable = null

                if (swipeActiveForThisPointer && !longPressTriggered) {
                    swipeActiveForThisPointer = false
                    updateSwipeTyping(event.rawX, event.rawY)
                    if (finishSwipeTypingAndCommit()) {
                        return@setOnTouchListener true
                    }
                }

                if (longPressTriggered) {
                    onLongPressEnd?.invoke()
                    if (activeVariantSession != null) {
                        commitSelectedVariant()
                        return@setOnTouchListener true
                    }
                    if (activeSwipePopupSession != null) {
                        commitSelectedSwipePopup()
                        return@setOnTouchListener true
                    }
                }

                if (!repeatOnHold && !tapOnDown && !longPressTriggered) {
                    tap()
                }
                true
            }

            MotionEvent.ACTION_CANCEL -> {
                touchedView.isPressed = false
                touchedView.alpha = baseAlpha
                KeyboardMotion.release(touchedView)

                repeatRunnable?.let { touchedView.removeCallbacks(it) }
                repeatRunnable = null
                longPressRunnable?.let { touchedView.removeCallbacks(it) }
                longPressRunnable = null
                if (swipeActiveForThisPointer) {
                    swipeActiveForThisPointer = false
                    cancelSwipeTyping()
                }
                if (longPressTriggered) {
                    onLongPressEnd?.invoke()
                    if (activeVariantSession != null) {
                        commitSelectedVariant()
                    } else if (activeSwipePopupSession != null) {
                        commitSelectedSwipePopup()
                    } else {
                        dismissActivePopup()
                    }
                }
                true
            }

            else -> false
        }
    }
}

internal fun NboardImeService.performKeyHaptic(view: View) {
    if (typingFeatures.keyboardSounds) {
        audioManager?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD)
    }
    when (hapticMode) {
        HapticMode.OFF -> return
        HapticMode.SYSTEM -> {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            return
        }
        else -> Unit
    }

    try {
        val deviceVibrator = vibrator
        if (deviceVibrator?.hasVibrator() == true) {
            hapticVibration(hapticMode)?.let(deviceVibrator::vibrate)
        }
    } catch (_: Exception) {
        // Keep typing responsive.
    }
}

internal fun NboardImeService.addSpecialKey(
    row: LinearLayout,
    label: String?,
    iconRes: Int?,
    iconTintRes: Int,
    backgroundRes: Int,
    weight: Float,
    textSizeSp: Float = 15f,
    iconRotation: Float = 0f,
    repeatOnHold: Boolean = false,
    longPressAction: ((View, Float, Float) -> Unit)? = null,
    swipeToken: String? = null,
    tapOnDown: Boolean = true,
    keyHeightDp: Int = KEY_HEIGHT_DP,
    isLast: Boolean,
    onTap: () -> Unit
): View {
    val accentBackground = backgroundRes == R.drawable.bg_ai_button ||
        backgroundRes == R.drawable.bg_mode_ai_selected ||
        backgroundRes == R.drawable.bg_popup_option_selected
    val keyView: View = if (iconRes != null) {
        AppCompatImageButton(this).apply {
            background = uiDrawable(backgroundRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setIcon(this, iconRes, if (accentBackground) R.color.ai_text else iconTintRes)
            applyReducedKeyIconOffset(this, backgroundRes == R.drawable.bg_mode_special_selected)
            rotation = iconRotation
            flattenView(this)
        }
    } else {
        AppCompatButton(this).apply {
            text = label.orEmpty()
            textSize = textSizeSp
            applyInterTypeface(this)
            setTextColor(uiColor(if (accentBackground) R.color.ai_text else R.color.key_text))
            background = uiDrawable(backgroundRes)
            setAllCaps(false)
            gravity = Gravity.CENTER
            flattenView(this)
        }
    }

    configureKeyTouch(
        view = keyView,
        repeatOnHold = repeatOnHold,
        longPressAction = longPressAction,
        swipeToken = swipeToken,
        tapOnDown = tapOnDown,
        onTap = onTap
    )

    val params = LinearLayout.LayoutParams(0, keyHeightPx(keyHeightDp), weight)
    if (!isLast) {
        params.marginEnd = dp(KEY_HORIZONTAL_GAP_DP)
    }
    keyView.layoutParams = params
    row.addView(keyView)
    return keyView
}

internal fun NboardImeService.flattenView(view: View) {
    view.stateListAnimator = null
    view.elevation = 0f
    view.translationZ = 0f
    view.isSoundEffectsEnabled = false
    ViewCompat.setBackgroundTintList(view, null)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        view.foreground = null
    }
    if (view is TextView) {
        view.includeFontPadding = false
        view.setShadowLayer(0f, 0f, 0f, 0)
    }
}

private val generatedDescriptions = WeakHashMap<ImageButton, String>()

/** Spoken name for an icon-only key, derived from its drawable; explicit descriptions are kept. */
internal fun iconDescription(entryName: String): String {
    val core = entryName.removePrefix("ic_").removeSuffix("_lucide").removeSuffix("_custom")
    return when (core) {
        "delete", "backspace" -> "Delete"
        "corner_down_left" -> "Enter"
        else -> if (core.startsWith("shift") || core.startsWith("arrow_big_up")) "Shift" else core.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

private fun describeIcon(button: ImageButton, entryName: String) {
    val current = button.contentDescription?.toString()
    if (current.isNullOrBlank() || current == generatedDescriptions[button]) {
        val generated = iconDescription(entryName)
        button.contentDescription = generated
        generatedDescriptions[button] = generated
    }
}
