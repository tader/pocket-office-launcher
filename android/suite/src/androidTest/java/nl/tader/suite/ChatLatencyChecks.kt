package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.TextView
import nl.tader.chat.ChatApp
import nl.tader.chat.ChatStore
import nl.tader.toolkit.*
import org.json.JSONArray
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Isolated local outbox only: live sync is disabled before the composer is opened. */
object ChatLatencyChecks {
 fun run(i:Instrumentation,a:Activity):Double {
  check(i.targetContext.packageName=="nl.tader.pocketoffice.fixture")
  fun ui(block:()->Unit){var failure:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){failure=t}};failure?.let{throw it}}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  val store=ChatStore(i.targetContext);val id=UUID.randomUUID().toString();val prefs=i.targetContext.getSharedPreferences("chat-ui",0);val before=prefs.all.toMap();val wasActive=LiveUpdates.active
  var workspace:View?=null
  try{
   ui{LiveUpdates.active=false};store.put(id,"Local measurement","Fixture","human")
   ui{prefs.edit().putString("tabs",JSONArray(listOf(id)).toString()).putString("active",id).commit();(a as EpocActivity).open(ChatApp());workspace=all(a.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}}
   val drawn=CountDownLatch(1);val started=AtomicLong();val elapsed=AtomicLong();val message="Latency fixture ${UUID.randomUUID()}"
   ui{
    val root=a.window.decorView;val input=all(root).filterIsInstance<EditText>().first{it.contentDescription=="Chat invoer"};input.setText(message)
    val command=(workspace as EpocCommandProvider).menuCommands().first{it.id=="chat.send"};check(command.enabledNow?.invoke()!=false)
    val observer=root.viewTreeObserver;lateinit var listener:ViewTreeObserver.OnDrawListener
    listener=ViewTreeObserver.OnDrawListener{if(all(root).filterIsInstance<TextView>().any{it.text.toString()==message}&&elapsed.compareAndSet(0,SystemClock.elapsedRealtimeNanos()-started.get())){root.post{if(observer.isAlive)observer.removeOnDrawListener(listener)};drawn.countDown()}}
    observer.addOnDrawListener(listener);started.set(SystemClock.elapsedRealtimeNanos());command.action();check(input.text.isEmpty());check(all(root).filterIsInstance<TextView>().any{it.text.toString()==message});root.invalidate()
   }
   check(drawn.await(5,TimeUnit.SECONDS)){"Chat send did not produce a visible draw"}
   val executor=workspace!!.javaClass.getDeclaredField("storage").apply{isAccessible=true}.get(null) as ExecutorService;executor.submit{}.get(5,TimeUnit.SECONDS)
   check(store.pending().any{it.optString("conversationId")==id&&it.optString("text")==message}){"Local outbox did not retain the message"}
   return elapsed.get()/1_000_000.0
  }finally{
   ui{(a as EpocActivity).activate("System")}
   workspace?.let{val executor=it.javaClass.getDeclaredField("storage").apply{isAccessible=true}.get(null) as ExecutorService;executor.submit{}.get(5,TimeUnit.SECONDS)}
   store.remove(id);store.close();val edit=prefs.edit().clear();before.forEach{(k,v)->when(v){is String->edit.putString(k,v);is Int->edit.putInt(k,v);is Boolean->edit.putBoolean(k,v);is Long->edit.putLong(k,v);is Float->edit.putFloat(k,v)}};edit.commit();ui{LiveUpdates.active=wasActive}
  }
 }
}
