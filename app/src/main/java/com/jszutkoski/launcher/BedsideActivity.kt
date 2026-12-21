package com.jszutkoski.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.TelecomManager
import android.view.WindowInsetsController
import android.window.OnBackInvokedDispatcher

/**
 * What the two bedside clocks share, [StandbyActivity] and [ChargerActivity]: the screen itself
 * over the lock screen, the time, the weather, the charge and what is waiting kept up to date,
 * and the way out through Android's own unlock. When each may show, how bright, and when the
 * phone locks is their own.
 */
abstract class BedsideActivity : Activity() {
    protected val prefs by lazy { Prefs(this) }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    protected val screenOn get() = power?.isInteractive == true
    protected val locked get() = keyguard?.isKeyguardLocked == true
    protected val secure get() = keyguard?.isDeviceSecure == true

    protected lateinit var view: StandbyView
        private set

    /** Android's unlock (or a prompt of our own) was asked for and not answered yet. */
    protected var unlockAsked = false

    /** Main-thread timers that must run while the screen is off, too. */
    protected val handler = Handler(Looper.getMainLooper())

    private val notificationsChanged: () -> Unit = { showWaiting() }

    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Android's unlock went with the screen: the next tap asks again.
            if (locked) unlockAsked = false
            view.ignoreTaps(WAKE_TAP_MS)
            view.refreshClock()
            showWaiting()
            onScreenOn()
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateBattery(intent)
    }

    /** Each minute, the time is caught up if its own timer runs late. */
    private val minuteReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            view.refreshClock()
            onMinute()
        }
    }

    /** Unlocked with the fingerprint or face while showing: the phone is wanted, so step aside. */
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    /** Whether this clock may be on the screen as the phone is now; otherwise it closes. */
    protected abstract fun mayShow(): Boolean

    /** In front, with everything on it up to date. */
    protected abstract fun onShown()

    /** The glyphs for the notifications waiting. */
    protected abstract fun showWaiting()

    protected abstract fun onBattery(battery: BatteryState)

    /** The screen came on over this clock. */
    protected open fun onScreenOn() = Unit

    protected open fun onMinute() = Unit

    /** Android's unlock is coming up. */
    protected abstract fun onUnlockAsked()

    /** Android's unlock went away with no answer: the clock stays, and the next tap asks again. */
    protected abstract fun onUnlockDropped()

    /** A tap or back with the phone not locked. */
    protected open fun leaveUnlocked() = finish()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        edgeToEdge()
        view = StandbyView(this, ::leave)
        setContentView(view)
        Notifications.addListener(notificationsChanged)
        showWaiting()

        // Bars stay, with dark icons on black: nearly invisible. Hidden bars flash in for a
        // moment on every wake before Android applies the request again.
        val dark = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(dark, dark)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { leave() }
        }

        // Sticky: registering returns the current charge right away.
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let(::updateBattery)
        registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        registerReceiver(screenOnReceiver, IntentFilter(Intent.ACTION_SCREEN_ON))
        registerReceiver(minuteReceiver, IntentFilter(Intent.ACTION_TIME_TICK))
    }

    override fun onResume() {
        super.onResume()
        note("resumed")
        if (!mayShow()) {
            finish()
            return
        }
        // Kept behind other apps for days, so the screen chosen meanwhile is applied on each return.
        view.setScreen(prefs.standbyScreen)
        view.refreshClock()
        view.ignoreTaps(WAKE_TAP_MS)
        view.show()
        showWaiting()
        showWeather()
        onShown()
    }

    override fun onPause() {
        super.onPause()
        note("paused")
    }

    override fun onStop() {
        super.onStop()
        note("stopped")
        // Nobody sees it drift; it starts again on the way back.
        view.hold()
    }

    override fun onDestroy() {
        note("destroyed")
        handler.removeCallbacksAndMessages(null)
        Notifications.removeListener(notificationsChanged)
        unregisterReceiver(batteryReceiver)
        unregisterReceiver(unlockReceiver)
        unregisterReceiver(screenOnReceiver)
        unregisterReceiver(minuteReceiver)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        note("new intent")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        note("focus=$hasFocus")
    }

    // Android 11 and 12 only: from 13 on, back reaches the OnBackInvokedCallback instead.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Only reached below Android 13; newer versions use OnBackInvokedCallback.")
    override fun onBackPressed() = leave()

    /** A step for the log, with the phone's state at that moment. */
    protected fun note(step: String) =
        StandbyLog.note(this, "${javaClass.simpleName} $step screenOn=$screenOn locked=$locked asking=$unlockAsked")

    /** A tap or back. Over the lock screen, Android's own unlock, and the phone once it is given. */
    private fun leave() {
        val keyguard = keyguard
        if (keyguard == null || !locked) {
            leaveUnlocked()
            return
        }
        if (unlockAsked) return
        unlockAsked = true
        note("unlock asked")
        onUnlockAsked()
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    note("unlocked")
                    finish()
                }

                // Back out of the PIN pad.
                override fun onDismissCancelled() = dropped("unlock cancelled")

                override fun onDismissError() = dropped("unlock error")

                private fun dropped(step: String) {
                    unlockAsked = false
                    note(step)
                    onUnlockDropped()
                }
            },
        )
    }

    private fun updateBattery(intent: Intent) {
        val battery = BatteryState.from(intent) ?: return
        view.updateBattery(battery)
        onBattery(battery)
    }

    /** The last reading under the clock, fetched again when it is over half an hour old. */
    protected fun showWeather() {
        if (!prefs.weather(ClockScreen.STANDBY) || !Weather.hasAccess(this)) {
            view.showWeather(null)
            return
        }
        view.showWeather(Weather.cached(this))
        if (Weather.isFresh(this)) return
        Weather.refresh(this) { now ->
            if (now != null) runOnUiThread { if (!isDestroyed) view.showWeather(now) }
        }
    }

    /** The phone app: missed calls come from Android's call service, and belong to it. */
    protected val dialer: String? get() = getSystemService(TelecomManager::class.java)?.defaultDialerPackage

    /**
     * The apps with notifications waiting, from the notification listener, leaving out the apps
     * muted in settings.
     */
    protected fun waitingApps(): List<String> {
        val muted = prefs.standbyMuted
        val dialer = dialer
        return Notifications.waitingApps().filter { app ->
            val call = app in Packages.CALLS
            val owner = if (call) dialer ?: app else app
            // Only apps with a home screen entry: not the system's own passing notes.
            owner !in muted && (call || packageManager.getLaunchIntentForPackage(app) != null)
        }
    }

    companion object {
        /** After the screen comes on, how long a touch is taken for the end of the wake gesture. */
        private const val WAKE_TAP_MS = 700L

        /** From a receiver, with no activity to start it from: in a task of its own, or its affinity's. */
        @JvmStatic
        protected fun open(context: Context, screen: Class<out BedsideActivity>, flags: Int = 0) {
            try {
                context.startActivity(Intent(context, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or flags))
            } catch (e: RuntimeException) {
                // A launch Android refuses from the background is dropped without a word; this
                // is only for the screen itself failing to start.
                warn("${screen.simpleName} could not open", e)
            }
        }
    }
}
