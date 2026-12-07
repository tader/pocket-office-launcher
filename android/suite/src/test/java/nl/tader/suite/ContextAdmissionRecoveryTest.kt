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
 private fun source(transport:String)=AgentSource.parse(JSONObject()
  .put("id","shared").put("transport",transport).put("kind","agent").put("profile","profile")
  .put("connectionId","connection").put("backendId","backend").put("enabled",true))!!
 private fun hermes(io:AgentIo)=HermesProvider().context(io,source("hermes-rest-v1"))
 @Test fun restoresByProviderAndRequiresAnExtension(){
  val old=source("hermes-rest-v1")
  val reader=source("reader")
  val unsupported=object:AgentProvider by HermesProvider(){
   override val id="reader"
   override val transport=id
   override fun capabilities(server:JSONObject,source:AgentSource)=setOf(AgentCapability.CONTEXT)
   override fun context(io:AgentIo,source:AgentSource):AgentContextExtension?=null
  }
  val io=object:AgentIo{
   override fun binding()="binding"
   override fun configured()=true
   override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit)=error("Unexpected stream")
   override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject=error("Unexpected wire call")
  }
  val registry=AgentProviderRegistry(listOf(HermesProvider(),unsupported))
  val capabilities=JSONObject().put("hermesProtocol",1).put("contextAgentProtocol",1)
  val available=contextSources(registry,io,capabilities,listOf(reader,old))
  assertEquals(listOf(old),available)
  assertEquals(old,contextSource(available,"","shared"))
  assertNull(contextSource(available,"reader","shared"))
 }
 @Test fun selectedReadOnlyExtensionCanRestoreWithoutPollingReceipts(){
  val reader=source("reader")
  val old=source("hermes-rest-v1")
  var reads=0
  var receiptCalls=0
  val io=object:AgentIo{
   override fun binding()="binding"
   override fun configured()=true
   override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit)=error("Unexpected stream")
   override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject=error("Unexpected wire call")
  }
  val extension=object:AgentContextExtension by hermes(io){
   override fun session(binding:String,id:String):JSONObject {
    reads++
    return JSONObject().put("status","uncertain")
   }
   override fun reconcile(binding:String,operation:String):JSONObject { receiptCalls++;return JSONObject() }
  }
  val adapter=object:AgentProvider by HermesProvider(){
   override val id="reader"
   override val transport=id
   override fun capabilities(server:JSONObject,source:AgentSource)=setOf(AgentCapability.CONTEXT)
   override fun context(io:AgentIo,source:AgentSource)=extension
  }
  val registry=AgentProviderRegistry(listOf(HermesProvider(),adapter))
  val capabilities=JSONObject().put("hermesProtocol",1).put("contextAgentProtocol",1)
  val available=contextSources(registry,io,capabilities,listOf(old,reader))
  val selected=contextSource(available,"reader","shared")!!
  assertEquals(reader,selected)
  assertSame(extension,registry.contextExtension(io,capabilities,selected))
  assertNull(recoverContextAdmission(extension,"binding","operation",canReconcile=false))
  assertEquals(1,reads)
  assertEquals(0,receiptCalls)
 }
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
  assertEquals("accepted",recoverContextAdmission(hermes(io),"binding","op")!!.getString("status"));assertEquals(3,paths.size);assertTrue(paths[1].endsWith("?reconcile=true"))
 }
 @Test fun unavailableReceiptRemainsUncertain(){
  val io=object:AgentIo { override fun binding()="b";override fun configured()=true;override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){};override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject { assertNull(body);throw AgentFailure(404,"unknown") } }
  assertNull(recoverContextAdmission(hermes(io),"b","op"))
 }
}
