package com.nboard.ime

import android.content.Context
import android.content.ClipDescription
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.PopupWindow
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatImageButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class RecentClipboardPresentation(
    val context: Context,
    val display: String,
    val isImage: Boolean,
    val preview: Bitmap?,
    val tint: Int
)

private fun recentClipboardPresentation(
    context: Context,
    text: String,
    preview: Bitmap?,
    tint: Int,
    previous: RecentClipboardPresentation?
): RecentClipboardPresentation {
    val isImage = text.isBlank()
    val code = if (isImage) null else clipboardVerificationCode(text)
    val display = if (isImage) {
        "Image copied"
    } else if (code != null) {
        "Insert code $code"
    } else {
        val visible = text.take(RECENT_CLIPBOARD_PREVIEW_CHAR_LIMIT).replace('\n', ' ')
        if (text.length > RECENT_CLIPBOARD_PREVIEW_CHAR_LIMIT) {
            "${visible.dropLast(1)}…"
        } else {
            visible
        }
    }
    val shownPreview = if (isImage) preview else null
    if (previous != null && previous.context === context &&
        previous.display == display && previous.isImage == isImage &&
        previous.preview === shownPreview && previous.tint == tint
    ) {
        return previous
    }
    return RecentClipboardPresentation(context, display, isImage, shownPreview, tint)
}

internal fun NboardImeService.renderRecentClipboardRow() {
    if (!isRecentClipboardChipInitialized()) {
        return
    }
    val chip = recentClipboardChip
    val text = latestClipboardText.orEmpty()
    val imageUri = latestClipboardImageUri
    if (!isUserStorageUnlocked() || text.isBlank() && imageUri == null) {
        if (chip.getTag(R.id.recent_clipboard_render_snapshot) != null) {
            chip.text = ""
            chip.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null)
            chip.setTag(R.id.recent_clipboard_render_snapshot, null)
        }
        return
    }

    val previous = chip.getTag(R.id.recent_clipboard_render_snapshot) as? RecentClipboardPresentation
    val presentation = recentClipboardPresentation(
        keyboardUiContext, text, latestClipboardImagePreview, uiColor(R.color.key_text), previous
    )
    if (previous?.display != presentation.display) {
        chip.text = presentation.display
    }
    if (previous == null || previous.context !== presentation.context ||
        previous.isImage != presentation.isImage
    ) {
        chip.contentDescription = if (presentation.isImage) {
            "Paste recent clipboard image"
        } else {
            "Paste recent clipboard text"
        }
    }
    if (previous == null || previous.context !== presentation.context ||
        previous.isImage != presentation.isImage || previous.preview !== presentation.preview ||
        previous.tint != presentation.tint
    ) {
        val chipDrawable = if (presentation.isImage) {
            presentation.preview?.let { bitmap ->
                BitmapDrawable(keyboardUiContext.resources, bitmap)
            } ?: uiDrawable(R.drawable.ic_clipboard_lucide)?.mutate()?.apply {
                setTint(presentation.tint)
            }
        } else {
            uiDrawable(R.drawable.ic_clipboard_lucide)?.mutate()?.apply {
                setTint(presentation.tint)
            }
        }
        chip.setCompoundDrawablesRelativeWithIntrinsicBounds(chipDrawable, null, null, null)
    }
    if (previous !== presentation) {
        chip.setTag(R.id.recent_clipboard_render_snapshot, presentation)
    }
    val drawablePadding = dp(6)
    if (chip.compoundDrawablePadding != drawablePadding) {
        chip.compoundDrawablePadding = drawablePadding
    }
    if (chip.minWidth != 0) {
        chip.minWidth = 0
    }
    if (chip.minimumWidth != 0) {
        chip.minimumWidth = 0
    }
    (chip.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
        if (params.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
            params.width = ViewGroup.LayoutParams.WRAP_CONTENT
            chip.layoutParams = params
        }
    }
    val maxWidth = if (isKeyboardRootInitialized() && keyboardRoot.width > 0) {
        keyboardRoot.width - dp(58)
    } else {
        dp(280)
    }
    if (chip.maxWidth != maxWidth) {
        chip.maxWidth = maxWidth
    }
}


