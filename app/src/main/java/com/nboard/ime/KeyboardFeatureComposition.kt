package com.nboard.ime

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import java.io.File
import android.view.inputmethod.InputConnection
import android.widget.LinearLayout
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.core.view.doOnAttach
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** The only place that selects concrete feature behaviors, Android adapters, and views. */
internal object KeyboardFeatureComposition {
    fun tools(service: NboardImeService): Tools = Tools(service)

    fun theme(context: Context): AppThemeMode = KeyboardModeSettings.loadThemeMode(context)

    fun typingPreferences(context: Context): TypingPreferencesStore {
        val storage = context.applicationContext
        return object : TypingPreferencesStore {
            override fun load() = KeyboardModeSettings.loadTypingFeatures(storage)
            override fun save(features: TypingFeatures) = KeyboardModeSettings.saveTypingFeatures(storage, features)
            override fun voiceEnabled() = KeyboardModeSettings.loadVoiceInputEnabled(storage)
            override fun setVoiceEnabled(enabled: Boolean) = KeyboardModeSettings.saveVoiceInputEnabled(storage, enabled)
            override fun reset(options: Set<ResetOption>) = KeyboardModeSettings.reset(storage, options)
        }
    }

    fun media(context: Context, mode: MediaInputMode, onState: (MediaInputState) -> Unit): MediaInputActions =
        MediaInputController(LocalMediaProcessor(context.applicationContext), mode, onState)

    private fun handwriting(context: Context, onCommit: (String) -> Unit, onClose: () -> Unit): KeyboardPanelContent {
        var rendered: HandwritingPanel? = null
        val engine = HandwritingEngine(context) { rendered?.render(it) }
        val panel = HandwritingPanel(context, engine.state, engine, onCommit, onClose)
        rendered = panel
        engine.start()
        return KeyboardPanelContent(panel) { engine.close(); panel.close() }
    }

    class Tools internal constructor(private val service: NboardImeService) {
        private var view: KeyboardToolsView? = null
        private var panelUsesTypingKeys = false
        private val windowOwner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        private val controller = KeyboardToolsController(AndroidToolHost(service)) {
            panelUsesTypingKeys = when (it.panel) {
                ToolPanel.TRANSLATION, ToolPanel.GIFS, ToolPanel.CREATION, ToolPanel.LANGUAGE,
                ToolPanel.SYNC, ToolPanel.CODES, ToolPanel.GEOMETRY -> true
                else -> false
            }
            view?.render(it)
            updateExpandedContent()
        }
        private val completion = mutableStateOf(CompletionState())
        private var completionContent: KeyboardPanelContent? = null
        private var boundRoot: View? = null
        private val geometry = mutableStateOf(reduceKeyboardGeometry(initialKeyboardGeometryState(),
            KeyboardGeometryAction.Restored(loadKeyboardGeometry(service))).state)
        private var geometryBinding: KeyboardGeometryBinding? = null
        private var geometryContent: KeyboardPanelContent? = null
        private val geometryPorts = KeyboardGeometryPorts { saveKeyboardGeometry(service, it) }
        private val sticker = mutableStateOf(initialStickerCreationState())
        private val gifHttp by lazy { gifHttpClient() }
        private val imageHttp by lazy {
            okhttp3.OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                .callTimeout(120, java.util.concurrent.TimeUnit.SECONDS).build()
        }
        private val languageScope = CoroutineScope(service.serviceScope.coroutineContext +
            SupervisorJob(service.serviceScope.coroutineContext[Job]))
        private val language = mutableStateOf(run {
            val sources = loadLanguageSources(service)
            initialLanguageState(installedLanguageModels(service, sources), sources, loadSelectedLanguage(service))
        })
        private val languagePorts = LanguagePorts(
            lookup = { id, reading, limit, prefix -> lookupLanguageModel(service, id, reading, limit, prefix) },
            install = { installLanguageModel(service, it) },
            delete = { deleteLanguageModel(service, it) },
            insert = { generation, editor, text ->
                language.value.generation == generation && language.value.busy && insertFeatureText(service, editor, text)
            },
            saveSources = { saveLanguageSources(service, it) },
            saveSelection = { saveSelectedLanguage(service, it) }
        )
        private val languageInput = languageInputAdapter(
            { language.value },
            { if (service.allowsEditorPrediction()) captureFeatureEditor(service) else null },
            ::dispatchLanguage
        )
        val isPanelOpen: Boolean get() = controller.isPanelOpen
        val showsTypingKeys: Boolean get() = !controller.isPanelOpen || panelUsesTypingKeys
        val isFloating: Boolean get() = geometry.value.mode == KeyboardGeometryMode.FLOATING

