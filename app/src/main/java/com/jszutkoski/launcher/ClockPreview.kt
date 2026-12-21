package com.jszutkoski.launcher

import android.app.Activity
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** The home screen's clock as it will look, for its settings page, up to [width] wide. */
class ClockPreview(private val activity: Activity, private val prefs: Prefs, private val width: Int) {
    /** [look] in [layout] as it is on the home screen now. */
    fun of(layout: HomeLayout, look: ClockLook): View = build(layout, look, extras = false)

    /**
     * The height of the tallest clock there is, at this text size, with the date and both extra
     * lines. Measured once: it takes building every one of them.
     */
    val tallest: Int by lazy {
        val biggest = ClockLook(weight = ClockWeight.BOLD, size = SizeStep.entries.last())
        HomeLayout.entries.maxOf { layout ->
            ClockDesign.entries.maxOf { design ->
                listOf(DatePosition.ABOVE, DatePosition.BELOW).maxOf { date ->
                    build(layout, biggest.copy(design = design, date = date), extras = true).run {
                        measure(
                            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                        )
                        measuredHeight
                    }
                }
            }
        }
    }

    /**
     * The date and [look] as the home screen shows them in [layout], at today's charge, with its
     * weather and screen time when they are on, or with both anyway when [extras] (to measure the
     * most room).
     */
    private fun build(layout: HomeLayout, look: ClockLook, extras: Boolean): LinearLayout {
        val screen = ClockScreen.HOME
        val scale = prefs.textSize.scale
        val panelLayout = layout == HomeLayout.PANEL
        val shown = if (panelLayout) look.copy(design = ClockDesign.DIGITAL, date = DatePosition.ABOVE) else look
        fun line(value: String) = activity.text(value, 17f * scale, Palette.SECONDARY, 400).apply { letterSpacing = 0.02f }
        val date = line(DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), Date()).toString())
        date.setPadding(0, activity.dp(10), 0, activity.dp(10))
        val face = ClockFace(activity, pressable = false)
        face.apply(
            shown,
            digitsSp = 100f * scale,
            analogDp = 220f * scale,
            labelSp = 13f * scale,
            gravity = Gravity.CENTER_HORIZONTAL,
            maxWidth = width,
            gap = activity.dp(GAP_DP),
            batteryLine = !panelLayout,
        )
        val battery = BatteryState.now(activity) ?: BatteryState(1f, charging = false)
        face.showBattery(battery, number = true)
        val wantWeather = extras || prefs.weather(screen)
        val wantScreenTime = extras || prefs.screenTime(screen)
        val cached = Weather.cached(activity)
        val lines = mutableListOf<View>()
        val spaced = mutableListOf<Spaced>()
        fun add(view: View, element: Spaced) {
            lines += view
            spaced += element
        }
        if (shown.date == DatePosition.ABOVE) add(date, spacedText(date))
        add(face, face.spaced())
        if (shown.date == DatePosition.BELOW) add(date, spacedText(date))
        if (panelLayout) {
            val row = HomePanel(activity, onScreenTime = {}, onBattery = {}).apply {
                setTextScale(scale)
                showBattery(battery)
                if (wantWeather) showWeather(cached ?: Weather.Now(18, 3, System.currentTimeMillis()))
                if (wantScreenTime) showScreenTime(ScreenTime.format(0))
            }
            if (wantScreenTime && !extras && ScreenTime.hasAccess(activity)) {
                thread(name = "screen-time") {
                    val label = ScreenTime.format(ScreenTime.today(activity))
                    activity.runOnUiThread { if (!activity.isDestroyed) row.showScreenTime(label) }
                }
            }
            add(row, row.spaced())
        } else {
            if (wantWeather) line(cached?.label(activity) ?: activity.getString(R.string.weather)).let { add(it, spacedText(it)) }
            if (wantScreenTime) {
                val screenTime = line(activity.getString(R.string.screen_time))
                if (!extras && ScreenTime.hasAccess(activity)) {
                    thread(name = "screen-time") {
                        val label = activity.getString(R.string.screen_time_today, ScreenTime.format(ScreenTime.today(activity)))
                        activity.runOnUiThread { if (!activity.isDestroyed) screenTime.text = label }
                    }
                }
                add(screenTime, spacedText(screenTime))
            }
        }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
            lines.forEach { addView(it, LinearLayout.LayoutParams(wrap, wrap)) }
            // The same gaps as on the screen itself, glyph to glyph.
            spaceGlyphs(spaced, activity.dp(if (panelLayout) PANEL_GAP_DP else GAP_DP))
        }
    }
}
