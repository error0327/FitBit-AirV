package dev.wristrelay

import android.app.Activity
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import java.text.Collator

class ActiveAppsActivity : Activity() {
    private lateinit var apps: AllowedAppsPanel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = DarkInstrument(this)
        val heading = ui.row().apply {
            addView(ImageButton(this@ActiveAppsActivity).apply {
                setImageResource(R.drawable.ic_back)
                contentDescription = "Back"
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)))
            addView(ui.label("Active notifications", 21, bold = true).apply { isAccessibilityHeading = true })
        }
        apps = AllowedAppsPanel(this, ui, heading, activeOnly = true)
        setContentView(ui.insetScreen(apps.view))
    }

    override fun onResume() {
        super.onResume()
        apps.resume()
    }

    override fun onPause() {
        apps.pause()
        super.onPause()
    }
}

internal class AllowedAppsPanel(
    private val activity: Activity,
    private val ui: DarkInstrument,
    heading: View,
    private val activeOnly: Boolean = false,
) {
    private data class App(val id: String, val label: String, val activity: LauncherActivityInfo? = null) {
        val work get() = ProfileTab.WORK.includes(id)
        val profile get() = if (work) "Work" else "Personal"
    }

    private val profiles = AppProfiles(activity)
    private val count = ui.label("", 13, ui.muted)
    private val collator = Collator.getInstance()
    private var installed = emptyMap<String, App>()
    private val icons = mutableMapOf<String, Drawable>()
    private var query = ""
    private var tab = ProfileTab.PERSONAL
    private var workAvailable = false
    private val tabs = ProfileTab.entries.associateWith { profile ->
        ui.tab(profile.title) { selectTab(profile) }.apply {
            val icon = if (profile == ProfileTab.WORK) R.drawable.ic_work else R.drawable.ic_person
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
            compoundDrawableTintList = textColors
            compoundDrawablePadding = ui.dp(6)
        }
    }
    private val empty = ui.label("", 15, ui.muted).apply { setPadding(0, ui.dp(12), 0, ui.dp(8)) }
    private val bulkButton = ui.flatAction("") {
        val change = Preferences.modes(activity).bulkChange(tab, installed.keys) ?: return@flatAction
        Preferences.setModes(activity, change.modes)
        showApps()
    }.apply {
        textSize = 13f
        compoundDrawablePadding = ui.dp(5)
    }
    private val bulk = ui.row().apply {
        addView(count, LinearLayout.LayoutParams(0, -2, 1f))
        addView(bulkButton)
    }
    private val search = searchField()
    private val adapter = AppsAdapter()

    private fun activeLink() = ui.row().apply {
        isFocusable = true
        setBackgroundResource(android.R.drawable.list_selector_background)
        minimumHeight = ui.dp(48)
        addView(ui.label(activity.getString(R.string.show_active_notifications), 14).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_bell, 0, 0, 0)
            compoundDrawablePadding = ui.dp(8)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(ui.label("Both profiles", 12, ui.muted).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_next, 0)
            compoundDrawablePadding = ui.dp(3)
        })
        setOnClickListener { activity.startActivity(Intent(activity, ActiveAppsActivity::class.java)) }
    }

    private val controls = ui.column().apply {
        background = ui.listSurface(top = true)
        setPadding(ui.dp(12), 0, ui.dp(12), 0)
        if (!activeOnly) {
            addView(ui.row().apply {
                for (button in tabs.values) {
                    addView(ui.row().apply {
                        gravity = Gravity.CENTER
                        addView(button)
                        setOnClickListener { button.performClick() }
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
            })
            ui.addDivider(this)
            addView(activeLink())
        } else {
            addView(ui.label("Personal and Work", 14, ui.muted), ui.stacked(14))
        }
        addView(search, ui.stacked(if (activeOnly) 12 else 2).apply {
            if (activeOnly) bottomMargin = ui.dp(12)
        })
        if (!activeOnly) addView(bulk, ui.stacked())
        addView(empty, ui.stacked())
    }

    val view = ListView(activity).apply {
        setPadding(ui.dp(12), 0, ui.dp(12), ui.dp(18))
        clipToPadding = false
        divider = null
        selector = ColorDrawable(Color.TRANSPARENT)
        setItemsCanFocus(true)
        addHeaderView(ui.column().apply {
            isFocusableInTouchMode = true
            addView(heading, ui.stacked())
            addView(controls, ui.stacked())
        }, null, false)
        addFooterView(View(activity).apply {
            background = ui.listSurface(bottom = true)
            minimumHeight = ui.dp(12)
        }, null, false)
        adapter = this@AllowedAppsPanel.adapter
    }

    private fun selectTab(profile: ProfileTab) {
        if (tab == profile) return
        tab = profile
        search.clearFocus()
        if (search.text.isNotEmpty()) search.text.clear() else showApps()
    }

    fun resume() {
        icons.clear()
        val visible = profiles.visible()
        workAvailable = visible.any { it.work }
        installed = visible.flatMap { profile ->
            runCatching { profiles.launcher.getActivityList(null, profile.user) }.getOrDefault(emptyList())
                .mapNotNull { entry ->
                    val pkg = entry.applicationInfo.packageName
                    if (pkg == activity.packageName) null else App(profile.id(pkg),
                        runCatching { entry.label.toString() }.getOrDefault(pkg), entry)
                }
        }.associateBy { it.id }
        if (activeOnly) ActiveNotificationApps.observe(::showApps)
        showApps()
    }

    fun pause() {
        if (activeOnly) ActiveNotificationApps.observe(null)
    }

    private fun searchField() = EditText(activity).apply {
        hint = "Search apps"
        isSingleLine = true
        textSize = 16f
        minHeight = ui.dp(44)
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
        val missing = !activeOnly && tab == ProfileTab.WORK && !workAvailable
        search.visibility = if (missing) View.GONE else View.VISIBLE
        bulk.visibility = search.visibility
        val modes = Preferences.modes(activity)
        val hasAccess = activeOnly && Preferences.hasAccess(activity)
        val active = if (hasAccess) ActiveNotificationApps.counts else null
        val ids = when {
            activeOnly -> active.orEmpty().keys
            missing -> emptySet()
            else -> tab.sources(installed.keys, modes)
        }
        if (!activeOnly && !missing) {
            val enabled = ids.count { it in modes.allowed }
            count.text = activity.getString(R.string.mode_counts, enabled, ids.size)
            val disable = ids.isNotEmpty() && enabled == ids.size
            bulkButton.isEnabled = ids.isNotEmpty()
            bulkButton.setText(if (disable) R.string.disable_all else R.string.allow_all)
            bulkButton.setCompoundDrawablesRelativeWithIntrinsicBounds(
                if (disable || ids.isEmpty()) 0 else R.drawable.ic_allow_all, 0, 0, 0
            )
            bulkButton.tooltipText = activity.getString(if (disable) R.string.disable_all_hint else R.string.allow_all_hint, tab.title)
        }
        val apps = ids.associateWith(::findApp).filterValues {
            it.label.contains(query, true) || it.id.substringAfter(':').contains(query, true)
        }
        val ordered = Preferences.appOrder(activity).sorted(apps.keys, modes) { a, b ->
            collator.compare(apps.getValue(a).label, apps.getValue(b).label)
        }
        empty.visibility = if (apps.isEmpty()) View.VISIBLE else View.GONE
        if (apps.isEmpty()) {
            empty.text = when {
                missing -> "Work apps unavailable. Check that your work profile is set up and turned on."
                activeOnly && !hasAccess -> "Allow notification access in Settings to see active apps."
                activeOnly && active == null -> "Connecting to Android notifications…"
                query.isNotEmpty() -> "No apps match your search"
                activeOnly -> "No apps have active notifications."
                else -> "No apps found"
            }
        }
        adapter.items = ordered.map { Row(apps.getValue(it), modes[it], active?.get(it)) }
        adapter.notifyDataSetChanged()
    }

    @Suppress("DEPRECATION")
    private fun findApp(id: String): App = installed[id] ?: App(id, if (':' in id) id.substringAfter(':') else
        runCatching {
            val pm = activity.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(id, 0)).toString()
        }.getOrDefault(id))

    private fun chooseMode(app: App, selected: AlertMode) {
        val modes = Preferences.modes(activity)
        if (modes[app.id] == selected) return
        val activated = app.id.takeIf { modes[it] == AlertMode.OFF }
        Preferences.setModes(activity, modes.withMode(app.id, selected), activated)
        showApps()
    }

    private data class Row(val app: App, val mode: AlertMode, val activeCount: Int?)

    private inner class AppsAdapter : BaseAdapter() {
        var items = emptyList<Row>()
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val holder = convertView?.tag as? AppRow ?: AppRow()
            holder.bind(items[position])
            return holder.view
        }
    }

    private inner class AppRow {
        private lateinit var app: App
        private val icon = ImageView(activity).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        private val title = ui.label("", 15, bold = true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        private val detail = ui.label("", 12)
        private val buttons = AlertMode.entries.associateWith { mode -> ui.segment(mode) { chooseMode(app, mode) } }

        val view = ui.column().apply {
            tag = this@AppRow
            setBackgroundColor(activity.getColor(R.color.vib_surface))
            setPadding(ui.dp(12), 0, ui.dp(12), 0)
            ui.addDivider(this)
            addView(ui.row().apply {
                minimumHeight = ui.dp(61)
                addView(icon, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { marginEnd = ui.dp(9) })
                addView(ui.column().apply {
                    addView(title)
                    addView(detail)
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(5) })
                addView(ui.segments().apply { buttons.values.forEach { addView(it) } })
            }, ui.stacked())
        }

        fun bind(item: Row) {
            app = item.app
            val pm = activity.packageManager
            icon.setImageDrawable(icons.getOrPut(app.id) {
                runCatching {
                    app.activity?.getBadgedIcon(0) ?: if (app.work) pm.defaultActivityIcon else pm.getApplicationIcon(app.id)
                }.getOrDefault(pm.defaultActivityIcon)
            })
            title.text = app.label
            title.tooltipText = app.label
            detail.text = if (item.activeCount == null) item.mode.title else "${app.profile} · ${item.activeCount} active"
            detail.setTextColor(ui.modeTint(item.mode))
            for ((mode, button) in buttons) {
                button.isSelected = item.mode == mode
                val description = when (mode) {
                    AlertMode.OFF -> "Off"
                    AlertMode.NORMAL -> "Normal, 1 vibration"
                    AlertMode.IMPORTANT -> "Important, $IMPORTANT_PULSES vibrations"
                }
                button.contentDescription = "${app.label}, ${app.profile}, $description"
            }
        }
    }
}
