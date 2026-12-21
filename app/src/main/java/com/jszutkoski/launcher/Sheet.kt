package com.jszutkoski.launcher

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView

/**
 * A floating card at the bottom of the screen: a quiet title and a column of text actions, which
 * scrolls when it is taller than the screen (a long menu on a small phone, or large text).
 */
class Sheet(activity: Activity, title: String?) {
    val dialog = Dialog(activity)
    val column = LinearLayout(activity)
    private val context = activity

    /** Runs once the sheet closes, however it closes. */
    var onDismiss: (() -> Unit)? = null

    init {
        column.orientation = LinearLayout.VERTICAL
        column.setPadding(activity.dp(28), activity.dp(22), activity.dp(28), activity.dp(14))
        if (title != null) {
            column.addView(
                activity.text(title, 14f, Palette.SECONDARY, 400).apply {
                    letterSpacing = 0.02f
                    setPadding(0, 0, 0, dp(6))
                },
            )
        }

        // The card stays put, corners and all, while the column scrolls inside it.
        val card = ScrollView(activity).apply {
            background = GradientDrawable().apply {
                setColor(Palette.SURFACE)
                cornerRadius = activity.dp(28f)
            }
            clipToOutline = true
            isVerticalScrollBarEnabled = false
            // Fading out at the edge says there is more.
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(activity.dp(32))
            addView(column, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val frame = FrameLayout(activity)
        val margin = activity.dp(12)
        frame.setPadding(margin, margin, margin, margin)
        frame.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(frame)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.6f)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
        dialog.setOnDismissListener {
            open -= this
            onDismiss?.invoke()
        }
    }

    /** One action, with a [note] under it when the name alone doesn't say enough; it closes the sheet. */
    fun option(label: String, color: Int = Palette.TEXT, note: String? = null, action: () -> Unit) =
        addOption(context.text(label, 19f, color), note, action)

    /** One of several values: a dot marks the [current] one, and TalkBack says it is selected. */
    fun choice(label: String, current: Boolean, note: String? = null, face: Typeface? = null, action: () -> Unit) {
        val name = context.text(label, 19f, if (current) Palette.TEXT else Palette.SECONDARY).apply {
            if (face != null) typeface = face
            mark(current)
        }
        addOption(name, note, action).isSelected = current
    }

    private fun addOption(name: TextView, note: String?, action: () -> Unit): View {
        val option = if (note == null) {
            name
        } else {
            name.isDuplicateParentStateEnabled = true
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(name, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                addView(
                    context.text(note, 13f, Palette.TERTIARY, 400).apply {
                        isDuplicateParentStateEnabled = true
                        isSingleLine = false
                        setPadding(0, dp(2), 0, 0)
                    },
                )
            }
        }
        option.setPadding(0, context.dp(13), 0, context.dp(13))
        option.setOnClickListener {
            dialog.dismiss()
            action()
        }
        column.addView(option, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return option
    }

    /** A dot after the name of what is chosen, so it isn't told by colour alone. */
    private fun TextView.mark(chosen: Boolean) {
        val dot = if (chosen) Dot(context).apply { setBounds(0, 0, intrinsicWidth, intrinsicHeight) } else null
        setCompoundDrawablesRelative(null, null, dot, null)
        compoundDrawablePadding = context.dp(10)
    }

    /**
     * A tall scrolling list of [apps], with a field above it to find one by name. With [chosen], the apps it picks out are bright with a
     * dot beside them (said by TalkBack too) and the rest dimmer, and the list redraws after
     * each tap, for choosing several.
     */
    fun appList(apps: List<App>, chosen: ((App) -> Boolean)? = null, onPick: (App) -> Unit) {
        val adapter = object : ArrayAdapter<App>(context, 0, apps.toMutableList()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = convertView as? TextView ?: context.text("", 19f).apply { setPadding(0, dp(12), 0, dp(12)) }
                val app = getItem(position) ?: return row
                row.text = app.label
                if (chosen != null) {
                    val picked = chosen(app)
                    row.setTextColor(pressable(if (picked) Palette.TEXT else Palette.SECONDARY))
                    row.mark(picked)
                    row.stateDescription = context.getString(if (picked) R.string.on else R.string.off)
                }
                return row
            }
        }
        val list = ListView(context).apply {
            divider = null
            selector = ColorDrawable(0)
            isVerticalScrollBarEnabled = false
            // A drag on the list scrolls the list first, even when the whole sheet scrolls too.
            isNestedScrollingEnabled = true
            this.adapter = adapter
            setOnItemClickListener { _, _, position, _ ->
                adapter.getItem(position)?.let(onPick)
                adapter.notifyDataSetChanged()
            }
        }
        val search = EditText(context).apply {
            hint = context.getString(R.string.search_hint)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.TERTIARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = weight(300)
            background = null
            isSingleLine = true
            // A name to look for, not a word to correct.
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
            setPadding(0, dp(12), 0, dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) {
                    adapter.clear()
                    adapter.addAll(AppSearch.filter(apps, s.toString()))
                    list.setSelection(0)
                }
            })
        }
        // The keyboard waits for a tap on the field, and the sheet stays above it.
        @Suppress("DEPRECATION")
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
        column.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        divider()
        val height = (context.resources.displayMetrics.heightPixels * 0.55f).toInt()
        column.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
    }

    /** A hairline between groups of options. */
    fun divider() {
        column.addView(
            View(context).apply { setBackgroundColor(Palette.TRACK) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = context.dp(8)
                bottomMargin = context.dp(8)
            },
        )
    }

    fun show() {
        open += this
        dialog.show()
    }

    companion object {
        private val open = mutableListOf<Sheet>()

        fun isOpen(activity: Activity) = open.any { it.context === activity }

        /** Closes an activity's open sheets: pressing home or the screen going off closes menus. */
        fun dismissAll(activity: Activity) {
            open.filter { it.context === activity }.forEach { it.dialog.dismiss() }
        }
    }
}
