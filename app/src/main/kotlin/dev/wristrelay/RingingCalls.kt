package dev.wristrelay

// Android has used these CallStyle values since API 31, before exposing them in API 34.
private const val CALL_TYPE_UNKNOWN = 0
private const val CALL_TYPE_INCOMING = 1

internal fun isRingingCall(isCall: Boolean, callType: Int, hasFullScreenIntent: Boolean) =
    callType == CALL_TYPE_INCOMING ||
        (callType == CALL_TYPE_UNKNOWN && isCall && hasFullScreenIntent)

/** Tracks bounded alert attempts per ringing notification, including updates that reuse its key. */
internal class RingingCalls {
    class Call(val key: String, val packageName: String) {
        internal var attempts = 0
        internal var firstAttemptAt = 0L
        internal var retryAt: Long? = null
        internal var inFlight: Attempt? = null
        internal var completed = false
    }

    class Attempt(val call: Call, val number: Int) {
        val ringDeadline: Long = call.firstAttemptAt + 300_000L
    }

    private val calls = LinkedHashMap<String, Call>()

    fun update(key: String, packageName: String, ringing: Boolean) {
        if (ringing) calls.getOrPut(key) { Call(key, packageName) }
        else remove(key)
    }

    fun remove(key: String) = calls.remove(key) != null

    // Compatibility with existing lifecycle tests.
    fun takeNext(): Call? = takeNext(0L)?.call

    fun takeNext(now: Long): Attempt? {
        val call = calls.values.firstOrNull {
            !it.completed && it.inFlight == null &&
                (it.attempts == 0 || (it.retryAt?.let { due ->
                    now >= due && now < it.firstAttemptAt + 45_000L
                } == true))
        } ?: return null
        if (call.attempts == 0) call.firstAttemptAt = now
        call.retryAt = null
        return Attempt(call, ++call.attempts).also { call.inFlight = it }
    }

    fun finish(attempt: Attempt, retryable: Boolean, now: Long) {
        val call = attempt.call
        if (!isRinging(call) || call.inFlight !== attempt) return
        call.inFlight = null
        val delay = when (call.attempts) {
            1 -> 5_000L
            2 -> 10_000L
            else -> null
        }
        val due = if (retryable && delay != null) now + delay else null
        call.retryAt = due?.takeIf { it < call.firstAttemptAt + 45_000L }
        call.completed = call.retryAt == null
    }

    fun nextRetryAt(now: Long): Long? = calls.values.mapNotNull { call ->
        call.retryAt?.takeIf { now < call.firstAttemptAt + 45_000L }
    }.minOrNull()

    fun isRinging(call: Call) = calls[call.key] === call

    fun retainAllowed(allowed: Set<String>) {
        calls.values.removeAll { it.packageName !in allowed }
    }

    fun clear() = calls.clear()
}
