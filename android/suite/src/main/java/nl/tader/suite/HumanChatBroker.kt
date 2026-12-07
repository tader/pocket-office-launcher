package nl.tader.suite

import android.content.*
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.*
import nl.tader.handoff.HumanChatProtocol
import nl.tader.handoff.HumanChatProtocol.Operation
import nl.tader.network.OfficeTransport
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Signature protection is supplemented with exact UID/package checks; siblings get no access. */
class HumanChatBroker:ContentProvider() {
 override fun onCreate()=true
 private fun caller() {
  val ctx=requireNotNull(context);val pm=ctx.packageManager;val uid=Binder.getCallingUid()
  val packages=pm.getPackagesForUid(uid)?.toSet().orEmpty()
  check(packages==setOf(HumanChatProtocol.CHAT)&&pm.getPackageUid(HumanChatProtocol.CHAT,0)==uid){"chat_caller_denied"}
  check(pm.checkSignatures(ctx.packageName,HumanChatProtocol.CHAT)==PackageManager.SIGNATURE_MATCH){"chat_caller_denied"}
  ctx.enforceCallingPermission(HumanChatProtocol.PERMISSION,"Human Chat permission required")
 }
 override fun call(method:String,arg:String?,extras:Bundle?):Bundle {
  caller()
  return Bundle().apply{
   putInt("protocol",HumanChatProtocol.VERSION)
   try {
    require(extras?.getInt("protocol")==HumanChatProtocol.VERSION){"chat_protocol_mismatch"}
    require(arg==null){"chat_invalid_request"}
    val op=Operation.valueOf(method);val raw=extras.getString("payload").orEmpty()
    require(raw.toByteArray(Charsets.UTF_8).size<=HumanChatProtocol.MAX_BYTES){"chat_request_too_large"}
    val args=JSONObject(raw);HumanChatProtocol.validate(op,args)
    val result=HumanBrokerSession(requireNotNull(context)).execute(op,args,extras.getString("binding").orEmpty())
    val payload=result.toString();check(payload.toByteArray(Charsets.UTF_8).size<=HumanChatProtocol.MAX_BYTES){"chat_reply_too_large"}
    putString("payload",payload)
   }catch(e:Exception){putString("error",e.message?.takeIf{it.matches(Regex("(?:chat|server)_[a-z0-9_]{1,80}"))}?:"chat_operation_failed")}
  }
 }
 override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor?=throw UnsupportedOperationException()
 override fun getType(uri:Uri):String?=null
 override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
 override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
 override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}

