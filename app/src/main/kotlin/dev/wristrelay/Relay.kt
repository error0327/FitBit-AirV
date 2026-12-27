package dev.wristrelay

import android.Manifest
import android.app.Notification
import android.app.Application
import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.airpulse.fitbit_air.FitbitAirPlugin
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel

internal object Preferences {
    fun store(context: Context) = context.getSharedPreferences("wrist_relay", Context.MODE_PRIVATE)
    fun enabled(context: Context) = store(context).getBoolean("enabled", true)
    fun modes(context: Context) = store(context).let {
        AppModes(it.getStringSet("allowed_apps", emptySet()).orEmpty(),
            it.getStringSet("important_apps", emptySet()).orEmpty())
    }
    fun appOrder(context: Context) = AppOrder(
        store(context).getString("activation_order", null).orEmpty().split(',').filter { it.isNotEmpty() }
    )
    fun setModes(context: Context, modes: AppModes, activated: String? = null) {
        store(context).edit().putStringSet("allowed_apps", modes.allowed)
            .putStringSet("important_apps", modes.important)
            .putString("activation_order", appOrder(context).updated(modes, activated).joinToString(","))
            .apply()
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

internal object Pulse {
    private const val REST_MILLIS = 5_000L
    private val handler = Handler(Looper.getMainLooper())
    private val queue = AlertQueue()
    private val dispatch = Runnable { dispatchPending() }
    private val calls = RingingCalls()
    private var activeCall: RingingCalls.Call? = null
    private var app: Application? = null
    private var pattern: Pattern? = null
    private var stopping = false
    val running get() = pattern != null
    val previewing get() = pattern == Pattern.IMPORTANT && queue.active == null
    var status: String? = null
        private set
    private var lastFinishedAt: Long? = null
    private var transport: FitbitAirPlugin? = null
    private var observer: (() -> Unit)? = null

    fun observe(callback: (() -> Unit)?) {
        observer = callback
    }

    fun enqueue(context: Context, source: String, key: String) {
        val mode = Preferences.modes(context)[source]
        if (mode == AlertMode.OFF) return
        app = context.applicationContext as Application
        queue.post(source, key, mode, SystemClock.elapsedRealtime())
        dispatchPending()
    }

    fun updateCall(sbn: StatusBarNotification, context: Context, source: String): Boolean {
        val notification = sbn.notification
        val ringing = isRingingCall(
            isCall = notification.category == Notification.CATEGORY_CALL,
            callType = notification.extras?.getInt("android.callType") ?: 0,
            hasFullScreenIntent = notification.fullScreenIntent != null,
        )
        if (!ringing) {
            if (!calls.remove(sbn.key)) return false
            dispatchPending()
            return true
        }
        queue.remove(sbn.key)
        if (Preferences.enabled(context) && Preferences.hasAccess(context) &&
            source in Preferences.modes(context).allowed) {
            app = context.applicationContext as Application
            calls.update(sbn.key, source, true)
        }
        dispatchPending()
        return true
    }

    fun remove(key: String) {
        calls.remove(key)
        queue.remove(key)
        dispatchPending()
    }

    fun clear() {
        calls.clear()
        queue.clear()
        app = null
        dispatchPending()
    }

    fun preferencesChanged(context: Context) {
        if (!Preferences.enabled(context)) {
            clear()
            if (previewing) stopRing()
        } else dispatchPending()
    }

    fun preview(context: Context) {
        if (previewing) stopRing()
        else if (!running) send(context, Pattern.IMPORTANT)
    }

    private fun stopRing() {
        if (stopping) return
        stopping = true
        transport?.stopRing()
    }

    private fun dispatchPending() {
        handler.removeCallbacks(dispatch)
        val context = app
        if (context != null) {
            if (!Preferences.enabled(context) || !Preferences.hasAccess(context)) {
                queue.clear()
                calls.clear()
            } else {
                val modes = Preferences.modes(context)
                calls.retainAllowed(modes.allowed)
                queue.retain(modes)
            }
        }
        if (activeCall?.let { !calls.isRinging(it) } == true ||
            (pattern == Pattern.IMPORTANT && queue.shouldStopImportant(calls))) {
            stopRing()
        }
        if (running || context == null) return
        val call = calls.takeNext()
        if (call != null) {
            activeCall = call
            send(context, Pattern.CALL)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val delay = lastFinishedAt?.let { REST_MILLIS - (now - it) } ?: 0
        val alert = queue.next(now, allowNormal = delay <= 0)
        if (alert != null) send(context, alert.pattern)
        else if (queue.hasNormal()) handler.postDelayed(dispatch, delay)
    }

    fun send(context: Context) = send(context, Pattern.NORMAL)

    private fun send(context: Context, requested: Pattern) {
        if (running) return
        if (!hasBondedAir(context)) {
            activeCall = null
            queue.finished()
            status = "No paired Fitbit Air available"
            observer?.invoke()
            handler.post(dispatch)
            return
        }
        pattern = requested
        status = when (requested) {
            Pattern.NORMAL -> "Sending vibration…"
            Pattern.IMPORTANT -> "Sending 10 vibrations…"
            Pattern.CALL -> "Relaying incoming call…"
        }
        observer?.invoke()
        try {
            val client = transport ?: FitbitAirPlugin().also {
                val messenger = object : BinaryMessenger {}
                it.onAttachedToEngine(FlutterPlugin.FlutterPluginBinding(context.applicationContext, messenger))
                transport = it
            }
            client.onMethodCall(requested.command(), object : MethodChannel.Result {
                override fun success(result: Any?) {
                    val pulses = (result as? Map<*, *>)?.get("pulses") as? Int
                    finish(when {
                        stopping -> "Alert stopped"
                        requested == Pattern.CALL -> "Call alert ended"
                        requested == Pattern.NORMAL -> "Vibration sent"
                        pulses == null -> "Vibrations could not be verified"
                        else -> "$pulses of $IMPORTANT_PULSES vibrations confirmed"
                    })
                }
                override fun error(code: String, message: String?, details: Any?) {
                    finish(when (code) {
                        "TRACKER_BUSY", "HANDSHAKE_TIMEOUT" -> "Tracker busy or unavailable. Try after Google Health syncs."
                        "AIR_NOT_FOUND" -> "No paired Fitbit Air available"
                        else -> "Vibration could not be verified"
                    })
                }
                override fun notImplemented() = finish("Vibration unavailable")
            })
        } catch (_: RuntimeException) {
            finish("Could not start the Bluetooth connection")
        } catch (_: LinkageError) {
            finish("Bluetooth transport unavailable on this device")
        }
    }

    private fun finish(message: String) {
        activeCall = null
        pattern = null
        stopping = false
        queue.finished()
        lastFinishedAt = SystemClock.elapsedRealtime()
        status = message
        observer?.invoke()
        dispatchPending()
    }
}

class RelayListener : NotificationListenerService() {
    private val profiles by lazy { AppProfiles(this) }
    private val seen = LinkedHashMap<String, Long>()
    private val relayPreferences by lazy { Preferences.store(this) }
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "enabled" || key == "allowed_apps" || key == "important_apps" || key == null) {
            Pulse.preferencesChanged(this)
        }
    }

    override fun onListenerConnected() {
        seen.clear()
        Pulse.clear()
        relayPreferences.registerOnSharedPreferenceChangeListener(preferenceListener)
        val current = activeNotifications.orEmpty().mapNotNull { sbn ->
            if (sbn.packageName == packageName || sbn.isGroupSummary()) return@mapNotNull null
            val profile = profiles.resolve(sbn.user) ?: return@mapNotNull null
            remember(sbn)
            sbn to profile.id(sbn.packageName)
        }
        ActiveNotificationApps.connect(current.associate { (sbn, source) -> sbn.key to source })
        RelayBackground.listenerChanged(this, connected = true)
        current.forEach { (sbn, source) -> Pulse.updateCall(sbn, this, source) }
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
        Pulse.clear()
        ActiveNotificationApps.disconnect()
        RelayBackground.listenerChanged(this, connected = false)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val source = profiles.resolve(sbn.user)?.id(sbn.packageName) ?: return
        val notification = sbn.notification
        if (sbn.isGroupSummary()) {
            Pulse.remove(sbn.key)
            ActiveNotificationApps.remove(sbn.key)
            return
        }
        ActiveNotificationApps.post(sbn.key, source)
        if (Pulse.updateCall(sbn, this, source)) {
            remember(sbn)
            return
        }
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0 &&
            notification.category != Notification.CATEGORY_CALL) return
        val previous = remember(sbn)
        if (previous == sbn.postTime || (previous != null &&
            notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)) return
        if (!Preferences.enabled(this) || !Preferences.hasAccess(this)) return
        Pulse.enqueue(this, source, sbn.key)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        seen.remove(sbn.key)
        Pulse.remove(sbn.key)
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
