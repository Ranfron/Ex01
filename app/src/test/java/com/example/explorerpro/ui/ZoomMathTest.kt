// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomMathTest {

    private val eps = 0.001f

    @Test
    fun clampKeepsAValueInside() {
        assertEquals(1f, ZoomMath.clamp(0.2f, 1f, 5f), eps)
        assertEquals(5f, ZoomMath.clamp(9f, 1f, 5f), eps)
        assertEquals(3f, ZoomMath.clamp(3f, 1f, 5f), eps)
    }

    @Test
    fun panStaysWithinTheContent() {
        // content 3000 wide in a view 1000 wide: the left edge may be anywhere from -2000 to 0
        assertEquals(0f, ZoomMath.clampPan(150f, 3000f, 1000f), eps)
        assertEquals(-2000f, ZoomMath.clampPan(-2500f, 3000f, 1000f), eps)
        assertEquals(-700f, ZoomMath.clampPan(-700f, 3000f, 1000f), eps)
        // content that is not bigger than the view cannot be moved
        assertEquals(0f, ZoomMath.clampPan(-50f, 1000f, 1000f), eps)
        assertEquals(0f, ZoomMath.clampPan(40f, 800f, 1000f), eps)
    }

    @Test
    fun theFocusPointStaysUnderTheFingers() {
        // content point under focus before and after must be the same: (focus - offset) / scale
        val offset = -300f
        val focus = 400f
        val before = (focus - offset) / 2f
        val newOffset = ZoomMath.anchoredOffset(offset, focus, 2f, 4f)
        val after = (focus - newOffset) / 4f
        assertEquals(before, after, eps)
        assertEquals(offset, ZoomMath.anchoredOffset(offset, focus, 2f, 2f), eps)
        assertEquals(offset, ZoomMath.anchoredOffset(offset, focus, 0f, 2f), eps) // no scale to go from: unchanged
    }

    @Test
    fun doubleTapZoomsInThenOut() {
        assertEquals(2.5f, ZoomMath.doubleTapTarget(1f, 1f, 5f), eps)
        assertEquals(1f, ZoomMath.doubleTapTarget(2.5f, 1f, 5f), eps)
        assertEquals(1f, ZoomMath.doubleTapTarget(1.3f, 1f, 5f), eps)
        assertEquals(2f, ZoomMath.doubleTapTarget(1f, 1f, 2f), eps) // never above the maximum
    }

    @Test
    fun textSizeFollowsThePinchWithinLimits() {
        assertEquals(26f, ZoomMath.nextTextSize(13f, 2f, 8f, 32f), eps)
        assertEquals(32f, ZoomMath.nextTextSize(30f, 2f, 8f, 32f), eps)
        assertEquals(8f, ZoomMath.nextTextSize(10f, 0.1f, 8f, 32f), eps)
        assertTrue(ZoomMath.worthApplying(13f, 13.3f))
        assertFalse(ZoomMath.worthApplying(13f, 13.1f))
    }

    @Test
    fun aPageKeepsItsShape() {
        assertEquals(1414, ZoomMath.pageHeight(1000, 1.4142f))
        assertEquals(1, ZoomMath.pageHeight(1, 0.0001f))
    }

    @Test
    fun aHugePageIsDrawnSmallerThanWanted() {
        // A4: ratio 1.414. 12 million pixels -> width about 2913
        val w = ZoomMath.renderWidth(10_000, 1.4142f, 12_000_000L)
        assertTrue("w=$w", w in 2900..2930)
        assertTrue(w.toLong() * (w * 1.4142f).toLong() <= 12_000_000L)
        assertEquals(1080, ZoomMath.renderWidth(1080, 1.4142f, 12_000_000L)) // wanted fits: unchanged
        assertEquals(500, ZoomMath.renderWidth(500, 0f, 1L)) // no ratio known: no limit
        assertEquals(1, ZoomMath.renderWidth(500, 1000f, 10L))
    }

    @Test
    fun thePageNumberIsKeptInRange() {
        assertEquals(1, ZoomMath.pageNumber(-1, 10))
        assertEquals(4, ZoomMath.pageNumber(3, 10))
        assertEquals(10, ZoomMath.pageNumber(99, 10))
        assertEquals(1, ZoomMath.pageNumber(0, 0))
    }

    // ── page list ──

    private val ratios = floatArrayOf(1f, 2f, 1f) // pages 1000 wide: 1000, 2000 and 1000 high, with a gap of 10

    @Test
    fun theListHasTheHeightOfAllPagesAndGaps() {
        assertEquals(4030L, ZoomMath.totalHeight(ratios, 1000, 10))
        assertEquals(0L, ZoomMath.totalHeight(FloatArray(0), 1000, 10))
    }

    @Test
    fun theScrollOffsetCountsThePagesAbove() {
        assertEquals(0L, ZoomMath.scrollOffset(ratios, 1000, 10, 0, 0))
        assertEquals(1010L + 50L, ZoomMath.scrollOffset(ratios, 1000, 10, 1, -50)) // page 2, 50 px scrolled into it
        assertEquals(1010L - 30L, ZoomMath.scrollOffset(ratios, 1000, 10, 1, 30)) // its top is still 30 px below the screen top
    }

    @Test
    fun aHeightInTheListIsFoundAsPageAndOffset() {
        assertEquals(0 to 500, ZoomMath.locate(ratios, 1000, 10, 500))
        assertEquals(1 to 0, ZoomMath.locate(ratios, 1000, 10, 1010))
        assertEquals(1 to 1500, ZoomMath.locate(ratios, 1000, 10, 2510))
        assertEquals(2 to 5, ZoomMath.locate(ratios, 1000, 10, 3025))
        assertEquals(0 to 0, ZoomMath.locate(ratios, 1000, 10, -40)) // above the list: the top
        val last = ZoomMath.locate(ratios, 1000, 10, 99_999)
        assertEquals(2, last.first) // below the list: the last page
        assertEquals(0 to 0, ZoomMath.locate(FloatArray(0), 1000, 10, 5))
    }

    // ── the scroll handle ──

    @Test
    fun theHandleIsAsTallAsTheVisiblePartButNeverTiny() {
        assertEquals(100f, ZoomMath.thumbHeight(1000, 100, 1000f, 40f), eps)
        assertEquals(40f, ZoomMath.thumbHeight(100_000, 100, 1000f, 40f), eps)
        assertEquals(1000f, ZoomMath.thumbHeight(100, 500, 1000f, 40f), eps) // everything fits: the whole track
        assertEquals(30f, ZoomMath.thumbHeight(100_000, 100, 30f, 40f), eps) // a track shorter than the minimum
    }

    @Test
    fun theHandleMovesAlongTheTrack() {
        assertEquals(0f, ZoomMath.thumbTop(0, 1000, 100, 500f, 50f), eps)
        assertEquals(450f, ZoomMath.thumbTop(900, 1000, 100, 500f, 50f), eps) // scrolled to the end: handle at the bottom
        assertEquals(225f, ZoomMath.thumbTop(450, 1000, 100, 500f, 50f), eps)
        assertEquals(0f, ZoomMath.thumbTop(5, 100, 100, 500f, 500f), eps)
    }

    @Test
    fun aFingerOnTheTrackGivesAPlaceInTheList() {
        assertEquals(0f, ZoomMath.fractionFromTouch(10f, 500f, 50f), eps)
        assertEquals(1f, ZoomMath.fractionFromTouch(495f, 500f, 50f), eps)
        assertEquals(0.5f, ZoomMath.fractionFromTouch(250f, 500f, 50f), eps)
        assertEquals(0f, ZoomMath.fractionFromTouch(250f, 50f, 50f), eps)
    }

    // ── grid ──

    @Test
    fun aPinchStepsTheNumberOfColumns() {
        assertEquals(3, ZoomMath.nextSpan(4, 1.3f, 2, 8))
        assertEquals(5, ZoomMath.nextSpan(4, 0.7f, 2, 8))
        assertEquals(4, ZoomMath.nextSpan(4, 1.1f, 2, 8))
        assertEquals(2, ZoomMath.nextSpan(2, 2f, 2, 8))
        assertEquals(8, ZoomMath.nextSpan(8, 0.5f, 2, 8))
    }

    @Test
    fun aPartOfABigPictureIsReadAtAboutTheScreenSize() {
        assertEquals(1, ZoomMath.regionSample(1000, 1000))
        assertEquals(1, ZoomMath.regionSample(1500, 1000)) // halving would leave 750: too small
        assertEquals(2, ZoomMath.regionSample(2000, 1000))
        assertEquals(4, ZoomMath.regionSample(4500, 1000))
        assertEquals(1, ZoomMath.regionSample(0, 1000))
        assertEquals(1, ZoomMath.regionSample(500, 0))
    }

    @Test
    fun aPartOfATurnedPictureIsFoundInTheOriginal() {
        // original 4 x 2; the pixel at x 1..2, y 0..1
        assertArrayEquals(floatArrayOf(1f, 0f, 2f, 1f), ZoomMath.unturnedRect(1f, 1f, 2f, 2f, 90, 4, 2), 0.001f) // turned 90: it is at x 1..2, y 1..2
        assertArrayEquals(floatArrayOf(1f, 0f, 2f, 1f), ZoomMath.unturnedRect(2f, 1f, 3f, 2f, 180, 4, 2), 0.001f)
        assertArrayEquals(floatArrayOf(1f, 0f, 2f, 1f), ZoomMath.unturnedRect(0f, 2f, 1f, 3f, 270, 4, 2), 0.001f)
        assertArrayEquals(floatArrayOf(1f, 0f, 2f, 1f), ZoomMath.unturnedRect(1f, 0f, 2f, 1f, 0, 4, 2), 0.001f)
    }

    @Test
    fun theVisiblePartOfAZoomedPage() {
        // list 3000 wide moved 1000 to the left, view 1000 x 2000; the page is 4000 high and its top is 500 above the view
        val part = ZoomMath.visiblePart(-1000f, 1000f, 3000f, -500f, 4000f, 2000f)!!
        assertArrayEquals(floatArrayOf(1000f, 500f, 2000f, 2500f), part, 0.001f)
        // a page below the view, or beside it: nothing
        assertEquals(null, ZoomMath.visiblePart(0f, 1000f, 3000f, 2100f, 4000f, 2000f))
        assertEquals(null, ZoomMath.visiblePart(-1000f, 1000f, 1000f, 0f, 4000f, 2000f))
        // not zoomed: the whole width
        assertArrayEquals(floatArrayOf(0f, 0f, 1000f, 1400f), ZoomMath.visiblePart(0f, 1000f, 1000f, 0f, 1400f, 1500f)!!, 0.001f)
    }

    @Test
    fun aMarginStaysInsideThePage() {
        val bigger = ZoomMath.withMargin(floatArrayOf(100f, 100f, 200f, 300f), 1000f, 1000f, 0.1f)
        assertArrayEquals(floatArrayOf(90f, 80f, 210f, 320f), bigger, 0.001f)
        val edge = ZoomMath.withMargin(floatArrayOf(0f, 0f, 1000f, 1000f), 1000f, 1000f, 0.1f)
        assertArrayEquals(floatArrayOf(0f, 0f, 1000f, 1000f), edge, 0.001f)
    }

    @Test
    fun aTileCoversWhatIsInsideIt() {
        val tile = floatArrayOf(0f, 0f, 100f, 100f)
        assertTrue(ZoomMath.covers(tile, floatArrayOf(10f, 10f, 90f, 90f)))
        assertTrue(ZoomMath.covers(tile, tile))
        assertFalse(ZoomMath.covers(tile, floatArrayOf(10f, 10f, 101f, 90f)))
        assertFalse(ZoomMath.covers(tile, floatArrayOf(-1f, 10f, 90f, 90f)))
    }

    @Test
    fun aTileHasOnePixelPerScreenPixelUnlessThatIsTooMany() {
        assertEquals(1000 to 2000, ZoomMath.tileSize(1000f, 2000f, 10_000_000L))
        val small = ZoomMath.tileSize(1000f, 2000f, 1_000_000L)
        assertTrue(small.first.toLong() * small.second <= 1_000_000L)
        assertEquals(1000f / 2000f, small.first.toFloat() / small.second, 0.01f) // same shape
        assertEquals(1 to 1, ZoomMath.tileSize(0.2f, 0.2f, 100L))
    }

    @Test
    fun matchesAreWalkedRoundTheList() {
        assertEquals(1, ZoomMath.wrapIndex(1, 5))
        assertEquals(0, ZoomMath.wrapIndex(5, 5))
        assertEquals(4, ZoomMath.wrapIndex(-1, 5))
        assertEquals(-1, ZoomMath.wrapIndex(3, 0))
    }

    @Test
    fun aMatchIsShownAThirdOfTheWayDown() {
        // the match is half way down a page 1500 high; the view is 900 high: its top goes to y = 300
        assertEquals(-(750 - 300), ZoomMath.matchOffset(0.5f, 1500, 900))
        assertArrayEquals(floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f), ZoomMath.normalizeRect(10f, 40f, 30f, 80f, 100f, 200f)!!, 0.0001f)
        assertEquals(null, ZoomMath.normalizeRect(1f, 1f, 2f, 2f, 0f, 100f))
    }
}
