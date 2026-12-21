package com.jszutkoski.launcher

import android.Manifest
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Process
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import java.util.Calendar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor

/** The clock for the night on the charger: when it comes, how it shows, and when it goes. */
@RunWith(RobolectricTestRunner::class)
class ChargerScreenTest {
    private val app = RuntimeEnvironment.getApplication()
    private val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))

    private val realLock = LockService.lockAction
    private var locks = 0
    private val opened = mutableListOf<ActivityController<ChargerActivity>>()

    @Before
    fun countLocks() {
        LockService.lockAction = {
            locks++
            keyguard.setKeyguardLocked(true)
            true
        }
    }

    @After
    fun tearDown() {
        LockService.lockAction = realLock
        Notifications.update(emptySet())
        idle(4_000)
        // Gone, so the next test starts with no clock in front.
        opened.forEach { if (!it.get().isDestroyed) it.pause().stop().destroy() }
        idle()
    }

    @Suppress("DEPRECATION")
    private fun battery(status: Int, plugged: Int = 0) {
        app.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL, 80)
                .putExtra(BatteryManager.EXTRA_SCALE, 100)
                .putExtra(BatteryManager.EXTRA_STATUS, status)
                .putExtra(BatteryManager.EXTRA_PLUGGED, plugged),
        )
        idle()
    }

    private fun charging() = battery(BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_PLUGGED_AC)

    private fun unplugged() = battery(BatteryManager.BATTERY_STATUS_DISCHARGING)

    private fun phone(secure: Boolean, locked: Boolean) {
        keyguard.setIsDeviceSecure(secure)
        keyguard.setKeyguardLocked(locked)
    }

    private fun open(): ChargerActivity {
        val controller = Robolectric.buildActivity(ChargerActivity::class.java).setup()
        opened += controller
        return controller.get()
    }

    private fun ChargerActivity.lit() =
        window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0

    /** What the notification glyphs say, left to right. */
    private fun ChargerActivity.icons() = content().views().filterIsInstance<ImageView>()
        .filter { it.contentDescription != null && (it.parent as View).visibility == View.VISIBLE }
        .map { it.contentDescription.toString() }

    private fun startedClock(): Intent? {
        // A few seconds after the screen goes off.
        idle(2_000)
        assertNull(shadowOf(app).nextStartedActivity)
        idle(1_500)
        return shadowOf(app).nextStartedActivity?.takeIf { it.component?.className == ChargerActivity::class.java.name }
    }

    /** A light sensor on the phone, and a way to say how much light it sees. */
    private fun lightSensor(): (Float) -> Unit {
        val manager = app.getSystemService(SensorManager::class.java)
        val sensor = ShadowSensor.newInstance(Sensor.TYPE_LIGHT)
        shadowOf(manager).addSensor(sensor)
        return { lux ->
            shadowOf(manager).sendSensorEventToListeners(
                SensorEventBuilder.newBuilder().setSensor(sensor).setValues(floatArrayOf(lux)).setTimestamp(SystemClock.elapsedRealtimeNanos()).build(),
            )
        }
    }

    private fun ChargerActivity.brightness() = window.attributes.screenBrightness

    @Test
    fun overTheLockScreenItStaysLitAndDimInTheDark() {
        val light = lightSensor()
        phone(secure = true, locked = true)
        charging()
        val clock = open()
        assertFalse(clock.isFinishing)
        assertTrue(clock.lit())
        assertEquals(ChargerLight.DARK, clock.brightness())
        light(1f)
        assertEquals(ChargerLight.DARK, clock.brightness())
    }

    @Test
    fun inDaylightItIsReadable() {
        // On the charger in a car by day.
        val light = lightSensor()
        phone(secure = true, locked = true)
        charging()
        val clock = open()
        light(20_000f)
        assertEquals(ChargerLight.BRIGHT, clock.brightness())
        // Back in the dark, down again.
        light(0f)
        assertEquals(ChargerLight.DARK, clock.brightness())
    }

    @Test
    fun withNoLightSensorItKeepsToThePhonesBrightness() {
        phone(secure = true, locked = true)
        charging()
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, open().brightness())
    }

    @Test
    fun overAnUnlockedPhoneItNeverShows() {
        // Lit all night there, anyone could pull down the notifications.
        phone(secure = true, locked = false)
        charging()
        assertTrue(open().isFinishing)
    }

    @Test
    fun withNoScreenLockThereIsNothingToGuard() {
        phone(secure = false, locked = false)
        charging()
        val clock = open()
        assertFalse(clock.isFinishing)
        assertTrue(clock.lit())
    }

    @Test
    fun pluggedInButHoldingTheChargeCountsAsOnTheCharger() {
        // A phone that stops at 80% to spare its battery says "not charging" all night.
        phone(secure = true, locked = true)
        battery(BatteryManager.BATTERY_STATUS_NOT_CHARGING, BatteryManager.BATTERY_PLUGGED_AC)
        assertTrue(open().lit())
    }

    @Test
    fun takenOffTheChargerItStepsAside() {
        phone(secure = true, locked = true)
        charging()
        val clock = open()
        unplugged()
        assertTrue(clock.isFinishing)
    }

    private fun install(packageName: String, label: String) {
        val pm = shadowOf(app.packageManager)
        pm.installPackage(
            PackageInfo().apply {
                this.packageName = packageName
                applicationInfo = ApplicationInfo().apply {
                    this.packageName = packageName
                    nonLocalizedLabel = label
                }
            },
        )
        val component = ComponentName(packageName, "$packageName.Main")
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_LAUNCHER)
            },
        )
    }

    @Test
    fun anythingWaitingIsThreeDotsThatNameNoApp() {
        phone(secure = true, locked = true)
        charging()
        install("com.whatsapp", "WhatsApp")
        install("com.google.android.gm", "Gmail")
        val clock = open()
        assertEquals(emptyList<String>(), clock.icons())
        Notifications.update(setOf("com.whatsapp" to Process.myUserHandle(), "com.google.android.gm" to Process.myUserHandle()))
        idle()
        assertEquals(listOf(app.getString(R.string.charger_waiting)), clock.icons())
    }

    @Test
    fun everyMinuteItIsSomewhereElse() {
        phone(secure = true, locked = true)
        charging()
        val controller = Robolectric.buildActivity(ChargerActivity::class.java).setup().visible()
        opened += controller
        idle()
        val group = controller.get().content().views().filterIsInstance<StandbyView>().single().getChildAt(0)
        assertEquals(0f, group.translationY)
        idle(62_000)
        assertTrue(group.translationX != 0f || group.translationY != 0f)
        assertEquals(1f, group.alpha)
    }

    @Test
    fun lockedOnTheChargerTheClockComesUp() {
        // The screen went off in an app, with Android still waiting a few seconds to lock.
        Prefs(app).standbyWhenCharging = true
        phone(secure = true, locked = false)
        charging()
        ChargerActivity.startWhenLocked(app)
        assertEquals(1, locks)
        assertTrue(startedClock() != null)
    }

    @Test
    fun turnedOffInSettingsNothingComes() {
        Prefs(app).standbyWhenCharging = false
        phone(secure = true, locked = true)
        charging()
        ChargerActivity.startWhenLocked(app)
        assertNull(startedClock())
    }

    @Test
    fun powerOverTheClockJustTurnsTheScreenOff() {
        Prefs(app).standbyWhenCharging = true
        phone(secure = true, locked = true)
        charging()
        open()
        ChargerActivity.startWhenLocked(app)
        assertEquals(0, locks)
        assertNull(startedClock())
    }

    /** ActivityInfo's flag for android:turnScreenOn, hidden from the SDK. */
    private val TURN_SCREEN_ON = 0x1000000

    @Test
    fun theScreenComesOnAsTheyOpen() {
        // Only the manifest's request reaches Android in time to light a dark screen.
        for (screen in listOf(ChargerActivity::class.java)) {
            val info = app.packageManager.getActivityInfo(ComponentName(app, screen), 0)
            assertTrue(screen.simpleName, info.flags and TURN_SCREEN_ON != 0)
        }
        // Standby itself opens at screen off and must wait for the wake.
        val standby = app.packageManager.getActivityInfo(ComponentName(app, StandbyOverAppsActivity::class.java), 0)
        assertFalse(standby.flags and TURN_SCREEN_ON != 0)
    }

    @Test
    fun anUnansweredUnlockGoesWithTheScreenAndTheClockComesBack() {
        Prefs(app).standbyWhenCharging = true
        phone(secure = true, locked = true)
        charging()
        val controller = Robolectric.buildActivity(ChargerActivity::class.java).setup()
        opened += controller
        idle(1_000)
        // A tap: Android's unlock comes up, and nothing more happens.
        val view = controller.get().content().views().filterIsInstance<StandbyView>().single()
        val now = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, 10f, 10f, 0))
        idle(9_000)
        assertEquals(0, locks)
        // Dark after ten seconds, which closes it, and lit again with the clock.
        idle(1_500)
        assertEquals(1, locks)
        assertTrue(startedClock() != null)
    }

    @Test
    fun theNextAlarmShowsUnderTheClock() {
        phone(secure = true, locked = true)
        charging()
        val time = System.currentTimeMillis() + 7 * 60 * 60 * 1000L
        val operation = android.app.PendingIntent.getBroadcast(app, 0, Intent("alarm"), android.app.PendingIntent.FLAG_IMMUTABLE)
        app.getSystemService(android.app.AlarmManager::class.java)
            .setAlarmClock(android.app.AlarmManager.AlarmClockInfo(time, null), operation)
        val clock = open()
        assertTrue(clock.content().textViews().any { it.text == alarmLabel(app, time) && it.visibility == View.VISIBLE })
    }

    @Test
    fun withNoAlarmThereIsNoLine() {
        phone(secure = true, locked = true)
        charging()
        val clock = open()
        assertTrue(clock.content().textViews().none { it.contentDescription?.startsWith(app.getString(R.string.next_alarm, "")) == true && it.visibility == View.VISIBLE })
    }

    /** A reading as the weather keeps it, just taken: nothing is asked of the network. */
    private fun reading(temperature: Int) {
        app.getSharedPreferences("weather", Context.MODE_PRIVATE).edit()
            .putInt("temperature", temperature)
            .putInt("code", 0)
            .putLong("time", System.currentTimeMillis())
            .putString("unit", "celsius")
            .commit()
    }

    @Test
    fun theWeatherFollowsTheNightWithTheClockNeverLeaving() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(app.getSystemService(TelephonyManager::class.java)).setNetworkCountryIso("br")
        Prefs(app).setWeather(ClockScreen.STANDBY, true)
        phone(secure = true, locked = true)
        charging()
        reading(21)
        val clock = open()
        assertTrue(clock.content().textViews().any { it.text == "21°" })
        // Hours later, still up: a minute goes by.
        reading(14)
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        idle()
        assertTrue(clock.content().textViews().any { it.text == "14°" })
    }

    @Test
    fun theScreenTurnedBackOnKeepsTheClockAway() {
        Prefs(app).standbyWhenCharging = true
        phone(secure = true, locked = true)
        charging()
        ChargerActivity.startWhenLocked(app)
        idle(1_000)
        // Power again a second later, to type the PIN: nothing comes over it.
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        assertNull(startedClock())
        // The next time the screen goes off, it does.
        ChargerActivity.startWhenLocked(app)
        assertTrue(startedClock() != null)
    }

    @Test
    fun pluggingInTurnsTheScreenOnAndTheClockStillComes() {
        Prefs(app).standbyWhenCharging = true
        phone(secure = true, locked = true)
        charging()
        ChargerActivity.onPlugged(app)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        assertTrue(startedClock() != null)
    }

    /** Hours of one's own around now, or as far from it as the day allows. */
    private fun hours(now: Boolean) {
        val minute = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        val start = if (now) minute - 60 else minute + 660
        Prefs(app).chargerSchedule = ChargerSchedule.CUSTOM
        Prefs(app).chargerOwnHours = DayHours((start + 1440) % 1440, (start + 120) % 1440)
    }

    @Test
    fun itComesOnlyWithinItsHours() {
        Prefs(app).standbyWhenCharging = true
        phone(secure = true, locked = true)
        charging()
        hours(now = false)
        assertFalse(ChargerActivity.wanted(app))
        ChargerActivity.onPlugged(app)
        assertNull(startedClock())
        hours(now = true)
        assertTrue(ChargerActivity.wanted(app))
        ChargerActivity.onPlugged(app)
        assertTrue(startedClock() != null)
    }

    @Test
    fun whenItsHoursEndTheLockScreenComesBack() {
        phone(secure = true, locked = true)
        charging()
        hours(now = true)
        val clock = open()
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        idle()
        assertFalse(clock.isFinishing)
        hours(now = false)
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        idle()
        assertTrue(clock.isFinishing)
    }

    @Test
    fun aNewPhoneStartsWithoutIt() {
        assertFalse(Prefs(app).standbyWhenCharging)
        // A later update changes nothing.
        updated()
        assertFalse(Prefs(app).standbyWhenCharging)
    }

    @Test
    fun aPhoneThatAlreadyHadItKeepsIt() {
        app.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().clear().commit()
        updated()
        assertTrue(Prefs(app).standbyWhenCharging)
    }

    private fun updated() {
        shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).apply {
            firstInstallTime = 1_000
            lastUpdateTime = 2_000
        }
    }
}
