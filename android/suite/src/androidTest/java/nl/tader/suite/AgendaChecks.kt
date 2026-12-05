package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import nl.tader.bridge.Native
import org.json.*
import java.io.File

/** Real touch/key events and SQLite verification. Removes only its own unique test entry. */
object AgendaChecks {
 fun run(i:Instrumentation,a:Activity){
  fun key(code:Int,meta:Int=0){AltPacing.gap(code);val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,0,code,0,meta));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),1,code,0,meta));i.waitForIdleSync()}
  fun views(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList())
  fun nodes(n:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> = if(n==null)emptyList()else listOf(n)+(0 until n.childCount).flatMap{nodes(n.getChild(it))}
  fun node(label:String)=nodes(i.uiAutomation.rootInActiveWindow).firstOrNull{it.contentDescription?.toString()==label}
  fun await(what:String,predicate:()->Boolean){val until=SystemClock.uptimeMillis()+5000;while(!predicate()){check(SystemClock.uptimeMillis()<until){what};SystemClock.sleep(60);i.waitForIdleSync()}}
  fun set(label:String,value:String){val n=node(label)?:error("Missing $label");check(n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)}));i.waitForIdleSync()}
  fun shot(name:String){i.waitForIdleSync();SystemClock.sleep(300);val bitmap=i.uiAutomation.takeScreenshot()?:error("Screenshot");File(i.targetContext.filesDir,"qa-$name.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
  fun tapApp(name:String){key(KeyEvent.KEYCODE_ALT_LEFT);val location=IntArray(2);var x=0f;var y=0f;i.runOnMainSync{val tile=views(a.window.decorView).first{it.contentDescription==name};tile.getLocationOnScreen(location);x=location[0]+tile.width/2f;y=location[1]+tile.height/3f};val now=SystemClock.uptimeMillis();i.sendPointerSync(MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,x,y,0));i.sendPointerSync(MotionEvent.obtain(now,now+40,MotionEvent.ACTION_UP,x,y,0));i.waitForIdleSync();i.runOnMainSync{check(a.title==name){"Single tap did not open $name"}}}
  fun request(r:JSONObject):Any {r.put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath);val out=JSONObject(String(Native.request(r.toString().toByteArray(Charsets.UTF_8)),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun agenda():JSONObject? {val docs=request(JSONObject().put("op","list")) as JSONArray;return (0 until docs.length()).map{docs.getJSONObject(it)}.firstOrNull{it.optString("kind")=="agenda"}}
  val title="Test-inline-${System.currentTimeMillis()}"
  fun saved():JSONObject? {val body=agenda()?.getJSONArray("body")?:return null;return (0 until body.length()).map{body.getJSONObject(it)}.firstOrNull{it.optString("title")==title}}
  try{
   tapApp("Word");tapApp("Agenda")
   // Return to the insertion cursor today, independent of pre-existing appointments.
   i.runOnMainSync{views(a.window.decorView).filterIsInstance<android.widget.Button>().first{it.text.toString().substringBefore(" (")=="Vandaag"}.performClick()}
   i.waitForIdleSync();shot("agenda-cursor")
   key(KeyEvent.KEYCODE_DPAD_RIGHT);key(KeyEvent.KEYCODE_DPAD_LEFT)
   key(KeyEvent.KEYCODE_TAB) // select the time marker instead of the all-day bullet
   key(KeyEvent.KEYCODE_T,KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
   i.sendStringSync(title.drop(1));i.waitForIdleSync()
   await("First or subsequent keystroke lost"){node("Afspraaktekst")?.text?.toString()==title}
   set("Begintijd","10:30");set("Duur","01:30")
   await("End time not recalculated"){node("Eindtijd")?.text?.toString()=="12:00"}
   set("Eindtijd","12:30")
   await("Duration not recalculated"){node("Duur")?.text?.toString()=="02:00"}
   shot("agenda-create")
   key(KeyEvent.KEYCODE_ENTER)
   await("Entry not saved"){saved()?.optString("time")=="10:30"&&saved()?.optInt("duration")==120}
   shot("agenda-selection")
   key(KeyEvent.KEYCODE_SPACE)
   await("Entry not crossed out"){saved()?.optBoolean("done")==true}
   shot("agenda-crossed")
   key(KeyEvent.KEYCODE_ENTER)
   await("Edit popup not opened"){node("Afspraaktekst")?.text?.toString()==title}
   key(KeyEvent.KEYCODE_ESCAPE)
   key(KeyEvent.KEYCODE_PAGE_DOWN);key(KeyEvent.KEYCODE_PAGE_UP)
   key(KeyEvent.KEYCODE_A);key(KeyEvent.KEYCODE_ESCAPE) // typing creates; Escape cancels
   check(saved()?.optString("title")==title)
   // Week navigation intentionally resets the insertion cursor; select our fixture again.
   var fixtureSelected=false
   // Read the live selection (agentContext), not contentDescription: that is only refreshed in onDraw, so it can lag one key
   // behind and stop the loop on the entry above the fixture (here an all-day/external entry, which Delete does not remove).
   val fixtureId=saved()?.optString("id").orEmpty();check(fixtureId.isNotEmpty()){"Fixture has no id"}
   fun selectedId():String{var id="";i.runOnMainSync{id=views(a.window.decorView).filterIsInstance<nl.tader.toolkit.AgentContextProvider>().firstOrNull()?.agentContext()?.optJSONObject("refs")?.optString("entryId").orEmpty()};return id}
   repeat(100){if(!fixtureSelected){key(KeyEvent.KEYCODE_DPAD_UP);fixtureSelected=selectedId()==fixtureId}}
   check(fixtureSelected){"Could not select deletion fixture"}
   key(KeyEvent.KEYCODE_FORWARD_DEL);key(KeyEvent.KEYCODE_ESCAPE);await("Focus after delete cancel"){a.hasWindowFocus()};check(saved()!=null)
   key(KeyEvent.KEYCODE_FORWARD_DEL);key(KeyEvent.KEYCODE_ENTER,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);await("Agenda delete did not persist"){saved()==null}
  } finally {
   // Read the latest body and remove only this run's event; preserve every other entry.
   agenda()?.let{doc->val old=doc.getJSONArray("body");val clean=JSONArray();for(n in 0 until old.length()){val e=old.getJSONObject(n);if(e.optString("title")!=title)clean.put(e)};request(JSONObject().put("op","save").put("id",doc.getLong("id")).put("kind","agenda").put("title",doc.getString("title")).put("body",clean))}
  }
 }
}
