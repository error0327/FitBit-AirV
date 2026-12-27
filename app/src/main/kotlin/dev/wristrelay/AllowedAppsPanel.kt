package dev.wristrelay

import android.app.AlertDialog
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import java.text.Collator

internal class AllowedAppsPanel(private val context: Context, private val ui: DarkInstrument) {
    private data class App(val id: String, val label: String, val activity: LauncherActivityInfo? = null) {
        val work get() = ':' in id
        val profile get() = if (work) "Work" else "Personal"
    }

    private val profiles = AppProfiles(context)
    private val importantRows = ui.column()
    private val rows = ui.column()
    private val count = ui.label("", 13, ui.muted)
    private val preferences = Preferences.store(context)
    private val collator = Collator.getInstance()
    private var installed = emptyMap<String, App>()
    private val icons = mutableMapOf<String, Drawable>()
    private var query = ""
    private var activeOnly = preferences.getBoolean("active_notifications_filter", false)
    private val preview = ui.action("Preview", tint = ui.amber) { Pulse.preview(context) }
    private val allowAll = ui.action("Allow all") {
        val current = Preferences.modes(context)
        val personal = installed.values.filterNot { it.work }.map { it.id }
        Preferences.setModes(context, current.copy(allowed = current.allowed + personal))
        showApps()
    }

