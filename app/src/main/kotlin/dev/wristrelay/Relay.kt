package dev.wristrelay

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.airpulse.fitbit_air.FitbitAirPlugin
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

internal object Preferences {
    fun store(context: Context) = context.getSharedPreferences("wrist_relay", Context.MODE_PRIVATE)
    fun enabled(context: Context) = store(context).getBoolean("enabled", true)
    fun allowed(context: Context): Set<String> = store(context).getStringSet("allowed_apps", emptySet()).orEmpty()
    fun setAllowed(context: Context, apps: Set<String>) {
        store(context).edit().putStringSet("allowed_apps", apps).apply()
    }
    fun hasAccess(context: Context) = context.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(context, RelayListener::class.java))
}

internal fun hasBluetooth(context: Context) =
    context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

internal fun hasBondedAir(context: Context): Boolean {
    if (!hasBluetooth(context)) return false
    return try {
        context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty().count {
            it.bondState == BluetoothDevice.BOND_BONDED && it.name in setOf("Google Fitbit Air", "Fitbit Air")
        } == 1
    } catch (_: SecurityException) {
        false
    }
}

internal fun isRetryableRingError(code: String) = code in setOf(
    "BUSY", "TRACKER_BUSY", "HANDSHAKE_TIMEOUT", "GATT_CONNECT",
    "GATT_DISCONNECTED", "GATT_DISCOVERY", "AIR_NO_REPLY", "RING_CONNECT_TIMEOUT",
)

internal object Pulse {
    private const val REST_MILLIS = 5_000L
    private const val EXPIRY_MILLIS = 25_000L
    private data class Pending(val context: Context, val packageName: String, val postedAt: Long)
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Pending? = null
    private val dispatch = Runnable { dispatchPending() }
    private val calls = RingingCalls()
    private var activeCall: RingingCalls.Call? = null
    private var operationToken: Any? = null
    private var callContext: Context? = null

    var running = false
        private set
    var status: String? = null
        private set
    private var lastFinishedAt: Long? = null
    private var transport: FitbitAirPlugin? = null
    private var observer: (() -> Unit)? = null

    fun observe(callback: (() -> Unit)?) {
        observer = callback
    }

    fun enqueue(context: Context, packageName: String) {
        pending = Pending(context.applicationContext, packageName, SystemClock.elapsedRealtime())
        dispatchPending()
    }

    fun updateCall(sbn: StatusBarNotification, context: Context): Boolean {
        val notification = sbn.notification
        // This extra is emitted by CallStyle on Android 12+ and became public in API 34.
        val ringing = isRingingCall(
            isCall = notification.category == Notification.CATEGORY_CALL,
            callType = notification.extras?.getInt("android.callType") ?: 0,
            hasFullScreenIntent = notification.fullScreenIntent != null,
        )
        if (!ringing) return removeCall(sbn.key)
        if (Preferences.enabled(context) && Preferences.hasAccess(context) &&
            sbn.packageName in Preferences.allowed(context)) {
            callContext = context.applicationContext
            calls.update(sbn.key, sbn.packageName, true)
            dispatchPending()
        }
        return true
    }

    fun removeCall(key: String): Boolean {
        if (!calls.remove(key)) return false
        dispatchPending()
        return true
    }

    fun clearCalls() {
        calls.clear()
        callContext = null
        dispatchPending()
    }

    fun updateCallPreferences(context: Context) {
        if (Preferences.enabled(context)) calls.retainAllowed(Preferences.allowed(context))
        else calls.clear()
        dispatchPending()
    }

    private fun stopEndedCall() {
        val call = activeCall ?: return
        if (!calls.isRinging(call)) transport?.stopRing()
    }

    private fun dispatchPending() {
        handler.removeCallbacks(dispatch)
        val context = callContext
        if (context != null) {
            if (!Preferences.enabled(context) || !Preferences.hasAccess(context)) calls.clear()
            else calls.retainAllowed(Preferences.allowed(context))
        }
        stopEndedCall()
        if (running) return
        val now = SystemClock.elapsedRealtime()
        if (context != null) {
            val attempt = calls.takeNext(now)
            if (attempt != null) {
                send(context, attempt)
                return
            }
        }
        var next = calls.nextRetryAt(now)
        val waiting = pending
        if (waiting != null) {
            val expires = waiting.postedAt + EXPIRY_MILLIS
            val ready = lastFinishedAt?.plus(REST_MILLIS) ?: now
            if (now >= expires || !Preferences.enabled(waiting.context) ||
                !Preferences.hasAccess(waiting.context) ||
                waiting.packageName !in Preferences.allowed(waiting.context)) {
                pending = null
            } else if (now >= ready) {
                pending = null
                send(waiting.context)
                return
            } else {
                val wake = minOf(ready, expires)
                next = next?.let { minOf(it, wake) } ?: wake
            }
        }
        next?.let { handler.postDelayed(dispatch, (it - now).coerceAtLeast(0L)) }
    }

