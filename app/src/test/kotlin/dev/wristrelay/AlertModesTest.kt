package dev.wristrelay

import dev.airpulse.fitbit_air.AirHapticSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertModesTest {
    private val personal = sourceId("org.example.mail", null)
    private val work = sourceId("org.example.mail", 11)
    private val legacy = AppModes(setOf("org.example.mail"), emptySet())
    private val queue = AlertQueue()
    private val calls = RingingCalls()

    @Test fun allowAllEnablesOnePulsePreservesImportantThenDisablesTheWholeTab() {
        val installed = setOf(personal, work, "calendar", "chat")
        val initial = legacy.withMode("chat", AlertMode.IMPORTANT)
            .withMode(work, AlertMode.IMPORTANT)
            .withMode("notification.only", AlertMode.NORMAL)
        val allow = requireNotNull(initial.bulkChange(ProfileTab.PERSONAL, installed))
        assertFalse(allow.disable)
        assertEquals(AlertMode.NORMAL, allow.modes[personal])
        assertEquals(AlertMode.NORMAL, allow.modes["calendar"])
        assertEquals(AlertMode.IMPORTANT, allow.modes["chat"])
        val disable = requireNotNull(allow.modes.bulkChange(ProfileTab.PERSONAL, installed))
        assertTrue(disable.disable)
        assertEquals(AppModes(setOf(work), setOf(work)), disable.modes)
        val again = requireNotNull(disable.modes.bulkChange(ProfileTab.PERSONAL, installed))
        assertFalse(again.disable)
        assertEquals(AlertMode.NORMAL, again.modes["chat"])
        assertEquals(AlertMode.IMPORTANT, again.modes[work])
    }

    @Test fun workBulkActionIsIndependentAndReactsToIndividualModeChanges() {
        val installed = setOf(personal, work)
        val initial = legacy.withMode(work, AlertMode.IMPORTANT)
        val disable = requireNotNull(initial.bulkChange(ProfileTab.WORK, installed))
        assertTrue(disable.disable)
        assertEquals(legacy, disable.modes)
        val allow = requireNotNull(initial.withMode(work, AlertMode.OFF).bulkChange(ProfileTab.WORK, installed))
        assertFalse(allow.disable)
        assertEquals(legacy.withMode(work, AlertMode.NORMAL), allow.modes)
        assertNull(legacy.bulkChange(ProfileTab.WORK, setOf(personal)))
    }

    @Test fun tabsSeparateInstalledAndSavedCopiesAndActiveViewCombinesBoth() {
        val modes = legacy.withMode(work, AlertMode.IMPORTANT)
        val installed = setOf("camera", "11:camera")
        val active = setOf(personal, work)
        assertEquals(setOf("camera", personal), ProfileTab.PERSONAL.sources(installed, modes))
        assertEquals(setOf("11:camera", work), ProfileTab.WORK.sources(installed, modes))
        assertEquals(listOf(work, personal), AppOrder(listOf(work)).sorted(active, modes, naturalOrder()))
        assertEquals(AlertMode.NORMAL, modes[personal])
        assertEquals(AlertMode.IMPORTANT, modes[work])
    }

    @Test fun newlyEnabledFirstAndChangingStrengthKeepsPosition() {
        val ids = listOf("camera", "chat", personal, "alarm", work)
        val initial = legacy.withMode(work, AlertMode.IMPORTANT)
        val order = AppOrder(emptyList())
        assertEquals(listOf(work, personal, "alarm", "camera", "chat"), order.sorted(ids, initial, naturalOrder()))
        val on = initial.withMode("chat", AlertMode.NORMAL)
        val recent = AppOrder(order.updated(on, "chat"))
        val stronger = on.withMode(personal, AlertMode.IMPORTANT)
        assertEquals(listOf("chat", work, personal, "alarm", "camera"), recent.sorted(ids, stronger, naturalOrder()))
        val disabled = stronger.withMode("chat", AlertMode.OFF)
        assertTrue(recent.updated(disabled, null).isEmpty())
        assertEquals(listOf(work, personal, "alarm", "camera", "chat"),
            AppOrder(recent.updated(disabled, null)).sorted(ids, disabled, naturalOrder()))
    }

    @Test fun disableAllOnlyClearsTheSelectedProfilesOrder() {
        val both = legacy.withMode(work, AlertMode.IMPORTANT)
        val order = AppOrder(listOf(personal, work))
        val disabled = requireNotNull(both.bulkChange(ProfileTab.PERSONAL, setOf(personal))).modes
        assertEquals(listOf(work), order.updated(disabled, null))
    }

    @Test fun separateNormalAppsBothGetATurnAfterAnImportantSequence() {
        val modes = legacy.withMode(work, AlertMode.IMPORTANT).withMode("chat", AlertMode.NORMAL)
        queue.post(work, "urgent", modes[work], 0)
        assertEquals(Pattern.IMPORTANT, queue.next(0, true)?.pattern)
        queue.post(personal, "mail", modes[personal], 1_000)
        queue.post("chat", "msg1", modes["chat"], 2_000)
        queue.post("chat", "msg2", modes["chat"], 3_000)
        queue.retain(modes)
        queue.finished()
        assertEquals(personal, queue.next(12_000, true)?.source)
        assertEquals("chat", queue.next(18_000, true)?.source)
        assertNull(queue.next(18_001, true))
    }

    @Test fun normalAppSurvivesAnotherNormalDismissalDuringImportantAlert() {
        val both = legacy.withMode(work, AlertMode.IMPORTANT).withMode("messages", AlertMode.NORMAL)
        queue.post(work, "urgent", both[work], 0)
        assertEquals(Pattern.IMPORTANT, queue.next(1, true)?.pattern)
        queue.post(personal, "mail", both[personal], 100)
        queue.post("messages", "chat", both["messages"], 200)
        queue.remove("chat")
        queue.retain(both)
        queue.finished()
        assertEquals(personal, queue.next(8_000, true)?.source)
    }

    @Test fun choosingImportantKeepsNormalAppsInBothProfiles() {
        val modes = legacy.withMode(work, AlertMode.NORMAL)
            .withMode("messages", AlertMode.IMPORTANT)
            .withMode("calendar", AlertMode.NORMAL)
        assertEquals(AlertMode.NORMAL, modes[personal])
        assertEquals(AlertMode.NORMAL, modes[work])
        assertEquals(AlertMode.NORMAL, modes["calendar"])
        assertEquals(AlertMode.IMPORTANT, modes["messages"])
    }

    @Test fun legacySelectionsOnlyEnablePersonalAndWorkSerialIsNotReused() {
        assertEquals(AlertMode.NORMAL, legacy[personal])
        assertEquals(AlertMode.OFF, legacy[work])
        val modes = legacy.withMode(work, AlertMode.IMPORTANT).withMode(personal, AlertMode.OFF)
        assertEquals(AlertMode.OFF, modes[personal])
        assertEquals(AlertMode.IMPORTANT, modes[work])
        assertEquals(AlertMode.OFF, modes[sourceId("org.example.mail", 12)])
        assertTrue(modes.withMode(work, AlertMode.NORMAL).important.isEmpty())
        assertTrue(modes.withMode(work, AlertMode.OFF).allowed.isEmpty())
    }

    @Test fun normalAndImportantRequestHighWithoutAnExtraLowPulse() {
        val normal = Pattern.NORMAL.command()
        assertEquals("tap", normal.method)
        assertEquals(mapOf("intensity" to 3), normal.arguments)
        val command = Pattern.IMPORTANT.command()
        assertEquals("ring", command.method)
        assertEquals(3, command.argument<Int>("intensity"))
        assertEquals(10, command.argument<Int>("pulses"))
        assertEquals(700, command.argument<Int>("gapMillis"))
        assertEquals(false, command.argument<Boolean>("restoreIntensity"))
    }

    @Test fun pulsesEndAtHighFromEitherStartingStrength() {
        val normal = requireNotNull(Pattern.NORMAL.command().argument<Int>("intensity"))
        val important = requireNotNull(Pattern.IMPORTANT.command().argument<Int>("intensity"))
        val low = AirHapticSettings.write(2)
        val high = AirHapticSettings.write(3)
        assertArrayEquals(high, AirHapticSettings.singleTap(original = 2, target = normal))
        assertArrayEquals(low + high, AirHapticSettings.singleTap(original = 3, target = normal))
        assertArrayEquals(low + high, AirHapticSettings.tap(important))
    }

    @Test fun incomingCallsKeepTheirOwnPatternAndUseCurrentStrength() {
        assertEquals("ring", Pattern.CALL.command().method)
        assertNull(Pattern.CALL.command().argument<Int>("intensity"))
        assertNull(Pattern.CALL.command().argument<Int>("pulses"))
        assertEquals(300_000, Pattern.CALL.command().argument<Int>("maxMillis"))
    }

    @Test fun normalCannotOverwriteImportantEvenDuringCooldown() {
        val modes = legacy.withMode(work, AlertMode.IMPORTANT)
        queue.post(work, "w1", modes[work], 10)
        queue.post(personal, "p1", modes[personal], 20)
        queue.post(personal, "p2", modes[personal], 30)
        queue.retain(modes)
        val next = requireNotNull(queue.next(40, allowNormal = false))
        assertEquals(work, next.source)
        assertEquals(Pattern.IMPORTANT, next.pattern)
        queue.finished()
        assertNull(queue.next(50, allowNormal = false))
        assertEquals(Pattern.NORMAL, queue.next(5100, true)?.pattern)
        assertNull(queue.next(6000, true))
    }

    @Test fun burstsShareOneSequenceAndLastDismissalStopsIt() {
        queue.post(work, "mail", AlertMode.IMPORTANT, 0)
        queue.post(work, "chat", AlertMode.IMPORTANT, 1)
        queue.next(2, true)
        queue.post(work, "chat", AlertMode.IMPORTANT, 3)
        queue.post(work, "new", AlertMode.IMPORTANT, 4)
        queue.remove("mail")
        queue.remove("chat")
        assertFalse(queue.shouldStopImportant(calls))
        queue.remove("new")
        assertTrue(queue.shouldStopImportant(calls))
        queue.finished()
        assertNull(queue.next(100, true))
    }

    @Test fun copiesDoNotMergeOrCancelEachOther() {
        queue.post(personal, "personal", AlertMode.IMPORTANT, 10)
        assertEquals(personal, queue.next(20, true)?.source)
        queue.post(work, "work", AlertMode.IMPORTANT, 30)
        queue.remove("personal")
        assertTrue(queue.shouldStopImportant(calls))
        queue.finished()
        assertEquals(work, queue.next(40, true)?.source)
        assertFalse(queue.shouldStopImportant(calls))
    }

    @Test fun onlyAnAllowedCallInterruptsAnImportantSequence() {
        queue.post(work, "mail", AlertMode.IMPORTANT, 0)
        queue.next(1, true)
        calls.update("call1", work, true)
        calls.retainAllowed(legacy.allowed)
        assertFalse(queue.shouldStopImportant(calls))
        calls.update("call2", personal, true)
        assertTrue(queue.shouldStopImportant(calls))
        assertEquals(personal, calls.takeNext()?.source)
        assertFalse(calls.waiting())
    }

    @Test fun disabledDismissedAndStalePostsNeverStart() {
        queue.post(work, "off", AlertMode.OFF, 0)
        queue.post(work, "dismissed", AlertMode.IMPORTANT, 1)
        queue.remove("dismissed")
        assertNull(queue.next(2, true))
        queue.post(work, "disabled", AlertMode.IMPORTANT, 10)
        queue.retain(legacy)
        assertNull(queue.next(20, true))
        queue.post(work, "stale", AlertMode.IMPORTANT, 30)
        assertNull(queue.next(25_030, true))
    }

    @Test fun pauseDisconnectOrDowngradeStopsOngoingImportantAlert() {
        queue.post(work, "active", AlertMode.IMPORTANT, 0)
        queue.next(1, true)
        queue.retain(legacy.withMode(work, AlertMode.NORMAL))
        assertTrue(queue.shouldStopImportant(calls))
        queue.finished()
        queue.post(work, "new", AlertMode.IMPORTANT, 2)
        queue.next(3, true)
        queue.post(personal, "waiting", AlertMode.NORMAL, 4)
        queue.clear()
        assertTrue(queue.shouldStopImportant(calls))
        queue.finished()
        assertNull(queue.next(5, true))
    }

    @Test fun activeCountsStaySeparateForBothCopies() {
        try {
            ActiveNotificationApps.connect(mapOf("p" to personal, "w" to work))
            ActiveNotificationApps.post("w2", work)
            assertEquals(mapOf(personal to 1, work to 2), ActiveNotificationApps.counts)
            ActiveNotificationApps.remove("p")
            assertEquals(mapOf(work to 2), ActiveNotificationApps.counts)
        } finally {
            ActiveNotificationApps.disconnect()
        }
    }
}
