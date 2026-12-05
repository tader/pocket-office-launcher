package nl.tader.suite
import android.app.*
import android.os.SystemClock
import android.view.*
import nl.tader.toolkit.*
import nl.tader.bridge.Native
import org.json.JSONObject
import java.io.File
object ZoomChecks{
 fun run(i:Instrumentation,a:Activity){
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  // Per-document snapshot. Provider-synced agenda entries ("external") are left out: live calendar sync may rewrite them
  // at any moment, which is not a zoom side effect. Everything local (Word, Sheet, own agenda entries) must stay identical.
  fun docs():Map<Long,String>{val list=JSONObject(String(Native.request(JSONObject().put("op","list").put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath).toString().toByteArray()),Charsets.UTF_8)).getJSONArray("value")
   return (0 until list.length()).map{list.getJSONObject(it)}.associate{d->
    val body=d.opt("body");val local=if(d.optString("kind")=="agenda"&&body is org.json.JSONArray)org.json.JSONArray((0 until body.length()).map{body.get(it)}.filter{(it as? JSONObject)?.has("external")!=true})else body
    d.getLong("id") to JSONObject().put("kind",d.optString("kind")).put("title",d.optString("title")).put("body",local).toString()}}
  fun key(k:Int){AltPacing.gap(k);val t=SystemClock.uptimeMillis();val m=KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON;i.sendKeySync(KeyEvent(t,t,0,k,0,m));i.sendKeySync(KeyEvent(t,SystemClock.uptimeMillis(),1,k,0,m));i.waitForIdleSync();SystemClock.sleep(80)}
  val original=docs()
  for(name in listOf("System","Agenda","Word","Sheet")){
   i.runOnMainSync{(a as EpocActivity).activate(name)};i.waitForIdleSync();SystemClock.sleep(200)
   var zoom:ContentZoom?=null;var baseWidth=0;var old=1f
   i.runOnMainSync{zoom=all(a.window.decorView).filterIsInstance<ContentZoom>().first();old=zoom!!.value();zoom!!.setZoom(1f)}
   i.waitForIdleSync();SystemClock.sleep(100);i.runOnMainSync{baseWidth=zoom!!.getChildAt(0).width}
   key(KeyEvent.KEYCODE_EQUALS);var ok=false;i.runOnMainSync{ok=zoom!!.value()>1&&zoom!!.getChildAt(0).width<baseWidth};check(ok){"Zoom in failed: $name"}
   key(KeyEvent.KEYCODE_0);i.runOnMainSync{ok=zoom!!.value()==1f};check(ok)
   i.runOnMainSync{zoom!!.setZoom(2f)};i.waitForIdleSync();SystemClock.sleep(150)
   val b=i.uiAutomation.takeScreenshot()!!;File(i.targetContext.filesDir,"qa-zoom-${name.lowercase()}.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()
   i.runOnMainSync{zoom!!.setZoom(old)}
  }
  val after=docs();val changed=(original.keys+after.keys).filter{original[it]!=after[it]}
  check(changed.isEmpty()){"Zoom modified documents: "+changed.joinToString{id->"$id "+(JSONObject(after[id]?:original[id]!!).optString("title"))+(if(id !in original)" (new)" else if(id !in after)" (gone)" else "")}}
 }
}
