package nl.tader.suite

import android.app.Instrumentation
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File
import org.json.JSONObject

/** Device chrome/Agenda regression tests. AgendaChecks removes its own temporary entry. */
class ChromeKeyRunner:Instrumentation(){
 private var liveUrl:String?=null
 private var liveToken=""
 private var wasOfficeSuspended=false
 private var calendarUrl:String?=null
 private var calendarToken=""
 private var calendarSource=""
 private var officeUrl:String?=null
 private var officeToken=""
 private var chatUrl:String?=null
 private var chatToken=""
 private var chatDirectoryFixture=false
 private var previousLanguage:String?=null
 private var feedbackParityConfig:String?=null
 private var feedbackParityPhase=0
 private var wasFeedbackSuspended=false
 private var metadataConfig:String?=null
 private var metadataPhase=0
 private var hermesConfig:String?=null
 private var hermesPhase=0
 private var sprintUpdateUrl:String?=null
 private var sprintUpdateToken=""
 private var sprintFeedbackUrl:String?=null
 private var sprintFeedbackToken=""
 private var sprintFeedbackDark=false
 private var onlyContextFixtureSetup=false
 private var onlyContextDocument=false
 private var onlySprintFive=false
 private var onlySprintSix=false
 private var onlyUiRefresh=false
 private var onlyEmail=false
 private var resetContextForLayout=false
 private var onlyContextLayout=false
 private var onlyContextProfiles=false
 private var onlyMenus=false
 private var onlyAgendaColors=false
 private var onlyChromeLayout=false
 private var onlyChat=false
 private var onlyChatTranscript=false
 private var onlyChatLatency=false
 private var onlyFeedbackLatency=false
 private var onlyZoom=false
 private var onlyNewFeedback=false
 private var onlyOfficeLive=false
 private var onlyFeedbackImprovements=false
 private var onlyWord=false
 private var onlyWordPdf=false
 private var onlySprint12Files=false
 private var onlySheet=false
 private var onlySheetRange=false
 private var onlySheetXlsx=false
 private var onlySheetPdf=false
 private var onlySystem=false
 private var onlyBrowserFixture=false
 private var onlyRecovery=false
 private var onlyAgendaDay=false
 private var onlyAgendaDocument=false
 private var cleanupSuffix:String?=null
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);resetContextForLayout=arguments?.getString("resetContext")=="true";onlyContextLayout=arguments?.getString("only")=="context-layout";onlyContextProfiles=arguments?.getString("only")=="context-profiles";onlyMenus=arguments?.getString("only")=="menus";onlyAgendaColors=arguments?.getString("only")=="agenda-colors";onlyBrowserFixture=arguments?.getString("only")=="browser-fixture";sprintUpdateUrl=arguments?.getString("sprintUpdateUrl");sprintUpdateToken=arguments?.getString("sprintUpdateToken")?:"";sprintFeedbackUrl=arguments?.getString("sprintFeedbackUrl");sprintFeedbackToken=arguments?.getString("sprintFeedbackToken")?:"";sprintFeedbackDark=arguments?.getString("sprintFeedbackDark")=="true";wasFeedbackSuspended=FeedbackSync.suspended;feedbackParityConfig=arguments?.getString("feedbackParityConfig");feedbackParityPhase=arguments?.getString("feedbackParityPhase")?.toIntOrNull()?:0;if(feedbackParityConfig!=null)FeedbackSync.suspended=true;wasOfficeSuspended=OfficeSync.suspended;OfficeSync.suspended=true;val prefs=targetContext.getSharedPreferences("global",0);previousLanguage=prefs.getString("language",null);prefs.edit().putString("language","nl").commit();metadataConfig=arguments?.getString("metadataConfig");metadataPhase=arguments?.getString("metadataPhase")?.toIntOrNull()?:0;hermesConfig=arguments?.getString("hermesConfig");hermesPhase=arguments?.getString("hermesPhase")?.toIntOrNull()?:0;if(hermesConfig!=null)FeedbackSync.suspended=true;onlySprintSix=arguments?.getString("only")=="sprint-six";onlySprintFive=arguments?.getString("only")=="sprint-five";onlyContextDocument=arguments?.getString("only")=="context-document";onlyContextFixtureSetup=arguments?.getString("only")=="context-fixture-setup";onlyUiRefresh=arguments?.getString("only")=="ui-refresh";onlyEmail=arguments?.getString("only")=="email";onlyRecovery=arguments?.getString("only")=="office-recovery";onlyAgendaDay=arguments?.getString("only")=="agenda-day";onlyAgendaDocument=arguments?.getString("only")=="agenda-document";onlyChromeLayout=arguments?.getString("only")=="chrome-layout";liveUrl=arguments?.getString("liveUrl");liveToken=arguments?.getString("liveToken")?:"";calendarUrl=arguments?.getString("calendarUrl");calendarToken=arguments?.getString("calendarToken")?:"";calendarSource=arguments?.getString("calendarSource")?:"";officeUrl=arguments?.getString("officeUrl");officeToken=arguments?.getString("officeToken")?:"";chatDirectoryFixture=arguments?.getString("chatDirectoryFixture")=="true";chatUrl=arguments?.getString("chatUrl");chatToken=arguments?.getString("chatToken")?:"";onlyChat=arguments?.getString("only")=="chat";onlyChatTranscript=arguments?.getString("only")=="chat-transcript";onlyChatLatency=arguments?.getString("only")=="chat-latency";onlyFeedbackLatency=arguments?.getString("only")=="feedback-latency";onlyZoom=arguments?.getString("only")=="zoom";onlyNewFeedback=arguments?.getString("only")=="new-feedback";onlyOfficeLive=arguments?.getString("only")=="office-live";onlyFeedbackImprovements=arguments?.getString("only")=="feedback-improvements";onlyWord=arguments?.getString("only")=="word";onlyWordPdf=arguments?.getString("only")=="word-pdf";onlySprint12Files=arguments?.getString("only")=="sprint12-files";onlySheet=arguments?.getString("only")=="sheet";onlySheetRange=arguments?.getString("only")=="sheet-range";onlySheetXlsx=arguments?.getString("only")=="sheet-xlsx";onlySheetPdf=arguments?.getString("only")=="sheet-pdf";onlySystem=arguments?.getString("only")=="system";cleanupSuffix=arguments?.getString("cleanup");start()}
 override fun finish(code:Int,result:Bundle?){FeedbackSync.suspended=wasFeedbackSuspended;OfficeSync.suspended=wasOfficeSuspended;val e=targetContext.getSharedPreferences("global",0).edit();if(previousLanguage==null)e.remove("language")else e.putString("language",previousLanguage);e.commit();runOnMainSync{nl.tader.toolkit.Ui.refresh()};super.finish(code,result)}
 override fun onStart(){val result=Bundle()
  try{
   if(onlyContextFixtureSetup){check(targetContext.packageName=="nl.tader.pocketoffice.fixture");val tokenFile=File(targetContext.filesDir,"context-fixture-token");val token=tokenFile.readText().trim();try{nl.tader.network.OfficeTransport(targetContext).configure("https://pocket.example.org",token)}finally{tokenFile.delete()};result.putString("result","PASS: isolated context fixture configured");finish(Activity.RESULT_OK,result);return}
   fun deviceCommand(command:String){android.os.ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).executeShellCommand(command)).use{it.readBytes()}}
   deviceCommand("input keyevent 224");deviceCommand("wm dismiss-keyguard")
   check(targetContext.getSystemService(android.os.PowerManager::class.java).isInteractive){"Gemini is asleep; open the device before testing"}
   val activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
   runOnMainSync{activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}
   val focusDeadline=SystemClock.uptimeMillis()+5000
   while(!activity.hasWindowFocus()){check(SystemClock.uptimeMillis()<focusDeadline){"Activity has no window focus"};SystemClock.sleep(60)}
   fun key(code:Int,meta:Int=0){AltPacing.gap(code);val now=SystemClock.uptimeMillis();sendKeySync(KeyEvent(now,now,0,code,0,meta));sendKeySync(KeyEvent(now,SystemClock.uptimeMillis(),1,code,0,meta));waitForIdleSync()}
   fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
   fun checkUi(test:()->Boolean){var ok=false;runOnMainSync{ok=test()};check(ok)}
   fun dockVisible()=all(activity.window.decorView).any{it.contentDescription=="System"}
   // Empty groups are hidden now, so "Bestand" is not always a tab; ask the host for the open overlay instead.
   fun menuVisible()=(activity as nl.tader.toolkit.EpocActivity).captureUiContext().getString("overlay")=="menu"
   fun appView():View {val stage=activity.findViewById<FrameLayout>(android.R.id.content).getChildAt(0) as FrameLayout;return (stage.getChildAt(0) as FrameLayout).getChildAt(0)}
   fun shot(name:String){val bitmap=getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).takeScreenshot()?:error("Screenshot failed");File(targetContext.filesDir,"qa-$name.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
   if(sprintUpdateUrl!=null){SprintUpdateChecks.run(this,activity,sprintUpdateUrl!!,sprintUpdateToken);result.putString("result","PASS: verified update reached Android installer");finish(Activity.RESULT_OK,result);return}
   if(sprintFeedbackUrl!=null){SprintFeedbackChecks.run(this,activity,sprintFeedbackUrl!!,sprintFeedbackToken,sprintFeedbackDark);result.putString("result","PASS: sprint feedback keyboard and answer flow");finish(Activity.RESULT_OK,result);return}
   if(onlyBrowserFixture){BrowserDeviceChecks.run(this,activity);result.putString("result","PASS: browser tabs, downloads, uploads, System pins and app-bar bookmark intents");finish(Activity.RESULT_OK,result);return}
   if(onlySprintSix){val ms=EmailOptimisticChecks.run(this,activity);result.putString("result","PASS: optimistic email archive and rollback; input-to-draw-ms="+"%.2f".format(java.util.Locale.ROOT,ms));finish(Activity.RESULT_OK,result);return}
   if(onlySprintFive){SprintFiveChecks.run(this,activity);result.putString("result","PASS: sprint five clock and chrome focus");finish(Activity.RESULT_OK,result);return}
   if(onlyContextDocument){ContextDocumentChecks.run(this,activity);result.putString("result","PASS: isolated Word and Sheet document edits and stale context");finish(Activity.RESULT_OK,result);return}
   if(hermesConfig!=null){result.putString("result",HermesDeviceChecks.run(this,activity,hermesConfig!!,hermesPhase));finish(Activity.RESULT_OK,result);return}
   if(feedbackParityConfig!=null){result.putString("result",FeedbackParityChecks.run(this,activity,feedbackParityConfig!!,feedbackParityPhase));finish(Activity.RESULT_OK,result);return}
   if(metadataConfig!=null){result.putString("result",ChatMetadataChecks.run(this,activity,metadataConfig!!,metadataPhase));finish(Activity.RESULT_OK,result);return}
   if(onlyUiRefresh){UiRefreshChecks.run(this,activity);result.putString("result","PASS: 18 native style/app screens, chrome toggles, live Word selection/text preservation; isolated emulator");finish(Activity.RESULT_OK,result);return}
   if(onlyEmail){EmailChecks.run(this,activity);result.putString("result","PASS: Email production inbox, account picker, composer without sending, toolbar/zoom and feedback on Gemini");finish(Activity.RESULT_OK,result);return}
   if(onlyOfficeLive){val done=java.util.concurrent.CountDownLatch(1);runOnMainSync{OfficeSync.suspended=false;OfficeSync.run(targetContext){done.countDown()}};check(done.await(180,java.util.concurrent.TimeUnit.SECONDS)){"Live Office sync timed out"};val status=nl.tader.toolkit.OfficeUpdates.status();check(status.contains("Geen verbindingsfout")){status};val raw=JSONObject(String(nl.tader.bridge.Native.request(JSONObject().put("db",File(targetContext.filesDir,"pocket.sqlite").absolutePath).put("op","list").toString().toByteArray()),Charsets.UTF_8));check(raw.getBoolean("ok"));val docs=raw.getJSONArray("value");var imported=0;var words=0;var sheets=0;for(n in 0 until docs.length()){val d=docs.getJSONObject(n);when(d.optString("kind")){"word"->words++;"sheet"->sheets++;"agenda"->{val events=d.getJSONArray("body");for(j in 0 until events.length())if(events.getJSONObject(j).has("external"))imported++}}};check(imported>0){"No imported appointments on device"};val syncStatus=JSONObject(String(nl.tader.bridge.Native.request(JSONObject().put("db",File(targetContext.filesDir,"pocket.sqlite").absolutePath).put("op","office_status").toString().toByteArray()),Charsets.UTF_8)).getJSONObject("value");check(syncStatus.getInt("pending")==0){syncStatus.toString()};result.putString("result","PASS: live own-server Office sync, imported=$imported, Word=$words, Sheet=$sheets, pending=0");finish(Activity.RESULT_OK,result);return}
   if(liveUrl!=null){LiveNetworkChecks.run(this,activity,liveUrl!!,liveToken);result.putString("result","PASS: Gemini separate SSE/control IO, metadata arrival, reconnect/resync, Retry-After, auth pause/config recovery, real background/screen-off lifecycle, own-dialog activity, chat source isolation/echo migration");finish(Activity.RESULT_OK,result);return}
   if(calendarUrl!=null){CalendarNetworkChecks.run(this,activity,calendarUrl!!,calendarToken,calendarSource);result.putString("result","PASS: Gemini UI/JNI → own server → fixture Calendar; destination picker, durable intents, exact confirmation, title-only edit, independent strike, reviewed conflict, Esc/Ctrl+Enter delete");finish(Activity.RESULT_OK,result);return}
   if(officeUrl!=null){OfficeNetworkChecks.run(this,activity,officeUrl!!,officeToken);result.putString("result","PASS: Android JNI/outbox → real Rust server, immutable replay, offline edits, imported agenda and completion marks, protected editor refresh, deletion");finish(Activity.RESULT_OK,result);return}
   if(chatUrl!=null){ChatNetworkChecks.run(this,activity,chatUrl!!,chatToken,chatDirectoryFixture);result.putString("result","PASS: Android → own Rust server → mock Switchboard; Keystore token, history, accepted/uncertain writes, reopening without duplicate sends; feedback CRUD, context, screenshot and Ctrl+Enter sync");finish(Activity.RESULT_OK,result);return}
   if(onlyContextLayout){
    if(resetContextForLayout){val prefs=targetContext.getSharedPreferences("context-agent-popup",0);val id=prefs.getString("contextSessionId","").orEmpty();resetContextSession(prefs,prefs.getString("draft:$id","").orEmpty(),nl.tader.agent.AgentTransport(targetContext).binding())}
    ContextLayoutChecks.run(this,activity);result.putString("result","PASS: compact context UI, synthetic chat, 320dp/wide, both themes/languages; no messages sent");finish(Activity.RESULT_OK,result);return}
   if(onlyContextProfiles){
    val transport=nl.tader.agent.AgentTransport(activity)
    val rows=transport.request(transport.binding(),"/v1/chat/sources").getJSONArray("sources")
    val available=(0 until rows.length()).mapNotNull{nl.tader.agent.AgentSource.parse(rows.getJSONObject(it))}.count{it.enabled}
    check(available>0){"No enabled compatible agent profiles returned by the configured server"}
    result.putInt("availableProfiles",available);result.putString("result","PASS: read-only live agent profile discovery; no session or run started")
    finish(Activity.RESULT_OK,result);return
   }
   if(onlyAgendaColors){AgendaColorChecks.run(this,activity);result.putString("result","PASS: document-free calendars and four colored views in both themes/languages, including enlarged overview text");finish(Activity.RESULT_OK,result);return}
   if(onlyMenus){MenuChecks.run(this,activity);result.putString("result","PASS: synthetic cascading menus, exact deep memory, header alignment and overflow, both themes/languages");finish(Activity.RESULT_OK,result);return}
   if(onlyChromeLayout){ChromeLayoutChecks.run(this,activity);result.putString("result","PASS: shell toggles all six apps, nested feedback cancel preserves parent input");finish(Activity.RESULT_OK,result);return}
   if(onlyFeedbackLatency){val ms=FeedbackLatencyChecks.run(this,activity);result.putString("result","PASS: feedback capture and recovery; editor-draw-ms="+"%.2f".format(java.util.Locale.ROOT,ms));finish(Activity.RESULT_OK,result);return}
   if(onlyChatLatency){val ms=ChatLatencyChecks.run(this,activity);result.putString("result","PASS: local chat send; input-to-draw-ms="+"%.2f".format(java.util.Locale.ROOT,ms));finish(Activity.RESULT_OK,result);return}
   if(onlyChatTranscript){ChatTranscriptChecks.run(this,activity);result.putString("result","PASS: real Chat bubbles, own/incoming alignment, width/wrapping, automatic tail following, backreading, consecutive renders, resize, reopen and composer focus");finish(Activity.RESULT_OK,result);return}
   if(onlyChat){ChatChecks.run(this,activity);result.putString("result","PASS: Chat six layouts, mixed sources, drafts/cursors, Ctrl+Tab, closing tabs, offline destination identity; older cached history, channel thread target and main/thread draft isolation");finish(Activity.RESULT_OK,result);return}
   if(onlyNewFeedback){NewFeedbackChecks.run(this,activity);result.putString("result","PASS: aligned single header separator, top-only header, Sheet formula separator, System arrows stay in grid and recover from rail focus");finish(Activity.RESULT_OK,result);return}
   if(onlyFeedbackImprovements){FeedbackImprovementsChecks.run(this,activity);result.putString("result","PASS: Gemini KCM Fn zoom all six apps, menu identities/timeout/app isolation, dock persistence/order/management, single tap exact document, missing target and Android launch");finish(Activity.RESULT_OK,result);return}
   if(onlyZoom){ZoomChecks.run(this,activity);result.putString("result","PASS: zoom in/reset/all apps; document contents unchanged");finish(Activity.RESULT_OK,result);return}
   if(onlySprint12Files){Sprint12FileChecks.run(this,activity);result.putString("result","PASS: Word import and Word/Sheet export through document picker");finish(Activity.RESULT_OK,result);return}
   if(onlyWordPdf){WordPdfChecks.run(this);result.putString("result","PASS: paginated Word PDF export");finish(Activity.RESULT_OK,result);return}
   if(onlyWord){WordChecks.run(this,activity);RailChecks.run(this,activity);result.putString("result","PASS: Word legacy/rich formatting, typing styles, save/reopen; icons and square clocks in all four apps");finish(Activity.RESULT_OK,result);return}
   if(onlySheetPdf){SheetPdfChecks.run(this);result.putString("result","PASS: paginated Sheet PDF export");finish(Activity.RESULT_OK,result);return}
   if(onlySheetXlsx){SheetXlsxChecks.run(this);result.putString("result","PASS: Sheet XLSX export");finish(Activity.RESULT_OK,result);return}
   if(onlySheetRange){SheetRangeChecks.run(this,activity);result.putString("result","PASS: Sheet range formatting and column widths");finish(Activity.RESULT_OK,result);return}
   if(onlySheet){SheetChecks.run(this,activity);result.putString("result","PASS: Sheet render, typing, Enter/Tab/Escape, dependent recalculation, formatting, save/reopen, touch, paging");finish(Activity.RESULT_OK,result);return}
   if(onlyRecovery){RecoveryChecks.run(this,activity);result.putString("result","PASS: local conflict comparison/choice/Ctrl+Enter on Gemini, isolated database; no production documents changed");finish(Activity.RESULT_OK,result);return}
   if(onlyAgendaDocument){AgendaDocumentChecks.run(this,activity);result.putString("result","PASS: selected agenda document opens");finish(Activity.RESULT_OK,result);return}
   if(onlyAgendaDay){AgendaDayChecks.run(this,activity);result.putString("result","PASS: day/week commands, two-page day rendering, hour/cursor navigation, all-day and timed typing, touch, overflow/early/late times, edit/strike, zoom and toolbar changes");finish(Activity.RESULT_OK,result);return}
   if(onlySystem){SystemChecks.run(this,activity,cleanupSuffix);result.putString("result","PASS: System");finish(Activity.RESULT_OK,result);return}
   key(KeyEvent.KEYCODE_ALT_LEFT);checkUi{dockVisible()&&!menuVisible()};shot("extras")
   key(KeyEvent.KEYCODE_ALT_LEFT);checkUi{!dockVisible()&&!menuVisible()}
   key(KeyEvent.KEYCODE_ALT_RIGHT);checkUi{!dockVisible()&&!menuVisible()}
   key(KeyEvent.KEYCODE_M,KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON);checkUi{menuVisible()&&!dockVisible()};shot("menu")
   key(KeyEvent.KEYCODE_DPAD_RIGHT);key(KeyEvent.KEYCODE_DPAD_RIGHT)
   checkUi{all(activity.window.decorView).filterIsInstance<TextView>().any{it.text.toString().substringBefore(" (")=="Vernieuwen"}}
   key(KeyEvent.KEYCODE_ESCAPE);checkUi{!menuVisible()}
   key(KeyEvent.KEYCODE_ALT_LEFT);key(KeyEvent.KEYCODE_DPAD_RIGHT);key(KeyEvent.KEYCODE_ENTER);checkUi{activity.title=="Agenda"}
   var agenda:View?=null;runOnMainSync{agenda=appView()}
   key(KeyEvent.KEYCODE_ALT_LEFT);key(KeyEvent.KEYCODE_DPAD_RIGHT);key(KeyEvent.KEYCODE_ENTER);checkUi{activity.title=="Word"}
   key(KeyEvent.KEYCODE_ALT_LEFT);key(KeyEvent.KEYCODE_DPAD_LEFT);key(KeyEvent.KEYCODE_ENTER);checkUi{activity.title=="Agenda"&&agenda===appView()}
   key(KeyEvent.KEYCODE_ALT_LEFT);key(KeyEvent.KEYCODE_ESCAPE);checkUi{!dockVisible()&&activity.title=="Agenda"}
   shot("resumed");AgendaChecks.run(this,activity);SystemChecks.run(this,activity);result.putString("result","PASS: Alt dock toggle, right Alt, Ctrl+M menu, menu arrows, dock arrows/Enter, Escape, cached app view; single-touch app switching; Agenda typing, time/duration, save, edit, strike, cancel; System folder/create/move/persist, Android shortcut launch, document open, parent navigation, delete/cancel, cached editor eviction")
   finish(Activity.RESULT_OK,result)
  }catch(e:Throwable){result.putString("error",e.stackTraceToString());finish(Activity.RESULT_CANCELED,result)}
 }
}
