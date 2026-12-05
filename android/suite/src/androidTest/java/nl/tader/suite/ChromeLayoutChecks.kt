package nl.tader.suite
import android.app.*
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
object ChromeLayoutChecks{
 fun run(i:Instrumentation,a:Activity){
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun ui(block:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it}}
  for(name in listOf("System","Word","Sheet","Agenda","Chat","Email")){
   ui{(a as EpocActivity).activate(name)};i.waitForIdleSync()
   ui{val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();val right=shell.rightVisible();val top=shell.topVisible();shell.toggleRight();check(shell.rightVisible()!=right);shell.toggleRight();check(shell.rightVisible()==right);if(shell.hasTop()){shell.toggleTop();check(shell.topVisible()!=top);shell.toggleRight();shell.toggleTop();shell.toggleRight();check(shell.topVisible()==top&&shell.rightVisible()==right)}}
  }
  var positives=0;var negatives=0;var keysDialog:AlertDialog?=null
  ui{keysDialog=EpocDialogBuilder(a).setTitle("QA keyboard").setNegativeButton("Annuleren"){_,_->negatives++}.setPositiveButton("Verwijderen"){_,_->positives++}.show();keysDialog!!.getButton(-2).requestFocus()}
  fun chord(){val t=android.os.SystemClock.uptimeMillis();val ctrl=KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON;i.sendKeySync(KeyEvent(t,t,0,KeyEvent.KEYCODE_CTRL_LEFT,0,ctrl));i.sendKeySync(KeyEvent(t,t,0,KeyEvent.KEYCODE_ENTER,0,ctrl));i.sendKeySync(KeyEvent(t,t,1,KeyEvent.KEYCODE_ENTER,0,ctrl));i.sendKeySync(KeyEvent(t,t,1,KeyEvent.KEYCODE_CTRL_LEFT,0,0));i.waitForIdleSync()}
  i.waitForIdleSync();val deadline=android.os.SystemClock.uptimeMillis()+5000;while(keysDialog?.window?.decorView?.hasWindowFocus()!=true){check(android.os.SystemClock.uptimeMillis()<deadline);android.os.SystemClock.sleep(40)}
  chord();ui{if(positives!=1||negatives!=0){val now=android.os.SystemClock.uptimeMillis();val handled=keysDialog!!.window!!.callback.dispatchKeyEvent(KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER,0,KeyEvent.META_CTRL_ON));error("Injected Ctrl+Enter failed; directHandled=$handled positive=$positives negative=$negatives")}}
  var parent:AlertDialog?=null
  ui{parent=EpocDialogBuilder(a).setTitle("QA parent").setView(EditText(a).apply{setText("unsaved QA");contentDescription="QA draft"}).setNegativeButton("Annuleren",null).show()}
  // Without a leftover capture draft (an earlier run's cancel keeps one), Ctrl+Alt+F would show the resume prompt.
  FeedbackDraftGuard.fresh(i.targetContext){ui{val now=android.os.SystemClock.uptimeMillis();parent!!.window!!.callback.dispatchKeyEvent(KeyEvent(now,now,0,KeyEvent.KEYCODE_F,0,KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON))};val end=android.os.SystemClock.uptimeMillis()+10000;while(true){var ready=false;ui{ready=PopupRegistry.active().size>=2};if(ready)break;check(android.os.SystemClock.uptimeMillis()<end){"Feedback editor timed out"};android.os.SystemClock.sleep(50)};ui{val dialog=PopupRegistry.active().last();check(all(dialog.window!!.decorView).filterIsInstance<EditText>().any{it.hint=="Wat kan beter?"});dialog.cancel();check(parent!!.isShowing);check(all(parent!!.window!!.decorView).filterIsInstance<EditText>().first().text.toString()=="unsaved QA");parent!!.dismiss()};i.waitForIdleSync()}
  ui{val prefs=i.targetContext.getSharedPreferences("global",0);val old=prefs.getString("language",null);val caption=TextView(a);val userText=EditText(a).apply{setText("Bewaren")};Ui.bind(caption,"Bewaren");prefs.edit().putString("language","en").commit();Ui.refresh();check(caption.text=="Save");check(userText.text.toString()=="Bewaren");prefs.edit().putString("language","nl").commit();Ui.refresh();check(caption.text=="Bewaren");check(Ui.text("File")=="Bestand");val e=prefs.edit();if(old==null)e.remove("language")else e.putString("language",old);e.commit();Ui.refresh()}
  var chosen:java.time.LocalDate?=null
  ui{DateChooser.show(a,java.time.LocalDate.of(2024,1,31)){chosen=it}}
  ui{val d=PopupRegistry.active().last() as AlertDialog;val field=all(d.window!!.decorView).filterIsInstance<EditText>().first();field.setText("2024-02-30");d.getButton(-1).performClick();check(field.error!=null&&d.isShowing);field.setText("2024-02-29");d.getButton(-1).performClick();check(chosen==java.time.LocalDate.of(2024,2,29))}
  ui{(a as EpocActivity).activate("System")}
 }
}