        fun bind(root: View) {
            requireNotNull(service.window.window).decorView.setViewTreeLifecycleOwner(windowOwner)
            dispatchGeometry(KeyboardGeometryAction.VisibilityChanged(false))
            geometryContent?.close()
            geometryContent = null
            geometryBinding = null
            view?.close()
            view = null
            controller.onFinishInputView()
            completionContent?.close()
            boundRoot = root
            service.languageInput = languageInput
            view = KeyboardToolsView(root, service.serviceScope, controller, HandwritingPanelFactory(::handwriting)) { context, kind, close ->
                functionalPanel(context, kind, close)
            }
            completionContent = composeContent(root.context, service) {
                Column {
                    LanguageCandidatesContent(language, ::dispatchLanguage)
                    CompletionContent(completion, ::dispatchCompletion)
                }
            }.also {
                (root as LinearLayout).addView(it.view, root.indexOfChild(root.findViewById(R.id.inputToolsPanel)) + 1,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            controller.updateVisibility()
        }

        fun onStartInput(info: EditorInfo?) {
            offerCompletion(null)
            service.featureTextInput = null
            service.languageInput?.reset?.invoke()
            controller.onStartInput(target(info))
        }
        fun onFinishInputView() {
            service.languageInput?.type?.invoke("\n")
            offerCompletion(null)
            service.featureTextInput = null
            service.languageInput?.reset?.invoke()
            controller.onFinishInputView()
            dispatchGeometry(KeyboardGeometryAction.VisibilityChanged(false))
        }
        fun updateVisibility() = controller.updateVisibility()

        fun wrapInputView(docked: View): View {
            val window = requireNotNull(service.window.window)
            geometryContent = composeContent(requireNotNull(boundRoot).context, service) {
                KeyboardGeometryDragHandle(::dispatchGeometry)
            }
            val binding = attachKeyboardGeometry(service, window, docked,
                requireNotNull(geometryContent).view) { geometry.value }
            geometryBinding = binding
            binding.host.doOnAttach {
                if (geometryBinding?.host === it) {
                    geometryBinding = bindKeyboardGeometryInputFrame(requireNotNull(geometryBinding))
                    viewportChanged()
                }
            }
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.host) { _, insets ->
                viewportChanged()
                insets
            }
            return binding.host
        }

        fun onStartInputView() {
            geometryBinding?.let {
                if (it.inputFrame == null) geometryBinding = bindKeyboardGeometryInputFrame(it)
            }
            viewportChanged()
            dispatchGeometry(KeyboardGeometryAction.VisibilityChanged(true))
        }

        fun viewportChanged() {
            val window = service.window.window ?: return
            dispatchGeometry(KeyboardGeometryAction.ViewportChanged(keyboardGeometryViewport(service, window)))
        }

        fun computeInsets(insets: android.inputmethodservice.InputMethodService.Insets) {
            geometryBinding?.let { applyKeyboardGeometryInsets(it, geometry.value, insets) }
        }

        fun dock() = dispatchGeometry(KeyboardGeometryAction.Dock)

        private fun updateExpandedContent() {
            val expanded = controller.isPanelOpen || service.isAiMode || service.isEmojiMode || service.isClipboardOpen
            if (geometry.value.contentExpanded != expanded) {
                dispatchGeometry(KeyboardGeometryAction.ContentExpanded(expanded))
            }
        }

        private fun dispatchGeometry(action: KeyboardGeometryAction) {
            val previous = geometry.value
            val transition = reduceKeyboardGeometry(previous, action)
            geometry.value = transition.state
            if (transition.state != previous) {
                geometryBinding?.let { applyKeyboardGeometry(it, transition.state) }
                if (action == KeyboardGeometryAction.Dock) service.applyKeyboardPlacement()
            }
            transition.effects.forEach { effect ->
                languageScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    runKeyboardGeometryEffect(effect, geometryPorts)?.let(::dispatchGeometry)
                }
            }
        }

