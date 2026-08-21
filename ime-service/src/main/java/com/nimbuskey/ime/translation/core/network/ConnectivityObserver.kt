package com.nimbuskey.ime.translation.core.network

import kotlinx.coroutines.flow.StateFlow

/**
 * Observes device connectivity for translation engines (SRS §6.4).
 */
interface ConnectivityObserver {
    /** Whether the device currently has a network with internet
     * capability and validated connectivity. */
    val isOnline: StateFlow<Boolean>
}
