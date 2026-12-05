package nl.tader.suite

import android.content.Context
import android.os.Handler
import android.os.Looper
import nl.tader.toolkit.*
import nl.tader.toolkit.R
import org.json.*

object FeedbackSync {
 @Volatile var suspended=false
 private val worker=java.util.concurrent.Executors.newSingleThreadExecutor()
 private val main=Handler(Looper.getMainLooper())
 @Volatile private var busy=false
 private var rerun=false
 private val waiters=mutableListOf<()->Unit>()
 internal var transportFactory:(Context)->FeedbackWire={FeedbackTransport(it)}
 var lastError="";private set
 private fun prefs(c:Context)=c.getSharedPreferences("feedback-sync",0)
 private fun prefix(server:String)="peer:$server:"
 fun status(context:Context):String {
  val server=context.getSharedPreferences("chat-server",0).getString("url","")?:"";val p=prefs(context);val k=prefix(server)
  val count=FeedbackStore(context).use{it.readableDatabase.rawQuery("SELECT count(*) FROM notes WHERE dirty=1",null).use{c->c.moveToFirst();c.getInt(0)}}
  var state=p.getString(k+"state","waiting")?:"waiting"
  if(state=="running"&&!busy){state="waiting";p.edit().putString(k+"state",state).commit()}
  val id=when(state){"running"->R.string.feedback_running;"idle"->R.string.feedback_idle;"auth"->R.string.feedback_auth;"unsupported"->R.string.feedback_unsupported;"offline"->R.string.feedback_offline;"backoff"->R.string.feedback_backoff;"processing","server"->R.string.feedback_processing;"unconfigured"->R.string.feedback_unconfigured;else->R.string.feedback_waiting}
  fun time(name:String)=p.getLong(k+name,0).let{if(it==0L)"—"else Ui.dateTime(it)}
  return FeedbackText.get(context,R.string.feedback_status,count,FeedbackText.get(context,id),time("attempt"),time("success"),Ui.errorText(p.getString(k+"error","")?:""),time("next"),p.getLong(k+"attemptCount",0))
 }
 /** Explicit entry points and periodic jobs retry; persisted backoff prevents catch-up bursts. */
 fun run(context:Context,finished:()->Unit={}) {
  val app=context.applicationContext
  synchronized(this){if(suspended){main.post{finished()};return};waiters.add(finished);if(busy){rerun=true;return};busy=true}
  worker.execute {
   var store:FeedbackStore?=null
   var attemptServer=""
   try {
    val wire=transportFactory(app);attemptServer=wire.server;val p=prefs(app);val k=prefix(wire.server);val now=System.currentTimeMillis()
    if(now<p.getLong(k+"next",0))return@execute
    check(p.edit().putLong(k+"attempt",now).putLong(k+"attemptCount",p.getLong(k+"attemptCount",0)+1).putString(k+"state","running").commit()){"Cannot persist Feedback retry state"}
    store=FeedbackStore(app)
    val caps=wire.request("/v1/feedback/capabilities")
    if(caps.optInt("feedbackCaptureProtocol")!=1||caps.optInt("feedbackSyncProtocol")!=1||caps.optInt("feedbackBlobProtocol")!=1)throw FeedbackFailure("unsupported","Feedback protocol 1 required; notes remain queued")
    var rounds=0
    while(!suspended&&rounds++<50){
     val pending=store.pending();if(pending.length()==0)break
     val sent=pending.getJSONObject(0);val refs=sent.getJSONObject("payload").optJSONArray("attachments")?:JSONArray()
     // Re-upload stable bytes before every note attempt: unused uploads may expire after 24h.
     for(i in 0 until refs.length()) {val ref=refs.getJSONObject(i);val blob=store.blob(ref.getString("id"));if(blob!=null){val note=java.net.URLEncoder.encode(sent.getString("entityId"),"UTF-8");val image=java.net.URLEncoder.encode(ref.getString("id"),"UTF-8");val receipt=wire.request("/v1/feedback/$note/images/$image?name="+java.net.URLEncoder.encode(ref.optString("name","screenshot.png"),"UTF-8"),bytes=blob.second,mime=blob.first);require(receipt.getString("id")==ref.getString("id")){"Wrong Feedback upload receipt"};store.uploaded(ref.getString("id"),receipt)}}
     val response=wire.request("/v1/sync",JSONObject().put("cursor",0).put("kinds",JSONArray()).put("operations",pending))
     val receipts=response.getJSONArray("receipts");require(receipts.length()==1){"Missing/extra Feedback receipt"};val r=receipts.getJSONObject(0)
     require(r.getString("opId")==sent.getString("opId")){"Wrong Feedback operation receipt"}
     if(r.optString("status")!="accepted")throw FeedbackFailure("processing","Feedback receipt: "+r.optString("status")+"; queued operation retained")
     response.getJSONArray("changes");response.getLong("cursor")
     store.ack(sent.getString("entityId"),sent.getString("opId"),r.getLong("revision"))
    }
    val pending=store.pending().length()>0
    if(pending&&!suspended)synchronized(this){rerun=true}
    check(p.edit().putLong(k+"success",System.currentTimeMillis()).putString(k+"state",if(pending)"waiting"else "idle").putString(k+"error","").putInt(k+"failures",0).putLong(k+"next",0).commit())
    lastError=""
   }catch(e:Exception){
    lastError=e.message?:e.javaClass.simpleName
    val p=prefs(app);val k=prefix(attemptServer);val failures=(p.getInt(k+"failures",0)+1).coerceAtMost(16)
    val failure=e as? FeedbackFailure;val delay=maxOf(failure?.retryAfter?:0,(5000L shl (failures-1).coerceAtMost(8)).coerceAtMost(15*60*1000L))
    p.edit().putString(k+"state",failure?.state?:"processing").putString(k+"error",lastError).putInt(k+"failures",failures).putLong(k+"next",System.currentTimeMillis()+delay).commit()
   }finally{
    store?.close()
    val completion=synchronized(this){busy=false;val again=rerun;rerun=false;(waiters.toList() to again).also{waiters.clear()}}
    main.post{completion.first.forEach{it()};if(completion.second&&!suspended)run(app)}
   }
  }
 }
}
