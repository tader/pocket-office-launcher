package nl.tader.suite

import android.view.KeyEvent
import nl.tader.toolkit.AltMenuState

/** Returns null for ordinary/chord events, false for a clean tap, and true for a clean double tap. */
internal class GlobalAltGesture(private val state: AltMenuState = AltMenuState()) {
    fun onKeyEvent(event: KeyEvent): Boolean? {
        val alt = event.keyCode == KeyEvent.KEYCODE_ALT_LEFT
        val otherModifier = event.isCtrlPressed || event.isShiftPressed || event.isMetaPressed
        if (event.action == KeyEvent.ACTION_DOWN) {
            state.down(alt, otherModifier, event.repeatCount, event.eventTime)
        } else if (event.action == KeyEvent.ACTION_UP && state.up(alt, event.isCanceled)) {
            return state.doubleTap(event.eventTime)
        }
        return null
    }

    fun reset() = state.reset()
}
