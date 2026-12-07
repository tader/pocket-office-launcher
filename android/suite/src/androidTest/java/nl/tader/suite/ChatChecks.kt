package nl.tader.suite
import nl.tader.chat.ChatApp
import nl.tader.chat.ChatStore
import android.app.*
import android.os.SystemClock
import android.view.*
import android.widget.*
import nl.tader.agent.*
import nl.tader.network.*
import nl.tader.toolkit.*
import org.json.JSONArray
import java.io.File
import java.util.UUID
object ChatChecks{
 fun run(i:Instrumentation,a:Activity){
  val store=ChatStore(i.targetContext);val ids=listOf(UUID.randomUUID().toString(),UUID.randomUUID().toString());val prefs=i.targetContext.getSharedPreferences("chat-ui",0);val previous=prefs.all.toMap();val serverPrefs=i.targetContext.getSharedPreferences("chat-server",0);val previousServer=serverPrefs.all.toMap();serverPrefs.edit().clear().commit()
  fun ui(block:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it}}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun input()=all(a.window.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Chat invoer"}
  fun key(k:Int,shift:Boolean=false){AltPacing.gap(k);val t=SystemClock.uptimeMillis();val m=KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or(if(shift)KeyEvent.META_SHIFT_ON else 0);i.sendKeySync(KeyEvent(t,t,0,k,0,m));i.sendKeySync(KeyEvent(t,t,1,k,0,m));i.waitForIdleSync()}
  try{
   store.put(ids[0],"QA Planning","Hermes/Werk","agent");store.put(ids[1],"QA Eva","Signal/Privé","human")
   for(position in listOf("top","left","hidden"))for(list in listOf(false,true)){
    ui{prefs.edit().putString("tabs",JSONArray(ids).toString()).putString("active",ids[0]).putString("position",position).putBoolean("list",list).commit();(a as EpocActivity).open(ChatApp())};i.waitForIdleSync()
    var oldR=true;var oldT=true
    ui{val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();oldR=shell.rightVisible();oldT=shell.topVisible()}
    for(r in listOf(true,false))for(t in listOf(true,false)){
     ui{val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();if(shell.rightVisible()!=r)shell.toggleRight();if(shell.hasTop()&&shell.topVisible()!=t)shell.toggleTop()};i.waitForIdleSync();android.os.SystemClock.sleep(100)
     val bitmap=i.uiAutomation.takeScreenshot()!!
     ui{val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();val xy=IntArray(2);shell.getLocationOnScreen(xy);val body=shell.getChildAt(1)as ViewGroup;val rail=body.getChildAt(1);if(shell.topVisible()||r){val y=xy[1]+if(shell.topVisible())shell.getChildAt(0).bottom-1 else body.top+(rail as ViewGroup).getChildAt(0).bottom-1;val x=xy[0]+body.getChildAt(1).left+body.getChildAt(1).width/2;val line=setOf(UiStyle.current().border,UiStyle.current().ink);check(bitmap.getPixel(x,y) in line){"Missing Chat title line $position/$r/$t"};check(bitmap.getPixel(x,y+1) !in line){"Double Chat title line $position/$r/$t"}}};bitmap.recycle()
    }
    ui{val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();if(shell.rightVisible()!=oldR)shell.toggleRight();if(shell.hasTop()&&shell.topVisible()!=oldT)shell.toggleTop()}
    ui{check(all(a.window.decorView).filterIsInstance<TextView>().any{it.text.toString().contains("Hermes/Werk")});input().setText("Concept agent");input().setSelection(4)}
    key(KeyEvent.KEYCODE_TAB)
    ui{check(input().text.toString()==store.draft(ids[1]).first){"Ctrl+Tab did not load human draft ($position/$list): ${input().text}"};input().setText("Concept mens")}
    key(KeyEvent.KEYCODE_TAB,true)
    ui{check(input().text.toString()=="Concept agent");check(input().selectionStart==4)}
    key(KeyEvent.KEYCODE_W)
    ui{check(input().text.toString()=="Concept mens")}
    check(store.conversations().any{it.id==ids[0]}){"Closing tab removed conversation"}
    store.saveDraft(ids[0],"",0);store.saveDraft(ids[1],"",0)
   }
   val collection="QA-"+UUID.randomUUID().toString();store.addCollection(collection);ids.forEach{store.assign(it,collection,true)};check(ids.all{store.belongs(it,collection)});store.writableDatabase.delete("membership","collection=?",arrayOf(collection));store.writableDatabase.delete("collections","name=?",arrayOf(collection));store.writableDatabase.delete("chat_meta","id=?",arrayOf("chat-state:collection:"+android.net.Uri.encode(collection)))
   for((index,id) in ids.withIndex())store.receive(id,JSONArray().put(org.json.JSONObject().put("id","same-provider-id").put("text","Message $index").put("created",1)))
   check(store.messages(ids[0]).any{it.getString("text")=="Message 0"});check(store.messages(ids[1]).any{it.getString("text")=="Message 1"})
   val op=store.queue(ids[0],"Offline QA message");val queued=store.pending().single{it.getString("opId")==op};check(queued.getString("conversationId")==ids[0]);check(queued.getString("text")=="Offline QA message")
   // New history/thread paths use a local fixture: no provider writes.
   store.put(org.json.JSONObject().put("id",ids[1]).put("title","QA channel").put("sourceLabel","Local fixture").put("kind","human").put("contract",true).put("conversationKind","channel"))
   store.receive(ids[1],JSONArray().apply{repeat(180){n->put(org.json.JSONObject().put("id","history-$n").put("text","Older message $n").put("created",1000+n))}})
   check(store.messages(ids[1]).size==100);check(store.messages(ids[1],limit=250).size==181)
   ui{
    prefs.edit().putString("tabs",JSONArray(ids).toString()).putString("active",ids[1]).commit();(a as EpocActivity).open(ChatApp());input().setText("Main draft retained")
    val workspace=all(a.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
    fun call(name:String){workspace.javaClass.getDeclaredMethod(name).apply{isAccessible=true}.invoke(workspace)}
    call("reply");val dialog=PopupRegistry.active().last() as AlertDialog;dialog.listView.performItemClick(dialog.listView.getChildAt(0),0,0)
    check(input().text.isEmpty());input().setText("QA threaded reply");call("send");val reply=store.pending().single{it.optString("text")=="QA threaded reply"};check(reply.getString("conversationId")==ids[1]);check(reply.getString("threadId")==reply.getString("replyToId"));check(reply.getString("threadId").startsWith("history-"));call("leaveThread");check(input().text.toString()=="Main draft retained")
   }
   ui{prefs.edit().putString("tabs",JSONArray(ids).toString()).putString("active",ids[0]).putString("position","left").putBoolean("list",true).commit();(a as EpocActivity).open(ChatApp())};i.waitForIdleSync()
   val b=i.uiAutomation.takeScreenshot()!!;File(i.targetContext.filesDir,"qa-chat.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()
  }finally{
   ui{(a as EpocActivity).activate("System")};ids.forEach{store.remove(it)}
   val e=prefs.edit().clear();previous.forEach{(k,v)->when(v){is String->e.putString(k,v);is Boolean->e.putBoolean(k,v);is Int->e.putInt(k,v);is Float->e.putFloat(k,v);is Long->e.putLong(k,v)}};e.commit();ui{(a as EpocActivity).open(ChatApp());a.activate("System")};val serverEdit=serverPrefs.edit().clear();previousServer.forEach{(k,v)->if(v is String)serverEdit.putString(k,v)};serverEdit.commit();store.close()
  }
 }
}
