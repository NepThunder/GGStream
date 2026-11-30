package com.livestream.dual

// Pure, framework-free logic for the chat overlay's resize and drag behaviour.
// Kept separate from ChatOverlay so it can be unit-tested with plain JUnit:
// no WindowManager, no InputMethodManager, no device needed. The numbers in the
// tests are the real values from the device logs (OnePlus 11R, density 3.5).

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
 * keyboard is closed, return restY.
 */
fun computePanY(
    visibleBottom: Int,
    screenH: Int,
    overlayHeight: Int,
    restY: Int,
    density: Float
): Int {
    val margin = (8 * density).toInt()
    val keyboardH = screenH - visibleBottom
    if (keyboardH > (100 * density).toInt()) {
        val pannedY = visibleBottom - margin - overlayHeight
        return minOf(pannedY, restY)
    }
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
