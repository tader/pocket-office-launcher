package nl.tader.suite

import android.app.*
import android.content.*
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import nl.tader.agenda.AgendaApp
import nl.tader.bridge.*
import nl.tader.network.OfficeTransport
import nl.tader.toolkit.*
import org.json.*
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Separate DB/prefs and a fixture server only; never changes the production account. */
object CalendarNetworkChecks {
 fun run(i:Instrumentation,a:Activity,url:String,token:String,source:String){
  val prefix="calendar-test-${System.currentTimeMillis()}-";val database=prefix+"sqlite";val file=File(i.targetContext.filesDir,database)
  val context=object:ContextWrapper(i.targetContext){override fun getSharedPreferences(name:String,mode:Int)=baseContext.getSharedPreferences(prefix+name,mode)}
  val transport=OfficeTransport(context);transport.configure(url,token);val clientId=UUID.randomUUID().toString();var heartbeat=0L
  fun <T> ui(block:()->T):T{var result:T?=null;var error:Throwable?=null;i.runOnMainSync{try{result=block()}catch(e:Throwable){error=e}};error?.let{throw it};@Suppress("UNCHECKED_CAST") return result as T}
  fun request(path:String,body:JSONObject?=null):JSONObject{val done=CountDownLatch(1);var result:JSONObject?=null;var error="";ui{transport.request(path,body,{result=it;done.countDown()},{error=it;done.countDown()})};check(done.await(40,TimeUnit.SECONDS)){"Fixture HTTP timeout"};check(error.isEmpty()){error};return result!!}
  fun call(op:String,extra:JSONObject=JSONObject()):Any{extra.put("op",op).put("db",file.absolutePath);val result=JSONObject(String(Native.request(extra.toString().toByteArray(Charsets.UTF_8)),Charsets.UTF_8));check(result.optBoolean("ok")){result.optString("error")};return result.get("value")}
  fun view()=call("office_calendar_view")as JSONObject
  fun items()=view().getJSONArray("entries").let{array->(0 until array.length()).map{array.getJSONObject(it)}}
  fun commands()=view().getJSONArray("commands").let{array->(0 until array.length()).map{array.getJSONObject(it)}}
  fun sync(){if(SystemClock.uptimeMillis()-heartbeat>20000){request("/v1/live/activity",JSONObject().put("clientId",clientId).put("active",true));heartbeat=SystemClock.uptimeMillis()};repeat(100){val prepared=call("office_prepare",JSONObject().put("peer",url))as JSONObject;prepared.put("kinds",JSONArray(listOf("word","sheet","agenda-item","agenda-mark","calendar-source","calendar-command","folder","shortcut")));val result=call("office_apply",JSONObject().put("response",request("/v1/sync",prepared)))as JSONObject;if(!result.optBoolean("again"))return};error("Fixture sync did not settle")}
  fun waitFor(what:String,test:()->Boolean){val until=SystemClock.uptimeMillis()+12000;while(!test()){check(SystemClock.uptimeMillis()<until){what};SystemClock.sleep(60);i.waitForIdleSync()}}
  fun settled(id:String,state:String):JSONObject{val until=SystemClock.uptimeMillis()+25000;while(true){sync();val cmd=commands().first{it.getString("id")==id}.getJSONObject("payload");if(cmd.optString("status")==state)return cmd;check(SystemClock.uptimeMillis()<until){"Calendar command did not reach $state: $cmd"};SystemClock.sleep(100)}}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun nodes(n:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> = if(n==null)emptyList()else listOf(n)+(0 until n.childCount).flatMap{nodes(n.getChild(it))}
  fun node(label:String)=nodes(i.uiAutomation.rootInActiveWindow).firstOrNull{it.contentDescription?.toString()==label}
  fun text(label:String,value:String){waitFor("Missing field: $label"){node(label)!=null};check(node(label)!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)}))}
  fun key(code:Int,meta:Int=0){AltPacing.gap(code);val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,0,code,0,meta));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),1,code,0,meta));i.waitForIdleSync()}
  val ctrl=KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
  fun shot(name:String){val bitmap=i.uiAutomation.takeScreenshot()?:error("Screenshot");File(i.targetContext.filesDir,"qa-calendar-$name.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
  lateinit var book:View
  fun invoke(name:String){ui{book.javaClass.getDeclaredMethod(name).apply{isAccessible=true}.invoke(book)};i.waitForIdleSync()}
  fun refresh(){val expected=view().getJSONArray("commands").toString();ui{(book as SyncRefreshProvider).refreshFromSync()};waitFor("Book did not render latest commands"){ui{(book.javaClass.getDeclaredField("calendarCommands").apply{isAccessible=true}.get(book)as JSONArray).toString()==expected}};i.waitForIdleSync()}
  fun select(id:String){refresh();waitFor("Book not ready"){ui{book.javaClass.getDeclaredField("entries").apply{isAccessible=true}.get(book)as JSONArray}.let{array->(0 until array.length()).any{array.getJSONObject(it).optString("id")==id}}};ui{val array=book.javaClass.getDeclaredField("entries").apply{isAccessible=true}.get(book)as JSONArray;val index=(0 until array.length()).first{array.getJSONObject(it).optString("id")==id};book.javaClass.getDeclaredField("selectedEntry").apply{isAccessible=true}.set(book,index);book.invalidate()}}
  val changed=Engine.changed
  try{
   check(request("/v1/capabilities").optInt("calendarWriteProtocol")==1);call("office_calendar_capabilities",JSONObject().put("enabled",true));sync()
   ui{Engine.changed={};(a as EpocActivity).open(AgendaApp(database));book=all(a.window.decorView).first{it is FeedbackContextProvider&&(it as FeedbackContextProvider).feedbackContext().has("date")}}
   waitFor("Agenda fixture not loaded"){ui{book.javaClass.getDeclaredField("loaded").apply{isAccessible=true}.getBoolean(book)}}
   ui{book.javaClass.getDeclaredMethod("go",LocalDate::class.java).apply{isAccessible=true}.invoke(book,LocalDate.now());book.javaClass.getDeclaredMethod("changeTime",Int::class.javaPrimitiveType).apply{isAccessible=true}.invoke(book,0)}
   key(KeyEvent.KEYCODE_N,ctrl);waitFor("No calendar picker"){node("Kalender")!=null}
   check(node("Kalender")!!.performAction(AccessibilityNodeInfo.ACTION_CLICK));waitFor("Calendar option missing"){nodes(i.uiAutomation.rootInActiveWindow).any{it.text?.toString()=="Fixture calendar"}};check(nodes(i.uiAutomation.rootInActiveWindow).first{it.text?.toString()=="Fixture calendar"}.performAction(AccessibilityNodeInfo.ACTION_CLICK))
   text("Afspraaktekst","Gemini Calendar QA");text("Begintijd","09:00");text("Duur","01:00");shot("create");key(KeyEvent.KEYCODE_ENTER,ctrl)
   waitFor("Local intent was not queued"){commands().any{it.getJSONObject("payload").optJSONObject("event")?.optString("title")=="Gemini Calendar QA"}}
   val create=commands().first{it.getJSONObject("payload").optJSONObject("event")?.optString("title")=="Gemini Calendar QA"}.getString("id")
   check(items().any{it.optString("calendarCommand")==create});val original=call("get",JSONObject().put("id",view().getLong("documentId")))as JSONObject;check(original.getJSONArray("body").let{array->(0 until array.length()).none{array.getJSONObject(it).optString("title")=="Gemini Calendar QA"}})
   val created=settled(create,"confirmed");refresh();val entry=items().first{it.optJSONObject("external")?.optString("eventId")==created.getJSONObject("outcome").getString("resourceId")};select(entry.getString("id"));invoke("crossOut");sync();check(items().first{it.getString("id")==entry.getString("id")}.optBoolean("done"))
   select(entry.getString("id"));invoke("editSelected");text("Afspraaktekst","Gemini Calendar edited");key(KeyEvent.KEYCODE_ENTER,ctrl)
   waitFor("Update intent missing"){commands().any{it.getJSONObject("payload").optJSONObject("changes")?.optString("title")=="Gemini Calendar edited"}}
   val update=commands().first{it.getJSONObject("payload").optJSONObject("changes")?.optString("title")=="Gemini Calendar edited"};check(update.getJSONObject("payload").getJSONObject("changes").length()==1);settled(update.getString("id"),"confirmed")
   val conflictId=UUID.randomUUID().toString();call("office_calendar_submit",JSONObject().put("id",conflictId).put("payload",JSONObject().put("sourceId",source).put("action","update").put("target",entry.getString("id")).put("version","stale").put("changes",JSONObject().put("title","Gemini reviewed conflict"))))
   settled(conflictId,"conflict");refresh();select(entry.getString("id"));invoke("editSelected");waitFor("Conflict action missing"){nodes(i.uiAutomation.rootInActiveWindow).any{it.text?.toString()?.startsWith("Opnieuw bewerken",ignoreCase=true)==true}};shot("conflict");key(KeyEvent.KEYCODE_ENTER,ctrl);waitFor("Review form missing"){node("Afspraaktekst")?.text?.toString()=="Gemini reviewed conflict"};key(KeyEvent.KEYCODE_ENTER,ctrl)
   waitFor("Reviewed intent missing"){commands().any{it.getString("id")!=conflictId&&it.getJSONObject("payload").optJSONObject("changes")?.optString("title")=="Gemini reviewed conflict"}}
   val reviewed=commands().first{it.getString("id")!=conflictId&&it.getJSONObject("payload").optJSONObject("changes")?.optString("title")=="Gemini reviewed conflict"};check(reviewed.getJSONObject("payload").getString("version")=="v2");check(reviewed.getJSONObject("payload").getString("resolves")==conflictId);settled(reviewed.getString("id"),"confirmed");check(items().first{it.getString("id")==entry.getString("id")}.optBoolean("done"))
   select(entry.getString("id"));val before=commands().size;invoke("removeSelected");key(KeyEvent.KEYCODE_ESCAPE);check(commands().size==before);invoke("removeSelected");key(KeyEvent.KEYCODE_ENTER,ctrl);waitFor("Delete intent missing"){commands().any{it.getJSONObject("payload").optString("target")==entry.getString("id")&&it.getJSONObject("payload").optString("action")=="delete"}};val delete=commands().first{it.getJSONObject("payload").optString("target")==entry.getString("id")&&it.getJSONObject("payload").optString("action")=="delete"};settled(delete.getString("id"),"confirmed");check(items().none{it.getString("id")==entry.getString("id")});refresh();shot("confirmed")
   check((call("office_prepare",JSONObject().put("peer",url))as JSONObject).getJSONArray("operations").length()==0)
  }catch(t:Throwable){shot("failure");throw t}finally{try{request("/v1/live/activity",JSONObject().put("clientId",clientId).put("active",false))}finally{ui{Engine.changed=changed;(a as EpocActivity).open(AgendaApp());a.activate("System")};for(suffix in listOf("","-wal","-shm"))File(file.path+suffix).delete();context.getSharedPreferences("chat-server",0).edit().clear().commit()}}
 }
}
