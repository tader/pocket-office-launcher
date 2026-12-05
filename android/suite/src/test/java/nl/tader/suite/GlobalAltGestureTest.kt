package nl.tader.suite

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class GlobalAltGestureTest {
    private val gesture = GlobalAltGesture()

    private fun key(action:Int, code:Int, at:Long, meta:Int=0, canceled:Boolean=false):Boolean? {
        val event=KeyEvent(at,at,action,code,0,meta,0,0,if(canceled)KeyEvent.FLAG_CANCELED else 0,android.view.InputDevice.SOURCE_KEYBOARD)
        return gesture.onKeyEvent(event)
    }

    @Test fun cleanTapAndDoubleTapAreDistinguished() {
        assertNull(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ALT_LEFT,1000))
        assertEquals(false,key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ALT_LEFT,1010))
        assertNull(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ALT_LEFT,1200))
        assertEquals(true,key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ALT_LEFT,1210))
        assertNull(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ALT_LEFT,2000))
        assertEquals(false,key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ALT_LEFT,2010))
    }

    @Test fun chordsModifiersAndCancelledTapsPassThrough() {
        key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ALT_LEFT,1000)
        assertNull(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_A,1005,KeyEvent.META_ALT_ON))
        assertNull(key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_A,1010,KeyEvent.META_ALT_ON))
        assertNull(key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ALT_LEFT,1015))

        assertNull(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ALT_LEFT,2000,KeyEvent.META_SHIFT_ON))
        assertNull(key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ALT_LEFT,2010,KeyEvent.META_SHIFT_ON))

        assertNull(key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ALT_LEFT,3000))
        assertNull(key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ALT_LEFT,3010,canceled=true))
    }
}
