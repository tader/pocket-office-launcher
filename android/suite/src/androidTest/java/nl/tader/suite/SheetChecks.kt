package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.os.SystemClock
import android.view.*
import android.widget.*
import nl.tader.bridge.Native
import nl.tader.sheet.SheetApp
import nl.tader.toolkit.EpocActivity
import org.json.*
import java.io.File

/** Only opens and edits its own fixture. All original spreadsheets remain untouched. */
object SheetChecks {
 fun run(i:Instrumentation,a:Activity){
  fun request(r:JSONObject):Any{r.put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath);val out=JSONObject(String(Native.request(r.toString().toByteArray(Charsets.UTF_8)),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun ui(test:()->Boolean):Boolean{var value=false;i.runOnMainSync{value=test()};return value}
  fun await(what:String,test:()->Boolean){val end=SystemClock.uptimeMillis()+6000;while(!test()){check(SystemClock.uptimeMillis()<end){what};SystemClock.sleep(60);i.waitForIdleSync()}}
  fun key(code:Int,meta:Int=0){AltPacing.gap(code);val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,0,code,0,meta));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),1,code,0,meta));i.waitForIdleSync()}
  fun grid()=all(a.window.decorView).first{it.tag=="sheet-grid"}
  fun field()=all(a.window.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Celinhoud"}
  fun selected(cell:String,value:String?=null)=ui{val description=grid().contentDescription.toString();description.startsWith("Sheet-raster, $cell,")&&(value==null||description=="Sheet-raster, $cell, $value")}
  fun shot(name:String){i.waitForIdleSync();SystemClock.sleep(250);val b=i.uiAutomation.takeScreenshot()?:error("Screenshot");File(i.targetContext.filesDir,"qa-$name.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
  val title="QA-Sheet-${System.currentTimeMillis()}"
  val cells=JSONObject().put("A1","1").put("A2","2").put("A3","4").put("A4","=SUM(A1:A3)")
  val id=(request(JSONObject().put("op","save").put("kind","sheet").put("title",title).put("body",JSONObject().put("cells",cells))) as JSONObject).getLong("id")
  fun saved():JSONObject{val docs=request(JSONObject().put("op","list")) as JSONArray;return (0 until docs.length()).map{docs.getJSONObject(it)}.first{it.getLong("id")==id}}
  try{
   i.runOnMainSync{(a as EpocActivity).open(SheetApp(saved()))};i.waitForIdleSync()
   await("Sheet did not render"){selected("A1","1")};shot("sheet-grid")
   // First keystroke replaces the cell, then Enter saves and selects the next row.
   key(KeyEvent.KEYCODE_3);await("First character lost"){ui{field().text.toString()=="3"}}
   key(KeyEvent.KEYCODE_ENTER);await("Enter did not move to A2"){selected("A2","2")}
   await("Cell was not saved"){saved().getJSONObject("body").getJSONObject("cells").optString("A1")=="3"}
   key(KeyEvent.KEYCODE_DPAD_DOWN);key(KeyEvent.KEYCODE_DPAD_DOWN)
   await("Dependent formula was not recalculated"){selected("A4","9")}
   var raw="";i.runOnMainSync{raw=field().text.toString()};check(raw=="=SUM(A1:A3)")
   key(KeyEvent.KEYCODE_B,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   await("Bold was not persisted"){saved().getJSONObject("body").optJSONObject("formats")?.optJSONObject("A4")?.optBoolean("bold")==true}
   shot("sheet-selected")
   key(KeyEvent.KEYCODE_F2);key(KeyEvent.KEYCODE_MOVE_END);key(KeyEvent.KEYCODE_0);key(KeyEvent.KEYCODE_ESCAPE)
   await("Escape did not restore raw formula"){ui{field().text.toString()=="=SUM(A1:A3)"}}
   // A Ctrl+S during editing must not prevent later keystrokes from being saved.
   key(KeyEvent.KEYCODE_DPAD_RIGHT);key(KeyEvent.KEYCODE_H);i.sendStringSync("allo");key(KeyEvent.KEYCODE_S,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);i.sendStringSync("!");key(KeyEvent.KEYCODE_TAB)
   await("Typing after Ctrl+S was lost"){saved().getJSONObject("body").getJSONObject("cells").optString("B4")=="Hallo!"||saved().getJSONObject("body").getJSONObject("cells").optString("B4")=="hallo!"}
   await("Tab did not select C4"){selected("C4","")}
   key(KeyEvent.KEYCODE_PAGE_DOWN);await("Page scroll did not change row"){!selected("C4")}
   key(KeyEvent.KEYCODE_MOVE_HOME,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);await("Ctrl+Home failed"){selected("A1","3")}
   // Real touch selects B2 in the six-column viewport.
   val p=IntArray(2);var x=0f;var y=0f;i.runOnMainSync{val g=grid();val d=a.resources.displayMetrics.density;g.getLocationOnScreen(p);x=p[0]+34*d+(g.width-34*d)/6*1.5f;y=p[1]+(27+29*1.5f)*d}
   val now=SystemClock.uptimeMillis();i.sendPointerSync(MotionEvent.obtain(now,now,0,x,y,0));i.sendPointerSync(MotionEvent.obtain(now,now+40,1,x,y,0))
   await("Touch did not select B2"){selected("B2","")}
   // Reload the stored document to verify both values and formatting survived.
   val stored=saved();i.runOnMainSync{(a as EpocActivity).open(SheetApp(stored))};i.waitForIdleSync();repeat(3){key(KeyEvent.KEYCODE_DPAD_DOWN)}
   await("Reopen lost formula result"){selected("A4","9")}
   check(saved().getJSONObject("body").getJSONObject("formats").getJSONObject("A4").getBoolean("bold"))
   shot("sheet-reopened")
  }catch(e:Throwable){shot("sheet-failed");throw e}finally{request(JSONObject().put("op","delete").put("id",id))}
 }
}
