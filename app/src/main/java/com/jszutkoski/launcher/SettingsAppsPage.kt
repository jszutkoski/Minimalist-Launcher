package com.jszutkoski.launcher

/** The apps: pauses, limits, hidden ones, and the home app itself. */
class SettingsAppsPage(activity: SettingsActivity) : SettingsPage(activity) {
    override fun build() {
        val paused = prefs.pauseApps.mapNotNull { repo.find(it)?.label }.sorted()
        row(
            getString(R.string.pause),
            if (paused.isEmpty()) getString(R.string.off) else paused.joinToString(", "),
            getString(R.string.pause_desc),
        ) { pickPauseApps() }
        val limits = prefs.dailyLimits.mapNotNull { (key, minutes) -> repo.find(key)?.let { it.label to minutes } }.sortedBy { it.first }
        row(
            getString(R.string.daily_limits),
            when {
                limits.isEmpty() -> getString(R.string.off)
                !ScreenTime.hasAccess(activity) -> getString(R.string.grant_usage)
                else -> limits.joinToString(", ") { (label, minutes) -> "$label ${DailyLimit.format(minutes)}" }
            },
            getString(R.string.daily_limits_desc),
        ) { if (limits.isNotEmpty() && !ScreenTime.hasAccess(activity)) askForUsage() else pickLimitedApp() }
        // Uninstalled apps stay listed in the sheet, to be cleared, but aren't counted here.
        val hiddenCount = if (repo.loaded) prefs.hidden.count { repo.find(it) != null } else prefs.hidden.size
        row(
            getString(R.string.hidden_apps),
            if (hiddenCount == 0) getString(R.string.hidden_none) else getString(R.string.hidden_count, hiddenCount),
        ) { showHidden() }
        val isDefault = SystemActions.isDefaultHome(activity)
        row(getString(R.string.home_app), getString(if (isDefault) R.string.home_app_yes else R.string.home_app_no)) {
            if (isDefault) SystemActions.openHomeSettings(activity) else SystemActions.requestDefaultHome(activity)
        }
    }

    private fun showHidden() {
        val sheet = Sheet(activity, getString(R.string.hidden_sheet_title))
        val hidden = prefs.hidden
        if (hidden.isEmpty()) {
            sheet.column.addView(
                text(getString(R.string.hidden_empty), 19f, Palette.TERTIARY).apply { setPadding(0, dp(13), 0, dp(13)) },
            )
        }
        hidden
            .map { key -> key to (repo.find(key)?.label ?: getString(R.string.uninstalled_app)) }
            .sortedBy { it.second.lowercase() }
            .forEach { (key, label) ->
                sheet.option(label) {
                    prefs.hidden = prefs.hidden - key
                    render()
                }
            }
        sheet.show()
    }

    /** Every visible app; tapping one adds or removes it. Chosen apps are bright, the rest dim. */
    private fun pickPauseApps() {
        val chosen = prefs.pauseApps.toMutableSet()
        val sheet = Sheet(activity, getString(R.string.menu_pause_before))
        sheet.appList(repo.visibleApps(), chosen = { it.key in chosen }) { app ->
            if (!chosen.remove(app.key)) chosen += app.key
            prefs.pauseApps = chosen.toSet()
        }
        showSheet(sheet, getString(R.string.pause))
    }

    /** Limits without the access to count them by: allow it, or still go and change them. */
    private fun askForUsage() {
        val sheet = Sheet(activity, getString(R.string.daily_limits))
        sheet.option(getString(R.string.permission_allow)) { SystemActions.openUsageAccess(activity) }
        sheet.option(getString(R.string.daily_limits_change), Palette.SECONDARY) { pickLimitedApp() }
        sheet.show()
    }

    /** Every visible app, those with a limit bright; tapping one chooses its limit. */
    private fun pickLimitedApp() {
        val limits = prefs.dailyLimits
        val sheet = Sheet(activity, getString(R.string.daily_limits))
        sheet.appList(repo.visibleApps(), chosen = { it.key in limits }) { app ->
            sheet.dialog.dismiss()
            DailyLimit.choose(activity, prefs, app) { render() }
        }
        sheet.show()
    }
}