/** All routes are built here from typed operations and authenticated human identities. */
internal class HumanBrokerSession(private val context:Context) {
 private val transport=OfficeTransport(context)
 fun execute(op:Operation,a:JSONObject,expected:String):JSONObject {
  check(transport.configured()){"chat_core_not_configured"}
  val key=transport.bindingKey()
  check(context.getSharedPreferences("human-chat-access",0).getString("approved",null)==key){"chat_setup_required"}
  val capabilities=transport.exchangeBound(key,"/v1/capabilities")
  val dataset=capabilities.optJSONObject("dataset")?:error("chat_dataset_unavailable")
  val identity=JSONObject().put("datasetId",dataset.getString("datasetId")).put("generation",dataset.getString("generation"))
  java.util.UUID.fromString(identity.getString("datasetId"));java.util.UUID.fromString(identity.getString("generation"))
  // Native Office sync owns dataset enrollment. Refuse an unreviewed restored binding.
  val proof=datasetProof(transport.url(),identity)
  check(proof.has("reviewRequired")&&!proof.getBoolean("reviewRequired")){"chat_dataset_needs_review"}
  val binding=hash(key+"\u0000"+identity.toString())
  if(op==Operation.BOOTSTRAP)return JSONObject().put("binding",binding).put("server",transport.url()).put("dataset",identity)
  check(expected==binding){"chat_binding_changed"}
  fun request(path:String,body:JSONObject?=null)=transport.exchangeBound(key,path,body)
  val inventory=request("/v1/chat/sources").getJSONArray("sources")
  val sources=(0 until inventory.length()).map{inventory.getJSONObject(it)}.filter{it.optString("kind")=="human"}.associateBy{it.getString("id")}
  fun source(id:String,writable:Boolean=false):JSONObject {val s=sources[id]?:error("chat_source_denied");check(s.optBoolean("enabled",true)&&(!writable||s.optBoolean("canSend"))){"chat_source_unavailable"};return s}
  fun safeSource(s:JSONObject)=project(s,listOf("id","label","kind","connectionId","contract","enabled","canSend"))
  if(op==Operation.SOURCES)return JSONObject().put("sources",JSONArray(sources.values.map(::safeSource)))
  if(op==Operation.DISCOVER){val id=a.getString("sourceId");source(id);val page=request("/v1/chat/sources/${segment(id)}/conversations"+query(a,"cursor"));val rows=page.getJSONArray("conversations");for(i in 0 until rows.length())check(rows.getJSONObject(i).optString("sourceId")==id&&rows.getJSONObject(i).optString("kind")=="human"){"chat_source_denied"};return page}
  if(op==Operation.OPEN){source(a.getString("sourceId"),true);val c=request("/v1/chat/conversations",a);check(c.optString("sourceId")==a.getString("sourceId")&&c.optString("kind")=="human"){"chat_source_denied"};return c}
  val all=request("/v1/chat/conversations").getJSONArray("conversations")
  val conversations=(0 until all.length()).map{all.getJSONObject(it)}.filter{it.optString("kind")=="human"&&it.optString("sourceId") in sources}.associateBy{it.getString("id")}
  if(op==Operation.CONVERSATIONS)return JSONObject().put("conversations",JSONArray(conversations.values.toList()))
  if(op==Operation.STATE){val state=request("/v1/live/state");val connections=sources.values.map{it.optString("connectionId")}.toSet();val rows=state.optJSONArray("sources")?:JSONArray();return JSONObject().put("sources",JSONArray((0 until rows.length()).map{rows.getJSONObject(it)}.filter{it.optString("connectionId") in connections}.map{project(it,listOf("connectionId","status","nextAllowed"))})).put("upstream",state.optJSONObject("upstream")?.let{project(it,listOf("status","nextAllowed"))}?:JSONObject()).put("protocol",1)}
  val id=a.optString("conversationId")
  if(op==Operation.ACTIVE&&id.isEmpty())return request("/v1/chat/active",a)
  val c=conversations[id]?:error("chat_conversation_denied")
  source(c.getString("sourceId"),op in setOf(Operation.SEND,Operation.REACT))
  if(op in setOf(Operation.SEND,Operation.REACT))check(c.optBoolean("canSend")&&c.optBoolean("enabled",true)){"chat_conversation_read_only"}
  val base="/v1/chat/conversations/${segment(id)}"
  // Validate thread/reply/message targets against authoritative pages for this human conversation.
  val targets=listOf("threadId","replyToId","messageId").mapNotNull{a.optString(it).takeIf(String::isNotEmpty)}
  if(targets.isNotEmpty()){
   val messages=request("$base/messages").getJSONArray("messages")
   val known=(0 until messages.length()).flatMap{n->val m=messages.getJSONObject(n);listOf(m.getString("id"),m.optString("threadId"))}.filter(String::isNotEmpty).toSet()
   check(targets.all{it in known}){"chat_target_not_in_recent_history"}
  }
  return when(op){
   Operation.HISTORY->request("$base/messages"+query(a,"threadId","cursor"))
   Operation.SEND->request("/v1/chat/messages",a)
   Operation.REACTION_CAPABILITY->request("$base/reaction-capability")
   Operation.REACT->request("/v1/chat/reactions",a)
   Operation.ACTIVE->request("/v1/chat/active",a)
   else->error("chat_operation_denied")
  }
 }
 private fun datasetProof(peer:String,identity:JSONObject):JSONObject {
  val done=java.util.concurrent.CountDownLatch(1);var result:JSONObject?=null
  Handler(Looper.getMainLooper()).post{nl.tader.bridge.Engine(context).call(JSONObject().put("op","office_dataset_check").put("peer",peer).put("identity",identity),{result=it as? JSONObject;done.countDown()},{done.countDown()})}
  check(done.await(10,java.util.concurrent.TimeUnit.SECONDS)){"chat_core_busy"}
  return result?:error("chat_dataset_unavailable")
 }
 private fun segment(value:String)=Uri.encode(value)
 private fun query(a:JSONObject,vararg names:String)=names.mapNotNull{key->a.optString(key).takeIf(String::isNotEmpty)?.let{Uri.encode(key)+"="+Uri.encode(it)}}.joinToString("&").let{if(it.isEmpty())""else "?$it"}
 private fun project(value:JSONObject,keys:List<String>)=JSONObject().apply{keys.forEach{if(value.has(it))put(it,value.get(it))}}
 private fun hash(value:String)=MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt()and 255)}
}
