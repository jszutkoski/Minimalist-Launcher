package com.jszutkoski.launcher

import android.app.Activity
import android.app.AppOpsManager
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.os.Process
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class HomeScreenTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun home() = Robolectric.buildActivity(MainActivity::class.java).setup()

    private fun MainActivity.pause() = content().views().filterIsInstance<PauseView>().single()

    /** Opens a shortcut the way the long-press menu does. */
    private fun MainActivity.openShortcut(target: App, shortcut: ShortcutInfo) {
        MainActivity::class.java
            .getDeclaredMethod("openShortcut", App::class.java, ShortcutInfo::class.java)
            .apply { isAccessible = true }
            .invoke(this, target, shortcut)
        idle()
    }

    private fun shortcut() = ShortcutInfo.Builder(app, "chat")
        .setShortLabel("Chat")
        .setIntent(Intent(Intent.ACTION_VIEW))
        .build()

    @Test
    fun aShortcutIntoAPausedAppGoesThroughThePause() {
        val instagram = testApp("Instagram")
        Prefs(app).pauseApps = setOf(instagram.key)
        val activity = home().get()
        activity.openShortcut(instagram, shortcut())
        assertTrue(activity.pause().isShowing)
    }

    @Test
    fun aShortcutIntoAnyOtherAppOpensStraightAway() {
        val activity = home().get()
        activity.openShortcut(testApp("Waze"), shortcut())
        assertFalse(activity.pause().isShowing)
    }

    @Test
    fun theClockChosenInSettingsShowsOnReturn() {
        val controller = home()
        val face = controller.get().content().views().filterIsInstance<ClockFace>().single()
        assertEquals(View.VISIBLE, face.digital.visibility)
        // Settings opens on top and the choice is made there; home comes back to the front.
        controller.pause().stop()
        Prefs(app).setClockLook(ClockScreen.HOME, ClockLook(design = ClockDesign.ANALOG))
        controller.restart().resume()
        assertEquals(View.GONE, face.digital.visibility)
        assertEquals(View.VISIBLE, face.analog.visibility)
    }

    @Test
    fun thePanelHasTheBatteryInItsRowAndNoLine() {
        val controller = home()
        val activity = controller.get()
        val face = activity.content().views().filterIsInstance<ClockFace>().single()
        val panel = activity.content().views().filterIsInstance<HomePanel>().single()
        assertEquals(View.GONE, panel.visibility)
        assertEquals(View.VISIBLE, face.battery.visibility)
        controller.pause().stop()
        // Even an analog clock: the panel is digital.
        Prefs(app).setClockLook(ClockScreen.HOME, ClockLook(design = ClockDesign.ANALOG))
        Prefs(app).homeLayout = HomeLayout.PANEL
        controller.restart().resume()
        idle()
        assertEquals(View.VISIBLE, panel.visibility)
        assertEquals(View.VISIBLE, face.digital.visibility)
        assertEquals(View.GONE, face.battery.visibility)
        // Weather and screen time are off: the battery alone, with no hairline beside it.
        val shown = panel.views().filter { it.parent === panel && it.visibility == View.VISIBLE }
        assertEquals(1, shown.size)
        assertTrue(shown.single().views().any { it is ImageView && it.drawable is BatteryGlyph })
    }

    @Test
    fun aMenuClosesWhenHomeIsLeft() {
        val controller = home()
        val sheet = Sheet(controller.get(), "Menu").apply { show() }
        controller.pause().stop()
        assertFalse(sheet.dialog.isShowing)
    }

    @Test
    fun aMenuClosesWhenHomeIsPressed() {
        val controller = home()
        val sheet = Sheet(controller.get(), "Menu").apply { show() }
        controller.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        assertFalse(sheet.dialog.isShowing)
    }

    private fun MainActivity.search() = content().views().filterIsInstance<EditText>().single()

    private fun keyboardUp() = shadowOf(app.getSystemService(InputMethodManager::class.java)).isSoftInputVisible

    @Test
    fun theKeyboardComesUpWhenTheListOpens() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        val controller = home()
        controller.windowFocusChanged(true)
        val activity = controller.get()
        // Opened from a button the list is still hidden when asked: focus has to wait for it.
        activity.allAppsButton().performClick()
        idle(1_000)
        assertTrue(activity.search().isFocused)
        assertTrue(keyboardUp())
    }

    @Test
    fun theKeyboardWaitsForTheWindowToHaveFocus() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        val controller = home()
        // Just back home: the window isn't focused yet, and Android would drop the request.
        controller.windowFocusChanged(false)
        val activity = controller.get()
        activity.allAppsButton().performClick()
        idle(1_000)
        assertFalse(keyboardUp())
        controller.windowFocusChanged(true)
        idle()
        assertTrue(activity.search().isFocused)
        assertTrue(keyboardUp())
    }

    private fun MainActivity.allAppsButton() = content().textViews().single { it.text == getString(R.string.all_apps) }

    private fun MainActivity.allApps() = allAppsButton().parent as View

    @Test
    fun talkBackGetsButtonsForWhatTheSwipesDo() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        assertEquals(View.VISIBLE, home().get().allApps().visibility)
    }

    @Test
    fun withoutTalkBackThereAreNoExtraButtons() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(false)
        assertEquals(View.GONE, home().get().allApps().visibility)
    }

    @Test
    fun thePauseSaysTheDaysUseWithScreenTimeOffOnHome() {
        shadowOf(app.getSystemService(AppOpsManager::class.java))
            .setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ALLOWED)
        assertTrue(ScreenTime.hasAccess(app))
        val instagram = testApp("Instagram")
        Prefs(app).pauseApps = setOf(instagram.key)
        Prefs(app).setScreenTime(ClockScreen.HOME, false)
        val activity = home().get()
        activity.openShortcut(instagram, shortcut())
        val usage = DailyLimit.usageLine(app, ScreenTime.AppDay(0, 0))
        // Read off the main thread: given a moment to come back.
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline && activity.pause().textViews().none { it.text == usage }) {
            Thread.sleep(20)
            idle()
        }
        assertTrue(activity.pause().textViews().any { it.text == usage && it.visibility == View.VISIBLE })
    }

    @Test
    fun onceRefusedAsHomeTheNextTapOpensAndroidsOwnPage() {
        shadowOf(app.getSystemService(RoleManager::class.java)).addAvailableRole(RoleManager.ROLE_HOME)
        val activity = home().get()
        fun tap(): String? {
            activity.content().textViews().single { it.text == app.getString(R.string.set_as_home) }.performClick()
            return shadowOf(activity).nextStartedActivityForResult?.intent?.action
        }
        assertEquals("android.app.role.action.REQUEST_ROLE", tap())
        SystemActions.onHomeAnswer(activity, 1, Activity.RESULT_CANCELED)
        assertEquals(Settings.ACTION_HOME_SETTINGS, tap())
    }
}
