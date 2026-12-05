package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import nl.tader.bridge.Native
import nl.tader.toolkit.EpocActivity
import nl.tader.word.WordApp
import nl.tader.sheet.SheetApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object ContextDocumentChecks {
 fun run(i:Instrumentation,a:Activity){
  check(i.targetContext.packageName=="nl.tader.pocketoffice.fixture")
  fun request(r:JSONObject):Any {r.put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath);val out=JSONObject(String(Native.request(r.toString().toByteArray()),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun create(kind:String,body:JSONObject):JSONObject {val doc=JSONObject().put("kind",kind).put("title","Context fixture $kind").put("body",body);doc.put("id",(request(JSONObject(doc.toString()).put("op","save")) as JSONObject).getLong("id"));return doc}
  fun saved(id:Long):JSONObject {val docs=request(JSONObject().put("op","list")) as JSONArray;return (0 until docs.length()).map{docs.getJSONObject(it)}.first{it.getLong("id")==id}.getJSONObject("body")}
  val host=a as EpocActivity
  fun context():JSONObject {var c:JSONObject?=null;i.runOnMainSync{c=host.captureAgentContext().getJSONObject("context")};return c!!}
  fun base(c:JSONObject,operation:String):JSONObject {val state=c.getJSONObject("localState");return JSONObject().put("operation",operation).put("documentId",c.getJSONObject("refs").getLong("documentId")).put("editorSession",state.getString("editorSession")).put("snapshotHash",state.getString("snapshotHash"))}
  fun editor()=host.activeAgentDocumentEditor()?:error("Missing active editor")
  fun apply(p:JSONObject){val done=CountDownLatch(1);var ok=false;var message="";i.runOnMainSync{check(editor().validateAgentEdit(p)==null);editor().applyAgentEdit(p){v,m->ok=v;message=m;done.countDown()}};check(done.await(15,TimeUnit.SECONDS)){"Save timed out"};check(ok){message}}
  fun views(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList())
  val word=create("word",JSONObject().put("text","A teh sample").put("styles",JSONArray()))
  i.runOnMainSync{host.open(WordApp(word))};i.waitForIdleSync()
  val wc=context();val wp=base(wc,"word.replace").put("start",2).put("end",5).put("before","teh").put("after","the")
  i.runOnMainSync{val edit=views(a.window.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Word tekst"};edit.text.append("!");check(editor().validateAgentEdit(wp)!=null);edit.text.delete(edit.length()-1,edit.length())}
  apply(wp);check(saved(word.getLong("id")).getString("text")=="A the sample")
  val sheet=create("sheet",JSONObject().put("cells",JSONObject().put("A1","old").put("B2","=1+2")).put("formats",JSONObject()))
  i.runOnMainSync{host.open(SheetApp(sheet))};i.waitForIdleSync()
  val sc=context();val sp=base(sc,"sheet.update").put("changes",JSONArray().put(JSONObject().put("cell","A1").put("before","old").put("after","new")).put(JSONObject().put("cell","B2").put("before","=1+2").put("after","=3+4")))
  i.runOnMainSync{check(editor().validateAgentEdit(wp)!=null)}
  apply(sp);val cells=saved(sheet.getLong("id")).getJSONObject("cells");check(cells.getString("A1")=="new"&&cells.getString("B2")=="=3+4")
 }
}
