package com.nimbuskey.ime.keyboard

import android.content.ClipboardManager
import android.content.Context
import com.nimbuskey.ime.keyboard.clipboard.ClipboardRepository
import com.nimbuskey.ime.keyboard.settings.KeyboardPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel-equivalent for the standard typing keyboard surface.
 */
class KeyboardViewModel @Inject constructor(
    private val connector: KeyboardInputConnector,
    private val preferencesRepository: KeyboardPreferencesRepository,
    private val suggestionProvider: SuggestionProvider,
    private val clipboardRepository: ClipboardRepository,
    @ApplicationContext private val context: Context
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        updateClipboardSuggestion()
    }

    private val _uiState = MutableStateFlow(KeyboardUiState())
    val uiState: StateFlow<KeyboardUiState> = _uiState.asStateFlow()

    private var currentWord = ""
    private var lastCommittedWord: String? = null
    private var updateJob: Job? = null
    private var lastSpaceTime = 0L

    /** Flow of clipboard text for auto-translation (Phase 3E). */
    private val _autoClipboardText = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val autoClipboardText = _autoClipboardText.asSharedFlow()

    init {
        scope.launch {
            preferencesRepository.preferences.collect { preferences ->
                _uiState.update { state -> state.copy(preferences = preferences) }
            }
        }
        scope.launch {
            clipboardRepository.history.collect { history ->
                _uiState.update { it.copy(clipboardHistory = history) }
            }
        }
        clipboardManager.addPrimaryClipChangedListener(clipboardListener)
        updateClipboardSuggestion()
    }

    fun onAction(action: KeyboardAction) {
        when (action) {
            is KeyboardAction.Character -> commitCharacter(action.char)
            KeyboardAction.Space -> handleSpace()
            KeyboardAction.Enter -> {
                connector.commitEnter()
                suggestionProvider.learnWord(currentWord)
                resetWordTracking()
            }
            KeyboardAction.Backspace -> handleBackspace()
            KeyboardAction.ToggleShift -> toggleShift()
            KeyboardAction.ActivateCapsLock -> activateCapsLock()
            is KeyboardAction.SwitchMode -> switchMode(action.mode)
            is KeyboardAction.CommitText -> {
                connector.commitText(action.text)
                resetWordTracking()
            }
            KeyboardAction.ToggleEmojiPanel -> togglePanel(KeyboardPanel.EMOJI)
            KeyboardAction.OpenClipboard -> togglePanel(KeyboardPanel.CLIPBOARD)
            KeyboardAction.OpenSettings -> {
                _uiState.update { it.copy(activePanel = KeyboardPanel.MAIN) }
            }
            KeyboardAction.ToggleToolbar -> _uiState.update { it.copy(isToolbarExpanded = !it.isToolbarExpanded) }
            is KeyboardAction.InsertSuggestion -> insertSuggestion(action.text)
            KeyboardAction.SendTranslation -> {}

            // --- Productivity Features ---

            is KeyboardAction.ToggleClipboardPin -> {
                scope.launch { clipboardRepository.togglePin(action.entity) }
            }
            is KeyboardAction.DeleteClipboardItem -> {
                scope.launch { clipboardRepository.deleteClip(action.entity) }
            }
            KeyboardAction.ClearClipboardHistory -> {
                scope.launch { clipboardRepository.clearHistory() }
            }
            is KeyboardAction.PasteFromClipboard -> {
                connector.commitText(action.text)
                resetWordTracking()
            }
            KeyboardAction.SelectAll -> connector.selectAll()
            KeyboardAction.Copy -> connector.copy()
            KeyboardAction.Cut -> connector.cut()
            KeyboardAction.Paste -> connector.paste()
            KeyboardAction.Undo -> connector.undo()
            KeyboardAction.Redo -> connector.redo()
            KeyboardAction.ToggleEditingPanel -> togglePanel(KeyboardPanel.EDITING)
            is KeyboardAction.MoveCursor -> connector.moveCursor(action.direction)
            
            KeyboardAction.VoiceInput -> connector.startVoiceInput()
            KeyboardAction.ToggleTheme -> {}
            KeyboardAction.DeleteWord -> handleDeleteWord()
        }
    }

    private fun handleSpace() {
        val now = System.currentTimeMillis()
        val surrounding = connector.getSurroundingText(1, 0)
        
        // Double-space period shortcut
        if (now - lastSpaceTime < 500 && surrounding.first == " ") {
            connector.deleteCharacterBeforeCursor()
            connector.commitText(". ")
            lastSpaceTime = 0L // reset to prevent triple-space -> ". . "
        } else {
            connector.commitText(" ")
            lastSpaceTime = now
        }

        suggestionProvider.learnWord(currentWord)
        resetWordTracking()
    }

    private fun handleBackspace() {
        connector.deleteCharacterBeforeCursor()
        if (currentWord.isNotEmpty()) {
            currentWord = currentWord.dropLast(1)
        }
        updateSuggestions()
    }

    private fun handleDeleteWord() {
        val before = connector.getSurroundingText(50, 0).first
        if (before.isEmpty()) return
        
        val lastSpaceIndex = before.trimEnd().lastIndexOf(' ')
        val toDelete = if (lastSpaceIndex == -1) {
            before.length
        } else {
            before.length - (lastSpaceIndex + 1)
        }
        
        if (toDelete > 0) {
            connector.deleteCharactersBeforeCursor(toDelete)
        }
        resetWordTracking()
    }

    private fun insertSuggestion(suggestion: String) {
        val wordLength = currentWord.length
        if (wordLength > 0) {
            connector.deleteCharactersBeforeCursor(wordLength)
        }
        
        // Emoji suggestions don't need a trailing space usually, but words do
        val textToCommit = if (suggestion.any { Character.isSurrogate(it) }) suggestion else "$suggestion "
        connector.commitText(textToCommit)
        
        lastCommittedWord?.let { prev ->
            suggestionProvider.learnBigram(prev, suggestion)
        }
        suggestionProvider.learnWord(suggestion)
        lastCommittedWord = suggestion
        currentWord = ""
        resetWordTracking()
    }

    private fun resetWordTracking() {
        if (currentWord.isNotEmpty()) {
            lastCommittedWord?.let { prev ->
                suggestionProvider.learnBigram(prev, currentWord)
            }
            suggestionProvider.learnWord(currentWord)
            lastCommittedWord = currentWord
        }
        currentWord = ""
        updateSuggestions()
    }

    fun onCleared() {
        clipboardManager.removePrimaryClipChangedListener(clipboardListener)
        scope.cancel()
    }

    fun updateImeOptions(options: Int) {
        _uiState.update { it.copy(imeOptions = options) }
    }

    private fun commitCharacter(char: Char) {
        var charToCommit = char
        val surrounding = connector.getSurroundingText(2, 0).first
        
        // Auto-capitalization
        val needsCap = surrounding.isEmpty() || 
                       surrounding.endsWith(". ") || 
                       surrounding.endsWith("? ") || 
                       surrounding.endsWith("! ") ||
                       surrounding.endsWith("\n")
        
        if (needsCap && char.isLetter() && _uiState.value.shiftState == ShiftState.LOWERCASE) {
            charToCommit = char.uppercaseChar()
        } else {
            // Respect manual shift state
            charToCommit = when (_uiState.value.shiftState) {
                ShiftState.UPPERCASE, ShiftState.CAPS_LOCK -> char.uppercaseChar()
                ShiftState.LOWERCASE -> char.lowercaseChar()
            }
        }

        // Auto-spacing after punctuation
        if (surrounding.isNotEmpty() && isPunctuation(surrounding.last()) && charToCommit.isLetterOrDigit()) {
            connector.commitText(" ")
        }

        val textToCommit = charToCommit.toString()
        connector.commitText(textToCommit)

        if (charToCommit.isLetter() || (charToCommit == '\'' && currentWord.isNotEmpty())) {
            currentWord += charToCommit
        } else {
            currentWord = ""
        }
        
        // If we auto-capitalized the first letter, reset shift state to lowercase 
        // unless it's CAPS_LOCK or was already UPPERCASE
        if (needsCap && _uiState.value.shiftState == ShiftState.LOWERCASE && char.isLetter()) {
            // No need to change state if we just used the character directly
        } else if (_uiState.value.shiftState == ShiftState.UPPERCASE) {
            _uiState.update { it.copy(shiftState = ShiftState.LOWERCASE) }
        }

        updateSuggestions()
    }

    private fun isPunctuation(c: Char) = c == '.' || c == ',' || c == '?' || c == '!' || c == ';' || c == ':'

    private fun updateSuggestions() {
        updateJob?.cancel()
        updateJob = scope.launch {
            val suggestions = suggestionProvider.getSuggestions(currentWord, lastCommittedWord)
            _uiState.update { it.copy(suggestions = suggestions) }
        }
    }

    private fun updateClipboardSuggestion() {
        val text = clipboardManager.primaryClip?.getItemAt(0)?.text?.toString()
        if (!text.isNullOrBlank() && _uiState.value.preferences.autoClipboardEnabled) {
            _autoClipboardText.tryEmit(text)
        }
    }

    private fun toggleShift() {
        _uiState.update { state -> state.copy(shiftState = state.shiftState.tapToggled()) }
    }

    private fun activateCapsLock() {
        _uiState.update { state -> state.copy(shiftState = ShiftState.CAPS_LOCK) }
    }

    private fun switchMode(mode: KeyboardMode) {
        _uiState.update { state -> state.copy(mode = mode, activePanel = KeyboardPanel.MAIN) }
    }

    private fun togglePanel(panel: KeyboardPanel) {
        _uiState.update { state ->
            val nextPanel = if (state.activePanel == panel) KeyboardPanel.MAIN else panel
            state.copy(activePanel = nextPanel)
        }
    }

    fun commitText(text: String) {
        connector.commitText(text)
    }

    /**
     * Bug fix (autocomplete strip leaking translated text — the
     * suggestion chips above the keys picking up Dutch fragments like
     * "Hallo, hoe gaat het" from the Translation Panel): [currentWord]
     * is meant to track only host-field typing routed through
     * [onAction]'s `Character`/`Space`/`Backspace` branches. Keystrokes
     * typed *into* the Translation Panel are supposed to be routed
     * around this class entirely (see
     * [com.nimbuskey.ime.NimbusKeyImeService]'s `focusedSide`-based
     * dispatch), so [currentWord] should never see them — but any
     * transient mis-routing right at a focus-state transition (e.g. the
     * single keystroke between the panel gaining focus and that state
     * actually propagating) could otherwise leave a stray fragment
     * sitting in [currentWord], which [resetWordTracking] would then
     * *learn* into [suggestionProvider]'s dictionary the next time a
     * host-side word boundary is crossed — permanently polluting future
     * English suggestions with translated-language fragments.
     *
     * [com.nimbuskey.ime.NimbusKeyImeService] calls this every time it
     * is about to route a keystroke to the Translation Panel instead of
     * this class, as a belt-and-suspenders guarantee that no such
     * fragment can ever survive to be learned or surfaced as a
     * suggestion: unlike [resetWordTracking], this discards
     * [currentWord] without learning it.
     */
    fun discardCurrentWord() {
        if (currentWord.isEmpty()) return
        currentWord = ""
        updateSuggestions()
    }
}
