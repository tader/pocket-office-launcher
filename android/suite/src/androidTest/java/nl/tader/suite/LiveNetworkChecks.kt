package nl.tader.suite
import nl.tader.chat.ChatApp
import nl.tader.chat.ChatStore

import android.app.*
import android.content.*
import android.os.*
import nl.tader.agent.*
import nl.tader.network.*
import nl.tader.toolkit.*
import org.json.*
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.*

/** Real server/SSE through a local fault-injection proxy; private test prefs/files only. */
object LiveNetworkChecks{
 fun run(i:Instrumentation,activity:Activity,url:String,token:String){
  val prefix="live-test-${System.currentTimeMillis()}-";val dir=File(i.targetContext.cacheDir,prefix).apply{mkdirs()}
  val context=object:ContextWrapper(i.targetContext){override fun getSharedPreferences(name:String,mode:Int)=baseContext.getSharedPreferences(prefix+name,mode);override fun getFilesDir()=dir;override fun getDatabasePath(name:String)=File(dir,name);override fun openOrCreateDatabase(name:String,mode:Int,factory:android.database.sqlite.SQLiteDatabase.CursorFactory?)=android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name),factory);override fun openOrCreateDatabase(name:String,mode:Int,factory:android.database.sqlite.SQLiteDatabase.CursorFactory?,errorHandler:android.database.DatabaseErrorHandler?)=android.database.sqlite.SQLiteDatabase.openDatabase(getDatabasePath(name).absolutePath,factory,android.database.sqlite.SQLiteDatabase.CREATE_IF_NECESSARY,errorHandler);override fun deleteDatabase(name:String)=android.database.sqlite.SQLiteDatabase.deleteDatabase(getDatabasePath(name))}
  fun <T> ui(block:()->T):T{var value:T?=null;var failure:Throwable?=null;i.runOnMainSync{try{value=block()}catch(e:Throwable){failure=e}};failure?.let{throw it};@Suppress("UNCHECKED_CAST")return value as T}
  val transport=OfficeTransport(context);ui{transport.configure(url,token)}
  fun request(path:String,body:JSONObject?=null):JSONObject{val done=CountDownLatch(1);var value:JSONObject?=null;var error="";ui{transport.request(path,body,{value=it;done.countDown()},{error=it;done.countDown()})};check(done.await(15,TimeUnit.SECONDS)){"Normal HTTP worker blocked by SSE"};check(error.isEmpty()){error};return value!!}
  fun mode(value:String){request("/fixture/mode",JSONObject().put("mode",value))}
  fun stats()=request("/fixture/stats")
  fun count(key:String)=stats().getJSONObject("counts").optInt(key)
  fun await(label:String,timeout:Long=15000,predicate:()->Boolean){val end=SystemClock.elapsedRealtime()+timeout;while(!predicate()){check(SystemClock.elapsedRealtime()<end){label};SystemClock.sleep(60);i.waitForIdleSync()}}
  val status=AtomicReference("");val allowed=AtomicLong();val invalidations=AtomicInteger();val liveCount=AtomicInteger();val snapshots=AtomicReference(JSONObject())
  val client=transport.liveConnection(object:LiveConnection.Listener{override fun onState(value:JSONObject){snapshots.set(value)};override fun onInvalidated(resource:String){check(resource in listOf("all","office","agenda","chat","email","source","manual"));invalidations.incrementAndGet()};override fun onStatus(state:String,nextAllowed:Long){status.set(state);allowed.set(nextAllowed);if(state=="live")liveCount.incrementAndGet()}})
  val previousFeedback=FeedbackSync.suspended;val previousOffice=OfficeSync.suspended
  try{
   mode("rate_once");ui{client.setActive(true)};await("No rate-limit state"){status.get()=="backoff"};val start=count("GET /v1/live/state");check(allowed.get()>System.currentTimeMillis())
   ui{client.refresh();client.networkChanged();client.setActive(false);client.setActive(true)};SystemClock.sleep(300);check(count("GET /v1/live/state")==start){"Foreground/manual refresh bypassed Retry-After"}
   await("SSE did not connect after rate limit"){status.get()=="live"};check(request("/health").has("status"));check(request("/fixture/server-state").getJSONObject("activity").getBoolean("active"))
   val before=invalidations.get();request("/v1/sync",JSONObject().put("operations",JSONArray().put(JSONObject().put("opId",UUID.randomUUID().toString()).put("entityId",UUID.randomUUID().toString()).put("kind","word").put("baseRevision",0).put("payload",JSONObject().put("title","Live fixture").put("body",JSONObject().put("text","PRIVATE live fixture body"))))))
   await("Own metadata event did not arrive"){invalidations.get()>before};check(!snapshots.get().toString().contains("PRIVATE"))
   ui{client.setActive(false)};await("Inactive lease not posted"){!request("/fixture/server-state").getJSONObject("activity").getBoolean("active")};val idle=count("GET /v1/live/state");val streams=count("GET /v1/live/events");SystemClock.sleep(1200);check(count("GET /v1/live/state")==idle&&count("GET /v1/live/events")==streams)
   mode("cursor_once");val reset=invalidations.get();ui{client.setActive(true)};await("Invalid cursor did not resync"){status.get()=="live"&&invalidations.get()>reset};check(count("cursor_failures")==1)
   ui{client.setActive(false)};await("Inactive before EOF test"){!request("/fixture/server-state").getJSONObject("activity").getBoolean("active")}
   mode("eof");val eofBefore=count("GET /v1/live/events");ui{client.setActive(true)};await("Clean EOF did not back off"){status.get()=="backoff"};SystemClock.sleep(2200)
   check(count("GET /v1/live/events")-eofBefore<=2){"Empty streams caused a reconnect loop"};mode("none");ui{client.networkChanged()};await("EOF recovery failed"){status.get()=="live"}
   ui{client.setActive(false)};await("Inactive before auth test"){!request("/fixture/server-state").getJSONObject("activity").getBoolean("active")};mode("auth");ui{client.setActive(true)};await("Auth failure did not pause"){status.get()=="auth_required"};val auth=count("auth_failures")
   repeat(3){ui{client.setActive(false);client.setActive(true);client.refresh();client.networkChanged()}};SystemClock.sleep(1200);check(count("auth_failures")==auth){"Auth pause was bypassed"}
   mode("none");ui{transport.configure(url,token)};await("Credential edit did not resume"){status.get()=="live"};client.close();await("Client close did not revoke activity"){!request("/fixture/server-state").getJSONObject("activity").getBoolean("active")}
   // Exercise the production suite coordinator, with an isolated runtime context.
   FeedbackSync.suspended=true
   ui{OfficeSync.install(activity as EpocActivity,context);LiveSync.install(activity,context);OfficeSync.suspended=false;LiveSync.resume(activity)}
   await("Suite lifecycle did not activate"){request("/fixture/server-state").getJSONObject("activity").getBoolean("active")&&ui{LiveUpdates.available}}
   var dialog:AlertDialog?=null;ui{dialog=EpocDialogBuilder(activity).setTitle("Live fixture dialog").setMessage("Foreground lease must remain active").setNegativeButton("Sluiten",null).show()};SystemClock.sleep(300);check(ui{LiveUpdates.active});check(request("/fixture/server-state").getJSONObject("activity").getBoolean("active"));ui{dialog?.dismiss()}
   fun shell(command:String){android.os.ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(command)).use{it.readBytes()}}
   try{shell("input keyevent 223");await("Screen off did not revoke activity"){!request("/fixture/server-state").getJSONObject("activity").getBoolean("active")};check(!ui{LiveUpdates.active});val state=count("GET /v1/live/state");SystemClock.sleep(700);check(count("GET /v1/live/state")==state)}finally{shell("input keyevent 224");shell("wm dismiss-keyguard")}
   await("Screen on did not resume"){request("/fixture/server-state").getJSONObject("activity").getBoolean("active")&&ui{LiveUpdates.active}}
   ui{LiveSync.pause(activity as EpocActivity)};await("Background did not revoke activity"){!request("/fixture/server-state").getJSONObject("activity").getBoolean("active")};val inactiveState=count("GET /v1/live/state");SystemClock.sleep(700);check(count("GET /v1/live/state")==inactiveState)
   // A paused source cannot block more than 50 queued messages for a healthy source.
   ChatStore(context).use{store->store.put("paused","Paused","A","human","a");store.put("healthy","Healthy","B","human","b");repeat(55){store.queue("paused","queued $it")};val healthy=store.queue("healthy","Healthy send");store.applySources(JSONArray().put(JSONObject().put("connectionId","a").put("status","auth_required").put("nextAllowed",0)));check(store.pending().single().getString("opId")==healthy)
    store.state(healthy,"accepted","provider-echo");store.receive("healthy",JSONArray().put(JSONObject().put("id","provider-echo").put("text","Healthy send").put("author","Me").put("created",1)));check(store.messages("healthy").size==1)
    val late=store.queue("healthy","Late receipt");store.receive("healthy",JSONArray().put(JSONObject().put("id","later-echo").put("text","Late receipt").put("created",2)));store.state(late,"accepted","later-echo");check(store.messages("healthy").size==2)
    store.receive("healthy",JSONArray().put(JSONObject().put("id","provider-echo").put("text","").put("contentState","deleted").put("created",1)));check(store.messages("healthy").any{it.getString("text")=="[Bericht verwijderd]"})
   }
  }finally{
   client.close();ui{OfficeSync.suspended=true;LiveSync.dispose(activity as EpocActivity)}
   await("Office worker did not finish",45000){val field=OfficeSync.javaClass.getDeclaredField("busy").apply{isAccessible=true};!ui{field.getBoolean(OfficeSync)}}
   ui{OfficeSync.install(activity as EpocActivity);LiveSync.install(activity);OfficeSync.suspended=previousOffice;FeedbackSync.suspended=previousFeedback}
   context.getSharedPreferences("chat-server",0).edit().clear().commit();dir.deleteRecursively()
  }
 }
}
