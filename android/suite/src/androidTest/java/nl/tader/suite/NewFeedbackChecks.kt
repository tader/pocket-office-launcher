package nl.tader.suite
import android.app.*
import android.graphics.*
import android.os.SystemClock
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import java.io.File
object NewFeedbackChecks{
 fun run(i:Instrumentation,a:Activity){
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun ui(f:()->Unit){var failure:Throwable?=null;i.runOnMainSync{try{f()}catch(e:Throwable){failure=e}};i.waitForIdleSync();failure?.let{throw it}}
  fun key(k:Int){AltPacing.gap(k);val t=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(t,t,0,k,0));i.sendKeySync(KeyEvent(t,SystemClock.uptimeMillis(),1,k,0));i.waitForIdleSync()}
  // Chrome lines use the style tokens (Huidig border/ink = #243d34), not pure black.
  fun lines()=setOf(UiStyle.current().border,UiStyle.current().ink)
  val prefs=a.getSharedPreferences("chrome",0);val old=prefs.all.toMap()
  try{
   for(name in listOf("Word","Sheet"))for(right in listOf(true,false)){
    ui{prefs.edit().putBoolean("$name.right",right).putBoolean("$name.top",true).commit();(a as EpocActivity).activate(name);all(a.window.decorView).filterIsInstance<EpocShell>().first().update()};SystemClock.sleep(120)
    ui{val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();val header=shell.getChildAt(0);val bitmap=Bitmap.createBitmap(header.width,header.height,Bitmap.Config.ARGB_8888);shell.draw(Canvas(bitmap));val thickness=(a.resources.displayMetrics.density+.5f).toInt();for(y in header.height-thickness until header.height)check((0 until header.width).all{x->bitmap.getPixel(x,y) in lines()}){"Header line missing: $name/right=$right y=$y"};check((0 until header.width).count{x->bitmap.getPixel(x,header.height-thickness-1) in lines()}<header.width*.1){"Double header line: $name"};bitmap.recycle();if(right){val body=shell.getChildAt(1)as ViewGroup;val rail=body.getChildAt(1);val b=Bitmap.createBitmap(shell.width,shell.height,Bitmap.Config.ARGB_8888);shell.draw(Canvas(b));check(b.getPixel(rail.left,body.top) in lines()){"Broken header/column junction"};check(b.getPixel(rail.left+thickness,body.top) !in lines()){"Doubled separator under title"};b.recycle()}}
    if(name=="Sheet")ui{val address=all(a.window.decorView).first{it.contentDescription=="Celadres"};val formula=address.parent as View;val b=Bitmap.createBitmap(formula.width,formula.height,Bitmap.Config.ARGB_8888);formula.draw(Canvas(b));check((0 until b.width).all{x->b.getPixel(x,b.height-1) in lines()}){"Formula line missing"};b.recycle()}
   }
   ui{(a as EpocActivity).activate("System")};SystemClock.sleep(200)
   ui{all(a.window.decorView).filterIsInstance<Button>().first{it.text.toString()=="Instellingen"}.requestFocus()}
   key(KeyEvent.KEYCODE_DPAD_RIGHT)
   ui{check(a.currentFocus is GridView||all(a.window.decorView).filterIsInstance<GridView>().any{it.hasFocus()}){"Arrow escaped System grid"}}
   repeat(30){key(KeyEvent.KEYCODE_DPAD_RIGHT)};repeat(30){key(KeyEvent.KEYCODE_DPAD_DOWN)}
   ui{check(all(a.window.decorView).filterIsInstance<GridView>().first().hasFocus()){"Focus escaped at grid boundary"}}
   val b=i.uiAutomation.takeScreenshot()!!;File(i.targetContext.filesDir,"qa-system-keyboard-fixed.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()
  }finally{prefs.edit().clear().apply{old.forEach{(k,v)->putBoolean(k,v as Boolean)}}.commit()}
 }
}
