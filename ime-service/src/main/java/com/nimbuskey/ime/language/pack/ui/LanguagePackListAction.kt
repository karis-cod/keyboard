package com.nimbuskey.ime.language.pack.ui

/** Every user intent the Language Downloads / Offline Models screen can
 * express (PRD §18.7), mirroring
 * [com.nimbuskey.ime.language.LanguageSelectionAction]'s shape. */
sealed interface LanguagePackListAction {
    data object RefreshCatalogue : LanguagePackListAction
    data class Download(val packId: String) : LanguagePackListAction
    data class Pause(val packId: String) : LanguagePackListAction
    data class Resume(val packId: String) : LanguagePackListAction
    data class Delete(val packId: String) : LanguagePackListAction
}
