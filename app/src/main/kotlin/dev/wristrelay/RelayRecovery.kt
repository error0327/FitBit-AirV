package dev.wristrelay

/** Only retry while Android has granted access and the relay is waiting for a listener. */
internal class RelayRecovery {
    private var attempt = 0

    fun nextDelay(enabled: Boolean, access: Boolean, connected: Boolean): Long? {
        if (!enabled || !access || connected) {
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
