package nl.tader.suite

import org.junit.Test
import org.junit.Assert.*

class PopupWindowBoundsTest {
 @Test fun softwareKeyboardCannotCoverComposer(){for(screen in listOf(300,480,720))for(ime in listOf(0,100,200)){val top=24;val (y,h)=popupWindowBounds(screen,top,ime,screen*84/100);assertTrue(y>=top);assertTrue(y+h<=screen-ime);assertTrue(h>0)}}
 @Test fun keyboardDismissalRestoresTheOriginalHeight(){val original=popupWindowBounds(720,24,24,604);val keyboard=popupWindowBounds(720,24,320,604);assertEquals(604,original.second);assertEquals(376,keyboard.second);assertEquals(original,popupWindowBounds(720,24,24,604))}
}
