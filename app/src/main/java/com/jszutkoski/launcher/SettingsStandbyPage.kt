package com.jszutkoski.launcher

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import kotlin.math.roundToInt

/** The bedside clocks: which screen, when they come and what they show. */
class SettingsStandbyPage(activity: SettingsActivity) : SettingsPage(activity) {
    override fun build() {
        content.addView(
            standbyPicker(),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
                bottomMargin = dp(20)
            },
        )
        weatherRow(ClockScreen.STANDBY)
        // The service, or home without it, is what hears the phone lock and lights the clock.
        permissionRow(
            title = getString(R.string.standby_charging),
            description = withoutService(R.string.standby_charging_desc, R.string.standby_charging_home),
            enabled = prefs.standbyWhenCharging,
            granted = ScreenEvents.canCome(activity),
            missing = getString(R.string.grant_accessibility),
            setEnabled = { prefs.standbyWhenCharging = it },
            grant = { askForAccessibility { prefs.standbyWhenCharging = false } },
        )
        if (prefs.standbyWhenCharging) chargerHours()
        permissionRow(
            title = getString(R.string.standby_wake),
            description = withoutService(R.string.standby_wake_desc, R.string.standby_wake_home),
            enabled = prefs.standbyOnWake,
            granted = ScreenEvents.canCome(activity),
            missing = getString(R.string.grant_accessibility),
            setEnabled = { prefs.standbyOnWake = it },
            grant = { askForAccessibility { prefs.standbyOnWake = false } },
        )
        choiceRow(
            getString(R.string.standby_brightness),
            StandbyBrightness.entries,
            prefs.standbyBrightness,
            label = ::brightness,
            description = getString(R.string.standby_brightness_desc),
            note = {
                when (it) {
                    StandbyBrightness.SYSTEM -> getString(R.string.brightness_system_note)
                    StandbyBrightness.BY_HOUR -> getString(R.string.brightness_by_hour_note)
                    else -> null
                }
            },
        ) { prefs.standbyBrightness = it }
        val muted = prefs.standbyMuted.count { pkg -> repo.apps.any { it.component.packageName == pkg } }
        row(
            getString(R.string.standby_icons),
            when {
                !NowPlaying.hasAccess(activity) -> getString(R.string.grant_notifications)
                muted == 0 -> getString(R.string.standby_icons_all)
                else -> getString(R.string.standby_icons_but, muted)
            },
            getString(R.string.standby_icons_desc),
        ) {
            if (NowPlaying.hasAccess(activity)) pickStandbyApps() else SystemActions.openNotificationAccess(activity)
        }
        row(
            getString(R.string.lock_glyphs),
            onOff(prefs.lockScreenGlyphs),
            getString(R.string.lock_glyphs_desc),
        ) { prefs.lockScreenGlyphs = !prefs.lockScreenGlyphs }
        row(
            getString(R.string.lock_notifications),
            getString(R.string.lock_notifications_value),
            getString(R.string.lock_notifications_desc),
        ) { SystemActions.openLockScreenNotifications(activity) }
        row(
            getString(R.string.standby_log),
            getString(R.string.standby_log_value),
            getString(R.string.standby_log_desc),
        ) {
            activity.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText(getString(R.string.standby_log), StandbyLog.read(activity)))
            // Android 13 and later show their own note when something is copied.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(activity, R.string.standby_log_copied, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** When the clock on the charger may come; hours of one's own each have their row. */
    private fun chargerHours() {
        fun hours(value: DayHours) = getString(R.string.hours_from_to, timeOfDay(activity, value.from), timeOfDay(activity, value.to))
        choiceRow(
            getString(R.string.charger_hours),
            ChargerSchedule.entries,
            prefs.chargerSchedule,
            label = { getString(it.label) },
            description = getString(R.string.charger_hours_desc).takeIf { prefs.chargerSchedule != ChargerSchedule.ALL_DAY },
            note = {
                when (it) {
                    ChargerSchedule.ALL_DAY -> null
                    ChargerSchedule.NIGHT -> hours(DayHours.NIGHT)
                    ChargerSchedule.CUSTOM -> hours(prefs.chargerOwnHours)
                }
            },
        ) { prefs.chargerSchedule = it }
        if (prefs.chargerSchedule != ChargerSchedule.CUSTOM) return
        val own = prefs.chargerOwnHours
        timeRow(getString(R.string.hours_from), own.from) { prefs.chargerOwnHours = own.copy(from = it) }
        timeRow(getString(R.string.hours_to), own.to) { prefs.chargerOwnHours = own.copy(to = it) }
    }

