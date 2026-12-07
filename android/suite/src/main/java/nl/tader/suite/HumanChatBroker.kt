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
 private fun caller(){val ctx=requireNotNull(context);val pm=ctx.packageManager;val uid=Binder.getCallingUid();check(pm.getPackagesForUid(uid)?.toSet()==setOf(HumanChatProtocol.CHAT)&&pm.getPackageUid(HumanChatProtocol.CHAT,0)==uid){"chat_caller_denied"};check(pm.checkSignatures(ctx.packageName,HumanChatProtocol.CHAT)==PackageManager.SIGNATURE_MATCH){"chat_caller_denied"};ctx.enforceCallingPermission(HumanChatProtocol.PERMISSION,"Human Chat permission required")}
 override fun call(method:String,arg:String?,extras:Bundle?):Bundle {
  caller();var session:HumanBrokerSession?=null
  return Bundle().apply{putInt("protocol",HumanChatProtocol.VERSION);try{
   require(extras?.getInt("protocol")==HumanChatProtocol.VERSION){"chat_protocol_mismatch"};require(arg==null){"chat_invalid_request"}
   val op=Operation.valueOf(method);val raw=extras.getString("payload").orEmpty();require(raw.toByteArray(Charsets.UTF_8).size<=HumanChatProtocol.MAX_BYTES){"chat_request_too_large"}
   val args=JSONObject(raw);HumanChatProtocol.validate(op,args)
   session=HumanBrokerSession(requireNotNull(context));val result=session!!.execute(op,args,extras.getString("binding").orEmpty()).toString()
   check(result.toByteArray(Charsets.UTF_8).size<=HumanChatProtocol.MAX_BYTES){"chat_reply_too_large"};putString("payload",result)
  }catch(e:Exception){val code=e.message?.takeIf{it.matches(Regex("(?:chat|server)_[a-z0-9_]{1,80}"))}?:"chat_operation_failed";putString("error",code);putString("delivery",humanFailureDelivery(session?.writeAdmitted==true))}}
 }
 override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor?=throw UnsupportedOperationException()
 override fun getType(uri:Uri):String?=null
 override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
 override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
 override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}

internal fun humanFailureDelivery(admitted:Boolean)=if(admitted)"UNKNOWN"else "NOT_DISPATCHED"

/** Internal test seam. This is never exposed through IPC. */
internal interface HumanBrokerBackend {
 val configured:Boolean;val binding:String;val server:String
 fun request(expected:String,path:String,body:JSONObject?,admit:()->Unit):JSONObject
 fun expectDataset(identity:JSONObject){}
 fun expectSource(source:JSONObject){}
 fun proof(identity:JSONObject):JSONObject
 fun admit(expected:String,authorization:()->Unit)
}
internal class CoreHumanBackend(private val context:Context):HumanBrokerBackend {
 private val transport=OfficeTransport(context)
 private var conditions=emptyMap<String,String>()
 override val configured get()=transport.configured();override val binding get()=transport.bindingKey();override val server get()=transport.url()
 override fun request(expected:String,path:String,body:JSONObject?,admit:()->Unit)=transport.exchangeBound(expected,path,body,admit,conditions)
 override fun expectDataset(identity:JSONObject){conditions=mapOf("X-Pocket-Dataset" to identity.getString("datasetId"),"X-Pocket-Generation" to identity.getString("generation"))}
 override fun expectSource(source:JSONObject){conditions=conditions+mapOf("X-Pocket-Human-Source" to source.getString("id"),"X-Pocket-Human-Connection" to source.getString("connectionId"))}
 override fun admit(expected:String,authorization:()->Unit)=transport.withBindingKey(expected,authorization)
 override fun proof(identity:JSONObject):JSONObject {
  val done=java.util.concurrent.CountDownLatch(1);var result:JSONObject?=null
  Handler(Looper.getMainLooper()).post{nl.tader.bridge.Engine(context).call(JSONObject().put("op","office_dataset_check").put("peer",server).put("identity",identity),{result=it as? JSONObject;done.countDown()},{done.countDown()})}
  check(done.await(10,java.util.concurrent.TimeUnit.SECONDS)){"chat_core_busy"};return result?:error("chat_dataset_unavailable")
 }
}

