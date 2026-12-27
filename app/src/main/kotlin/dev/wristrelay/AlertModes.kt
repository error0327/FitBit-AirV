package dev.wristrelay

import io.flutter.plugin.common.MethodCall

// A colon cannot occur in a package name. Legacy bare packages remain personal only.
internal fun sourceId(packageName: String, workSerial: Long?): String =
    if (workSerial == null) packageName else "$workSerial:$packageName"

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
}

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

/** Bundle overlapping important posts from one app and profile, keeping dismissal per key. */
internal class AlertQueue {
    class Alert(val source: String, val pattern: Pattern) {
        val posts = mutableMapOf<String, Long>()
    }

    private val important = linkedMapOf<String, Alert>()
    private var normal: Alert? = null
    var active: Alert? = null
        private set

    fun post(source: String, key: String, mode: AlertMode, now: Long) {
        val alert = when (mode) {
            AlertMode.OFF -> return
            AlertMode.NORMAL -> Alert(source, Pattern.NORMAL).also { normal = it }
            AlertMode.IMPORTANT -> active?.takeIf { it.source == source && it.posts.isNotEmpty() }
                ?: important.getOrPut(source) { Alert(source, Pattern.IMPORTANT) }
        }
        alert.posts[key] = now
    }

    fun remove(key: String) {
        active?.posts?.remove(key)
        important.values.removeAll { it.posts.remove(key) != null && it.posts.isEmpty() }
        if (normal?.posts?.containsKey(key) == true) normal = null
    }

    fun retain(modes: AppModes) {
        if (normal?.let { modes[it.source] != AlertMode.NORMAL } == true) normal = null
        important.keys.removeAll { modes[it] != AlertMode.IMPORTANT }
        active?.let { if (modes[it.source] != AlertMode.IMPORTANT) it.posts.clear() }
    }

    fun clear() {
        normal = null
        important.clear()
        active?.posts?.clear()
    }

    fun next(now: Long, allowNormal: Boolean): Alert? {
        fun Alert.fresh() = posts.values.any { now - it < 25_000L }
        important.values.removeAll { !it.fresh() }
        val first = important.keys.firstOrNull()
        if (first != null) return important.remove(first).also { active = it }
        if (!allowNormal) return null
        return normal.also { normal = null }?.takeIf { it.fresh() }
    }

    fun hasNormal() = normal != null
    fun shouldStopImportant(calls: RingingCalls) = calls.waiting() || active?.posts?.isEmpty() == true
    fun finished() { active = null }
}
