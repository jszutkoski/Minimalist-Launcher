package com.jszutkoski.launcher

import android.app.Activity
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextClock
import java.util.Locale
import java.util.concurrent.Executor

/**
 * The top of the home screen: the clock with the battery, the date with the next alarm beside
 * it, the weather and today's screen time, each on its own line or all in one row for the
 * panel. Kept up to date between [start] and [stop]; what takes reading goes to [background].
 */
class HomeClock(private val activity: Activity, private val prefs: Prefs, private val background: Executor) {
    // The clock widget: the time with the battery, a hairline exactly as wide as the time
    // with the percentage set into it where the fill ends, or an analog face with the
    // battery set into it. The date goes above or below it, or nowhere.
    private val face = ClockFace(activity, pressable = true).apply {
        setOnTimeClick { SystemActions.openAlarms(activity) }
        battery.setOnClickListener { SystemActions.openBatteryUsage(activity) }
        // The battery line is a few dp tall: its touch area reaches 48dp, like any button.
        battery.addOnLayoutChangeListener { bar, _, _, _, _, _, _, _, _ ->
            val area = Rect().also(bar::getHitRect)
            val extra = ((dp(48) - area.height()) / 2).coerceAtLeast(0)
            area.inset(0, -extra)
            touchDelegate = TouchDelegate(area, bar)
        }
    }
    private val date = TextClock(activity).apply {
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM")
        format12Hour = pattern
        format24Hour = pattern
        setTextColor(pressable(Palette.SECONDARY))
        typeface = weight(400)
        letterSpacing = 0.02f
        setPadding(0, dp(10), 0, dp(10))
        setOnClickListener { SystemActions.openCalendar(activity) }
    }
    private val alarmDot = activity.text("·", 15f, Palette.TERTIARY, 400).apply {
        setPadding(dp(10), dp(10), dp(10), dp(10))
        visibility = View.GONE
    }
    private val alarmText = activity.text("", 15f, Palette.SECONDARY, 400).apply {
        letterSpacing = 0.02f
        setPadding(0, dp(10), dp(8), dp(10))
        visibility = View.GONE
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_alarm, 0, 0, 0)
        compoundDrawablePadding = dp(5)
        compoundDrawableTintList = pressable(Palette.SECONDARY)
        setOnClickListener { SystemActions.openAlarms(activity) }
    }
    private val dateRow = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(date)
        addView(alarmDot)
        addView(alarmText)
    }
    private val weatherText = activity.text("", 17f, Palette.SECONDARY, 400).apply {
        letterSpacing = 0.02f
        visibility = View.GONE
    }
    private val screenTimeText = activity.text("", 17f, Palette.SECONDARY, 400).apply {
        letterSpacing = 0.02f
        visibility = View.GONE
        setPadding(0, 0, 0, dp(8))
        setOnClickListener { SystemActions.openDigitalWellbeing(activity) }
    }
    private val panel = HomePanel(
        activity,
        onScreenTime = { SystemActions.openDigitalWellbeing(activity) },
        onBattery = { SystemActions.openBatteryUsage(activity) },
    ).apply { visibility = View.GONE }

    /** The date's row goes above the clock, as chosen; otherwise under it. */
    private var dateAbove = true
    private var panelLayout = false

    /** Today's screen time as last read, to show at once while it is read again. */
    private var lastScreenTime: Long? = null

    private val alarmReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateAlarm()
    }
    private val alarmRefresh = Runnable { updateAlarm() }

    /** The screen coming on, and every minute: the clock catches up if its own timer ran late. */
    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    /** Into the home [column], after whatever is there already. */
    fun addTo(column: LinearLayout) {
        listOf(
            dateRow,
            face,
            // Optional, each on its own line under the clock: the weather, then today's screen time.
            weatherText,
            screenTimeText,
            // Or all of it in one row, with the battery, for the panel layout.
            panel,
        ).forEach {
            column.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    fun start() {
        activity.registerReceiver(alarmReceiver, IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED))
        activity.registerReceiver(
            timeReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
        )
        refresh()
        updateAlarm()
    }

    fun stop() {
        activity.unregisterReceiver(alarmReceiver)
        activity.unregisterReceiver(timeReceiver)
        dateRow.removeCallbacks(alarmRefresh)
    }

    /** The time and the date as they are now. */
    fun refresh() {
        face.refresh()
        date.refreshTime()
    }

    fun showBattery(battery: BatteryState) {
        face.showBattery(battery, number = true)
        panel.showBattery(battery)
    }

    /**
     * The look, layout, size and alignment chosen in settings, with the weather and the screen
     * time as last read, so the new layout shows whole at once rather than filling in after.
     */
    fun render() {
        val scale = prefs.textSize.scale
        val alignment = if (prefs.centerFavorites) Gravity.CENTER_HORIZONTAL else Gravity.START
        panelLayout = prefs.homeLayout == HomeLayout.PANEL
        // The panel keeps the digits' weight and size, always digital and with the date above.
        val look = prefs.clockLook(ClockScreen.HOME).let {
            if (panelLayout) it.copy(design = ClockDesign.DIGITAL, date = DatePosition.ABOVE) else it
        }
        face.apply(
            look,
            digitsSp = 100f * scale,
            analogDp = 220f * scale,
            labelSp = 13f * scale,
            gravity = alignment,
            maxWidth = activity.resources.displayMetrics.widthPixels - 2 * activity.dp(SIDE_MARGIN_DP),
            gap = activity.dp(GAP_DP),
            // The battery is in the panel.
            batteryLine = !panelLayout,
        )
        listOf(date, alarmDot, alarmText, screenTimeText, weatherText).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f * scale)
        }
        panel.setTextScale(scale)
        panel.visibility = if (panelLayout) View.VISIBLE else View.GONE
        // The date's row above the clock or below it; hidden, only the next alarm stays there.
        dateAbove = look.date == DatePosition.ABOVE
        (dateRow.parent as ViewGroup).let { column ->
            val params = dateRow.layoutParams
            column.removeView(dateRow)
            column.addView(dateRow, column.indexOfChild(face) + if (dateAbove) 0 else 1, params)
        }
        date.visibility = if (look.date == DatePosition.HIDDEN) View.GONE else View.VISIBLE

        listOf(face, dateRow, screenTimeText, weatherText, panel).forEach {
            (it.layoutParams as LinearLayout.LayoutParams).gravity = alignment
        }
        // Left aligned, the first glyph lines up with the text margin, not its padding.
        (panel.layoutParams as LinearLayout.LayoutParams).leftMargin = if (prefs.centerFavorites) 0 else -activity.dp(16)
        face.requestLayout()
        // Spaces the column too, with every size set.
        updateAlarm()
        updateWeather()
        showScreenTime(lastScreenTime)
    }

    /** "6:30" within a day, "Sat 6:30" further out, gone when no alarm is set. */
    private fun updateAlarm() {
        dateRow.removeCallbacks(alarmRefresh)
        val next = nextAlarmTime(activity)
        val visible = if (next != null) View.VISIBLE else View.GONE
        // The dot only parts the alarm from a date beside it.
        alarmDot.visibility = if (date.visibility == View.VISIBLE) visible else View.GONE
        alarmText.visibility = visible
        dateRow.visibility = if (date.visibility == View.VISIBLE || next != null) View.VISIBLE else View.GONE
        space()
        if (next == null) return
        val untilWithinDay = next - System.currentTimeMillis() - DAY_MS
        // Drop the weekday once the alarm is less than a day away, even if home stays open.
        if (untilWithinDay > 0) dateRow.postDelayed(alarmRefresh, untilWithinDay + 1000)
        alarmText.text = alarmLabel(activity, next)
    }

    fun updateScreenTime() {
        if (!prefs.screenTime(ClockScreen.HOME) || !ScreenTime.hasAccess(activity)) {
            showScreenTime(null)
            return
        }
        background.execute {
            val total = ScreenTime.today(activity)
            activity.runOnUiThread {
                lastScreenTime = total
                showScreenTime(total)
            }
        }
    }

    /** Today's [total] under the clock or in the panel, or nothing when it is off or not read yet. */
    private fun showScreenTime(total: Long?) {
        val time = total?.takeIf { prefs.screenTime(ClockScreen.HOME) && ScreenTime.hasAccess(activity) }?.let(ScreenTime::format)
        if (time != null) screenTimeText.text = activity.getString(R.string.screen_time_today, time)
        // In the panel, the time alone: its glyph says what it is.
        screenTimeText.visibility = if (time != null && !panelLayout) View.VISIBLE else View.GONE
        panel.showScreenTime(time)
        space()
    }

    /** The last reading, fetched again when it is over half an hour old. */
    fun updateWeather() {
        if (!prefs.weather(ClockScreen.HOME)) {
            showWeather(null)
            return
        }
        Weather.follow(activity, ::showWeather)
    }

    private fun showWeather(now: Weather.Now?) {
        weatherText.text = now?.label(activity).orEmpty()
        weatherText.visibility = if (now == null || panelLayout) View.GONE else View.VISIBLE
        panel.showWeather(now)
        space()
    }

    /** The date (or the alarm alone), the clock, the weather and screen time: one gap between each. */
    private fun space() {
        val row = spacedText(if (date.visibility == View.VISIBLE) date else alarmText, dateRow)
        spaceGlyphs(
            buildList {
                if (dateAbove) add(row)
                add(face.spaced())
                if (!dateAbove) add(row)
                add(spacedText(weatherText))
                add(spacedText(screenTimeText))
                add(panel.spaced())
            },
            activity.dp(if (panelLayout) PANEL_GAP_DP else GAP_DP),
        )
    }

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
