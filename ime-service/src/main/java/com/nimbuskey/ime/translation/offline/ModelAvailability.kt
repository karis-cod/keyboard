package com.nimbuskey.ime.translation.offline

/**
 * States of model availability on the local device (Phase 3B).
 */
enum class ModelAvailability {
    /** Model is downloaded and ready for loading/inference. */
    AVAILABLE,

    /** Model is currently being downloaded. */
    DOWNLOADING,

    /** Model is not present on the device and not being downloaded. */
    NOT_AVAILABLE
}
