package nl.tader.suite
import nl.tader.chat.ChatApp
import nl.tader.chat.ChatStore
import android.app.*
import android.os.*
import nl.tader.agent.*
import nl.tader.network.*
import org.json.*
import java.util.concurrent.*
/** Two real Android clients use their own isolated DB and the deployed server. No messages sent. */
object ChatMetadataChecks{
 fun run(i:Instrumentation,a:Activity,configPath:String,phase:Int):String{
  require(configPath.matches(Regex("/data/local/tmp/pocket-chat-qa-[A-Za-z0-9_.-]+\\.json")))
  val bytes=android.os.ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand("cat $configPath")).use{it.readBytes()};val cfg=JSONObject(String(bytes,Charsets.UTF_8));val id=cfg.getString("conversation");java.util.UUID.fromString(id);val role=cfg.getString("role");require(role in listOf("a","b"));val name="qa-chat-$id-$role.sqlite";val collection="QA-sprint2-"+id.take(8)
  val state=i.targetContext.getSharedPreferences("qa-chat-$id-$role",0);val server=i.targetContext.getSharedPreferences("chat-server",0);val before=HashMap(server.all);val transport=OfficeTransport(i.targetContext)
  if(!transport.configured())transport.configure(cfg.getString("url"),cfg.getString("token"))else check(transport.url()==cfg.getString("url")){"Existing server differs; no changes made"}
  val store=ChatStore(i.targetContext,name)
  fun request(body:JSONObject):JSONObject{val done=CountDownLatch(1);var value:JSONObject?=null;var error:String?=null;transport.request("/v1/sync",body,{value=it;done.countDown()},{error=it;done.countDown()});check(done.await(45,TimeUnit.SECONDS)){"Metadata request timeout"};check(error==null){error!!};return value!!}
  fun sync(dropAck:Boolean=false){var loops=0;do{check(++loops<100){"Metadata did not converge"};val body=JSONObject().put("cursor",state.getLong("cursor",0)).put("kinds",JSONArray().put("chat-state")).put("operations",store.metadataOperations());val result=request(body);if(dropAck){state.edit().putString("lostBody",body.toString()).commit();break};store.applyMetadata(result);state.edit().putLong("cursor",result.getLong("cursor")).commit();val more=result.optBoolean("hasMore")||store.metadataOperations().length()>0}while(more)}
  try{
   if(phase==99){store.close();i.targetContext.deleteDatabase(name);state.edit().clear().commit();return "PASS: isolated client $role removed"}
   store.put(id,"QA isolated metadata","QA","human");store.receive(id,JSONArray().put(JSONObject().put("id","qa-message").put("text","Metadata fixture only").put("created",100).put("isOwn",false)))
   when(phase){
    1->{check(role=="a");store.pin(store.conversation(id)!!);store.addCollection(collection);store.assign(id,collection,true);store.markRead(id);sync();check(store.metadataOperations().length()==0)}
    2->{check(role=="b");sync();check(store.conversation(id)!!.pinned);check(store.belongs(id,collection));check(store.unread(id)==0);store.pin(store.conversation(id)!!);store.assign(id,collection,false);store.markRead(id,true);sync(dropAck=true);check(store.metadataOperations().length()>0)}
    3->{check(role=="b");val frozen=JSONObject(state.getString("lostBody","")!!);check(store.metadataOperations().toString()==frozen.getJSONArray("operations").toString());val result=request(frozen);store.applyMetadata(result);state.edit().putLong("cursor",result.getLong("cursor")).remove("lostBody").commit();check(store.metadataOperations().length()==0);check(!store.conversation(id)!!.pinned);check(!store.belongs(id,collection));check(store.unread(id)==-1)}
    4->{check(role=="a");sync();check(!store.conversation(id)!!.pinned);check(!store.belongs(id,collection));check(store.unread(id)==-1);store.pin(store.conversation(id)!!);check(store.metadataOperations().length()==1)}
    5->{check(role=="b");sync();store.pin(store.conversation(id)!!);sync();store.pin(store.conversation(id)!!);sync();check(!store.conversation(id)!!.pinned)}
    6->{check(role=="a");check(store.metadataOperations().length()==1);sync();check(store.conversation(id)!!.pinned);check(store.metadataOperations().length()==0)}
    7->{check(role=="b");sync();check(store.conversation(id)!!.pinned);check(!store.belongs(id,collection));check(store.unread(id)==-1);check(store.metadataOperations().length()==0)}
    else->error("Unknown metadata phase")
   }
   check(store.pending().isEmpty()){"Fixture queued a message"};return "PASS: independent client $role phase $phase, cursor=${state.getLong("cursor",0)}, no provider messages sent, DB=$name"
  }finally{store.close();val e=server.edit().clear();before.forEach{(k,v)->when(v){is String->e.putString(k,v);is Boolean->e.putBoolean(k,v);is Long->e.putLong(k,v);is Int->e.putInt(k,v)}};e.commit()}
 }
}
