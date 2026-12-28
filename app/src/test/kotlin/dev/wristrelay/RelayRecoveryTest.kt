package dev.wristrelay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelayRecoveryTest {
    @Test fun serviceRetriesEvenWithBoundListenerAndStopsWhenHealthy() {
        val recovery = RelayRecovery()
        assertEquals(2000L, recovery.nextDelay(true, true, connected = true, serviceMissing = true))
        assertEquals(10000L, recovery.nextDelay(true, true, connected = true, serviceMissing = true))
        assertNull(recovery.nextDelay(true, true, connected = true, serviceMissing = false))
        assertEquals(2000L, recovery.nextDelay(true, true, connected = true, serviceMissing = true))
    }

    @Test fun missingServiceCannotRestartAPausedOrRevokedRelay() {
        val recovery = RelayRecovery()
        assertNull(recovery.nextDelay(false, true, connected = true, serviceMissing = true))
        assertNull(recovery.nextDelay(true, false, connected = false, serviceMissing = true))
        assertNull(recovery.nextDelay(true, true, connected = true, serviceMissing = false))
    }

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
