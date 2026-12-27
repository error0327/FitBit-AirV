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
        val work get() = ProfileTab.WORK.includes(id)
        val profile get() = if (work) "Work" else "Personal"
    }

    private val profiles = AppProfiles(context)
    private val importantRows = ui.column()
    private val normalRows = ui.column()
    private val rows = ui.column()
    private val count = ui.label("", 13, ui.muted)
    private val preferences = Preferences.store(context)
    private val collator = Collator.getInstance()
    private var installed = emptyMap<String, App>()
    private val icons = mutableMapOf<String, Drawable>()
    private var query = ""
    private var tab = ProfileTab.PERSONAL
    private var workAvailable = false
    private val tabs = ProfileTab.entries.associateWith { profile ->
        ui.tab(profile.title) { selectTab(profile) }
    }
    private val unavailable = ui.card().apply {
        addView(ui.label("Work apps unavailable", 18, bold = true))
        addView(ui.label("Android isn’t showing a work profile. Check that your work profile is set up and turned on.", 14, ui.muted), ui.stacked(6))
    }
    private var activeOnly = preferences.getBoolean("active_notifications_filter", false)
    private val preview = ui.action("Preview", tint = ui.amber) { Pulse.preview(context) }
    private val bulkHint = ui.label("", 13, ui.muted)
    private val bulkButton = ui.action("") {
        val change = Preferences.modes(context).bulkChange(tab, installed.keys) ?: return@action
        Preferences.setModes(context, change.modes)
        showApps()
    }

    private fun heading(title: String, detail: View, action: View? = null) = ui.row().apply {
        val titles = ui.column()
        titles.addView(ui.label(title, 22, bold = true).apply { isAccessibilityHeading = true })
        titles.addView(detail)
        addView(titles, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(8) })
        if (action != null) addView(action)
    }

    private val search = searchField()
    private val filters = ui.column().apply {
        addView(bulkButton, ui.stacked(10))
        addView(bulkHint, ui.stacked(6))
        addView(ui.toggle(context.getString(R.string.show_active_notifications), activeOnly) { checked ->
            activeOnly = checked
            preferences.edit().putBoolean("active_notifications_filter", checked).apply()
            showApps()
        }, ui.stacked(4))
        addView(ui.label(context.getString(R.string.active_notifications_hint), 13, ui.muted))
        addView(search, ui.stacked(10))
    }

    private val sections = ui.column().apply {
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
            addView(heading("Normal apps", count))
            addView(normalRows, ui.stacked(8))
        }, ui.stacked(14))
        addView(ui.card().apply {
            addView(ui.label("Off", 22, bold = true).apply { isAccessibilityHeading = true })
            addView(rows, ui.stacked(8))
        }, ui.stacked(14))
    }

    val view = ui.column().apply {
        addView(ui.card().apply {
            addView(ui.row().apply {
                for ((profile, button) in tabs) {
                    addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (profile == ProfileTab.WORK) marginStart = ui.dp(8)
                    })
                }
            })
            addView(filters)
        })
        addView(unavailable, ui.stacked(14))
        addView(sections, ui.stacked(14))
    }

    private fun selectTab(profile: ProfileTab) {
        if (tab == profile) return
        tab = profile
        search.clearFocus()
        if (search.text.isNotEmpty()) search.text.clear() else showApps()
    }

    fun updatePreview(paired: Boolean) {
        preview.isEnabled = Pulse.previewing || (paired && !Pulse.running)
        preview.text = if (Pulse.previewing) "Stop" else "Preview"
    }

    fun resume() {
        icons.clear()
        val visible = profiles.visible()
        workAvailable = visible.any { it.work }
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
        tabs.forEach { (profile, button) -> button.isSelected = profile == tab }
        val missing = tab == ProfileTab.WORK && !workAvailable
        unavailable.visibility = if (missing) View.VISIBLE else View.GONE
        filters.visibility = if (missing) View.GONE else View.VISIBLE
        sections.visibility = filters.visibility
        rows.removeAllViews()
        normalRows.removeAllViews()
        importantRows.removeAllViews()
        if (missing) return
        val modes = Preferences.modes(context)
        val normalCount = modes.allowed.count { tab.includes(it) && modes[it] == AlertMode.NORMAL }
        count.text = context.getString(R.string.normal_count, normalCount)
        val change = modes.bulkChange(tab, installed.keys)
        val disable = change?.disable == true
        bulkButton.isEnabled = change != null
        bulkButton.setText(if (disable) R.string.disable_all else R.string.allow_all)
        bulkHint.visibility = if (change == null) View.GONE else View.VISIBLE
        bulkHint.text = context.getString(if (disable) R.string.disable_all_hint else R.string.allow_all_hint, tab.title)
        val hasAccess = activeOnly && Preferences.hasAccess(context)
        val active = if (hasAccess) ActiveNotificationApps.counts else null
        val ids = tab.sources(installed.keys, modes, if (activeOnly) active.orEmpty().keys else null)
        val visible = ids.map(::findApp)
            .filter { it.label.contains(query, true) || it.id.substringAfter(':').contains(query, true) }
            .sortedWith(compareBy<App, String>(collator) { it.label })
        for (app in visible) {
            val mode = modes[app.id]
            val parent = when (mode) {
                AlertMode.IMPORTANT -> importantRows
                AlertMode.NORMAL -> normalRows
                AlertMode.OFF -> rows
            }
            if (parent.childCount > 0) ui.addDivider(parent)
            parent.addView(appRow(app, mode, active?.get(app.id)), ui.stacked())
        }
        if (importantRows.childCount == 0) {
            val text = when {
                modes.important.none(tab::includes) -> "Choose Important on an app below."
                else -> "No important apps match this filter."
            }
            importantRows.addView(ui.label(text, 14, ui.muted), ui.stacked(10))
        }
        if (normalRows.childCount == 0) {
            val text = if (normalCount == 0) "Choose Normal for a single vibration."
                else "No normal apps match this filter."
            normalRows.addView(ui.label(text, 14, ui.muted), ui.stacked())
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
