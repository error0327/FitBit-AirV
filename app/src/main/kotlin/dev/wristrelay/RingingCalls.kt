package dev.wristrelay

// Android has used these CallStyle values since API 31, before exposing them in API 34.
private const val CALL_TYPE_UNKNOWN = 0
private const val CALL_TYPE_INCOMING = 1

internal fun isRingingCall(isCall: Boolean, callType: Int, hasFullScreenIntent: Boolean) =
    callType == CALL_TYPE_INCOMING ||
        (callType == CALL_TYPE_UNKNOWN && isCall && hasFullScreenIntent)

/** Tracks one alert per ringing notification, including updates that reuse its key. */
internal class RingingCalls {
    class Call(val key: String, val source: String) {
        var started = false
    }

    private val calls = LinkedHashMap<String, Call>()

    fun update(key: String, source: String, ringing: Boolean) {
        if (ringing) calls.getOrPut(key) { Call(key, source) }
        else remove(key)
    }

    fun remove(key: String) = calls.remove(key) != null

    fun takeNext(): Call? = calls.values.firstOrNull { !it.started }?.also { it.started = true }

    fun waiting() = calls.values.any { !it.started }

    fun isRinging(call: Call) = calls[call.key] === call

    fun retainAllowed(allowed: Set<String>) {
        calls.values.removeAll { it.source !in allowed }
    }

    fun clear() = calls.clear()
}
