package com.nimbuskey.ime.keyboard.settings

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Reads and writes [KeyboardPreferences] to a private
 * [SharedPreferences] file, exposing the current value reactively via
 * [preferences] so consumers never need to poll disk.
 *
 * A single instance is shared, via Hilt's [Singleton] scope, by both the
 * `:app` module's Settings screen (writer) and the `:ime-service` module's
 * [com.nimbuskey.ime.keyboard.KeyboardViewModel] (reader) — both run inside
 * the same installed application process/APK (`:app` depends on
 * `:ime-service`), so they read and write the exact same private
 * SharedPreferences file. No cross-process IPC or backend round-trip is
 * involved; this is on-device only (SRS §13.1 Secure Storage), consistent
 * with PRD §9.1's "local-first processing" principle for anything that
 * does not need to be synced to an organization account.
 *
 * Deliberately plain [SharedPreferences] rather than Jetpack DataStore or
 * Room: three booleans do not warrant a new dependency or a database
 * migration path (AI Development Guide: "Avoid unnecessary abstractions"),
 * and this repository's public surface ([preferences], the three setters)
 * is exactly what a future migration to DataStore would need to preserve —
 * callers are insulated from the storage mechanism either way.
 *
 * Phase 2C-1: also stores the active language pair selection
 * ([languagePairPreference]), on behalf of
 * [com.nimbuskey.ime.language.LanguageRepository] — "the existing
 * preferences repository," per that phase's integration requirement,
 * rather than a second SharedPreferences file. See
 * [LanguagePairPreference]'s doc for why this is a separate flow instead
 * of new fields on [KeyboardPreferences].
 */
