package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import nl.tader.bridge.Native
import nl.tader.toolkit.EpocActivity
import org.json.*
import java.io.File

/** Tests its own folder, document and Settings launch item; removes those records afterwards. */
object SystemChecks {
 private fun uiNoDeletedDocument(i:Instrumentation,a:Activity,id:Long):Boolean{
  fun contains(v:View):Boolean=(v.tag as? nl.tader.toolkit.DocumentSession)?.id==id||(v is ViewGroup&&(0 until v.childCount).any{contains(v.getChildAt(it))})
  var clean=false;i.runOnMainSync{clean=!contains(a.window.decorView)};return clean
 }
 fun run(i:Instrumentation,a:Activity,cleanupSuffix:String?=null){
  fun key(code:Int,meta:Int=0){AltPacing.gap(code);val now=SystemClock.uptimeMillis();i.sendKeySync(KeyEvent(now,now,0,code,0,meta));i.sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),1,code,0,meta));i.waitForIdleSync()}
  fun nodes(n:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> = if(n==null)emptyList()else listOf(n)+(0 until n.childCount).flatMap{nodes(n.getChild(it))}
  fun views(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList())
  fun await(what:String,test:()->Boolean){val until=SystemClock.uptimeMillis()+6000;while(!test()){check(SystemClock.uptimeMillis()<until){what};SystemClock.sleep(80);i.waitForIdleSync()}}
  fun node(label:String)=nodes(i.uiAutomation.rootInActiveWindow).firstOrNull{it.contentDescription?.toString()==label||it.text?.toString()?.substringBefore(" (")?.equals(label,true)==true}
  fun click(label:String){
   fun target()=nodes(i.uiAutomation.rootInActiveWindow).firstOrNull{(it.contentDescription?.toString()==label||it.text?.toString()?.substringBefore(" (")?.equals(label,true)==true)&&it.className?.toString()!="android.widget.EditText"}
   await("Missing $label"){target()!=null};check(target()!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)){"Cannot click $label"};i.waitForIdleSync()}
  fun confirmDelete(name:String,cancel:Boolean=false){try{await("Unexpected deletion target; expected $name"){node("$name verwijderen?")!=null}}catch(e:IllegalStateException){val visible=nodes(i.uiAutomation.rootInActiveWindow).mapNotNull{it.text?.toString()}.filter{it.isNotBlank()};throw IllegalStateException("Unexpected deletion target; expected $name; visible=$visible",e)};click(if(cancel)"Annuleren"else "Verwijderen");await("System window did not regain focus"){a.hasWindowFocus()}}
  fun set(label:String,value:String){await("Missing $label"){node(label)!=null};check(node(label)!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)}));i.waitForIdleSync()}
  fun shot(name:String){i.waitForIdleSync();SystemClock.sleep(300);val bitmap=i.uiAutomation.takeScreenshot()?:error("Screenshot");File(i.targetContext.filesDir,"qa-$name.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
  fun tapItem(name:String){
   i.runOnMainSync{val g=views(a.window.decorView).filterIsInstance<android.widget.GridView>().first();val index=(0 until g.adapter.count).first{(g.adapter.getItem(it) as JSONObject).optString("name")==name};g.setSelection(index)}
   i.waitForIdleSync();SystemClock.sleep(120)
   val rect=android.graphics.Rect()
   await("Item not visible: $name"){var visible=false;i.runOnMainSync{val tile=views(a.window.decorView).firstOrNull{it.contentDescription=="System-item: $name"};visible=tile!=null&&tile.getGlobalVisibleRect(rect)&&rect.height()>=tile.height/2};visible}
   val x=rect.exactCenterX();val y=rect.exactCenterY();val now=SystemClock.uptimeMillis()
   i.sendPointerSync(MotionEvent.obtain(now,now,0,x,y,0));i.sendPointerSync(MotionEvent.obtain(now,now+40,1,x,y,0));i.waitForIdleSync()
  }
  fun request(r:JSONObject):Any {r.put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath);val out=JSONObject(String(Native.request(r.toString().toByteArray(Charsets.UTF_8)),Charsets.UTF_8));check(out.getBoolean("ok")){out.toString()};return out.get("value")}
  fun items():List<JSONObject>{val array=request(JSONObject().put("op","system_list")) as JSONArray;return (0 until array.length()).map{array.getJSONObject(it)}}
  fun menu(group:Int,label:String){key(KeyEvent.KEYCODE_M,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);i.runOnMainSync{views(a.window.decorView).filterIsInstance<android.widget.TextView>().first{it.text.toString()==listOf("Bestand","Bewerken","Beeld","Extra")[group]}.performClick()};i.waitForIdleSync()
   // The §2 rail buttons now carry the full command label as contentDescription too; take the menu row (the overlay is
   // the last child of the stage), otherwise the rail button runs the command and the menu stays open over the grid.
   var command:View?=null;i.runOnMainSync{command=views(a.window.decorView).lastOrNull{it.contentDescription?.toString()==label}}
   check(command!=null){"Missing menu command $label"};i.runOnMainSync{command!!.performClick()};i.waitForIdleSync()
  }
  fun hasItem(name:String):Boolean{var found=false;i.runOnMainSync{found=views(a.window.decorView).any{it.contentDescription=="System-item: $name"}};return found}
  fun showSystem(){i.runOnMainSync{(a as EpocActivity).activate("System")};i.waitForIdleSync()}
  cleanupSuffix?.let{old->
   val stale=items().firstOrNull{it.optString("name")=="Testmap-$old"&&it.optString("kind")=="folder"}
   if(stale!=null){val key=stale.getString("key");for(child in items().filter{it.optString("parent")==key}){
    when{child.optString("kind")=="document"&&child.optString("name")=="Testdocument-$old"->request(JSONObject().put("op","delete").put("id",child.getJSONObject("document").getLong("id")))
     child.optString("kind")=="launch"&&child.optString("target").startsWith("com.android.settings/")->request(JSONObject().put("op","system_delete").put("key",child.getString("key")))}
   };request(JSONObject().put("op","system_delete").put("key",key))}
  }
  val suffix=System.currentTimeMillis().toString();val folderName="Testmap-$suffix";var docName="Testdocument-$suffix"
  var folderKey:String?=null;var documentId:Long?=null;var launchKey:String?=null
  val hadWord=items().any{it.optString("key")=="app:Word"}
  if(!hadWord)request(JSONObject().put("op","system_restore_app").put("key","app:Word").put("target","Word"))
  try {
   showSystem();await("System not loaded"){hasItem("Word")};shot("system-root");key(KeyEvent.KEYCODE_W);key(KeyEvent.KEYCODE_ENTER);await("Type-ahead/Enter did not open Word"){a.title=="Word"};showSystem();await("System did not resume"){hasItem("Word")}
   key(KeyEvent.KEYCODE_F,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);set("Itemnaam",folderName);click("OK")
   await("Folder not saved"){items().any{it.optString("name")==folderName}};folderKey=items().first{it.optString("name")==folderName}.getString("key")
   await("Folder not displayed"){hasItem(folderName)};shot("system-new-folder")
   key(KeyEvent.KEYCODE_N,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);click("Word-document");set("Itemnaam",docName);click("OK")
   await("Document not saved"){items().any{it.optString("name")==docName}};documentId=items().first{it.optString("name")==docName}.getJSONObject("document").getLong("id")
   tapItem(docName);await("Word fixture did not open"){a.title=="Word"};showSystem();await("Fixture absent"){hasItem(docName)}
   menu(1,"Naam wijzigen…");val renamed=docName+"-renamed";set("Itemnaam",renamed);click("OK");docName=renamed
   await("Rename not saved"){items().any{it.optString("name")==docName&&it.optJSONObject("document")?.optLong("id")==documentId}}
   // The newly created document is selected; move it with the real menu and folder chooser.
   await("Document not displayed"){hasItem(docName)};menu(1,"Verplaatsen naar…");click("Documenten › $folderName")
   await("Move not persisted"){items().first{it.optString("name")==docName}.optString("parent")==folderKey}
   tapItem(folderName);await("Moved document not shown in folder"){hasItem(docName)}
   menu(0,"Android-app toevoegen")
   val pm=i.targetContext.packageManager
   val target=pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0).first{it.activityInfo.packageName=="com.android.settings"}
   val settingsName=target.loadLabel(pm).toString()
   set("Android-app zoeken",settingsName);click(settingsName)
   await("Android launch item not saved"){items().any{it.optString("kind")=="launch"&&it.optString("parent")==folderKey}}
   launchKey=items().first{it.optString("kind")=="launch"&&it.optString("parent")==folderKey}.getString("key")
   await("Mixed folder not displayed"){hasItem(settingsName)};shot("system-folder")
   tapItem(settingsName)
   await("Settings launch failed"){i.uiAutomation.rootInActiveWindow?.packageName?.toString()=="com.android.settings"}
   shot("system-launch")
   val backTime=SystemClock.uptimeMillis()
   i.uiAutomation.injectInputEvent(KeyEvent(backTime,backTime,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK,0),true)
   i.uiAutomation.injectInputEvent(KeyEvent(backTime,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BACK,0),true)
   await("Suite did not return"){a.hasWindowFocus()}
   // Window focus returns before Android 8 finishes the cross-task exit animation.
   SystemClock.sleep(700);i.waitForIdleSync()
   tapItem(docName);await("Document did not open in Word"){a.title=="Word"}
   showSystem();i.sendStringSync(docName);i.waitForIdleSync()
   val deletedId=documentId!!
   // Cancel first: deleting a document must show its concrete name before any change.
   key(KeyEvent.KEYCODE_D,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);shot("system-delete");confirmDelete(docName,true)
   check(items().any{it.optString("name")==docName})
   key(KeyEvent.KEYCODE_D,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);confirmDelete(docName)
   await("Document was not deleted"){items().none{it.optString("name")==docName}};documentId=null
   await("Deleted document still displayed"){!hasItem(docName)}
   // The only remaining item in the folder is our Android shortcut.
   await("Shortcut not shown after deletion"){hasItem(settingsName)}
   key(KeyEvent.KEYCODE_FORWARD_DEL);confirmDelete(settingsName)
   await("Android shortcut not deleted"){items().none{it.optString("key")==launchKey}};launchKey=null
   await("Deleted shortcut still displayed"){!hasItem(settingsName)}
   pm.getActivityInfo(android.content.ComponentName(target.activityInfo.packageName,target.activityInfo.name),0)
   key(KeyEvent.KEYCODE_DEL);await("Parent navigation failed"){hasItem(folderName)}
   key(KeyEvent.KEYCODE_D,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);confirmDelete(folderName)
   await("Empty folder not deleted"){items().none{it.optString("key")==folderKey}};folderKey=null
   await("Deleted folder still displayed"){!hasItem(folderName)}
   tapItem("Word");await("Word did not open after deleting its document"){a.title=="Word"}
   check(uiNoDeletedDocument(i,a,deletedId)){"Deleted document editor was still cached"}
  } catch(e:Throwable){shot("system-failed");throw e} finally {
   documentId?.let{request(JSONObject().put("op","delete").put("id",it))}
   launchKey?.let{request(JSONObject().put("op","system_delete").put("key",it))}
   folderKey?.let{request(JSONObject().put("op","system_delete").put("key",it))}
   if(!hadWord)request(JSONObject().put("op","system_delete").put("key","app:Word"))
  }
 }
}
