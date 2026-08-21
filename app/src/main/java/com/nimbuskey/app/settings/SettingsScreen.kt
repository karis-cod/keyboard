package com.nimbuskey.app.settings

import android.content.Context
import android.provider.Settings as SystemSettings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.nimbuskey.app.R
import com.nimbuskey.ime.keyboard.settings.KeyboardPreferences
import com.nimbuskey.ime.keyboard.settings.KeyboardPreferencesRepository

/**
 * Companion-app Settings screen (PRD §6.1.14 Settings, roadmap Phase 1
 * "Settings" deliverable; SRS §14.1 lists this as the `Settings (companion
 * app)` screen, navigation entry point: "App launcher icon").
 *
 * Deliberately scoped to what the keyboard foundation actually has
 * something to configure today:
 * - Keyboard enablement status, with shortcuts into Android's own IME
 *   settings and keyboard picker (there is no NimbusKey-specific
 *   onboarding flow yet — PRD §8.1's full onboarding journey is a later
 *   roadmap phase — so this screen defers to the standard system UI for
 *   the actual enable/activate steps rather than reimplementing them).
 * - The three keyboard preferences [KeyboardPreferencesRepository]
 *   currently exposes (haptic feedback, sound feedback, key preview
 *   popup).
 *
 * Account/authorization status - the remainder of PRD §6.1.14 - is
 * introduced by its own owning phase (Phase 5 Licensing) and is
 * intentionally absent here. Language selection (PRD 6.1.2, 3.17) and
 * language pack / offline model management (PRD §18.7, Phase 3B) are
 * each a dedicated screen
 * (com.nimbuskey.ime.language.ui.LanguageSelectionScreen,
 * com.nimbuskey.ime.language.pack.ui.LanguagePackListScreen); this screen
 * only surfaces their entry points, via onOpenLanguageSelection and
 * onOpenLanguageDownloads.
 */
@Composable
fun SettingsScreen(
    preferencesRepository: KeyboardPreferencesRepository,
    onOpenLanguageSelection: () -> Unit,
    onOpenLanguageDownloads: () -> Unit,
    onCheckDeviceStatus: () -> Unit,
    onRedeemApprovalCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val preferences by preferencesRepository.preferences.collectAsState()
    var approvalCodeInput by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleMedium
        )

        KeyboardStatusCard()

        LanguageEntryCard(onOpenLanguageSelection = onOpenLanguageSelection)

        LanguagePacksEntryCard(onOpenLanguageDownloads = onOpenLanguageDownloads)

        KeyboardPreferencesCard(
            preferences = preferences,
            onHapticFeedbackChanged = preferencesRepository::setHapticFeedbackEnabled,
            onSoundFeedbackChanged = preferencesRepository::setSoundFeedbackEnabled,
            onKeyPreviewPopupChanged = preferencesRepository::setKeyPreviewPopupEnabled,
            onNumberRowChanged = preferencesRepository::setNumberRowEnabled,
            onAutoClipboardChanged = preferencesRepository::setAutoClipboardEnabled,
            onAutoTranslateChanged = preferencesRepository::setAutoTranslateEnabled,
            onSuggestionStripChanged = preferencesRepository::setSuggestionStripEnabled
        )

        // TEMPORARY — Phase 5b debug hook only (SRS §9.6/§9.10). Not a
        // real UX surface; proves DeviceStatusRepository returns a real,
        // parsed server response end-to-end. Raw string literal
        // deliberately, not strings.xml, since this button is expected to
        // be removed once a later phase builds the real Device Approval /
        // Activation screen (PRD §18.9) that supersedes it.
        OutlinedButton(
            onClick = onCheckDeviceStatus,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Debug: Check Device Status")
        }

        // TEMPORARY — Phase 5c debug hook only (SRS §9.4 step 4, §9.5;
        // PRD §8.12). Not the real Device Approval / Activation screen
        // (PRD §18.9) — just enough to prove POST .../redeem works
        // end-to-end and that a subsequent status check picks up the
        // stored session token. Raw string literals deliberately, same
        // reasoning as the button above.
        OutlinedTextField(
            value = approvalCodeInput,
            onValueChange = { approvalCodeInput = it },
            label = { Text("Approval Code") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(
            onClick = { onRedeemApprovalCode(approvalCodeInput) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Debug: Redeem Approval Code")
        }
    }
}

/**
 * Entry point into the Language Downloads / Offline Models screen (PRD
 * §18.7, §5.1 "Language Pack Manager"; SRS §14.1). Mirrors
 * [LanguageEntryCard]'s styling and role exactly, one section below it,
 * since offline-model management is a natural extension of "which
 * languages does NimbusKey translate between" rather than a separate
 * concern.
 */
@Composable
private fun LanguagePacksEntryCard(
    onOpenLanguageDownloads: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_language_packs_heading),
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = stringResource(R.string.settings_language_packs_subtitle),
                style = MaterialTheme.typography.bodyLarge
            )
            OutlinedButton(
                onClick = onOpenLanguageDownloads,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.settings_action_open_language_downloads))
            }
        }
    }
}

/**
 * Entry point into the dedicated Language Selection screen (PRD 6.1.2,
 * 3.17; SRS 14.1 "Language Setup / Selection," navigation entry point:
 * "Settings entry"). Mirrors KeyboardStatusCard/KeyboardPreferencesCard's
 * card styling so the new section reads as a natural part of this screen
 * rather than a bolted-on addition.
 */
@Composable
private fun LanguageEntryCard(
    onOpenLanguageSelection: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_language_heading),
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = stringResource(R.string.settings_language_subtitle),
                style = MaterialTheme.typography.bodyLarge
            )
            OutlinedButton(
                onClick = onOpenLanguageSelection,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.settings_action_open_language_selection))
            }
        }
    }
}

