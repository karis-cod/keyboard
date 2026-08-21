package com.nimbuskey.ime

import android.inputmethodservice.InputMethodService
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * [InputMethodService] base class that supplies the three owner interfaces
 * ([LifecycleOwner], [ViewModelStoreOwner], [SavedStateRegistryOwner]) a
 * Jetpack Compose `ComposeView` requires before `setContent()` can be
 * called safely.
 *
 * An `InputMethodService` is a plain [android.app.Service] — unlike
 * `ComponentActivity` or `Fragment`, the framework does not provide these
 * owners for it. This class is pure infrastructure plumbing (SRS Appendix
 * A: "infrastructure adapters... should remain in distinct layers" from
 * UI/business logic), kept separate from [NimbusKeyImeService] so that
 * class can focus on IME behavior (SRS §5.1).
 *
 * ### Lifecycle state model (Keyboard Half-Height Bug fix)
 *
 * Compose's `ComposeView` drives its recomposition through a
 * *lifecycle-aware* `Recomposer` (`createLifecycleAwareWindowRecomposer`,
 * used internally by `AndroidComposeView`/`ViewTreeLifecycleOwner`): that
 * recomposer's frame clock — the thing that actually lets Compose run an
 * initial composition and *measure/lay out* real content — stays paused
 * for as long as the tree's [Lifecycle] state is below [Lifecycle.State.STARTED].
 * Composition, measurement, and layout for a `ComposeView` simply do not
 * happen while its `ViewTreeLifecycleOwner` reports CREATED or lower.
 *
 * The previous version of this class only ever reached STARTED/RESUMED
 * inside [onWindowShown] — i.e. at essentially the same instant the IME
 * window becomes visible on screen. That created a race: the window's
 * very first visible frame could be drawn using whatever (collapsed /
 * default / previous) height the `ComposeView` had *before* Compose was
 * allowed to compose its real content, because Compose's first real
 * layout pass could only start after (and therefore, for at least one
 * frame, strictly later than) the moment the window was already shown.
 * The keyboard would visibly render at less than full height and only
 * "snap" to the correct height once *some* later, unrelated recomposition
 * (e.g. the `KeyboardUiState` change fired by the user's first keypress)
 * forced a fresh measure/layout pass. [NimbusKeyImeService.onWindowHidden]
 * additionally used to drop the lifecycle all the way to STOPPED, so this
 * exact race re-occurred on *every* subsequent keyboard show, not only
 * the first one after process start — matching the "sometimes" in the bug
 * report.
 *
 * The fix: reach [Lifecycle.State.STARTED] as soon as the service exists,
 * in [onCreate] — well before [NimbusKeyImeService.onCreateInputView] even
 * constructs the `ComposeView`, and long before any window is shown — so
 * Compose has multiple full frames to compose, measure, and lay out the
 * real keyboard content (including the `WindowInsets`-driven bottom
 * spacer) while the window is still off-screen. The lifecycle is then
 * never dropped back below STARTED for the lifetime of the service;
 * [onWindowShown]/[onWindowHidden] only toggle between STARTED and
 * RESUMED, which does not gate Compose's ability to compose/measure at
 * all — it only signals "visible and interactive" vs. "visible-capable
 * but not the active window" the way `Activity.onResume()`/`onPause()`
 * would. This keeps the already-composed, correctly-measured keyboard
 * content intact across every hide/show cycle, not just the first one,
 * closing the bug for the initial open *and* every re-open.
 *
 * - `onCreate()`         -> CREATED, then STARTED (Compose may now compose/measure)
 * - `onWindowShown()`    -> RESUMED (keyboard is visible/interactive)
 * - `onWindowHidden()`   -> back to STARTED (composition/measured layout preserved)
 * - `onDestroy()`        -> STOPPED, then DESTROYED; the [ViewModelStore] is cleared
 */
abstract class LifecycleInputMethodService :
    InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val viewModelStore: ViewModelStore = ViewModelStore()

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override fun onInitializeInterface() {
        super.onInitializeInterface()
        // Ensure owners are set if the interface is re-initialized.
        window?.window?.decorView?.let { decorView ->
            decorView.setViewTreeLifecycleOwner(this)
            decorView.setViewTreeViewModelStoreOwner(this)
            decorView.setViewTreeSavedStateRegistryOwner(this)
            // Phase 4.8.2: force an inset application on the window root
            // so WindowInsets.navigationBars is populated during the very
            // first measure pass (3-button navigation fix).
            decorView.requestApplyInsets()
        }
    }

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        // Keyboard Half-Height Bug fix: reach STARTED immediately, here in
        // onCreate() — before onCreateInputView() creates the ComposeView
        // and long before any window is shown — rather than waiting for
        // onWindowShown(). STARTED is the exact threshold Compose's
        // lifecycle-aware Recomposer requires to run composition/
        // measurement/layout at all (see class doc above); reaching it
        // this early guarantees the keyboard's real content — and
        // therefore its real, final height — is already composed and
        // measured well before the IME window is ever painted on screen,
        // instead of racing the window's first visible frame.
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)

        // Ensure the IME window root has the required owners as soon as it exists.
        window?.window?.decorView?.let { decorView ->
            decorView.setViewTreeLifecycleOwner(this)
            decorView.setViewTreeViewModelStoreOwner(this)
            decorView.setViewTreeSavedStateRegistryOwner(this)
            // Phase 4.8.2: trigger inset dispatch early (see class doc).
            decorView.requestApplyInsets()
        }
    }

    override fun onWindowShown() {
        // Phase 3B Fix: Compose requires the Lifecycle/ViewModel/SavedState
        // owners to be discoverable from the window's root (DecorView), not
        // just from the specific ComposeView returned by onCreateInputView.
        // Without this, Popup/Dialog/Tooltips inside Compose throw
        // IllegalStateException: ViewTreeLifecycleOwner not found.
        window?.window?.decorView?.let { decorView ->
            decorView.setViewTreeLifecycleOwner(this)
            decorView.setViewTreeViewModelStoreOwner(this)
            decorView.setViewTreeSavedStateRegistryOwner(this)
            // Phase 4.8.2: ensure insets are correctly dispatched as the
            // window becomes visible.
            decorView.requestApplyInsets()
        }

        super.onWindowShown()
        // Keyboard Half-Height Bug fix: STARTED is already reached in
        // onCreate() (see class doc), so by the time the window is shown
        // here, Compose has already had multiple frames to compose and
        // measure the keyboard's real, final-height content — the window
        // is shown with the correct height from its very first visible
        // frame. Only move up to RESUMED here (guarded, since this can be
        // called again after onWindowHidden()'s partial pause below); no
        // ON_START call is needed or issued on repeat shows.
        if (!lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            // Defensive fallback only — should be unreachable, since
            // onCreate() always reaches STARTED first and this class
            // never drops the lifecycle below STARTED again until
            // onDestroy(). Kept so a future refactor can't silently
            // reintroduce the original race without at least still being
            // functionally correct (composition would simply run late
            // again, exactly like the pre-fix behavior).
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }
        if (!lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
    }

    override fun onWindowHidden() {
        // Keyboard Half-Height Bug fix: only pause back down to STARTED,
        // never STOP. Dropping to STOPPED (the previous behavior) tears
        // down Compose's ability to recompose until the lifecycle reaches
        // STARTED again, which used to happen inside onWindowShown() —
        // i.e. right as the window becomes visible again — reproducing
        // the exact same "content not composed yet" race described in the
        // class doc on every subsequent keyboard open, not only the very
        // first one. Staying at STARTED keeps the already-composed,
        // already-measured keyboard content intact across hide/show
        // cycles, so every re-open also renders at full height on its
        // first visible frame.
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        super.onWindowHidden()
    }

    override fun onUnbindInput() {
        super.onUnbindInput()
        // Keyboard Half-Height Bug fix: previously forced the lifecycle
        // down to STOPPED here whenever it was still >= STARTED. That
        // reintroduced the same composition race this fix closes (see
        // onWindowHidden()'s doc) on the next input binding, since input
        // unbinding routinely happens between field switches / app
        // switches while the keyboard itself stays conceptually "ready".
        // No lifecycle transition is needed here any more: onWindowHidden()
        // already parks the lifecycle at STARTED whenever the window
        // actually stops being visible, which is the correct signal for
        // this class's purposes, and onDestroy() handles final teardown.
    }

    override fun onDestroy() {
        // Unwind through any state the lifecycle is currently in before
        // dispatching ON_DESTROY, since LifecycleRegistry only allows one
        // state transition per event and onDestroy() may legitimately be
        // called while still RESUMED or STARTED (this class no longer
        // guarantees onWindowHidden() ran first — see onUnbindInput()).
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        viewModelStore.clear()
        super.onDestroy()
    }
}
