package com.jszutkoski.launcher

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space

/**
 * The bottom icons as they are, then how many there are, each one to change, move or remove,
 * and a new one while there is room.
 */
class SettingsDockPage(activity: SettingsActivity) : SettingsPage(activity) {
    override fun build() {
        val dock = DockApps(activity, prefs, repo)
        val shown = dock.shown()
        if (shown.isNotEmpty()) {
            val inset = dp(Dock.INSET_DP)
            content.addView(
                dockPreview(dock, shown, inset),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    // Out by the icon padding, as on the home screen, so the glyphs line up with the text.
                    leftMargin = -inset
                    rightMargin = -inset
                    bottomMargin = dp(16)
                },
            )
        }
        row(getString(R.string.dock_count), dockCount(shown.size)) { pickDockCount(dock) }
        shown.forEachIndexed { index, entry ->
            row(getString(R.string.dock_place, index + 1), dock.label(entry)) { dockOptions(dock, index, shown.size) }
        }
        if (!dock.isFull) {
            row(getString(R.string.dock_add), getString(R.string.dock_add_value)) {
                dock.choose(activity, getString(R.string.dock_add)) { entry ->
                    dock.add(entry)
                    render()
                }
            }
        }
        help(getString(R.string.dock_help))
    }

    /** The icons spread as on the home screen, only to look at. */
    private fun dockPreview(dock: DockApps, entries: List<String>, inset: Int) = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        val glyphs = AppGlyphs.lookup(context)
        entries.forEachIndexed { index, entry ->
            if (index > 0) addView(Space(context), LinearLayout.LayoutParams(0, 0, 1f))
            val icon = ImageView(context).apply {
                val glyph = dock.glyph(entry, glyphs)
                if (glyph != null) setImageResource(glyph) else setImageDrawable(InitialGlyph(context, dock.label(entry)))
                imageTintList = ColorStateList.valueOf(Palette.TEXT)
                setPadding(inset, inset, inset, inset)
                contentDescription = dock.label(entry)
            }
            val size = dp(Dock.ICON_DP) + 2 * inset
            addView(icon, LinearLayout.LayoutParams(size, size))
        }
    }

    private fun dockCount(count: Int) = if (count == 0) getString(R.string.dock_count_none) else count.toString()

    private fun pickDockCount(dock: DockApps) {
        val sheet = Sheet(activity, getString(R.string.dock_count))
        for (count in 0..Prefs.MAX_DOCK) sheet.option(dockCount(count)) { dock.setCount(count) }
        sheet.onDismiss = { render() }
        sheet.show()
    }

    private fun dockOptions(dock: DockApps, index: Int, count: Int) {
        val sheet = Sheet(activity, dock.label(dock.shown()[index]))
        sheet.option(getString(R.string.dock_change_app)) {
            dock.choose(activity, getString(R.string.choose_app)) { entry ->
                dock.replace(index, entry)
                render()
            }
        }
        if (index > 0) sheet.option(getString(R.string.dock_move_left)) { dock.move(index, -1) }
        if (index < count - 1) sheet.option(getString(R.string.dock_move_right)) { dock.move(index, 1) }
        sheet.option(getString(R.string.dock_remove)) { dock.remove(index) }
        sheet.onDismiss = { render() }
        sheet.show()
    }
}
