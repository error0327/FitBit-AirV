package dev.wristrelay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RingingCallsTest {
    @Test fun ringingCallCanBeStartedOnceAndKeepsRingingAcrossUpdates() {
        val calls = RingingCalls()
        calls.update("call", "dialer", true)
        val ringing = requireNotNull(calls.takeNext())

        calls.update("call", "dialer", true)

        assertTrue(calls.isRinging(ringing))
        assertNull(calls.takeNext())
    }

    @Test fun answeredCallStopsEvenWhenTheNotificationKeyIsReused() {
        val calls = RingingCalls()
        calls.update("call", "dialer", true)
        val ringing = requireNotNull(calls.takeNext())

        calls.update("call", "dialer", false)
        assertFalse(calls.isRinging(ringing))

        calls.update("call", "dialer", true)
        val next = requireNotNull(calls.takeNext())
        assertNotSame(ringing, next)
        assertFalse(calls.isRinging(ringing))
        assertTrue(calls.isRinging(next))
    }

    @Test fun removedCallNeverStartsEvenWhenItWasWaitingForBluetooth() {
        val calls = RingingCalls()
        calls.update("removed", "dialer", true)
        calls.update("still-ringing", "dialer", true)
        calls.remove("removed")
        val next = requireNotNull(calls.takeNext())

        assertEquals("still-ringing", next.key)
    }

    @Test fun disconnectOrDisablingCallSourceClearsCallState() {
        val calls = RingingCalls()
        calls.update("one", "dialer", true)
        val ringing = requireNotNull(calls.takeNext())
        calls.update("two", "other", true)

        calls.retainAllowed(setOf("other"))
        assertFalse(calls.isRinging(ringing))

        calls.clear()
        assertNull(calls.takeNext())
    }

    @Test fun onlyIncomingCallMetadataStartsARepeatedVibration() {
        assertTrue(isRingingCall(isCall = false, callType = 1, hasFullScreenIntent = false))
        assertFalse(isRingingCall(isCall = true, callType = 2, hasFullScreenIntent = true))
        assertFalse(isRingingCall(isCall = true, callType = 3, hasFullScreenIntent = true))
        assertTrue(isRingingCall(isCall = true, callType = 0, hasFullScreenIntent = true))
        assertFalse(isRingingCall(isCall = true, callType = 0, hasFullScreenIntent = false))
        assertFalse(isRingingCall(isCall = false, callType = 0, hasFullScreenIntent = true))
    }
}