internal fun NboardImeService.shouldShowRecentClipboardRow(): Boolean {
    if (isAiMode || isClipboardOpen || isEmojiMode ||
        hasInlineAutofillSuggestions() || isInputToolPanelOpen() || !isUserStorageUnlocked()
    ) {
        return false
    }
    val hasText = latestClipboardText.orEmpty().isNotBlank()
    val hasImage = latestClipboardImageUri != null
    if ((!hasText && !hasImage) || latestClipboardDismissed) {
        return false
    }
    return (System.currentTimeMillis() - latestClipboardAtMs) <= RECENT_CLIPBOARD_WINDOW_MS
}


internal fun NboardImeService.renderClipboardItems() {
    if (!isClipboardItemsContainerInitialized()) {
        return
    }

    clipboardItemsContainer.removeAllViews()
    val items = clipboardHistoryStore.getItems()

    if (items.isEmpty()) {
        val row = buildClipboardRow()
        row.addView(buildClipboardButton("Clipboard is empty", pinned = false, enabled = false) {
            // no-op
        })
        row.addView(buildClipboardSpacer())
        clipboardItemsContainer.addView(row)
        return
    }

    val gridItems = items.take(MAX_CLIPBOARD_GRID_ITEMS)
    val rows = gridItems.chunked(2)
    rows.forEachIndexed { rowIndex, rowItems ->
        val row = buildClipboardRow()
        rowItems.forEach { item ->
            val text = item.text
            val button = buildClipboardButton(text, pinned = item.pinned, enabled = true) {
                if (isAiMode) {
                    appendPromptText(text)
                } else {
                    currentInputConnection?.commitText(text, 1)
                }
                isClipboardOpen = false
                refreshUi()
            }
            row.addView(button)
        }
        if (rowItems.size == 1) {
            row.addView(buildClipboardSpacer())
        }
        if (rowIndex < rows.lastIndex) {
            (row.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = dp(8)
        }
        clipboardItemsContainer.addView(row)
    }
}

internal fun NboardImeService.buildClipboardRow(): LinearLayout {
    return LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}

internal fun NboardImeService.buildClipboardSpacer(): View {
    return View(this).apply {
        layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).also {
            it.marginStart = dp(5)
        }
    }
}

internal fun NboardImeService.buildClipboardButton(
    text: String,
    pinned: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
): Button {
    return AppCompatButton(this).apply {
        this.text = if (pinned) "• $text" else text
        setAllCaps(false)
        applyInterTypeface(this)
        isEnabled = enabled
        maxLines = 2
        textSize = 13f
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = uiDrawable(R.drawable.bg_chip)
        setTextColor(uiColor(R.color.key_text))
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        flattenView(this)
        configureKeyTouch(
            view = this,
            repeatOnHold = false,
            longPressAction = { anchor, rawX, rawY ->
                showClipboardItemActionsPopup(anchor, text, pinned, rawX, rawY)
            },
            tapOnDown = false,
            onTap = onClick
        )
        layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).also {
            it.marginEnd = dp(5)
        }
    }
}

