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
        assertEquals(1316, computeTargetHeight(1624, 2772, 280, 1610, density))
    }

    @Test
    fun targetHeightPortraitKeyboardClosed() {
        // Log 19:17:52: visibleBottom=2618, keyboardH=154 (nav bar, not a keyboard).
        // 154px is below the 100dp threshold, so the overlay restores to full height.
        assertEquals(1610, computeTargetHeight(2618, 2772, 280, 1610, density))
    }

    @Test
    fun targetHeightLandscapeKeyboardOpen() {
        // Log 19:34:49: visibleBottom=428, keyboardH=812, overlay dragged to y=-20.
        // 428 - (-20) - 28 = 420px.
        assertEquals(420, computeTargetHeight(428, 1240, -20, 903, density))
    }

    @Test
    fun targetHeightLandscapeKeyboardClosed() {
        // Keyboard closed in landscape: visibleBottom is the full screen height.
        assertEquals(903, computeTargetHeight(1240, 1240, 280, 903, density))
    }

    @Test
    fun targetHeightKeyboardExactlyAtThresholdRestores() {
        // keyboardH = 2772 - 2422 = 350px = exactly 100dp. The shrink only applies
        // when keyboardH is STRICTLY above 100dp, so at exactly 100dp it restores.
        assertEquals(1610, computeTargetHeight(2422, 2772, 280, 1610, density))
    }

    @Test
    fun targetHeightKeyboardBarelyOpenNeverExceedsFull() {
        // keyboardH = 351px, just above the threshold. The raw shrink value would be
        // 2421 - 280 - 28 = 2113px — TALLER than the full height (1610px). While the
        // keyboard is animating open the visible bottom can still be high enough for
        // this, which would make the overlay briefly grow past full height and then
        // snap back. It must be capped at full height.
        assertEquals(1610, computeTargetHeight(2421, 2772, 280, 1610, density))
    }

    @Test
    fun targetHeightNeverBelowMin() {
        // Overlay dragged far down (y=2000px): 1624 - 2000 - 28 = -404, which must
        // clamp to the 120dp minimum (420px), never negative or zero.
        assertEquals(420, computeTargetHeight(1624, 2772, 2000, 1610, density))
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

    // --- Conditional restore guard (rapid-succession race, build 66) ---
    // shouldRestoreHeight must be false whenever the user is typing again
    // (input has focus) or the keyboard is still open. It is only true when
    // the input has lost focus AND the keyboard is actually closed.

    @Test
    fun restoreAllowedWhenInputUnfocusedAndKeyboardClosed() {
        // Normal Send: focus moved to the root at 120ms, keyboard closed (154px
        // is just the nav bar). The restore may run.
        assertEquals(true, shouldRestoreHeight(false, 154, density))
    }

    @Test
    fun restoreBlockedWhenUserTypingAgain() {
        // The race: the user taps the input again within 350ms of Send, so the
        // input has focus even though the keyboard reads as closed. The restore
        // must NOT fire, or it would fight the keyboard that is about to open.
        assertEquals(false, shouldRestoreHeight(true, 154, density))
    }

    @Test
    fun restoreBlockedWhenKeyboardStillOpen() {
        // The hide failed and the keyboard is still up (1148px). The restore
        // must NOT force full height, or the input would go behind the keyboard.
        assertEquals(false, shouldRestoreHeight(false, 1148, density))
    }

    @Test
    fun restoreBlockedWhenTypingAgainAndKeyboardOpen() {
        assertEquals(false, shouldRestoreHeight(true, 1148, density))
    }

    @Test
    fun restoreAllowedAtExactly100dpThreshold() {
        // keyboardH = 350px = exactly 100dp counts as closed.
        assertEquals(true, shouldRestoreHeight(false, 350, density))
    }

    @Test
    fun restoreBlockedJustAbove100dpThreshold() {
        // keyboardH = 351px, one pixel above the threshold, counts as open.
        assertEquals(false, shouldRestoreHeight(false, 351, density))
    }
}
