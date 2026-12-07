package nl.tader.suite
import android.app.*
import android.content.*
import nl.tader.bridge.Native
import nl.tader.network.OfficeTransport
import nl.tader.toolkit.*
import org.json.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
object OfficeNetworkChecks{
 fun run(i:Instrumentation,a:Activity,url:String,token:String){
  val prefix="office-test-${System.currentTimeMillis()}-"
  val context=object:ContextWrapper(i.targetContext){override fun getSharedPreferences(name:String,mode:Int)=baseContext.getSharedPreferences(prefix+name,mode)}
  val db=File(i.targetContext.filesDir,prefix+"sqlite")
  val transport=OfficeTransport(context);transport.configure(url,token)
  fun request(path:String,body:JSONObject?=null):JSONObject{
   val done=CountDownLatch(1);var value:JSONObject?=null;var error=""
   i.runOnMainSync{transport.request(path,body,{value=it;done.countDown()},{error=it;done.countDown()})}
   check(done.await(40,TimeUnit.SECONDS)){"Network timeout"};check(error.isEmpty()){error};return value!!
  }
  fun call(op:String,extra:JSONObject=JSONObject()):Any{extra.put("op",op).put("db",db.absolutePath);val v=JSONObject(String(Native.request(extra.toString().toByteArray()),Charsets.UTF_8));check(v.getBoolean("ok")){v.optString("error")};return v.get("value")}
  fun sync(protect:JSONArray=JSONArray()):JSONObject{
   repeat(100){val prepared=call("office_prepare",JSONObject().put("peer",url).put("protected",protect))as JSONObject;prepared.put("kinds",JSONArray(listOf("word","sheet","agenda-item","agenda-mark","folder","shortcut")));val response=request("/v1/sync",prepared);val result=call("office_apply",JSONObject().put("response",response).put("protected",protect))as JSONObject;if(!result.optBoolean("again"))return result};error("Sync did not settle")
  }
  fun docs():List<JSONObject>{val v=call("list")as JSONArray;return (0 until v.length()).map{v.getJSONObject(it)}}
  try{
   check(request("/v1/capabilities").getBoolean("officeSync"))
   call("save",JSONObject().put("id",101).put("kind","word").put("title","Android fixture").put("body",JSONObject().put("text","offline initial").put("styles",JSONArray())))
   val first=call("office_prepare",JSONObject().put("peer",url))as JSONObject
   request("/v1/sync",first) // Lost response: replay the same immutable operation after another edit.
   call("save",JSONObject().put("id",101).put("kind","word").put("title","Android fixture").put("body",JSONObject().put("text","offline second").put("styles",JSONArray())))
   val retry=call("office_prepare",JSONObject().put("peer",url))as JSONObject;check(first.getJSONArray("operations").toString()==retry.getJSONArray("operations").toString())
   call("office_apply",JSONObject().put("response",request("/v1/sync",retry)));sync()
   val imported=docs().first{it.optString("kind")=="agenda"};val items=imported.getJSONArray("body");val event=(0 until items.length()).map{items.getJSONObject(it)}.first{it.has("external")};val done=JSONObject(event.toString()).put("done",true)
   call("agenda_put",JSONObject().put("documentId",imported.getLong("id")).put("entry",done).put("baseline",event));sync()
   val doc=docs().first{it.optString("title")=="Server fixture"};val id=doc.getLong("id")
   val edited=request("/v1/sync",JSONObject().put("cursor",0).put("operations",JSONArray().put(JSONObject().put("opId","fixture-server-edit").put("entityId","server-doc").put("kind","word").put("baseRevision",1).put("payload",JSONObject().put("title","Server fixture").put("body",JSONObject().put("text","remote updated").put("styles",JSONArray()))))))
   check(edited.getJSONArray("receipts").getJSONObject(0).getString("status")=="accepted"){edited.toString()}
   val deferred=sync(JSONArray().put(id));check(deferred.getJSONArray("deferredDocuments").length()==1);check(docs().first{it.getLong("id")==id}.getJSONObject("body").getString("text")=="remote initial")
   sync();check(docs().first{it.getLong("id")==id}.getJSONObject("body").getString("text")=="remote updated")
   call("delete",JSONObject().put("id",101));sync();check(docs().none{it.getLong("id")==101L})
   check((call("office_status")as JSONObject).getInt("pending")==0)
  }finally{db.delete();File(db.path+"-wal").delete();File(db.path+"-shm").delete();context.getSharedPreferences("chat-server",0).edit().clear().commit()}
 }
}