    private fun heading(title: String, detail: View, action: View) = ui.row().apply {
        val titles = ui.column()
        titles.addView(ui.label(title, 22, bold = true).apply { isAccessibilityHeading = true })
        titles.addView(detail)
        addView(titles, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(8) })
        addView(action)
    }

    val view = ui.column().apply {
        addView(ui.card().apply {
            addView(heading("Important apps", ui.label("10 vibrations in a row", 13, ui.muted), preview))
            val wave = ui.row().apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                repeat(IMPORTANT_PULSES) {
                    addView(ImageView(context).apply {
                        setImageResource(R.drawable.ic_pulse)
                        scaleType = ImageView.ScaleType.CENTER
                    }, LinearLayout.LayoutParams(0, ui.dp(48), 1f))
                }
            }
            addView(wave)
            ui.addDivider(this)
            addView(importantRows)
        })
        addView(ui.card().apply {
            addView(heading("Other apps", count, allowAll))
            addView(ui.toggle("Active now", activeOnly) { checked ->
                activeOnly = checked
                preferences.edit().putBoolean("active_notifications_filter", checked).apply()
                showApps()
            }, ui.stacked(4))
            addView(searchField(), ui.stacked(4))
            addView(rows, ui.stacked(8))
        }, ui.stacked(14))
    }

    fun updatePreview(paired: Boolean) {
        preview.isEnabled = Pulse.previewing || (paired && !Pulse.running)
        preview.text = if (Pulse.previewing) "Stop" else "Preview"
    }

    fun resume() {
        icons.clear()
        val visible = profiles.visible()
        allowAll.text = if (visible.any { it.work }) "Allow all personal" else "Allow all"
        installed = visible.flatMap { profile ->
            runCatching { profiles.launcher.getActivityList(null, profile.user) }.getOrDefault(emptyList())
                .mapNotNull { activity ->
                    val pkg = activity.applicationInfo.packageName
                    if (pkg == context.packageName) null else App(profile.id(pkg),
                        runCatching { activity.label.toString() }.getOrDefault(pkg), activity)
                }
        }.associateBy { it.id }
        ActiveNotificationApps.observe { if (activeOnly) showApps() }
        showApps()
    }

    fun pause() {
        ActiveNotificationApps.observe(null)
    }

    private fun searchField() = EditText(context).apply {
        hint = "Search apps"
        isSingleLine = true
        textSize = 16f
        minHeight = ui.dp(48)
        background = ui.searchBackground()
        setTextColor(ui.ink)
        setHintTextColor(ui.muted)
        setPaddingRelative(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
        compoundDrawablePadding = ui.dp(10)
        imeOptions = EditorInfo.IME_ACTION_DONE
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                query = s?.toString()?.trim().orEmpty()
                showApps()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun showApps() {
        val modes = Preferences.modes(context)
        val normalCount = modes.allowed.count { modes[it] == AlertMode.NORMAL }
        count.text = context.getString(R.string.normal_count, normalCount)
        allowAll.isEnabled = installed.values.any { !it.work && modes[it.id] == AlertMode.OFF }
        rows.removeAllViews()
        importantRows.removeAllViews()
        val hasAccess = activeOnly && Preferences.hasAccess(context)
        val active = if (hasAccess) ActiveNotificationApps.counts else null
        val ids = if (activeOnly) active.orEmpty().keys else installed.keys + modes.allowed
        val byName = compareBy<App, String>(collator) { it.label }.thenBy { it.work }
        val order = if (activeOnly) compareByDescending<App> { it.id in modes.allowed }.then(byName) else byName
        val visible = ids.map(::findApp)
            .filter { it.label.contains(query, true) || it.id.substringAfter(':').contains(query, true) ||
                it.profile.contains(query, true) }
            .sortedWith(order)
        for (app in visible) {
            val mode = modes[app.id]
            val parent = if (mode == AlertMode.IMPORTANT) importantRows else rows
            if (parent.childCount > 0) ui.addDivider(parent)
            parent.addView(appRow(app, mode, active?.get(app.id)), ui.stacked())
        }
        if (importantRows.childCount == 0) {
            val text = when {
                modes.important.isEmpty() -> "Choose Important on an app below."
                else -> "No important apps match this filter."
            }
            importantRows.addView(ui.label(text, 14, ui.muted), ui.stacked(10))
        }
        if (rows.childCount == 0) {
            val message = when {
                activeOnly && !hasAccess -> "Allow notification access in Settings to see active apps."
                activeOnly && active == null -> "Connecting to Android notifications…"
                visible.isNotEmpty() -> "All matching apps are shown above."
                query.isNotEmpty() -> "No apps match your search"
                activeOnly -> "No apps have active notifications."
                else -> "No apps found"
            }
            rows.addView(ui.label(message, 15, ui.muted), ui.stacked(8))
        }
    }

    @Suppress("DEPRECATION")
    private fun findApp(id: String): App = installed[id] ?: App(id, if (':' in id) id.substringAfter(':') else
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(id, 0)).toString()
        }.getOrDefault(id))

    private fun appRow(app: App, mode: AlertMode, activeCount: Int?) = ui.row().apply {
        minimumHeight = ui.dp(64)
        val icon = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val pm = context.packageManager
            setImageDrawable(icons.getOrPut(app.id) {
                runCatching {
                    app.activity?.getBadgedIcon(0) ?: if (app.work) pm.defaultActivityIcon else pm.getApplicationIcon(app.id)
                }.getOrDefault(pm.defaultActivityIcon)
            })
        }
        addView(icon, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { marginEnd = ui.dp(10) })
        val titles = ui.column()
        titles.addView(ui.label(app.label, 16))
        val detail = app.profile + if (activeCount == null) "" else " · $activeCount active"
        titles.addView(ui.label(detail, 13, if (app.work) ui.cyan else ui.muted).apply {
            if (app.work) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_work, 0, 0, 0)
                compoundDrawablePadding = ui.dp(4)
            }
        })
        addView(titles, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(6) })
        val tint = when (mode) {
            AlertMode.OFF -> ui.muted
            AlertMode.NORMAL -> ui.cyan
            AlertMode.IMPORTANT -> ui.amber
        }
        addView(ui.action("${mode.title}  ▾", tint = tint) { chooseMode(app) }.apply {
            contentDescription = "${app.label}, ${app.profile}, ${mode.title}"
            minimumWidth = ui.dp(104)
        })
    }

    private fun chooseMode(app: App) {
        val modes = Preferences.modes(context)
        AlertDialog.Builder(context)
            .setTitle("${app.label} · ${app.profile}")
            .setSingleChoiceItems(arrayOf("Off", "Normal · 1 vibration", "Important · 10 vibrations"),
                modes[app.id].ordinal) { dialog, index ->
                Preferences.setModes(context, Preferences.modes(context).withMode(app.id, AlertMode.entries[index]))
                dialog.dismiss()
                showApps()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
