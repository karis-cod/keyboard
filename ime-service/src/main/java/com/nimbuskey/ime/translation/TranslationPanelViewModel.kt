package com.nimbuskey.ime.translation

import android.content.Context
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.nimbuskey.ime.keyboard.KeyboardInputConnector
import com.nimbuskey.ime.language.LanguagePair
import com.nimbuskey.ime.language.LanguageRepository
import com.nimbuskey.ime.translation.core.TranslationCoordinator
import com.nimbuskey.ime.translation.core.TranslationRequest
import com.nimbuskey.ime.translation.core.TranslationResult
import com.nimbuskey.ime.translation.core.LanguageDetectionResult
import com.nimbuskey.ime.translation.domain.DetectLanguageUseCase
import com.nimbuskey.ime.translation.domain.TranslationMode
import com.nimbuskey.ime.translation.domain.TranslationSource
import com.nimbuskey.ime.translation.domain.TranslationTarget
import com.nimbuskey.ime.translation.domain.TranslationUseCase
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val INPUT_DEBOUNCE_MS = 300L // Slightly longer debounce for bidirectional stability

/**
 * Phase 4.6.1: how long [TranslationPanelUiState.lastInsertion] stays
 * available for [TranslationPanelAction.UndoLastInsertion] before it
 * silently expires. Long enough to catch an accidental tap or a
 * second-guess ("wait, that's wrong") without requiring the user to react
 * instantly, short enough that undo can safely assume the host field's
 * caret is still sitting right after the inserted text — the longer this
 * window is, the more likely *something else* (the user resuming typing
 * in the host app, switching fields, etc.) has moved the caret in the
 * meantime, which is also why [onHostTextChanged] and the existing
 * field-departure lifecycle calls ([cancelInFlightTranslation]) both
 * invalidate it independently of this timer.
 */
private const val UNDO_WINDOW_MS = 6000L

/**
 * ViewModel for the Translation Panel (Phase 3E: Bidirectional Conversation Workflow).
 *
 * Phase 4.3.2 (Language Detection – Integration & Master Checkpoint): now
 * also drives [detectLanguageUseCase] alongside every translation request
 * — see [requestTranslation] for how the two are kept independent so a
 * detection failure or slowness can never affect translation.
 */
