package com.jszutkoski.launcher

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.cos

/** Below this charge, and not charging, the battery shows in red. */
const val LOW_BATTERY = 0.15f

/**
 * Where most phones start coloring the battery in their status bar. Android has no public
 * setting for it: AOSP warns at 15%, many makers at 20%.
 */
const val TINTED_BATTERY = 0.20f

/**
 * The charge as the battery broadcast reports it, shared by home and standby. [plugged] is on
 * the charger whether or not it charges: a phone holding at 80% to spare the battery reports
 * "not charging" while it is plugged in all night.
 */
class BatteryState(val fraction: Float, val charging: Boolean, val plugged: Boolean = charging) {
    val low get() = !charging && fraction <= LOW_BATTERY

    /** Android's own battery icon is likely orange or red now. */
    val tintsStatusBar get() = !charging && fraction <= TINTED_BATTERY

    companion object {
        /** The charge right now: a sticky broadcast answers at once, with no receiver kept. */
        fun now(context: Context): BatteryState? =
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let(::from)

        /** Null when the broadcast carries no usable level. */
        fun from(intent: Intent): BatteryState? {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return null
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val plugged = charging || intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            return BatteryState(level / scale.toFloat(), charging, plugged)
        }
    }
}

/** Charging: one breath in or out. Full on the charger: slower still, in green. */
private const val BREATH_MS = 1400
private const val SLOW_MS = 2400

/**
 * A breath drawn at these steps rather than every frame: the battery is lit all night on the
 * charger, and redrawing it at 120 Hz would keep the panel and GPU busy for nothing. About 16
 * steps a second: smooth enough for a slow fade.
 */
const val BREATH_FRAME_MS = 60L

/** Full on the charger the pulse is slower, and needs fewer steps still: all night long. */
const val FULL_FRAME_MS = 150L

fun breathFrame(full: Boolean) = if (full) FULL_FRAME_MS else BREATH_FRAME_MS

/** The charging battery's alpha now, fading in and out since [start] (uptime). */
fun breathAlpha(start: Long, full: Boolean): Int {
    val period = if (full) SLOW_MS else BREATH_MS
    val low = if (full) 110 else 90
    val phase = ((SystemClock.uptimeMillis() - start) % (2 * period)) / period.toDouble()
    return (low + (255 - low) * (0.5 + 0.5 * cos(PI * phase))).toInt()
}
