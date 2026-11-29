package com.nboard.ime

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Owns media operations and result confirmation without holding UI objects. Main-thread entry points. */
internal class MediaInputController(
    private val processor: MediaProcessor,
    private val mode: MediaInputMode,
    private val onState: (MediaInputState) -> Unit
) : MediaInputActions {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null
    private var generation = 0
    private var closed = false
    private var image: Uri? = null
    private var pendingSticker: File? = null
    override var state = MediaInputState()
        private set

    private fun publish(next: MediaInputState) {
        if (!closed) {
            state = next
            onState(next)
        }
    }

    override fun selectionCancelled() = publish(state.copy(status = MediaInputStatus.SELECTION_CANCELLED))
    override fun captureCancelled() = publish(state.copy(status = MediaInputStatus.CAPTURE_CANCELLED))
    override fun cameraUnavailable() = publish(state.copy(status = MediaInputStatus.CAMERA_UNAVAILABLE))

    override fun selectImage(uri: Uri, script: Int) {
        image = uri
        begin(uri, script)
    }

    override fun recognizeAgain(script: Int) {
        if (mode == MediaInputMode.SCAN) image?.let { begin(it, script) }
    }

    override fun restoreReview(uri: Uri, text: String) {
        image = uri
        publish(MediaInputState(MediaInputStatus.REVIEW_TEXT, text = text, editable = true, canRetry = true, canConfirm = true))
    }

    override fun editText(text: String) {
        if (mode == MediaInputMode.SCAN && state.editable && state.text != text) publish(state.copy(text = text))
    }

    override fun confirm(): MediaConfirmation? {
        if (closed || state.busy || !state.canConfirm) return null
        return if (mode == MediaInputMode.SCAN) {
            if (state.text.isBlank()) {
                publish(state.copy(status = MediaInputStatus.EMPTY_TEXT))
                null
            } else MediaConfirmation.Text(state.text)
        } else {
            val file = pendingSticker ?: return null
            val uri = try { processor.stickerUri(file) } catch (_: Exception) {
                discardPendingSticker()
                publish(MediaInputState(MediaInputStatus.IMPORT_ERROR))
                return null
            }
            pendingSticker = null
            MediaConfirmation.Sticker(uri)
        }
    }

    private fun begin(uri: Uri, script: Int) {
        if (closed) return
        val token = ++generation
        work?.cancel()
        discardPendingSticker()
        if (mode == MediaInputMode.SCAN) {
            publish(MediaInputState(MediaInputStatus.RECOGNIZING, busy = true))
            work = scope.launch(Dispatchers.IO) {
                var bitmap: android.graphics.Bitmap? = null
                try {
                    bitmap = processor.decodeScan(uri)
                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                        if (!closed && token == generation) {
                            val ready = requireNotNull(bitmap)
                            bitmap = null
                            processor.recognize(ready, script) { result ->
                                if (closed || token != generation) return@recognize
                                result.fold(
                                    onSuccess = { text -> publish(MediaInputState(
                                        if (text.isBlank()) MediaInputStatus.NO_TEXT else MediaInputStatus.REVIEW_TEXT,
                                        text = text, editable = true, canRetry = true, canConfirm = true
                                    )) },
                                    onFailure = { error -> publish(MediaInputState(
                                        if (error is MediaRecognitionUnavailable)
                                            MediaInputStatus.RECOGNITION_UNAVAILABLE else MediaInputStatus.RECOGNITION_FAILED,
                                        canRetry = true
                                    )) }
                                )
                            }
                        }
                    }
                } catch (_: CancellationException) {
                    // A decoded bitmap is discarded below.
                } catch (_: Exception) {
                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                        if (!closed && token == generation) publish(MediaInputState(MediaInputStatus.READ_ERROR, canRetry = true))
                    }
                } finally {
                    bitmap?.recycle()
                }
            }
        } else {
            publish(MediaInputState(MediaInputStatus.IMPORTING, busy = true))
            work = scope.launch(Dispatchers.IO) {
                var imported: File? = null
                try {
                    imported = processor.importSticker(uri)
                    withContext(Dispatchers.Main) {
                        if (!closed && token == generation) {
                            pendingSticker = imported
                            imported = null
                            publish(MediaInputState(MediaInputStatus.REVIEW_STICKER, canConfirm = true))
                        }
                    }
                } catch (_: CancellationException) {
                    // An unfinished import is discarded below.
                } catch (_: Exception) {
                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                        if (!closed && token == generation) publish(MediaInputState(MediaInputStatus.IMPORT_ERROR))
                    }
                } finally {
                    imported?.let(processor::discardSticker)
                }
            }
        }
    }

    private fun discardPendingSticker() {
        pendingSticker?.let(processor::discardSticker)
        pendingSticker = null
    }

    override fun close() {
        closed = true
        generation++
        scope.cancel()
        discardPendingSticker()
    }
}
