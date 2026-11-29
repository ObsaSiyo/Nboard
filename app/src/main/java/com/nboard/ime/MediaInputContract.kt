package com.nboard.ime

import android.graphics.Bitmap
import android.net.Uri
import java.io.File
import java.io.IOException

internal enum class MediaInputMode { SCAN, STICKER }

internal enum class MediaInputStatus {
    CHOOSE_IMAGE, SELECTION_CANCELLED, CAPTURE_CANCELLED, CAMERA_UNAVAILABLE,
    RECOGNIZING, READ_ERROR, RECOGNITION_FAILED, RECOGNITION_UNAVAILABLE,
    REVIEW_TEXT, NO_TEXT, EMPTY_TEXT, IMPORTING, IMPORT_ERROR, REVIEW_STICKER
}

internal data class MediaInputState(
    val status: MediaInputStatus = MediaInputStatus.CHOOSE_IMAGE,
    val busy: Boolean = false,
    val text: String = "",
    val editable: Boolean = false,
    val canRetry: Boolean = false,
    val canConfirm: Boolean = false
)

internal sealed interface MediaConfirmation {
    data class Text(val value: String) : MediaConfirmation
    data class Sticker(val uri: Uri) : MediaConfirmation
}

/** Main-thread actions exposed to the media screen. */
internal interface MediaInputActions {
    val state: MediaInputState
    fun selectionCancelled()
    fun captureCancelled()
    fun cameraUnavailable()
    fun selectImage(uri: Uri, script: Int = 0)
    fun recognizeAgain(script: Int)
    fun restoreReview(uri: Uri, text: String)
    fun editText(text: String)
    fun confirm(): MediaConfirmation?
    fun close()
}

/** Bitmap ownership passes to [recognize]; it recycles the bitmap on completion. */
internal interface MediaProcessor {
    fun decodeScan(uri: Uri): Bitmap
    fun recognize(bitmap: Bitmap, script: Int, complete: (Result<String>) -> Unit)
    fun importSticker(uri: Uri): File
    fun stickerUri(file: File): Uri
    fun discardSticker(file: File)
}

internal class MediaRecognitionUnavailable(cause: Exception) : IOException("Text recognition is unavailable", cause)
