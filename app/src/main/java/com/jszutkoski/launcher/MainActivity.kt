package com.jszutkoski.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.database.ContentObserver
import android.graphics.Insets
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.ContactsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.accessibility.AccessibilityManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import java.util.concurrent.Executors

/**
 * The home screen: the clock, the pinned apps and the bottom icons, with the app list a swipe
 * up. It puts the pieces together and sends each gesture and tap to the one it is for.
 */
class MainActivity : Activity(), SwipeLayout.Listener, AppDrawerView.Callbacks {
    private lateinit var prefs: Prefs
    private lateinit var repo: AppRepository
    private lateinit var launcherApps: LauncherApps

    private lateinit var root: SwipeLayout
    private lateinit var home: HomeColumn
    private lateinit var clock: HomeClock
    private lateinit var pinned: PinnedApps
    private lateinit var pause: PauseView
    private lateinit var gate: PauseGate
    private lateinit var motion: DrawerMotion
    private val dotsChanged: () -> Unit = { showDots() }
    private lateinit var setDefault: TextView
    private lateinit var dock: Dock
    /** Apps and settings as plain buttons, shown only to TalkBack, which can't make the swipes. */
    private lateinit var accessibleRow: LinearLayout
    private val touchExploration = AccessibilityManager.TouchExplorationStateChangeListener { showAccessibleRow() }
    private var contactsLoaded = false
    private var contactsObserverOn = false
    private val contactsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            contactsLoaded = false
        }
    }
    private lateinit var appMenu: AppMenu
    private lateinit var searchActions: SearchActions
    private lateinit var player: PlayerView
    private lateinit var nowPlaying: NowPlaying
    private val background = Executors.newSingleThreadExecutor()
    private lateinit var drawer: AppDrawerView

    /** A setting, a name or a pinned app changed since home was last built. */
    private var stale = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        launcherApps = getSystemService(LauncherApps::class.java)
        // Without the accessibility service, home is what hears the screen go off.
        ScreenEvents.listenFromHome(this)
        edgeToEdge()

        repo = AppRepository(this, prefs)
        buildViews()
        setContentView(root)
        interceptBack()

        gate = PauseGate(this, prefs, repo, pause, background, inFront = { resumed }) {
            root.gesturesEnabled = false
            // Typing must not go on underneath: the hidden search could open something else.
            drawer.hideKeyboard()
        }
        repo.onChanged = ::render
        // Earlier versions kept a log of the bedside clock's steps: nothing of it stays behind.
        background.execute { deleteFile("standby_log.txt") }
        prefs.onChange { stale = true }
        dock = Dock(this, prefs, repo, ::launch, ::openShortcut)
        appMenu = AppMenu(this, prefs, repo, dock.apps, ::render, ::openShortcut) { launchNow(it, root) }
        searchActions = SearchActions(this, repo, ::launch, gate::through) { motion.close(animate = true) }
        addDock()
        repo.start()
        nowPlaying = NowPlaying(this, ::showTrack)
        Notifications.addListener(dotsChanged)
        Torch.start(this)
        getSystemService(AccessibilityManager::class.java)?.addTouchExplorationStateChangeListener(touchExploration)
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateBattery(intent)
    }

    /** Battery saver on or off: Android may color the battery in the status bar. */
    private val powerSaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = applyStatusBar()
    }

    /** Low enough that Android paints the battery in the status bar orange or red. */
    private var batteryTinted = false

    override fun onStart() {
        super.onStart()
        // A sticky broadcast: registering returns the current state right away.
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let(::updateBattery)
        registerReceiver(powerSaveReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        clock.start()
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        resumed = true
        clock.refresh()
        // Only rebuilt when a setting, name or pinned app changed since the last time, so
        // coming back from an app costs next to nothing before home can draw. Back from
        // settings, the weather and screen time (as last read) are in place for that first
        // frame too. Apps may have been renamed as well, by a settings file.
        if (stale) repo.rebuild()
        setDefault.visibility = if (SystemActions.isDefaultHome(this)) View.GONE else View.VISIBLE
        showAccessibleRow()
        applyStatusBar()
        player.reserveSpace = prefs.nowPlaying
        // Lookups that can wait for the first frame.
        root.post {
            clock.updateWeather()
            clock.updateScreenTime()
            loadContacts()
            if (prefs.nowPlaying) nowPlaying.start() else nowPlaying.stop()
        }
    }

    override fun onStop() {
        super.onStop()
        resumed = false
        // Stopped because the screen went off: home is still what the user was looking at.
        inFront = getSystemService(PowerManager::class.java)?.isInteractive == false
        unregisterReceiver(batteryReceiver)
        unregisterReceiver(powerSaveReceiver)
        clock.stop()
        // Pressing home or the screen going off closes any menu left open.
        Sheet.dismissAll(this)
        nowPlaying.stop()
        pause.hide(animate = false)
        // Coming back home should always land on the clock, never a stale search.
        motion.close(animate = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while already home.
        Sheet.dismissAll(this)
        if (pause.isShowing) cancelPause()
        if (motion.progress > 0f) motion.close(animate = true)
    }

    @Deprecated("The framework's own way to hear a prompt's answer; there is no AndroidX here for the newer one.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        SystemActions.onHomeAnswer(this, requestCode, resultCode)
    }

    override fun onDestroy() {
        Sheet.dismissAll(this)
        repo.stop()
        Notifications.removeListener(dotsChanged)
        Torch.stop(this)
        getSystemService(AccessibilityManager::class.java)?.removeTouchExplorationStateChangeListener(touchExploration)
        if (contactsObserverOn) contentResolver.unregisterContentObserver(contactsObserver)
        background.shutdownNow()
        super.onDestroy()
    }

    // Android 11 and 12 only: from 13 on, back reaches the OnBackInvokedCallback instead.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Only reached below Android 13; newer versions use OnBackInvokedCallback.")
    override fun onBackPressed() {
        // A home screen never finishes itself.
        if (pause.isShowing) cancelPause() else if (motion.progress > 0f) motion.close(animate = true)
    }

    private fun buildViews() {
        root = SwipeLayout(this).apply {
            setBackgroundColor(Palette.BACKGROUND)
            listener = this@MainActivity
        }

        home = HomeColumn(this)

        clock = HomeClock(this, prefs, background)
        clock.addTo(home)
        pinned = PinnedApps(this, prefs, repo, ::launch) { appMenu.show(it) }
        pinned.addTo(home)
        setDefault = text(getString(R.string.set_as_home), 14f, Palette.SECONDARY, 400).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
            setOnClickListener { SystemActions.requestDefaultHome(this@MainActivity) }
        }
        player = PlayerView(this, ::openPlayer)
        home.addView(
            setDefault,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(8)
            },
        )
        accessibleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            val buttons = listOf(R.string.all_apps to { openDrawer() }, R.string.settings to { onLongPressEmpty() })
            buttons.forEach { (label, action) ->
                addView(
                    text(getString(label), 17f, Palette.SECONDARY, 400).apply {
                        setPadding(dp(16), dp(12), dp(16), dp(12))
                        setOnClickListener { action() }
                    },
                )
            }
        }
        home.addView(
            accessibleRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            },
        )
        root.addView(home)

        drawer = AppDrawerView(this, this).apply {
            visibility = View.INVISIBLE
            alpha = 0f
        }
        root.addView(drawer)
        motion = DrawerMotion(root, home, drawer)

        // Hidden once home stops, so the app opens over the pause rather than over home.
        pause = PauseView(this, onCancel = ::cancelPause)
        root.addView(pause)

        root.setOnApplyWindowInsetsListener { _, insets ->
            // Ignoring visibility keeps the layout still when the status bar is hidden or peeks in.
            val bars = Insets.max(
                insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()),
                insets.getInsets(WindowInsets.Type.displayCutout()),
            )
            val ime = insets.getInsets(WindowInsets.Type.ime())
            if (insets.isVisible(WindowInsets.Type.ime())) drawer.onKeyboardShown()
            val side = dp(SIDE_MARGIN_DP)
            home.setPadding(bars.left + side, bars.top + dp(56), bars.right + side, bars.bottom + dp(36))
            drawer.applyInsets(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsets.CONSUMED
        }
    }

    private fun render() {
        stale = false
        val scale = prefs.textSize.scale
        clock.render()
        pinned.render(home)
        dock.render()
        showDots()
        pause.setTextScale(scale)
        player.setAlignment(if (prefs.centerFavorites) Gravity.CENTER_HORIZONTAL else Gravity.START)
        player.setTextScale(scale)
        setDefault.visibility = if (SystemActions.isDefaultHome(this)) View.GONE else View.VISIBLE

        drawer.textScale = scale
        drawer.autoLaunch = prefs.autoLaunch
        drawer.searchOnly = prefs.searchOnly
        drawer.whatsApp = searchActions.whatsAppPackage() != null
        drawer.setApps(repo.visibleApps())
    }

    private fun updateBattery(intent: Intent) {
        val battery = BatteryState.from(intent) ?: return
        clock.showBattery(battery)
        if (battery.tintsStatusBar != batteryTinted) {
            batteryTinted = battery.tintsStatusBar
            applyStatusBar()
        }
    }

    // Standby ------------------------------------------------------------------

    private fun enterStandby() {
        // On an unlocked phone, standby needs the accessibility service to stay guarded.
        if (!StandbyActivity.canShow(this)) {
            Toast.makeText(this, R.string.standby_needs_service, Toast.LENGTH_LONG).show()
            return
        }
        StandbyActivity.start(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The notification shade only takes focus away; it never pauses this activity, so
        // onResume doesn't run when it closes.
        if (hasFocus) applyStatusBar()
        // A keyboard asked for while the window had no focus yet is shown now.
        if (hasFocus && motion.progress > 0f) drawer.onWindowFocus()
    }

    private fun showAccessibleRow() {
        val talkBack = getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
        accessibleRow.visibility = if (talkBack) View.VISIBLE else View.GONE
    }

    private fun applyStatusBar() {
        val controller = window.insetsController ?: return
        val mode = prefs.statusBar
        val darkIcons = if (mode == StatusBarMode.DIMMED) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0
        controller.setSystemBarsAppearance(darkIcons, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        val colored = batteryTinted || getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        if (mode.hides(colored)) {
            controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsets.Type.statusBars())
        } else {
            controller.show(WindowInsets.Type.statusBars())
        }
    }

    /** The player and the dock go last, below "Set as home app", once the app list exists. */
    private fun addDock() {
        // Away from the clock: the player sits just above the icons, and only while music plays.
        home.addView(
            player,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(20)
            },
        )
        home.addView(
            dock.view,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                // Pulled out by the icon padding, so the glyphs line up with the text margin.
                leftMargin = -dock.iconInset
                rightMargin = -dock.iconInset
            },
        )
    }

    // Smart search -------------------------------------------------------------------

    /** Once, then again only after the address book changes. */
    private fun loadContacts() {
        if (!prefs.contactSearch || !ContactSearch.hasAccess(this)) {
            if (drawer.contacts.isNotEmpty()) drawer.contacts = emptyList()
            contactsLoaded = false
            return
        }
        if (!contactsObserverOn) {
            contactsObserverOn = true
            contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, contactsObserver)
        }
        if (contactsLoaded) return
        contactsLoaded = true
        background.execute {
            val contacts = ContactSearch.load(this)
            runOnUiThread { if (prefs.contactSearch) drawer.contacts = contacts }
        }
    }

    override fun onResult(result: SearchResult, source: View) = searchActions.open(result, source)

    override fun onWhatsApp(contact: Contact) = searchActions.whatsApp(contact)

    private fun showTrack(track: NowPlaying.Track?) = player.show(track)

    private fun openPlayer(packageName: String) {
        val app = repo.apps.firstOrNull { it.component.packageName == packageName } ?: return
        launch(app, player)
    }

    private fun showDots() {
        val enabled = prefs.notificationDots && NowPlaying.hasAccess(this)
        pinned.showDots(enabled)
        dock.showDots(enabled)
    }

    /** The app list, with the keyboard when it is wanted: an empty list without one would be a dead end. */
    private fun openDrawer() = motion.open(keyboard = prefs.showKeyboard || prefs.searchOnly)

    private fun cancelPause() {
        pause.hide(animate = true)
        root.gesturesEnabled = motion.progress == 0f
    }

    /**
     * Back is always handled here, even with nothing to close. Otherwise Android 13+
     * plays its predictive-back animation on the home screen itself, sliding it away
     * as if it were an app that could be left.
     */
    private fun interceptBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            if (pause.isShowing) cancelPause() else if (motion.progress > 0f) motion.close(animate = true)
        }
    }

    // Home gestures -----------------------------------------------------------

    override fun onDrawerDrag(progress: Float) = motion.drag(progress)

    override fun onDrawerRelease(open: Boolean) {
        if (open) openDrawer() else motion.settle(0f)
    }

    override fun onSwipeDown() = SystemActions.expandNotifications(this)

    override fun onPinchIn() = enterStandby()

    /** The app chosen for that side in settings, through the pause like any other launch. */
    override fun onSwipeSideways(toLeft: Boolean) {
        val app = prefs.swipeApp(toLeft)?.let(repo::find) ?: return
        launch(app, root)
    }

    override fun onDoubleTapEmpty() {
        if (!prefs.doubleTapLock) return
        if (!LockService.lock()) {
            Toast.makeText(this, getString(R.string.lock_needs_service), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onLongPressEmpty() {
        startActivity(
            Intent(this, SettingsActivity::class.java),
            ActivityOptions.makeCustomAnimation(this, R.anim.rise_in, R.anim.hold).toBundle(),
        )
    }

    // Drawer callbacks ----------------------------------------------------------

    override fun onLaunch(app: App, source: View) = launch(app, source)

    override fun onAppLongPress(app: App) = appMenu.show(app)

    override fun onCloseDrag(progress: Float) = motion.drag(progress)

    override fun onCloseRelease(close: Boolean) {
        if (close) motion.close(animate = true) else motion.settle(1f)
    }

    // Apps ----------------------------------------------------------------------

    /** Opens an app, through the breathing pause when it is on its list. */
    private fun launch(app: App, source: View) = gate.through(app) { launchNow(app, source) }

    /** One of an app's shortcuts: a way into the app like any other, so paused apps pause. */
    private fun openShortcut(app: App, shortcut: ShortcutInfo) =
        gate.through(app) { Shortcuts.start(this, shortcut, null) }

    private fun launchNow(app: App, source: View) {
        val bounds = Rect().also { source.getGlobalVisibleRect(it) }
        try {
            launcherApps.startMainActivity(app.component, app.user, bounds, null)
        } catch (e: RuntimeException) {
            // ActivityNotFoundException or SecurityException: the app went away under us.
            warn("Could not open ${app.component}", e)
            Toast.makeText(this, getString(R.string.cant_open, app.label), Toast.LENGTH_SHORT).show()
            repo.reload()
        }
    }

    companion object {
        /** Home was on screen, or was when the screen went off. */
        var inFront = false
            private set

        /** Home is in front right now, not just when the screen went off. */
        private var resumed = false

        /**
         * The phone was unlocked. Home counts as in front only if it is what shows: from the
         * lock screen, a notification or the camera may have taken the user straight into an
         * app, and the next standby must then cover that app, not bring home back over it.
         */
        fun onUnlocked() {
            if (!resumed) inFront = false
        }
    }
}
