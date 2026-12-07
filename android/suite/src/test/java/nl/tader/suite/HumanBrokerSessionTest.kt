package nl.tader.suite

import android.content.Context
import nl.tader.handoff.HumanChatProtocol.Operation
import org.json.*
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class HumanBrokerSessionTest {
 private val context get()=RuntimeEnvironment.getApplication() as Context
 private inner class Backend:HumanBrokerBackend {
  override val configured=true;override var binding="credential";override val server="https://fixture.invalid"
  var writes=0;var revokeBeforeSend=false;var sourceEnabled=true;var missing=false;var failAfterWrite=false;var top=JSONArray();var selected:JSONObject?=null
  override fun expectSource(source:JSONObject){selected=source}
  val paths=mutableListOf<String>()
  private val identity=JSONObject().put("datasetId","b106ad1c-f756-4cc7-937b-1ecb7ea80873").put("generation","d579e407-01f7-44b9-848e-4e16ddf0c95d")
  override fun proof(identity:JSONObject)=JSONObject().put("reviewRequired",false)
  override fun admit(expected:String,authorization:()->Unit){check(expected==binding);authorization()}
  override fun request(expected:String,path:String,body:JSONObject?,admit:()->Unit):JSONObject {
   paths+=path;if(path=="/v1/chat/messages"&&revokeBeforeSend)HumanChatAccess.revoke(context)
   admit()
   return when(path){
    "/v1/capabilities"->JSONObject().put("dataset",identity).put("humanChatBrokerProtocol",1)
    "/v1/chat/sources"->JSONObject().put("sources",JSONArray().put(JSONObject().put("id","h").put("kind","human").put("connectionId","c").put("enabled",sourceEnabled).put("canSend",true)).put(JSONObject().put("id","h2").put("kind","human").put("connectionId","c2").put("enabled",true).put("canSend",true)))
    "/v1/chat/human-conversations"->JSONObject().put("conversations",JSONArray().put(JSONObject().put("id","c").put("sourceId","h").put("kind","human").put("connectionId","c")).put(JSONObject().put("id","c2").put("sourceId","h2").put("kind","human").put("connectionId","c2")))
    "/v1/chat/human-conversations/c"->if(missing)error("server_http_404")else JSONObject().put("id","c").put("sourceId","h").put("kind","human").put("connectionId","c").put("canSend",true)
    "/v1/chat/conversations/c/messages"->JSONObject().put("messages",top)
    "/v1/live/state"->JSONObject().put("sources",JSONArray()).put("upstream",JSONObject().put("status","ready").put("privateExtra","keep in Core"))
    "/v1/chat/messages","/v1/chat/reactions"->{writes++;if(failAfterWrite)error("server_http_400");JSONObject().put("opId",body!!.getString("opId")).put("status","accepted").put("privateExtra","keep in Core")}
    else->error("Unexpected route $path; the full mixed directory must not be fetched")
   }
  }
 }
 private fun initialized(backend:Backend):String{HumanChatAccess.approve(context,backend.binding,backend.binding);return HumanBrokerSession(context,backend).execute(Operation.BOOTSTRAP,JSONObject(),"").getString("binding")}
 private fun send()=JSONObject().put("conversationId","c").put("opId","b704227b-7f64-4840-947a-ad7f26ad08f3").put("text","Synthetic message")
 @Test fun scopedHistoryStateAndSendNeverFetchTheFullMixedDirectory(){val backend=Backend();val binding=initialized(backend);for(op in listOf(Operation.STATE,Operation.HISTORY,Operation.SEND)){val result=HumanBrokerSession(context,backend).execute(op,if(op==Operation.SEND)send()else JSONObject().put("conversationId","c"),binding);assertFalse(result.toString().contains("privateExtra"))};assertEquals(1,backend.writes);assertFalse(backend.paths.contains("/v1/chat/conversations"))}
 @Test fun revocationBetweenPreflightAndWriteAdmissionPreventsTheWrite(){val backend=Backend();val binding=initialized(backend);backend.revokeBeforeSend=true;val session=HumanBrokerSession(context,backend);try{session.execute(Operation.SEND,send(),binding);fail()}catch(e:IllegalStateException){assertEquals("chat_access_revoked",e.message)};assertFalse(session.writeAdmitted);assertEquals(0,backend.writes)}
 @Test fun threadMembershipIsValidatedAsARelationship(){val top=JSONArray().put(JSONObject().put("id","first-root")).put(JSONObject().put("id","second-root"));val rows=JSONArray().put(JSONObject().put("id","reply").put("threadId","first-root"));HumanThreadPolicy.validate(JSONObject().put("threadId","first-root").put("replyToId","reply"),top,rows);try{HumanThreadPolicy.validate(JSONObject().put("threadId","second-root").put("replyToId","reply"),top,rows);fail()}catch(_:IllegalStateException){}}
 @Test fun unrecognizedReceiptFieldsStayInsideCore(){val result=HumanBrokerProjection.receipt(JSONObject().put("opId","b704227b-7f64-4840-947a-ad7f26ad08f3").put("status","accepted").put("privateExtra","keep in Core"));assertFalse(result.has("privateExtra"));assertEquals(2,result.length())}
 @Test fun admittedHttpFailureIsUncertainAndMissingTargetIsPermanentlyPredispatch(){
  val backend=Backend();val binding=initialized(backend);backend.failAfterWrite=true
  val admitted=HumanBrokerSession(context,backend);try{admitted.execute(Operation.SEND,send(),binding);fail()}catch(e:IllegalStateException){assertEquals("server_http_400",e.message)}
  assertEquals("UNKNOWN",humanFailureDelivery(admitted.writeAdmitted));assertEquals(1,backend.writes)
  backend.missing=true;val missing=HumanBrokerSession(context,backend);try{missing.execute(Operation.SEND,send(),binding);fail()}catch(e:IllegalStateException){assertEquals("chat_conversation_denied",e.message)}
  assertEquals("NOT_DISPATCHED",humanFailureDelivery(missing.writeAdmitted));assertEquals(1,backend.writes)
 }
 @Test fun nullableTopLevelThreadAndDisabledSourceDoNotBreakOrdinaryHumanOperations(){
  HumanThreadPolicy.validate(JSONObject().put("messageId","top"),JSONArray().put(JSONObject().put("id","top").put("threadId",JSONObject.NULL)),null)
  val backend=Backend();val binding=initialized(backend);backend.sourceEnabled=false
  val rows=HumanBrokerSession(context,backend).execute(Operation.CONVERSATIONS,JSONObject(),binding).getJSONArray("conversations")
  assertEquals(2,rows.length());assertFalse(rows.getJSONObject(0).getBoolean("enabled"));assertEquals("c2",rows.getJSONObject(1).getString("id"))
 }
 @Test fun invalidThreadParentIsDeniedBeforeFetchingThreadAndFinalOperationCarriesSourceSnapshot(){
  val backend=Backend();val binding=initialized(backend)
  try{HumanBrokerSession(context,backend).execute(Operation.HISTORY,JSONObject().put("conversationId","c").put("threadId","foreign"),binding);fail()}catch(e:IllegalStateException){assertEquals("chat_target_not_in_recent_history",e.message)}
  assertFalse(backend.paths.any{it.contains("?threadId")});assertEquals("h",backend.selected!!.getString("id"));assertEquals("c",backend.selected!!.getString("connectionId"))
 }

 @Test fun brokerAcceptsAReactionToAnExplicitlyNullTopLevelThread(){val backend=Backend();val binding=initialized(backend);backend.top=JSONArray().put(JSONObject().put("id","message").put("threadId",JSONObject.NULL));val result=HumanBrokerSession(context,backend).execute(Operation.REACT,JSONObject().put("opId","b704227b-7f64-4840-947a-ad7f26ad08f3").put("conversationId","c").put("messageId","message").put("emoji","+").put("remove",false),binding);assertEquals("accepted",result.getString("status"));assertEquals(1,backend.writes)}

 @Test fun disabledHumanRowRemainsDiscoverableButCannotReachTheProviderReader(){val backend=Backend();val binding=initialized(backend);backend.sourceEnabled=false;val rows=HumanBrokerSession(context,backend).execute(Operation.CONVERSATIONS,JSONObject(),binding).getJSONArray("conversations");assertEquals(2,rows.length());try{HumanBrokerSession(context,backend).execute(Operation.HISTORY,JSONObject().put("conversationId","c"),binding);fail()}catch(e:IllegalStateException){assertEquals("chat_source_unavailable",e.message)};assertFalse(backend.paths.contains("/v1/chat/conversations/c/messages"))}

}
