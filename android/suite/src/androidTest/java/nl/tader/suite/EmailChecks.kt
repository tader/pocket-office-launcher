package nl.tader.suite
import android.app.*
import android.os.*
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
object EmailChecks{
 fun run(i:Instrumentation,a:Activity){
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun ui(block:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it}}
  fun await(test:()->Boolean){val until=SystemClock.uptimeMillis()+60000;while(true){var done=false;ui{done=test()};if(done)return;check(SystemClock.uptimeMillis()<until){"Email timeout: "+all(a.window.decorView).filterIsInstance<TextView>().joinToString(" | "){it.text.toString().take(80)}};SystemClock.sleep(100)}}
  ui{(a as EpocActivity).activate("Email")}
  // §8: the visible "Gesynchroniseerd · …" line is gone (status moved to EpocStatusProvider/Status dialog; the strip only
  // shows warnings). Wait for the loaded mailbox instead: account and collection bound and the first page rendered.
  await{all(a.window.decorView).filterIsInstance<FeedbackContextProvider>().firstOrNull()?.feedbackContext()?.let{it.optString("account").isNotEmpty()&&it.optString("collection").isNotEmpty()&&it.optInt("pageItems")>0}==true}
  ui{val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();check(shell.app=="Email");check(shell.hasTop());val provider=all(a.window.decorView).filterIsInstance<FeedbackContextProvider>().first();val data=provider.feedbackContext();check(data.optString("account").isNotEmpty());check(data.optString("collection").isNotEmpty());check(!data.toString().contains("Bearer"));shell.toggleRight();shell.toggleTop();check(!shell.rightVisible()&&!shell.topVisible());shell.toggleRight();shell.toggleTop();val zoom=all(a.window.decorView).filterIsInstance<ContentZoom>().first();val before=zoom.value();zoom.step(1);check(zoom.value()>=before);zoom.setZoom(before)}
  fun key(code:Int,meta:Int){AltPacing.gap(code);val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,0,code,0,meta));i.sendKeySync(KeyEvent(now,now,1,code,0,meta));i.waitForIdleSync()}
  key(KeyEvent.KEYCODE_K,KeyEvent.META_CTRL_ON);ui{val dialog=PopupRegistry.active().last()as AlertDialog;check(dialog.listView.adapter.count>=1);dialog.dismiss()}
  key(KeyEvent.KEYCODE_N,KeyEvent.META_CTRL_ON);await{PopupRegistry.active().isNotEmpty()};ui{val dialog=PopupRegistry.active().last()as AlertDialog;check(all(dialog.window!!.decorView).filterIsInstance<EditText>().any{it.contentDescription=="Bericht"});dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()}
  await{PopupRegistry.active().isEmpty()};FeedbackDraftGuard.fresh(i.targetContext){ui{val now=SystemClock.uptimeMillis();check(a.dispatchKeyShortcutEvent(KeyEvent(now,now,0,KeyEvent.KEYCODE_F,0,KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON)))};await{PopupRegistry.active().isNotEmpty()};ui{val dialog=PopupRegistry.active().last();check(all(dialog.window!!.decorView).filterIsInstance<EditText>().any{it.hint=="Wat kan beter?"});dialog.cancel()};i.waitForIdleSync()}
  await{PopupRegistry.active().isEmpty()};val bitmap=i.uiAutomation.takeScreenshot()?:error("Email screenshot failed");java.io.File(i.targetContext.filesDir,"qa-email.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
 }
}
