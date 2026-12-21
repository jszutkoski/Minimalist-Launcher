package com.jszutkoski.launcher

import android.Manifest
import android.graphics.Typeface
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView

/**
 * One page of settings, built into [content] from top to bottom each time anything on it changes.
 * [SettingsActivity] keeps the page and the way back; this has the rows every page is made of.
 */
abstract class SettingsPage(protected val activity: SettingsActivity) {
    protected val prefs get() = activity.prefs
    protected val repo get() = activity.repo
    protected val content get() = activity.content

    /** Adds the page's rows to [content], empty but for the title. */
    abstract fun build()

    /** Builds the page anew, with whatever changed. */
    protected fun render() = activity.render()

    protected fun getString(id: Int, vararg args: Any): String = activity.getString(id, *args)

    protected fun dp(value: Int) = activity.dp(value)

    protected fun dp(value: Float) = activity.dp(value)

    protected fun text(value: CharSequence, sizeSp: Float, color: Int = Palette.TEXT, fontWeight: Int = 300) =
        activity.text(value, sizeSp, color, fontWeight)

    protected fun row(
        title: String,
        value: String,
        description: String? = null,
        valueFace: Typeface? = null,
        onClick: () -> Unit,
    ) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, dp(14))
            isClickable = true
            // Read out with the row, and again when it changes.
            stateDescription = value
            setOnClickListener {
                val before = activity.renders
                onClick()
                // Unless the tap itself already did: opening a page, say.
                if (activity.renders == before) render()
                // The page is built anew: TalkBack's focus goes back to this row, which reads
                // its new value, instead of falling to the top of the page.
                refocus(title)
            }
        }
        row.addView(text(title, 20f).apply { isDuplicateParentStateEnabled = true })
        row.addView(
            text(value, 15f, Palette.SECONDARY, 400).apply {
                isDuplicateParentStateEnabled = true
                isSingleLine = false
                setPadding(0, dp(4), 0, 0)
                if (valueFace != null) typeface = valueFace
            },
        )
        if (description != null) {
            row.addView(
                text(description, 13f, Palette.TERTIARY, 400).apply {
                    isDuplicateParentStateEnabled = true
                    isSingleLine = false
                    setPadding(0, dp(2), 0, 0)
                },
            )
        }
        content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Puts TalkBack's focus on the row titled [title], when TalkBack is on. */
    private fun refocus(title: String) {
        if (activity.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled != true) return
        val row = (0 until content.childCount).map { content.getChildAt(it) }.firstOrNull { view ->
            (view as? LinearLayout)?.getChildAt(0).let { it is TextView && it.text == title }
        } ?: return
        row.post { row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
    }

    /** A quiet note at the foot of the page. */
    protected fun help(note: String) = content.addView(
        text(note, 14f, Palette.TERTIARY, 400).apply {
            isSingleLine = false
            setLineSpacing(dp(6f), 1f)
            setPadding(0, dp(28), 0, 0)
        },
    )

    /**
     * A switch for a feature that also needs a permission from Android. Turning it on
     * sends you to grant the permission when it is missing; while it stays missing the
     * row says so, and tapping goes back there instead of switching off.
     */
    protected fun permissionRow(
        title: String,
        description: String,
        enabled: Boolean,
        granted: Boolean,
        missing: String,
        setEnabled: (Boolean) -> Unit,
        grant: () -> Unit,
    ) {
        val value = when {
            !enabled -> getString(R.string.off)
            !granted -> missing
            else -> getString(R.string.on)
        }
        row(title, value, description) {
            when {
                !enabled -> {
                    setEnabled(true)
                    if (!granted) grant()
                }
                !granted -> grant()
                else -> setEnabled(false)
            }
        }
    }

    /** The weather under the clock on [screen], once location is allowed. */
    protected fun weatherRow(screen: ClockScreen) = permissionRow(
        title = getString(R.string.weather),
        description = getString(R.string.weather_desc),
        enabled = prefs.weather(screen),
        granted = Weather.hasAccess(activity),
        missing = getString(R.string.grant_location),
        setEnabled = { on ->
            prefs.setWeather(screen, on)
            // Off on both screens: the last place kept for it goes as well.
            if (!on && ClockScreen.entries.none(prefs::weather)) Weather.forget(activity)
        },
        grant = { activity.askPermission(Manifest.permission.ACCESS_COARSE_LOCATION) },
    )

    /**
     * The accessibility service can do far more than this app asks of it, so before Android's
     * page opens, this says what it is used for and what it never does; only "agree" goes on.
     * Anything else turns the feature that asked back off.
     */
    protected fun askForAccessibility(declined: () -> Unit) {
        val sheet = Sheet(activity, getString(R.string.accessibility_title))
        sheet.column.addView(
            text(getString(R.string.accessibility_disclosure), 16f, Palette.SECONDARY, 400).apply {
                isSingleLine = false
                setLineSpacing(dp(4f), 1f)
                setPadding(0, dp(8), 0, dp(12))
            },
        )
        var agreed = false
        sheet.option(getString(R.string.accessibility_agree)) {
            agreed = true
            SystemActions.openAccessibility(activity)
        }
        sheet.option(getString(R.string.accessibility_decline), Palette.SECONDARY) {}
        sheet.onDismiss = {
            if (!agreed) declined()
            render()
        }
        sheet.show()
    }

    protected fun onOff(value: Boolean) = getString(if (value) R.string.on else R.string.off)

    /** The value after [value], back to the first after the last. */
    protected inline fun <reified T : Enum<T>> next(value: T): T =
        enumValues<T>().let { it[(value.ordinal + 1) % it.size] }

    /** The width inside the page's margins. */
    protected val innerWidth get() = activity.resources.displayMetrics.widthPixels - 2 * dp(SIDE_MARGIN_DP)
}