internal fun NboardImeService.showClipboardItemActionsPopup(
    anchor: View,
    text: String,
    pinned: Boolean,
    touchRawX: Float,
    touchRawY: Float
) {
    dismissActivePopup()

    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = uiDrawable(R.drawable.bg_variant_popup)
        setPadding(dp(8), dp(8), dp(8), dp(8))
    }

    val optionViews = mutableListOf<View>()
    val optionActions = mutableListOf<(() -> Unit)?>()
    val optionEnabled = mutableListOf<Boolean>()

    fun addAction(iconRes: Int, selected: Boolean = false, enabled: Boolean = true, onAction: () -> Unit) {
        val action = AppCompatImageButton(this).apply {
            background = uiDrawable(
                if (selected) R.drawable.bg_popup_option_selected else R.drawable.bg_popup_option
            )
            setIcon(this, iconRes, R.color.key_text)
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.42f
            flattenView(this)
            layoutParams = LinearLayout.LayoutParams(
                dp(40),
                dp(40)
            ).also {
                it.marginEnd = dp(4)
            }
        }
        optionViews.add(action)
        optionActions.add {
            try {
                onAction()
                renderClipboardItems()
                refreshUi()
            } catch (error: Exception) {
                Log.e(TAG, "Clipboard action failed", error)
            }
        }
        optionEnabled.add(enabled)
        row.addView(action)
    }

    val aiEnabled = isAiAllowedInCurrentContext()
    addAction(R.drawable.ic_ai_custom, enabled = aiEnabled) {
        if (!aiEnabled) {
            return@addAction
        }
        isEmojiMode = false
        isClipboardOpen = false
        isAiMode = true
        refreshUi()
        aiPromptInput.setText(text)
        aiPromptInput.setSelection(aiPromptInput.text?.length ?: 0)
        aiPromptInput.requestFocus()
        inlineInputTarget = InlineInputTarget.AI_PROMPT
    }
    addAction(R.drawable.ic_pin_lucide, selected = pinned) {
        clipboardHistoryStore.setPinned(text, !pinned)
    }
    addAction(R.drawable.ic_trash_lucide) {
        clipboardHistoryStore.removeItem(text)
    }

    val popup = PopupWindow(
        row,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        false
    ).apply {
        isOutsideTouchable = false
        isTouchable = false
        isClippingEnabled = false
        setBackgroundDrawable(ColorDrawable(0x00000000))
        elevation = dp(6).toFloat()
        setOnDismissListener {
            if (activePopupWindow === this) {
                activePopupWindow = null
                activeSwipePopupSession = null
            }
        }
    }

    activePopupWindow = popup
    showPopupNearTouch(anchor, popup, row, touchRawX, touchRawY)
    activeSwipePopupSession = SwipePopupSession(
        optionViews = optionViews,
        optionActions = optionActions,
        optionEnabled = optionEnabled,
        selectedIndex = 0
    )
    highlightSwipePopupSelection(0)
}

internal fun NboardImeService.commitRecentClipboardImage(uri: Uri, mimeType: String?): Boolean {
    val inputConnection = currentInputConnection ?: return false
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
        return false
    }

    return try {
        val resolvedMime = mimeType ?: contentResolver.getType(uri) ?: "image/*"
        val description = ClipDescription("Nboard clipboard image", arrayOf(resolvedMime))
        val contentInfo = InputContentInfo(uri, description, null)
        val committed = inputConnection.commitContent(
            contentInfo,
            InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
            null
        )
        if (!committed) {
            toast("Image paste isn't supported in this field")
        }
        committed
    } catch (_: Throwable) {
        toast("Unable to paste this image")
        false
    }
}

internal fun NboardImeService.resolveClipboardImageMimeType(
    description: ClipDescription?,
    uri: Uri?
): String? {
    var foundImage: String? = null
    if (description != null) {
        for (index in 0 until description.mimeTypeCount) {
            val mime = description.getMimeType(index) ?: continue
            if (mime.startsWith("image/")) {
                foundImage = mime
                break
            }
        }
    }

    if (foundImage != null) {
        return foundImage
    }
    if (uri == null) {
        return null
    }

    val resolverMime = contentResolver.getType(uri)
    return if (!resolverMime.isNullOrBlank() && resolverMime.startsWith("image/")) {
        resolverMime
    } else {
        null
    }
}

internal fun NboardImeService.loadRecentClipboardImagePreview(uri: Uri) {
    val previewSizePx = dp(24).coerceAtLeast(24)
    val capturedAtMs = latestClipboardAtMs
    serviceScope.launch(Dispatchers.IO) {
        val decoded = try {
            decodeClipboardImagePreview(uri, previewSizePx)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Clipboard image preview unavailable", error)
            null
        }
        launch(Dispatchers.Main) {
            if (latestClipboardImageUri != uri || latestClipboardAtMs != capturedAtMs ||
                !isUserStorageUnlocked()
            ) {
                return@launch
            }
            latestClipboardImagePreview = decoded
            renderRecentClipboardRow()
            if (isAiModeButtonInitialized()) {
                refreshUi()
            }
        }
    }
}

