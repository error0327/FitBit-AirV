package dev.wristrelay

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

internal class BackgroundOptions(private val activity: Activity, private val ui: DarkInstrument) {
    private val notificationStatus = ui.label("", 13, ui.muted)
    private val notificationAction = ui.action("Open notification access") { openNotificationAccess() }
    private val batteryStatus = ui.label("", 13, ui.muted)
    private val batteryAction = ui.action("Allow background use") { requestBatteryExemption() }
    private val serviceStatus = ui.label("", 13, ui.muted)
    private val nearbyAction = ui.action("Allow nearby devices") {
        activity.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 7)
    }
    private val showStatus = ui.action("Show relay status notification") {
        if (Build.VERSION.SDK_INT >= 33 &&
            !Preferences.store(activity).getBoolean("asked_status", false)) {
            Preferences.store(activity).edit().putBoolean("asked_status", true).apply()
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 8)
        } else {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
        }
    }

    val view = ui.column().apply {
        addView(ui.label("Notification access", 18, bold = true).asHeading())
        addView(notificationStatus, ui.stacked(3))
        addView(ui.label(activity.getString(R.string.notification_access_description, activity.getText(R.string.app_name)), 14, ui.muted), ui.stacked(6))
        addView(notificationAction, ui.stacked(8))
        addView(View(activity), LinearLayout.LayoutParams(1, ui.dp(14)))
        ui.addDivider(this)
        addView(ui.label("Battery optimization", 18, bold = true).asHeading(), ui.stacked(14))
        addView(batteryStatus, ui.stacked(3))
        addView(ui.label(activity.getString(R.string.battery_settings_description, activity.getText(R.string.app_name)), 14, ui.muted), ui.stacked(6))
        addView(batteryAction, ui.stacked(8))
        addView(ui.action("Open App info") { open(appInfo()) }, ui.stacked(6))
        addView(ui.label("Background relay", 18, bold = true).asHeading(), ui.stacked(14))
        addView(serviceStatus, ui.stacked(3))
        addView(ui.label("The relay runs in the background. Its status notification returns after a swipe. To hide it, turn off the Relay status channel in Android settings.", 14, ui.muted), ui.stacked(6))
        addView(nearbyAction, ui.stacked(8))
        addView(showStatus, ui.stacked(8))
    }

    fun refresh() {
        val notificationGranted = Preferences.hasAccess(activity)
        val enabled = Preferences.enabled(activity)
        notificationStatus.text = when {
            !notificationGranted -> "Access required"
            RelayBackground.connected -> "Access granted · Listener connected"
            enabled -> "Access granted · Reconnecting…"
            else -> "Access granted · Relay paused"
        }
        notificationStatus.setTextColor(if (notificationGranted && RelayBackground.connected) ui.cyan else ui.muted)
        val exempt = activity.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(activity.packageName)
        val restricted = activity.getSystemService(ActivityManager::class.java).isBackgroundRestricted
        batteryStatus.text = when {
            restricted -> "Background use restricted"
            exempt -> "Battery optimization off"
            else -> "Battery optimization on"
        }
        batteryStatus.setTextColor(if (exempt && !restricted) ui.cyan else ui.muted)
        batteryAction.visibility = if (exempt) View.GONE else View.VISIBLE
        serviceStatus.text = when {
            !enabled -> "Paused"
            !notificationGranted -> "Waiting for notification access"
            !hasBluetooth(activity) -> "Waiting for Nearby devices access"
            RelayBackground.running -> "Service running"
            else -> "Service inactive"
        }
        serviceStatus.setTextColor(if (enabled && RelayBackground.running) ui.cyan else ui.muted)
        nearbyAction.visibility = if (hasBluetooth(activity)) View.GONE else View.VISIBLE
        showStatus.visibility = if (activity.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
            View.GONE else View.VISIBLE
    }

    private fun openNotificationAccess() {
        val component = ComponentName(activity, RelayListener::class.java)
        open(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString()),
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
        )
    }

    private fun appInfo() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null))

    // The wearable relay needs to deliver time-sensitive Bluetooth alerts during idle.
    @SuppressLint("BatteryLife")
    private fun requestBatteryExemption() {
        open(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", activity.packageName, null)),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            appInfo(),
        )
    }

    private fun open(vararg destinations: Intent) {
        for (intent in destinations) {
            try {
                activity.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        Toast.makeText(activity, "Android settings are unavailable on this device.", Toast.LENGTH_SHORT).show()
    }

    private fun View.asHeading() = apply { isAccessibilityHeading = true }
}

class BackgroundSettingsActivity : Activity() {
    private lateinit var options: BackgroundOptions
    private lateinit var test: Button
    private lateinit var preview: Button
    private lateinit var testStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = DarkInstrument(this)
        val panel = ui.column().apply { setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(24)) }
        val heading = ui.row()
        heading.addView(ui.label("Settings", 32, bold = true).apply { isAccessibilityHeading = true },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(8) })
        heading.addView(ui.action("Back") { finish() }, LinearLayout.LayoutParams(-2, -2))
        panel.addView(heading, ui.stacked())
        test = ui.action(getText(R.string.test_single), outlined = true) { Pulse.send(this) }
        preview = ui.action(getText(R.string.test_important), tint = ui.amber) { Pulse.preview(this) }
        testStatus = ui.label("", 14, ui.muted).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        panel.addView(ui.card().apply {
            addView(ui.label("Vibration tests", 18, bold = true).apply { isAccessibilityHeading = true })
            addView(ui.label("1× and 10× alerts and tests set your Fitbit to High and leave it there.", 14, ui.muted), ui.stacked(6))
            addView(test, ui.stacked(10))
            addView(preview, ui.stacked(8))
            addView(testStatus, ui.stacked(8))
        }, ui.stacked(16))
        options = BackgroundOptions(this, ui)
        val card = ui.card().apply { addView(options.view, ui.stacked()) }
        panel.addView(card, ui.stacked(16))
        val about = ui.card().apply {
            addView(ui.label("About", 18, bold = true).apply { isAccessibilityHeading = true })
            addView(ui.label("Developed by Obada abu alhiga", 14, ui.muted), ui.stacked(6))
            addView(ui.action("View on GitHub") { openProjectPage() }, ui.stacked(8))
        }
        panel.addView(about, ui.stacked(16))
        setContentView(ui.screen(panel))
    }

    override fun onResume() {
        super.onResume()
        Pulse.observe(::refreshTests)
        refreshTests()
        RelayBackground.onChange = options::refresh
        RelayBackground.sync(this)
        options.refresh()
    }

    override fun onPause() {
        Pulse.observe(null)
        RelayBackground.onChange = null
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        RelayBackground.sync(this)
        options.refresh()
        refreshTests()
    }

    private fun refreshTests() {
        val paired = hasBondedAir(this)
        test.isEnabled = paired && !Pulse.running
        preview.isEnabled = Pulse.previewing || (paired && !Pulse.running)
        preview.setText(if (Pulse.previewing) R.string.stop_preview else R.string.test_important)
        testStatus.text = when {
            Pulse.running -> Pulse.status
            !hasBluetooth(this) -> "Allow nearby devices to test vibrations."
            !paired -> "Pair your Fitbit Air in Google Health to test vibrations."
            else -> Pulse.status
        }
        testStatus.visibility = if (testStatus.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun openProjectPage() {
        val projectPage = Uri.parse("https://github.com/error0327/FitBit-AirV")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, projectPage))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app can open the GitHub link.", Toast.LENGTH_SHORT).show()
        }
    }
}
