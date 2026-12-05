package nl.tader.suite

import android.content.Context
import android.os.Looper
import nl.tader.toolkit.FeedbackStore
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class FeedbackSyncTest {
 private val context:Context get()=RuntimeEnvironment.getApplication()
 private var completed=false
 @Before fun setup(){context.deleteDatabase("feedback.sqlite");context.getSharedPreferences("feedback-sync",0).edit().clear().commit();FeedbackSync.suspended=false;completed=false;FeedbackStore(context).use{it.save("note","keep this",JSONObject(),"")}}
 @After fun cleanup(){FeedbackSync.transportFactory={FeedbackTransport(it)}}
 private fun await(){val until=System.currentTimeMillis()+5000;while(!completed&&System.currentTimeMillis()<until){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.yield()};assertTrue(completed)}
 @Test fun unsupportedCapabilitiesKeepExactQueuedOperation(){val original=FeedbackStore(context).use{it.pending().toString()};FeedbackSync.transportFactory={object:FeedbackWire{override val server="fixture";override fun request(path:String,json:JSONObject?,bytes:ByteArray?,mime:String):JSONObject{assertEquals("/v1/feedback/capabilities",path);return JSONObject()}}};FeedbackSync.run(context){completed=true};await();FeedbackStore(context).use{assertEquals(original,it.pending().toString())};assertEquals("unsupported",context.getSharedPreferences("feedback-sync",0).getString("peer:fixture:state",null))}
 @Test fun malformedSyncResponseIsVisibleAndLeavesOperationQueued(){FeedbackSync.transportFactory={object:FeedbackWire{override val server="fixture";override fun request(path:String,json:JSONObject?,bytes:ByteArray?,mime:String):JSONObject=if(path.endsWith("capabilities"))JSONObject().put("feedbackCaptureProtocol",1).put("feedbackSyncProtocol",1).put("feedbackBlobProtocol",1)else JSONObject().put("receipts",JSONArray())}};FeedbackSync.run(context){completed=true};await();FeedbackStore(context).use{assertEquals(1,it.pending().length())};val p=context.getSharedPreferences("feedback-sync",0);assertEquals("processing",p.getString("peer:fixture:state",null));assertTrue(p.getString("peer:fixture:error","")!!.isNotBlank());assertTrue(p.getLong("peer:fixture:attempt",0)>0);assertEquals(0,p.getLong("peer:fixture:success",0))}
 @Test fun binaryUploadPrecedesNoteAndLostAcknowledgmentReusesExactOperation(){
  context.deleteDatabase("feedback.sqlite");val note=java.util.UUID.randomUUID().toString();val op=java.util.UUID.randomUUID().toString();val image=java.util.UUID.randomUUID().toString();val bytes=byteArrayOf(1,2,3)
  FeedbackStore(context).use{it.saveCapture(JSONObject().put("id",note).put("opId",op).put("imageId",image).put("text","with screenshot").put("context",JSONObject()).put("includeImage",true),bytes);it.commitCapture()}
  val sent=mutableListOf<String>();var uploads=0;var lose=true
  FeedbackSync.transportFactory={object:FeedbackWire{override val server="fixture";override fun request(path:String,json:JSONObject?,bytes:ByteArray?,mime:String):JSONObject{
   if(path.endsWith("capabilities"))return JSONObject().put("feedbackCaptureProtocol",1).put("feedbackSyncProtocol",1).put("feedbackBlobProtocol",1)
   if(path.contains("/images/")){uploads++;assertArrayEquals(byteArrayOf(1,2,3),bytes);return JSONObject().put("id",image)}
   assertEquals(uploads,sent.size+1);val frozen=json!!.getJSONArray("operations").getJSONObject(0);sent.add(frozen.toString());assertEquals(op,frozen.getString("opId"));assertEquals(image,frozen.getJSONObject("payload").getJSONArray("attachments").getJSONObject(0).getString("id"))
   if(lose){lose=false;throw FeedbackFailure("offline","lost acknowledgment")}
   return JSONObject().put("receipts",JSONArray().put(JSONObject().put("opId",op).put("status","accepted").put("revision",1))).put("changes",JSONArray()).put("cursor",1)
  }}}
  FeedbackSync.run(context){completed=true};await();FeedbackStore(context).use{assertEquals(1,it.pending().length())};assertEquals("offline",context.getSharedPreferences("feedback-sync",0).getString("peer:fixture:state",null))
  context.getSharedPreferences("feedback-sync",0).edit().putLong("peer:fixture:next",0).commit();completed=false;FeedbackSync.run(context){completed=true};await();assertEquals(2,uploads);assertEquals(sent[0],sent[1]);FeedbackStore(context).use{assertEquals(0,it.pending().length())};val p=context.getSharedPreferences("feedback-sync",0);assertTrue(p.getLong("peer:fixture:success",0)>0);assertEquals("idle",p.getString("peer:fixture:state",null))
 }

}
