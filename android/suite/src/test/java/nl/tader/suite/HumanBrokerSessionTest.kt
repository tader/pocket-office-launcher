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
  var writes=0;var revokeBeforeSend=false
  val paths=mutableListOf<String>()
  private val identity=JSONObject().put("datasetId","b106ad1c-f756-4cc7-937b-1ecb7ea80873").put("generation","d579e407-01f7-44b9-848e-4e16ddf0c95d")
  override fun proof(identity:JSONObject)=JSONObject().put("reviewRequired",false)
  override fun admit(expected:String,authorization:()->Unit){check(expected==binding);authorization()}
  override fun request(expected:String,path:String,body:JSONObject?,admit:()->Unit):JSONObject {
   paths+=path;if(path=="/v1/chat/messages"&&revokeBeforeSend)HumanChatAccess.revoke(context)
   admit()
   return when(path){
    "/v1/capabilities"->JSONObject().put("dataset",identity).put("humanChatBrokerProtocol",1)
    "/v1/chat/sources"->JSONObject().put("sources",JSONArray().put(JSONObject().put("id","h").put("kind","human").put("connectionId","c").put("enabled",true).put("canSend",true)))
    "/v1/chat/human-conversations/c"->JSONObject().put("id","c").put("sourceId","h").put("kind","human").put("connectionId","c").put("canSend",true)
    "/v1/chat/conversations/c/messages"->JSONObject().put("messages",JSONArray())
    "/v1/live/state"->JSONObject().put("sources",JSONArray()).put("upstream",JSONObject().put("status","ready").put("privateExtra","keep in Core"))
    "/v1/chat/messages"->{writes++;JSONObject().put("opId",body!!.getString("opId")).put("status","accepted").put("privateExtra","keep in Core")}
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
}