        private fun dispatchLanguage(action: LanguageAction) {
            val transition = reduceLanguage(language.value, action)
            language.value = transition.state
            transition.effects.forEach { effect ->
                languageScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    dispatchLanguage(runLanguageEffect(effect, languagePorts))
                }
            }
        }

        fun captureEditor(): FeatureEditorSnapshot? = captureFeatureEditor(service)

        fun offerCompletion(offer: CompletionOffer?) = dispatchCompletion(CompletionAction.Offer(offer))

        private fun dispatchCompletion(action: CompletionAction) {
            val transition = reduceCompletion(completion.value, action)
            completion.value = transition.state
            transition.effects.forEach { effect ->
                runCompletionEffect(effect, ::acceptCompletion, ::previewCompletion)?.let(::dispatchCompletion)
            }
        }

        private fun previewCompletion(offer: CompletionOffer?) {
            if (service.currentInputEditorInfo?.extras?.getBoolean(INLINE_COMPLETION_CAPABILITY) != true) return
            service.currentInputConnection?.performPrivateCommand(INLINE_COMPLETION_COMMAND, Bundle().apply {
                putString("suffix", offer?.suffix.orEmpty())
                putLong("session", service.editorSessionId)
                putInt("selectionStart", offer?.editor?.selectionStart ?: service.editorSelectionStart)
                putInt("selectionEnd", offer?.editor?.selectionEnd ?: service.editorSelectionEnd)
            })
        }

        private fun acceptCompletion(editor: FeatureEditorSnapshot, text: String): Boolean {
            if (!service.allowsEditorPrediction() || !service.allowsEditorLearning() ||
                !service.typingFeatures.phraseSuggestions || !insertFeatureText(service, editor, text)) return false
            val previous = service.extractPredictionTokens(editor.before).takeLast(2).map(service::normalizeWord).toMutableList()
            text.trim().split(' ').forEach { word ->
                val normalized = service.normalizeWord(word)
                service.recordLearnedTransition(previous.lastOrNull(), normalized, boost = 1)
                if (previous.size >= 2) service.recordLearnedTrigram(previous[previous.lastIndex - 1], previous.last(), normalized, boost = 1)
                previous.add(normalized)
            }
            return true
        }
        fun close() {
            controller.close()
            dispatchGeometry(KeyboardGeometryAction.VisibilityChanged(false))
            geometryContent?.close()
            geometryContent = null
            geometryBinding = null
            languageScope.cancel()
            service.languageInput = null
            completionContent?.close()
            completionContent = null
            boundRoot = null
            service.featureTextInput = null
            view?.close()
            view = null
            windowOwner.lifecycle.currentState = Lifecycle.State.DESTROYED
        }

