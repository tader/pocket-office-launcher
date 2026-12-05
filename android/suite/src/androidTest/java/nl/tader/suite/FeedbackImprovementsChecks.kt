package nl.tader.suite

import android.app.*
import android.content.*
import android.os.SystemClock
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import nl.tader.bridge.Native
import org.json.*
import java.io.File

/** Real-device regression checks with temporary documents and restored preferences. */
object FeedbackImprovementsChecks {
 fun run(i:Instrumentation,a:Activity){
  val host=a as EpocActivity
  fun views(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList())
  fun all()=PopupRegistry.active().lastOrNull()?.window?.decorView?.let{views(it)}?:views(a.window.decorView)
  fun ui(test:()->Unit){var failure:Throwable?=null;i.runOnMainSync{try{test()}catch(e:Throwable){failure=e}};i.waitForIdleSync();failure?.let{throw it}}
  fun key(k:Int,meta:Int=0,device:Int=KeyCharacterMap.VIRTUAL_KEYBOARD){AltPacing.gap(k);val t=SystemClock.uptimeMillis();check(i.uiAutomation.injectInputEvent(KeyEvent(t,t,0,k,0,meta,device,0),true));check(i.uiAutomation.injectInputEvent(KeyEvent(t,SystemClock.uptimeMillis(),1,k,0,meta,device,0),true));i.waitForIdleSync()}
  val ctrl=KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
  fun click(label:String){ui{val target=all().filterIsInstance<TextView>().firstOrNull{it.text.toString().substringBefore(" (")==label||it.contentDescription==label}?:error("Missing: $label");var row:View=target;var parent=row.parent;while(parent is ViewGroup&&parent !is AdapterView<*>){row=parent;parent=row.parent};if(parent is AdapterView<*>){val index=parent.getPositionForView(row);check(index>=0&&parent.performItemClick(row,index,parent.getItemIdAtPosition(index))){label}}else check(target.performClick()){label}}}
  fun menu(group:String,label:String){key(KeyEvent.KEYCODE_M,ctrl);click(group);ui{val command=views(a.window.decorView).lastOrNull{it.contentDescription==label}?:error("Missing command $label");command.performClick()}}
  fun screenshot(name:String){SystemClock.sleep(180);val b=i.uiAutomation.takeScreenshot()!!;File(i.targetContext.filesDir,"qa-$name.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
  fun request(r:JSONObject):Any{r.put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath);val out=JSONObject(String(Native.request(r.toString().toByteArray()),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun await(message:String,test:()->Boolean){val until=SystemClock.uptimeMillis()+6000;while(!test()){check(SystemClock.uptimeMillis()<until){message};SystemClock.sleep(50);i.waitForIdleSync()}}
  var now=1000L;val memory=MenuMemory(now={now})
  memory.remember("Word","Beeld","zoom.in");now+=599999;check(memory.recall("Word")?.command=="zoom.in");check(memory.recall("Sheet")==null);now++;check(memory.recall("Word")==null)
  memory.remember("Word","Extra","dock.manage");memory.remember("Sheet","Bestand","save");check(memory.recall("Word")?.group=="Extra")
  // Active physical keyboard layout, not the virtual keyboard's US layout.
  val device=InputDevice.getDeviceIds().toList().mapNotNull{InputDevice.getDevice(it)}.first{it.name=="Integrated keyboard"}
  val report=JSONObject().put("device",device.name).put("deviceId",device.id)
  for((code,char) in listOf(KeyEvent.KEYCODE_I to '+',KeyEvent.KEYCODE_O to '-')){
   val plain=KeyEvent(0,0,0,code,0,ctrl,device.id,0)
   val fn=KeyEvent(0,0,0,code,0,ctrl or KeyEvent.META_FUNCTION_ON,device.id,0)
   check(ZoomShortcut.resolve(plain)==null){"Ctrl+letter stolen"}
   check(ZoomShortcut.resolve(fn)==if(char=='+')1 else -1){"Physical KCM failed: $code"}
   report.put(KeyEvent.keyCodeToString(code),JSONObject().put("keyCode",code).put("metaState",fn.metaState).put("withoutCtrl",fn.getUnicodeChar(KeyEvent.META_FUNCTION_ON)).put("expected",char.toString()))
  }
  File(i.targetContext.filesDir,"qa-keyboard-zoom.json").writeText(report.toString(2))
  val zoomPrefs=a.getSharedPreferences("content-zoom",0);val oldZoom=zoomPrefs.all.toMap()
  val dockPrefs=a.getSharedPreferences("app-dock",0);val previousDock=dockPrefs.getString("items",null)
  var docId:Long?=null
  val label="QA dock ${System.currentTimeMillis()}"
  var phase="zoom"
  try{
   for(name in listOf("System","Agenda","Word","Sheet","Chat")){
    ui{host.activate(name)}
    fun zoom()=views(a.window.decorView).filterIsInstance<ContentZoom>().first()
    ui{zoom().setZoom(1f)}
    key(KeyEvent.KEYCODE_I,ctrl or KeyEvent.META_FUNCTION_ON,device.id);ui{check(zoom().value()==1.1f){"Fn zoom in $name"}}
    key(KeyEvent.KEYCODE_O,ctrl or KeyEvent.META_FUNCTION_ON,device.id);ui{check(zoom().value()==1f){"Fn zoom out $name"}}
    key(KeyEvent.KEYCODE_EQUALS,ctrl);ui{check(zoom().value()==1.1f){"External zoom $name"}}
    key(KeyEvent.KEYCODE_0,ctrl);ui{check(zoom().value()==1f)}
   }
   phase="menu memory"
   ui{host.activate("Word")};key(KeyEvent.KEYCODE_M,ctrl);click("Beeld")
   ui{views(a.window.decorView).first{it.contentDescription=="Inzoomen"}.requestFocus()}
   key(KeyEvent.KEYCODE_ESCAPE);key(KeyEvent.KEYCODE_M,ctrl)
   ui{check(host.captureUiContext().getString("menuItem")=="Inzoomen")}
   key(KeyEvent.KEYCODE_ENTER);key(KeyEvent.KEYCODE_M,ctrl)
   ui{check(host.captureUiContext().getString("menuItem")=="Inzoomen")};screenshot("remembered-menu");key(KeyEvent.KEYCODE_ESCAPE)
   ui{host.activate("Sheet")};key(KeyEvent.KEYCODE_M,ctrl);click("Extra");key(KeyEvent.KEYCODE_ESCAPE)
   ui{host.activate("Word")};key(KeyEvent.KEYCODE_M,ctrl);ui{check(host.captureUiContext().getString("menuGroup")=="Beeld");check(host.captureUiContext().getString("menuItem")=="Inzoomen")};key(KeyEvent.KEYCODE_ESCAPE)
   // A command identity survives translation; disabled/missing commands fall back safely.
   val fake=object:EpocApp{override val name="Menu QA";override fun create(h:EpocHost):View{h.commands(listOf(EpocCommand("One",group="Bewerken",id="one"){},EpocCommand("Two",group="Bewerken",id="two"){}));return FrameLayout(a)}}
   ui{host.open(fake)};key(KeyEvent.KEYCODE_M,ctrl);click("Bewerken");ui{views(a.window.decorView).first{it.contentDescription=="Two"}.requestFocus()};key(KeyEvent.KEYCODE_ESCAPE)
   ui{host.commands(listOf(EpocCommand("Translated two",group="Bewerken",id="two"){}))};key(KeyEvent.KEYCODE_M,ctrl);ui{check(host.captureUiContext().getString("menuItem")=="Translated two")};key(KeyEvent.KEYCODE_ESCAPE)
   ui{host.commands(listOf(EpocCommand("Translated two",enabled=false,group="Bewerken",id="two"){},EpocCommand("Other",group="Bewerken",id="other"){}))};key(KeyEvent.KEYCODE_M,ctrl);ui{check(host.captureUiContext().getString("menuItem")=="Other")};key(KeyEvent.KEYCODE_ESCAPE)
   phase="System pin"
   docId=(request(JSONObject().put("op","save").put("kind","word").put("title",label).put("body",JSONObject().put("text","fixture, retain this text"))) as JSONObject).getLong("id")
   val pin=DockItem.document(docId!!,label,"Word");val store=DockStore(a)
   store.reset()
   ui{host.activate("System")}
   await("System document did not load"){var found=false;ui{val grid=views(a.window.decorView).filterIsInstance<GridView>().first();found=(0 until grid.adapter.count).any{(grid.adapter.getItem(it) as JSONObject).optString("key")==pin.id}};found}
   ui{val grid=views(a.window.decorView).filterIsInstance<GridView>().first();grid.setSelection((0 until grid.adapter.count).first{(grid.adapter.getItem(it) as JSONObject).optString("key")==pin.id})}
   menu("Bewerken","Aan app-balk toevoegen");check(store.items().any{it.id==pin.id})
   store.add(pin);check(store.items().count{it.id==pin.id}==1)
   val component=Intent(android.provider.Settings.ACTION_SETTINGS).resolveActivity(a.packageManager)!!
   val androidPin=DockItem.android("QA Android Settings",component);store.add(androidPin)
   repeat(5){n->store.add(DockItem.document(Long.MAX_VALUE-n,"Missing QA $n","Word"))}
   // A reload uses durable target identities; moving/removing pins preserves content.
   // Relative to the default dock: its size changes when apps are added (SSH made it 7), so no fixed index.
   val pinAt=store.items().indexOfFirst{it.id==pin.id};check(pinAt>0)
   store.move(pin.id,-1);check(DockStore(a).items().indexOfFirst{it.id==pin.id}==pinAt-1)
   store.remove("app:System");check(store.items().any{it.id=="app:System"})
   ui{host.activate("System")};key(KeyEvent.KEYCODE_ALT_LEFT)
   val lastId=store.items().last().id
   ui{views(a.window.decorView).first{it.tag==lastId}.requestFocus()};i.waitForIdleSync();SystemClock.sleep(350)
   ui{val tile=views(a.window.decorView).first{it.tag==lastId};val r=android.graphics.Rect();check(tile.getGlobalVisibleRect(r)&&r.width()==tile.width){"Dock focus did not scroll into view"}}
   ui{val tile=views(a.window.decorView).first{it.tag==pin.id};tile.requestFocus()};i.waitForIdleSync();SystemClock.sleep(350);screenshot("custom-extras")
   // One real touch must open the exact document even in Android touch mode.
   val rect=android.graphics.Rect();ui{views(a.window.decorView).first{it.tag==pin.id}.getGlobalVisibleRect(rect)}
   check(rect.width()>0);val t=SystemClock.uptimeMillis();i.sendPointerSync(MotionEvent.obtain(t,t,0,rect.exactCenterX(),rect.exactCenterY(),0));i.sendPointerSync(MotionEvent.obtain(t,t+40,1,rect.exactCenterX(),rect.exactCenterY(),0));i.waitForIdleSync()
   await("Pinned document did not open"){var ok=false;ui{ok=views(a.window.decorView).any{(it.tag as? DocumentSession)?.id==docId}};ok}
   key(KeyEvent.KEYCODE_ALT_LEFT);ui{views(a.window.decorView).first{it.tag==pin.id}.requestFocus()};key(KeyEvent.KEYCODE_ENTER)
   // Real management dialog: selection, reorder and remove, with no document deletion.
   phase="dock manager"
   // dock.manage is a System-only command (Epoc.kt): the pinned document just opened Word, so go back to System first.
   ui{host.activate("System")};await("System not active"){var ok=false;ui{ok=views(a.window.decorView).any{it is EpocShell&&it.app=="System"&&it.isShown}};ok}
   menu("Extra","App-balk beheren");screenshot("dock-manager")
   ui{val list=all().filterIsInstance<ListView>().first();val index=store.items().indexOfFirst{it.id==pin.id};list.setSelection(index);list.performItemClick(list.getChildAt(index-list.firstVisiblePosition),index,index.toLong())}
   val beforeUp=store.items().indexOfFirst{it.id==pin.id};click("Omhoog");check(store.items().indexOfFirst{it.id==pin.id}==beforeUp-1)
   click("Uit app-balk verwijderen");check(store.items().none{it.id==pin.id});check((request(JSONObject().put("op","get").put("id",docId)) as JSONObject).getJSONObject("body").getString("text")=="fixture, retain this text")
   phase="document picker"
   click("Toevoegen");click("Document");await("Document picker missing"){var ok=false;ui{ok=all().filterIsInstance<TextView>().any{it.text.toString()==label}};ok};click(label);check(store.items().any{it.id==pin.id});key(KeyEvent.KEYCODE_ESCAPE);await("Focus after dock manager"){a.hasWindowFocus()}
   phase="missing document"
   // Missing target: a recoverable shortcut, never a replacement blank document.
   request(JSONObject().put("op","delete").put("id",docId));ui{host.forgetDocument(docId!!)};docId=null
   key(KeyEvent.KEYCODE_ALT_LEFT);ui{views(a.window.decorView).first{it.tag==pin.id}.requestFocus()};key(KeyEvent.KEYCODE_ENTER)
   await("Missing target dialog"){PopupRegistry.active().isNotEmpty()};click("Uit app-balk verwijderen");check(store.items().none{it.id==pin.id})
   await("Focus after missing target"){a.hasWindowFocus()}
   phase="Android launch"
   // Android item opens its explicit component through the same single activation path.
   key(KeyEvent.KEYCODE_ALT_LEFT);ui{views(a.window.decorView).first{it.tag==androidPin.id}.requestFocus()};key(KeyEvent.KEYCODE_ENTER)
   await("Android target not launched"){i.uiAutomation.rootInActiveWindow?.packageName?.toString()==component.packageName}
   key(KeyEvent.KEYCODE_BACK);await("Suite did not regain focus"){a.hasWindowFocus()}
  }catch(e:Throwable){screenshot("feedback-improvements-failed");throw IllegalStateException("Phase: $phase",e)}finally{
   ui{PopupRegistry.active().forEach{it.dismiss()};host.activate("System")}
   docId?.let{request(JSONObject().put("op","delete").put("id",it))}
   dockPrefs.edit().apply{if(previousDock==null)remove("items")else putString("items",previousDock)}.commit()
   zoomPrefs.edit().clear().apply{oldZoom.forEach{(key,value)->putFloat(key,value as Float)}}.commit()
  }
 }
}
