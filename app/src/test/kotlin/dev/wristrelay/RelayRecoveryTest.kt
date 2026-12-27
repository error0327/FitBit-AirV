package dev.wristrelay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelayRecoveryTest {
    @Test fun dropsRetryWithBackoffUntilReconnected() {
        val recovery = RelayRecovery()
        assertEquals(listOf(2000L, 10000L, 60000L, 300000L, 300000L),
            List(5) { recovery.nextDelay(enabled = true, access = true, connected = false) })
        assertNull(recovery.nextDelay(enabled = true, access = true, connected = true))
        assertEquals(2000L, recovery.nextDelay(true, true, false))
    }

    @Test fun pausingOrRevokingAccessCancelsRecovery() {
        val recovery = RelayRecovery()
        recovery.nextDelay(true, true, false)
        assertNull(recovery.nextDelay(enabled = false, access = true, connected = false))
        assertEquals(2000L, recovery.nextDelay(true, true, false))
        assertNull(recovery.nextDelay(enabled = true, access = false, connected = false))
        assertEquals(2000L, recovery.nextDelay(true, true, false))
    }
}
