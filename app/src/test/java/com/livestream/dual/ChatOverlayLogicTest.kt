package com.livestream.dual

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Unit tests for the chat overlay's pure resize/drag logic (ChatOverlayLogic.kt).
 * No Android framework, no device, no WindowManager — plain JUnit.
 *
 * The expected values are the real numbers from the device logs
 * (OnePlus 11R, density 3.5, portrait 2772x1240, landscape 1240x2772).
 */
class ChatOverlayLogicTest {

    private val density = 3.5f

    @Test
    fun fullHeightPortrait() {
        // 2772px / 3.5 = 792dp; min(460, 792-80-16=696) = 460dp; 460 * 3.5 = 1610px
        assertEquals(1610, computeFullHeightPx(2772, density))
    }

    @Test
    fun fullHeightLandscape() {
        // 1240px / 3.5 = 354dp; min(460, 354-80-16=258) = 258dp; 258 * 3.5 = 903px
        assertEquals(903, computeFullHeightPx(1240, density))
    }

    @Test
    fun targetHeightPortraitKeyboardOpen() {
        // Log 19:17:39: visibleBottom=1624, keyboardH=1148, overlay y=80dp (280px).
        // 1624 - 280 - 8dp(28px) = 1316px. The overlay shrinks so the input sits
        // just above the keyboard.
        assertEquals(1316, computeTargetHeight(1624, 2772, 280, 1610, 1610, density))
    }

    @Test
    fun targetHeightPortraitKeyboardClosedStaysPut() {
        // Log 19:17:52: visibleBottom=2618, keyboardH=154 (nav bar, not a keyboard).
        // The overlay was shrunk to 1316 while typing. When the keyboard closes it
        // STAYS at 1316 — there is no grow-back to full height. Full height only
        // comes back when the overlay is closed and reopened.
        assertEquals(1316, computeTargetHeight(2618, 2772, 280, 1610, 1316, density))
    }

    @Test
    fun targetHeightLandscapeKeyboardOpen() {
        // Log 19:34:49: visibleBottom=428, keyboardH=812, overlay dragged to y=-20.
        // 428 - (-20) - 28 = 420px.
        assertEquals(420, computeTargetHeight(428, 1240, -20, 903, 903, density))
    }

    @Test
    fun targetHeightLandscapeKeyboardClosedStaysPut() {
        // Keyboard closed in landscape: the overlay stays at its shrunk height
        // (420px) instead of growing back to 903px.
        assertEquals(420, computeTargetHeight(1240, 1240, 280, 903, 420, density))
    }

    @Test
    fun targetHeightKeyboardExactlyAtThresholdStaysPut() {
        // keyboardH = 2772 - 2422 = 350px = exactly 100dp. The shrink only applies
        // when keyboardH is STRICTLY above 100dp, so at exactly 100dp the height
        // stays where it is.
        assertEquals(1316, computeTargetHeight(2422, 2772, 280, 1610, 1316, density))
    }

    @Test
    fun targetHeightKeyboardBarelyOpenNeverExceedsFull() {
        // keyboardH = 351px, just above the threshold. The raw shrink value would be
        // 2421 - 280 - 28 = 2113px — TALLER than the full height (1610px). While the
        // keyboard is animating open the visible bottom can still be high enough for
        // this, which would make the overlay briefly grow past full height and then
        // snap back. It must be capped at full height.
        assertEquals(1610, computeTargetHeight(2421, 2772, 280, 1610, 1610, density))
    }

    @Test
    fun targetHeightNeverBelowMin() {
        // Overlay dragged far down (y=2000px): 1624 - 2000 - 28 = -404, which must
        // clamp to the 120dp minimum (420px), never negative or zero.
        assertEquals(420, computeTargetHeight(1624, 2772, 2000, 1610, 1610, density))
    }

    @Test
    fun dragRightMovesWindowLeft() {
        // TOP|END gravity: x is measured from the RIGHT edge. Dragging the finger
        // right by 100px must DECREASE x by 100 (the window moves left).
        // Dragging down by 50px increases y by 50.
        val (x, y) = computeDragPosition(56, 280, 500f, 600f, 600f, 650f)
        assertEquals(-44, x)
        assertEquals(330, y)
    }

    @Test
    fun dragLeftMovesWindowRight() {
        // Dragging the finger left by 100px must INCREASE x by 100.
        // Dragging up by 50px decreases y by 50.
        val (x, y) = computeDragPosition(56, 280, 500f, 600f, 400f, 550f)
        assertEquals(156, x)
        assertEquals(230, y)
    }

    @Test
    fun dragWithNoMovementKeepsPosition() {
        val (x, y) = computeDragPosition(56, 280, 500f, 600f, 500f, 600f)
        assertEquals(56, x)
        assertEquals(280, y)
    }

    @Test
    fun dragReturnsOnlyPositionNeverHeight() {
        // A drag must never change the height. computeDragPosition returns only
        // (x, y) — there is no height in its result at all, so the drag handler
        // cannot accidentally resize the overlay while moving it. This is the
        // build-64 fix: the drag-reverts-size bug came from the height being
        // recomputed on every drag move.
        val result = computeDragPosition(56, 280, 500f, 600f, 700f, 800f)
        assertEquals(2, result.toList().size)
        assertEquals(-144, result.first)
        assertEquals(480, result.second)
    }
}
