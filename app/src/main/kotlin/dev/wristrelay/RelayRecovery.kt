package dev.wristrelay

/** One backoff for the listener and the foreground service, which can drop independently. */
internal class RelayRecovery {
    private var attempt = 0

    fun nextDelay(enabled: Boolean, access: Boolean, connected: Boolean, serviceMissing: Boolean = false): Long? {
        if (!enabled || !access || (connected && !serviceMissing)) {
            attempt = 0
            return null
        }
        return when (attempt) {
            0 -> 2_000L
            1 -> 10_000L
            2 -> 60_000L
            else -> 300_000L
        }.also { if (attempt < 3) attempt++ }
    }
}