    fun send(context: Context) = send(context, null)

    private fun send(context: Context, attempt: RingingCalls.Attempt?) {
        if (running) return
        val call = attempt?.call
        if (!hasBondedAir(context)) {
            status = "No paired Fitbit Air available"
            observer?.invoke()
            if (attempt != null) calls.finish(attempt, false, SystemClock.elapsedRealtime())
            handler.post(dispatch)
            return
        }
        running = true
        activeCall = call
        val token = Any()
        operationToken = token
        status = if (call == null) "Sending vibration…" else "Relaying incoming call…"
        observer?.invoke()
        try {
            val client = transport ?: FitbitAirPlugin().also {
                val messenger = object : BinaryMessenger {}
                it.onAttachedToEngine(FlutterPlugin.FlutterPluginBinding(context.applicationContext, messenger))
                transport = it
            }
            val command = if (call == null) MethodCall("tap", null)
                else MethodCall("ring", mapOf("boundedRelay" to true, "maxMillis" to
                    (requireNotNull(attempt).ringDeadline - SystemClock.elapsedRealtime())
                        .coerceIn(1L, 300_000L).toInt()))
            client.onMethodCall(command, object : MethodChannel.Result {
                override fun success(result: Any?) =
                    finish(token, attempt, if (call == null) "Vibration sent" else "Call alert ended")
                override fun error(code: String, message: String?, details: Any?) {
                    finish(token, attempt, when (code) {
                        "TRACKER_BUSY", "HANDSHAKE_TIMEOUT" -> "Tracker busy or unavailable. Try after Google Health syncs."
                        "AIR_NOT_FOUND" -> "No paired Fitbit Air available"
                        else -> "Vibration could not be verified"
                    }, isRetryableRingError(code))
                }
                override fun notImplemented() = finish(token, attempt, "Vibration unavailable")
            })
        } catch (_: RuntimeException) {
            finish(token, attempt, "Could not start the Bluetooth connection")
        } catch (_: LinkageError) {
            finish(token, attempt, "Bluetooth transport unavailable on this device")
        }
    }

    private fun finish(token: Any, attempt: RingingCalls.Attempt?, message: String, retryable: Boolean = false) {
        if (operationToken !== token) return
        operationToken = null
        val now = SystemClock.elapsedRealtime()
        if (attempt != null) calls.finish(attempt, retryable, now)
        activeCall = null
        running = false
        lastFinishedAt = now
        status = message
        observer?.invoke()
        dispatchPending()
    }
}

class RelayListener : NotificationListenerService() {
    private val seen = LinkedHashMap<String, Long>()
    private val relayPreferences by lazy { Preferences.store(this) }
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "enabled" || key == "allowed_apps" || key == null) {
            Pulse.updateCallPreferences(this)
        }
    }

    override fun onListenerConnected() {
        seen.clear()
        Pulse.clearCalls()
        relayPreferences.registerOnSharedPreferenceChangeListener(preferenceListener)
        val current = activeNotifications.orEmpty().filter { it.user == Process.myUserHandle() }
        current.forEach { remember(it) }
        ActiveNotificationApps.connect(current
            .filter { it.packageName != packageName && !it.isGroupSummary() }
            .associate { it.key to it.packageName })
        current.filter { it.packageName != packageName && !it.isGroupSummary() }
            .forEach { Pulse.updateCall(it, this) }
    }

    override fun onListenerDisconnected() {
        disconnect()
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        relayPreferences.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        Pulse.clearCalls()
        ActiveNotificationApps.disconnect()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.user != Process.myUserHandle() || sbn.packageName == packageName) return
        val notification = sbn.notification
        if (sbn.isGroupSummary()) {
            Pulse.removeCall(sbn.key)
            ActiveNotificationApps.remove(sbn.key)
            return
        }
        ActiveNotificationApps.post(sbn.key, sbn.packageName)
        if (Pulse.updateCall(sbn, this)) {
            remember(sbn)
            return
        }
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0 &&
            notification.category != Notification.CATEGORY_CALL) return
        val previous = remember(sbn)
        if (previous == sbn.postTime || (previous != null &&
            notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)) return
        if (!Preferences.enabled(this) || !Preferences.hasAccess(this)) return
        if (sbn.packageName in Preferences.allowed(this)) Pulse.enqueue(this, sbn.packageName)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.user != Process.myUserHandle()) return
        seen.remove(sbn.key)
        Pulse.removeCall(sbn.key)
        ActiveNotificationApps.remove(sbn.key)
    }

    private fun StatusBarNotification.isGroupSummary() =
        notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

    private fun remember(sbn: StatusBarNotification): Long? {
        val previous = seen.remove(sbn.key)
        seen[sbn.key] = sbn.postTime
        if (seen.size > 512) seen.remove(seen.keys.first())
        return previous
    }
}
