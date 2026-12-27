package dev.wristrelay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

internal class DarkInstrument(private val context: Context) {
    val ink = color(R.color.vib_ink)
    val muted = color(R.color.vib_muted)
    val cyan = color(R.color.vib_cyan)
    val amber = color(R.color.vib_amber)
    private val surface = color(R.color.vib_surface)
    private val field = color(R.color.vib_field)
    private val divider = color(R.color.vib_divider)
    private val disabled = color(R.color.vib_disabled)

    fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun row() = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }

    fun card() = column().apply {
        background = shape(surface, 19)
        setPadding(dp(15), dp(12), dp(15), dp(12))
    }

    fun screen(content: View) = insetScreen(ScrollView(context).apply {
        isFillViewport = true
        addView(content)
    })

    fun insetScreen(content: View) = FrameLayout(context).apply {
        addView(content, FrameLayout.LayoutParams(-1, -1))
        setOnApplyWindowInsetsListener { view, insets ->
            val safe = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsets.Type.ime())
            view.setPadding(safe.left, safe.top, safe.right, maxOf(safe.bottom, keyboard.bottom))
            WindowInsets.CONSUMED
        }
    }

    fun label(value: CharSequence, size: Int, textColor: Int = ink, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(textColor)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun action(title: CharSequence, outlined: Boolean = false, tint: Int = cyan, handler: () -> Unit) =
        Button(context).apply {
            text = title
            textSize = 14f
            isAllCaps = false
            minHeight = dp(48)
            minimumWidth = 0
            minWidth = 0
            letterSpacing = 0.01f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            styleAction(this, tint, outlined)
            setOnClickListener { handler() }
        }

    private fun styleAction(button: Button, tint: Int, outlined: Boolean = false) =
        with(button) {
            setTextColor(states(tint, tint, disabled))
            val background = when {
                outlined -> Color.TRANSPARENT
                tint == amber -> color(R.color.vib_amber_field)
                else -> field
            }
            val base = StateListDrawable().apply {
                addState(intArrayOf(-android.R.attr.state_enabled), shape(background, 12, if (outlined) divider else null))
                addState(intArrayOf(), shape(background, 12, cyan.takeIf { outlined }))
            }
            this.background = RippleDrawable(ColorStateList.valueOf(0x225BE5F3), base, shape(Color.WHITE, 12))
        }

    fun flatAction(title: CharSequence, handler: () -> Unit) = action(title, handler = handler).apply {
        setPaddingRelative(dp(2), dp(4), dp(2), dp(4))
        background = RippleDrawable(ColorStateList.valueOf(0x225BE5F3), null, shape(Color.WHITE, 10))
    }

    fun tab(title: String, handler: () -> Unit) = flatAction(title, handler).apply {
        val selected = intArrayOf(android.R.attr.state_selected)
        val base = StateListDrawable().apply {
            addState(selected, LayerDrawable(arrayOf(shape(cyan, 2))).apply {
                setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
                setLayerHeight(0, dp(3))
                setLayerInset(0, dp(10), 0, dp(10), 0)
            })
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
        background = RippleDrawable(ColorStateList.valueOf(0x225BE5F3), base, shape(Color.WHITE, 12))
        setTextColor(ColorStateList(arrayOf(selected, intArrayOf()), intArrayOf(cyan, muted)))
        setTypeface(typeface, Typeface.BOLD)
        textSize = 14f
    }

    fun segments() = row().apply {
        background = InsetDrawable(shape(color(R.color.vib_well), 13), 0, dp(4), 0, dp(4))
    }

    fun modeTint(mode: AlertMode) = when (mode) {
        AlertMode.OFF -> muted
        AlertMode.NORMAL -> cyan
        AlertMode.IMPORTANT -> amber
    }

    fun segment(mode: AlertMode, handler: () -> Unit): Button {
        val title = when (mode) {
            AlertMode.OFF -> "Off"
            AlertMode.NORMAL -> "1×"
            AlertMode.IMPORTANT -> "${IMPORTANT_PULSES}×"
        }
        val fill = when (mode) {
            AlertMode.OFF -> divider
            AlertMode.NORMAL -> color(R.color.vib_cyan_field)
            AlertMode.IMPORTANT -> color(R.color.vib_amber_field)
        }
        return flatAction(title, handler).apply {
            textSize = 13f
            val selected = intArrayOf(android.R.attr.state_selected)
            val base = StateListDrawable().apply {
                addState(selected, InsetDrawable(shape(fill, 10), dp(2), dp(7), dp(2), dp(7)))
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
            background = RippleDrawable(ColorStateList.valueOf(0x225BE5F3), base, shape(Color.WHITE, 10))
            val tint = if (mode == AlertMode.OFF) ink else modeTint(mode)
            setTextColor(ColorStateList(arrayOf(selected, intArrayOf()), intArrayOf(tint, muted)))
            setPadding(0, 0, 0, 0)
            minWidth = dp(48)
        }
    }

    fun toggle(title: CharSequence, selected: Boolean, onChange: (Boolean) -> Unit) =
        Switch(context).apply {
            text = title
            textSize = 16f
            setTextColor(ink)
            minHeight = dp(50)
            switchMinWidth = dp(48)
            switchPadding = dp(14)
            trackDrawable = shape(Color.WHITE, 12).apply { setSize(dp(48), dp(24)) }
            thumbDrawable = InsetDrawable(shape(Color.WHITE, 9).apply { setSize(dp(18), dp(18)) }, dp(3))
            trackTintList = states(cyan, color(R.color.vib_track_off), divider)
            thumbTintList = states(Color.WHITE, Color.WHITE, muted)
            isChecked = selected
            setOnCheckedChangeListener { _, value -> onChange(value) }
        }

    fun addDivider(parent: LinearLayout) {
        parent.addView(View(context).apply { setBackgroundColor(divider) }, LinearLayout.LayoutParams(-1, dp(1)))
    }

    fun searchBackground() = shape(color(R.color.vib_well), 12)

    fun listSurface(top: Boolean = false, bottom: Boolean = false) = shape(surface, 0).apply {
        val t = if (top) dp(19).toFloat() else 0f
        val b = if (bottom) dp(19).toFloat() else 0f
        cornerRadii = floatArrayOf(t, t, t, t, b, b, b, b)
    }

    fun stacked(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    fun dp(value: Int) = (value * context.resources.displayMetrics.density + 0.5f).toInt()

    private fun color(id: Int) = context.getColor(id)

    private fun shape(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun states(checked: Int, normal: Int, off: Int) = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(off, checked, normal)
    )
}