@Singleton
class KeyboardPreferencesRepository @Inject constructor(
    @ApplicationContext context: Context
) {

    private val sharedPreferences: SharedPreferences =
        context.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(readFromDisk())

    /** Current keyboard preferences, updated immediately after any setter call. */
    val preferences: StateFlow<KeyboardPreferences> = _preferences.asStateFlow()

    private val _languagePairPreference = MutableStateFlow(readLanguagePairFromDisk())

    /** Current persisted language pair selection (Phase 2C-1), restored
     * from disk at construction time so it is already correct by the time
     * [com.nimbuskey.ime.language.LanguageRepository] reads its initial
     * value — see that class for how "restore on keyboard start" is
     * satisfied. */
    val languagePairPreference: StateFlow<LanguagePairPreference> =
        _languagePairPreference.asStateFlow()

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_HAPTIC_FEEDBACK, enabled).apply()
        _preferences.update { it.copy(hapticFeedbackEnabled = enabled) }
    }

    fun setSoundFeedbackEnabled(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_SOUND_FEEDBACK, enabled).apply()
        _preferences.update { it.copy(soundFeedbackEnabled = enabled) }
    }

    fun setKeyPreviewPopupEnabled(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_KEY_PREVIEW_POPUP, enabled).apply()
        _preferences.update { it.copy(keyPreviewPopupEnabled = enabled) }
    }

    fun setNumberRowEnabled(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_NUMBER_ROW, enabled).apply()
        _preferences.update { it.copy(numberRowEnabled = enabled) }
    }

    fun setAutoClipboardEnabled(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_AUTO_CLIPBOARD, enabled).apply()
        _preferences.update { it.copy(autoClipboardEnabled = enabled) }
    }

    fun setAutoTranslateEnabled(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_AUTO_TRANSLATE, enabled).apply()
        _preferences.update { it.copy(autoTranslateEnabled = enabled) }
    }

    fun setSuggestionStripEnabled(enabled: Boolean) {
        sharedPreferences.edit().putBoolean(KEY_SUGGESTION_STRIP, enabled).apply()
        _preferences.update { it.copy(suggestionStripEnabled = enabled) }
    }

    /**
     * Persists the active source/target language pair (PRD §3.17,
     * §6.1.2), called by [com.nimbuskey.ime.language.LanguageRepository]
     * after every selection/swap so the choice survives process death.
     */
    fun setLanguagePair(sourceLanguageCode: String, targetLanguageCode: String) {
        sharedPreferences.edit()
            .putString(KEY_SOURCE_LANGUAGE_CODE, sourceLanguageCode)
            .putString(KEY_TARGET_LANGUAGE_CODE, targetLanguageCode)
            .apply()
        _languagePairPreference.update {
            LanguagePairPreference(
                sourceLanguageCode = sourceLanguageCode,
                targetLanguageCode = targetLanguageCode
            )
        }
    }

    private fun readLanguagePairFromDisk(): LanguagePairPreference {
        return LanguagePairPreference(
            sourceLanguageCode = sharedPreferences.getString(
                KEY_SOURCE_LANGUAGE_CODE,
                DEFAULT_SOURCE_LANGUAGE_CODE
            ) ?: DEFAULT_SOURCE_LANGUAGE_CODE,
            targetLanguageCode = sharedPreferences.getString(
                KEY_TARGET_LANGUAGE_CODE,
                DEFAULT_TARGET_LANGUAGE_CODE
            ) ?: DEFAULT_TARGET_LANGUAGE_CODE
        )
    }

    private fun readFromDisk(): KeyboardPreferences {
        val defaults = KeyboardPreferences()
        return KeyboardPreferences(
            hapticFeedbackEnabled = sharedPreferences.getBoolean(
                KEY_HAPTIC_FEEDBACK,
                defaults.hapticFeedbackEnabled
            ),
            soundFeedbackEnabled = sharedPreferences.getBoolean(
                KEY_SOUND_FEEDBACK,
                defaults.soundFeedbackEnabled
            ),
            keyPreviewPopupEnabled = sharedPreferences.getBoolean(
                KEY_KEY_PREVIEW_POPUP,
                defaults.keyPreviewPopupEnabled
            ),
            numberRowEnabled = sharedPreferences.getBoolean(
                KEY_NUMBER_ROW,
                defaults.numberRowEnabled
            ),
            autoClipboardEnabled = sharedPreferences.getBoolean(
                KEY_AUTO_CLIPBOARD,
                defaults.autoClipboardEnabled
            ),
            autoTranslateEnabled = sharedPreferences.getBoolean(
                KEY_AUTO_TRANSLATE,
                defaults.autoTranslateEnabled
            ),
            suggestionStripEnabled = sharedPreferences.getBoolean(
                KEY_SUGGESTION_STRIP,
                defaults.suggestionStripEnabled
            )
        )
    }

    private companion object {
        const val PREFS_FILE_NAME = "com.nimbuskey.keyboard_preferences"
        const val KEY_HAPTIC_FEEDBACK = "haptic_feedback_enabled"
        const val KEY_SOUND_FEEDBACK = "sound_feedback_enabled"
        const val KEY_KEY_PREVIEW_POPUP = "key_preview_popup_enabled"
        const val KEY_NUMBER_ROW = "number_row_enabled"
        const val KEY_AUTO_CLIPBOARD = "auto_clipboard_enabled"
        const val KEY_AUTO_TRANSLATE = "auto_translate_enabled"
        const val KEY_SUGGESTION_STRIP = "suggestion_strip_enabled"
        const val KEY_SOURCE_LANGUAGE_CODE = "source_language_code"
        const val KEY_TARGET_LANGUAGE_CODE = "target_language_code"

        // Deliberately literal codes rather than a reference to
        // com.nimbuskey.ime.language.SupportedLanguages.DEFAULT_SOURCE/TARGET:
        // this storage layer does not depend on the `language` package's
        // domain model (see LanguagePairPreference's doc). These must stay
        // in sync with SupportedLanguages.DEFAULT_SOURCE ("en") and
        // DEFAULT_TARGET ("nl") per PRD §3.17.
        const val DEFAULT_SOURCE_LANGUAGE_CODE = "en"
        const val DEFAULT_TARGET_LANGUAGE_CODE = "nl"
    }
}
