package nl.tader.suite

import android.os.SystemClock
import android.view.KeyEvent

/** Production reads two clean Alt-left taps within 400 ms as a double tap (System swap) instead of two dock toggles.
 *  The checks send keys back to back, so every helper calls [gap] first: an Alt-left tap waits until >400 ms
 *  have passed since the previous one. The production behaviour is unchanged. */
object AltPacing {
 const val GAP_MS=450L
 private var lastAlt=-1L
 @Synchronized fun gap(code:Int){
  if(code!=KeyEvent.KEYCODE_ALT_LEFT)return
  if(lastAlt>=0){val wait=lastAlt+GAP_MS-SystemClock.uptimeMillis();if(wait>0)SystemClock.sleep(wait)}
  lastAlt=SystemClock.uptimeMillis()
 }
}
