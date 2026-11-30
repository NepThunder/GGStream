package com.livestream.dual

// Pure, framework-free logic for the chat overlay's resize and drag behaviour.
// Kept separate from ChatOverlay so it can be unit-tested with plain JUnit:
// no WindowManager, no InputMethodManager, no device needed. The numbers in the
// tests are the real values from the device logs (OnePlus 11R, density 3.5).

/**
 * Overlay height in px for the current orientation. Portrait uses the full
 * height (computeFullHeightPx). Landscape uses a SHORT height — the top ~1/3
 * of the screen — so the input row always sits above the keyboard and the
 * overlay never needs to move, pan, or resize when the user types. This is
 * the fix for the landscape input being hidden behind the keyboard
 * (test-builds 69-70): the pan relied on the visible frame and the input
 * focus, and both proved unreliable in landscape (the frame flickers to
 * "full screen" mid-animation, and the focus is lost when the user taps the
 * keyboard's Done check, which slides the box back down while the keyboard
 * is still open). A short landscape overlay has no such dependency — the
 * input is above the keyboard by construction, always.
 */
fun computeOverlayHeightPx(screenH: Int, screenW: Int, density: Float): Int {
    if (screenW > screenH) return (screenH * 0.32f).toInt()
    return computeFullHeightPx(screenH, density)
}

/**
 * Rest Y in px for the current orientation. Landscape sits at the very top
 * (y=0) so the short overlay uses the space above the keyboard. Portrait
 * sits at 80dp from the top as before.
 */
fun computeRestY(screenH: Int, screenW: Int, density: Float): Int {
    if (screenW > screenH) return 0
    return (80 * density).toInt()
}

/** Full overlay height in px, from the screen height and density. */
fun computeFullHeightPx(screenHeightPx: Int, density: Float): Int {
    val screenHeightDp = screenHeightPx / density
    val topDp = 80
    return (minOf(460, (screenHeightDp - topDp - 16).toInt()) * density).toInt()
}

/**
 * New overlay Y in px when the keyboard opens or closes. The overlay NEVER
 * changes height — it only slides up (pan) so the input row sits just above
 * the keyboard, and slides back down to restY when the keyboard closes.
 * keyboardH = screenH - visibleBottom. If the keyboard is open (taller than
 * 100dp), the overlay's bottom should sit just above the keyboard top, so
 * newY = visibleBottom - margin - overlayHeight. If that is below restY
 * (the overlay already fits above the keyboard), stay at restY. If the
 * keyboard reads as closed, return restY — UNLESS the input still has focus.
 * While the user is typing, a "closed" reading is a transient flicker during
 * the keyboard animation (the visible frame briefly reports the full screen
 * even though the keyboard is open), so the overlay must STAY at its current
 * Y instead of sliding back down. It only slides back to restY once the
 * input loses focus, when the keyboard is genuinely closing.
 */
fun computePanY(
    visibleBottom: Int,
    screenH: Int,
    overlayHeight: Int,
    restY: Int,
    currentY: Int,
    density: Float,
    inputHasFocus: Boolean
): Int {
    val margin = (8 * density).toInt()
    val keyboardH = screenH - visibleBottom
    if (keyboardH > (100 * density).toInt()) {
        val pannedY = visibleBottom - margin - overlayHeight
        return minOf(pannedY, restY)
    }
    if (inputHasFocus) return currentY
    return restY
}

/**
 * New overlay position after a drag move. The overlay uses TOP|END gravity, so x is
 * measured from the RIGHT edge: dragging right (rawX increases) moves the window LEFT
 * (x decreases). y is measured from the top, so dragging down increases y.
 * Returns only (x, y) — a drag must never change the height.
 */
fun computeDragPosition(
    startParamX: Int,
    startParamY: Int,
    startX: Float,
    startY: Float,
    rawX: Float,
    rawY: Float
): Pair<Int, Int> {
    val x = startParamX - (rawX - startX).toInt()
    val y = startParamY + (rawY - startY).toInt()
    return x to y
}
