package com.jszutkoski.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.util.concurrent.Executors

/** Settings: the page in front, the way in and back out, and Android's permission prompt. */
class SettingsActivity : Activity() {
    lateinit var prefs: Prefs
        private set
    lateinit var repo: AppRepository
        private set
    lateinit var content: LinearLayout
        private set
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        edgeToEdge()

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply {
            setBackgroundColor(Palette.BACKGROUND)
            isVerticalScrollBarEnabled = false
            addView(content)
            setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val side = dp(SIDE_MARGIN_DP)
                content.setPadding(bars.left + side, bars.top + dp(56), bars.right + side, bars.bottom + dp(40))
                WindowInsets.CONSUMED
            }
        }
        setContentView(scroll)

        // Leaves the way it came in: sinking back down over the home screen.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.hold, R.anim.sink_out)
        }

        repo = AppRepository(this, prefs)
        repo.onChanged = ::render
        repo.start()
        // Back on the same page after the screen is rebuilt (dark mode, font size).
        savedInstanceState?.getString(KEY_PAGE)?.let { name -> Page.entries.firstOrNull { it.name == name }?.let(::open) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        page?.let { outState.putString(KEY_PAGE, it.name) }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    @Deprecated("The framework's own way to hear a prompt's answer; there is no AndroidX here for the newer one.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        SystemActions.onHomeAnswer(this, requestCode, resultCode)
        SettingsFile.onAnswer(applicationContext, requestCode, resultCode, data)?.let { work ->
            background.execute {
                val outcome = work()
                runOnUiThread {
                    Toast.makeText(applicationContext, outcome, Toast.LENGTH_LONG).show()
                    if (isDestroyed) return@runOnUiThread
                    // Names may have changed too; this draws the page again.
                    repo.rebuild()
                }
            }
        }
    }

    /** For the settings file; let finish, even when settings close meanwhile. */
    private val background = Executors.newSingleThreadExecutor()

    /** One of Android's own dialogs, which goes with the screen. */
    private var dialog: Dialog? = null

    fun showDialog(next: Dialog) {
        dialog = next
        next.show()
    }

    override fun onDestroy() {
        Sheet.dismissAll(this)
        dialog?.dismiss()
        background.shutdown()
        repo.stop()
        super.onDestroy()
    }

    /** The main list of groups, or one group's settings. */
    enum class Page(val title: Int, val summary: Int, val create: (SettingsActivity) -> SettingsPage) {
        HOME(R.string.page_home, R.string.page_home_summary, ::SettingsHomePage),
        DOCK(R.string.page_dock, R.string.page_dock_summary, ::SettingsDockPage),
        CLOCK(R.string.page_clock, R.string.page_clock_summary, ::SettingsClockPage),
        SEARCH(R.string.page_search, R.string.page_search_summary, ::SettingsSearchPage),
        STANDBY(R.string.page_standby, R.string.page_standby_summary, ::SettingsStandbyPage),
        APPS(R.string.page_apps, R.string.page_apps_summary, ::SettingsAppsPage),
        GESTURES(R.string.page_gestures, R.string.page_gestures_summary, ::SettingsGesturesPage),
    }

    private var page: Page? = null
    private var shown: SettingsPage = SettingsMainPage(this)

    /** How many times the page was built: a row knows by it whether its tap already did that. */
    var renders = 0
        private set
    private var backRegistered = false
    private val backToMain by lazy { OnBackInvokedCallback { open(null) } }

    /** Into a group, or back out to the main list with null. */
    fun open(target: Page?) {
        page = target
        shown = target?.create?.invoke(this) ?: SettingsMainPage(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Back leaves a group first; only from the main list does it close settings.
            if (target != null && !backRegistered) {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backToMain)
                backRegistered = true
            } else if (target == null && backRegistered) {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backToMain)
                backRegistered = false
            }
        }
        scroll.scrollTo(0, 0)
        render()
        content.alpha = 0f
        content.animate().alpha(1f).setDuration(180).start()
    }

    // Android 11 and 12 only: from 13 on, back reaches the OnBackInvokedCallback instead.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Only reached below Android 13; newer versions use OnBackInvokedCallback.")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (page != null) open(null) else super.onBackPressed()
    }

    fun render() {
        renders++
        content.removeAllViews()
        content.addView(
            text(getString(page?.title ?: R.string.settings), 40f, fontWeight = 200).apply {
                // Whole, on a second line when it is long or the text is large.
                isSingleLine = false
                setPadding(0, 0, 0, dp(20))
            },
        )
        shown.build()
    }

    /** Android's own prompt; once it has been refused for good, app info is the only way left. */
    fun askPermission(permission: String) {
        if (prefs.askedFor(permission) && !shouldShowRequestPermissionRationale(permission)) {
            SystemActions.openAppInfo(this)
        } else {
            prefs.setAskedFor(permission)
            requestPermissions(arrayOf(permission), 0)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    private companion object {
        const val KEY_PAGE = "page"
    }
}
