package com.livestream.dual

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Unit tests for the chat overlay's pure resize/drag logic (ChatOverlayLogic.kt).
 * Plain JUnit, no Android framework. Expected values are the real numbers
 * from the device logs (OnePlus 11R, density 3.5).
 */
class ChatOverlayLogicTest {

    private val density = 3.5f

    @Test
    fun fullHeightPortrait() {
        // 2772px / 3.5 = 792dp; min(443, 792-80-16=696) = 443dp; 443 * 3.5 = 1550px
        assertEquals(1550, computeFullHeightPx(2772, density))
    }

    @Test
    fun fullHeightLandscape() {
        // 1240px / 3.5 = 354dp; min(443, 354-80-16=258) = 258dp; 258 * 3.5 = 903px
        assertEquals(903, computeFullHeightPx(1240, density))
    }

    @Test
    fun panPortraitKeyboardOpen() {
        // Log 19:17:39: visibleBottom=1624, keyboardH=1148, overlay 1550px at y=280.
        // The input sits at the overlay bottom (280 + 1550 = 1830), below the
        // keyboard top (1624). Pan up so the bottom is just above the keyboard:
        // 1624 - 28 - 1550 = 46. The height stays 1550.
        assertEquals(46, computePanY(1624, 2772, 1550, 280, 280, density, true))
    }

    @Test
    fun panPortraitKeyboardClosedReturnsToRest() {
        // Log 19:17:52: visibleBottom=2618, keyboardH=154 (nav bar, not a keyboard).
        // The keyboard is closed AND the input has lost focus, so the overlay
        // slides back down to its rest Y.
        assertEquals(280, computePanY(2618, 2772, 1550, 280, 46, density, false))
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
        assertEquals(280, computePanY(2422, 2772, 1550, 280, 280, density, true))
    }

    @Test
    fun panLandscapeTransientClosedReadingWhileTypingStaysPut() {
        // A transient full-screen reading (visibleBottom=1240) mid-animation
        // while typing is a flicker, not a real keyboard close — stay at -503.
        assertEquals(-503, computePanY(1240, 1240, 903, 280, -503, density, true))
    }

    @Test
    fun panPortraitTransientClosedReadingWhileTypingStaysPut() {
        // Same flicker guard in portrait: panned to 46, transient full-screen
        // reading, input still focused — stay at 46.
        assertEquals(46, computePanY(2618, 2772, 1550, 280, 46, density, true))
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
        // A drag must never change the height — computeDragPosition returns
        // only (x, y), so the drag handler cannot accidentally resize it.
        val result = computeDragPosition(56, 280, 500f, 600f, 700f, 800f)
        assertEquals(2, result.toList().size)
        assertEquals(-144, result.first)
        assertEquals(480, result.second)
    }
}
