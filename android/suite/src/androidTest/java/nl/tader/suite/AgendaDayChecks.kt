package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import nl.tader.toolkit.*
import nl.tader.agenda.AgendaApp
import nl.tader.bridge.Native
import org.json.*
import java.io.File
import java.time.LocalDate

/** Fixture entries only, with sync suspended by the runner. Keeps all user appointments. */
object AgendaDayChecks {
 fun run(i:Instrumentation,a:Activity){
  fun <T> ui(action:()->T):T{var result:T?=null;i.runOnMainSync{result=action()};@Suppress("UNCHECKED_CAST") return result as T}
  fun views(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList())
  fun key(code:Int,meta:Int=0){AltPacing.gap(code);val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,0,code,0,meta));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),1,code,0,meta));i.waitForIdleSync();SystemClock.sleep(40);i.waitForIdleSync()}
  val ctrl=KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
  fun nodes(n:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> = if(n==null)emptyList()else listOf(n)+(0 until n.childCount).flatMap{nodes(n.getChild(it))}
  fun node(label:String)=nodes(i.uiAutomation.rootInActiveWindow).firstOrNull{it.contentDescription?.toString()==label}
  fun await(what:String,predicate:()->Boolean){val until=SystemClock.uptimeMillis()+8000;while(!predicate()){check(SystemClock.uptimeMillis()<until){what};SystemClock.sleep(60);i.waitForIdleSync()}}
  fun request(op:String,build:JSONObject.()->Unit={}):Any{val r=JSONObject().put("op",op).put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath).apply(build);val out=JSONObject(String(Native.request(r.toString().toByteArray()),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun agenda():JSONObject{val docs=request("list")as JSONArray;return (0 until docs.length()).map{docs.getJSONObject(it)}.first{it.optString("kind")=="agenda"}}
  val doc=agenda();val documentId=doc.getLong("id");val prefix="DayQA-${System.currentTimeMillis()}-";val date=LocalDate.of(2031,4,7)
  fun add(name:String,time:String?=null,duration:Int=60){val e=JSONObject().put("title",prefix+name).put("date",date.toString()).put("task",false).put("done",false);if(time!=null)e.put("time",time).put("duration",duration);request("agenda_put"){put("documentId",documentId);put("entry",e)}}
  fun saved(name:String):JSONObject?{val body=agenda().getJSONArray("body");return (0 until body.length()).map{body.getJSONObject(it)}.firstOrNull{it.optString("title")==prefix+name}}
  val calendarPrefs=i.targetContext.getSharedPreferences("agenda-calendars",0);val originalCalendars=calendarPrefs.all.toMap();calendarPrefs.edit().putString("selected","all").commit()
  val prefs=i.targetContext.getSharedPreferences("agenda-view",0);val original=prefs.all.toMap();val zoomPrefs=i.targetContext.getSharedPreferences("content-zoom",0);val zoom=zoomPrefs.getFloat("Agenda",1f)
  lateinit var book:View
  fun state()=ui{(book as FeedbackContextProvider).feedbackContext()}
  fun invoke(name:String,type:Class<*>?=null,value:Any?=null){ui{val method=if(type==null)book.javaClass.getDeclaredMethod(name)else book.javaClass.getDeclaredMethod(name,type);method.isAccessible=true;if(type==null)method.invoke(book)else method.invoke(book,value)};i.waitForIdleSync()}
  fun shot(name:String){i.waitForIdleSync();SystemClock.sleep(200);val bitmap=i.uiAutomation.takeScreenshot()?:error("Screenshot");File(i.targetContext.filesDir,"qa-$name.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
  fun text(label:String,value:String){check(node(label)?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)})==true);i.waitForIdleSync()}
  try{
   add("Papadag");add("Ontbijt","08:00");add("Middag","11:30");add("Training","17:15",90)
   zoomPrefs.edit().putFloat("Agenda",1f).commit()
   ui{(a as EpocActivity).open(AgendaApp());book=views(a.window.decorView).first{it is FeedbackContextProvider&&(it as FeedbackContextProvider).feedbackContext().has("date")}}
   await("Agenda load"){ui{book.tag==DocumentSession(documentId)}}
   // Exercise Android 8.1's actual timezone runtime, without storing appointments.
   val times=book.javaClass.getDeclaredMethod("calendarTimes",LocalDate::class.java,String::class.java,Int::class.javaPrimitiveType,String::class.java,Int::class.javaPrimitiveType,JSONObject::class.java).apply{isAccessible=true}
   var gap=false;try{times.invoke(book,LocalDate.of(2026,3,29),"02:30",60,"Europe/Amsterdam",0,null)}catch(e:java.lang.reflect.InvocationTargetException){gap=e.cause is IllegalArgumentException};check(gap){"DST gap was accepted"}
   val first=times.invoke(book,LocalDate.of(2026,10,25),"02:30",60,"Europe/Amsterdam",0,null)as Pair<*,*>;val second=times.invoke(book,LocalDate.of(2026,10,25),"02:30",60,"Europe/Amsterdam",1,null)as Pair<*,*>
   val earlier=java.time.Instant.parse((first.first as JSONObject).getString("dateTime"));val later=java.time.Instant.parse((second.first as JSONObject).getString("dateTime"));check(java.time.Duration.between(earlier,later).toMinutes()==60L){"Repeated hour did not preserve offset choice"}
   SystemClock.sleep(250);i.waitForIdleSync();invoke("go",LocalDate::class.java,date)
   key(KeyEvent.KEYCODE_1,ctrl);check(state().getString("view")=="day")
   invoke("changeTime",Int::class.javaPrimitiveType,420);await("Day draw"){ui{book.contentDescription.toString().contains("16:00")}};shot("agenda-day")
   // PgUp/PgDn advance days in day mode, and weeks in week mode.
   key(KeyEvent.KEYCODE_PAGE_DOWN);check(state().getString("date")==date.plusDays(1).toString());key(KeyEvent.KEYCODE_PAGE_UP)
   key(KeyEvent.KEYCODE_2,ctrl);key(KeyEvent.KEYCODE_PAGE_DOWN);check(state().getString("date")==date.plusWeeks(1).toString());key(KeyEvent.KEYCODE_PAGE_UP);key(KeyEvent.KEYCODE_1,ctrl)
   // Touch the empty 10:00 hour; inspect the same cursor used by the keyboard.
   val location=IntArray(2);var x=0f;var y=0f
   ui{book.getLocationOnScreen(location);x=location[0]+book.width*.23f;y=location[1]+book.height/9f*5.4f}
   val now=SystemClock.uptimeMillis();i.sendPointerSync(MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,x,y,0));i.sendPointerSync(MotionEvent.obtain(now,now+40,MotionEvent.ACTION_UP,x,y,0));i.waitForIdleSync()
   check(state().getBoolean("timed")&&state().getInt("minute")==600){state().toString()}
   key(KeyEvent.KEYCODE_DPAD_DOWN);check(state().getInt("minute")==630)
   // First character opens the popup and is retained; time comes from the cursor.
   key(KeyEvent.KEYCODE_D);i.sendStringSync((prefix+"Created").drop(1));await("Typing seed lost"){node("Afspraaktekst")?.text?.toString()=="d"+(prefix+"Created").drop(1)}
   text("Afspraaktekst",prefix+"Created");check(node("Begintijd")?.text?.toString()=="10:30");key(KeyEvent.KEYCODE_ENTER,ctrl)
   await("New day item not saved"){saved("Created")?.optString("time")=="10:30"};await("Selected saved entry"){ui{book.contentDescription.toString().contains(prefix+"Created")}}
   key(KeyEvent.KEYCODE_SPACE);await("Day strike"){saved("Created")?.optBoolean("done")==true};key(KeyEvent.KEYCODE_ENTER);await("Day edit"){node("Afspraaktekst")!=null};key(KeyEvent.KEYCODE_ESCAPE)
   invoke("go",LocalDate::class.java,date);if(state().getBoolean("timed"))key(KeyEvent.KEYCODE_TAB)
   key(KeyEvent.KEYCODE_A);text("Afspraaktekst",prefix+"AllDay");key(KeyEvent.KEYCODE_ENTER,ctrl);await("All day save"){saved("AllDay")?.optString("time")==""}
   // Outside the default range: midnight and 23:30 remain reachable.
   invoke("go",LocalDate::class.java,date);invoke("changeTime",Int::class.javaPrimitiveType,-1440);await("Early time hidden"){state().getInt("firstHour")==0};check(state().getInt("minute")==0)
   invoke("changeTime",Int::class.javaPrimitiveType,1410);await("Late time hidden"){state().getInt("firstHour")==7};check(state().getInt("minute")==1410);shot("agenda-day-late")
   // Expand a busy hour, and select every fixture through the normal key path.
   repeat(10){add("Busy$it","17:${(it*5).toString().padStart(2,'0')}")}
   ui{(book as SyncRefreshProvider).refreshFromSync()};await("Busy fixtures loaded"){ui{val f=book.javaClass.getDeclaredField("entries").apply{isAccessible=true};(f.get(book)as JSONArray).toString().contains(prefix+"Busy9")}};invoke("go",LocalDate::class.java,date);invoke("changeTime",Int::class.javaPrimitiveType,-1440);invoke("changeTime",Int::class.javaPrimitiveType,17*60);check(state().getInt("minute")==1020){"Busy start: ${state()}"}
   key(KeyEvent.KEYCODE_DPAD_UP);val seen=mutableSetOf<String>();ui{book.contentDescription.toString()}.takeIf{it.contains(prefix+"Busy")}?.let{seen.add(it.substringAfter(prefix+"Busy"))};repeat(18){key(KeyEvent.KEYCODE_DPAD_DOWN);val description=ui{book.contentDescription.toString()};if(description.contains(prefix+"Busy"))seen.add(description.substringAfter(prefix+"Busy"))}
   check(seen.size==10){"Busy appointments inaccessible: $seen; state=${state()}; description=${ui{book.contentDescription}}"};shot("agenda-day-overflow")
   key(KeyEvent.KEYCODE_T,ctrl);key(KeyEvent.KEYCODE_T,ctrl);key(KeyEvent.KEYCODE_EQUALS,ctrl);key(KeyEvent.KEYCODE_0,ctrl)
   check(state().getString("view")=="day");shot("agenda-day-final")
   // Exercise the actual keyboard-friendly source picker, then restore All.
   fun clickText(label:String){val n=nodes(i.uiAutomation.rootInActiveWindow).firstOrNull{it.text?.toString()==label}?:error("Missing choice: $label");check(n.performAction(AccessibilityNodeInfo.ACTION_CLICK)||n.parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true);i.waitForIdleSync()}
   invoke("selectCalendars");clickText("Kalenders selecteren…");clickText("Lokale agenda");key(KeyEvent.KEYCODE_ENTER,ctrl)
   await("Calendar selection not active"){state().getJSONObject("calendars").getString("activeSet")=="manual"};shot("agenda-filtered")
   key(KeyEvent.KEYCODE_2,ctrl);check(state().getJSONObject("calendars").getString("label")=="Selectie");key(KeyEvent.KEYCODE_1,ctrl)
   invoke("selectCalendars");clickText("Alle");await("All calendars inaccessible"){state().getJSONObject("calendars").getString("activeSet")=="all"}
   // The rail view chooser is keyboard friendly too.
   ui{views(a.window.decorView).filterIsInstance<android.widget.Button>().first{it.contentDescription=="Wissel weergave"}.performClick()};key(KeyEvent.KEYCODE_ESCAPE);check(state().getString("view")=="day")
  }finally{
   val current=agenda();val body=current.getJSONArray("body");for(n in 0 until body.length()){val e=body.getJSONObject(n);if(e.optString("title").startsWith(prefix))request("agenda_delete"){put("documentId",documentId);put("entry",e);put("baseline",e)}}
   val calendarsEdit=calendarPrefs.edit().clear();originalCalendars.forEach{(key,value)->if(value is String)calendarsEdit.putString(key,value)};calendarsEdit.commit()
   val edit=prefs.edit().clear();original["day"]?.let{edit.putBoolean("day",it as Boolean)};edit.commit();zoomPrefs.edit().putFloat("Agenda",zoom).commit()
  }
 }
}
