package com.nimbuskey.ime

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.nimbuskey.designsystem.theme.NimbusKeyTheme
import com.nimbuskey.ime.keyboard.CursorDirection
import com.nimbuskey.ime.keyboard.KeyboardAction
import com.nimbuskey.ime.keyboard.KeyboardInputConnector
import com.nimbuskey.ime.keyboard.KeyboardViewModel
import com.nimbuskey.ime.keyboard.clipboard.ClipboardRepository
import com.nimbuskey.ime.keyboard.settings.KeyboardPreferencesRepository
import com.nimbuskey.ime.language.LanguageRepository
import com.nimbuskey.ime.translation.TranslationPanelAction
import com.nimbuskey.ime.translation.TranslationPanelViewModel
import com.nimbuskey.ime.translation.core.TranslationCoordinator
import com.nimbuskey.ime.translation.domain.DetectLanguageUseCase
import com.nimbuskey.ime.translation.domain.TranslationUseCase
import com.nimbuskey.ime.translation.ui.TranslationPanelHost
import com.nimbuskey.ime.ui.KeyboardRoot
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

private val NIMBUSKEY_KEYBOARD_BACKGROUND_COLOR = Color(0xFF1B1C1E)

private fun EditorInfo?.isSecureTextEntry(): Boolean {
    if (this == null) return false
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
        variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
        variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
}

