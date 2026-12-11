package app.orchard.tv.lite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UiScaleAndRenameTest {

    @Test
    fun uiScaleParsesKnownAndUnknownKeys() {
        assertEquals(UiScale.Default, UiScale.of("1.0"))
        assertEquals(UiScale.X12, UiScale.of("1.2"))
        assertEquals(UiScale.X15, UiScale.of("1.5"))
        assertEquals(UiScale.X20, UiScale.of("2.0"))
        assertEquals(1.0f, UiScale.Default.factor, 0.0001f)
        assertEquals(1.2f, UiScale.X12.factor, 0.0001f)
        assertEquals(1.5f, UiScale.X15.factor, 0.0001f)
        assertEquals(2.0f, UiScale.X20.factor, 0.0001f)

        assertEquals(UiScale.Default, UiScale.of(null))
        assertEquals(UiScale.Default, UiScale.of(""))
        assertEquals(UiScale.Default, UiScale.of("3.0"))
    }

    @Test
    fun normalizeRenameResetsOnBlankOrOriginal() {
        assertNull(RenameAppDialog.normalizeRename("", "AIDA64"))
        assertNull(RenameAppDialog.normalizeRename("   ", "AIDA64"))
        assertNull(RenameAppDialog.normalizeRename("AIDA64", "AIDA64"))
        assertNull(RenameAppDialog.normalizeRename("  AIDA64  ", "AIDA64"))

        assertEquals("系统信息", RenameAppDialog.normalizeRename("  系统信息 ", "AIDA64"))
        assertEquals("AIDA64 Pro", RenameAppDialog.normalizeRename("AIDA64 Pro", "AIDA64"))
    }

    @Test
    fun computeGridScrollClearsStatusBarAcrossScales() {
        val canvasH = 540f
        val tileH = 82.8f
        val topRowY = 350f

        // 1.0x name + 1.0x bar, 3 rows, focus on 3rd row: all 3 rows fit below safeTop (72)
        val pitch1x = tileH + 50f
        val safe1x = 72f
        val rest1x = maxOf(canvasH * 0.37f, safe1x + pitch1x)
        val scroll1x = HomeView.computeGridScroll(2, 3, topRowY, pitch1x, safe1x, rest1x, canvasH)
        assertEquals(safe1x, topRowY - scroll1x, 0.01f)

        // 2.0x name + 1.0x bar, 3 rows, focus on 3rd row: row 1 aligns at safeTop (72), row 0 moves above safeTop
        val pitch2x = tileH + 50f + 15f * 1.6f
        val rest2x1x = maxOf(canvasH * 0.37f, safe1x + pitch2x)
        val scroll2x1x = HomeView.computeGridScroll(2, 3, topRowY, pitch2x, safe1x, rest2x1x, canvasH)
        assertEquals(safe1x, topRowY + pitch2x - scroll2x1x, 0.01f)
        assert(topRowY - scroll2x1x < 0f)

        // 2.0x name + 2.0x bar, 3 rows, focus on 3rd row: row 1 aligns at safeTop (106), row 0 moves above safeTop
        val safe2x = 28f + 34f * 2.0f + 10f
        val rest2x2x = maxOf(canvasH * 0.37f, safe2x + pitch2x)
        val scroll2x2x = HomeView.computeGridScroll(2, 3, topRowY, pitch2x, safe2x, rest2x2x, canvasH)
        assertEquals(safe2x, topRowY + pitch2x - scroll2x2x, 0.01f)
        assert(topRowY - scroll2x2x < 0f)

        // 1.0x name + 2.0x bar, 3 rows, focus on 3rd row: row 1 aligns at safeTop (106)
        val rest1x2x = maxOf(canvasH * 0.37f, safe2x + pitch1x)
        val scroll1x2x = HomeView.computeGridScroll(2, 3, topRowY, pitch1x, safe2x, rest1x2x, canvasH)
        assertEquals(safe2x, topRowY + pitch1x - scroll1x2x, 0.01f)
        assert(topRowY - scroll1x2x < 0f)
    }

    @Test
    fun sheetScrollTargetReturnsToTopOnFirstRow() {
        val viewport = 348f
        val margin = 16f
        val contentHeight = 1400f

        // Returning to row 0 from a shallow scroll (where top + currentShift >= margin) still snaps to 0f.
        assertEquals(0f, Sheet.computeScrollTarget(0, 10, 95f, 227f, contentHeight, viewport, margin, -50f), 0.001f)
        // Returning to row 0 from a deep scroll also snaps to 0f so the header title stays unclipped.
        assertEquals(0f, Sheet.computeScrollTarget(0, 10, 95f, 227f, contentHeight, viewport, margin, -400f), 0.001f)

        // Middle row inside viewport keeps currentShift.
        assertEquals(-100f, Sheet.computeScrollTarget(3, 10, 180f, 260f, contentHeight, viewport, margin, -100f), 0.001f)
        // Middle row extending below viewport scrolls down just enough.
        assertEquals(-(400f - viewport + margin), Sheet.computeScrollTarget(4, 10, 320f, 400f, contentHeight, viewport, margin, 0f), 0.001f)
        // Middle row above viewport scrolls up to respect top margin.
        assertEquals(-(180f - margin), Sheet.computeScrollTarget(2, 10, 180f, 260f, contentHeight, viewport, margin, -300f), 0.001f)

        // Last row scrolls to contentHeight so trailing non-focusable About section is visible.
        assertEquals(-(contentHeight - viewport + margin), Sheet.computeScrollTarget(10, 10, 1200f, 1280f, contentHeight, viewport, margin, -600f), 0.001f)
    }
}
