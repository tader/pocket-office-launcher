package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import nl.tader.chat.ChatApp
import nl.tader.chat.ChatStore
import nl.tader.toolkit.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Real chat views and layout, local temporary messages only: no sends/provider writes. */
object ChatTranscriptChecks{
 fun run(i:Instrumentation,a:Activity){
  val store=ChatStore(i.targetContext)
  val id=UUID.randomUUID().toString()
  val prefs=i.targetContext.getSharedPreferences("chat-ui",0)
  val before=prefs.all.toMap()
  val previousTheme=UiStyle.current().id
  fun ui(block:()->Unit){var failure:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){failure=t}};failure?.let{throw it}}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun views()=all(a.window.decorView)
  fun scroll()=views().filterIsInstance<ScrollView>().first{it.contentDescription=="Chat berichten"}
  fun bottom()=scroll().getChildAt(0).height-scroll().height
  fun render(){views().filterIsInstance<LiveRefreshProvider>().first().refreshFromLive("connection")}
  fun await(label:String,condition:()->Boolean){val end=SystemClock.uptimeMillis()+5000;while(true){var ok=false;ui{ok=condition()};if(ok)return;check(SystemClock.uptimeMillis()<end){label};SystemClock.sleep(50)}}
  fun receive(n:Int,own:Boolean=false){store.receive(id,JSONArray().put(JSONObject().put("id","fixture-$n").put("text",if(n==0)"Een lang bericht om de breedte en tekstomloop van de bubbel te controleren. ".repeat(15) else "Bericht $n").put("created",1000+n).put("author","QA Eva").put("isOwn",own)))}
  try{
   ui{check(!LiveUpdates.active){"Fixture requires suspended live sync"}}
   store.put(id,"QA bubbels","Lokaal","human")
   for(n in 0..45)receive(n,n%2==0)
   ui{prefs.edit().putString("tabs",JSONArray(listOf(id)).toString()).putString("active",id).putString("position","top").putBoolean("list",false).commit();(a as EpocActivity).open(ChatApp())}
   await("Opening should show latest messages"){bottom()>0&&kotlin.math.abs(scroll().scrollY-bottom())<=2}
   ui{
    val own=views().first{it.contentDescription=="Uitgaand bericht"}
    val other=views().first{it.contentDescription=="Inkomend bericht"}
    val ownPosition=IntArray(2);val otherPosition=IntArray(2);own.getLocationOnScreen(ownPosition);other.getLocationOnScreen(otherPosition)
    check(ownPosition[0]>otherPosition[0]){"Own/incoming bubbles not aligned to opposite sides"}
    check(own.width<=scroll().width*.81){"Long bubble exceeds width bound"}
    val input=views().filterIsInstance<EditText>().first{it.contentDescription=="Chat invoer"};input.setText("Concept");input.setSelection(3)
   }
   receive(46)
   ui{render();render()}
   await("New message should follow after layout and consecutive renders"){views().filterIsInstance<TextView>().any{it.text.toString()=="Bericht 46"}&&kotlin.math.abs(scroll().scrollY-bottom())<=2}
   ui{val input=views().filterIsInstance<EditText>().first{it.contentDescription=="Chat invoer"};check(input.hasFocus()&&input.selectionStart==3){"Following moved composer focus/cursor"};scroll().scrollTo(0,0)}
   receive(47)
   ui{render();render()}
   await("Reading old messages must preserve position"){views().filterIsInstance<TextView>().any{it.text.toString()=="Bericht 47"}&&scroll().scrollY==0}
   ui{val shell=views().filterIsInstance<EpocShell>().first();shell.toggleRight()};i.waitForIdleSync()
   ui{check(scroll().scrollY==0){"Resizing jumped away from reading position"};views().filterIsInstance<EpocShell>().first().toggleRight();scroll().scrollTo(0,bottom())}
   receive(48,true);ui{render()}
   await("Scrolling back down should resume following"){kotlin.math.abs(scroll().scrollY-bottom())<=2}
   ui{views().filterIsInstance<EpocShell>().first().toggleRight()};i.waitForIdleSync()
   await("At-bottom position lost on resize"){kotlin.math.abs(scroll().scrollY-bottom())<=2}
   ui{views().filterIsInstance<EpocShell>().first().toggleRight()};i.waitForIdleSync()
   // Reopening preserves the explicit backreading position, rather than jumping to latest.
   ui{scroll().scrollTo(0,0);(a as EpocActivity).activate("System");a.open(ChatApp())};i.waitForIdleSync()
   ui{check(scroll().scrollY==0){"Reopening lost reading position"};scroll().scrollTo(0,bottom())}
   receive(49,true)
   store.receive(id,JSONArray().put(JSONObject().put("id","fixture-49").put("text","Bericht 49 :man-shrugging: :robot_face: :rocket: :stopwatch: :clipboard: 👍🏽 :thumbsup::skin-tone-2: :check:").put("created",1049).put("author","QA Eva").put("isOwn",true).put("reactions",JSONArray().put(JSONObject().put("emoji","👍🏽").put("count",2).put("me",true).put("users",JSONArray().put(JSONObject().put("id","fixture-person").put("displayName","QA Eva"))).put("usersComplete",false)).put(JSONObject().put("emoji",":mendingheart:").put("count",JSONObject.NULL).put("me",JSONObject.NULL)))))
   ui{render()};await("Final message reactions not visible"){kotlin.math.abs(scroll().scrollY-bottom())<=2&&views().filterIsInstance<TextView>().any{it.text.toString().contains("👍 2 ✓")}}
   await("Shortcodes and skin tones should render in the message and reaction"){views().filterIsInstance<TextView>().any{it.text.toString().contains("🤷‍♂️ 🤖 🚀 ⏱️ 📋 👍 👍 ✅")}&&views().filterIsInstance<TextView>().any{it.text.toString().contains("❤️‍🩹")}}
   ui{scroll().scrollTo(0,bottom())};i.waitForIdleSync();SystemClock.sleep(250)
   await("Reaction should be visible on screen"){val label=views().filterIsInstance<TextView>().first{it.text.toString().contains("👍 2 ✓")};val rect=android.graphics.Rect();kotlin.math.abs(scroll().scrollY-bottom())<=2&&label.getGlobalVisibleRect(rect)&&rect.height()>0}
   ui{
    val label=views().filterIsInstance<TextView>().first{it.text.toString().contains("👍 2 ✓")}
    val holder=label.parent as ViewGroup;val bubble=holder.getChildAt(0)
    val pillPosition=IntArray(2);val bubblePosition=IntArray(2);label.getLocationOnScreen(pillPosition);bubble.getLocationOnScreen(bubblePosition)
    val edge=bubblePosition[1]+bubble.height
    check(pillPosition[1]<edge&&pillPosition[1]+label.height>edge){"Reaction pill should overlap the bubble edge"}
   }
   val image=i.uiAutomation.takeScreenshot()!!;File(i.targetContext.filesDir,"qa-chat-bubbles.png").outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
   ui{UiStyle.set(a,"dark")};i.waitForIdleSync();SystemClock.sleep(250)
   await("Reactions should remain visible in dark mode"){val label=views().filterIsInstance<TextView>().first{it.text.toString().contains("👍 2 ✓")};val rect=android.graphics.Rect();label.getGlobalVisibleRect(rect)&&rect.height()>0}
   val dark=i.uiAutomation.takeScreenshot()!!;File(i.targetContext.filesDir,"qa-chat-reactions-dark.png").outputStream().use{dark.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};dark.recycle()
   ui{check(views().first{it.contentDescription=="Reacties bekijken"}.performClick())}
   i.waitForIdleSync()
   val details=i.uiAutomation.rootInActiveWindow
   check(details.findAccessibilityNodeInfosByText("QA Eva").any{it.text?.contains("👍 · 2")==true&&it.text?.contains("Niet alle namen zijn beschikbaar")==true}){"Reaction details should show known names, counts and incomplete coverage"}
   i.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
  }finally{
   ui{UiStyle.set(a,previousTheme);(a as EpocActivity).activate("System")}
   store.remove(id);store.close()
   val edit=prefs.edit().clear();before.forEach{(k,v)->when(v){is String->edit.putString(k,v);is Int->edit.putInt(k,v);is Boolean->edit.putBoolean(k,v);is Long->edit.putLong(k,v);is Float->edit.putFloat(k,v)}};edit.commit()
  }
 }
}
