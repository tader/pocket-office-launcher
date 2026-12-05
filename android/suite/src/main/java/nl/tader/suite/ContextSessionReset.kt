package nl.tader.suite

import android.content.SharedPreferences
import org.json.JSONObject
import java.util.UUID

/** Detach the visible chat without cancelling or redispatching a remote operation. */
internal fun resetContextSession(prefs:SharedPreferences,draft:String,binding:String){
 val keys=listOf("contextSessionId","pocketSessionId","nativeSessionId","sourceId","captureOp","capturePayload","sendingOp","sendingText","sendingScreenshot")
 val archive=JSONObject().put("binding",binding).put("draft",draft).put("detachedAt",System.currentTimeMillis())
 keys.forEach{key->prefs.getString(key,null)?.let{archive.put(key,it)}}
 val edit=prefs.edit()
 if(draft.isNotEmpty()||keys.filter{it!="sourceId"}.any{prefs.contains(it)}){
  val identity=listOf("captureOp","sendingOp","contextSessionId").firstNotNullOfOrNull{prefs.getString(it,null)?.takeIf(String::isNotEmpty)}?:UUID.randomUUID().toString()
  edit.putString("detached:$identity",archive.toString())
 }
 keys.filter{it!="sourceId"}.forEach(edit::remove)
 edit.putString("draft:","").apply()
}
