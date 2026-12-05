package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.os.SystemClock
import android.view.*
import android.widget.Button
import nl.tader.toolkit.EpocActivity
import java.io.File

object RailChecks{
 fun run(i:Instrumentation,a:Activity){
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  // The rail is stacked (24dp icon above the label, toolkit §2), so the icon is the TOP compound drawable. Only the
  // rail's own buttons count: toolbar selectors elsewhere in the window are Buttons too.
  for((name,count) in listOf("System" to 5,"Agenda" to 3,"Word" to 2,"Sheet" to 4)){
   i.runOnMainSync{(a as EpocActivity).activate(name)};i.waitForIdleSync();SystemClock.sleep(250)
   var valid=false;var detail="";i.runOnMainSync{val views=all(a.window.decorView);val shell=views.filterIsInstance<nl.tader.toolkit.EpocShell>().first();val clock=views.first{it.javaClass.simpleName=="EpocClock"};val rail=(clock.parent as View).parent as ViewGroup
    val buttons=(0 until rail.childCount).map{rail.getChildAt(it)}.filterIsInstance<Button>().filter{it.visibility==View.VISIBLE}
    val enabled=shell.railCommands.count{it.enabled}
    detail="buttons=${buttons.size} expected=$count rail=$enabled icons=${buttons.map{it.compoundDrawables.map{d->d!=null}}} clock=${clock.width}x${clock.height}"
    valid=buttons.size==count&&buttons.all{it.compoundDrawables[1]!=null&&it.compoundDrawables[0]==null}&&clock.width==clock.height&&clock.width>0}
   check(valid){"Icon rail or square clock failed: $name ($detail)"}
   val b=i.uiAutomation.takeScreenshot()?:error("Screenshot");File(i.targetContext.filesDir,"qa-rail-${name.lowercase()}.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()
  }
 }
}
