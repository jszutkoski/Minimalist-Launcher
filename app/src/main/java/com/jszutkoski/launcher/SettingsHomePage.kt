package com.jszutkoski.launcher

/** The home screen: text, alignment, status bar, dots and music. */
class SettingsHomePage(activity: SettingsActivity) : SettingsPage(activity) {
    override fun build() {
        choiceRow(getString(R.string.text_size), TextSize.entries, prefs.textSize, { getString(it.label) }) { prefs.textSize = it }
        choiceRow(
            getString(R.string.alignment),
            listOf(true, false),
            prefs.centerFavorites,
            label = { centred -> getString(if (centred) R.string.layout_centred else R.string.layout_left) },
            description = getString(R.string.alignment_desc),
        ) { prefs.centerFavorites = it }
        choiceRow(
            getString(R.string.status_bar),
            StatusBarMode.entries,
            prefs.statusBar,
            label = { getString(it.label) },
            note = {
                when (it) {
                    StatusBarMode.VISIBLE -> null
                    StatusBarMode.DIMMED -> getString(R.string.bar_dimmed_note)
                    StatusBarMode.HIDDEN -> getString(R.string.bar_hidden_note)
                }
            },
        ) { prefs.statusBar = it }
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
