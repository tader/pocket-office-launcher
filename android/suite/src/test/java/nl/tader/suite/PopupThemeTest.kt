package nl.tader.suite

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import nl.tader.toolkit.UiStyle
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class PopupThemeTest {
 @Test fun themeChangeKeepsDraftAndSelectionWhileUpdatingPopupOwnedViews(){
  val owner=Robolectric.buildActivity(Activity::class.java).setup().get();UiStyle.set(owner,"light")
  val root=LinearLayout(owner).apply{tag="popup-root"};val field=EditText(owner).apply{setText("unsent answer");setSelection(2,8)};val button=Button(owner).apply{text="Send"};val bubble=TextView(owner).apply{tag="popup-message-agent";text="Answer"}
  root.addView(field);root.addView(button);root.addView(bubble);UiStyle.watch(root,"test-popup-theme"){applyPopupTheme(root)}
  try{
   UiStyle.set(owner,"dark");assertEquals("unsent answer",field.text.toString());assertEquals(2,field.selectionStart);assertEquals(8,field.selectionEnd)
   assertEquals(UiStyle.current().ink,field.currentTextColor);assertEquals(UiStyle.current().ink,button.currentTextColor);assertEquals(UiStyle.current().surface,(bubble.background as GradientDrawable).color!!.defaultColor)
   UiStyle.set(owner,"light");assertEquals(UiStyle.current().ink,field.currentTextColor);assertEquals("unsent answer",field.text.toString())
  }finally{UiStyle.set(owner,"light");owner.finish()}
 }
}
