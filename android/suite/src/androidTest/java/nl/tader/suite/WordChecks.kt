package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.style.*
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import nl.tader.bridge.Native
import nl.tader.toolkit.EpocActivity
import nl.tader.word.WordApp
import org.json.*
import java.io.File

object WordChecks {
 fun run(i:Instrumentation,a:Activity){
  fun request(r:JSONObject):Any{r.put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath);val out=JSONObject(String(Native.request(r.toString().toByteArray(Charsets.UTF_8)),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun nodes(n:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> = if(n==null)emptyList()else listOf(n)+(0 until n.childCount).flatMap{nodes(n.getChild(it))}
  fun ui(test:()->Boolean):Boolean{var value=false;i.runOnMainSync{value=test()};return value}
  fun await(what:String,test:()->Boolean){val end=SystemClock.uptimeMillis()+6000;while(!test()){check(SystemClock.uptimeMillis()<end){what};SystemClock.sleep(60);i.waitForIdleSync()}}
  fun key(code:Int,meta:Int=0){AltPacing.gap(code);val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,0,code,0,meta));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),1,code,0,meta));i.waitForIdleSync()}
  fun editor()=all(a.window.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Word tekst"}
  fun tool(name:String){i.runOnMainSync{all(a.window.decorView).first{it.contentDescription==name}.performClick()};i.waitForIdleSync()}
  fun dialogChoice(label:String){fun node()=nodes(i.uiAutomation.rootInActiveWindow).firstOrNull{it.text?.toString()==label&&it.className?.toString()!="android.widget.EditText"}
   await("Missing $label"){node()!=null};check(node()!!.performAction(AccessibilityNodeInfo.ACTION_CLICK));i.waitForIdleSync()
  }
  fun shot(name:String){i.waitForIdleSync();SystemClock.sleep(250);val b=i.uiAutomation.takeScreenshot()?:error("Screenshot");File(i.targetContext.filesDir,"qa-$name.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
  val text="Hello, world!\n\nDit is tekst.\nTweede alinea."
  val doc=JSONObject().put("kind","word").put("title","QA-Word-${System.currentTimeMillis()}").put("body",JSONObject().put("text",text).put("styles",JSONArray().put(JSONObject().put("start",0).put("end",13).put("style",Typeface.BOLD))))
  val id=(request(JSONObject(doc.toString()).put("op","save")) as JSONObject).getLong("id");doc.put("id",id)
  fun saved():JSONObject{val docs=request(JSONObject().put("op","list")) as JSONArray;return (0 until docs.length()).map{docs.getJSONObject(it)}.first{it.getLong("id")==id}}
  var failed=false
  try{
   i.runOnMainSync{(a as EpocActivity).open(WordApp(doc))};i.waitForIdleSync()
   await("Word not shown"){ui{editor().text.toString()==text}}
   check(ui{editor().text.getSpans(0,13,StyleSpan::class.java).any{it.style and Typeface.BOLD!=0}}){"Legacy bold lost"}
   shot("word-editor")
   val start=text.indexOf("tekst");i.runOnMainSync{editor().setSelection(start,start+5)}
   key(KeyEvent.KEYCODE_B,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   key(KeyEvent.KEYCODE_I,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   key(KeyEvent.KEYCODE_U,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   tool("Lettertype");dialogChoice("Mono")
   tool("Lettergrootte");dialogChoice("18 pt")
   tool("Uitlijning");dialogChoice("Midden")
   key(KeyEvent.KEYCODE_S,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   await("Rich formatting not saved"){val styles=saved().getJSONObject("body").getJSONArray("styles");(0 until styles.length()).map{styles.getJSONObject(it).optString("type")}.containsAll(listOf("underline","font","size","alignment"))}
   check(ui{val e=editor().text;e.getSpans(start,start+5,StyleSpan::class.java).any{it.style and Typeface.BOLD!=0}&&e.getSpans(start,start+5,StyleSpan::class.java).any{it.style and Typeface.ITALIC!=0}&&e.getSpans(start,start+5,UnderlineSpan::class.java).isNotEmpty()})
   i.runOnMainSync{editor().setSelection(editor().length())};tool("Opsomming")
   // Toggle typing bold on/off without changing previously typed text.
   key(KeyEvent.KEYCODE_B,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);i.sendStringSync(" Vet")
   key(KeyEvent.KEYCODE_B,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);i.sendStringSync(" normaal")
   key(KeyEvent.KEYCODE_S,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   await("Typing or save failed"){saved().getJSONObject("body").getString("text")==text+" Vet normaal"}
   check(ui{val e=editor().text;val a0=text.length+1;val b0=text.length+6;e.getSpans(a0,a0+2,StyleSpan::class.java).any{it.style and Typeface.BOLD!=0}&&e.getSpans(b0,b0+3,StyleSpan::class.java).none{it.style and Typeface.BOLD!=0&&e.getSpanEnd(it)>b0}}){"Typing style toggle failed"}
   key(KeyEvent.KEYCODE_U,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);i.sendStringSync(" u")
   key(KeyEvent.KEYCODE_U,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);i.sendStringSync(" n")
   key(KeyEvent.KEYCODE_U,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);i.sendStringSync(" u2")
   key(KeyEvent.KEYCODE_S,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   await("Underline typing toggle failed"){saved().getJSONObject("body").getString("text")==text+" Vet normaal u n u2"}
   check(ui{val e=editor().text;val end=e.length;e.getSpans(end-2,end,UnderlineSpan::class.java).isNotEmpty()&&e.getSpans(end-5,end-4,UnderlineSpan::class.java).isEmpty()})
   val stored=saved();i.runOnMainSync{(a as EpocActivity).open(WordApp(stored))};i.waitForIdleSync()
   await("Reload lost text"){ui{editor().text.toString()==text+" Vet normaal u n u2"}}
   check(ui{val e=editor().text;e.getSpans(start,start+5,TypefaceSpan::class.java).any{it.family=="monospace"}&&e.getSpans(start,start+5,AbsoluteSizeSpan::class.java).any{it.size==18}&&e.getSpans(start,start+5,UnderlineSpan::class.java).isNotEmpty()&&e.getSpans(0,e.length,BulletSpan::class.java).isNotEmpty()}){"Reload lost rich formatting"}
   i.runOnMainSync{editor().setSelection(start,start+5)};shot("word-formatted")
  }catch(e:Throwable){failed=true;shot("word-failed");throw e}finally{
   // The fixture leaked even on PASS: the Word editor stayed cached in the activity's sessions and a later
   // flush re-saved it after the delete. So: flush, then drop the cached editor, drain the engine queue
   // (a save's callback can enqueue an office_flush), delete, and verify the fixture stays gone.
   i.runOnMainSync{val e=a as EpocActivity;e.activate("System");e.flushDocuments();e.releaseInactiveEditors()};i.waitForIdleSync()
   fun drain(){repeat(2){val done=java.util.concurrent.CountDownLatch(1)
    nl.tader.bridge.Engine(i.targetContext).call(JSONObject().put("op","list"),{done.countDown()},{done.countDown()})
    check(done.await(10,java.util.concurrent.TimeUnit.SECONDS)){"Word fixture flush did not settle"};i.waitForIdleSync()}}
   fun leftovers():List<JSONObject>{val docs=request(JSONObject().put("op","list"))as JSONArray
    return (0 until docs.length()).map{docs.getJSONObject(it)}.filter{d->d.optLong("id")==id||(d.optString("kind")=="word"&&d.optString("title").startsWith(doc.getString("title")))}}
   drain()
   var rest=leftovers()
   for(round in 0 until 5){if(rest.isEmpty())break
    rest.forEach{d->request(JSONObject().put("op","delete").put("id",d.getLong("id")))}
    drain();SystemClock.sleep(500);i.waitForIdleSync();drain();rest=leftovers()}
   // Settle once more: a late save would re-create the document here.
   SystemClock.sleep(1000);i.runOnMainSync{(a as EpocActivity).flushDocuments()};drain();rest=leftovers()
   if(rest.isNotEmpty()&&!failed)error("Word fixture leaked: "+rest.joinToString{"${it.optLong("id")}:${it.optString("title")}"})
  }
 }
}
