package com.jszutkoski.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** The settings saved to a file and brought back from it. */
@RunWith(RobolectricTestRunner::class)
class SettingsFileTest {
    private val app = RuntimeEnvironment.getApplication()
    private val stores = listOf("launcher", "names").map { app.getSharedPreferences(it, Context.MODE_PRIVATE) }

    /** As on another phone: nothing set up. */
    private fun anotherPhone() = stores.forEach { it.edit().clear().commit() }

    private fun setUp() = Prefs(app).apply {
        favorites = listOf("a/.A#0", "b/.B#0")
        hidden = setOf("c/.C#0")
        textSize = TextSize.LARGE
        centerFavorites = false
        dailyLimits = mapOf("a/.A#0" to 30)
        setClockLook(ClockScreen.STANDBY, ClockLook(design = ClockDesign.ANALOG))
        standbyWhenCharging = true
        chargerSchedule = ChargerSchedule.NIGHT
        setCustomName("a/.A#0", "Mapa da \"cidade\"")
        setAskedFor("camera")
        homeRefused = true
    }

    @Test
    fun everythingComesBackOnAnotherPhone() {
        setUp()
        val before = stores.map { it.all.filterKeys { key -> !key.startsWith("asked_") && key != "home_refused" } }
        val file = Prefs(app).export().toString()
        anotherPhone()
        assertTrue(Prefs(app).import(JSONObject(file)))
        assertEquals(before, stores.map { it.all })
    }

    @Test
    fun whatWasSetHereIsReplacedButNotWhatAndroidWasAsked() {
        setUp()
        val file = Prefs(app).export()
        anotherPhone()
        Prefs(app).apply {
            nowPlaying = true
            setCustomName("z/.Z#0", "Zê")
            setAskedFor("contacts")
        }
        Prefs(app).import(file)
        val prefs = Prefs(app)
        assertFalse(prefs.nowPlaying)
        assertNull(prefs.customName("z/.Z#0"))
        assertTrue(prefs.askedFor("contacts"))
        assertFalse(prefs.askedFor("camera"))
    }

    @Test
    fun anotherFileChangesNothing() {
        setUp()
        val before = stores.map { it.all }
        assertFalse(Prefs(app).import(JSONObject("{}")))
        assertFalse(Prefs(app).import(JSONObject("{\"settings\": {\"text_size\": 1}}")))
        assertEquals(before, stores.map { it.all })
    }

    @Test
    fun aStrayValueIsLeftOutInsteadOfBreakingHome() {
        val file = "{\"minimalist\": 1, \"settings\": {\"text_size\": \"big\", \"favorites\": 3, \"hidden\": [1, \"a/.A#0\"], " +
            "\"center_favorites\": null, \"status_bar\": 99, \"charger_from\": -5, \"unknown\": true}, \"names\": {\"a/.A#0\": 7}}"
        assertTrue(Prefs(app).import(JSONObject(file)))
        val prefs = Prefs(app)
        assertEquals(TextSize.DEFAULT, prefs.textSize)
        assertEquals(emptyList<String>(), prefs.favorites)
        assertEquals(setOf("a/.A#0"), prefs.hidden)
        assertTrue(prefs.centerFavorites)
        assertEquals(StatusBarMode.VISIBLE, prefs.statusBar)
        assertEquals(0, prefs.chargerOwnHours.from)
        assertNull(prefs.customName("a/.A#0"))
        assertFalse("unknown" in stores[0].all)
        Robolectric.buildActivity(MainActivity::class.java).setup().pause().stop().destroy()
    }

    @Test
    fun everySettingThereIsGoesInTheFile() {
        // A key added later and forgotten here would be lost without a word.
        val own = setOf("asked_", "home_refused", "dock_")
        val keys = Prefs::class.java.declaredFields.filter { it.name.startsWith("KEY_") }.map {
            it.isAccessible = true
            it.get(null) as String
        }
        assertTrue(keys.size > 30)
        assertEquals(emptyList<String>(), keys.filter { it !in own && Prefs.kindOf(it) == null })
        assertEquals(String::class, Prefs.kindOf("dock_3"))
        assertEquals(Int::class, Prefs.kindOf("standby_clock_layout"))
        own.forEach { assertNull(Prefs.kindOf(it)) }
    }

    @Test
    fun savedAndBroughtBackThroughAndroidsFileScreens() {
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        val file = File(app.cacheDir, "settings.json").apply { writeText("x".repeat(100_000)) }
        fun answer(option: Int, uri: Uri?): Intent {
            val row = activity.content().textViews().first { it.text == activity.getString(R.string.settings_copy) }
            (row.parent as android.view.View).performClick()
            idle()
            val name = ShadowDialog.getLatestDialog().window!!.decorView.textViews().first { it.text == activity.getString(option) }
            (name.parent as android.view.View).performClick()
            idle()
            val asked = shadowOf(activity).nextStartedActivityForResult
            shadowOf(activity).receiveResult(asked.intent, if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, uri?.let { Intent().setData(it) })
            return asked.intent
        }
        setUp()
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, answer(R.string.settings_save, Uri.fromFile(file)).action)
        waitFor { runCatching { JSONObject(file.readText()) }.isSuccess }
        anotherPhone()
        // Closed without choosing: nothing happens.
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, answer(R.string.settings_restore, null).action)
        assertEquals(TextSize.DEFAULT, Prefs(app).textSize)
        answer(R.string.settings_restore, Uri.fromFile(file))
        waitFor { Prefs(app).textSize == TextSize.LARGE }
    }

    /** Files are read and written on a real background thread: a real wait, up to five seconds. */
    private fun waitFor(done: () -> Boolean) {
        repeat(500) {
            idle()
            if (done()) return
            Thread.sleep(10)
        }
        throw AssertionError("Not done in time")
    }

    @Test
    fun aHugeFileIsNotRead() {
        val file = File(app.cacheDir, "film.mp4").apply { writeText(" ".repeat(1_100_000) + Prefs(app).export()) }
        val outcome = SettingsFile.onAnswer(app, 3, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))!!()
        assertEquals(R.string.settings_not_restored, outcome)
    }
}
