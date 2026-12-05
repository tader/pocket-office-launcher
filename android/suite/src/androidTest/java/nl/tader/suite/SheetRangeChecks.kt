package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import nl.tader.bridge.Native
import nl.tader.sheet.SheetApp
import nl.tader.toolkit.EpocActivity
import nl.tader.toolkit.EpocCommandProvider
import nl.tader.toolkit.UiStyle
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

/** Exercises an isolated worksheet, including persisted widths and range formatting. */
object SheetRangeChecks {
 fun run(i:Instrumentation,a:Activity){
  fun request(r:JSONObject):Any{r.put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath);val out=JSONObject(String(Native.request(r.toString().toByteArray()),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun ui(test:()->Boolean):Boolean{var value=false;i.runOnMainSync{value=test()};return value}
  fun await(message:String,test:()->Boolean){val end=SystemClock.uptimeMillis()+6000;while(!test()){check(SystemClock.uptimeMillis()<end){message};SystemClock.sleep(60);i.waitForIdleSync()}}
  fun key(code:Int,meta:Int=0){val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,0,code,0,meta));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),1,code,0,meta));i.waitForIdleSync()}
  fun selected(range:String)=ui{all(a.window.decorView).first{it.tag=="sheet-grid"}.contentDescription.toString().startsWith("Sheet-raster, $range,")}
  val id=(request(JSONObject().put("op","save").put("kind","sheet").put("title","QA-bereik-${System.currentTimeMillis()}").put("body",JSONObject().put("cells",JSONObject().put("A1","1")))) as JSONObject).getLong("id")
  fun saved():JSONObject{val docs=request(JSONObject().put("op","list")) as JSONArray;return (0 until docs.length()).map{docs.getJSONObject(it)}.first{it.getLong("id")==id}}
  fun command(id:String){i.runOnMainSync{all(a.window.decorView).filterIsInstance<EpocCommandProvider>().first{p->p.menuCommands().any{it.id==id}}.menuCommands().single{it.id==id}.action()};i.waitForIdleSync()}
  fun pointer(x:Float,y:Float,meta:Int=0,endX:Float=x){val now=SystemClock.uptimeMillis();i.sendPointerSync(MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,x,y,meta));if(endX!=x)i.sendPointerSync(MotionEvent.obtain(now,now+30,MotionEvent.ACTION_MOVE,endX,y,meta));i.sendPointerSync(MotionEvent.obtain(now,now+60,MotionEvent.ACTION_UP,endX,y,meta));i.waitForIdleSync()}
  val shift=KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
  val ctrl=KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
  val previousTheme=UiStyle.current().id
  try{
   i.runOnMainSync{(a as EpocActivity).open(SheetApp(saved()))};i.waitForIdleSync();await("A1 ontbreekt"){selected("A1")}
   key(KeyEvent.KEYCODE_DPAD_RIGHT,shift);key(KeyEvent.KEYCODE_DPAD_DOWN,shift);await("Bereik ontbreekt"){selected("A1:B2")}
   key(KeyEvent.KEYCODE_B,ctrl)
   await("Bereikopmaak niet bewaard"){val f=saved().getJSONObject("body").optJSONObject("formats");listOf("A1","A2","B1","B2").all{f?.optJSONObject(it)?.optBoolean("bold")==true}}
   key(KeyEvent.KEYCODE_DPAD_RIGHT);await("Enkele selectie ontbreekt"){selected("C2")}
   key(KeyEvent.KEYCODE_SPACE,ctrl);await("Kolomselectie ontbreekt"){selected("C1:C100")}
   key(KeyEvent.KEYCODE_SPACE,shift);await("Rijselectie ontbreekt"){selected("A2:Z2")}
   key(KeyEvent.KEYCODE_DPAD_LEFT);await("Terug naar cel mislukt"){selected("B2")}
   command("sheet.format.column-width");key(KeyEvent.KEYCODE_1);key(KeyEvent.KEYCODE_8);key(KeyEvent.KEYCODE_0);key(KeyEvent.KEYCODE_ENTER)
   await("Kolombreedte niet bewaard"){saved().getJSONObject("body").optJSONObject("columnWidths")?.optInt("B")==180}
   val stored=saved();i.runOnMainSync{(a as EpocActivity).open(SheetApp(stored))};i.waitForIdleSync()
   check(saved().getJSONObject("body").getJSONObject("columnWidths").getInt("B")==180)
   var x=0f;var y=0f;var defaultWidth=0f;val density=a.resources.displayMetrics.density
   i.runOnMainSync{val grid=all(a.window.decorView).first{it.tag=="sheet-grid"};val pos=IntArray(2);grid.getLocationOnScreen(pos);x=pos[0].toFloat();y=pos[1].toFloat();defaultWidth=((grid.width*grid.scaleX-34*density)/6).coerceAtLeast(88*density)}
   val gutter=34*density;val heading=27*density;val rowHeight=29*density
   pointer(x+gutter+defaultWidth/2,y+heading/2);await("Kolomkop selecteert niet"){selected("A1:A100")}
   pointer(x+gutter/2,y+heading+2.5f*rowHeight);await("Rijkop selecteert niet"){selected("A3:Z3")}
   pointer(x+gutter+defaultWidth+90*density,y+heading+2.5f*rowHeight)
   pointer(x+gutter+defaultWidth+180*density+defaultWidth*1.5f,y+heading+4.5f*rowHeight,shift)
   await("Shift-klik selecteert geen bereik"){selected("B3:D5")}
   i.waitForIdleSync();SystemClock.sleep(250)
   i.uiAutomation.takeScreenshot()?.let{bitmap->File(i.targetContext.filesDir,"qa-sheet-range.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
   i.runOnMainSync{UiStyle.set(a,"dark")};i.waitForIdleSync();SystemClock.sleep(250);check(selected("B3:D5"))
   i.uiAutomation.takeScreenshot()?.let{bitmap->File(i.targetContext.filesDir,"qa-sheet-range-dark.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
   i.runOnMainSync{UiStyle.set(a,previousTheme)};i.waitForIdleSync()
   pointer(x+gutter+defaultWidth,y+heading/2,endX=x+gutter+defaultWidth+30*density)
   await("Slepen bewaart kolombreedte niet"){saved().getJSONObject("body").optJSONObject("columnWidths")?.optInt("A")==((defaultWidth/density)+30).roundToInt()}
  }finally{i.runOnMainSync{UiStyle.set(a,previousTheme)};request(JSONObject().put("op","delete").put("id",id))}
 }
}
