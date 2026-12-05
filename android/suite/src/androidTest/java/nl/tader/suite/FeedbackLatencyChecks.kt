package nl.tader.suite

import android.app.Activity
import android.app.AlertDialog
import android.app.Instrumentation
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.EditText
import nl.tader.toolkit.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Fixture-only measurement: screenshot and draft stay in the isolated local database. */
object FeedbackLatencyChecks {
 fun run(i:Instrumentation,a:Activity):Double{
  check(i.targetContext.packageName=="nl.tader.pocketoffice.fixture")
  fun ui(block:()->Unit){var failure:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){failure=t}};failure?.let{throw it}}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun drain(){val f=FeedbackCapture.javaClass.getDeclaredField("captureWrites").apply{isAccessible=true};(f.get(FeedbackCapture) as ExecutorService).submit{}.get(10,TimeUnit.SECONDS);i.waitForIdleSync()}
  fun await(label:String,test:()->Boolean){val until=SystemClock.uptimeMillis()+10000;while(true){var done=false;ui{done=test()};if(done)return;check(SystemClock.uptimeMillis()<until){label};SystemClock.sleep(10)}}
  check(FeedbackStore(i.targetContext).use{it.captureDraft()==null}){"Fixture already contains a feedback draft"}
  val start=AtomicLong();val elapsed=AtomicLong();val drawn=CountDownLatch(1);lateinit var editor:AlertDialog
  ui{start.set(SystemClock.elapsedRealtimeNanos());FeedbackCapture.open(a as EpocActivity)}
  await("Feedback editor did not open"){PopupRegistry.active().lastOrNull()?.let{d->d is AlertDialog&&all(d.window!!.decorView).any{it is EditText}}==true}
  ui{editor=PopupRegistry.active().last() as AlertDialog;val root=editor.window!!.decorView;val observer=root.viewTreeObserver;lateinit var listener:ViewTreeObserver.OnDrawListener
   listener=ViewTreeObserver.OnDrawListener{if(elapsed.compareAndSet(0,SystemClock.elapsedRealtimeNanos()-start.get())){root.post{if(observer.isAlive)observer.removeOnDrawListener(listener)};drawn.countDown()}};observer.addOnDrawListener(listener);root.invalidate()
  }
  check(drawn.await(5,TimeUnit.SECONDS)){"Feedback editor did not draw"}
  await("Screenshot was not stored"){FeedbackStore(i.targetContext).use{it.captureDraft()?.second?.isNotEmpty()==true}}
  ui{all(editor.window!!.decorView).filterIsInstance<EditText>().single().setText("Feedback latency fixture");editor.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()};drain()
  ui{FeedbackCapture.open(a as EpocActivity);val recovery=PopupRegistry.active().last() as AlertDialog;recovery.getButton(AlertDialog.BUTTON_POSITIVE).performClick()};i.waitForIdleSync()
  await("Feedback draft did not reopen"){PopupRegistry.active().lastOrNull()?.window?.decorView?.let{all(it).filterIsInstance<EditText>().any{field->field.text.toString()=="Feedback latency fixture"}}==true}
  ui{(PopupRegistry.active().last() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()};drain()
  ui{FeedbackCapture.open(a as EpocActivity);(PopupRegistry.active().last() as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).performClick()};drain()
  check(FeedbackStore(i.targetContext).use{it.captureDraft()==null}){"Fixture draft was not discarded"}
  return elapsed.get()/1_000_000.0
 }
}
