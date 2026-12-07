package nl.tader.suite
import nl.tader.chat.ChatApp
import nl.tader.chat.ChatStore

import android.app.Activity
import android.app.Instrumentation
import android.os.*
import nl.tader.agent.*
import nl.tader.network.*
import nl.tader.bridge.Engine
import nl.tader.toolkit.LiveUpdates
import org.json.*
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Fresh emulator only: proves retained production-package data across an APK upgrade. */
class ChatUpgradeRunner:Instrumentation(){
 private var args=Bundle()
 private val server="http://127.0.0.1:38671"
 private val identity=JSONObject().put("datasetId","679795e1-299c-4c8f-a554-133e5f9860be").put("generation","af951fb7-0551-4cbd-81ea-b6af756e83f6")
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);args=arguments?:Bundle();start()}
 private fun native(request:JSONObject):JSONObject{
  val done=CountDownLatch(1);var value:JSONObject?=null;var error:String?=null
  runOnMainSync{Engine(targetContext).call(request,{value=it as JSONObject;done.countDown()},{error=it;done.countDown()})}
  check(done.await(20,TimeUnit.SECONDS));check(error==null){error?:"Native failure"};return value!!
 }
 override fun onStart(){
  val out=Bundle()
  try{
   check(Build.HARDWARE in listOf("ranchu","goldfish"));check(targetContext.packageName=="nl.tader.pocketoffice")
   OfficeSync.suspended=true;FeedbackSync.suspended=true;LiveUpdates.active=false
   val marker=targetContext.getSharedPreferences("upgrade-check",0)
   if(args.getString("phase")=="seed"){
    check(targetContext.packageManager.getPackageInfo(targetContext.packageName,0).versionName=="0.2.1")
    check(!targetContext.getDatabasePath("chat.sqlite").exists());check(!java.io.File(targetContext.filesDir,"pocket.sqlite").exists())
    check(!OfficeTransport(targetContext).configured())
    OfficeTransport(targetContext).configure(server,"synthetic-upgrade-token")
    ChatStore(targetContext).use{store->
     check(store.readableDatabase.version==9);store.put("upgrade-fixture","Upgrade fixture","Offline","human")
     store.receive("upgrade-fixture",JSONArray().put(JSONObject().put("id","received").put("text","Retained history").put("created",1)))
     store.queue("upgrade-fixture","Retained outbox",op="upgrade-op");store.saveDraft("upgrade-fixture","Retained draft",4);store.markRead("upgrade-fixture",true)
    }
    targetContext.getSharedPreferences("chat-ui",0).edit().putString("metadataServer",server).commit()
    native(JSONObject().put("op","office_prepare").put("peer",server))
    native(JSONObject().put("op","office_dataset").put("peer",server).put("identity",identity))
    check(marker.edit().putBoolean("synthetic-seed",true).commit());out.putString("result","seeded-v9-legacy")
   }else{
    check(marker.getBoolean("synthetic-seed",false));check(OfficeTransport(targetContext).url()==server)
    ChatStore(targetContext).use{check(it.conversations().map{c->c.id}==listOf("upgrade-fixture"))}
    val listener=ServerSocket(38671,8,java.net.InetAddress.getByName("127.0.0.1"));listener.soTimeout=20000
    val stop=java.util.concurrent.atomic.AtomicBoolean();val syncPosts=java.util.concurrent.atomic.AtomicInteger();var serverError:Throwable?=null
    val thread=Thread{
     try{while(!stop.get()){listener.accept().use{socket->
      val input=java.io.DataInputStream(socket.getInputStream());val first=input.readLine()?:error("No request")
      var authenticated=false;var length=0
      while(true){val line=input.readLine()?:error("Incomplete request");if(line.isEmpty())break;if(line.equals("Authorization: Bearer synthetic-upgrade-token",true))authenticated=true;if(line.startsWith("Content-Length:",true))length=line.substringAfter(':').trim().toInt()}
      check(authenticated);val body=ByteArray(length);input.readFully(body)
      val response=if(first.startsWith("GET /v1/capabilities "))JSONObject().put("dataset",identity).put("officeSync",true).put("protocol",1)
      else{
       check(first.startsWith("POST /v1/sync "));syncPosts.incrementAndGet()
       val request=JSONObject(String(body,Charsets.UTF_8));val ops=request.optJSONArray("operations")?:JSONArray();val receipts=JSONArray()
       for(n in 0 until ops.length())receipts.put(JSONObject().put("opId",ops.getJSONObject(n).getString("opId")).put("status","accepted").put("revision",1))
       if(args.getString("badApply")=="true")JSONObject().put("cursor",0)else JSONObject().put("cursor",0).put("changes",JSONArray()).put("receipts",receipts).put("hasMore",false)
      }
      val bytes=response.toString().toByteArray();val output=socket.getOutputStream();output.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray());output.write(bytes);output.flush()
     }}}catch(t:Throwable){if(!stop.get())serverError=t}
    }.apply{start()}
    try{
     val done=CountDownLatch(1)
     runOnMainSync{OfficeSync.suspended=false;OfficeSync.authenticationBlocked=false;OfficeSync.run(targetContext,finished={done.countDown()})}
     check(done.await(30,TimeUnit.SECONDS));check(syncPosts.get()>0){"Office sync was blocked"};val applyError=OfficeSync::class.java.getDeclaredField("lastError").apply{isAccessible=true}.get(null) as String;check(serverError==null){serverError.toString()}
     if(args.getString("badApply")=="true"){check(applyError.contains("Missing receipts")){"Invalid Office response was not rejected: $applyError"}}else check(applyError.isEmpty()){"Office apply failed: $applyError"}
     ChatStore(targetContext).use{store->
      check(store.readableDatabase.version==10)
      check(store.readableDatabase.rawQuery("SELECT dataset,generation FROM chat_unread_binding WHERE id=1",null).use{it.moveToFirst()&&it.getString(0)==identity.getString("datasetId")&&it.getString(1)==identity.getString("generation")})
      check(store.messages("upgrade-fixture").any{it.optString("text")=="Retained history"})
      check(store.draft("upgrade-fixture").first=="Retained draft");check(store.pending().any{it.optString("opId")=="upgrade-op"});check(store.isForcedUnread("upgrade-fixture"))
     }
     out.putString("result",if(args.getString("badApply")=="true")"failed-office-apply-cannot-pass-upgrade-proof" else "production-upgrade-v9-to-v10-preserved-data-and-verified-binding")
    }finally{OfficeSync.suspended=true;stop.set(true);listener.close();thread.join(5000)}
   }
   finish(Activity.RESULT_OK,out)
  }catch(t:Throwable){out.putString("error",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,out)}
 }
}
