package dev.wristrelay

import org.junit.Assert.*
import org.junit.Test

class RingingCallsRetryTest {
    private fun calls() = RingingCalls().apply { update("call", "dialer", true) }

    @Test fun retriesAreBoundedAndDelayed() {
        val calls = calls()
        val first = requireNotNull(calls.takeNext(0))
        calls.finish(first, true, 1000)
        assertEquals(6000L, calls.nextRetryAt(1000))
        assertNull(calls.takeNext(5999))
        val second = requireNotNull(calls.takeNext(6000))
        assertSame(first.call, second.call)
        assertEquals(2, second.number)
        assertEquals(first.ringDeadline, second.ringDeadline)
        calls.finish(second, true, 7000)
        assertNull(calls.takeNext(16999))
        val third = requireNotNull(calls.takeNext(17000))
        assertEquals(3, third.number)
        calls.finish(third, true, 18000)
        assertNull(calls.nextRetryAt(18000))
        assertNull(calls.takeNext(30000))
    }

    @Test fun duplicatePostsAndCallbacksCannotResetBudget() {
        val calls = calls()
        val first = requireNotNull(calls.takeNext(0))
        calls.finish(first, true, 1000)
        repeat(100) { calls.update("call", "dialer", true) }
        assertNull(calls.takeNext(5999))
        val second = requireNotNull(calls.takeNext(6000))
        calls.finish(first, true, 7000)
        assertNull(calls.nextRetryAt(7000))
        assertNull(calls.takeNext(20000))
        calls.finish(second, false, 21000)
        assertNull(calls.takeNext(30000))
    }

    @Test fun removalAndReusedKeyIgnoreStaleCallback() {
        val calls = calls()
        val old = requireNotNull(calls.takeNext(0))
        calls.update("call", "dialer", false)
        calls.update("call", "dialer", true)
        val current = requireNotNull(calls.takeNext(1000))
        calls.finish(old, true, 2000)
        assertNotSame(old.call, current.call)
        assertTrue(calls.isRinging(current.call))
        assertNull(calls.nextRetryAt(2000))
        assertNull(calls.takeNext(10000))
    }

    @Test fun endingOrDisablingCallCancelsBackoff() {
        for (cancel in listOf<(RingingCalls) -> Unit>(
            { it.remove("call") }, { it.update("call", "dialer", false) },
            { it.retainAllowed(emptySet()) }, { it.clear() }
        )) {
            val calls = calls()
            val first = requireNotNull(calls.takeNext(0))
            calls.finish(first, true, 1000)
            cancel(calls)
            assertNull(calls.nextRetryAt(1000))
            assertNull(calls.takeNext(6000))
        }
    }

    @Test fun deadlinePreventsLateRetryEvenAfterSleep() {
        val calls = calls()
        calls.finish(requireNotNull(calls.takeNext(0)), true, 1000)
        assertNull(calls.takeNext(45000))
        assertNull(calls.nextRetryAt(45000))
        val late = calls()
        late.finish(requireNotNull(late.takeNext(0)), true, 42000)
        assertNull(late.nextRetryAt(42000))
    }

    @Test fun terminalOutcomeNeverRetries() {
        val calls = calls()
        calls.finish(requireNotNull(calls.takeNext(0)), false, 1000)
        calls.update("call", "dialer", true)
        assertNull(calls.nextRetryAt(1000))
        assertNull(calls.takeNext(10000))
    }

    @Test fun anotherCallCanStartDuringBackoff() {
        val calls = calls()
        calls.finish(requireNotNull(calls.takeNext(0)), true, 1000)
        calls.update("second", "dialer", true)
        assertEquals("second", requireNotNull(calls.takeNext(2000)).call.key)
    }

    @Test fun onlyExplicitTransientErrorsRetry() {
        for (code in listOf("BUSY", "TRACKER_BUSY", "HANDSHAKE_TIMEOUT", "GATT_CONNECT",
            "GATT_DISCONNECTED", "GATT_DISCOVERY", "AIR_NO_REPLY", "RING_CONNECT_TIMEOUT")) {
            assertTrue(code, isRetryableRingError(code))
        }
        for (code in listOf("AIR_NOT_FOUND", "HAPTIC_UNCONFIRMED", "RING_CANCELLED",
            "NATIVE_UNAVAILABLE", "TIMEOUT", "UNKNOWN")) {
            assertFalse(code, isRetryableRingError(code))
        }
    }
}
