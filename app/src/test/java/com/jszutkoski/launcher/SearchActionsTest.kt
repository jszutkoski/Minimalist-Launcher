package com.jszutkoski.launcher

import android.Manifest
import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone as Column
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/** What the search finds besides apps, and what tapping it does. */
@RunWith(RobolectricTestRunner::class)
class SearchActionsTest {
    private val app = RuntimeEnvironment.getApplication()
    private val activity: Activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
    private val actions = SearchActions(activity, AppRepository(activity, Prefs(activity)), { _, _ -> }, { _, open -> open() }, {})

    private fun open(result: SearchResult) = actions.open(result, View(activity))

    private fun sheet() = ShadowDialog.getLatestDialog().window!!.decorView.textViews()

    private fun tap(text: String) {
        val view = sheet().first { it.text == text }
        (if (view.hasOnClickListeners()) view else view.parent as View).performClick()
        idle()
    }

    /** An address book with these phone rows: contact, name, number, default, type. */
    private class AddressBook(private val phones: List<List<Any?>>) : ContentProvider() {
        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor =
            MatrixCursor(projection!!).apply {
                if (uri == Column.CONTENT_URI) phones.forEach { addRow(it) }
            }

        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    private fun contacts(vararg phones: List<Any?>): List<Contact> {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, AddressBook(phones.toList()))
        return ContactSearch.load(app)
    }

    private fun row(id: Long, name: String, number: String, default: Int, type: Int) = listOf(id, "key$id", name, number, default, type, null)

    @Test
    fun aContactHasAllItsNumbersTheDefaultFirst() {
        val found = contacts(
            row(1, "Maria", "+55 11 3333-4444", 0, Column.TYPE_HOME),
            row(1, "Maria", "+55 11 98765-4321", 0, Column.TYPE_MOBILE),
            row(1, "Maria", "+55 11 2222-1111", 1, Column.TYPE_WORK),
            // The same mobile again, from another account.
            row(1, "Maria", "+5511987654321", 0, Column.TYPE_MOBILE),
            row(2, "João", "+55 11 95555-0000", 0, Column.TYPE_MOBILE),
        )
        assertEquals(listOf("João", "Maria"), found.map { it.name })
        assertEquals(listOf("+55 11 2222-1111", "+55 11 98765-4321", "+55 11 3333-4444"), found[1].phones.map { it.number })
        assertEquals("Mobile", found[1].phones[1].kind)
    }

    @Test
    fun eachNumberCanBeCalledAndAMessageAsksWhich() {
        val contact = Contact(1, "key", "Maria", listOf(Phone("111", "Mobile"), Phone("222", "Home")), null)
        open(SearchResult.ContactHit(contact))
        tap("Home · 222")
        assertEquals("tel:222", shadowOf(activity).nextStartedActivity.dataString)
        open(SearchResult.ContactHit(contact))
        tap(activity.getString(R.string.contact_message))
        tap("222")
        assertEquals("smsto:222", shadowOf(activity).nextStartedActivity.dataString)
    }

    @Test
    fun oneNumberIsInTheTitleAndNothingIsAsked() {
        open(SearchResult.ContactHit(Contact(1, "key", "Maria", listOf(Phone("111", "Mobile")), null)))
        assertTrue(sheet().any { it.text == "Maria · 111" })
        tap(activity.getString(R.string.contact_message))
        assertEquals("smsto:111", shadowOf(activity).nextStartedActivity.dataString)
    }

    @Test
    fun minimalistsOwnSettingsAreFoundByItsName() {
        val setting = SettingSearch.filter("minimalist").single()
        open(SearchResult.SettingHit(setting))
        assertEquals(SettingsActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
    }

    @Test
    fun aPageThePhoneLacksSaysSo() {
        shadowOf(app).checkActivities(true)
        open(SearchResult.SettingHit(SettingSearch.filter("nfc").single()))
        assertNull(shadowOf(activity).nextStartedActivity)
        assertEquals(app.getString(R.string.setting_unavailable, app.getString(R.string.setting_nfc)), ShadowToast.getTextOfLatestToast())
    }
}
