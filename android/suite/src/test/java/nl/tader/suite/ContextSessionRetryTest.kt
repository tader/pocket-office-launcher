package nl.tader.suite

import android.os.*
import android.widget.*
import nl.tader.agent.*
import nl.tader.network.*
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.util.Collections

@Implements(value=AgentTransport::class,isInAndroidSdk=false)
class ContextAdmissionTransportShadow {
 companion object {
  val admissions=Collections.synchronizedList(mutableListOf<JSONObject>())
  val messages=Collections.synchronizedList(mutableListOf<JSONObject>())
 }
 @Implementation fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject {
  if(path=="/v1/context-agent/sessions"&&body!=null){
   admissions+=JSONObject(body.toString())
   if(admissions.size==1)throw AgentFailure(502,"agent_session_admission_failed")
   return JSONObject().put("status","accepted").put("contextSessionId",body.getString("opId")).put("sourceId","source").put("id","pocket").put("native",JSONObject().put("sessionId","native"))
  }
  if(path.endsWith("/runs")&&body!=null){messages+=JSONObject(body.toString());return JSONObject().put("status","accepted")}
  if(path.contains("/history"))return JSONObject().put("sessionId","pocket").put("page",JSONObject().put("data",JSONArray()))
  return JSONObject().put("runs",JSONArray()).put("proposals",JSONArray())
 }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],shadows=[ContextAdmissionTransportShadow::class],instrumentedPackages=["nl.tader.agent"])
class ContextSessionRetryTest {
 private val popup=ContextAgentPopup
 private fun set(name:String,value:Any?){popup.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(popup,value)}
 private fun get(name:String)=popup.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(popup)
 private fun send(){popup.javaClass.getDeclaredMethod("send").apply{isAccessible=true}.invoke(popup)}
 private fun await(predicate:()->Boolean){val end=System.currentTimeMillis()+5000;while(!predicate()){Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue("Async popup timed out",System.currentTimeMillis()<end);Thread.sleep(10)};Shadows.shadowOf(Looper.getMainLooper()).idle()}
 @Test fun failedAdmissionRetryKeepsFrozenIdentityAndSendsHiOnce(){
  val owner=Robolectric.buildService(FixtureAccessibilityService::class.java).create().get()
  val prefs=owner.getSharedPreferences("context-agent-popup",0);prefs.edit().clear().commit()
  ContextAdmissionTransportShadow.admissions.clear();ContextAdmissionTransportShadow.messages.clear()
  val field=EditText(owner).apply{setText("hi")}
  try{
   set("service",owner);set("binding","fixture");set("contextId","");set("pocketId","");set("captureOp","");set("sendingOp","");set("unresolvedRunOp","")
   set("sessionCheckPending",false);set("createInFlight",false);set("sendInFlight",false);set("sourcesLoading",false);set("sourcesLoaded",true)
   val source=AgentSource("source","Agent","profile","connection","backend",true,true,JSONObject().put("transport","hermes-rest-v1"))
   set("providerCapabilities",JSONObject().put("hermesProtocol",1).put("contextAgentProtocol",1));set("draftLoading",false)
   set("source",source);set("sources",listOf(source));set("input",field);set("status",TextView(owner));set("screenshotToggle",null)
   set("suppliedCapture",JSONObject().put("version",1).put("captureId",java.util.UUID.randomUUID().toString()).put("app","System").put("context",JSONObject().put("label","Fixture")))
   send()
   await{ContextAdmissionTransportShadow.admissions.size==1&&get("createInFlight")==false}
   val first=JSONObject(ContextAdmissionTransportShadow.admissions[0].toString())
   assertEquals("hi",field.text.toString());assertTrue(ContextAdmissionTransportShadow.messages.isEmpty())
   // A changed ambient capture must never rewrite the original pending operation.
   set("suppliedCapture",JSONObject().put("different","capture"))
   send()
   await{ContextAdmissionTransportShadow.messages.size==1&&get("sendingOp")==""}
   val second=ContextAdmissionTransportShadow.admissions[1]
   assertEquals(first.toString(),second.toString())
   assertEquals(first.getString("opId"),get("contextId"))
   assertEquals("hi",ContextAdmissionTransportShadow.messages.single().getString("input"))
   assertEquals("",field.text.toString());assertEquals(2,ContextAdmissionTransportShadow.admissions.size)
  }finally{
   set("service",null);set("input",null);set("status",null);set("source",null);set("providerCapabilities",JSONObject());set("sources",emptyList<AgentSource>());set("contextId","");set("pocketId","");set("captureOp","");set("sendingOp","");set("suppliedCapture",null)
   (get("polling") as?Runnable)?.let{Handler(Looper.getMainLooper()).removeCallbacks(it)};set("polling",null)
   set("viewGeneration",(get("viewGeneration") as Long)+1);prefs.edit().clear().commit()
  }
 }
}
