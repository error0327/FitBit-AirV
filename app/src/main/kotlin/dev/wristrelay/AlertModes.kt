package dev.wristrelay

import io.flutter.plugin.common.MethodCall

// A colon cannot occur in a package name. Legacy bare packages remain personal only.
internal fun sourceId(packageName: String, workSerial: Long?): String =
    if (workSerial == null) packageName else "$workSerial:$packageName"

internal enum class ProfileTab(val title: String) {
    PERSONAL("Personal"), WORK("Work");

    fun includes(id: String) = (':' in id) == (this == WORK)

    fun sources(installed: Set<String>, modes: AppModes, active: Set<String>?): List<String> =
        (active ?: (installed + modes.allowed)).filter(::includes)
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

    // Use the full profile list even when search or the notification filter hides apps.
    fun bulkChange(tab: ProfileTab, installed: Set<String>): BulkChange? {
        val targets = tab.sources(installed, this, active = null).toSet()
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

internal const val IMPORTANT_PULSES = 10
internal const val PULSE_GAP_MS = 700

internal enum class Pattern {
    NORMAL, IMPORTANT, CALL;

    fun command() = when (this) {
        NORMAL -> MethodCall("tap", null)
        IMPORTANT -> MethodCall("ring", mapOf("pulses" to IMPORTANT_PULSES, "gapMillis" to PULSE_GAP_MS))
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
