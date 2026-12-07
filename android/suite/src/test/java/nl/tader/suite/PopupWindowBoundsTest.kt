package nl.tader.suite

import org.junit.Test
import org.junit.Assert.*

class PopupWindowBoundsTest {
 @Test fun softwareKeyboardCannotCoverComposer(){for(screen in listOf(300,480,720))for(ime in listOf(0,100,200)){val top=24;val (y,h)=popupWindowBounds(screen,top,ime,screen*84/100);assertTrue(y>=top);assertTrue(y+h<=screen-ime);assertTrue(h>0)}}
 @Test fun keyboardDismissalRestoresTheOriginalHeight(){val original=popupWindowBounds(720,24,24,604);val keyboard=popupWindowBounds(720,24,320,604);assertEquals(604,original.second);assertEquals(376,keyboard.second);assertEquals(original,popupWindowBounds(720,24,24,604))}

 @Test fun displayImeInsetClampsAWindowWithNoLocalImeInset() {
  val top = 24
  val (y, height) = contextPopupPlacement(720, top, 320, 24, 696, 474)
  assertEquals(400, top + y + height)
  assertEquals(474, contextPopupPlacement(720, top, 24, 24, 696, 474).second)
 }

 @Test fun visibleDisplayFrameFallbackClampsUntilKeyboardCloses() {
  val top = 24
  val open = contextPopupPlacement(720, top, 24, 24, 400, 474)
  assertEquals(400, top + open.first + open.second)
  val closed = contextPopupPlacement(720, top, 24, 24, 696, 474)
  assertEquals(474, closed.second)
  assertEquals(closed, contextPopupPlacement(720, top, 24, 0, 0, 474))
 }
}