class TranslationPanelViewModel @Inject constructor(
    private val languageRepository: LanguageRepository,
    private val translationCoordinator: TranslationCoordinator,
    private val translationUseCase: TranslationUseCase,
    private val detectLanguageUseCase: DetectLanguageUseCase,
    private val insertionConnector: KeyboardInputConnector,
    @ApplicationContext private val context: Context
) {

    /**
     * Bug fix (process-death crash: "Translating..." sticks indefinitely,
     * then the entire IME closes and never returns, reproduced on both
     * offline and online providers). Root cause: this scope previously
     * carried only a bare [SupervisorJob] with no [CoroutineExceptionHandler].
     * [SupervisorJob] stops sibling coroutines from cancelling each other
     * on failure — it does **not** catch or swallow an uncaught exception
     * in a child coroutine. With no handler installed, any exception that
     * escaped every layer below (translation engines, [TranslationCoordinator],
     * [DefaultTranslationRepository][com.nimbuskey.ime.translation.domain.DefaultTranslationRepository])
     * had nowhere left to go but the platform's default
     * `Thread.UncaughtExceptionHandler` on [Dispatchers.Main] — which on
     * Android kills the entire host process, not just this IME's window.
     * That matches the reported symptom exactly: the affected side's
     * request state had already flipped to [TranslationRequestState.Translating]
     * before the coroutine died, so it never got a chance to flip back,
     * and the crash presents as the whole keyboard vanishing rather than
     * an in-panel error.
     *
     * This handler is the final backstop for *every* coroutine launched
     * off [scope] (translation, detection, insertion, undo-expiry, session
     * lifecycle) — nothing launched here should ever be able to crash the
     * host process again, regardless of which specific call throws.
     * Paired with [requestTranslation]'s own local try/catch (added in the
     * same fix) so a caught failure also updates
     * [TranslationPanelUiState] instead of leaving the panel stuck on
     * "Translating..." if this handler is what ultimately catches it.
     */
    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("NimbusKey", "Uncaught exception in TranslationPanelViewModel scope", throwable)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coroutineExceptionHandler)

    private val _uiState = MutableStateFlow(
        TranslationPanelUiState(languagePair = languageRepository.languagePair.value)
    )
    val uiState: StateFlow<TranslationPanelUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<TranslationPanelEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<TranslationPanelEvent> = _events.asSharedFlow()

    private var translationJob: Job? = null
    private var detectionJob: Job? = null
    private var undoExpiryJob: Job? = null
    private var activeDomainSessionId: String? = null

    init {
        scope.launch {
            languageRepository.languagePair.collect { pair ->
                _uiState.update { it.copy(languagePair = pair) }

                // Pipeline fix: a TranslationSession pins its source/target
                // language codes at startSession() time
                // (DefaultTranslationRepository.translate() looks the codes
                // up from the *session*, not from LanguageRepository, every
                // time it runs). Without restarting the session here, every
                // translateWithSession() call for the rest of this panel's
                // lifetime kept using whatever pair was active when the
                // session first started — so swapping languages (or picking
                // a new target language) updated the header chips and the
                // swapped text immediately, but the *engine* kept
                // translating as if nothing had changed. Restarting the
                // session on every pair change keeps it bound to the pair
                // the user actually sees.
                restartDomainSession(pair)

                // Trigger re-translation if there is text
                val currentText = if (_uiState.value.activeDirection == TranslationDirection.LEFT_TO_RIGHT) {
                    _uiState.value.sourceText
                } else {
                    _uiState.value.targetText
                }
                if (currentText.isNotBlank()) {
                    requestTranslation(currentText, _uiState.value.activeDirection, debounce = false)
                }
            }
        }
    }

    /**
     * Phase 4.8.1 (Production Readiness) fix — PRD §9.1/§10.6, SRS §5.7:
     * called from [com.nimbuskey.ime.NimbusKeyImeService.onStartInputView]
     * on every field focus change with whether the newly-focused host
     * field is a password/secure input type. Entering a secure field
     * forces the panel closed via [closePanel] — which already clears
     * [TranslationPanelUiState.sourceText]/[TranslationPanelUiState.targetText]
     * and cancels any in-flight request/detection — so no previously
     * typed text lingers in memory once a secure field is focused. No-op
     * if the value is unchanged, so refocusing the same non-secure field
     * repeatedly (every [onStartInputView] call) does not spuriously
     * interrupt an in-progress translation.
     */
    fun setSecureField(isSecure: Boolean) {
        if (_uiState.value.isSecureField == isSecure) return
        if (isSecure) {
            closePanel()
        }
        _uiState.update { it.copy(isSecureField = isSecure) }
    }

    /**
     * Text entry point for callers that both replace the source field
     * *and* need the panel guaranteed visible before the user can see the
     * result — currently only the Auto-Clipboard bridge in
     * [com.nimbuskey.ime.NimbusKeyImeService.onCreate]. A clipboard change
     * can arrive while the panel is collapsed/closed; populating
     * [TranslationPanelUiState.sourceText] without also opening the panel
     * would translate "invisibly" from the user's perspective, which is
     * indistinguishable from the pipeline doing nothing at all.
     *
     * Phase 4.8.1: no-ops while [TranslationPanelUiState.isSecureField] is
     * `true` — a clipboard paste must not populate the panel over a
     * password/secure field either.
     *
     * Phase 4.8.7 (bug fix — clipboard routing): which card (source vs.
     * target) the clipboard text belongs in used to be decided by running
     * it through [detectLanguageUseCase]. In practice that call always
     * resolves to [LanguageDetectionResult.Unavailable], because the only
     * [com.nimbuskey.ime.translation.core.LanguageDetector] wired into the
     * DI graph today is
     * [com.nimbuskey.ime.translation.core.UnavailableLanguageDetector] —
     * real detection is a deliberately deferred P1 feature (PRD §6.2.4,
     * see [DetectLanguageUseCase]'s own doc). That made `isTarget`
     * unconditionally `false`, so every clipboard copy — English or Dutch
     * — always landed in the source card.
     *
     * Real language identification is out of scope for this fix (no new
     * model/library — PRD §6.2.4 stays deferred). Instead this uses a
     * heuristic already available for free within this app's fixed
     * English<->Dutch pair: the single most common case for
     * auto-clipboard text is the user copying a translation NimbusKey
     * itself just produced (e.g. to paste it elsewhere), which means the
     * clipboard text will match [TranslationPanelUiState.targetText]
     * exactly. When it does, the text clearly belongs back in the target
     * card; every other case — including genuinely new external text in
     * either language — falls back to the source card, which is the
     * already-correct, safe default for freshly copied foreign-language
     * text a user wants translated.
     */
    fun onAutoClipboardText(text: String) {
        if (_uiState.value.isSecureField) return
        if (!_uiState.value.isOpen) {
            openPanel()
        } else if (!_uiState.value.isExpanded) {
            _uiState.update { it.copy(isExpanded = true) }
        }

        val state = _uiState.value
        val isTarget = text.trim().let { trimmed ->
            trimmed.isNotEmpty() && trimmed.equals(state.targetText.trim(), ignoreCase = true)
        }

        if (isTarget) {
            updateTargetText(text)
        } else {
            updateSourceText(text)
        }
    }

    fun onAction(action: TranslationPanelAction) {
        when (action) {
            TranslationPanelAction.OpenPanel -> openPanel()
            TranslationPanelAction.ClosePanel -> closePanel()
            TranslationPanelAction.ToggleExpandCollapse -> toggleExpandCollapse()
            is TranslationPanelAction.UpdateInputText -> {
                // This is a generic update, we'll treat it as source text for compatibility
                updateSourceText(action.text)
            }
            TranslationPanelAction.InsertTranslation -> sendTranslation()
            TranslationPanelAction.Cut -> cutKeystroke()
            TranslationPanelAction.SwapLanguages -> swapLanguages()
            is TranslationPanelAction.SelectQuickLanguage -> {
                languageRepository.selectTargetLanguage(action.language)
            }
            TranslationPanelAction.UndoLastInsertion -> undoLastInsertion()
            TranslationPanelAction.RetryTranslation -> retryFailedTranslation()
            TranslationPanelAction.CancelTranslation -> cancelCurrentTranslation()
        }
    }

    /**
     * Cancels whichever side is currently [TranslationRequestState.Translating]
     * (the header's cancel/retry icon — see [TranslationPanelAction.CancelTranslation]'s
     * own doc). Deliberately narrower than [cancelInFlightTranslation]:
     * this only cancels the in-flight request and reverts the
     * translating side back to [TranslationRequestState.Idle] — it does
     * not touch [detectionJob], [TranslationPanelUiState.lastInsertion],
     * or any typed text, since the user explicitly stayed on this field
     * and may keep typing right after cancelling.
     */
    private fun cancelCurrentTranslation() {
        translationJob?.cancel()
        translationJob = null
        _uiState.update { state ->
            state.copy(
                sourceRequestState = if (state.sourceRequestState is TranslationRequestState.Translating) {
                    TranslationRequestState.Idle
                } else {
                    state.sourceRequestState
                },
                targetRequestState = if (state.targetRequestState is TranslationRequestState.Translating) {
                    TranslationRequestState.Idle
                } else {
                    state.targetRequestState
                }
            )
        }
    }

    /**
     * Re-issues the request behind whichever side currently holds
     * [TranslationRequestState.Error], using the exact same
     * [requestTranslation] path live typing already uses — `debounce =
     * false` so the retry fires immediately rather than waiting out
     * [INPUT_DEBOUNCE_MS] a second time. Reads [TranslationPanelUiState.currentInput]/
     * [TranslationPanelUiState.activeDirection] rather than inspecting
     * `sourceRequestState`/`targetRequestState` directly, because those
     * two already track each other correctly: [activeDirection] only ever
     * changes on an actual edit ([updateSourceValue]/[updateTargetValue]),
     * never on a mere focus change, so it still points at whichever side
     * produced the failing request at the moment this is called. A no-op
     * (via [requestTranslation]'s own blank-text short-circuit) if there's
     * nothing to retry.
     */
    private fun retryFailedTranslation() {
        val state = _uiState.value
        requestTranslation(state.currentInput, state.activeDirection, debounce = false)
    }

    /**
     * Invalidates [TranslationPanelUiState.lastInsertion] because the host
     * field's content has changed by some means *other than*
     * [TranslationPanelAction.UndoLastInsertion] itself — normal typing on
     * the physical keyboard, a suggestion chip, an emoji/clipboard commit,
     * or Enter (Phase 4.6.1). Called from
     * [com.nimbuskey.ime.NimbusKeyImeService] for exactly those actions,
     * right before they reach [com.nimbuskey.ime.keyboard.KeyboardViewModel].
     *
     * Without this, [undoLastInsertion] would delete
     * `lastInsertion.text.length` characters immediately before the
     * caret — correct only if the caret is still sitting right after the
     * text this panel inserted. The moment the user types anything else
     * into the host field, that assumption breaks, and an undo tapped
     * afterward would delete the *wrong* characters (some or all of what
     * the user just typed) instead of the translation. Deliberately a
     * no-op if nothing is currently undoable, so this can be called
     * unconditionally on every host-mutating key press rather than only
     * when the caller already knows an insertion is pending.
     */
    fun onHostTextChanged() {
        if (_uiState.value.lastInsertion == null) return
        undoExpiryJob?.cancel()
        undoExpiryJob = null
        _uiState.update { it.copy(lastInsertion = null) }
    }

    fun onCleared() {
        scope.cancel()
    }

    /**
     * Cancels any in-flight translation request without closing the panel,
     * clearing typed text, or ending the domain session (Phase 4.2.2:
     * Translation Pipeline – Keyboard Integration).
     *
     * SRS §5.1's [android.inputmethodservice.InputMethodService] lifecycle
     * table specifies exactly this behavior for `onFinishInputView`:
     * "Cancel in-flight suggestion requests for the field being left;
     * persist last panel state per-field for restore-on-return." Prior to
     * this phase, [com.nimbuskey.ime.NimbusKeyImeService] implemented only
     * the second half (panel state was already preserved simply by never
     * being touched) but never called back into this ViewModel to cancel
     * the first half — a translation in flight when the user switched apps
     * kept running to completion in the background on [scope] (a
     * [SupervisorJob], so nothing else would have stopped it), and if it
     * resolved after the field was gone, the result still landed in
     * [_uiState], which could then be shown stale — or briefly overwritten
     * — the next time the panel became visible.
     *
     * Deliberately distinct from [closePanel], which the user triggers
     * explicitly and which also clears text and ends the domain session —
     * neither of those is correct here, since "the field being left" is
     * not "the user closed the panel", and per-field restore-on-return
     * requires the typed text and session to survive this call. Any side
     * left mid-[TranslationRequestState.Translating] reverts to
     * [TranslationRequestState.Idle] rather than being left stuck on a
     * spinner for a request whose result will now never arrive.
     *
     * Phase 4.3.2: also cancels [detectionJob]. Language detection was
     * wired into the exact same field-departure lifecycle as translation
     * for the same reason translation needed it in Phase 4.2.2 — without
     * this, a detection call in flight when the field is left would keep
     * running in the background and could still write a result into
     * [_uiState] after the field it described is gone.
     */
    fun cancelInFlightTranslation() {
        translationJob?.cancel()
        translationJob = null
        detectionJob?.cancel()
        detectionJob = null
        // Phase 4.6.1: the field being left is exactly the case
        // onHostTextChanged()'s doc describes as unsafe for undo — the
        // caret this panel inserted text in front of is no longer
        // necessarily where the user (or this method's caller) left it,
        // and per-field restore-on-return (SRS §5.1) means a *different*
        // field may become active next, for which lastInsertion never
        // applied at all.
        undoExpiryJob?.cancel()
        undoExpiryJob = null
        _uiState.update { state ->
            state.copy(
                sourceRequestState = if (state.sourceRequestState is TranslationRequestState.Translating) {
                    TranslationRequestState.Idle
                } else {
                    state.sourceRequestState
                },
                targetRequestState = if (state.targetRequestState is TranslationRequestState.Translating) {
                    TranslationRequestState.Idle
                } else {
                    state.targetRequestState
                },
                lastInsertion = null
            )
        }
    }

    /**
     * Text-only entry point (kept for callers — e.g. the Auto-Clipboard
     * bridge in [com.nimbuskey.ime.NimbusKeyImeService.onCreate] — that
     * replace the whole field rather than editing at a caret). Cursor is
     * placed at the end of the new text, matching how a fresh paste/replace
     * naturally behaves in any text editor.
     */
    fun updateSourceText(text: String) {
        updateSourceValue(TextFieldValue(text = text, selection = TextRange(text.length)))
    }

    fun updateTargetText(text: String) {
        updateTargetValue(TextFieldValue(text = text, selection = TextRange(text.length)))
    }

    /**
     * Cursor/selection-aware update used by the card's [androidx.compose.foundation.text.BasicTextField]
     * itself (taps to move the caret, drag-to-select, native copy/cut/paste
     * toolbar) — see [TranslationPanelUiState.sourceSelection].
     */
    fun updateSourceValue(value: TextFieldValue) {
        _uiState.update {
            it.copy(
                sourceText = value.text,
                sourceSelection = value.selection,
                activeDirection = TranslationDirection.LEFT_TO_RIGHT
            )
        }
        requestTranslation(value.text, TranslationDirection.LEFT_TO_RIGHT, debounce = true)
    }

    fun updateTargetValue(value: TextFieldValue) {
        _uiState.update {
            it.copy(
                targetText = value.text,
                targetSelection = value.selection,
                activeDirection = TranslationDirection.RIGHT_TO_LEFT
            )
        }
        requestTranslation(value.text, TranslationDirection.RIGHT_TO_LEFT, debounce = true)
    }

    fun onSideFocused(side: TranslationSide?) {
        android.util.Log.d("NimbusKeyFocus", "onSideFocused($side) — was ${_uiState.value.focusedSide}")
        _uiState.update { it.copy(focusedSide = side) }
    }

    /**
     * Clears which card (if any) the custom on-screen keyboard's keystrokes
     * are being redirected to. Once cleared, [NimbusKeyImeService] routes
     * typing back to the host app's field — see class doc on
     * [KeyboardInputConnector] and the Translation Panel Focus requirement.
     */
    fun clearFocus() {
        android.util.Log.d("NimbusKeyFocus", "clearFocus() called — was ${_uiState.value.focusedSide}", Exception("stack trace"))
        _uiState.update { it.copy(focusedSide = null) }
    }

    /**
     * Inserts [text] at the focused card's current caret position,
     * replacing the current selection if one exists — the same behavior
     * any normal text editor has when you type while text is selected.
     * Replaces the old "always append to the end" behavior, which is what
     * produced the inconsistent-cursor / runaway-duplicate-text symptoms
     * (garbled repeated characters) reported against the previous build.
     */
    fun appendKeystroke(text: String) {
        when (_uiState.value.focusedSide) {
            TranslationSide.LEFT -> updateSourceValue(
                insertAtSelection(_uiState.value.sourceText, _uiState.value.sourceSelection, text)
            )
            TranslationSide.RIGHT -> updateTargetValue(
                insertAtSelection(_uiState.value.targetText, _uiState.value.targetSelection, text)
            )
            null -> {}
        }
    }

    /**
     * Deletes the current selection if one exists, otherwise deletes
     * exactly one character before the caret — mirroring standard
     * Backspace semantics rather than always trimming the last character
     * of the whole string regardless of where the caret actually is.
     */
    fun deleteKeystroke() {
        when (_uiState.value.focusedSide) {
            TranslationSide.LEFT -> {
                val next = deleteBeforeSelection(_uiState.value.sourceText, _uiState.value.sourceSelection)
                if (next != null) updateSourceValue(next)
            }
            TranslationSide.RIGHT -> {
                val next = deleteBeforeSelection(_uiState.value.targetText, _uiState.value.targetSelection)
                if (next != null) updateTargetValue(next)
            }
            null -> {}
        }
    }

    /**
     * Implementation of the "Cut" operation (Phase 1): copies the current
     * selection to the clipboard and then deletes it.
     */
    private fun cutKeystroke() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        when (_uiState.value.focusedSide) {
            TranslationSide.LEFT -> {
                val text = _uiState.value.sourceText
                val selection = _uiState.value.sourceSelection
                val start = selection.min.coerceIn(0, text.length)
                val end = selection.max.coerceIn(0, text.length)
                if (start != end) {
                    val toCopy = text.substring(start, end)
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("NimbusKey", toCopy))
                    deleteKeystroke()
                }
            }
            TranslationSide.RIGHT -> {
                val text = _uiState.value.targetText
                val selection = _uiState.value.targetSelection
                val start = selection.min.coerceIn(0, text.length)
                val end = selection.max.coerceIn(0, text.length)
                if (start != end) {
                    val toCopy = text.substring(start, end)
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("NimbusKey", toCopy))
                    deleteKeystroke()
                }
            }
            null -> {}
        }
    }

    private fun insertAtSelection(text: String, selection: TextRange, insert: String): TextFieldValue {
        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(0, text.length)
        val newText = text.substring(0, start) + insert + text.substring(end)
        val newCursor = start + insert.length
        return TextFieldValue(text = newText, selection = TextRange(newCursor))
    }

    private fun deleteBeforeSelection(text: String, selection: TextRange): TextFieldValue? {
        if (text.isEmpty()) return null
        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(0, text.length)
        return if (start != end) {
            // A range is selected: Backspace deletes the whole selection.
            val newText = text.substring(0, start) + text.substring(end)
            TextFieldValue(text = newText, selection = TextRange(start))
        } else {
            // Collapsed caret: delete exactly one character before it.
            if (start == 0) return null
            val newText = text.substring(0, start - 1) + text.substring(start)
            TextFieldValue(text = newText, selection = TextRange(start - 1))
        }
    }

    fun clearSource() {
        _uiState.update {
            it.copy(
                sourceText = "",
                sourceSelection = TextRange.Zero,
                sourceRequestState = TranslationRequestState.Idle
            )
        }
        if (_uiState.value.activeDirection == TranslationDirection.LEFT_TO_RIGHT) {
            translationJob?.cancel()
            detectionJob?.cancel()
            detectionJob = null
            _uiState.update {
                it.copy(targetRequestState = TranslationRequestState.Idle, inputLanguageDetection = null)
            }
        }
    }

    fun clearTarget() {
        _uiState.update {
            it.copy(
                targetText = "",
                targetSelection = TextRange.Zero,
                targetRequestState = TranslationRequestState.Idle
            )
        }
        if (_uiState.value.activeDirection == TranslationDirection.RIGHT_TO_LEFT) {
            translationJob?.cancel()
            detectionJob?.cancel()
            detectionJob = null
            _uiState.update {
                it.copy(sourceRequestState = TranslationRequestState.Idle, inputLanguageDetection = null)
            }
        }
    }

    private fun openPanel() {
        // Phase 4.8.1: PRD §9.1/§10.6, SRS §5.7 — never (re)open the panel
        // over a password/secure field.
        if (_uiState.value.isSecureField) return
        if (_uiState.value.isOpen) return
        _uiState.update { it.copy(isOpen = true, isExpanded = true) }
        startDomainSession()
        _events.tryEmit(TranslationPanelEvent.PanelOpened)
    }

    private fun closePanel() {
        if (!_uiState.value.isOpen) return
        translationJob?.cancel()
        detectionJob?.cancel()
        detectionJob = null
        undoExpiryJob?.cancel()
        undoExpiryJob = null
        _uiState.update {
            it.copy(
                isOpen = false,
                sourceText = "",
                targetText = "",
                sourceSelection = TextRange.Zero,
                targetSelection = TextRange.Zero,
                sourceRequestState = TranslationRequestState.Idle,
                targetRequestState = TranslationRequestState.Idle,
                focusedSide = null,
                inputLanguageDetection = null,
                lastInsertion = null
            )
        }
        endDomainSession()
        _events.tryEmit(TranslationPanelEvent.PanelClosed)
    }

    private fun startDomainSession() {
        startDomainSession(_uiState.value.languagePair)
    }

    private fun startDomainSession(pair: LanguagePair) {
        scope.launch {
            val session = translationUseCase.startSession(
                sourceLanguageCode = pair.source.code,
                targetLanguageCode = pair.target.code,
                mode = TranslationMode.AUTOMATIC,
                source = TranslationSource.TYPED,
                target = TranslationTarget.TRANSLATION_PANEL
            )
            activeDomainSessionId = session.id
        }
    }

    private fun endDomainSession() {
        val sessionId = activeDomainSessionId ?: return
        activeDomainSessionId = null
        scope.launch { translationUseCase.endSession(sessionId) }
    }

    /**
     * Ends whatever domain session is currently tracked (if any) and starts
     * a fresh one pinned to [pair] — see the call site in `init` for why
     * this must happen on every language-pair change. Safe to call even
     * when the panel has never been explicitly opened: [endDomainSession]
     * no-ops if nothing is active, and a freshly-started session simply
     * sits ready for the next translation request. Until the new session
     * id lands (it is set asynchronously), [requestTranslation] falls back
     * to [TranslationCoordinator.translate]'s always-current-pair path, so
     * no translation in flight during the restart can use a stale pair.
     */
    private fun restartDomainSession(pair: LanguagePair) {
        endDomainSession()
        startDomainSession(pair)
    }

    private fun toggleExpandCollapse() {
        if (!_uiState.value.isOpen) return
        val expanding = !_uiState.value.isExpanded
        _uiState.update { it.copy(isExpanded = expanding) }
        _events.tryEmit(
            if (expanding) TranslationPanelEvent.PanelExpanded else TranslationPanelEvent.PanelCollapsed
        )
    }

    private fun swapLanguages() {
        // Snapshot once, then apply the swap as a single atomic state
        // update. The previous implementation read sourceText/targetText,
        // called languageRepository.swapLanguages() (which synchronously
        // publishes to the languagePair StateFlow this ViewModel's own
        // `init` block collects), and only *then* wrote the swapped text —
        // leaving a window where a collector re-entry could see the new
        // language pair paired with the still-old, not-yet-swapped text.
        // Capturing everything up front and writing it in one `.update`
        // before touching the repository removes that window entirely.
        val current = _uiState.value
        val swappedText = current.targetText
        val swappedOtherText = current.sourceText

        _uiState.update {
            it.copy(
                languagePair = it.languagePair.swapped(),
                sourceText = swappedText,
                targetText = swappedOtherText,
                // The old selections belonged to the pre-swap text; placing
                // the caret at the end of each swapped string keeps it
                // in-bounds instead of pointing at stale offsets.
                sourceSelection = TextRange(swappedText.length),
                targetSelection = TextRange(swappedOtherText.length),
                // Phase 4.3.3 (Language Detection – Validation &
                // Finalization): a swap moves text between cards, so any
                // existing detection result — which describes "whichever
                // text was last detected" — no longer describes what's
                // actually in either card post-swap. Without this reset,
                // the `init` collector below only calls requestTranslation
                // (and therefore requestDetection, at its top) *if* the
                // post-swap active-side text is non-blank; if it happens
                // to be blank, requestDetection is skipped entirely and
                // this field would keep showing a detection result for
                // text that has since moved to the other card (or is
                // simply gone). Explicit reset here means the field is
                // always correct immediately after a swap, regardless of
                // whether the collector goes on to refresh it.
                inputLanguageDetection = null
            )
        }
        detectionJob?.cancel()
        detectionJob = null

        // Persists the swap and publishes it on languagePair — this
        // ViewModel's own `init` collector picks it up, restarts the
        // domain session for the new pair (see that collector's doc), and
        // re-triggers translation for whichever side is currently active,
        // so no separate requestTranslation() call is needed here.
        languageRepository.swapLanguages()
    }

    /**
     * Fires a detection request for [text], independent of and isolated
     * from [requestTranslation]'s translation call (Phase 4.3.2: Language
     * Detection – Integration & Master Checkpoint).
     *
     * Deliberately its own [Job] rather than a step inside the
     * translation coroutine: translation is the primary pipeline (SRS
     * Principle 1 lineage — "typing/translation always comes first"), so
     * detection must never be able to delay, block, or fail translation.
     * A `try`/`catch` guard mirrors [TranslationCoordinator]'s own
     * "guard every call so an unexpected thrown exception becomes a
     * graceful result, never a crash" convention (SRS §17.3) — today
     * [DetectLanguageUseCase] only ever delegates to
     * [com.nimbuskey.ime.translation.core.UnavailableLanguageDetector],
     * which never throws, but this guard is what keeps that true once a
     * real detector implementation exists.
     *
     * Purely informational as of this phase: the result only updates
     * [TranslationPanelUiState.inputLanguageDetection]. Nothing consumes
     * that field to change [languageRepository]'s selected pair or any
     * other behavior — see that field's own doc for why "automatic
     * language switching" (PRD §6.2.4) is intentionally not implemented
     * here.
     */
    private fun requestDetection(text: String) {
        detectionJob?.cancel()

        if (text.isBlank()) {
            detectionJob = null
            _uiState.update { it.copy(inputLanguageDetection = null) }
            return
        }

        detectionJob = scope.launch {
            val result = try {
                detectLanguageUseCase(text)
            } catch (unexpected: Throwable) {
                LanguageDetectionResult.Unavailable(
                    reason = "Detection threw unexpectedly: ${unexpected.message ?: unexpected::class.simpleName}"
                )
            }
            _uiState.update { it.copy(inputLanguageDetection = result) }
        }
    }

    private fun requestTranslation(text: String, direction: TranslationDirection, debounce: Boolean) {
        // Phase 4.8.1: PRD §9.1/§10.6, SRS §5.7 — belt-and-suspenders
        // guard at the one call site that actually reaches
        // translationCoordinator/the engines. In normal operation this
        // is unreachable while isSecureField is true (openPanel/appendKeystroke
        // already refuse to let text in), but this is the actual
        // "never invoked at all for that field" enforcement point, so it
        // does not rely solely on those upstream guards.
        if (_uiState.value.isSecureField) return
        translationJob?.cancel()
        requestDetection(text)

        if (text.isBlank()) {
            if (direction == TranslationDirection.LEFT_TO_RIGHT) {
                _uiState.update { it.copy(targetRequestState = TranslationRequestState.Idle) }
            } else {
                _uiState.update { it.copy(sourceRequestState = TranslationRequestState.Idle) }
            }
            return
        }

        translationJob = scope.launch {
            if (direction == TranslationDirection.LEFT_TO_RIGHT) {
                _uiState.update { it.copy(targetRequestState = TranslationRequestState.Translating) }
            } else {
                _uiState.update { it.copy(sourceRequestState = TranslationRequestState.Translating) }
            }

            // Bug fix (process-death crash: "Translating..." sticks
            // indefinitely, then the entire IME closes and never
            // returns): this body previously had no try/catch of its
            // own, unlike requestDetection()'s identical-shape coroutine
            // just above, which already guards itself this way. Every
            // layer this call chain passes through (translation engines,
            // TranslationCoordinator, DefaultTranslationRepository) is
            // expected to resolve to a TranslationResult rather than
            // throw, but nothing enforced that for *this* coroutine
            // specifically — if something unexpected still got through,
            // it had nowhere to go but this scope's (previously absent)
            // CoroutineExceptionHandler, which crashes the whole process
            // rather than updating this specific side's UI state. This
            // catch keeps the fix local and specific: whichever side was
            // mid-request settles into a normal, retryable
            // TranslationRequestState.Error instead of hanging on
            // Translating forever or taking the process down with it.
            try {
                if (debounce) {
                    delay(INPUT_DEBOUNCE_MS)
                }

                val pair = _uiState.value.languagePair
                val request = if (direction == TranslationDirection.LEFT_TO_RIGHT) {
                    TranslationRequest(text, pair.source.code, pair.target.code)
                } else {
                    TranslationRequest(text, pair.target.code, pair.source.code)
                }

                // Using session-aware pipeline if available.
                //
                // Bug fix (direction bug — Img 1→2→3: translation only ever
                // flowing EN→NL, editing the Dutch card directly "just sat
                // there"): activeDomainSessionId's session is pinned once,
                // at startDomainSession()/restartDomainSession() time, to
                // languagePair.source -> languagePair.target (e.g. EN->NL)
                // — it is *not* re-pinned every time the user switches which
                // card they're typing in, only on an actual language-pair
                // change. [direction] tells us which card was just edited;
                // when it's RIGHT_TO_LEFT (the target/Dutch card), the
                // session's pinned codes are backwards for this request, so
                // `reversed = true` tells the coordinator to swap them for
                // this call only, without touching the tracked session.
                val sessionId = activeDomainSessionId
                val reversed = direction == TranslationDirection.RIGHT_TO_LEFT
                val result = if (sessionId != null) {
                    translationCoordinator.translateWithSession(sessionId, text, reversed)
                } else {
                    translationCoordinator.translate(request)
                }

                when (result) {
                    is TranslationResult.Success -> {
                        val successState = TranslationRequestState.Success(result.translatedText, result.engineId)
                        if (direction == TranslationDirection.LEFT_TO_RIGHT) {
                            _uiState.update {
                                it.copy(
                                    targetText = result.translatedText,
                                    targetSelection = TextRange(result.translatedText.length),
                                    targetRequestState = successState,
                                    sourceRequestState = TranslationRequestState.Idle
                                )
                            }
                        } else {
                            _uiState.update {
                                it.copy(
                                    sourceText = result.translatedText,
                                    sourceSelection = TextRange(result.translatedText.length),
                                    sourceRequestState = successState,
                                    targetRequestState = TranslationRequestState.Idle
                                )
                            }
                        }
                    }
                    is TranslationResult.Failure -> {
                        val errorState = TranslationRequestState.Error(result.error, result.message)
                        if (direction == TranslationDirection.LEFT_TO_RIGHT) {
                            _uiState.update { it.copy(targetRequestState = errorState, targetText = "", targetSelection = TextRange.Zero) }
                        } else {
                            _uiState.update { it.copy(sourceRequestState = errorState, sourceText = "", sourceSelection = TextRange.Zero) }
                        }
                    }
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (unexpected: Throwable) {
                Log.e("NimbusKey", "Unexpected failure during requestTranslation()", unexpected)
                val errorState = TranslationRequestState.Error(
                    com.nimbuskey.ime.translation.core.TranslationError.ENGINE_FAILURE,
                    unexpected.message ?: "Translation failed unexpectedly."
                )
                if (direction == TranslationDirection.LEFT_TO_RIGHT) {
                    _uiState.update { it.copy(targetRequestState = errorState, targetText = "", targetSelection = TextRange.Zero) }
                } else {
                    _uiState.update { it.copy(sourceRequestState = errorState, sourceText = "", sourceSelection = TextRange.Zero) }
                }
            }
        }
    }

    /**
     * Bug fix (Send should insert the *translation*, not whatever the
     * user is currently typing): this used to key off [TranslationPanelUiState.focusedSide]
     * — the card the cursor is currently sitting in — and send *that*
     * card's own text back out. That's backwards: the card with the
     * cursor is the one the user is actively composing in (the input),
     * and the *other* card is the live translation of it (the output).
     * Send/Insert is meant to commit the finished translation into the
     * host app, so it must always resolve to the output side, never the
     * input side, regardless of which card currently has the cursor.
     *
     * [TranslationPanelUiState.activeDirection] already tracks exactly
     * that: it flips to [TranslationDirection.LEFT_TO_RIGHT] whenever
     * the source (left) card was last edited — meaning the target
     * (right) card holds the translation — and to
     * [TranslationDirection.RIGHT_TO_LEFT] when the reverse is true.
     * Reading it directly (rather than [TranslationPanelUiState.focusedSide],
     * which only reflects *where the cursor is parked* and can lag a tap
     * that moved focus without editing anything) is what makes "send
     * always means send the translation" hold regardless of which card
     * the cursor happens to be sitting in when Send is tapped.
     */
    private var insertionJob: Job? = null

    private fun sendTranslation() {
        // Bug fix (Send producing garbled/duplicated text — e.g. text
        // appearing twice with the first letter missing): nothing was
        // stopping this from firing a second time while a first call's
        // character-by-character insertion coroutine was still running.
        // Two of them racing into the same field at once is exactly what
        // produces that garbled result. A second Send while one is
        // already in progress is now ignored.
        if (insertionJob?.isActive == true) return

        val state = _uiState.value
        // Bug fix (Send inserting the input instead of the translation):
        // this previously keyed off state.focusedSide — whichever card
        // currently has the cursor — with activeDirection only used as a
        // fallback when nothing was focused. That's exactly backwards in
        // the common case: the card the user just tapped/typed into is
        // the *input* they are actively composing (per updateSourceValue/
        // updateTargetValue below, which each set activeDirection the
        // moment their card is edited), not the translation. E.g. paste
        // Dutch -> auto-translates to English -> user edits the English
        // (now focused, and activeDirection flips to RIGHT_TO_LEFT to
        // retranslate it back to Dutch) -> the old focusedSide-based
        // logic would send the just-edited English instead of the fresh
        // Dutch retranslation actually sitting in the other card.
        //
        // activeDirection already tracks exactly which side is the
        // *output* at any given moment (see its own doc, and
        // requestTranslation's direction-to-target-field mapping just
        // above): LEFT_TO_RIGHT means the source card was last edited, so
        // the target card holds the translation; RIGHT_TO_LEFT means the
        // reverse. Reading it directly — unconditionally, not merely as a
        // null-focus fallback — is what makes "Send always means send the
        // current translation output" hold regardless of which card the
        // cursor happens to be sitting in when Send is tapped.
        val textToInsert = if (state.activeDirection == TranslationDirection.LEFT_TO_RIGHT) {
            state.targetText
        } else {
            state.sourceText
        }
        
        if (textToInsert.isNotBlank()) {
            // Simulated Natural Typing Insertion (Phase 5: UX Polish)
            insertionJob = scope.launch {
                textToInsert.forEach { char ->
                    insertionConnector.commitText(char.toString())
                    delay(15) // Brief delay to simulate human typing speed and avoid IPC bottlenecks
                }
            }

            undoExpiryJob?.cancel()
            _uiState.update {
                it.copy(lastInsertion = InsertedTranslation(textToInsert, System.currentTimeMillis()))
            }
            undoExpiryJob = scope.launch {
                delay(UNDO_WINDOW_MS)
                _uiState.update { it.copy(lastInsertion = null) }
            }

            _events.tryEmit(TranslationPanelEvent.TranslationInserted)
        }
    }

    /**
     * Reverses [TranslationPanelUiState.lastInsertion] by deleting exactly
     * as many characters as were inserted, immediately before the current
     * cursor position — the same [KeyboardInputConnector.deleteCharactersBeforeCursor]
     * call Suggestion Strip word-replacement already relies on (Phase 3G),
     * so this introduces no new `InputConnection` capability. A no-op if
     * nothing is currently undoable (window expired, host field changed
     * since insertion per [onHostTextChanged], or nothing was ever
     * inserted this session).
     */
    private fun undoLastInsertion() {
        val insertion = _uiState.value.lastInsertion ?: return
        undoExpiryJob?.cancel()
        undoExpiryJob = null
        insertionConnector.deleteCharactersBeforeCursor(insertion.text.length)
        _uiState.update { it.copy(lastInsertion = null) }
        _events.tryEmit(TranslationPanelEvent.TranslationUndone)
    }
}
