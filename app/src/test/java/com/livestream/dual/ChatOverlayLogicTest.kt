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
    fun overlayHeightLandscapeIsShort() {
        // Landscape (screenW 2772 > screenH 1240): the overlay is the top 32%
        // of the screen (396px), so the input row sits above the keyboard
        // (top at 428px) with a 32px gap, and nothing ever needs to move.
        assertEquals(396, computeOverlayHeightPx(1240, 2772, density))
    }

    @Test
    fun overlayHeightPortraitIsFull() {
        // Portrait (screenW 1240 < screenH 2772): the full height, as before.
        assertEquals(1610, computeOverlayHeightPx(2772, 1240, density))
    }

    @Test
    fun restYLandscapeIsTop() {
        // Landscape: the short overlay sits at the very top (y=0).
        assertEquals(0, computeRestY(1240, 2772, density))
    }

    @Test
    fun restYPortraitIs80dp() {
        // Portrait: 80dp from the top, as before (80 * 3.5 = 280px).
        assertEquals(280, computeRestY(2772, 1240, density))
    }

    @Test
    fun landscapeShortOverlayNeverPans() {
        // The short landscape overlay (396px at y=0) already fits above the
        // keyboard: 428 - 28 - 396 = 4, which is below the rest Y of 0, so
        // the pan is a no-op. The input stays visible above the keyboard
        // without any pan, listener, or focus dependency.
        assertEquals(0, computePanY(428, 1240, 396, 0, 0, density, true))
    }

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
    fun panPortraitKeyboardOpen() {
        // Log 19:17:39: visibleBottom=1624, keyboardH=1148, overlay 1610px at y=280.
        // The input sits at the overlay bottom (280 + 1610 = 1890), below the
        // keyboard top (1624). Pan up so the bottom is just above the keyboard:
        // 1624 - 28 - 1610 = -14. The height stays 1610.
        assertEquals(-14, computePanY(1624, 2772, 1610, 280, 280, density, true))
    }

    @Test
    fun panPortraitKeyboardClosedReturnsToRest() {
        // Log 19:17:52: visibleBottom=2618, keyboardH=154 (nav bar, not a keyboard).
        // The keyboard is closed AND the input has lost focus, so the overlay
        // slides back down to its rest Y.
        assertEquals(280, computePanY(2618, 2772, 1610, 280, -14, density, false))
    }

    @Test
    fun panLandscapeKeyboardOpen() {
        // Log 19:34:49: visibleBottom=428, keyboardH=812, overlay 903px at y=280.
        // Pan up so the input clears the keyboard: 428 - 28 - 903 = -503. The
        // top of the overlay goes off-screen; the input and recent messages
        // stay visible. The height stays 903.
        assertEquals(-503, computePanY(428, 1240, 903, 280, 280, density, true))
    }

    @Test
    fun panLandscapeKeyboardClosedReturnsToRest() {
        assertEquals(280, computePanY(1240, 1240, 903, 280, -503, density, false))
    }

    @Test
    fun panAlreadyFitsDoesNotMove() {
        // A short overlay (400px) at y=0 already fits above the keyboard
        // (428 - 28 - 400 = 0, which is not above the rest Y of 0).
        assertEquals(0, computePanY(428, 1240, 400, 0, 0, density, true))
    }

    @Test
    fun panDraggedDownKeyboardOpenPansBackUp() {
        // The user dragged the overlay down to y=500 while the keyboard is open.
        // It must pan back up to -503 so the input stays above the keyboard.
        assertEquals(-503, computePanY(428, 1240, 903, 500, 500, density, true))
    }

    @Test
    fun panKeyboardExactlyAtThresholdDoesNotMove() {
        // keyboardH = 2772 - 2422 = 350px = exactly 100dp. The pan only applies
        // when keyboardH is STRICTLY above 100dp, so at exactly 100dp it stays.
        assertEquals(280, computePanY(2422, 2772, 1610, 280, 280, density, true))
    }

    @Test
    fun panLandscapeTransientClosedReadingWhileTypingStaysPut() {
        // The screenshot bug (test-build-69, 2026-11-30): in landscape the
        // overlay is panned to -503 while the user types, but the visible frame
        // briefly reports the full screen (visibleBottom=1240, keyboardH=0)
        // mid-animation even though the keyboard is open. While the input
        // still has focus, that "closed" reading is a flicker, not a real
        // keyboard close — the overlay must STAY at -503 so the input stays
        // above the keyboard, not slide back down to 280 (where the keyboard
        // covers the input and only the keyboard's Done check is visible).
        assertEquals(-503, computePanY(1240, 1240, 903, 280, -503, density, true))
    }

    @Test
    fun panPortraitTransientClosedReadingWhileTypingStaysPut() {
        // Same flicker guard in portrait: panned to -14, transient full-screen
        // reading, input still focused — stay at -14.
        assertEquals(-14, computePanY(2618, 2772, 1610, 280, -14, density, true))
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
