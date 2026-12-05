package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import nl.tader.toolkit.EpocActivity
import nl.tader.toolkit.EpocShell
import nl.tader.toolkit.UiStyle

object SprintFiveChecks {
 fun run(i:Instrumentation,a:Activity){
  check(i.targetContext.packageName=="nl.tader.pocketoffice.fixture")
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun ui(block:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it}}
  fun key(code:Int){val t=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(t,t,0,code,0));i.sendKeySync(KeyEvent(t,SystemClock.uptimeMillis(),1,code,0));i.waitForIdleSync()}
  for(name in listOf("System","Agenda","Word","Sheet","Chat","Email","SSH","Mijnenveger")){
   ui{(a as EpocActivity).activate(name)};i.waitForIdleSync()
   ui{val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();val top=shell.getChildAt(0) as ViewGroup;val rail=(shell.getChildAt(1) as ViewGroup).getChildAt(1) as ViewGroup
    check(top.descendantFocusability==ViewGroup.FOCUS_BLOCK_DESCENDANTS&&rail.descendantFocusability==ViewGroup.FOCUS_BLOCK_DESCENDANTS){"$name chrome focus not blocked"}
    for(v in all(top)+all(rail))if(v.isFocusable&&v.isShown)check(!v.requestFocus()){ "$name chrome received focus: ${v.contentDescription}" }
    val clock=all(rail).first{it.javaClass.simpleName=="EpocClock"};val holder=clock.parent as View;val b=Bitmap.createBitmap(holder.width,holder.height,Bitmap.Config.ARGB_8888);holder.draw(Canvas(b));val line=UiStyle.current().border;val y=0;check((1 until b.width).count{x->b.getPixel(x,y)==line}<b.width/2){"$name clock has top line"};b.recycle()
   }
   for(code in listOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_TAB)){
    key(code);ui{val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();val top=shell.getChildAt(0) as ViewGroup;val rail=(shell.getChildAt(1) as ViewGroup).getChildAt(1) as ViewGroup;check(!top.hasFocus()&&!rail.hasFocus()){ "$name key $code focused chrome" }}
   }
  }
  ui{(a as EpocActivity).activate("System");(a as EpocActivity).globalAltShortcut(false)};i.waitForIdleSync()
  ui{check((a as EpocActivity).captureUiContext().optString("overlay")=="dock");check(a.currentFocus!=null){"App panel has no focus"}}
  key(KeyEvent.KEYCODE_DPAD_RIGHT);key(KeyEvent.KEYCODE_ESCAPE)
 }
}
