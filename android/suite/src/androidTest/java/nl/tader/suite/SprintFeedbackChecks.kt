package nl.tader.suite

import android.app.Activity
import android.app.AlertDialog
import android.app.Instrumentation
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ListView
import nl.tader.network.OfficeTransport
import nl.tader.toolkit.PopupRegistry

/** Runs only in the isolated emulator fixture against a disposable local server. */
object SprintFeedbackChecks {
 fun run(i:Instrumentation,a:Activity,url:String,token:String,dark:Boolean=false){
  check(i.targetContext.packageName=="nl.tader.pocketoffice.fixture")
  val prefs=i.targetContext.getSharedPreferences("chat-server",0);val old=prefs.all.toMap()
  fun ui(block:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it}}
  fun await(label:String,query:()->Boolean){val end=SystemClock.uptimeMillis()+15000;while(true){var ok=false;ui{ok=query()};if(ok)return;check(SystemClock.uptimeMillis()<end){label};SystemClock.sleep(50)}}
  fun dialog():AlertDialog?=PopupRegistry.active().lastOrNull() as? AlertDialog
  fun list():ListView?=dialog()?.listView
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun choose(text:String){
   await("Missing row: $text"){list()?.adapter?.let{ad->(0 until ad.count).any{ad.getItem(it).toString().contains(text)}}==true}
   ui{val view=list()!!;val index=(0 until view.adapter.count).first{view.adapter.getItem(it).toString().contains(text)};view.requestFocus();view.setSelection(index)}
   i.waitForIdleSync();i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);i.waitForIdleSync()
  }
  val previousFeedback=FeedbackSync.suspended;FeedbackSync.suspended=true;val style=i.targetContext.getSharedPreferences("global",0).getString("nativeStyle","light")?:"light"
  try{
   ui{nl.tader.toolkit.UiStyle.set(a,if(dark)"dark" else "light")}
   OfficeTransport(i.targetContext).configure(url,token)
   ui{SprintFeedback.show(a)}
   choose("Sprint test");choose("Feedback en reacties");choose("Feedback voor test");choose("Antwoord nodig: Welke kleur?");choose("Blauw")
   await("Answer not saved"){list()?.adapter?.let{ad->(0 until ad.count).any{ad.getItem(it).toString().contains("Blauw")}}==true}
   SystemClock.sleep(700);i.waitForIdleSync()
   val screenshot=i.uiAutomation.takeScreenshot();i.targetContext.openFileOutput("sprint-feedback-test.png",0).use{out->screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out)};screenshot.recycle()
   SystemClock.sleep(1200);i.sendKeyDownUpSync(KeyEvent.KEYCODE_ESCAPE);i.waitForIdleSync();i.sendKeyDownUpSync(KeyEvent.KEYCODE_ESCAPE);i.waitForIdleSync();choose("Plan bekijken")
   await("Plan not visible"){dialog()?.getButton(AlertDialog.BUTTON_POSITIVE)?.text?.toString()?.contains("Plan goedkeuren")==true}
   val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER,0,KeyEvent.META_CTRL_ON));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ENTER,0,KeyEvent.META_CTRL_ON));i.waitForIdleSync()
   await("Plan not approved"){dialog()?.window?.decorView?.let{root->all(root).filterIsInstance<TextView>().any{it.text.toString().contains("uitvoering")}}==true}
   await("Sprint actions not ready"){list()?.adapter?.let{ad->(0 until ad.count).any{ad.getItem(it).toString().contains("Feedback en reacties")}}==true}
   SystemClock.sleep(300);i.waitForIdleSync()
   i.sendKeyDownUpSync(KeyEvent.KEYCODE_ESCAPE);i.waitForIdleSync()
   choose("Sprint klaarzetten");choose("Feedback toevoegen");choose("Nog toe te voegen");choose("Sprint starten")
   await("Sprint not queued"){dialog()?.window?.decorView?.let{root->all(root).filterIsInstance<TextView>().any{it.text.toString().contains("in wachtrij")}}==true}
  }finally{
   ui{PopupRegistry.active().reversed().forEach{it.dismiss()}}
   prefs.edit().clear().apply{for((key,value) in old)when(value){is String->putString(key,value);is Boolean->putBoolean(key,value);is Int->putInt(key,value);is Long->putLong(key,value);is Float->putFloat(key,value);is Set<*>->@Suppress("UNCHECKED_CAST") putStringSet(key,value as Set<String>)}}.commit()
   ui{nl.tader.toolkit.UiStyle.set(a,style)}
   FeedbackSync.suspended=previousFeedback
  }
 }
}
