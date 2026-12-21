package com.jszutkoski.launcher

import android.view.View
import android.view.View.MeasureSpec
import android.widget.EditText
import android.widget.ListView
import android.widget.ScrollView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SheetTest {
    private fun activity() = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()

    @Test
    fun closingOneActivitysSheetsLeavesTheOthers() {
        val first = activity()
        val second = activity()
        val mine = Sheet(first, "Mine").apply { show() }
        val theirs = Sheet(second, "Theirs").apply { show() }
        Sheet.dismissAll(first)
        idle()
        assertFalse(mine.dialog.isShowing)
        assertTrue(theirs.dialog.isShowing)
        Sheet.dismissAll(second)
    }

    @Test
    fun anOptionClosesTheSheetAndRuns() {
        val host = activity()
        var ran = false
        var closed = false
        val sheet = Sheet(host, "Menu").apply {
            option("Do it") { ran = true }
            onDismiss = { closed = true }
            show()
        }
        sheet.column.textViews().single { it.text == "Do it" }.performClick()
        idle()
        assertTrue(ran)
        assertTrue(closed)
        assertFalse(sheet.dialog.isShowing)
    }

    @Test
    fun aMenuTallerThanTheScreenScrollsToItsLastOption() {
        val host = activity()
        val sheet = Sheet(host, "Menu").apply { (1..14).forEach { option("Option $it") {} } }
        val card = sheet.column.parent as View
        // The room a small phone leaves it.
        val width = host.dp(336)
        val height = host.dp(600)
        card.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST),
        )
        card.layout(0, 0, card.measuredWidth, card.measuredHeight)
        assertEquals(height, card.height)
        val options = sheet.column.textViews().filter { it.text.startsWith("Option") }
        assertEquals(options.first().height, options.last().height)
        assertTrue(options.last().height > 0)
        assertTrue(card is ScrollView && card.canScrollVertically(1))
    }

    @Test
    fun aShortMenuIsOnlyAsTallAsItsOptions() {
        val sheet = Sheet(activity(), "Menu").apply { option("Only") {} }
        val card = sheet.column.parent as View
        card.measure(
            MeasureSpec.makeMeasureSpec(1_000, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(10_000, MeasureSpec.AT_MOST),
        )
        assertEquals(sheet.column.measuredHeight, card.measuredHeight)
    }

    @Test
    fun anAppIsFoundInTheListByItsName() {
        val host = activity()
        val picked = mutableListOf<App>()
        val sheet = Sheet(host, "Apps").apply {
            appList(listOf(testApp("Agenda"), testApp("Câmera"), testApp("Mapas"))) { picked += it }
            show()
        }
        val list = sheet.column.views().filterIsInstance<ListView>().single()
        val search = sheet.column.views().filterIsInstance<EditText>().single()
        assertEquals(3, list.adapter.count)
        search.setText("came")
        assertEquals(1, list.adapter.count)
        list.performItemClick(null, 0, 0)
        assertEquals(listOf("Câmera"), picked.map { it.label })
        search.setText("")
        assertEquals(3, list.adapter.count)
        sheet.dialog.dismiss()
    }
}