    /**
     * The two bedside screens side by side, each a small picture of the real thing with its name
     * under it, the chosen one outlined; a tap on either picks it.
     */
    private fun standbyPicker(): LinearLayout {
        val bounds = activity.windowManager.currentWindowMetrics.bounds
        val gap = dp(16)
        val cardWidth = (innerWidth - gap) / 2
        val scale = cardWidth.toFloat() / bounds.width()
        val cardHeight = (bounds.height() * scale).roundToInt()
        val weather = Weather.cached(activity)?.takeIf { prefs.weather(ClockScreen.STANDBY) && Weather.hasAccess(activity) }
        val battery = BatteryState.now(activity)
        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            StandbyScreen.entries.forEachIndexed { index, screen ->
                val chosen = screen == prefs.standbyScreen
                val standby = StandbyView(context) {}.apply {
                    setScreen(screen)
                    showWeather(weather)
                    updateBattery(battery ?: BatteryState(1f, charging = false))
                    showStill()
                    pivotX = 0f
                    pivotY = 0f
                    scaleX = scale
                    scaleY = scale
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
                // The picture is only looked at: touches go to the card.
                val card = object : FrameLayout(context) {
                    override fun onInterceptTouchEvent(event: MotionEvent) = true
                }.apply {
                    addView(standby, FrameLayout.LayoutParams(bounds.width(), bounds.height()))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14f)
                        setColor(Palette.BACKGROUND)
                        setStroke(dp(1), if (chosen) Palette.SECONDARY else Palette.HAIRLINE)
                    }
                    clipToOutline = true
                    isDuplicateParentStateEnabled = true
                }
                val option = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true
                    isSelected = chosen
                    contentDescription = getString(screen.label)
                    addView(card, LinearLayout.LayoutParams(cardWidth, cardHeight))
                    addView(
                        text(getString(screen.label), 17f, if (chosen) Palette.TEXT else Palette.TERTIARY, if (chosen) 500 else 400).apply {
                            isDuplicateParentStateEnabled = true
                            setPadding(0, dp(12), 0, dp(4))
                        },
                    )
                    setOnClickListener {
                        prefs.standbyScreen = screen
                        render()
                    }
                }
                addView(option, LinearLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (index > 0) leftMargin = gap
                })
            }
        }
    }

    /**
     * Every app, hidden ones too as they still notify; tapping one lets it show its icon on the
     * bedside clock, or not. Allowed apps are bright, the rest dim.
     */
    private fun pickStandbyApps() {
        val muted = prefs.standbyMuted.toMutableSet()
        val sheet = Sheet(activity, getString(R.string.standby_icons_title))
        sheet.appList(repo.apps.distinctBy { it.component.packageName }, chosen = { it.component.packageName !in muted }) { app ->
            val pkg = app.component.packageName
            if (!muted.remove(pkg)) muted += pkg
            prefs.standbyMuted = muted.toSet()
        }
        showSheet(sheet, getString(R.string.standby_icons))
    }

    /** What a clock does, and what it can't do ([limits]) while only being the home app brings it. */
    private fun withoutService(description: Int, limits: Int) =
        if (ScreenEvents.canCome(activity) && !LockService.isEnabled(activity)) {
            "${getString(description)}. ${getString(limits)}"
        } else {
            getString(description)
        }

    private fun brightness(value: StandbyBrightness) = when (value) {
        StandbyBrightness.SYSTEM -> getString(R.string.brightness_system)
        StandbyBrightness.BY_HOUR -> getString(R.string.brightness_by_hour)
        else -> "${value.percent}%"
    }
}
