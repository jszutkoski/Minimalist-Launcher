package com.jszutkoski.launcher

import android.app.Activity
import java.util.concurrent.Executor

/**
 * Every way into an app goes through here: straight in, or after the breathing pause for the
 * apps on its list and for those past their daily limit.
 */
class PauseGate(
    private val activity: Activity,
    private val prefs: Prefs,
    private val repo: AppRepository,
    private val view: PauseView,
    private val background: Executor,
    /** Home is in front: otherwise nothing opens behind the user's back. */
    private val inFront: () -> Boolean,
    /** The pause is about to cover home. */
    private val onPause: () -> Unit,
) {
    private var checkingLimit = false

    /**
     * Runs [open] now, or after the breathing pause for the apps on its list. An app with a
     * daily limit first has its day read (off the main thread, a moment): past the limit, the
     * long pause, whether or not it pauses otherwise.
     */
    fun through(app: App, open: () -> Unit) {
        val paused = app.key in prefs.pauseApps
        val limit = prefs.dailyLimits[app.key]?.takeIf { ScreenTime.hasAccess(activity) }
        if (limit == null) {
            if (paused) show(app, open) else open()
            return
        }
        // A second tap while the day is read opens nothing twice.
        if (checkingLimit) return
        checkingLimit = true
        background.execute {
            val day = ScreenTime.appToday(activity, app.component.packageName)
            activity.runOnUiThread {
                checkingLimit = false
                if (!inFront()) return@runOnUiThread
                if (paused || DailyLimit.isPast(day, limit)) show(app, open, day, limit) else open()
            }
        }
    }

    /**
     * The same for a way into an app known only by its package (a search in YouTube, a WhatsApp
     * chat, the browser): paused if any of that package's entries is.
     */
    fun through(packageName: String?, open: () -> Unit) {
        val limits = prefs.dailyLimits
        val held = packageName?.let { pkg ->
            repo.apps.firstOrNull { it.component.packageName == pkg && (it.key in prefs.pauseApps || it.key in limits) }
        }
        if (held != null) through(held, open) else open()
    }

    /**
     * The breath before [app]. With its day so far already read ([day], for a daily [limit]),
     * the long pause once past the limit; otherwise today's use fills in as soon as it is read,
     * when usage access is on.
     */
    private fun show(app: App, open: () -> Unit, day: ScreenTime.AppDay? = null, limit: Int? = null) {
        onPause()
        val past = if (day != null && limit != null && DailyLimit.isPast(day, limit)) DailyLimit.format(limit) else null
        view.show(app, day?.let { DailyLimit.usageLine(activity, it) }, past, open)
        if (day != null || !ScreenTime.hasAccess(activity)) return
        background.execute {
            val today = ScreenTime.appToday(activity, app.component.packageName)
            activity.runOnUiThread { if (view.isShowing) view.setUsage(DailyLimit.usageLine(activity, today)) }
        }
    }
}
