package nl.tader.suite

import android.app.Instrumentation
import android.os.Bundle
import nl.tader.bridge.Engine
import nl.tader.network.OfficeTransport
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Synthetic loopback-only broker enrollment. Never reads or exports an existing device token. */
class HumanBrokerSetupRunner:Instrumentation() {
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);start()}
 override fun onStart(){val result=Bundle();try{
  check(targetContext.packageName=="nl.tader.pocketoffice")
  val transport=OfficeTransport(targetContext);check(!transport.configured()||transport.url()=="http://127.0.0.1:18881");if(!transport.configured())transport.configure("http://127.0.0.1:18881","synthetic-chat-fixture-token")
  val identity=JSONObject().put("datasetId","b106ad1c-f756-4cc7-937b-1ecb7ea80873").put("generation","d579e407-01f7-44b9-848e-4e16ddf0c95d")
  val latch=CountDownLatch(1);var error:String?=null
  Engine(targetContext).call(JSONObject().put("op","office_dataset").put("peer",transport.url()).put("identity",identity),{latch.countDown()},{error=it;latch.countDown()})
  check(latch.await(10,TimeUnit.SECONDS)&&error==null){error?:"dataset fixture timed out"}
  val binding=nl.tader.agent.AgentTransport(targetContext).binding()
  val raw=JSONObject().put("id","agent-source").put("label","Synthetic Agent").put("kind","agent").put("transport","hermes-rest-v1").put("profile","fixture").put("connectionId","agent").put("backendId","fixture-backend").put("enabled",true).put("canSend",true)
  val source=nl.tader.agent.AgentSource.parse(raw)!!
  nl.tader.agent.AgentStore(targetContext).use{store->store.putSource(binding,source);store.putSession(source.scope(binding),JSONObject().put("id","agent-session").put("sourceId",source.id).put("title","Review a synthetic document"));store.saveDraft(source.scope(binding),"agent-session","A synthetic agent draft",10)}
  targetContext.getSharedPreferences("agent-ui",0).edit().putString("source",source.id).putString("provider",source.providerId).putString("session","agent-session").commit()
  targetContext.getSharedPreferences("context-agent-popup",0).edit().putString("binding",binding).putString("contextSessionId","synthetic-context").putString("pocketSessionId","agent-session").putString("nativeSessionId","synthetic-remote-session").putString("sourceId",source.id).commit()
  result.putString("result","Synthetic Core enrollment ready; explicit Chat consent still required");finish(-1,result)
 }catch(e:Exception){result.putString("error",e.toString());finish(1,result)}}
}
