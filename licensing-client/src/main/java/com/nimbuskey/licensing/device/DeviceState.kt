package com.nimbuskey.licensing.device

/**
 * Closed device authorization state (SRS §9.3, matching the server's
 * `devices.state` CHECK constraint, SRS §11.3, exactly) plus [UNKNOWN] for
 * any wire value this client build doesn't recognize — never a crash,
 * never a silent, possibly-wrong fallback to a specific real state.
 *
 * Deliberately public (not `internal`, unlike [DeviceStatusApi] and
 * [DefaultDeviceStatusRepository]): [DeviceStatusRepository.checkStatus]
 * is a public, cross-module contract (`:app` calls it via Hilt injection,
 * exactly like [DeviceRegistrationRepository]), so any type that appears
 * in its result — this one included — has to be visible from `:app` too.
 */
enum class DeviceState {
    PENDING,
    ACTIVE,
    REJECTED,
    EXPIRED,
    REVOKED,
    DISABLED,
    UNKNOWN;

    companion object {
        /** Maps the server's raw wire string (SRS §11.3's exact state
         * names) to [DeviceState], falling back to [UNKNOWN] for anything
         * unrecognized (e.g. a state value added server-side after this
         * client build shipped) rather than throwing. */
        fun fromWire(raw: String): DeviceState =
            entries.firstOrNull { it.name == raw } ?: UNKNOWN
    }
}
