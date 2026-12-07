package nl.tader.suite
import android.app.*
import android.content.*
import android.database.DatabaseErrorHandler
import android.database.sqlite.*
import android.os.*
import android.view.*
import android.widget.*
import nl.tader.network.OfficeTransport
import nl.tader.toolkit.*
import org.json.*
import java.util.concurrent.*
/** UI process recovery plus real HTTP upload, with isolated network DB/preferences. */
object FeedbackParityChecks{
 private class Scope(base:Context,val prefix:String):ContextWrapper(base.applicationContext){
  override fun getApplicationContext():Context=this
  override fun getDatabasePath(name:String)=baseContext.getDatabasePath(prefix+name)
  override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?)=baseContext.openOrCreateDatabase(prefix+name,mode,factory)
  override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?,handler:DatabaseErrorHandler?)=baseContext.openOrCreateDatabase(prefix+name,mode,factory,handler)
  override fun deleteDatabase(name:String)=baseContext.deleteDatabase(prefix+name)
  override fun getSharedPreferences(name:String,mode:Int)=baseContext.getSharedPreferences(prefix+name,mode)
 }
 fun run(i:Instrumentation,a:Activity,path:String,phase:Int):String{
  require(path.matches(Regex("/data/local/tmp/pocket-feedback-qa-[A-Za-z0-9_.-]+\\.json")))
  val cfg=JSONObject(android.os.ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand("cat $path")).use{String(it.readBytes(),Charsets.UTF_8)})
  val fixture=cfg.getString("fixture");java.util.UUID.fromString(fixture);val backup=java.io.File(i.targetContext.filesDir,"qa-feedback-$fixture-backup.json")
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun ui(block:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it};i.waitForIdleSync()}
  fun await(test:()->Boolean){val until=SystemClock.uptimeMillis()+45000;while(!test()){check(SystemClock.uptimeMillis()<until){"Feedback fixture timeout"};SystemClock.sleep(80)}}
  fun restore(){if(backup.exists()){val data=JSONObject(backup.readText());FeedbackStore(i.targetContext).use{store->store.discardCapture();if(data.optBoolean("present"))store.saveCapture(data.getJSONObject("draft"),android.util.Base64.decode(data.getString("bytes"),2))};check(backup.delete())}}
  if(phase==1){
   check(!backup.exists()){"Prior QA backup exists; resume phase2 before starting again"}
   FeedbackStore(i.targetContext).use{store->val old=store.captureDraft();val data=JSONObject().put("present",old!=null);if(old!=null)data.put("draft",old.first).put("bytes",android.util.Base64.encodeToString(old.second,2));backup.writeText(data.toString());backup.setReadable(false,false);backup.setReadable(true,true);backup.setWritable(false,false);backup.setWritable(true,true);store.discardCapture()}
   try{
    ui{FeedbackCapture.open(a as EpocActivity)}
    ui{val d=PopupRegistry.active().last() as AlertDialog;val field=all(d.window!!.decorView).filterIsInstance<EditText>().single();field.setText("QA process-recovery feedback");field.setSelection(3,9);d.getButton(-2).performClick()}
    FeedbackStore(i.targetContext).use{val saved=it.captureDraft()!!;check(saved.first.getString("text")=="QA process-recovery feedback");check(saved.first.getInt("cursorStart")==3&&saved.first.getInt("cursorEnd")==9);check(saved.second.isNotEmpty());check(saved.first.getJSONObject("context").optString("app")=="System")}
    return "PASS: unsent Feedback text/cursor/context/screenshot persisted; no submit; original draft backed up privately"
   }catch(t:Throwable){restore();throw t}
  }
  check(phase==2&&backup.exists()){"Phase1 backup missing"}
  try{
   var parent:AlertDialog?=null
   ui{parent=EpocDialogBuilder(a).setView(EditText(a).apply{setText("QA parent draft");contentDescription="QA parent draft"}).setNegativeButton("Close",null).show();FeedbackCapture.open(a as EpocActivity)}
   ui{(PopupRegistry.active().last()as AlertDialog).getButton(-1).performClick()}
   ui{val d=PopupRegistry.active().last()as AlertDialog;val field=all(d.window!!.decorView).filterIsInstance<EditText>().single();check(field.text.toString()=="QA process-recovery feedback");check(field.selectionStart==3&&field.selectionEnd==9);check(parent!!.isShowing);d.getButton(-2).performClick()}
   ui{check(parent!!.isShowing);check(all(parent!!.window!!.decorView).filterIsInstance<EditText>().single().text.toString()=="QA parent draft");FeedbackCapture.open(a as EpocActivity)}
   ui{(PopupRegistry.active().last()as AlertDialog).getButton(-3).performClick()}
   FeedbackStore(i.targetContext).use{check(it.captureDraft()==null)};ui{parent!!.dismiss()};restore()
   // Separate actual Android SQLite + encrypted settings, no user Feedback outbox touched.
   val ctx=Scope(i.targetContext,"qa-$fixture-");val transport=OfficeTransport(ctx);transport.configure(cfg.getString("url"),cfg.getString("token"));val id=java.util.UUID.randomUUID().toString();val image=java.util.UUID.randomUUID().toString();val op=java.util.UUID.randomUUID().toString();val png=android.util.Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIHWP4z8DwHwAFgAI/ScLbtAAAAABJRU5ErkJggg==",2)
   val store=FeedbackStore(ctx)
   try{
    store.saveCapture(JSONObject().put("id",id).put("opId",op).put("imageId",image).put("text","QA binary Feedback transport").put("context",JSONObject().put("app","QA").put("fixture",fixture)).put("includeImage",true),png);store.commitCapture();check(store.captureDraft()==null);val frozen=store.pending().getJSONObject(0);check(frozen.getString("opId")==op);check(frozen.getJSONObject("payload").optString("image").isEmpty());check(frozen.getJSONObject("payload").getJSONArray("attachments").length()==1)
    fun sync(){val done=CountDownLatch(1);FeedbackSync.suspended=false;FeedbackSync.run(ctx){done.countDown()};check(done.await(45,TimeUnit.SECONDS)){"Feedback upload timeout"};FeedbackSync.suspended=true}
    sync();check(store.pending().length()==0){FeedbackSync.status(ctx)};check(store.items(false,id).single().getLong("revision")==1L);check(store.writableDatabase.rawQuery("SELECT receipt FROM feedback_blobs WHERE id=?",arrayOf(image)).use{it.moveToFirst()&&!it.isNull(0)})
    sync();check(store.items(false,id).single().getLong("revision")==1L)
    val unknown=java.util.UUID.randomUUID().toString();store.save(unknown,"QA unsupported protocol",JSONObject().put("app","QA"),"");val untouched=store.pending().toString();transport.configure(cfg.getString("url")+"/unsupported",cfg.getString("token"));sync();check(store.pending().toString()==untouched);check(ctx.getSharedPreferences("feedback-sync",0).getString("peer:${transport.url()}:state","")=="unsupported");store.close()
    return "PASS: process-recovered Feedback UI, parent preserved, binary upload + note ack on real device, stable retry, persisted unsupported queue; isolated DB"
   }finally{store.close();ctx.deleteDatabase("feedback.sqlite");ctx.getSharedPreferences("chat-server",0).edit().clear().commit();ctx.getSharedPreferences("feedback-sync",0).edit().clear().commit()}
  }finally{PopupRegistry.active().reversed().forEach{d->ui{d.dismiss()}};restore()}
 }
}
