package nl.tader.suite

import nl.tader.agent.AgentIo
import org.json.JSONObject

/** Reconcile the existing admission operation; this path never issues a POST. */
internal fun recoverContextAdmission(io:AgentIo,binding:String,op:String):JSONObject? {
 val encoded=java.net.URLEncoder.encode(op,"UTF-8").replace("+","%20")
 val initial=try{io.request(binding,"/v1/context-agent/sessions/$encoded")}catch(_:Exception){return null}
 if(initial.optString("status") in listOf("accepted","rejected"))return initial
 try{io.request(binding,"/v1/agents/actions/$encoded?reconcile=true")}catch(_:Exception){return null}
 val recovered=try{io.request(binding,"/v1/context-agent/sessions/$encoded")}catch(_:Exception){return null}
 return recovered.takeIf{it.optString("status") in listOf("accepted","rejected")}
}