/**
 * Status card showing whether NimbusKey is enabled and/or the active
 * input method, with the two standard Android shortcuts a user needs to
 * fix either state: [SystemSettings.ACTION_INPUT_METHOD_SETTINGS] (enable)
 * and [InputMethodManager.showInputMethodPicker] (switch/activate).
 *
 * Re-checks status whenever the screen resumes (e.g., returning from
 * system Settings after enabling the keyboard), via a
 * [androidx.lifecycle.LifecycleEventObserver] on [Lifecycle.Event.ON_RESUME]
 * — there is no broadcast for "IME enabled," so a resume-triggered
 * re-check is the standard, reliable way to reflect a change the user just
 * made outside the app.
 */
@Composable
private fun KeyboardStatusCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var status by remember { mutableStateOf(readKeyboardStatus(context)) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                status = readKeyboardStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_keyboard_status_heading),
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = stringResource(status.messageRes),
                style = MaterialTheme.typography.bodyLarge
            )

            if (!status.isEnabled) {
                Button(
                    onClick = { context.startActivity(inputMethodSettingsIntent()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.settings_action_enable_keyboard))
                }
            } else if (!status.isDefault) {
                OutlinedButton(
                    onClick = { showInputMethodPicker(context) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.settings_action_switch_keyboard))
                }
            }
        }
    }
}

@Composable
private fun KeyboardPreferencesCard(
    preferences: KeyboardPreferences,
    onHapticFeedbackChanged: (Boolean) -> Unit,
    onSoundFeedbackChanged: (Boolean) -> Unit,
    onKeyPreviewPopupChanged: (Boolean) -> Unit,
    onNumberRowChanged: (Boolean) -> Unit,
    onAutoClipboardChanged: (Boolean) -> Unit,
    onAutoTranslateChanged: (Boolean) -> Unit,
    onSuggestionStripChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.settings_preferences_heading),
                style = MaterialTheme.typography.labelSmall
            )

            Spacer(modifier = Modifier.height(8.dp))

            PreferenceSwitchRow(
                title = stringResource(R.string.settings_pref_haptic_title),
                subtitle = stringResource(R.string.settings_pref_haptic_subtitle),
                checked = preferences.hapticFeedbackEnabled,
                onCheckedChange = onHapticFeedbackChanged
            )
            HorizontalDivider()
            PreferenceSwitchRow(
                title = stringResource(R.string.settings_pref_sound_title),
                subtitle = stringResource(R.string.settings_pref_sound_subtitle),
                checked = preferences.soundFeedbackEnabled,
                onCheckedChange = onSoundFeedbackChanged
            )
            HorizontalDivider()
            PreferenceSwitchRow(
                title = stringResource(R.string.settings_pref_key_preview_title),
                subtitle = stringResource(R.string.settings_pref_key_preview_subtitle),
                checked = preferences.keyPreviewPopupEnabled,
                onCheckedChange = onKeyPreviewPopupChanged
            )
            HorizontalDivider()
            PreferenceSwitchRow(
                title = "Number Row",
                subtitle = "Always show number row above letters",
                checked = preferences.numberRowEnabled,
                onCheckedChange = onNumberRowChanged
            )
            HorizontalDivider()
            PreferenceSwitchRow(
                title = "Auto Clipboard",
                subtitle = "Automatically translate copied text",
                checked = preferences.autoClipboardEnabled,
                onCheckedChange = onAutoClipboardChanged
            )
            HorizontalDivider()
            PreferenceSwitchRow(
                title = "Auto Translate",
                subtitle = "Translate while typing",
                checked = preferences.autoTranslateEnabled,
                onCheckedChange = onAutoTranslateChanged
            )
            HorizontalDivider()
            PreferenceSwitchRow(
                title = "Suggestion Strip",
                subtitle = "Show word suggestions above keys",
                checked = preferences.suggestionStripEnabled,
                onCheckedChange = onSuggestionStripChanged
            )
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Snapshot of NimbusKey's current IME enablement/activation state. */
private data class KeyboardStatus(
    val isEnabled: Boolean,
    val isDefault: Boolean
) {
    val messageRes: Int
        get() = when {
            isDefault -> R.string.settings_keyboard_status_active
            isEnabled -> R.string.settings_keyboard_status_enabled_not_default
            else -> R.string.settings_keyboard_status_not_enabled
        }
}

/**
 * Best-effort read of whether NimbusKey is enabled as an input method and
 * whether it's the currently-active one.
 *
 * [SystemSettings.Secure.DEFAULT_INPUT_METHOD] is a public, unprotected
 * secure setting readable by any app without a special permission; it is
 * wrapped in a try/catch regardless so a platform restriction on a future
 * OS version degrades to "unknown/not default" rather than crashing the
 * Settings screen.
 */
private fun readKeyboardStatus(context: Context): KeyboardStatus {
    val inputMethodManager =
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    val isEnabled = inputMethodManager
        ?.enabledInputMethodList
        ?.any { it.packageName == context.packageName }
        ?: false

    val isDefault = try {
        val currentIme = SystemSettings.Secure.getString(
            context.contentResolver,
            SystemSettings.Secure.DEFAULT_INPUT_METHOD
        )
        currentIme?.startsWith(context.packageName) == true
    } catch (_: SecurityException) {
        false
    }

    return KeyboardStatus(isEnabled = isEnabled, isDefault = isDefault)
}

private fun inputMethodSettingsIntent() =
    android.content.Intent(SystemSettings.ACTION_INPUT_METHOD_SETTINGS)

private fun showInputMethodPicker(context: Context) {
    val inputMethodManager =
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    inputMethodManager?.showInputMethodPicker()
}