internal fun NboardImeService.decodeClipboardImagePreview(uri: Uri, targetSizePx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    } ?: return null

    val width = bounds.outWidth
    val height = bounds.outHeight
    if (width <= 0 || height <= 0) {
        return null
    }

    var sampleSize = 1
    while ((width / sampleSize) > targetSizePx * 2 || (height / sampleSize) > targetSizePx * 2) {
        sampleSize *= 2
    }

    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize.coerceAtLeast(1)
    }
    val bitmap = contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, options)
    } ?: return null

    val scaledWidth = ((bitmap.width * targetSizePx.toFloat() / bitmap.height).toInt()).coerceAtLeast(targetSizePx)
    return Bitmap.createScaledBitmap(bitmap, scaledWidth, targetSizePx, true)
}

internal fun NboardImeService.scheduleRecentClipboardExpiry() {
    recentClipboardExpiryJob?.cancel()
    if (latestClipboardDismissed) {
        return
    }
    val remaining = RECENT_CLIPBOARD_WINDOW_MS - (System.currentTimeMillis() - latestClipboardAtMs)
    if (remaining <= 0L) {
        if (isAiModeButtonInitialized()) {
            refreshUi()
        }
        return
    }
    recentClipboardExpiryJob = serviceScope.launch {
        delay(remaining)
        if (!latestClipboardDismissed && isAiModeButtonInitialized()) {
            refreshUi()
        }
    }
}

internal fun NboardImeService.clearRecentClipboard() {
    recentClipboardExpiryJob?.cancel()
    recentClipboardExpiryJob = null
    latestClipboardText = null
    latestClipboardImageUri = null
    latestClipboardImageMimeType = null
    latestClipboardImagePreview = null
    latestClipboardAtMs = 0L
    latestClipboardDismissed = false
    if (isAiModeButtonInitialized()) {
        refreshUi()
    }
}

internal fun isSensitiveClipboardDescription(description: ClipDescription?): Boolean =
    description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true

internal fun NboardImeService.captureClipboardPrimary() {
    if (!isUserStorageUnlocked()) {
        clearRecentClipboard()
        return
    }
    val manager = clipboardManager ?: return
    try {
        val clipData = manager.primaryClip
        if (clipData == null || clipData.itemCount <= 0) {
            clearRecentClipboard()
            return
        }
        val description = manager.primaryClipDescription ?: clipData.description
        if (isSensitiveClipboardDescription(description) ||
            isSensitiveClipboardDescription(clipData.description)
        ) {
            clearRecentClipboard()
            return
        }
        val item = clipData.getItemAt(0)
        val itemUri = item.uri
        val imageMimeType = resolveClipboardImageMimeType(description, itemUri)

        if (itemUri != null && imageMimeType != null) {
            latestClipboardText = null
            latestClipboardImageUri = itemUri
            latestClipboardImageMimeType = imageMimeType
            latestClipboardImagePreview = null
            latestClipboardAtMs = System.currentTimeMillis()
            latestClipboardDismissed = false
            scheduleRecentClipboardExpiry()
            loadRecentClipboardImagePreview(itemUri)
            renderRecentClipboardRow()
            if (isAiModeButtonInitialized()) {
                refreshUi()
            }
            return
        }

        val itemText = item.coerceToText(this)?.toString()?.trim().orEmpty()
        if (itemText.isBlank()) {
            clearRecentClipboard()
            return
        }
        clipboardHistoryStore.addItem(itemText)
        latestClipboardText = itemText
        latestClipboardImageUri = null
        latestClipboardImageMimeType = null
        latestClipboardImagePreview = null
        latestClipboardAtMs = System.currentTimeMillis()
        latestClipboardDismissed = false
        scheduleRecentClipboardExpiry()
        renderClipboardItems()
        renderRecentClipboardRow()
        if (isAiModeButtonInitialized()) {
            refreshUi()
        }
    } catch (error: SecurityException) {
        clearRecentClipboard()
        Log.w(TAG, "Clipboard access denied", error)
    } catch (error: Exception) {
        clearRecentClipboard()
        Log.w(TAG, "Clipboard read failed", error)
    }
}

