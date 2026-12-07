package nl.tader.suite
import android.os.Bundle
import nl.tader.toolkit.*
import nl.tader.system.SystemApp
import nl.tader.agenda.AgendaApp
import nl.tader.agent.AgentApp
import nl.tader.email.EmailApp
import nl.tader.word.WordApp
import nl.tader.sheet.SheetApp
import nl.tader.ssh.SshApp
import nl.tader.mines.MinesApp
import nl.tader.freecell.FreeCellApp
import nl.tader.browser.BrowserApp
import nl.tader.browser.BrowserFilePicker
import nl.tader.memo.MemoApp
import nl.tader.ssh.SshFilePicker
class MainActivity:EpocActivity(){
 override fun onResume(){super.onResume();GlobalAltAccessibilityService.pocketOfficeForeground=true;LiveSync.resume(this);OfficeSync.request(0);FeedbackSync.run(applicationContext)}
 override fun onPause(){GlobalAltAccessibilityService.pocketOfficeForeground=false;LiveSync.pause(this);super.onPause()}
 @Deprecated("Activity result bridge for file pickers") override fun onActivityResult(request:Int,result:Int,data:android.content.Intent?){if(!OfficeFilePicker.result(request,result,data)&&!BrowserFilePicker.result(this,request,result,data)&&!SshFilePicker.result(this,request,result==RESULT_OK,data))super.onActivityResult(request,result,data)}
 override fun onDestroy(){BrowserFilePicker.clear(this);GlobalAltAccessibilityService.pocketOfficeForeground=false;GlobalAltAccessibilityService.contextCaptureProvider=null;GlobalAltAccessibilityService.documentEditorProvider=null;ContextAgent.open=null;LiveSync.dispose(this);super.onDestroy()}
 private fun installBrowserShortcut(){val prefs=getSharedPreferences("suite-app-migrations",0);if(!prefs.getBoolean("browser-shortcut",false)){PinStore(this).add(DockItem.suite("Browser"));prefs.edit().putBoolean("browser-shortcut",true).apply()};if(!prefs.getBoolean("memo-shortcut",false)){PinStore(this).add(DockItem.suite("Memo"));prefs.edit().putBoolean("memo-shortcut",true).apply()}}
 override fun dockDocuments(done:(List<DockItem>)->Unit){nl.tader.bridge.Engine(this).list({array->done((0 until array.length()).map{array.getJSONObject(it)}.filter{it.optString("kind") in listOf("word","sheet")}.map{DockItem.document(it.getLong("id"),it.getString("title"),if(it.getString("kind")=="word")"Word" else "Sheet")})},{error(it)})}
 override fun openDockDocument(item:DockItem,missing:()->Unit){
  val id=item.target.toLongOrNull()?:return missing()
  nl.tader.bridge.Engine(this).call(org.json.JSONObject().put("op","get").put("id",id),{value->
   val doc=value as? org.json.JSONObject
   if(doc==null)missing()else if(!resumeDocument(id))when(doc.optString("kind")){"word"->open(WordApp(doc));"sheet"->open(SheetApp(doc));else->missing()}
  },{error(it)})
 }
 private fun backToList():Boolean {
  val root=window.decorView
  if(root.findViewWithTag<android.view.View>("menu-panel")?.isShown==true){super.dispatchKeyEvent(android.view.KeyEvent(0,android.view.KeyEvent.KEYCODE_BACK));super.dispatchKeyEvent(android.view.KeyEvent(1,android.view.KeyEvent.KEYCODE_BACK));return true}
  if(android.os.Build.VERSION.SDK_INT>=30&&root.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime())==true){window.insetsController?.hide(android.view.WindowInsets.Type.ime());return true}
  fun views(v:android.view.View):List<android.view.View> = listOf(v)+if(v is android.view.ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList()
  val command=views(root).filter{it.isShown}.filterIsInstance<EpocCommandProvider>().flatMap{it.menuCommands()}.firstOrNull{it.id=="agent.back.list"&&it.enabled&&(it.enabledNow?.invoke()!=false)}?:return false
  command.action();return true
 }
 @Deprecated("Legacy Back bridge") override fun onBackPressed(){if(!backToList())super.onBackPressed()}
 override fun dispatchKeyEvent(event:android.view.KeyEvent):Boolean {if(event.keyCode==android.view.KeyEvent.KEYCODE_BACK&&event.action==android.view.KeyEvent.ACTION_UP&&backToList())return true;return super.dispatchKeyEvent(event)}

 override fun onCreate(state:Bundle?){super.onCreate(state);if(android.os.Build.VERSION.SDK_INT>=33)onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT){onBackPressed()};installBrowserShortcut();GlobalAltAccessibilityService.contextCaptureProvider={captureAgentContext()};GlobalAltAccessibilityService.documentEditorProvider={if(GlobalAltAccessibilityService.pocketOfficeForeground)activeAgentDocumentEditor() else null};ContextAgent.open=::openContextChat;GlobalSettings.server={ServerSetup.show(this)};GlobalSettings.update={AppUpdate.show(it)};GlobalSettings.sprints={SprintFeedback.show(it)};OfficeUpdates.review={ConflictReview.show(this)};FeedbackCapture.changed={FeedbackSync.run(applicationContext)};FeedbackSync.run(applicationContext);getSystemService(android.app.job.JobScheduler::class.java).schedule(android.app.job.JobInfo.Builder(7141,android.content.ComponentName(this,FeedbackJob::class.java)).setRequiredNetworkType(android.app.job.JobInfo.NETWORK_TYPE_ANY).setPeriodic(15*60*1000L).setPersisted(true).build());val system=SystemApp{doc->when(doc.getString("kind")){"word"->open(WordApp(doc));"sheet"->open(SheetApp(doc));else->open(AgendaApp(documentId=doc.getLong("id")))}};apps.addAll(listOf(system,AgendaApp(),WordApp(),SheetApp(),AgentApp(),HumanChatEntry(),EmailApp(),BrowserApp(),MemoApp(),SshApp(),MinesApp(),FreeCellApp()));open(system);OfficeSync.install(this);LiveSync.install(this);openRequested(intent)}
 /** Extra "app" (a registered suite app name, e.g. "Mijnenveger") switches to that app; used by launcher shortcuts and device tests. */
 override fun onNewIntent(next:android.content.Intent){super.onNewIntent(next);setIntent(next);openRequested(next)}
 private fun openRequested(i:android.content.Intent?){
  if(i?.getBooleanExtra("showServerSetup",false)==true){window.decorView.post{ServerSetup.show(this)};return}
  if(i?.action==GlobalAltAccessibilityService.ACTION_GLOBAL_ALT){globalAltShortcut(i.getBooleanExtra(GlobalAltAccessibilityService.EXTRA_DOUBLE_TAP,false));return}
  i?.getStringExtra("dock-id")?.let{id->DockStore(this,SuiteDock.appNames).items(SuiteDock.appNames).firstOrNull{it.id==id&&it.kind=="bookmark"}?.let{openItem(it)};return}
  i?.getStringExtra("app")?.takeIf{it.isNotBlank()}?.let{activate(it)}
  if(i?.getStringExtra("app")=="Agent"){val session=i.getStringExtra("agentSessionId");val source=i.getStringExtra("agentSourceId");val provider=i.getStringExtra("agentProviderId");if(listOf(session,source,provider).all{!it.isNullOrBlank()&&it.length<=512})apps.filterIsInstance<AgentApp>().firstOrNull()?.openTarget(org.json.JSONObject().put("sessionId",session).put("sourceId",source).put("providerId",provider).toString())}
 }
}