internal object HumanBrokerProjection {
 fun fields(value:JSONObject,vararg keys:String)=JSONObject().apply{keys.forEach{if(value.has(it))put(it,value.get(it))}}
 fun conversation(value:JSONObject)=fields(value,"id","title","sourceLabel","kind","sourceId","connectionId","enabled","canSend","contract","conversationKind","updatedAt")
 fun page(value:JSONObject,key:String,project:(JSONObject)->JSONObject):JSONObject {val rows=value.getJSONArray(key);return JSONObject().put(key,JSONArray((0 until rows.length()).map{project(rows.getJSONObject(it))})).apply{value.optString("nextCursor").takeUnless{it.isEmpty()||it=="null"}?.let{put("nextCursor",it)}}}
 fun receipt(value:JSONObject,expected:String?=null):JSONObject {
  val op=value.getString("opId");java.util.UUID.fromString(op);check(expected==null||expected==op){"chat_receipt_invalid"}
  val status=value.getString("status");check(status in setOf("accepted","rejected","uncertain")){"chat_receipt_invalid"}
  return JSONObject().put("opId",op).put("status",status).apply{
   (value.opt("resourceId") as? String)?.let{check(it.length<=512){"chat_receipt_invalid"};put("resourceId",it)}
   (value.opt("code") as? String)?.let{put("code",if(it in setOf("invalid_request","permission_denied","unsupported","rate_limited","not_found","unavailable","delivery_uncertain"))it else "operation_failed")}
  }
 }
 fun message(value:JSONObject)=fields(value,"id","text","author","isOwn","created","threadId","contentState","contentType").apply{value.optJSONArray("reactions")?.let{rows->put("reactions",JSONArray((0 until rows.length()).map{fields(rows.getJSONObject(it),"emoji","count","me")}))}}
}
internal object HumanThreadPolicy {
 fun validate(args:JSONObject,top:JSONArray,threadRows:JSONArray?) {
  fun rows(a:JSONArray)=(0 until a.length()).map{a.getJSONObject(it)}
  fun id(v:JSONObject,key:String)=if(v.isNull(key))""else v.optString(key)
  val thread=id(args,"threadId");val topRows=rows(top)
  if(thread.isNotEmpty())check(topRows.any{it.optString("id")==thread||id(it,"threadId")==thread}){"chat_target_not_in_recent_history"}
  val selected=if(thread.isEmpty())topRows else rows(threadRows?:JSONArray())+topRows.filter{it.optString("id")==thread}
  for(key in listOf("replyToId","messageId")){val target=args.optString(key);if(target.isEmpty())continue
   check(selected.any{it.optString("id")==target&&(if(thread.isEmpty())id(it,"threadId").isEmpty()else id(it,"threadId")==thread||it.optString("id")==thread)}){"chat_thread_target_mismatch"}
  }
 }
}

