package nl.tader.suite
import nl.tader.chat.Conversation

import android.app.Activity
import android.app.AlertDialog
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import nl.tader.agent.*
import nl.tader.network.*
import nl.tader.toolkit.EpocHost
import nl.tader.toolkit.LiveUpdates
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Explicit opt-in runner helper. Own-server → isolated cores → inert mock only.
 * No adb/configuration changes occur until ChromeKeyRunner's root-owned flag invokes run().
 * Phase 0: all checks + store reopen. Phase 1/2: root may force-stop between invocations.
 * Phase 99: delete only the UUID-scoped fixture prefs/database after a failed run.
 */
object HermesDeviceChecks {
 private class ScopedContext(base:Context,private val prefix:String):ContextWrapper(base) {
  override fun getSharedPreferences(name:String,mode:Int):SharedPreferences =
   super.getSharedPreferences("$prefix-$name",mode)
 }
 private fun <T> field(target:Any,name:String):T {
  val f=target.javaClass.getDeclaredField(name);f.isAccessible=true
  @Suppress("UNCHECKED_CAST") return f.get(target) as T
 }
 private fun children(view:View):List<View> = listOf(view)+(if(view is ViewGroup)(0 until view.childCount).flatMap{children(view.getChildAt(it))}else emptyList())

 fun run(i:Instrumentation,a:Activity,configPath:String,phase:Int=0):String {
  require(phase in listOf(0,1,2,3,99))
  // A shell-readable private file avoids putting any token into instrumentation argv/logs.
  require(configPath.matches(Regex("/data/local/tmp/pocket-hermes-qa-[A-Za-z0-9_.-]+\\.json")))
  val automation = if (phase == 3) i.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES) else i.uiAutomation
  val raw=ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("cat $configPath")).use{it.readBytes()}
  require(raw.size<=16384){"Fixture configuration too large"}
  val cfg=JSONObject(String(raw,Charsets.UTF_8));val id=cfg.getString("fixtureId")
  UUID.fromString(id);check(cfg.getInt("protocol")==1&&cfg.getBoolean("mockOnly"))
  val prefix="qa-hermes-$id";val dbName="$prefix.sqlite"
  val base=i.targetContext;val context=ScopedContext(base,prefix)
  val state=context.getSharedPreferences("state",0)
  fun cleanup(){base.deleteDatabase(dbName);base.deleteSharedPreferences("$prefix-chat-server");base.deleteSharedPreferences("$prefix-state")}
  if(phase==99){cleanup();return "PASS: only UUID-scoped Hermes fixture storage removed"}
  check(cfg.getLong("expiresAt")>System.currentTimeMillis()){"Fixture expired; start a fresh isolated fixture"}
  val url=cfg.getString("url");val controlUrl=cfg.getString("controlUrl")
  for(value in listOf(url,controlUrl)){
   val u=URL(value);require(u.protocol=="http"&&u.host=="127.0.0.1"&&u.port>0&&u.userInfo==null&&u.query==null&&u.ref==null&&u.path.isEmpty()){"Only adb-reversed loopback fixtures are accepted"}
  }
  fun control():JSONObject {
   val c=URL("$controlUrl/state").openConnection() as HttpURLConnection
   try{c.instanceFollowRedirects=false;c.connectTimeout=5000;c.readTimeout=5000;c.setRequestProperty("Authorization","Bearer ${cfg.getString("controlToken")}");check(c.responseCode==200){"Fixture control handshake failed"};val value=c.inputStream.bufferedReader().use{JSONObject(it.readText())};check(value.getString("fixtureId")==id&&value.getInt("providerCalls")==0);return value}finally{c.disconnect()}
  }
  control() // Authenticate the separately generated fixture-control identity before any mutation.
  if (phase == 3) return ContextPopupDeviceChecks.run(i, cfg) { control() }
  val setup=OfficeTransport(context)
  if(!setup.configured()) {check(phase!=2){"Restart phase lost isolated credentials"};setup.configure(url,cfg.getString("token"))}
  else check(setup.url()==url){"Isolated binding changed; no existing settings modified"}
  val io=AgentTransport(context);val binding=io.binding()
  check(io.request(binding,"/v1/capabilities").getInt("hermesProtocol")==1)
  val inventory=io.request(binding,"/v1/chat/sources").getJSONArray("sources")
  val sources=(0 until inventory.length()).mapNotNull{AgentSource.parse(inventory.getJSONObject(it))}
  val source=sources.single{it.id==cfg.getString("sourceId")&&it.profile==cfg.getString("profile")}
  check(source.enabled&&source.canSend)
  val scope=source.scope(binding)
  var store=AgentStore(context,dbName)
  var workspace:AgentWorkspace?=null;var overlay:FrameLayout?=null
  var savedChildren=emptyList<Pair<View,Int>>()
  var keep=phase==1
  var savedActive=false;var savedAuth=false;var globalsChanged=false
  fun <T> ui(block:()->T):T {
   var out:Any?=null;var failure:Throwable?=null
   i.runOnMainSync{try{out=block()}catch(t:Throwable){failure=t}}
   failure?.let{throw it}
   @Suppress("UNCHECKED_CAST") return out as T
  }
  fun await(label:String,ms:Long=45000,predicate:()->Boolean) {
   val end=SystemClock.uptimeMillis()+ms
   while(!predicate()){check(SystemClock.uptimeMillis()<end){"Hermes fixture timeout: $label"};SystemClock.sleep(80)}
  }
  fun key(code:Int,meta:Int=0){AltPacing.gap(code);val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,KeyEvent.ACTION_DOWN,code,0,meta));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,code,0,meta));i.waitForIdleSync()}
  fun detach(){val draftFence=ui{
   val previous=workspace
   previous?.suspendWork();overlay?.let{(it.parent as?ViewGroup)?.removeView(it)}
   savedChildren.forEach{(v,visibility)->v.visibility=visibility};savedChildren=emptyList()
   workspace=null;overlay=null
   if(globalsChanged){LiveUpdates.active=savedActive;LiveUpdates.authenticationBlocked=savedAuth;globalsChanged=false}
   // Removal dismisses any prompt and enqueues its final save before this fence.
   previous?.flushDrafts()
  };i.waitForIdleSync()
   // Capture view state on UI; await the public serialized-draft fence off UI.
   draftFence?.get(45,TimeUnit.SECONDS)
  }
  fun conversation(session:String)=Conversation(session,"Isolated Hermes","Fixture agent","agent",false,"",source.connection,source.id,true,true,false)
  fun mount(session:String):AgentWorkspace {
   lateinit var w:AgentWorkspace
   ui{
    val content=a.findViewById<ViewGroup>(android.R.id.content)
    savedChildren=(0 until content.childCount).map{content.getChildAt(it).let{v->v to v.visibility}}
    savedChildren.forEach{it.first.visibility=View.GONE}
    savedActive=LiveUpdates.active;savedAuth=LiveUpdates.authenticationBlocked;globalsChanged=true
    LiveUpdates.active=true;LiveUpdates.authenticationBlocked=false
    val layer=FrameLayout(a);overlay=layer
    w=AgentWorkspace(a as EpocHost,{v->w.activate(conversation(v.getString("id")))},io=io,store=store)
    workspace=w;layer.addView(w,FrameLayout.LayoutParams(-1,-1));content.addView(layer,ViewGroup.LayoutParams(-1,-1));w.visibility=View.VISIBLE
   }
   await("verified isolated source inventory"){ui{w.handles(source.id)}}
   ui{w.activate(conversation(session))}
   await("active fixture composer"){ui{field<EditText>(w,"input").isEnabled}}
   return w
  }
  fun reconcileRestart():String {
   check(state.getString("binding",null)==binding){"Restart crossed a server credential binding"}
   val op=state.getString("lostOp",null)?:error("Phase 1 receipt state missing")
   val session=state.getString("session",null)?:error("Phase 1 session missing")
   val before=control().getInt("nativePostCount")
   check(store.action(scope,op)?.status=="uncertain"){"Lost acknowledgement was not durably uncertain"}
   val accepted=AgentActions(store,io).reconcile(binding,source,op).action
   check(accepted.status=="accepted"&&accepted.opId==op)
   check(store.draft(scope,session).first.isEmpty()){"Submitted draft was not retired by reconciled receipt"}
   check(control().getInt("nativePostCount")==before){"Receipt recovery repeated a native mutation"}
   store.close();store=AgentStore(context,dbName)
   check(store.action(scope,op)?.status=="accepted")
   check(store.draft(scope,session).first.isEmpty())
   val w=mount(session)
   check(ui{field<EditText>(w,"input").text.isEmpty()}){"Accepted draft reappeared after reopening workspace"}
   detach()
   return "receipt GET only, original UUID, durable draft retirement, store/workspace reopen"
  }
  try {
   if(phase==2){val done=reconcileRestart();keep=false;return "PASS: isolated Hermes restart phase 2: $done; no real providers"}
   check(store.actions(scope).isEmpty()){"Fresh phase requires unused fixture UUID"}
   val created=AgentActions(store,io).dispatch(binding,source,"session.create","","/v1/agents/sources/${source.id}/sessions",JSONObject().put("opId",UUID.randomUUID().toString()).put("title","Isolated Gemini fixture")).action
   check(created.status=="accepted"){"Fixture session create not accepted"}
   val session=created.receipt!!.getString("sessionId")
   val w=mount(session)
   // Native history must use real Android own-server transport, preserving mixed IDs/tools.
   val h=io.request(binding,"/v1/agents/sessions/$session/history?offset=0&limit=100")
   val history=h.getJSONObject("page").getJSONArray("data")
   check(history.getJSONObject(0).get("id") is Number)
   check(history.getJSONObject(1).getString("tool_call_id")=="fixture-call")
   store.putHistory(scope,session,h)
   ui{val input=field<EditText>(w,"input");input.setText("Inert physical-device fixture");input.setSelection(input.length());input.requestFocus()}
   key(KeyEvent.KEYCODE_ENTER,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   await("Ctrl+Enter run receipt"){store.actions(scope).any{it.kind=="run.create"&&it.status=="accepted"}}
   val admitted=store.actions(scope).single{it.kind=="run.create"};val run=admitted.receipt!!.getString("runId")
   await("real Android event persistence"){store.eventRows(scope,run).size>=3}
   val events=store.eventRows(scope,run)
   check(events[0].getString("delta")=="Fixture live assistant")
   check(events[1].getString("tool_call_id")=="fixture-call"&&events[2].getString("event")=="tool.completed")
   // Independently prove AgentTransport's actual HTTP SSE parser, not only batch GET.
   val cancel=AgentCancellation();val received=CountDownLatch(1);val streamPool=Executors.newSingleThreadExecutor()
   val future=streamPool.submit{io.stream(binding,run,0,cancel){frame->if(frame.type=="agent.event"&&frame.value.getJSONObject("event").optString("delta")=="Fixture live assistant"){received.countDown();cancel.cancel()}}}
   try{check(received.await(20,TimeUnit.SECONDS)){"Real Android SSE did not replay native delta"};try{future.get(10,TimeUnit.SECONDS)}catch(e:java.util.concurrent.ExecutionException){val cause=e.cause;check(cause is AgentFailure&&cause.code=="agent_cancelled"){"SSE failed after replay instead of clean cancellation"}}}finally{cancel.cancel();streamPool.shutdownNow()}
   fun openControl(kind:String):AlertDialog {
    await("$kind authority control"){ui{field<List<AgentControl>>(w,"currentControls").any{it.kind==kind&&it.runId==run}}}
    ui{val items=field<List<AgentControl>>(w,"currentControls");val n=items.indexOfFirst{it.kind==kind&&it.runId==run};check(n>=0);field<LinearLayout>(w,"controls").getChildAt(n).performClick()}
    await("$kind dialog"){ui{field<AlertDialog?>(w,"dialog")?.isShowing==true}}
    return ui{field(w,"dialog")}
   }
   val beforeCancel=control().getInt("nativePostCount")
   val approval=openControl("approval");key(KeyEvent.KEYCODE_ESCAPE)
   await("approval Esc dismissal"){ui{!approval.isShowing}}
   check(control().getInt("nativePostCount")==beforeCancel){"Esc unexpectedly approved a native action"}
   openControl("approval");key(KeyEvent.KEYCODE_ENTER,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   await("approval receipt"){store.actions(scope).any{it.kind=="approval"&&it.status=="accepted"}}
   val question=openControl("clarify")
   ui{val field=children(question.window!!.decorView).filterIsInstance<EditText>().single();field.setText("Fixture A");field.setSelection(field.length());field.requestFocus()}
   key(KeyEvent.KEYCODE_ESCAPE);await("question Esc dismissal"){ui{!question.isShowing}}
   ui{w.flushDrafts()}.get(45,TimeUnit.SECONDS)
   val again=openControl("clarify")
   check(ui{children(again.window!!.decorView).filterIsInstance<EditText>().single().text.toString()=="Fixture A"}){"Question Esc lost draft"}
   key(KeyEvent.KEYCODE_ENTER,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   await("clarification receipt"){store.actions(scope).any{it.kind=="clarify"&&it.status=="accepted"}}
   await("terminal native event"){store.eventRows(scope,run).any{it.optString("event")=="run.completed"}}
   val counts=control().getJSONObject("counts")
   check(counts.getInt("runs")==1&&counts.getInt("approvals")==1&&counts.getInt("clarifications")==1)
   detach()
   // Simulate loss after a real server HTTP response but before the local receipt commit.
   // The wrapper deliberately drops only this acknowledgement; all I/O stays real.
   val input="Lost acknowledgement fixture draft";val revision=System.currentTimeMillis()*1000
   store.saveDraft(scope,session,input,input.length,revision)
   var drop=true
   val losing=object:AgentIo by io {
    override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject {
     val response=io.request(binding,path,body,cancel)
     if(drop&&body!=null&&path.endsWith("/runs")){drop=false;throw AgentFailure(code="fixture_dropped_ack")}
     return response
    }
   }
   val op=UUID.randomUUID().toString()
   val lost=AgentActions(store,losing).dispatch(binding,source,"run.create",session,"/v1/agents/sessions/$session/runs",JSONObject().put("opId",op).put("input",input),draftTarget=session,draftRevision=revision).action
   check(lost.status=="uncertain"&&store.draft(scope,session).first==input)
   check(state.edit().putString("binding",binding).putString("session",session).putString("lostOp",op).commit())
   store.close();store=AgentStore(context,dbName)
   if(phase==1)return "PASS: isolated Hermes phase 1: actual transport/history/SSE, tool events, Ctrl+Enter/Esc approval/question, lost ack durable; root may force-stop then run phase 2"
   val done=reconcileRestart()
   return "PASS: isolated Hermes mock-only device fixture: transport/history/SSE, exact controls, Ctrl+Enter/Esc; $done; same-process reopen only"
  } catch(t:Throwable) {
   keep=true // Preserve only fixture evidence for root; phase 99 removes it safely.
   throw t
  } finally {
   detach()
   // UI observation/reads and queued draft saves are stopped/drained by detach().
   store.close()
   if(!keep)cleanup()
  }
 }
}
