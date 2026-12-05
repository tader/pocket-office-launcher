package nl.tader.suite

import android.view.MotionEvent
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class GlobalDrawerTileTest {
 @Test fun firstTapClicksAndCancelledOrDraggedTapDoesNot(){
  val tile=GlobalDrawerTile(RuntimeEnvironment.getApplication()).apply{isFocusable=true;isFocusableInTouchMode=true;layout(0,0,100,100)}
  var clicks=0;tile.setOnClickListener{clicks++}
  fun event(action:Int,x:Float=50f,y:Float=50f){val e=MotionEvent.obtain(0,0,action,x,y,0);tile.onTouchEvent(e);e.recycle()}
  event(MotionEvent.ACTION_DOWN);event(MotionEvent.ACTION_UP);assertEquals(1,clicks)
  event(MotionEvent.ACTION_DOWN);event(MotionEvent.ACTION_CANCEL);assertEquals(1,clicks)
  event(MotionEvent.ACTION_DOWN);event(MotionEvent.ACTION_MOVE,150f);event(MotionEvent.ACTION_UP,150f);assertEquals(1,clicks)
 }
}
