package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import nl.tader.agenda.AgendaApp
import nl.tader.bridge.Native
import nl.tader.toolkit.EpocActivity
import nl.tader.toolkit.FeedbackContextProvider
import org.json.JSONObject
import java.io.File

object AgendaDocumentChecks {
 fun run(i:Instrumentation,a:Activity){
  val name="qa-agendas-${System.currentTimeMillis()}.sqlite";val file=File(i.targetContext.filesDir,name)
  fun request(r:JSONObject):Any{r.put("db",file.absolutePath);val out=JSONObject(String(Native.request(r.toString().toByteArray()),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  try{
   request(JSONObject("""{"op":"save","kind":"agenda","id":100,"title":"Persoonlijk","body":[]}"""))
   request(JSONObject("""{"op":"office_location_capability","enabled":true}"""))
   request(JSONObject("""{"op":"office_apply","response":{"receipts":[],"changes":[],"cursor":0,"hasMore":false}}"""))
   request(JSONObject("""{"op":"save","kind":"agenda","id":200,"title":"Werk","body":[]}"""))
   i.runOnMainSync{(a as EpocActivity).open(AgendaApp(name,200))};i.waitForIdleSync()
   val end=SystemClock.uptimeMillis()+6000;var id=0L
   do{i.runOnMainSync{id=all(a.window.decorView).filterIsInstance<FeedbackContextProvider>().mapNotNull{it.feedbackContext().optLong("documentId").takeIf{n->n!=0L}}.firstOrNull()?:0L};if(id!=200L)SystemClock.sleep(60)}while(id!=200L&&SystemClock.uptimeMillis()<end)
   check(id==200L){"Selected agenda was not opened: $id"}
  }finally{
   i.runOnMainSync{(a as EpocActivity).activate("System")};i.waitForIdleSync()
   for(suffix in listOf("","-wal","-shm"))File(file.path+suffix).delete()
  }
 }
}
