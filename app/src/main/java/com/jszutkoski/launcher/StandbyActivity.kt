package com.jszutkoski.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import java.util.Calendar

/**
 * The bedside clock as its own screen, allowed to show over the lock screen. When the phone
 * locks while it is open, pressing power brings it back instead of the lock screen. It shows
 * the time, the weather and which messages are waiting, nothing that can be opened:
 * tapping asks for the PIN or fingerprint first, and unlocking by any means closes it. On the
 * charger, once the phone locks, [ChargerActivity] takes over for the night.
 */
open class StandbyActivity : BedsideActivity() {
    private var plugged = false
    /** Our own fingerprint prompt while it is up, to take it down if standby closes first. */
    private var prompt: CancellationSignal? = null
    /** The fingerprint or PIN was given here, so leaving needs no lock behind it. */
    private var confirmed = false
    /** Home or recents came while our own prompt was up: handled once the prompt is gone. */
    private var leftWhileAsking = false
    private var stopped = false
    /** When the screen last came on with standby up, or standby opened on a lit screen. */
    private var awakeSince = SystemClock.elapsedRealtime()
    private val id = System.identityHashCode(this)

    private val sleep = Runnable { goDark() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Set before the first frame, so the screen lights up as near the chosen level as Android
        // allows. Left to the system, nothing is overridden.
        applyBrightness()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.hold, R.anim.fade_out)
        }
    }

    override fun onStart() {
        super.onStart()
        stopped = false
    }

    override fun onResume() {
        // Back in front: whatever came over it (our own PIN pad) was not someone leaving.
        leftWhileAsking = false
        super.onResume()
    }

    // Unlocked, only Minimalist's accessibility service can keep the way in guarded (by
    // locking at home or the shade): without it, standby shows over the lock screen alone.
    override fun mayShow() = canShow(this)

    override fun onShown() {
        shown += id
        applyBrightness()
        scheduleSleep()
    }

    override fun onScreenOn() {
        awakeSince = SystemClock.elapsedRealtime()
        scheduleSleep()
    }

    /** Brightness that follows the time of day. */
    override fun onMinute() = applyBrightness()

    /**
     * Off the charger, over the lock screen, standby goes dark after a few untouched seconds,
     * as the lock screen itself does, rather than at the phone's longer screen timeout; with
     * Android's unlock up and left unanswered too, which goes with the screen. Needs
     * Minimalist's accessibility service, which turns the screen off by locking again.
     */
    private fun scheduleSleep() {
        handler.removeCallbacks(sleep)
        if (id in shown && locked && screenOn && !plugged) handler.postDelayed(sleep, SLEEP_MS)
    }

    private fun goDark() {
        if (id !in shown || !locked || !screenOn || plugged || isFinishing || LockService.inCall(this)) return
        note("dark")
        unlockAsked = false
        LockService.lock()
    }

    /** The brightness chosen for standby, for its own window only: the phone's setting stays as it is. */
    private fun applyBrightness() {
        val level = prefs.standbyBrightness.level(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
        if (window.attributes.screenBrightness == level) return
        window.attributes = window.attributes.apply { screenBrightness = level }
    }

    override fun onStop() {
        super.onStop()
        // Covered by something else with the screen on (a call, an alarm, an app opened from a
        // notification): no longer in front, so the next screen off must bring it back on top.
        // Stopped by the screen going off, it is still what the wake will show.
        if (screenOn) leaveFront()
        handler.removeCallbacks(sleep)
        stopped = true
        // Home or recents while our prompt was up, and the prompt already gone without the
        // fingerprint or PIN: left like any other way.
        if (leftWhileAsking && !unlockAsked && screenOn) left()
    }

    override fun onDestroy() {
        // Closed under its own prompt (home clears the home task): left like any other way.
        if (leftWhileAsking) left()
        prompt?.cancel()
        leaveFront()
        super.onDestroy()
    }

    /**
     * Android calls this when the user leaves for home, but also right after standby is put
     * on top at screen off. The copy over other apps must survive that, or it closes before
     * the screen ever wakes; it simply waits behind until the next screen off brings it back.
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        note("user leaving")
        // With the screen off this is just the launch at screen off, not the user leaving.
        if (!screenOn) return
        // Our own prompt is up, and the PIN pad opening over standby lands here too. Only if
        // the prompt then goes without the fingerprint or PIN, with standby out of sight, was
        // this home or recents.
        if (unlockAsked) {
            leftWhileAsking = true
            return
        }
        left()
    }

    /**
     * Home or recents. On a phone that was never locked, past the grace period, the phone locks
     * now, or that swipe would get straight in.
     */
    private fun left() {
        leftWhileAsking = false
        leaveFront()
        if (!locked && needsUnlock()) LockService.lock()
        if (this !is StandbyOverAppsActivity) finish()
    }

    /**
     * Something of the system's came over standby: the notification shade, quick settings or the
     * power menu (a call or an alarm too, but those are left alone). On a phone that is still
     * unlocked, past the grace period, the shade would hand anyone the messages and their reply
     * boxes; so the phone locks there and then, as pressing home does. Over the lock screen the
     * shade is Android's own, as it is without standby, and shows what Android's lock-screen
     * settings allow.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Our own fingerprint prompt or PIN pad, standby closing, or the screen going off.
        if (hasFocus || unlockAsked || isFinishing || !screenOn || LockService.inCall(this)) return
        if (!locked && needsUnlock()) LockService.lock()
    }

    private fun leaveFront() {
        shown -= id
    }

    /** Put on top again at a later screen off: a fresh look, so a fresh grace period. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        awakeSince = SystemClock.elapsedRealtime()
    }

    /**
     * The phone has a PIN, pattern or password, nobody has given it yet, and the grace period is
     * over. For the first seconds after the screen comes on (or standby opens), a phone Android
     * has not locked yet goes straight in, as it would without standby: a screen that timed out
     * a moment ago should not need the fingerprint. Kept awake longer, standby guards the phone
     * itself.
     */
    private fun needsUnlock(): Boolean {
        if (confirmed || !secure) return false
        return SystemClock.elapsedRealtime() - awakeSince > GRACE_MS
    }

    /**
     * On a phone that is still unlocked: straight in during the grace period, the fingerprint or
     * PIN after it, so a standby kept awake by the charger still guards the phone.
     */
    override fun leaveUnlocked() {
        if (needsUnlock()) confirmIdentity() else finish()
    }

    /** Ten seconds for the fingerprint or PIN, then dark. */
    override fun onUnlockAsked() = scheduleSleep()

    override fun onUnlockDropped() = scheduleSleep()

    private fun confirmIdentity() {
        if (unlockAsked) return
        unlockAsked = true
        val signal = CancellationSignal().also { prompt = it }
        BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.unlock))
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
            .build()
            .authenticate(
                signal,
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        unlockAsked = false
                        prompt = null
                        confirmed = true
                        finish()
                    }

                    // Cancelled or too many tries: standby stays, and the next tap asks again.
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        unlockAsked = false
                        prompt = null
                        // Taken away by home or recents, with standby out of sight now.
                        if (leftWhileAsking && stopped) left()
                    }
                },
            )
    }

    /**
     * A glyph for each app with notifications waiting, from the notification listener, leaving
     * out the apps muted in settings. Over the lock screen only if allowed, as they tell anyone
     * looking that messages came in.
     */
    override fun showWaiting() {
        val allowed = !(locked && secure) || prefs.lockScreenGlyphs
        if (!allowed) {
            view.showWaiting(emptyList()) { "" }
            return
        }
        val dialer = dialer
        view.showWaiting(AppGlyphs.waiting(waitingApps(), AppGlyphs.lookup(this))) { icon ->
            icon.packages.joinToString(", ") { label(if (it in Packages.CALLS) dialer ?: it else it) }
        }
    }

    private fun label(packageName: String): String = try {
        packageManager.getApplicationInfo(packageName, 0).loadLabel(packageManager).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        packageName
    }

    override fun onBattery(battery: BatteryState) {
        plugged = battery.plugged
        scheduleSleep()
    }

    companion object {
        /** How long after the screen comes on a still-unlocked phone opens without the fingerprint. */
        private const val GRACE_MS = 10_000L

        /** Off the charger, over the lock screen: how long standby stays lit untouched. */
        private const val SLEEP_MS = 10_000L

        /** The standby screens in front (or in front when the screen went off), by instance. */
        private val shown = mutableSetOf<Int>()

        /** A standby screen is showing, or was when the screen went off. */
        val inFront get() = shown.isNotEmpty()

        /**
         * Standby may show: over the lock screen, on a phone with no screen lock, or with
         * Minimalist's accessibility service on, which is what locks the phone when someone
         * leaves standby on an unlocked phone without the fingerprint or PIN.
         */
        fun canShow(context: Context): Boolean {
            val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return true
            return keyguard.isKeyguardLocked || !keyguard.isDeviceSecure || LockService.isEnabled(context)
        }

        /**
         * From the screen-off receiver: in a task of its own above whatever app was open, so
         * that app returns after unlocking. Nothing to do if standby is already up.
         */
        fun startOnTop(context: Context) = open(context, StandbyOverAppsActivity::class.java)

        /** From the screen-off receiver when home was showing: into the home task, on top of home. */
        fun startOverHome(context: Context) = open(context, StandbyActivity::class.java)

        /**
         * From the home screen: in the home task, so it fades in. A separate task would open
         * with the system's sideways app animation instead.
         */
        fun start(activity: Activity) {
            activity.startActivity(
                Intent(activity, StandbyActivity::class.java),
                ActivityOptions.makeCustomAnimation(activity, R.anim.fade_in, R.anim.hold).toBundle(),
            )
        }
    }
}

/** The same bedside clock in its own task, for when it covers another app at screen off. */
class StandbyOverAppsActivity : StandbyActivity()
