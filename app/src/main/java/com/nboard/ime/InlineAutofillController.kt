package com.nboard.ime

import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.core.view.isVisible

/** Hosts provider-rendered views without reading, copying, or storing their credentials. */
@RequiresApi(Build.VERSION_CODES.R)
internal class InlineAutofillController(private val service: NboardImeService) {
    private var scroll: HorizontalScrollView? = null
    private var container: LinearLayout? = null
    private val slots = ArrayList<FrameLayout>()
    private var responseGeneration = 0L
    private var acceptingResponses = false
    private var tooltipSpec: InlinePresentationSpec? = null
    private var tooltipPopup: android.widget.PopupWindow? = null

    val hasVisibleSuggestions: Boolean
        get() = acceptingResponses && service.isUserStorageUnlocked() &&
            !service.isAiMode && !service.isClipboardOpen && !service.isEmojiMode &&
            slots.any { it.childCount > 0 }

    fun bind(root: View) {
        container?.removeAllViews()
        scroll = root.findViewById(R.id.inlineAutofillScroll)
        container = root.findViewById(R.id.inlineAutofillSuggestions)
        slots.forEach { container?.addView(it) }
        updateVisibility()
    }

    fun startInput() {
        clearSuggestions()
        acceptingResponses = true
    }

    fun startInputView() {
        acceptingResponses = true
        updateVisibility()
    }

    fun finishInput() {
        acceptingResponses = false
        clearSuggestions()
    }

    fun updateVisibility() {
        scroll?.isVisible = hasVisibleSuggestions
    }

    fun createRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        if (UiVersions.INLINE_UI_VERSION_1 !in UiVersions.getVersions(uiExtras)) return null
        val textColor = service.uiColor(R.color.key_text)
        val chipStyle = ViewStyle.Builder()
            .setBackground(Icon.createWithResource(service, R.drawable.bg_autofill_chip))
            .setPadding(service.dp(12), 0, service.dp(12), 0)
            .build()
        val style = InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(chipStyle)
            .setSingleIconChipStyle(chipStyle)
            .setTitleStyle(TextViewStyle.Builder().setTextColor(textColor).setTextSize(14f).build())
            .setSubtitleStyle(TextViewStyle.Builder().setTextColor(textColor).setTextSize(12f).build())
            .build()
        val styles = UiVersions.newStylesBuilder().addStyle(style).build()
        val minWidth = service.dp(48)
        val maxWidth = (service.resources.displayMetrics.widthPixels - service.dp(16))
            .coerceIn(minWidth, service.dp(360))
        val spec = InlinePresentationSpec.Builder(
            Size(minWidth, service.dp(48)),
            Size(maxWidth, service.dp(64))
        ).setStyle(styles).build()
        // A different size makes the tooltip spec distinguishable from chip specs when the response arrives.
        val tooltip = InlinePresentationSpec.Builder(
            Size(minWidth, service.dp(56)),
            Size(maxWidth, service.dp(96))
        ).setStyle(styles).build()
        tooltipSpec = tooltip
        return InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(MAX_SUGGESTIONS)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setInlineTooltipPresentationSpec(tooltip) }
            .build()
    }

    fun onResponse(response: InlineSuggestionsResponse): Boolean {
        clearSuggestions()
        if (!acceptingResponses || !service.isUserStorageUnlocked()) return false
        val generation = responseGeneration
        val editorSession = service.editorSessionId
        val (tooltips, chips) = response.inlineSuggestions.partition { it.info.inlinePresentationSpec == tooltipSpec }
        tooltips.firstOrNull()?.let { showTooltip(it, generation, editorSession) }
        val (pinned, regular) = chips.partition { it.info.isPinned }
        // Pinned suggestions (e.g. the password manager entry) stay first and never crowd out matches.
        (pinned + regular.take(MAX_SUGGESTIONS)).forEach { suggestion ->
            // Slots preserve provider order even when inflation callbacks arrive out of order.
            val slot = FrameLayout(service).apply {
                isVisible = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).also { it.marginEnd = service.dp(6) }
            }
            slots.add(slot)
            container?.addView(slot)
            try {
                suggestion.inflate(
                    service,
                    Size(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                    service.mainExecutor
                ) { content ->
                    if (!acceptingResponses || generation != responseGeneration ||
                        editorSession != service.editorSessionId || !service.isUserStorageUnlocked()
                    ) return@inflate
                    if (content != null) {
                        slot.addView(content)
                        slot.isVisible = true
                    }
                    refreshKeyboard()
                }
            } catch (_: RuntimeException) {
                // A failed provider view must not take down the keyboard or expose its payload.
                Log.w("NboardAutofill", "Unable to display an inline autofill suggestion")
            }
        }
        refreshKeyboard()
        return true
    }

    /** Providers (e.g. a password manager's "tap to fill" hint) send one tooltip; show it briefly above the chips. */
    private fun showTooltip(suggestion: android.view.inputmethod.InlineSuggestion, generation: Long, editorSession: Long) {
        val anchor = scroll ?: return
        try {
            suggestion.inflate(
                service,
                Size(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                service.mainExecutor
            ) { content ->
                if (content == null || !acceptingResponses || generation != responseGeneration ||
                    editorSession != service.editorSessionId || !anchor.isAttachedToWindow
                ) return@inflate
                dismissTooltip()
                val popup = android.widget.PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false)
                popup.isTouchable = false
                tooltipPopup = popup
                anchor.post {
                    if (tooltipPopup === popup && anchor.isAttachedToWindow) {
                        runCatching { popup.showAsDropDown(anchor, 0, -(anchor.height + service.dp(64))) }
                        anchor.postDelayed({ if (tooltipPopup === popup) dismissTooltip() }, TOOLTIP_MS)
                    }
                }
            }
        } catch (_: RuntimeException) {
            Log.w("NboardAutofill", "Unable to display an inline autofill tooltip")
        }
    }

    private fun dismissTooltip() {
        tooltipPopup?.let { runCatching { it.dismiss() } }
        tooltipPopup = null
    }

    private fun clearSuggestions() {
        dismissTooltip()
        responseGeneration++
        container?.removeAllViews()
        slots.clear()
        scroll?.scrollTo(0, 0)
        updateVisibility()
    }

    private fun refreshKeyboard() {
        updateVisibility()
        if (service.isAiModeButtonInitialized()) service.refreshUi()
    }

    private companion object {
        const val MAX_SUGGESTIONS = 10
        const val TOOLTIP_MS = 6_000L
    }
}
