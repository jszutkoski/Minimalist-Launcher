package com.jszutkoski.launcher

import android.os.Build

/** The list of groups, and what belongs to none. */
class SettingsMainPage(activity: SettingsActivity) : SettingsPage(activity) {
    override fun build() {
        SettingsActivity.Page.entries.forEach { group -> row(getString(group.title), getString(group.summary)) { activity.open(group) } }
        row(
            getString(R.string.restricted_title),
            getString(R.string.restricted_value),
            getString(R.string.restricted_desc),
        ) { SystemActions.openAppInfo(activity) }
        // Android 13 and later keep a language for each app; before that, only the phone's.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            choiceRow(
                getString(R.string.language),
                listOf(null) + AppLanguage.entries,
                AppLanguage.current(activity),
                label = { it?.label ?: getString(R.string.language_system) },
            ) { AppLanguage.set(activity, it) }
        }
        val copy = getString(R.string.settings_copy)
        row(copy, getString(R.string.settings_copy_value)) {
            val sheet = Sheet(activity, copy)
            sheet.option(getString(R.string.settings_save), note = getString(R.string.settings_save_note)) { SettingsFile.askWhereToSave(activity) }
            sheet.option(getString(R.string.settings_restore), note = getString(R.string.settings_restore_note)) { SettingsFile.askWhichToOpen(activity) }
            showSheet(sheet, copy)
        }
        row(getString(R.string.privacy), getString(R.string.privacy_value)) { SystemActions.openPrivacyPolicy(activity) }
    }
}