@AndroidEntryPoint
class NimbusKeyImeService :
    LifecycleInputMethodService(),
    KeyboardInputConnector {

    @Inject
    lateinit var keyboardPreferencesRepository: KeyboardPreferencesRepository

    @Inject
    lateinit var languageRepository: LanguageRepository

    @Inject
    lateinit var suggestionProvider: com.nimbuskey.ime.keyboard.SuggestionProvider

    @Inject
    lateinit var translationCoordinator: TranslationCoordinator

    @Inject
    lateinit var translationUseCase: TranslationUseCase

    @Inject
    lateinit var detectLanguageUseCase: DetectLanguageUseCase

    @Inject
    lateinit var clipboardRepository: ClipboardRepository

    private lateinit var keyboardViewModel: KeyboardViewModel
    private lateinit var translationPanelViewModel: TranslationPanelViewModel

    private var activeEditorInfo: EditorInfo? = null
    private var inputView: View? = null

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        if (!text.isNullOrBlank()) {
            lifecycleScope.launch {
                clipboardRepository.saveClip(text)
            }
        }
    }

    private fun configureImeWindow() {
        window?.window?.let { imeWindow ->
            WindowCompat.setDecorFitsSystemWindows(imeWindow, false)
            @Suppress("DEPRECATION")
            imeWindow.navigationBarColor = NIMBUSKEY_KEYBOARD_BACKGROUND_COLOR.toArgb()
        }
    }

    override fun onCreate() {
        super.onCreate()
        keyboardViewModel = KeyboardViewModel(
            connector = this,
            preferencesRepository = keyboardPreferencesRepository,
            suggestionProvider = suggestionProvider,
            clipboardRepository = clipboardRepository,
            context = this
        )
        translationPanelViewModel = TranslationPanelViewModel(
            languageRepository = languageRepository,
            translationCoordinator = translationCoordinator,
            translationUseCase = translationUseCase,
            detectLanguageUseCase = detectLanguageUseCase,
            insertionConnector = this,
            context = this
        )

        lifecycleScope.launch {
            keyboardViewModel.autoClipboardText.collect { text ->
                translationPanelViewModel.onAutoClipboardText(text)
            }
        }

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.addPrimaryClipChangedListener(clipboardListener)
    }

    override fun onCreateInputView(): View {
        configureImeWindow()
        inputView?.let { existing ->
            (existing.parent as? ViewGroup)?.removeView(existing)
            existing.requestLayout()
            existing.invalidate()
            return existing
        }

        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setViewTreeLifecycleOwner(this@NimbusKeyImeService)
            setViewTreeViewModelStoreOwner(this@NimbusKeyImeService)
            setViewTreeSavedStateRegistryOwner(this@NimbusKeyImeService)

            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.requestApplyInsets()
                    v.requestLayout()
                }
                override fun onViewDetachedFromWindow(v: View) {}
            })

            setContent {
                NimbusKeyTheme {
                    val density = LocalDensity.current
                    val view = LocalView.current
                    var bottomInsetPx by remember { mutableStateOf(0) }

                    DisposableEffect(view) {
                        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
                            val nb = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
                            val sg = insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures()).bottom
                            val resId = resources.getIdentifier("navigation_bar_height", "dimen", "android")
                            val resNbHeight = if (resId > 0) resources.getDimensionPixelSize(resId) else 0
                            bottomInsetPx = maxOf(nb, sg, resNbHeight)
                            insets
                        }
                        view.requestApplyInsets()
                        onDispose {
                            ViewCompat.setOnApplyWindowInsetsListener(view, null)
                        }
                    }

                    val keyboardUiState by keyboardViewModel.uiState.collectAsState()
                    val translationPanelUiState by translationPanelViewModel.uiState.collectAsState()

                    Column(
                        modifier = Modifier.background(NIMBUSKEY_KEYBOARD_BACKGROUND_COLOR)
                    ) {
                        TranslationPanelHost(
                            uiState = translationPanelUiState,
                            viewModel = translationPanelViewModel,
                            keyboardPreferences = keyboardUiState.preferences
                        )
                        KeyboardRoot(
                            uiState = keyboardUiState,
                            onClearInternalFocus = { translationPanelViewModel.clearFocus() },
                            onAction = { action ->
                                when {
                                    action == KeyboardAction.SendTranslation -> {
                                        translationPanelViewModel.onAction(TranslationPanelAction.InsertTranslation)
                                    }
                                    (action is KeyboardAction.Character || action == KeyboardAction.Space || action == KeyboardAction.Backspace) -> {
                                        val side = translationPanelViewModel.uiState.value.focusedSide
                                        android.util.Log.d("NimbusKeyFocus", "key=$action focusedSide=$side -> routing to ${if (side != null) "PANEL" else "OUTER APP"}")
                                        if (side != null) {
                                            // Bug fix (autocomplete strip
                                            // leaking translated text —
                                            // see KeyboardViewModel.discardCurrentWord's
                                            // doc): every keystroke
                                            // routed to the panel also
                                            // discards any word fragment
                                            // KeyboardViewModel may still
                                            // be holding, so nothing typed
                                            // into the panel can ever be
                                            // learned into the host-field
                                            // suggestion dictionary.
                                            keyboardViewModel.discardCurrentWord()
                                            when (action) {
                                                is KeyboardAction.Character -> translationPanelViewModel.appendKeystroke(action.char.toString())
                                                KeyboardAction.Space -> translationPanelViewModel.appendKeystroke(" ")
                                                KeyboardAction.Backspace -> translationPanelViewModel.deleteKeystroke()
                                                else -> {}
                                            }
                                        } else {
                                            translationPanelViewModel.onHostTextChanged()
                                            keyboardViewModel.onAction(action)
                                        }
                                    }
                                    else -> {
                                        when (action) {
                                            is KeyboardAction.Character,
                                            KeyboardAction.Space,
                                            KeyboardAction.Backspace,
                                            KeyboardAction.Enter,
                                            is KeyboardAction.CommitText,
                                            is KeyboardAction.InsertSuggestion -> {
                                                translationPanelViewModel.onHostTextChanged()
                                            }
                                            else -> {}
                                        }
                                        keyboardViewModel.onAction(action)
                                    }
                                }
                            }
                        )
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(NIMBUSKEY_KEYBOARD_BACKGROUND_COLOR)
                                .height(with(density) { bottomInsetPx.toDp() })
                        )
                    }
                }
            }
        }
        inputView = view
        return view
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        inputView?.let { existing ->
            (existing.parent as? ViewGroup)?.removeView(existing)
        }
        super.onConfigurationChanged(newConfig)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        activeEditorInfo = info
        keyboardViewModel.updateImeOptions(info?.imeOptions ?: 0)
        // Bug fix ("only able to write one word at a time" / characters
        // leaking to the outer field after the first letter): this used
        // to call clearFocus() unconditionally on every call to this
        // method. Android calls onStartInputView again mid-session
        // (restarting = true) whenever the host app refreshes its input
        // connection — which many search/suggestion boxes do on every
        // keystroke. That was wiping translationPanelViewModel's
        // focusedSide back to null after effectively every character,
        // so only the very first letter of a word ever reached this
        // panel. Only clear focus for a genuinely new field.
        if (!restarting) {
            translationPanelViewModel.clearFocus()
        }
        translationPanelViewModel.setSecureField(info.isSecureTextEntry())
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        activeEditorInfo = null
        if (finishingInput) {
            keyboardViewModel.updateImeOptions(0)
            translationPanelViewModel.cancelInFlightTranslation()
        }
    }

    override fun onFinishInput() {
        super.onFinishInput()
        activeEditorInfo = null
        translationPanelViewModel.cancelInFlightTranslation()
    }

    override fun onWindowHidden() {
        translationPanelViewModel.clearFocus()
        translationPanelViewModel.cancelInFlightTranslation()
        super.onWindowHidden()
    }

    override fun onDestroy() {
        keyboardViewModel.onCleared()
        translationPanelViewModel.onCleared()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.removePrimaryClipChangedListener(clipboardListener)
        super.onDestroy()
    }

    // --- KeyboardInputConnector ---

    override fun commitText(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    override fun deleteCharacterBeforeCursor() {
        currentInputConnection?.deleteSurroundingText(1, 0)
    }

    override fun deleteCharactersBeforeCursor(count: Int) {
        if (count <= 0) return
        currentInputConnection?.deleteSurroundingText(count, 0)
    }

    override fun commitEnter() {
        val ic: InputConnection = currentInputConnection ?: return
        val imeOptions = activeEditorInfo?.imeOptions ?: 0
        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterActionFlagSet = imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0

        val hasUsableEditorAction = !noEnterActionFlagSet &&
            action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED

        if (hasUsableEditorAction) {
            ic.performEditorAction(action)
        } else {
            ic.commitText("\n", 1)
        }
    }

    override fun moveCursor(direction: CursorDirection) {
        val ic = currentInputConnection ?: return
        val keyEventCode = when (direction) {
            CursorDirection.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            CursorDirection.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            CursorDirection.UP -> KeyEvent.KEYCODE_DPAD_UP
            CursorDirection.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        }
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyEventCode))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyEventCode))
    }

    override fun selectAll() {
        currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
    }

    override fun copy() {
        currentInputConnection?.performContextMenuAction(android.R.id.copy)
    }

    override fun cut() {
        currentInputConnection?.performContextMenuAction(android.R.id.cut)
    }

    override fun paste() {
        currentInputConnection?.performContextMenuAction(android.R.id.paste)
    }

    override fun undo() {
        currentInputConnection?.performContextMenuAction(android.R.id.undo)
    }

    override fun redo() {
        currentInputConnection?.performContextMenuAction(android.R.id.redo)
    }

    override fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Log.e("NimbusKey", "Voice input not supported", e)
        }
    }

    override fun getSurroundingText(before: Int, after: Int): Pair<String, String> {
        val ic = currentInputConnection ?: return "" to ""
        val b = ic.getTextBeforeCursor(before, 0)?.toString() ?: ""
        val a = ic.getTextAfterCursor(after, 0)?.toString() ?: ""
        return b to a
    }

    override fun deleteSurroundingText(before: Int, after: Int) {
        currentInputConnection?.deleteSurroundingText(before, after)
    }
}
