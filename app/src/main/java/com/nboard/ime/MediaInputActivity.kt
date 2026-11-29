package com.nboard.ime

import android.net.Uri
import android.os.Bundle
import android.os.ResultReceiver
import android.os.UserManager
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import java.io.File
import java.io.IOException

/** Acquires media and renders operation state; the keyboard makes the separate insertion decision. */
class MediaInputActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_RECEIVER = "receiver"
        const val EXTRA_MODE = "mode"
        const val RESULT_TEXT = 1
        const val RESULT_STICKER = 2
        private const val STATE_IMAGE = "image"
        private const val STATE_CAPTURE = "capture"
    }

    private lateinit var controller: MediaInputActions
    private var imageUri: Uri? = null
    private var captureFile: File? = null
    private lateinit var status: TextView
    private lateinit var preview: EditText
    private lateinit var selector: Spinner
    private lateinit var useButton: Button
    private lateinit var retryButton: Button
    private lateinit var stickerButton: Button
    private lateinit var chooseButton: Button
    private lateinit var photoButton: Button
    private var completed = false
    private val mode get() = intent.getStringExtra(EXTRA_MODE)

    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) controller.selectionCancelled()
        else {
            imageUri = uri
            controller.selectImage(uri, if (mode == "scan") selector.selectedItemPosition else 0)
        }
    }
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = captureFile
        if (success && file != null && file.isFile && file.length() > 0L) {
            val uri = FileProvider.getUriForFile(this, "$packageName.media", file)
            imageUri = uri
            controller.selectImage(uri, if (mode == "scan") selector.selectedItemPosition else 0)
        } else {
            file?.delete()
            captureFile = null
            controller.captureCancelled()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val theme = KeyboardFeatureComposition.theme(this)
        setTheme(when (theme) {
            AppThemeMode.AMOLED -> R.style.Theme_Nboard_Amoled
            AppThemeMode.WALLPAPER -> R.style.Theme_Nboard_Wallpaper
            else -> R.style.Theme_Nboard
        })
        delegate.localNightMode = when (theme) {
            AppThemeMode.SYSTEM, AppThemeMode.WALLPAPER -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            AppThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            AppThemeMode.DARK, AppThemeMode.AMOLED -> AppCompatDelegate.MODE_NIGHT_YES
        }
        super.onCreate(savedInstanceState)
        NboardUi.styleWindow(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (mode != "scan" && mode != "sticker") { finish(); return }
        if (!(getSystemService(USER_SERVICE) as UserManager).isUserUnlocked) { finish(); return }
        savedInstanceState?.getString(STATE_IMAGE)?.let { imageUri = Uri.parse(it) }
        savedInstanceState?.getString(STATE_CAPTURE)?.let { path ->
            val file = File(path)
            val directory = File(cacheDir, "media_capture").canonicalFile
            if (file.canonicalFile.parentFile == directory) captureFile = file
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        content.addView(NboardUi.label(this,
            if (mode == "scan") "Scan text on this device" else "Import a private sticker", heading = true))
        status = NboardUi.label(this, "")
        content.addView(status)
        chooseButton = NboardUi.action(this, "Choose image") { pickImage.launch(arrayOf("image/*")) }
        content.addView(chooseButton)
        photoButton = NboardUi.action(this, "Take photo") { capture() }
        content.addView(photoButton)
        if (mode == "scan") {
            content.addView(NboardUi.label(this, "Text script"))
            selector = Spinner(this)
            selector.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
                listOf("Latin", "Chinese", "Japanese", "Korean", "Devanagari"))
            content.addView(selector)
            retryButton = NboardUi.action(this, "Recognize again") {
                controller.recognizeAgain(selector.selectedItemPosition)
            }
            content.addView(retryButton)
            preview = EditText(this).apply {
                hint = "Recognized text (editable)"
                minLines = 4
                maxLines = 12
                imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        controller.editText(s?.toString().orEmpty())
                    }
                })
            }
            content.addView(preview)
            useButton = NboardUi.action(this, "Use text", primary = true) { confirm() }
            content.addView(useButton)
        } else {
            stickerButton = NboardUi.action(this, "Use sticker", primary = true) { confirm() }
            content.addView(stickerButton)
        }
        content.addView(NboardUi.action(this, "Cancel") { finish() })
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(content, ViewGroup.LayoutParams(-1, -2))
        })
        controller = KeyboardFeatureComposition.media(
            applicationContext,
            if (mode == "scan") MediaInputMode.SCAN else MediaInputMode.STICKER,
            ::render
        )
        render(controller.state)
        if (savedInstanceState != null && imageUri != null) {
            val uri = requireNotNull(imageUri)
            if (mode == "scan") {
                selector.setSelection(savedInstanceState.getInt("script", 0))
                if (savedInstanceState.getBoolean("edited", false)) {
                    controller.restoreReview(uri, savedInstanceState.getString("text", ""))
                } else controller.selectImage(uri, selector.selectedItemPosition)
            } else controller.selectImage(uri)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        imageUri?.let { outState.putString(STATE_IMAGE, it.toString()) }
        captureFile?.let { outState.putString(STATE_CAPTURE, it.path) }
        if (mode == "scan" && ::controller.isInitialized) {
            outState.putInt("script", selector.selectedItemPosition)
            outState.putBoolean("edited", controller.state.editable && !controller.state.busy)
            if (controller.state.editable && !controller.state.busy) {
                outState.putString("text", controller.state.text)
            }
        }
        super.onSaveInstanceState(outState)
    }

    private fun capture() {
        try {
            captureFile?.delete()
            val directory = File(cacheDir, "media_capture")
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create camera storage")
            val file = File.createTempFile("photo-", ".jpg", directory)
            captureFile = file
            takePhoto.launch(FileProvider.getUriForFile(this, "$packageName.media", file))
        } catch (_: Exception) {
            captureFile?.delete()
            captureFile = null
            controller.cameraUnavailable()
        }
    }

    private fun render(state: MediaInputState) {
        status.text = when (state.status) {
            MediaInputStatus.CHOOSE_IMAGE -> "Choose an image or take a photo. Image content stays on this device."
            MediaInputStatus.SELECTION_CANCELLED -> "Image selection cancelled"
            MediaInputStatus.CAPTURE_CANCELLED -> "Photo capture cancelled or unavailable"
            MediaInputStatus.CAMERA_UNAVAILABLE -> "Camera is unavailable"
            MediaInputStatus.RECOGNIZING -> "Recognizing text on this device…"
            MediaInputStatus.READ_ERROR -> "Cannot read this image. Choose another image or try again."
            MediaInputStatus.RECOGNITION_FAILED -> "Text recognition failed. Try another image or script."
            MediaInputStatus.RECOGNITION_UNAVAILABLE -> "Text recognition is unavailable"
            MediaInputStatus.REVIEW_TEXT -> "Review or edit the text, then tap Use text"
            MediaInputStatus.NO_TEXT -> "No text found. Try another image or edit the text yourself."
            MediaInputStatus.EMPTY_TEXT -> "Enter text before using it"
            MediaInputStatus.IMPORTING -> "Importing sticker on this device…"
            MediaInputStatus.IMPORT_ERROR -> "Cannot import image. Choose a smaller valid image and try again."
            MediaInputStatus.REVIEW_STICKER -> "Sticker is ready. Tap Use sticker to send it to the keyboard."
        }
        chooseButton.isEnabled = !state.busy
        photoButton.isEnabled = !state.busy
        if (mode == "scan") {
            retryButton.isEnabled = state.canRetry && !state.busy
            useButton.isEnabled = state.canConfirm && !state.busy
            preview.isEnabled = state.editable && !state.busy
            if (preview.text.toString() != state.text) preview.setText(state.text)
        } else stickerButton.isEnabled = state.canConfirm && !state.busy
    }

    private fun confirm() {
        val receiver = IntentCompat.getParcelableExtra(intent, EXTRA_RECEIVER, ResultReceiver::class.java)
        if (receiver == null) {
            status.text = "Keyboard is unavailable. Result was not inserted."
            return
        }
        val result = controller.confirm() ?: return
        if (completed) return
        completed = true
        when (result) {
            is MediaConfirmation.Text ->
                receiver.send(RESULT_TEXT, Bundle().apply { putString("text", result.value) })
            is MediaConfirmation.Sticker ->
                receiver.send(RESULT_STICKER, Bundle().apply { putString("uri", result.uri.toString()) })
        }
        finish()
    }

    override fun onDestroy() {
        if (::controller.isInitialized) controller.close()
        if (isFinishing && !completed) {
            IntentCompat.getParcelableExtra(intent, EXTRA_RECEIVER, ResultReceiver::class.java)
                ?.send(0, Bundle.EMPTY)
        }
        if (!isChangingConfigurations) captureFile?.delete()
        super.onDestroy()
    }
}
