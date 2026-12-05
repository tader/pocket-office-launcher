package nl.tader.suite

import android.view.KeyEvent

/** Recognizes Alt+Space once and consumes the matching Space release. */
internal class GlobalAltSpaceGesture {
    private var active = false

    /** True for the chord's down/repeat/up events; [toggle] is true only on its first down. */
    fun onKeyEvent(event: KeyEvent): Pair<Boolean, Boolean> {
        if (event.keyCode != KeyEvent.KEYCODE_SPACE) return false to false
        if (event.action == KeyEvent.ACTION_UP && active) {
            active = false
            return true to false
        }
        if (event.action != KeyEvent.ACTION_DOWN || !event.isAltPressed || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed) {
            return active to false
        }
        if (event.repeatCount != 0 || active) return true to false
        active = true
        return true to true
    }

    fun reset() { active = false }
}
