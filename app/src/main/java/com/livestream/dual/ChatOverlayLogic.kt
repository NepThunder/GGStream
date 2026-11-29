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
 * Target overlay height in px.
 * keyboardH = screenH - visibleBottom. If the keyboard is open (taller than 100dp),
 * the overlay shrinks so its bottom (the input row) sits just above the keyboard.
 * Otherwise it restores to full height. Never smaller than 120dp, and never taller
 * than fullHeightPx (while the keyboard is animating open, the visible bottom can
 * still be high enough that the raw shrink value would exceed full height).
 */
fun computeTargetHeight(
    visibleBottom: Int,
    screenH: Int,
    overlayY: Int,
    fullHeightPx: Int,
    density: Float
): Int {
    val minH = (120 * density).toInt()
    val margin = (8 * density).toInt()
    val keyboardH = screenH - visibleBottom
    if (keyboardH > (100 * density).toInt()) {
        return (visibleBottom - overlayY - margin).coerceIn(minH, fullHeightPx)
    }
    return fullHeightPx
}

/**
 * Whether the conditional height restore after Send may run.
 * The restore must NOT run while the user is typing again (the input has focus),
 * and must NOT run while the keyboard is still open. It only runs when the input
 * has lost focus AND the keyboard is actually closed. This is the guard against
 * the rapid-succession race: if the user taps the input again within 350ms of
 * sending, the restore must leave the height alone.
 */
fun shouldRestoreHeight(inputHasFocus: Boolean, keyboardH: Int, density: Float): Boolean {
    if (inputHasFocus) return false
    return keyboardH <= (100 * density).toInt()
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
