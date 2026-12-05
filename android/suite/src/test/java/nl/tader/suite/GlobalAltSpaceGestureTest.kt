package nl.tader.suite

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class GlobalAltSpaceGestureTest {
    private val gesture = GlobalAltSpaceGesture()
    private fun key(action:Int,code:Int,meta:Int=0,repeat:Int=0)=KeyEvent(100,100,action,code,repeat,meta)

    @Test fun altSpaceTogglesOnceAndConsumesReleaseAndRepeat() {
        assertEquals(true to true,gesture.onKeyEvent(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SPACE,KeyEvent.META_ALT_ON)))
        assertEquals(true to false,gesture.onKeyEvent(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SPACE,KeyEvent.META_ALT_ON,1)))
        assertEquals(true to false,gesture.onKeyEvent(key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_SPACE,KeyEvent.META_ALT_ON)))
        assertEquals(false to false,gesture.onKeyEvent(key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_SPACE)))
    }

    @Test fun modifiedChordIsNotClaimed() {
        for(meta in listOf(KeyEvent.META_CTRL_ON,KeyEvent.META_SHIFT_ON,KeyEvent.META_META_ON)) {
            assertEquals(false to false,gesture.onKeyEvent(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SPACE,KeyEvent.META_ALT_ON or meta)))
        }
        assertEquals(false to false,gesture.onKeyEvent(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SPACE)))
    }
}
