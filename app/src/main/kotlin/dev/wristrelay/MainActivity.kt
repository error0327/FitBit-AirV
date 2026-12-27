package dev.wristrelay

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var ui: DarkInstrument
    private lateinit var allowedApps: AllowedAppsPanel
    private lateinit var trackerStatus: TextView
    private lateinit var bluetooth: Button
    private var setupDialog: AlertDialog? = null
    private var setupOptions: BackgroundOptions? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = DarkInstrument(this)
        val panel = ui.column()
        val heading = ui.row()
        heading.addView(ui.label(getText(R.string.app_name), 23, bold = true).apply { isAccessibilityHeading = true },
            LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_settings)
            contentDescription = "Settings"
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { startActivity(Intent(this@MainActivity, BackgroundSettingsActivity::class.java)) }
        }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
        panel.setPaddingRelative(ui.dp(6), ui.dp(6), 0, ui.dp(12))
        panel.addView(heading, ui.stacked())
        panel.addView(trackerPanel(), ui.stacked(5))
        bluetooth = ui.action("Allow nearby devices") { requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 7) }
        panel.addView(bluetooth, ui.stacked(6))
        allowedApps = AllowedAppsPanel(this, ui, panel)
        setContentView(ui.insetScreen(allowedApps.view))
    }

    private fun trackerPanel() = ui.row().apply {
        val picture = ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.fitbit_air_status)
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(picture, LinearLayout.LayoutParams(ui.dp(42), ui.dp(52)).apply { marginEnd = ui.dp(6) })
        val deviceDetails = ui.column()
        deviceDetails.addView(ui.label("Fitbit Air", 16, bold = true))
        trackerStatus = ui.label("", 12, ui.muted)
        deviceDetails.addView(trackerStatus, ui.stacked(2))
        addView(deviceDetails, LinearLayout.LayoutParams(0, -2, 1f))
        addView(ui.toggle("Relay notifications", Preferences.enabled(this@MainActivity)) { value ->
            Preferences.store(this@MainActivity).edit().putBoolean("enabled", value).apply()
            RelayBackground.sync(this@MainActivity)
        }.apply {
            textSize = 13f
            switchPadding = ui.dp(8)
            maxWidth = ui.dp(180)
        })
    }

    override fun onResume() {
        super.onResume()
        RelayBackground.onChange = { setupOptions?.refresh() }
        RelayBackground.sync(this)
        allowedApps.resume()
        showSetup()
        showBackgroundSetup()
    }

    override fun onPause() {
        RelayBackground.onChange = null
        allowedApps.pause()
        super.onPause()
    }

    override fun onDestroy() {
        setupDialog?.dismiss()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        RelayBackground.sync(this)
        setupOptions?.refresh()
        showSetup()
    }

    private fun showBackgroundSetup() {
        setupOptions?.let {
            it.refresh()
            return
        }
        if (Preferences.store(this).getBoolean("background_setup_v2_seen", false)) return
        val options = BackgroundOptions(this, ui)
        setupOptions = options
        options.refresh()
        val scroll = ScrollView(this).apply {
            options.view.setPadding(ui.dp(24), ui.dp(12), ui.dp(24), ui.dp(8))
            addView(options.view)
        }
        setupDialog = AlertDialog.Builder(this)
            .setTitle("Set up background alerts")
            .setView(scroll)
            .setPositiveButton("Done") { _, _ -> finishBackgroundSetup() }
            .setOnCancelListener { finishBackgroundSetup() }
            .setOnDismissListener {
                setupOptions = null
                setupDialog = null
            }
            .show()
    }

    private fun finishBackgroundSetup() {
        Preferences.store(this).edit().putBoolean("background_setup_v2_seen", true).apply()
    }

    private fun showSetup() {
        val nearby = hasBluetooth(this)
        val paired = hasBondedAir(this)
        bluetooth.visibility = if (nearby) View.GONE else View.VISIBLE
        trackerStatus.text = when {
            paired -> "Paired"
            !nearby -> "Access required"
            else -> "Pair in Google Health"
        }
        trackerStatus.setTextColor(if (paired) ui.cyan else ui.muted)
    }
}