        private fun functionalPanel(context: Context, kind: ToolPanel, close: () -> Unit): KeyboardPanelContent {
            val scope = CoroutineScope(service.serviceScope.coroutineContext +
                SupervisorJob(service.serviceScope.coroutineContext[Job]))
            val imageChoice = mutableStateOf<ImportedImageChoice?>(null)
            val editor = featureEditorPorts(service) { chooseImportedImage(service, imageChoice) }
            var closing: (() -> Unit)? = null
            val screen: @Composable () -> Unit = when (kind) {
                ToolPanel.TOOLS -> ({ ToolMenuScreen(controller::tool, close) })
                ToolPanel.LAYOUT -> ({
                    KeyboardLayoutScreen(service.typingFeatures.oneHandMode,
                        { mode -> controller.layout(mode); close() }, close)
                })
                ToolPanel.LANGUAGE -> ({ LanguageScreen(language.value, ::dispatchLanguage, close) })
                ToolPanel.GEOMETRY -> ({ KeyboardGeometryScreen(geometry.value, ::dispatchGeometry, close) })
                ToolPanel.CODES -> {
                    val runtime = featureRuntime(VerificationCodeState(editor.capture()), scope, ::reduceVerificationCode) {
                        runVerificationCodeEffect(it, editor)
                    }
                    ({ VerificationCodeScreen(runtime.state.value, runtime.dispatch, close) })
                }
                ToolPanel.TRANSLATION -> {
                    lateinit var runtime: FeatureRuntime<TranslationState, TranslationAction>
                    val ports = TranslationPorts(
                        ::listLocalTranslationModels, ::downloadLocalTranslationModels, ::deleteLocalTranslationModel,
                        ::translateLocally, editor,
                        { revision, text -> runtime.state.value.revision == revision && runtime.state.value.preview == text }
                    )
                    runtime = featureRuntime(TranslationState(sourceText = editor.capture()?.selected.orEmpty()),
                        scope, ::reduceTranslation) { runTranslationEffect(it, ports) }
                    runtime.dispatch(TranslationAction.RefreshModels)
                    val render: @Composable () -> Unit = { TranslationScreen(runtime.state.value, runtime.dispatch, close) }
                    render
                }
                ToolPanel.GIFS -> {
                    val ports = GifPorts(
                        readKey = { readFeatureSecret(service, GIF_SECRET_KEY) },
                        saveKey = { writeFeatureSecret(service, GIF_SECRET_KEY, it) },
                        fetch = { key, query, offset -> fetchGiphyPage(key, query, offset, gifHttp) },
                        capture = editor.capture,
                        insert = { snapshot, item ->
                            editor.capture() == snapshot && service.commitRecentClipboardImage(
                                gifContentUri(service.packageName, item), "image/gif")
                        }
                    )
                    val runtime = featureRuntime(GifState(), scope, ::reduceGif) { runGifEffect(it, ports) }
                    runtime.dispatch(GifAction.Open)
                    val render: @Composable () -> Unit = { GifScreen(runtime.state.value, runtime.dispatch, close) }
                    render
                }
                ToolPanel.CREATION -> {
                    val ports = StickerCreationPorts(
                        editor = editor,
                        isCurrent = { sticker.value.requestId == it },
                        loadSettings = {
                            StickerProviderSettings(readFeatureSecret(service, STICKER_ENDPOINT_SECRET),
                                readFeatureSecret(service, STICKER_MODEL_SECRET), readFeatureSecret(service, STICKER_KEY_SECRET))
                        },
                        saveSettings = {
                            writeFeatureSecret(service, STICKER_ENDPOINT_SECRET, it.endpoint)
                            writeFeatureSecret(service, STICKER_MODEL_SECRET, it.model)
                            writeFeatureSecret(service, STICKER_KEY_SECRET, it.key)
                        },
                        isModelInstalled = { isStickerSubjectModelInstalled(service) },
                        installModel = { installStickerSubjectModel(service) },
                        renderSubject = { renderStickerSubjectFromLibrary(service, it) },
                        renderAvatar = { renderStickerAvatar(service, it) },
                        renderEmoji = { first, second -> renderStickerEmoji(service, first, second) },
                        generate = { endpoint, model, prompt, key ->
                            generateStickerFromProvider(service, imageHttp, endpoint, model, prompt, key)
                        },
                        saveLibrary = { preview, emoji ->
                            saveStickerToLibrary(service, preview).also { StickerTags.tag(service, it, emoji) }
                        },
                        deleteTemporary = { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { deleteStickerTemporary(service, it) } }
                    )
                    lateinit var dispatch: (StickerCreationAction) -> Unit
                    dispatch = { action ->
                        val transition = reduceStickerCreation(sticker.value, action)
                        sticker.value = transition.state
                        transition.effects.forEach { effect ->
                            languageScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                dispatch(runStickerCreationEffect(effect, ports))
                            }
                        }
                    }
                    closing = { dispatch(StickerCreationAction.Dismiss) }
                    dispatch(StickerCreationAction.Open)
                    val render: @Composable () -> Unit = { StickerCreationScreen(sticker.value, dispatch, close) }
                    render
                }
                ToolPanel.SYNC -> {
                    val initial = try {
                        val (url, username) = KeyboardModeSettings.dictionarySyncConfiguration(service)
                        initialDictionarySyncState(url, username)
                    } catch (_: Exception) {
                        initialDictionarySyncState().copy(status = "Saved credentials could not be read. Enter your WebDAV settings again.")
                    }
                    val ports = DictionarySyncPorts(
                        capture = { withContext(Dispatchers.Main) {
                            service.savePredictionLearning(force = true)
                            KeyboardModeSettings.readDictionaryLocal(service)
                        } },
                        apply = { expected, merged -> withContext(Dispatchers.Main) {
                            service.savePredictionLearning(force = true)
                            KeyboardModeSettings.applyDictionaryLocal(service, expected, merged).also { applied ->
                                if (applied) {
                                    service.reloadTypingFeatureSettings()
                                    service.loadPredictionLearning()
                                    service.loadRejectedCorrections()
                                }
                            }
                        } },
                        read = ::webDavRead,
                        write = ::webDavWrite,
                        savedPassword = { readFeatureSecret(service, KeyboardModeSettings.SYNC_PASSWORD_SECRET) },
                        saveSettings = { url, username, password ->
                            KeyboardModeSettings.saveDictionarySyncConfiguration(service, url, username)
                            if (password != null) writeFeatureSecret(service, KeyboardModeSettings.SYNC_PASSWORD_SECRET, password)
                        }
                    )
                    val runtime = featureRuntime(initial, scope, ::reduceDictionarySync) {
                        withContext(Dispatchers.IO) { runDictionarySyncEffect(it, ports) }
                    }
                    ({ DictionarySyncScreen(runtime.state.value, runtime.dispatch, close) })
                }
                else -> error("Panel $kind is not a functional feature")
            }
            val content = composeContent(context, service) {
                val choice = imageChoice.value
                if (choice == null) screen() else ImportedImageScreen(choice.images, choice.choose)
            }
            return KeyboardPanelContent(content.view) {
                closing?.invoke()
                scope.cancel()
                content.close()
            }
        }
    }

    private fun target(info: EditorInfo?): EditorTarget? =
        info?.let { EditorTarget(it.packageName, it.fieldId, it.inputType) }

    private class AndroidToolHost(private val service: NboardImeService) : KeyboardToolsHost {
        override val keyboardPackage: String get() = service.packageName

        override fun environment(): KeyboardToolsEnvironment {
            val info = service.currentInputEditorInfo
            val allowed = info != null && service.isUserStorageUnlocked() && !EditorInputPolicy.isPassword(info.inputType)
            return KeyboardToolsEnvironment(target(info), service.editorSessionId, allowed,
                allowed && !service.isAiMode && !service.isClipboardOpen && !service.isEmojiMode && !service.isGenerating,
                service.typingFeatures.oneHandMode, service.isVoiceListening || service.isVoiceStopping,
                service.trackpadSelectionEnabled)
        }

        override fun stopDictation() = service.stopVoiceInput(forceCancel = true)
        override fun toggleDictation() {
            if (service.isVoiceListening || service.isVoiceStopping) service.stopVoiceInput(false)
            else service.startVoiceInput()
        }
        override fun requestVoiceModel() = service.requestOfflineVoiceModelDownload()
        override fun openSettings() {
            service.startActivity(Intent(service, TypingPreferencesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        override fun hideKeyboard() = service.requestHideSelf(0)
        override fun setOneHandMode(mode: OneHandMode) {
            service.toolsController?.dock()
            service.updateOneHandMode(mode)
        }

        override fun performEdit(action: EditorAction): Boolean {
            if (action == EditorAction.TOGGLE_SELECTION) {
                service.trackpadSelectionEnabled = !service.trackpadSelectionEnabled
                return true
            }
            if (action == EditorAction.TRANSLATE_INLINE) {
                service.translateInline()
                return true
            }
            val connection = service.currentInputConnection ?: return false
            val key = when (action) {
                EditorAction.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
                EditorAction.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
                EditorAction.UP -> KeyEvent.KEYCODE_DPAD_UP
                EditorAction.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
                else -> null
            }
            if (key != null) {
                service.sendTrackpadKey(key, service.trackpadSelectionEnabled)
                return true
            }
            val jump = when (action) {
                EditorAction.WORD_LEFT -> KeyEvent.KEYCODE_DPAD_LEFT to KeyEvent.META_CTRL_ON
                EditorAction.WORD_RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT to KeyEvent.META_CTRL_ON
                EditorAction.LINE_START -> KeyEvent.KEYCODE_MOVE_HOME to 0
                EditorAction.LINE_END -> KeyEvent.KEYCODE_MOVE_END to 0
                else -> null
            }
            if (jump != null) {
                service.sendTrackpadKey(jump.first, service.trackpadSelectionEnabled, jump.second)
                return true
            }
            val command = when (action) {
                EditorAction.SELECT_ALL -> android.R.id.selectAll
                EditorAction.COPY -> android.R.id.copy
                EditorAction.CUT -> android.R.id.cut
                EditorAction.PASTE -> android.R.id.paste
                EditorAction.UNDO -> android.R.id.undo
                EditorAction.REDO -> android.R.id.redo
                else -> return false
            }
            return connection.performContextMenuAction(command)
        }

        override fun insertText(text: String): Boolean {
            if (service.currentInputConnection?.commitText(text, 1) != true) return false
            service.pendingAutoCorrection = null
            service.refreshAutoShiftFromContextAndRerender()
            return true
        }
        override fun insertSticker(file: File): Boolean =
            service.commitRecentClipboardImage(StickerStore.uriFor(service, file), "image/png")
        override fun listStickers(): List<File> = StickerStore.list(service)
        override fun deleteSticker(file: File): Boolean = StickerStore.remove(file).also { if (it) StickerTags.forget(service, file) }
        override fun message(text: String) = service.toast(text)
        override fun refreshKeyboard() = service.refreshUi()

        override fun acquireMedia(sticker: Boolean, complete: (MediaValue?) -> Unit) {
            val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    val value = when (resultCode) {
                        MediaInputActivity.RESULT_TEXT -> resultData?.getString("text")?.let { MediaValue.Text(it) }
                        MediaInputActivity.RESULT_STICKER -> resultData?.getString("uri")
                            ?.takeIf { Uri.parse(it).authority == "${service.packageName}.media" }
                            ?.let { MediaValue.Sticker(it) }
                        else -> null
                    }
                    complete(value)
                }
            }
            service.startActivity(Intent(service, MediaInputActivity::class.java)
                .putExtra(MediaInputActivity.EXTRA_MODE, if (sticker) "sticker" else "scan")
                .putExtra(MediaInputActivity.EXTRA_RECEIVER, receiver)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

private data class CandidateStripState(
    val preedit: String,
    val candidates: List<LanguageCandidate>,
    val busy: Boolean
)

/** Read each state in its own restart scope, not in the shared strip container. */
@Composable
private fun LanguageCandidatesContent(state: State<LanguageState>, onAction: (LanguageAction) -> Unit) {
    val presentation = remember(state) {
        derivedStateOf(structuralEqualityPolicy()) {
            val current = state.value
            if (current.preedit.isEmpty()) null
            else CandidateStripState(current.preedit, current.candidates, current.busy)
        }
    }
    val visible = presentation.value ?: return
    LanguageCandidates(visible.preedit, visible.candidates, visible.busy, onAction)
}

@Composable
private fun CompletionContent(state: State<CompletionState>, onAction: (CompletionAction) -> Unit) {
    val current = state.value
    CompletionScreen(current.offer, current.error, onAction)
}

/** The mutable state cell and effect execution live only at the composition boundary. */
private data class FeatureRuntime<S, A>(val state: State<S>, val dispatch: (A) -> Unit)

private fun <S, A, E> featureRuntime(
    initial: S,
    scope: CoroutineScope,
    reduce: (S, A) -> FeatureTransition<S, E>,
    effect: suspend (E) -> A?
): FeatureRuntime<S, A> {
    val state = mutableStateOf(initial)
    lateinit var dispatch: (A) -> Unit
    dispatch = { action ->
        val transition = reduce(state.value, action)
        state.value = transition.state
        transition.effects.forEach { command ->
            scope.launch(start = CoroutineStart.UNDISPATCHED) { effect(command)?.let(dispatch) }
        }
    }
    return FeatureRuntime(state, dispatch)
}

private fun captureFeatureEditor(service: NboardImeService): FeatureEditorSnapshot? {
    if (!service.isUserStorageUnlocked() ||
        EditorInputPolicy.isPassword(service.currentInputEditorInfo?.inputType ?: return null)) return null
    if (kotlin.math.abs(service.editorSelectionEnd.toLong() - service.editorSelectionStart) > 4096) return null
    val connection = service.currentInputConnection ?: return null
    val before = connection.getTextBeforeCursor(256, 0)?.toString() ?: return null
    val after = connection.getTextAfterCursor(128, 0)?.toString() ?: return null
    val selected = connection.getSelectedText(0)?.toString().orEmpty()
    if (selected.length > 4096) return null
    return FeatureEditorSnapshot(service.editorSessionId, before, selected, after,
        service.editorSelectionStart, service.editorSelectionEnd)
}

private fun insertFeatureText(service: NboardImeService, editor: FeatureEditorSnapshot, text: String): Boolean {
    if (text.isEmpty() || text.length > 65_536 || captureFeatureEditor(service) != editor) return false
    if (service.currentInputConnection?.commitText(text, 1) != true) return false
    service.pendingAutoCorrection = null
    service.refreshAutoShiftFromContextAndRerender()
    return true
}

@OptIn(ExperimentalComposeUiApi::class)
private fun composeContent(
    context: Context,
    service: NboardImeService,
    content: @Composable () -> Unit
): KeyboardPanelContent {
    val owner = object : LifecycleOwner, SavedStateRegistryOwner {
        override val lifecycle = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
        init {
            controller.performAttach()
            controller.performRestore(null)
            lifecycle.currentState = Lifecycle.State.RESUMED
        }
    }
    val view = ComposeView(context).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
        setContent {
            val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
            val interceptor = remember(focusManager) {
                PlatformTextInputInterceptor { request, _ ->
                    val connection = request.createInputConnection(EditorInfo())
                    service.featureTextInput = connection
                    val clearFocus = { focusManager.clearFocus(force = true) }
                    service.clearFeatureTextFocus = clearFocus
                    service.refreshAutoShiftFromContextAndRerender(forceRerender = true)
                    service.renderPhraseSuggestion()
                    try {
                        awaitCancellation()
                    } finally {
                        if (service.featureTextInput === connection) {
                            service.featureTextInput = null
                            service.serviceScope.launch { service.refreshAutoShiftFromContextAndRerender(forceRerender = true) }
                        }
                        if (service.clearFeatureTextFocus === clearFocus) service.clearFeatureTextFocus = null
                        connection.closeConnection()
                    }
                }
            }
            val colors = remember(context) {
                val background = NboardUi.color(context, R.attr.colorKeyboardBg)
                val foreground = NboardUi.color(context, R.attr.colorKeyText)
                val muted = NboardUi.color(context, R.attr.colorSpaceText)
                val accent = Color(NboardUi.color(context, R.attr.colorActionPrimaryBg))
                val base = if (ColorUtils.calculateLuminance(background) < 0.5) darkColorScheme() else lightColorScheme()
                base.copy(
                    primary = Color(foreground), onPrimary = Color(background),
                    primaryContainer = accent, onPrimaryContainer = Color.White,
                    secondary = Color(foreground), onSecondary = Color(background),
                    background = Color(background), onBackground = Color(foreground),
                    surface = Color(background), onSurface = Color(foreground),
                    surfaceVariant = Color(NboardUi.color(context, R.attr.colorKeyBg)),
                    onSurfaceVariant = Color(muted), outline = Color(muted)
                )
            }
            val fontMode = remember(context) { KeyboardModeSettings.loadFontMode(context) }
            val fontFamily = remember(fontMode) {
                when (fontMode) {
                    KeyboardFontMode.GEIST -> FontFamily(Font(R.font.geist_variable))
                    KeyboardFontMode.INTER -> FontFamily(Font(R.font.inter_variable))
                    KeyboardFontMode.ROBOTO -> FontFamily.SansSerif
                }
            }
            val typography = remember(fontFamily) {
                androidx.compose.material3.Typography().let { base ->
                    base.copy(
                        displayLarge = base.displayLarge.copy(fontFamily = fontFamily),
                        displayMedium = base.displayMedium.copy(fontFamily = fontFamily),
                        displaySmall = base.displaySmall.copy(fontFamily = fontFamily),
                        headlineLarge = base.headlineLarge.copy(fontFamily = fontFamily),
                        headlineMedium = base.headlineMedium.copy(fontFamily = fontFamily),
                        headlineSmall = base.headlineSmall.copy(fontFamily = fontFamily),
                        titleLarge = base.titleLarge.copy(fontFamily = fontFamily, fontSize = 18.sp),
                        titleMedium = base.titleMedium.copy(fontFamily = fontFamily, fontSize = 18.sp),
                        titleSmall = base.titleSmall.copy(fontFamily = fontFamily, fontSize = 14.sp),
                        bodyLarge = base.bodyLarge.copy(fontFamily = fontFamily, fontSize = 14.sp),
                        bodyMedium = base.bodyMedium.copy(fontFamily = fontFamily, fontSize = 14.sp),
                        bodySmall = base.bodySmall.copy(fontFamily = fontFamily, fontSize = 12.sp),
                        labelLarge = base.labelLarge.copy(fontFamily = fontFamily, fontSize = 14.sp),
                        labelMedium = base.labelMedium.copy(fontFamily = fontFamily, fontSize = 12.sp),
                        labelSmall = base.labelSmall.copy(fontFamily = fontFamily, fontSize = 12.sp)
                    )
                }
            }
            val controlRadius = dimensionResource(R.dimen.design_system_action_radius)
            val shapes = remember(controlRadius) {
                val shape = RoundedCornerShape(controlRadius)
                Shapes(extraSmall = shape, small = shape, medium = shape, large = shape, extraLarge = shape)
            }
            MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes) {
                CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                    InterceptPlatformTextInput(interceptor, content)
                }
            }
        }
    }
    return KeyboardPanelContent(view) {
        view.disposeComposition()
        owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        (view.parent as? ViewGroup)?.removeView(view)
    }
}

private fun featureEditorPorts(
    service: NboardImeService,
    pickImage: suspend () -> FeatureMedia?
): FeatureEditorPorts {
    val original = captureFeatureEditor(service)
    return FeatureEditorPorts(
        capture = { original?.takeIf { captureFeatureEditor(service) == it } },
        insertText = { editor, text -> editor == original && insertFeatureText(service, editor, text) },
        insertMedia = { editor, media ->
            if (editor != original || captureFeatureEditor(service) != editor || !media.file.isFile ||
                media.mimeType !in featureMediaTypes) false
            else {
                var retained: File? = null
                try {
                    retained = retainFeatureMediaForEditor(service, media)
                    val uri = FileProvider.getUriForFile(service, "${service.packageName}.media", retained)
                    service.commitRecentClipboardImage(uri, media.mimeType).also { accepted ->
                        if (!accepted) retained.delete()
                        else service.serviceScope.launch(Dispatchers.IO) { pruneFeatureMediaHandoffs(service) }
                    }
                } catch (_: Exception) {
                    retained?.delete()
                    false
                }
            }
        },
        pickImage = pickImage,
        readClipboard = {
            try {
                service.clipboardManager?.primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.text?.take(8192)?.toString()
            } catch (_: SecurityException) { null }
        }
    )
}

private val featureMediaTypes = setOf("image/png", "image/jpeg", "image/webp")

private data class ImportedImageChoice(val images: List<File>, val choose: (File?) -> Unit)

private suspend fun chooseImportedImage(
    service: NboardImeService,
    choice: androidx.compose.runtime.MutableState<ImportedImageChoice?>
): FeatureMedia? {
    val images = withContext(Dispatchers.IO) { StickerStore.list(service) }
    return suspendCancellableCoroutine { continuation ->
        val request = ImportedImageChoice(images) { file ->
            choice.value = null
            if (continuation.isActive) continuation.resume(file?.let { FeatureMedia(it, "image/png") })
        }
        choice.value = request
        continuation.invokeOnCancellation {
            service.serviceScope.launch { if (choice.value === request) choice.value = null }
        }
    }
}
