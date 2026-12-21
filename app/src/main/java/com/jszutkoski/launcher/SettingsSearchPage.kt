package com.jszutkoski.launcher

import android.Manifest

/** The search: what it finds and when it opens. */
class SettingsSearchPage(activity: SettingsActivity) : SettingsPage(activity) {
    override fun build() {
        row(getString(R.string.auto_launch), onOff(prefs.autoLaunch), getString(R.string.auto_launch_desc)) {
            prefs.autoLaunch = !prefs.autoLaunch
        }
        row(getString(R.string.search_only), onOff(prefs.searchOnly), getString(R.string.search_only_desc)) {
            prefs.searchOnly = !prefs.searchOnly
        }
        // Search only always brings up the keyboard.
        if (!prefs.searchOnly) {
            row(getString(R.string.keyboard), onOff(prefs.showKeyboard), getString(R.string.keyboard_desc)) {
                prefs.showKeyboard = !prefs.showKeyboard
            }
        }
        permissionRow(
            title = getString(R.string.contacts),
            description = getString(R.string.contacts_desc),
            enabled = prefs.contactSearch,
            granted = ContactSearch.hasAccess(activity),
            missing = getString(R.string.grant_contacts),
            setEnabled = { prefs.contactSearch = it },
            grant = { activity.askPermission(Manifest.permission.READ_CONTACTS) },
        )
    }
}
