package dev.wristrelay

import dev.airpulse.fitbit_air.AirHapticSettings
import io.flutter.plugin.common.MethodCall

// A colon cannot occur in a package name. Legacy bare packages remain personal only.
internal fun sourceId(packageName: String, workSerial: Long?): String =
    if (workSerial == null) packageName else "$workSerial:$packageName"

internal enum class ProfileTab(val title: String) {
    PERSONAL("Personal"), WORK("Work");

    fun includes(id: String) = (':' in id) == (this == WORK)

    fun sources(installed: Set<String>, modes: AppModes): Set<String> =
        (installed + modes.allowed).filterTo(mutableSetOf(), ::includes)
}

internal enum class AlertMode(val title: String) {
    OFF("Off"), NORMAL("Normal"), IMPORTANT("Important")
}

internal data class AppModes(val allowed: Set<String>, val important: Set<String>) {
    operator fun get(id: String) = when (id) {
        !in allowed -> AlertMode.OFF
        in important -> AlertMode.IMPORTANT
        else -> AlertMode.NORMAL
    }

    fun withMode(id: String, mode: AlertMode) = AppModes(
        if (mode == AlertMode.OFF) allowed - id else allowed + id,
        if (mode == AlertMode.IMPORTANT) important + id else important - id,
    )

    // Use the full profile list even when search hides apps.
    fun bulkChange(tab: ProfileTab, installed: Set<String>): BulkChange? {
        val targets = tab.sources(installed, this)
        if (targets.isEmpty()) return null
        val off = targets - allowed
        return if (off.isEmpty()) {
            BulkChange(disable = true, AppModes(allowed - targets, important - targets))
        } else {
            BulkChange(disable = false, AppModes(allowed + off, important - off))
        }
    }
}

internal data class BulkChange(val disable: Boolean, val modes: AppModes)

// Only individual activations get a position. Bulk and legacy selections keep label order.
internal class AppOrder(recent: List<String>) {
    private val rank = recent.withIndex().associate { it.value to it.index }

    fun updated(modes: AppModes, activated: String?): List<String> = buildList {
        if (activated != null) add(activated)
        addAll(rank.keys.filter { it in modes.allowed && it != activated })
    }

    fun sorted(ids: Collection<String>, modes: AppModes, byLabel: Comparator<String>): List<String> =
        ids.sortedWith(compareBy<String> { it !in modes.allowed }
            .thenBy { rank[it] ?: Int.MAX_VALUE }
            .then(byLabel)
            .thenBy { it })
}

internal const val IMPORTANT_PULSES = 10
internal const val PULSE_GAP_MS = 700

internal enum class Pattern {
    NORMAL, IMPORTANT, CALL;

    fun command() = when (this) {
        NORMAL -> MethodCall("tap", mapOf("intensity" to AirHapticSettings.HIGH))
        IMPORTANT -> MethodCall("ring", mapOf(
            "intensity" to AirHapticSettings.HIGH,
            "pulses" to IMPORTANT_PULSES,
            "gapMillis" to PULSE_GAP_MS,
            // Restoring Low would trigger another setting change and a possible extra pulse.
            "restoreIntensity" to false,
        ))
        CALL -> MethodCall("ring", mapOf("maxMillis" to 300_000))
    }
}

/** Bundle overlapping posts from one app and profile, keeping dismissal per key. */
internal class AlertQueue {
    class Alert(val source: String, val pattern: Pattern) {
        val posts = mutableMapOf<String, Long>()
    }

    private val important = linkedMapOf<String, Alert>()
    private val normal = linkedMapOf<String, Alert>()
    var active: Alert? = null
        private set

    fun post(source: String, key: String, mode: AlertMode, now: Long) {
        val alert = when (mode) {
            AlertMode.OFF -> return
            AlertMode.NORMAL -> normal.getOrPut(source) { Alert(source, Pattern.NORMAL) }
            AlertMode.IMPORTANT -> active?.takeIf { it.source == source && it.posts.isNotEmpty() }
                ?: important.getOrPut(source) { Alert(source, Pattern.IMPORTANT) }
        }
        alert.posts[key] = now
    }

    fun remove(key: String) {
        active?.posts?.remove(key)
        important.values.removeAll { it.posts.remove(key) != null && it.posts.isEmpty() }
        normal.values.removeAll { it.posts.remove(key) != null && it.posts.isEmpty() }
    }

    fun retain(modes: AppModes) {
        normal.keys.removeAll { modes[it] != AlertMode.NORMAL }
        important.keys.removeAll { modes[it] != AlertMode.IMPORTANT }
        active?.let { if (modes[it.source] != AlertMode.IMPORTANT) it.posts.clear() }
    }

    fun clear() {
        normal.clear()
        important.clear()
        active?.posts?.clear()
    }

    fun next(now: Long, allowNormal: Boolean): Alert? {
        fun Alert.expired(): Boolean {
            posts.values.removeAll { now - it >= 25_000L }
            return posts.isEmpty()
        }
        important.values.removeAll { it.expired() }
        normal.values.removeAll { it.expired() }
        val first = important.keys.firstOrNull()
        if (first != null) return important.remove(first).also { active = it }
        if (!allowNormal) return null
        return normal.keys.firstOrNull()?.let { normal.remove(it) }
    }

    fun hasNormal() = normal.isNotEmpty()
    fun shouldStopImportant(calls: RingingCalls) = calls.waiting() || active?.posts?.isEmpty() == true
    fun finished() { active = null }
}
