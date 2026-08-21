package com.nimbuskey.app

import android.util.Log
import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.nimbuskey.licensing.device.DeviceRegistrationRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application entry point for NimbusKey.
 *
 * Phase 0 shipped this empty (SRS §5.1 onCreate() guidance: "Initialize
 * lightweight, non-blocking singletons only... No network calls.").
 * Implementing [Configuration.Provider] here does not violate that: it
 * only supplies WorkManager's *configuration* (a value object), it does
 * not perform any work or I/O itself — WorkManager's on-demand
 * initialization reads this configuration lazily, the first time
 * [androidx.work.WorkManager.getInstance] is actually called (Phase 3B:
 * [com.nimbuskey.ime.language.pack.LanguagePackManager.download]), not at
 * [onCreate] time.
 *
 * [workerFactory] is [HiltWorkerFactory] so
 * [com.nimbuskey.ime.language.pack.work.LanguagePackDownloadWorker] — the
 * first `@HiltWorker` in this codebase — can receive its `@Inject`
 * constructor dependencies the same way every other Hilt-managed class
 * here does, rather than needing a no-arg constructor WorkManager's
 * default factory would otherwise require. Hilt's [HiltAndroidApp]
 * continues to wire the DI graph root; concrete modules are added as each
 * owning phase introduces them (Track A/B/C, SRS §1.5).
 *
 * Phase 5: also fires [DeviceRegistrationRepository.ensureDeviceRegistered]
 * on every launch (SRS §9.4 step 1, "App first launch →
 * `POST /v1/devices/register`"). This is dispatched on
 * [applicationScope] (`Dispatchers.IO`), not called inline on the main
 * thread — [onCreate] itself performs no network I/O and returns
 * immediately, consistent with this codebase's existing "no blocking
 * calls on the main thread" discipline (SRS §1.4) even though that
 * principle is stated for the IME's `InputConnection` thread rather than
 * `Application.onCreate` specifically. [ensureDeviceRegistered] is itself
 * a no-op network-wise after the first successful registration (only a
 * single local storage read), so this remains a negligible cost on every
 * subsequent launch.
 */
@HiltAndroidApp
class NimbusKeyApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var deviceRegistrationRepository: DeviceRegistrationRepository

    /** App-lifetime coroutine scope. [SupervisorJob] so a failure in one
     * launched task (e.g. device registration failing) can never cancel
     * anything else ever launched on this scope. */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        Log.e("NimbusKeyApp", "NimbusKeyApplication onCreate")

        applicationScope.launch {
            deviceRegistrationRepository.ensureDeviceRegistered()
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
