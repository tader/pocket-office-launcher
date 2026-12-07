package nl.tader.suite

import nl.tader.agent.*
import nl.tader.network.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ContextAdmissionRecoveryTest {
 @Test fun uncertainAdmissionIsCheckedWithoutAWrite(){
  val paths=mutableListOf<String>();var status="uncertain"
  val io=object:AgentIo {
   override fun binding()="binding"
   override fun configured()=true
   override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){}
   override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject {
    assertNull(body);paths+=path
    if(path.contains("/actions/")){status="accepted";return JSONObject().put("status",status)}
    return JSONObject().put("status",status).put("contextSessionId","op")
   }
  }
  assertEquals("accepted",recoverContextAdmission(io,"binding","op")!!.getString("status"));assertEquals(3,paths.size);assertTrue(paths[1].endsWith("?reconcile=true"))
 }
 @Test fun unavailableReceiptRemainsUncertain(){
  val io=object:AgentIo { override fun binding()="b";override fun configured()=true;override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){};override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject { assertNull(body);throw AgentFailure(404,"unknown") } }
  assertNull(recoverContextAdmission(io,"b","op"))
 }
}
