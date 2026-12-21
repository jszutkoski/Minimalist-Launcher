package com.jszutkoski.launcher

/** Swipes, double-tap, and all the gestures there are. */
class SettingsGesturesPage(activity: SettingsActivity) : SettingsPage(activity) {
    override fun build() {
        listOf(true to R.string.swipe_left, false to R.string.swipe_right).forEach { (toLeft, title) ->
            val app = prefs.swipeApp(toLeft)?.let(repo::find)
            row(getString(title), app?.label ?: getString(R.string.off), getString(R.string.swipe_desc)) {
                pickSwipeApp(toLeft, getString(title))
            }
        }
        permissionRow(
            title = getString(R.string.double_tap),
            description = getString(R.string.double_tap_desc),
            enabled = prefs.doubleTapLock,
            granted = LockService.isEnabled(activity),
            missing = getString(R.string.grant_accessibility),
            setEnabled = { prefs.doubleTapLock = it },
            grant = { askForAccessibility { prefs.doubleTapLock = false } },
        )
        help(getString(R.string.gestures_help))
    }

    /** Nothing, or one of the visible apps, for a sideways swipe on the home screen. */
    private fun pickSwipeApp(toLeft: Boolean, title: String) {
        val sheet = Sheet(activity, title)
        sheet.option(getString(R.string.off), Palette.SECONDARY) { prefs.setSwipeApp(toLeft, null) }
        sheet.divider()
        sheet.appList(repo.visibleApps()) { app ->
            prefs.setSwipeApp(toLeft, app.key)
            sheet.dialog.dismiss()
        }
        sheet.onDismiss = { render() }
        sheet.show()
    }
}