/** All routes are built from typed operations and authenticated human identities. */
internal class HumanBrokerSession(private val context:Context,private val backend:HumanBrokerBackend=CoreHumanBackend(context)) {
 var writeAdmitted=false;private set
 fun execute(op:Operation,a:JSONObject,expected:String):JSONObject {
  check(backend.configured){"chat_core_not_configured"};val key=backend.binding;val grant=HumanChatAccess.snapshot(context,key)
  fun authorize(write:Boolean=false){backend.admit(key){HumanChatAccess.admit(context,grant,backend.binding){if(write)writeAdmitted=true}}}
  fun request(path:String,body:JSONObject?=null)=backend.request(key,path,body){authorize(body!=null)}
  val capabilities=request("/v1/capabilities");check(capabilities.optInt("humanChatBrokerProtocol")==1){"chat_server_update_required"}
  val raw=capabilities.optJSONObject("dataset")?:error("chat_dataset_unavailable")
  val identity=JSONObject().put("datasetId",raw.getString("datasetId")).put("generation",raw.getString("generation"));java.util.UUID.fromString(identity.getString("datasetId"));java.util.UUID.fromString(identity.getString("generation"))
  val proof=backend.proof(identity);check(proof.has("reviewRequired")&&!proof.getBoolean("reviewRequired")){"chat_dataset_needs_review"};authorize();backend.expectDataset(identity)
  val binding=hash(key+"\u0000"+grant.revision+"\u0000"+identity.toString())
  if(op==Operation.BOOTSTRAP)return JSONObject().put("binding",binding).put("server",backend.server).put("dataset",identity)
  check(expected==binding){"chat_binding_changed"}
  val inventory=request("/v1/chat/sources").getJSONArray("sources")
  val sources=(0 until inventory.length()).map{inventory.getJSONObject(it)}.filter{it.optString("kind")=="human"}.associateBy{it.getString("id")}
  fun source(id:String,writable:Boolean=false,requireEnabled:Boolean=false):JSONObject {val s=sources[id]?:error("chat_source_denied");check((!writable&&!requireEnabled||s.optBoolean("enabled",true))&&(!writable||s.optBoolean("canSend"))){"chat_source_unavailable"};return s}
  fun human(c:JSONObject):JSONObject{check(c.optString("kind")=="human"){"chat_conversation_denied"};val s=source(c.optString("sourceId"));check(c.optString("connectionId")==s.optString("connectionId")){"chat_conversation_denied"};return JSONObject(c.toString()).apply{if(!s.optBoolean("enabled",true)){put("enabled",false);put("canSend",false)}}}
  fun sourceProjection(s:JSONObject)=HumanBrokerProjection.fields(s,"id","label","kind","connectionId","contract","enabled","canSend")
  if(op==Operation.SOURCES)return JSONObject().put("sources",JSONArray(sources.values.map(::sourceProjection)))
  if(op==Operation.STATE){val state=request("/v1/live/state");val connections=sources.values.map{it.optString("connectionId")}.toSet();val rows=state.optJSONArray("sources")?:JSONArray();return JSONObject().put("sources",JSONArray((0 until rows.length()).map{rows.getJSONObject(it)}.filter{it.optString("connectionId") in connections}.map{HumanBrokerProjection.fields(it,"connectionId","status","nextAllowed")})).put("upstream",state.optJSONObject("upstream")?.let{HumanBrokerProjection.fields(it,"status","nextAllowed")}?:JSONObject()).put("protocol",1)}
  if(op==Operation.CONVERSATIONS){val page=request("/v1/chat/human-conversations"+query(a,"cursor" to "before"));return HumanBrokerProjection.page(page,"conversations"){HumanBrokerProjection.conversation(human(it))}}
  if(op==Operation.DISCOVER){val id=a.getString("sourceId");backend.expectSource(source(id,requireEnabled=true));val page=request("/v1/chat/sources/${segment(id)}/conversations"+query(a,"cursor" to "cursor"));return HumanBrokerProjection.page(page,"conversations"){check(it.optString("sourceId")==id){"chat_source_denied"};HumanBrokerProjection.conversation(human(it))}}
  if(op==Operation.OPEN){backend.expectSource(source(a.getString("sourceId"),true));val c=request("/v1/chat/conversations",a);check(c.optString("sourceId")==a.getString("sourceId")){"chat_source_denied"};return HumanBrokerProjection.conversation(human(c))}
  val id=a.optString("conversationId")
  if(op==Operation.ACTIVE&&id.isEmpty())return HumanBrokerProjection.fields(request("/v1/chat/active",a),"accepted")
  val c=human(try{request("/v1/chat/human-conversations/${segment(id)}")}catch(e:Exception){if(e.message=="server_http_404")error("chat_conversation_denied")else throw e});check(c.optString("id")==id){"chat_conversation_denied"}
  backend.expectSource(source(c.getString("sourceId"),op in setOf(Operation.SEND,Operation.REACT),requireEnabled=true));if(op in setOf(Operation.SEND,Operation.REACT))check(c.optBoolean("canSend")&&c.optBoolean("enabled",true)){"chat_conversation_read_only"}
  val base="/v1/chat/conversations/${segment(id)}"
  if(listOf("threadId","replyToId","messageId").any{a.optString(it).isNotEmpty()}){
   val top=request("$base/messages").getJSONArray("messages")
   HumanThreadPolicy.validate(HumanBrokerProjection.fields(a,"threadId"),top,null)
   val threadRows=if(a.optString("threadId").isNotEmpty())request("$base/messages"+query(a,"threadId" to "threadId")).getJSONArray("messages")else null
   HumanThreadPolicy.validate(a,top,threadRows)
  }
  return when(op){
   Operation.HISTORY->HumanBrokerProjection.page(request("$base/messages"+query(a,"threadId" to "threadId","cursor" to "cursor")),"messages",HumanBrokerProjection::message)
   Operation.SEND->HumanBrokerProjection.receipt(request("/v1/chat/messages",a),a.getString("opId"))
   Operation.REACTION_CAPABILITY->HumanBrokerProjection.fields(request("$base/reaction-capability"),"available")
   Operation.REACT->HumanBrokerProjection.receipt(request("/v1/chat/reactions",HumanBrokerProjection.fields(a,"opId","conversationId","messageId","emoji","remove")),a.getString("opId"))
   Operation.ACTIVE->HumanBrokerProjection.fields(request("/v1/chat/active",a),"accepted")
   else->error("chat_operation_denied")
  }
 }
 private fun segment(value:String)=Uri.encode(value)
 private fun query(a:JSONObject,vararg names:Pair<String,String>)=names.mapNotNull{(from,to)->a.optString(from).takeIf{it.isNotEmpty()&&it!="null"}?.let{Uri.encode(to)+"="+Uri.encode(it)}}.joinToString("&").let{if(it.isEmpty())""else "?$it"}
 private fun hash(value:String)=MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt()and 255)}
}
