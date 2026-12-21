package com.jszutkoski.launcher

/** The home screen: text, alignment, status bar, dots and music. */
class SettingsHomePage(activity: SettingsActivity) : SettingsPage(activity) {
    override fun build() {
        row(getString(R.string.text_size), getString(prefs.textSize.label)) {
            prefs.textSize = next(prefs.textSize)
        }
        row(
            getString(R.string.layout),
            getString(if (prefs.centerFavorites) R.string.layout_centred else R.string.layout_left),
            getString(R.string.layout_desc),
        ) {
            prefs.centerFavorites = !prefs.centerFavorites
        }
        row(
            getString(R.string.status_bar),
            getString(prefs.statusBar.label),
            getString(R.string.status_bar_desc),
        ) {
            prefs.statusBar = next(prefs.statusBar)
        }
        permissionRow(
            title = getString(R.string.dots),
            description = getString(R.string.dots_desc),
            enabled = prefs.notificationDots,
            granted = NowPlaying.hasAccess(activity),
            missing = getString(R.string.grant_notifications),
            setEnabled = { prefs.notificationDots = it },
            grant = { SystemActions.openNotificationAccess(activity) },
        )
        permissionRow(
            title = getString(R.string.now_playing),
            description = getString(R.string.now_playing_desc),
            enabled = prefs.nowPlaying,
            granted = NowPlaying.hasAccess(activity),
            missing = getString(R.string.grant_notifications),
            setEnabled = { prefs.nowPlaying = it },
            grant = { SystemActions.openNotificationAccess(activity) },
        )
    }
}
