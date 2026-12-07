package nl.tader.suite
import nl.tader.chat.ChatApp
import nl.tader.chat.ChatStore
import android.app.*
import android.os.SystemClock
import android.view.*
import android.widget.*
import nl.tader.agent.*
import nl.tader.network.*
import nl.tader.toolkit.*
import org.json.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Only used with the isolated server started by server/tests/device_chat.py. */
object ChatNetworkChecks {
 fun run(i:Instrumentation,a:Activity,url:String,token:String,directoryFixture:Boolean=false){
  require(url.startsWith("http://127.0.0.1:"))
  val prefs=i.targetContext.getSharedPreferences("chat-ui",0);val server=i.targetContext.getSharedPreferences("chat-server",0)
  val syncPrefs=i.targetContext.getSharedPreferences("feedback-sync",0);val beforeSync=syncPrefs.all.toMap();val before=prefs.all.toMap();val beforeServer=server.all.toMap();val store=ChatStore(i.targetContext)
  check(FeedbackStore(i.targetContext).use{it.pending().length()==0}){"Feedback fixture requires an empty outbox"}
  check(store.pending().isEmpty()){"Network fixture requires an empty outbox; no user messages were sent"}
  val ids=mutableListOf<String>();val transport=OfficeTransport(i.targetContext)
  fun ui(block:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it}}
  fun request(path:String,body:JSONObject?=null):JSONObject {val done=CountDownLatch(1);var value:JSONObject?=null;var error:String?=null;transport.request(path,body,{value=it;done.countDown()},{error=it;done.countDown()});check(done.await(40,TimeUnit.SECONDS)){"Fixture request timed out"};check(error==null){error!!};return value!!}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun await(test:()->Boolean){val deadline=SystemClock.uptimeMillis()+45000;while(!test()){if(SystemClock.uptimeMillis()>=deadline){val b=i.uiAutomation.takeScreenshot();if(b!=null){java.io.File(i.targetContext.filesDir,"qa-chat-failure.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()};error("Chat network state timed out")};SystemClock.sleep(100)}}
  fun send(text:String){ui{all(a.window.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Chat invoer"}.apply{setText(text);requestFocus()}};i.waitForIdleSync();SystemClock.sleep(150);i.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER);i.waitForIdleSync()}
  fun restore(p:android.content.SharedPreferences,values:Map<String,*>){val e=p.edit().clear();values.forEach{(k,v)->when(v){is String->e.putString(k,v);is Int->e.putInt(k,v);is Boolean->e.putBoolean(k,v);is Float->e.putFloat(k,v);is Long->e.putLong(k,v)}};e.commit()}
  val liveBefore=Triple(LiveUpdates.active,LiveUpdates.ready,LiveUpdates.authenticationBlocked);val stateBefore=LiveUpdates.state
  try{
   ui{LiveSync.dispose(a as EpocActivity);LiveUpdates.active=true;LiveUpdates.ready=true;LiveUpdates.authenticationBlocked=false;LiveUpdates.state=JSONObject()}
   server.edit().clear().commit();prefs.edit().clear().commit();syncPrefs.edit().remove("cursor:$url").commit();transport.configure(url,token)
   check(server.getString("token","")!=token){"Token was stored in plaintext"}
   transport.configure(url,"")
   check(request("/v1/chat/sources").getJSONArray("sources").length()==1)
   val conv=request("/v1/chat/conversations",JSONObject().put("sourceId","qa-agent").put("target","qa-session"));val id=conv.getString("id");ids+=id
   store.put(id,conv.getString("title"),conv.getString("sourceLabel"),"agent");prefs.edit().putString("tabs",JSONArray(ids).toString()).putString("active",id).commit()
   ui{(a as EpocActivity).open(ChatApp())};i.waitForIdleSync()
   await{store.messages(id).any{it.optString("text")=="Fixture incoming"}}
   if(directoryFixture){
    await{store.conversations().any{it.title=="Directory later page"&&it.sourceId=="qa-agent"}}
    val found=store.conversations().filter{it.sourceId=="qa-agent"};ids.addAll(found.map{it.id}.filter{it !in ids});check(found.any{it.title=="Directory first page"});check(found.any{it.title=="Directory later page"})
   }
   send("fixture accepted")
   await{store.messages(id).any{it.optString("text")=="fixture accepted"&&it.optString("state")=="accepted"}}
   send("fixture uncertain")
   await{store.messages(id).any{it.optString("text")=="fixture uncertain"&&it.optString("state")=="uncertain"}}
   ui{(a as EpocActivity).open(ChatApp())};i.waitForIdleSync();SystemClock.sleep(1000)
   check(FeedbackStore(i.targetContext).use{it.pending().length()==0}){"Feedback fixture requires an empty outbox"}
  check(store.pending().isEmpty()){"Uncertain message was requeued"}

   val feedback=FeedbackStore(i.targetContext);val feedbackId=java.util.UUID.randomUUID().toString();val fixtureIds=mutableListOf(feedbackId)
   try{
    val meta=JSONObject().put("app","Agenda").put("popup","QA event editor")
    feedback.save(feedbackId,"QA feedback roundtrip",meta,"")
    fun syncFeedback(){val done=CountDownLatch(1);ui{FeedbackSync.run(i.targetContext){done.countDown()}};check(done.await(40,TimeUnit.SECONDS)){"Feedback sync timed out"}}
    syncFeedback();check(!feedback.items(true,feedbackId).first().getBoolean("dirty"))
    val remote=request("/v1/sync",JSONObject().put("cursor",0).put("operations",JSONArray())).getJSONArray("changes")
    check((0 until remote.length()).any{val c=remote.getJSONObject(it);c.optString("entityId")==feedbackId&&c.getJSONObject("payload").getJSONObject("context").getString("app")=="Agenda"})
    feedback.delete(feedbackId);syncFeedback();check(feedback.pending().length()==0);syncFeedback();check(feedback.pending().length()==0)
    val beforeCapture=feedback.items(false).map{it.getString("id")}.toSet()
    ui{(a as EpocActivity).commandMenu()};i.waitForIdleSync();SystemClock.sleep(80)
    ui{FeedbackCapture.open(a as EpocActivity);val dialog=PopupRegistry.active().last() as AlertDialog;all(dialog.window!!.decorView).filterIsInstance<EditText>().first().setText("QA capture screenshot\nsecond line")}
    i.waitForIdleSync();SystemClock.sleep(200)
    val preview=i.uiAutomation.takeScreenshot()!!;java.io.File(i.targetContext.filesDir,"qa-feedback-popup.png").outputStream().use{preview.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};preview.recycle()
    ui{val dialog=PopupRegistry.active().last();val now=SystemClock.uptimeMillis();dialog.window!!.callback.dispatchKeyShortcutEvent(KeyEvent(now,now,0,KeyEvent.KEYCODE_ENTER,0,KeyEvent.META_CTRL_ON))}
    await{feedback.items(false).any{it.getString("id") !in beforeCapture}}
    val captured=feedback.items().first{it.getString("id") !in beforeCapture};fixtureIds+=captured.getString("id")
    check(captured.getJSONObject("context").getString("app")=="Chat");check(captured.getJSONObject("context").getJSONObject("host").getString("overlay")=="menu");check(captured.getJSONObject("context").getJSONObject("host").getString("menuItem").isNotEmpty());ui{check((a as EpocActivity).captureUiContext().getString("overlay")=="menu")}
    check(captured.getJSONObject("context").getJSONArray("workspaces").getJSONObject(0).getString("conversationId")==id)
    val bytes=feedback.readableDatabase.rawQuery("SELECT body FROM feedback_blobs WHERE note=?",arrayOf(captured.getString("id"))).use{check(it.moveToFirst()){ "Screenshot attachment missing" };it.getBlob(0)};java.io.File(i.targetContext.filesDir,"qa-feedback-context.png").writeBytes(bytes)
    val bitmap=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size);check(bitmap!=null);bitmap.recycle()
    await{!feedback.items(false,captured.getString("id")).first().getBoolean("dirty")}
   }finally{fixtureIds.forEach{feedback.writableDatabase.delete("notes","id=?",arrayOf(it))};feedback.close()}
  }finally{
   ui{LiveUpdates.active=false;(a as EpocActivity).activate("System")};if(directoryFixture)ids.addAll(store.conversations().filter{it.sourceId=="qa-agent"}.map{it.id}.filter{it !in ids});ids.forEach{store.remove(it)}
   restore(prefs,before);server.edit().clear().commit()
   ui{(a as EpocActivity).open(ChatApp());a.activate("System")}
   ui{LiveUpdates.active=liveBefore.first;LiveUpdates.ready=liveBefore.second;LiveUpdates.authenticationBlocked=liveBefore.third;LiveUpdates.state=stateBefore}
   restore(server,beforeServer);restore(syncPrefs,beforeSync);if(beforeServer["url"]!=url)syncPrefs.edit().remove("cursor:$url").commit();store.close();ui{LiveSync.install(a as EpocActivity);LiveSync.resume(a)}
  }
 }
}
