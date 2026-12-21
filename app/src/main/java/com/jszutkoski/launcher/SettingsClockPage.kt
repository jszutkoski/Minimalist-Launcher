package com.jszutkoski.launcher

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * The home screen's clock: a live preview, then each choice. The preview keeps the height of
 * the tallest clock there is, with the date and both extra lines, so the rows never move.
 */
class SettingsClockPage(activity: SettingsActivity) : SettingsPage(activity) {
    private val preview = ClockPreview(activity, prefs, innerWidth)

    override fun build() {
        val screen = ClockScreen.HOME
        val look = prefs.clockLook(screen)
        val layout = prefs.homeLayout

        val box = FrameLayout(activity).apply {
            addView(
                preview.of(layout, look),
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_HORIZONTAL,
                ),
            )
        }
        content.addView(
            box,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, preview.tallest).apply {
                topMargin = dp(20)
                bottomMargin = dp(28)
            },
        )

        fun set(change: ClockLook) = prefs.setClockLook(screen, change)
        choiceRow(
            getString(R.string.home_layout),
            HomeLayout.entries,
            layout,
            label = { getString(it.label) },
            note = { getString(if (it == HomeLayout.PANEL) R.string.layout_panel_note else R.string.layout_classic_note) },
        ) { prefs.homeLayout = it }
        // The panel is always digital, with the date above.
        val panel = layout == HomeLayout.PANEL
        if (!panel) {
            choiceRow(
                getString(R.string.clock_design),
                ClockDesign.entries,
                look.design,
                label = { getString(it.label) },
                note = { getString(if (it == ClockDesign.ANALOG) R.string.clock_analog_note else R.string.clock_digital_note) },
            ) { set(look.copy(design = it)) }
        }
        // Each weight's name is written in that weight.
        choiceRow(
            getString(R.string.clock_weight),
            ClockWeight.entries,
            look.weight,
            label = { getString(it.label) },
            face = { ClockFont.at(activity, it.weight) },
        ) { set(look.copy(weight = it)) }
        choiceRow(getString(R.string.clock_size), SizeStep.entries, look.size, { getString(it.label) }) { set(look.copy(size = it)) }
        if (!panel) {
            choiceRow(getString(R.string.date_position), DatePosition.entries, look.date, { getString(it.label) }) {
                set(look.copy(date = it))
            }
        }
        weatherRow(screen)
        permissionRow(
            title = getString(R.string.screen_time),
            description = getString(R.string.screen_time_desc),
            enabled = prefs.screenTime(screen),
            granted = ScreenTime.hasAccess(activity),
            missing = getString(R.string.grant_usage),
            setEnabled = { prefs.setScreenTime(screen, it) },
            grant = { SystemActions.openUsageAccess(activity) },
        )
        help(getString(R.string.clock_help))
    }
}
