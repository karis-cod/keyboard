package com.nimbuskey.app

import android.util.Log
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.nimbuskey.app.settings.SettingsScreen
import com.nimbuskey.designsystem.theme.NimbusKeyTheme
import com.nimbuskey.ime.keyboard.settings.KeyboardPreferencesRepository
import com.nimbuskey.ime.language.LanguageRepository
import com.nimbuskey.ime.language.LanguageSelectionViewModel
import com.nimbuskey.ime.language.pack.LanguagePackManager
import com.nimbuskey.ime.language.pack.ui.LanguagePackListScreen
import com.nimbuskey.ime.language.pack.ui.LanguagePackListViewModel
import com.nimbuskey.ime.language.ui.LanguageSelectionScreen
import com.nimbuskey.licensing.device.DeviceRedemptionApiResult
import com.nimbuskey.licensing.device.DeviceRedemptionRepository
import com.nimbuskey.licensing.device.DeviceState
import com.nimbuskey.licensing.device.DeviceStatusApiResult
import com.nimbuskey.licensing.device.DeviceStatusRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * NimbusKey's single companion-app entry point (launcher activity).
 *
 * Phase 0 shipped this as an inert placeholder purely to produce a
 * runnable, verifiable APK. Phase 1C replaced that placeholder with the
 * real Settings screen (SRS S14.1 "Settings (companion app)", navigation
 * entry point: "App launcher icon") - the roadmap Phase 1 "Settings"
 * deliverable. The full onboarding/Welcome flow (PRD S8.1, S18.1) is a
 * separate, later addition; when it arrives, it becomes the first screen
 * shown, with Settings reachable from within it rather than being replaced
 * by it.
 *
 * Phase 2B-2 scope: adds the Language Selection screen (SRS S14.1
 * "Language Setup / Selection," Android app entry point) as a second
 * in-app destination, reached from Settings' new Language entry card.
 * There is no navigation library wired up in this module yet (the
 * `hilt-navigation-compose` dependency exists for a future
 * `hiltViewModel()` use, not general navigation), so a minimal local
 * [AppDestination] toggle is used here instead of introducing one -
 * consistent with the AI Development Guide's "avoid unnecessary
 * abstractions." A dedicated Navigation Compose graph remains a
 * reasonable later upgrade once more than two destinations exist.
 *
 * [LanguageRepository] is a Hilt [javax.inject.Singleton] shared with
 * `:ime-service` (see [LanguageRepository]'s own doc), so the
 * [LanguageSelectionViewModel] constructed here for the companion-app
 * screen and any future keyboard-side quick-switch surface stay in sync
 * automatically.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var keyboardPreferencesRepository: KeyboardPreferencesRepository

    @Inject
    lateinit var languageRepository: LanguageRepository

    @Inject
    lateinit var languagePackManager: LanguagePackManager

    @Inject
    lateinit var deviceStatusRepository: DeviceStatusRepository

    @Inject
    lateinit var deviceRedemptionRepository: DeviceRedemptionRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.e("NimbusKeyApp", "MainActivity onCreate")
        setContent {
            NimbusKeyTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    var destination by remember { mutableStateOf(AppDestination.SETTINGS) }

                    when (destination) {
                        AppDestination.SETTINGS -> SettingsScreen(
                            preferencesRepository = keyboardPreferencesRepository,
                            onOpenLanguageSelection = { destination = AppDestination.LANGUAGE_SELECTION },
                            onOpenLanguageDownloads = { destination = AppDestination.LANGUAGE_PACKS },
                            onCheckDeviceStatus = ::checkDeviceStatusDebug,
                            onRedeemApprovalCode = ::redeemApprovalCodeDebug
                        )

                        AppDestination.LANGUAGE_SELECTION -> {
                            // Mirrors NimbusKeyImeService.onCreate()/onDestroy()'s
                            // manual construction + onCleared() contract for this
                            // same ViewModel-equivalent shape (SRS S5.1 Engineering
                            // Decision), scoped here to this destination's time in
                            // composition instead of the service's lifetime.
                            val languageSelectionViewModel = remember(languageRepository) {
                                LanguageSelectionViewModel(languageRepository)
                            }
                            DisposableEffect(languageSelectionViewModel) {
                                onDispose { languageSelectionViewModel.onCleared() }
                            }
                            val uiState by languageSelectionViewModel.uiState.collectAsState()

                            LanguageSelectionScreen(
                                uiState = uiState,
                                onAction = languageSelectionViewModel::onAction,
                                onBack = { destination = AppDestination.SETTINGS }
                            )
                        }

                        AppDestination.LANGUAGE_PACKS -> {
                            // Phase 3B: identical manual-ViewModel-lifecycle shape
                            // as LANGUAGE_SELECTION above, for
                            // LanguagePackListViewModel (PRD §18.7).
                            val languagePackListViewModel = remember(languagePackManager) {
                                LanguagePackListViewModel(languagePackManager)
                            }
                            DisposableEffect(languagePackListViewModel) {
                                onDispose { languagePackListViewModel.onCleared() }
                            }
                            val uiState by languagePackListViewModel.uiState.collectAsState()

                            LanguagePackListScreen(
                                uiState = uiState,
                                onAction = languagePackListViewModel::onAction,
                                onBack = { destination = AppDestination.SETTINGS }
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Temporary debug hook for Phase 5b (SRS §9.6/§9.10 status check),
     * wired to a single button in [SettingsScreen] via [onCheckDeviceStatus].
     * Not app UX — just a way to prove [DeviceStatusRepository] returns a
     * real, parsed server response end-to-end. Expected result before any
     * `/redeem` call exists anywhere in this codebase: a genuine
     * `401 UNAUTHENTICATED` [DeviceStatusApiResult.Failure] (see
     * [com.nimbuskey.licensing.device.DeviceStatusApi]'s own doc for why
     * that's correct, not a bug) — this only becomes a real
     * [DeviceStatusApiResult.Success] once a later phase adds the
     * `/redeem` flow and a stored session token to pass in place of the
     * `sessionToken = null` [DeviceStatusRepository.checkStatus] currently
     * always uses.
     */
    private fun checkDeviceStatusDebug() {
        lifecycleScope.launch {
            val message = when (val result = deviceStatusRepository.checkStatus()) {
                null -> "No Device ID stored yet — registration may not have completed."

                is DeviceStatusApiResult.Success -> {
                    val state = DeviceState.fromWire(result.value.state)
                    "Status: $state (raw=\"${result.value.state}\"), " +
                        "lastSyncAt=${result.value.lastSyncAt}"
                }

                is DeviceStatusApiResult.Failure ->
                    "Failed: code=${result.code}, httpCode=${result.httpCode}, " +
                        "message=${result.message}"
            }
            Log.i("DeviceStatusDebug", message)
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Temporary debug hook for Phase 5c (SRS §9.4 step 4, §9.5; PRD
     * §8.12), wired to [SettingsScreen]'s approval-code field + button via
     * [onRedeemApprovalCode]. Proves [DeviceRedemptionRepository] returns
     * a real, parsed server response end-to-end and — on success —
     * persists a session token that [checkDeviceStatusDebug]'s next call
     * will actually use (see [DeviceStatusRepository.checkStatus]'s Phase
     * 5c doc), which is this phase's own required end-to-end proof: a
     * status check after a successful redeem should return a real
     * `ACTIVE` payload instead of a 401.
     */
    private fun redeemApprovalCodeDebug(approvalCode: String) {
        lifecycleScope.launch {
            val message = when (val result = deviceRedemptionRepository.redeem(approvalCode)) {
                null -> "No Device ID stored yet — registration may not have completed."

                is DeviceRedemptionApiResult.Success ->
                    "Redeemed. state=${result.value.state}, expiresIn=${result.value.expiresIn}s. " +
                        "Session token stored — try Check Device Status now."

                is DeviceRedemptionApiResult.Failure ->
                    "Failed: code=${result.code}, httpCode=${result.httpCode}, " +
                        "message=${result.message}"
            }
            Log.i("DeviceRedemptionDebug", message)
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
        }
    }
}

/** The companion app's in-app destinations (Phase 2B-2 Settings/Language
 * Selection; Phase 3B adds LANGUAGE_PACKS, PRD §18.7). */
private enum class AppDestination {
    SETTINGS,
    LANGUAGE_SELECTION,
    LANGUAGE_PACKS
}
