package com.jszutkoski.launcher

import android.app.AlarmManager
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import kotlin.math.abs

/**
 * The clock for the night on the charger: once the phone locks there, the screen comes on with
 * the bedside clock, the weather, the next alarm and, when anything is waiting, three dots that
 * never say from which app. Only as bright as the light around it calls for, lit for as long
 * as the phone is plugged in, and somewhere new on the screen every minute. Only over the lock
 * screen (or on a phone with no screen lock): tapping goes to Android's own unlock, unlocking by
 * any means closes it, and so does unplugging.
 */
class ChargerActivity : BedsideActivity() {
    /** Plugged in at the last reading: unplugging after that closes it. */
    private var plugged = false

    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val light by lazy { sensors?.getDefaultSensor(Sensor.TYPE_LIGHT) }

    /** The light around the phone, as the sensor reports a change in it. */
    private val lightListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) = followLight(ChargerLight.brightness(event.values[0]))

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val unlockUnanswered = Runnable { closeUnlock() }

    private val alarmReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = showAlarm()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The screen comes on as it opens: turnScreenOn in the manifest, which Android reads in
        // time, and only for an opening, so pressing power over it later just turns it off.
        super.onCreate(savedInstanceState)
        view.wanders = true
        // Dark until the light sensor says otherwise: a glow on the bedside table. With no
        // sensor to tell, the phone's own brightness.
        val start = if (light != null) ChargerLight.DARK else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = window.attributes.apply { screenBrightness = start }
        registerReceiver(alarmReceiver, IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED))
    }

    override fun onStart() {
        super.onStart()
        light?.let { sensors?.registerListener(lightListener, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    // Never lit over an unlocked phone, where anyone could pull down the notifications.
    override fun mayShow() = canShow(this) && prefs.chargerHours.isNow()

    override fun onShown() {
        showing = true
        showAlarm()
    }

    // Android's unlock went with the screen.
    override fun onScreenOn() = handler.removeCallbacks(unlockUnanswered)

    /**
     * Its hours over, the lock screen under it. Until then, the alarm, which drops its weekday once it is less than a day away, and the weather, as the
     * clock stays up all night without ever coming back to the front.
     */
    override fun onMinute() {
        if (!prefs.chargerHours.isNow()) {
            finish()
            return
        }
        showAlarm()
        if (showing) showWeather()
    }

    /**
     * The window brightness for the light now. Small changes are let go, so a shadow passing
     * doesn't keep nudging it; Android eases the screen from one level to the next.
     */
    private fun followLight(level: Float) {
        val now = window.attributes.screenBrightness
        if (now >= 0f && abs(now - level) < LIGHT_STEP && level != ChargerLight.DARK) return
        if (now == level) return
        window.attributes = window.attributes.apply { screenBrightness = level }
    }

    /** The next alarm under the weather, so the night's end is there at a glance. */
    private fun showAlarm() = view.showAlarm(nextAlarmTime(this)?.let { alarmLabel(this, it) })

    override fun onStop() {
        super.onStop()
        // Covered with the screen on (a call, an alarm): the next screen off brings it back.
        // Stopped by the screen going off, it is still what the wake will show.
        if (screenOn) showing = false
        // Nobody sees it: no need to follow the light.
        sensors?.unregisterListener(lightListener)
    }

    override fun onDestroy() {
        showing = false
        unregisterReceiver(alarmReceiver)
        super.onDestroy()
    }

    override fun onUnlockAsked() {
        handler.postDelayed(unlockUnanswered, UNLOCK_WAIT_MS)
    }

    override fun onUnlockDropped() = handler.removeCallbacks(unlockUnanswered)

    /**
     * Android's unlock left unanswered: no app can close it, but Android does as the screen goes
     * off. So the screen goes dark (locking again, through Minimalist's accessibility service)
     * and the clock lights it again a moment later, as after any lock on the charger.
     */
    private fun closeUnlock() {
        if (!unlockAsked || isFinishing || !screenOn || !locked || LockService.inCall(this)) return
        note("unlock unanswered")
        unlockAsked = false
        if (LockService.lock()) startWhenLocked(this, again = true)
    }

    /** Three dots when anything is waiting, whatever it is and from whichever app. */
    override fun showWaiting() {
        val apps = waitingApps()
        val dots = if (apps.isEmpty()) emptyList() else listOf(AppGlyphs.Waiting(R.drawable.ic_more, apps))
        view.showWaiting(dots) { getString(R.string.charger_waiting) }
    }

    override fun onBattery(battery: BatteryState) {
        // Charging or holding at a limit: either way, on the charger.
        if (battery.plugged) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // Taken off the charger: the phone is picked up, so Android's lock screen is next.
            if (plugged) finish()
        }
        plugged = battery.plugged
    }

    companion object {
        /** The least change in brightness worth making as the light changes. */
        private const val LIGHT_STEP = 0.04f

        /** How long Android's unlock stays up over the clock unanswered. */
        private const val UNLOCK_WAIT_MS = 10_000L

        /** In front, or was when the screen went off. */
        @Volatile
        var showing = false
            private set

        /** From the screen going off, or the phone locking, to the clock lighting it again. */
        private const val DELAY_MS = 3_000L

        private val timer = Handler(Looper.getMainLooper())

        /** On its way: the screen just went off, and the clock follows once the phone is locked. */
        private var pending: Runnable? = null

        /** Over the lock screen, or on a phone with no screen lock: nothing there to guard. */
        fun canShow(context: Context): Boolean {
            val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return true
            return keyguard.isKeyguardLocked || !keyguard.isDeviceSecure
        }

        /** Turned on in settings, and within its hours. */
        private fun isOn(context: Context) = Prefs(context).run { standbyWhenCharging && chargerHours.isNow() }

        /** On, and on the charger now. */
        fun wanted(context: Context): Boolean = isOn(context) && BatteryState.now(context)?.plugged == true

        /**
         * At screen off on the charger (Minimalist's accessibility service hears it): the phone
         * is locked at once if Android would wait a few seconds first, so the screen that comes
         * back on a few seconds later is over the lock screen, with this clock. Nothing to do if it is
         * already there: pressing power over it just turns the screen off; unless it is the clock
         * itself that turned the screen off ([again]), and lights it again.
         *
         * Someone turning the screen back on meanwhile wants the phone, perhaps with the PIN pad
         * already up: the clock stays away until the next time the screen goes off. Not so when
         * [plugging] in, which turns the screen on by itself.
         */
        fun startWhenLocked(context: Context, again: Boolean = false, plugging: Boolean = false) {
            if ((showing && !again) || pending != null) return
            val keyguard = context.getSystemService(KeyguardManager::class.java)
            if (keyguard != null && keyguard.isDeviceSecure && !keyguard.isKeyguardLocked && !LockService.lock()) return
            val app = context.applicationContext
            val screenBackOn = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    pending?.let(timer::removeCallbacks)
                    pending = null
                    app.unregisterReceiver(this)
                }
            }
            val start = Runnable {
                pending = null
                if (!plugging) app.unregisterReceiver(screenBackOn)
                if ((showing && !again) || LockService.inCall(app) || !wanted(app) || !canShow(app)) return@Runnable
                open(app, ChargerActivity::class.java, Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            pending = start
            if (!plugging) app.registerReceiver(screenBackOn, IntentFilter(Intent.ACTION_SCREEN_ON))
            timer.postDelayed(start, DELAY_MS)
        }

        /** Plugged in while locked: the clock for the night, without waiting for the screen to go off. */
        fun onPlugged(context: Context) {
            val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return
            if (keyguard.isKeyguardLocked && isOn(context) && !LockService.inCall(context)) {
                startWhenLocked(context, plugging = true)
            }
        }
    }
}
