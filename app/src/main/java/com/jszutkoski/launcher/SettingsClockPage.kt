package com.jszutkoski.launcher

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * The home screen's clock: a live preview, then each choice, going round its values on every
 * tap. The preview keeps the height of the tallest clock there is, with the date and both
 * extra lines, so the rows never move.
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
        row(getString(R.string.home_layout), getString(layout.label), getString(R.string.home_layout_desc)) {
            prefs.homeLayout = next(layout)
        }
        // The panel is always digital, with the date above.
        val panel = layout == HomeLayout.PANEL
        if (!panel) {
            row(getString(R.string.clock_design), getString(look.design.label)) { set(look.copy(design = next(look.design))) }
        }
        // Each weight's name is written in that weight.
        row(
            getString(R.string.clock_weight),
            getString(look.weight.label),
            valueFace = ClockFont.at(activity, look.weight.weight),
        ) { set(look.copy(weight = next(look.weight))) }
        row(getString(R.string.clock_size), getString(look.size.label)) { set(look.copy(size = next(look.size))) }
        if (!panel) {
            row(getString(R.string.date_position), getString(look.date.label)) { set(look.copy(date = next(look.date))) }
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
