package com.jszutkoski.launcher

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView

/**
 * The names of the apps pinned to the home screen, in the middle of the free space or, left
 * aligned, down near the thumb, with a dot beside those with notifications waiting.
 */
class PinnedApps(
    private val context: Context,
    private val prefs: Prefs,
    private val repo: AppRepository,
    private val launch: (App, View) -> Unit,
    private val onLongPress: (App) -> Unit,
) {
    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val bottomSpace = Space(context)
    private var shown: List<Pair<TextView, App>> = emptyList()

    /** Into the home [column], after the clock. */
    fun addTo(column: HomeColumn) {
        column.names = list
        column.addView(Space(context), LinearLayout.LayoutParams(0, 0, 1f))
        column.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(bottomSpace, LinearLayout.LayoutParams(0, context.dp(LEFT_BOTTOM_DP)))
    }

    fun render(column: HomeColumn) {
        val scale = prefs.textSize.scale
        val center = prefs.centerFavorites
        val alignment = if (center) Gravity.CENTER_HORIZONTAL else Gravity.START
        list.removeAllViews()
        list.gravity = alignment
        bottomSpace.layoutParams = (bottomSpace.layoutParams as LinearLayout.LayoutParams).apply {
            weight = if (center) 1f else 0f
            height = if (center) 0 else context.dp(LEFT_BOTTOM_DP)
        }
        shown = emptyList()
        val apps = prefs.favorites.mapNotNull(repo::find)
        if (apps.isEmpty()) {
            if (repo.loaded) list.addView(hint(17f * scale, alignment))
            return
        }
        val size = 30f * scale
        column.namesChanged(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, context.resources.displayMetrics))
        shown = apps.map { app ->
            val view = context.text(app.label, size).apply {
                setPadding(0, dp(9), 0, dp(9))
                compoundDrawablePadding = dp(12)
                setOnClickListener { launch(app, it) }
                setOnLongClickListener {
                    onLongPress(app)
                    true
                }
            }
            list.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            view to app
        }
    }

    private fun hint(size: Float, alignment: Int) =
        context.text(context.getString(R.string.empty_home), size, Palette.SECONDARY).apply {
            gravity = alignment
            isSingleLine = false
            setLineSpacing(context.dp(6f), 1f)
        }

    fun showDots(enabled: Boolean) {
        shown.forEach { (view, app) ->
            val dot = if (enabled && Notifications.has(app.component.packageName, app.user)) Dot(context) else null
            // Centred names get an invisible twin on the other side, so the dot never pulls them off centre.
            val twin = if (dot != null && prefs.centerFavorites) Dot(context).apply { shown = false } else null
            dot?.setBounds(0, 0, dot.intrinsicWidth, dot.intrinsicHeight)
            twin?.setBounds(0, 0, twin.intrinsicWidth, twin.intrinsicHeight)
            view.setCompoundDrawablesRelative(twin, null, dot, null)
        }
    }

    private companion object {
        /** Under the names when they are left aligned. */
        const val LEFT_BOTTOM_DP = 28
    }
}
