package nl.tader.suite
import nl.tader.chat.ChatApp
import nl.tader.chat.ChatStore
import android.app.Activity
import android.app.Instrumentation
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import nl.tader.toolkit.*
import java.io.File
/** Run only on the dedicated emulator; never configures accounts or sends provider writes. */
object UiRefreshChecks{
 fun run(i:Instrumentation,a:Activity){
  check(android.os.Build.FINGERPRINT.contains("generic")||android.os.Build.MODEL.contains("sdk")){"UI refresh checks require isolated emulator"}
  fun ui(f:()->Unit){var failure:Throwable?=null;i.runOnMainSync{try{f()}catch(t:Throwable){failure=t}};failure?.let{throw it}}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  val host=a as EpocActivity;val old=UiStyle.current().id
  check(!nl.tader.network.OfficeTransport(a).configured()){ "Use emulator without server credentials" }
  fun doc(kind:String,title:String,body:Any):org.json.JSONObject{val r=org.json.JSONObject().put("op","save").put("kind",kind).put("title",title).put("body",body).put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath);val out=org.json.JSONObject(String(nl.tader.bridge.Native.request(r.toString().toByteArray()),Charsets.UTF_8));check(out.getBoolean("ok"));return org.json.JSONObject().put("id",out.getJSONObject("value").getLong("id")).put("kind",kind).put("title",title).put("body",body)}
  doc("agenda","Mijn agenda",org.json.JSONArray().put(org.json.JSONObject().put("id","ui-meeting").put("date",java.time.LocalDate.now().toString()).put("time","09:00").put("text","Projectoverleg")).put(org.json.JSONObject().put("id","ui-task").put("date",java.time.LocalDate.now().toString()).put("text","Treinkaartje boeken").put("task",true)))
  val word=doc("word","Een reis met ruimte",org.json.JSONObject().put("text","Een reis met ruimte.\n\nEen klein toetsenbord, een helder hoofd.\nEn tijd voor de dingen die ertoe doen.\n\nDe trein vertrekt om negen uur. Op tafel ligt een notitieboek.\n\nMinder zoeken, meer maken."))
  val sheet=doc("sheet","Huishoudbudget",org.json.JSONObject().put("cells",org.json.JSONObject().put("A1","Huishouden").put("B1","Begroot").put("C1","Werkelijk").put("A2","Wonen").put("B2","1200").put("C2","1200").put("A3","Boodschappen").put("B3","400").put("C3","365.50")))
  nl.tader.chat.ChatStore(a).use{store->store.put("ui-sam","Sam","Signal · Privé","human");store.receive("ui-sam",org.json.JSONArray().put(org.json.JSONObject().put("id","ui-one").put("text","Zullen we vrijdag met de trein gaan?").put("created",1)))}
  a.getSharedPreferences("chat-ui",0).edit().putString("tabs","[\"ui-sam\"]").putString("active","ui-sam").commit()
  nl.tader.email.EmailStore(a).use{store->val scope="\ndemo-binding\ndemo-account";store.cache("","accounts",org.json.JSONObject().put("binding","demo-binding").put("connections",org.json.JSONArray().put(org.json.JSONObject().put("id","demo-account").put("name","Persoonlijk").put("operations",org.json.JSONArray()))));store.cache(scope,"folders",org.json.JSONObject().put("items",org.json.JSONArray().put(org.json.JSONObject().put("id","inbox").put("name","Postvak IN").put("role","inbox"))));store.cache(scope,"page:inbox",org.json.JSONObject().put("items",org.json.JSONArray().put(org.json.JSONObject().put("id","sample").put("subject","De eerste schetsen").put("text","Een rustige werkplek met directe bediening.").put("isRead",true).put("from",org.json.JSONArray().put(org.json.JSONObject().put("name","Studio Noord").put("address","studio@example.com"))))))}

  try{
   for(style in listOf("light","dark")){
    ui{UiStyle.set(a,style)}
    for(app in listOf("System","Agenda","Word","Sheet","Chat","Email")){
     ui{if(style=="light"&&app=="Word")host.open(nl.tader.word.WordApp(word))else if(style=="light"&&app=="Sheet")host.open(nl.tader.sheet.SheetApp(sheet))else host.activate(app)};i.waitForIdleSync();SystemClock.sleep(200)
     ui{if(app=="Email"){val list=all(a.window.decorView).filterIsInstance<android.widget.ListView>().firstOrNull();if(list!=null&&list.count>0)list.performItemClick(list.getChildAt(0),0,0)};val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first();check(shell.app==app);val r=shell.rightVisible();val t=shell.topVisible();shell.toggleRight();check(shell.rightVisible()!=r);shell.toggleRight();if(shell.hasTop()){shell.toggleTop();shell.toggleTop();check(shell.topVisible()==t)}}
     val b=i.uiAutomation.takeScreenshot()?:error("No screenshot");File(i.targetContext.filesDir,"qa-ui-$style-$app.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};b.recycle()
     if(app=="Agenda"){
      ui{host.commandMenu();all(a.window.decorView).filterIsInstance<android.widget.TextView>().last{it.text.toString()=="Beeld"}.performClick()};i.waitForIdleSync()
      ui{check(host.captureUiContext().getString("menuGroup")=="Beeld"){"Beeld not open"};check(!host.captureUiContext().getString("commandId").startsWith("submenu:")){"Expected direct initial action"}}
      ui{fun key(code:Int){AltPacing.gap(code);val now=SystemClock.uptimeMillis();host.dispatchKeyEvent(android.view.KeyEvent(now,now,android.view.KeyEvent.ACTION_DOWN,code,0))};key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT);check(host.captureUiContext().getString("menuGroup")!="Beeld"){"Right did not switch group"};key(android.view.KeyEvent.KEYCODE_DPAD_LEFT);check(host.captureUiContext().getString("menuGroup")=="Beeld"){"Left did not return"};check(!host.captureUiContext().getString("commandId").startsWith("section:")){"Header selected"}};i.waitForIdleSync()
      SystemClock.sleep(200);val m=i.uiAutomation.takeScreenshot()?:error("No menu screenshot");File(i.targetContext.filesDir,"qa-ui-$style-menu.png").outputStream().use{m.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};m.recycle();ui{host.commandMenu()}
     }

    }
   }
   ui{host.activate("Word")};i.waitForIdleSync()
   var editor:EditText?=null;ui{editor=all(a.window.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Word tekst"};editor!!.setText("UI theme state proof");editor!!.setSelection(3,8)}
   for(style in listOf("light","dark")){ui{UiStyle.set(a,style);check(editor!!.text.toString()=="UI theme state proof");check(editor!!.selectionStart==3&&editor!!.selectionEnd==8)}}
  }finally{ui{UiStyle.set(a,old);host.activate("System")}}
 }
}
