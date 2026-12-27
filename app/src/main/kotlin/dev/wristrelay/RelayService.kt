package dev.wristrelay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.util.Log

private const val TAG = "AirVRelay"
private const val CHANNEL = "relay_status"

private fun Context.canMonitor() = Preferences.enabled(this) && Preferences.hasAccess(this) && hasBluetooth(this)

/** All transitions run on the main thread. Never hold an Activity or listener between retries. */
internal object RelayBackground {
    private val handler = Handler(Looper.getMainLooper())
    private val recovery = RelayRecovery()
    private var retry: Runnable? = null
    var connected = false
        private set
    var running = false
        private set
    var onChange: (() -> Unit)? = null
    var updateNotification: (() -> Unit)? = null

    fun serviceChanged(active: Boolean) {
        running = active
        onChange?.invoke()
    }

    fun listenerChanged(context: Context, connected: Boolean) {
        if (this.connected == connected) return
        this.connected = connected
        Log.i(TAG, if (connected) "Listener connected" else "Listener disconnected")
        sync(context)
        onChange?.invoke()
    }

    fun sync(context: Context) {
        val app = context.applicationContext
        scheduleRecovery(app)
        val service = Intent(app, RelayService::class.java)
        if (!app.canMonitor()) {
            app.stopService(service)
        } else if (running) {
            updateNotification?.invoke()
        } else {
            try {
                app.startForegroundService(service)
            } catch (error: IllegalStateException) {
                // A listener callback can arrive outside Android's foreground start window.
                Log.w(TAG, "Background start deferred until the next eligible start", error)
            } catch (error: SecurityException) {
                Log.w(TAG, "Cannot start Bluetooth relay", error)
            }
        }
    }

    fun scheduleRecovery(app: Context) {
        val enabled = Preferences.enabled(app)
        val access = Preferences.hasAccess(app)
        // Activity resumes and service starts must not postpone an outstanding reconnect.
        if (retry != null && enabled && access && !connected) return
        retry?.let { handler.removeCallbacks(it) }
        retry = null
        val delay = recovery.nextDelay(enabled, access, connected) ?: return
        retry = Runnable {
            retry = null
            if (!Preferences.enabled(app) || !Preferences.hasAccess(app)) {
                sync(app)
                return@Runnable
            }
            if (!connected) {
                try {
                    NotificationListenerService.requestRebind(ComponentName(app, RelayListener::class.java))
                    Log.i(TAG, "Requested listener reconnect")
                } catch (error: SecurityException) {
                    Log.w(TAG, "Listener reconnect unavailable", error)
                }
            }
            scheduleRecovery(app)
        }.also { handler.postDelayed(it, delay) }
    }
}

class RelayStartupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            RelayBackground.sync(context)
        }
    }
}

class RelayService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!canMonitor()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Relay status", NotificationManager.IMPORTANCE_LOW)
            .apply { setShowBadge(false) })
        try {
            startForeground(1, status(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (error: RuntimeException) {
            if (error !is SecurityException && error !is IllegalStateException) throw error
            Log.w(TAG, "Android declined foreground monitoring", error)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        RelayBackground.updateNotification = {
            if (manager.areNotificationsEnabled()) manager.notify(1, status())
        }
        RelayBackground.serviceChanged(true)
        RelayBackground.scheduleRecovery(applicationContext)
        return START_STICKY
    }

    private fun status(): Notification {
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_relay)
            .setContentTitle("FitBit AirV")
            .setContentText(if (RelayBackground.connected) "Listening for selected notifications" else "Reconnecting to Android notifications…")
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        RelayBackground.updateNotification = null
        RelayBackground.serviceChanged(false)
        super.onDestroy()
    }
}
