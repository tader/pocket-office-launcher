package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import android.widget.ListView
import nl.tader.toolkit.*
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Proxy

/** Disposable app, in-memory provider, no real email is accessed. */
object EmailOptimisticChecks {
 @Suppress("UNCHECKED_CAST")
 fun run(i:Instrumentation,a:Activity):Double{
  check(i.targetContext.packageName=="nl.tader.pocketoffice.fixture")
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun ui(block:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it}}
  fun await(test:()->Boolean){val deadline=SystemClock.uptimeMillis()+12000;while(true){var done=false;ui{done=test()};if(done)return;check(SystemClock.uptimeMillis()<deadline){"Timed out"};SystemClock.sleep(60);i.waitForIdleSync()}}
  var pending:((JSONObject)->Unit)?=null
  val type=Class.forName("nl.tader.email.EmailTransport")
  val fake=Proxy.newProxyInstance(type.classLoader,arrayOf(type)){_,method,args->when(method.name){
   "url"->"https://fixture.invalid";"configured"->true
   "request"->{val path=args[0] as String;val body=args[1] as JSONObject?;val success=args[2] as (JSONObject)->Unit;val uri=Uri.parse(path)
    when{
     body!=null->{pending=success}
     path=="/v1/email/accounts"->success(JSONObject().put("binding","fixture-binding").put("connections",JSONArray().put(JSONObject().put("id","a").put("name","Fixture").put("operations",JSONArray().put("email.messages.move")))))
     uri.path!!.endsWith("/mailboxes")->success(JSONObject().put("items",JSONArray().put(JSONObject().put("id","inbox").put("role","inbox").put("name","Inbox")).put(JSONObject().put("id","archive").put("role","archive").put("name","Archive"))))
     uri.path!!.endsWith("/messages")->success(JSONObject().put("items",JSONArray((1..3).map{JSONObject().put("id","m$it").put("subject","Fixture $it").put("isRead",true)})))
     else->error("Unexpected fixture path")
    };null
   };"toString"->"Fixture transport";else->null
  }}
  lateinit var workspace:View
  val app=object:EpocApp{override val name="Email";override fun create(host:EpocHost):View{val constructor=Class.forName("nl.tader.email.EmailWorkspace").getDeclaredConstructor(EpocHost::class.java,type);constructor.isAccessible=true;workspace=constructor.newInstance(host,fake) as View;host.commands(emptyList());return host.shell(name,workspace,emptyList())}}
  ui{(a as EpocActivity).open(app)};i.waitForIdleSync()
  fun list()=all(a.window.decorView).filterIsInstance<ListView>().first{it.tag=="email.messages"}
  fun command(id:String){val c=(workspace as EpocCommandProvider).menuCommands().first{it.id==id};check(c.enabledNow?.invoke()!=false){"$id disabled"};c.action()}
  await{list().adapter?.count==3}
  // Measure the next real view draw after the action, with the provider response deliberately held.
  // This covers input dispatch through Android draw, not physical display scan-out.
  val drawn=CountDownLatch(1);val started=AtomicLong();val elapsed=AtomicLong()
  ui{command("email.next");val root=a.window.decorView;val observer=root.viewTreeObserver;lateinit var listener:ViewTreeObserver.OnDrawListener
   listener=ViewTreeObserver.OnDrawListener{if(list().adapter.count==2&&elapsed.compareAndSet(0,SystemClock.elapsedRealtimeNanos()-started.get())){root.post{if(observer.isAlive)observer.removeOnDrawListener(listener)};drawn.countDown()}}
   observer.addOnDrawListener(listener);started.set(SystemClock.elapsedRealtimeNanos());command("email.archive");check(list().adapter.count==2){"Row was not removed immediately"};root.invalidate()
  }
  check(drawn.await(5,TimeUnit.SECONDS)){"Archive did not produce a visible draw"};android.util.Log.i("PocketOfficeLatency","email.archive input-to-draw-ms=%.2f provider=held".format(java.util.Locale.ROOT,elapsed.get()/1_000_000.0))
  await{pending!=null}
  ui{pending!!(JSONObject().put("status","rejected").put("code","fixture"))}
  await{list().adapter.count==3}
  ui{pending=null;command("email.archive");check(list().adapter.count==2)}
  await{pending!=null};ui{pending!!(JSONObject().put("status","accepted"))};i.waitForIdleSync();ui{check(list().adapter.count==2){"Accepted row returned from stale refresh"}}
  return elapsed.get()/1_000_000.0
 }
}
