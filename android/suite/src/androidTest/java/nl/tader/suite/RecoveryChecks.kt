package nl.tader.suite
import android.app.*
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import nl.tader.bridge.*
import nl.tader.toolkit.*
import org.json.*
import java.io.File
object RecoveryChecks{
 fun run(i:Instrumentation,activity:Activity){
  val host=activity as EpocActivity;val name="qa-conflict-${System.currentTimeMillis()}.sqlite";val path=File(i.targetContext.filesDir,name)
  fun native(op:String):Any{val r=JSONObject().put("db",path.absolutePath).put("op",op);val out=JSONObject(String(Native.request(r.toString().toByteArray()),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun nodes(n:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> =if(n==null)emptyList()else listOf(n)+(0 until n.childCount).flatMap{nodes(n.getChild(it))}
  fun await(label:String):AccessibilityNodeInfo{val until=SystemClock.uptimeMillis()+8000;while(true){nodes(i.uiAutomation.rootInActiveWindow).firstOrNull{it.text?.toString()==label}?.let{return it};check(SystemClock.uptimeMillis()<until){"Missing $label"};SystemClock.sleep(60)}}
  fun click(label:String){val n=await(label);check(n.performAction(AccessibilityNodeInfo.ACTION_CLICK)||n.parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true);i.waitForIdleSync()}
  fun key(code:Int,meta:Int=0){AltPacing.gap(code);val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,0,code,0,meta));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),1,code,0,meta));i.waitForIdleSync()}
  try{
   native("list");val local=JSONObject().put("title","Recovery fixture").put("body",JSONObject().put("text","Locally preserved text"));val current=JSONObject().put("title","Recovery fixture").put("body",JSONObject().put("text","Current server text"))
   SQLiteDatabase.openDatabase(path.absolutePath,null,SQLiteDatabase.OPEN_READWRITE).use{db->db.execSQL("INSERT INTO office_entities(id,kind,payload,revision) VALUES('fixture','word',?,5)",arrayOf(current.toString()));db.execSQL("INSERT INTO office_conflicts VALUES('conflict','fixture',?)",arrayOf(local.toString()))}
   i.runOnMainSync{ConflictReview.show(host,Engine(i.targetContext,name))};click("word · Recovery fixture");await("Locally preserved text");await("Current server text")
   key(KeyEvent.KEYCODE_ENTER,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);click("Bewaarde lokale versie gebruiken");key(KeyEvent.KEYCODE_ENTER,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   await("Geen lokale Office-conflicten. Gekoppelde agenda-opdrachten bekijk je in Agenda; serverconflicten staan ook in de webinterface.");key(KeyEvent.KEYCODE_ESCAPE)
   check((native("office_conflicts")as JSONArray).length()==0)
   val docs=native("list")as JSONArray;check((0 until docs.length()).map{docs.getJSONObject(it)}.any{it.optJSONObject("body")?.optString("text")=="Locally preserved text"})
  }finally{for(suffix in listOf("","-wal","-shm"))File(path.path+suffix).delete()}
 }
}
