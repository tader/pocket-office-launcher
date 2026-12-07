package nl.tader.suite

import android.app.Activity
import android.app.AlertDialog
import android.app.Instrumentation
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import nl.tader.network.OfficeTransport
import nl.tader.toolkit.PopupRegistry

/** Isolated emulator fixture only; Android retains the final install confirmation. */
object SprintUpdateChecks {
 fun run(i:Instrumentation,a:Activity,url:String,token:String){
  check(i.targetContext.packageName=="nl.tader.pocketoffice.fixture")
  val prefs=i.targetContext.getSharedPreferences("chat-server",0);val previous=prefs.all.toMap();val wasSuspended=FeedbackSync.suspended;FeedbackSync.suspended=true
  fun ui(block:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it}}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun await(label:String,test:()->Boolean){val end=SystemClock.uptimeMillis()+30000;while(true){var ok=false;ui{ok=test()};if(ok)return;check(SystemClock.uptimeMillis()<end){label};SystemClock.sleep(50)}}
  fun dialog()=PopupRegistry.active().lastOrNull() as? AlertDialog
  try{
   OfficeTransport(i.targetContext).configure(url,token);ui{AppUpdate.show(a);dialog()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick()}
   await("Verified update dialog did not appear"){dialog()?.window?.decorView?.let{root->all(root).filterIsInstance<TextView>().any{it.text.toString().contains("Update beschikbaar")}}==true}
   ui{dialog()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick()}
   val end=SystemClock.uptimeMillis()+15000;var packageName=""
   while(SystemClock.uptimeMillis()<end){packageName=i.uiAutomation.rootInActiveWindow?.packageName?.toString().orEmpty();if(packageName.isNotEmpty()&&packageName!=i.targetContext.packageName)break;SystemClock.sleep(100)}
   check(packageName.isNotEmpty()&&packageName!=i.targetContext.packageName){"Android installer did not appear"}
   SystemClock.sleep(500);val screenshot=i.uiAutomation.takeScreenshot();i.targetContext.openFileOutput("sprint-update-installer.png",0).use{out->screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out)};screenshot.recycle()
  }finally{
   ui{PopupRegistry.active().reversed().forEach{it.dismiss()}}
   prefs.edit().clear().apply{for((key,value) in previous)when(value){is String->putString(key,value);is Boolean->putBoolean(key,value);is Int->putInt(key,value);is Long->putLong(key,value);is Float->putFloat(key,value);is Set<*>->@Suppress("UNCHECKED_CAST") putStringSet(key,value as Set<String>)}}.commit();FeedbackSync.suspended=wasSuspended
  }
 }
}
