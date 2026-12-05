package nl.tader.suite

import android.content.Context
import android.os.*
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import nl.tader.bridge.Engine
import nl.tader.system.SystemApp
import nl.tader.word.WordApp
import nl.tader.sheet.SheetApp
import nl.tader.agenda.AgendaApp
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

/** Only local fixture reads: JNI/provider/network paths are never entered. */
@Implements(value=Engine::class,isInAndroidSdk=false)
class LocaleEngineShadow {
 companion object {val writes=mutableListOf<String>();var membership=false}
 @Implementation fun call(request:JSONObject,done:(Any?)->Unit,fail:(String)->Unit){
  val op=request.optString("op");val result:Any=when(op){
   "system_list","office_agenda_sets"->JSONArray()
   "office_calendar_view"->JSONObject().put("documentId",1).put("entries",JSONArray()).put("sources",JSONArray()).put("commands",JSONArray())
   "office_conflicts"->if(membership)JSONArray().put(JSONObject().put("id","conflict").put("kind","agenda-membership").put("revision",1).put("localAgenda","Werk B").put("currentAgenda","Werk A").put("local",JSONObject().put("documentId","b")).put("current",JSONObject().put("documentId","a"))) else JSONArray().put(JSONObject().put("id","conflict").put("kind","word").put("revision",1).put("local",JSONObject().put("title","Bewaren").put("body",JSONObject().put("text","Actuele versie"))).put("current",JSONObject().put("title","Bewaren").put("body",JSONObject().put("text","user content"))))
   "calculate_many"->JSONObject()
   "save"->{writes.add(op);JSONObject().put("id",request.optLong("id",1)).put("title",request.optString("title"))}
   else->JSONObject()
  };Handler(Looper.getMainLooper()).post{done(result)}
 }
}
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],shadows=[LocaleEngineShadow::class],instrumentedPackages=["nl.tader.bridge"])
class AppLocaleTest {
 private lateinit var activity:EpocActivity
 private lateinit var host:Host
 private class Host(override val activity:EpocActivity):EpocHost {var actions=listOf<EpocCommand>();override fun commands(items:List<EpocCommand>){actions=items};override fun open(app:EpocApp){};override fun activate(name:String){};override fun forgetDocument(id:Long){};override fun commandMenu(){} }
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun texts(v:View)=all(v).filterIsInstance<TextView>().map{it.text.toString()}
 private fun idle()=Shadows.shadowOf(Looper.getMainLooper()).idle()
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();host=Host(activity);Ui.setLanguage(activity,"nl");LocaleEngineShadow.writes.clear();LocaleEngineShadow.membership=false;FeedbackSync.suspended=true;LiveUpdates.active=false}
 @After fun cleanup(){PopupRegistry.active().reversed().forEach{it.dismiss()};activity.finish();idle()}
 @Test fun systemRetainedLabelsSwitchWithoutReopeningWorkspace(){val root=SystemApp{}.create(host);assertTrue("NL labels: "+texts(root),texts(root).contains("Nieuwe map"));Ui.setLanguage(activity,"en");assertTrue("EN labels: "+texts(root),texts(root).contains("New folder"));assertTrue("Missing System files: "+all(root).map{it.contentDescription},all(root).any{it.contentDescription?.toString()=="System files"});assertTrue(LocaleEngineShadow.writes.isEmpty())}
 @Test fun wordDynamicParagraphAndFindLabelsKeepDocumentAndSearchText(){val root=WordApp(JSONObject().put("id",7).put("title","Bewaren").put("body",JSONObject().put("text","Bewaren"))).create(host);val editor=all(root).filterIsInstance<EditText>().single();editor.setSelection(2,5);assertTrue(texts(root).contains("Normaal"));host.actions.first{it.shortcutKey==KeyEvent.KEYCODE_F}.action();val dialog=PopupRegistry.active().last();val query=all(dialog.window!!.decorView).filterIsInstance<EditText>().single();query.setText("Zoeken");Ui.setLanguage(activity,"en");assertEquals("Bewaren",editor.text.toString());assertEquals(2,editor.selectionStart);assertEquals(5,editor.selectionEnd);assertEquals("Zoeken",query.text.toString());assertEquals("Search text",query.contentDescription.toString());assertTrue(texts(root).contains("Normal"));assertTrue(LocaleEngineShadow.writes.isEmpty())}
 @Test fun sheetAccessibilitySwitchDoesNotCommitOrReplaceCellInput(){val root=SheetApp(JSONObject().put("id",8).put("title","Bewaren").put("body",JSONObject().put("cells",JSONObject().put("A1","Bewaren").put("B1","1234.5")).put("formats",JSONObject().put("A1",JSONObject().put("font","serif").put("size",24)).put("B1",JSONObject().put("number","euro"))))).create(host);val input=all(root).filterIsInstance<EditText>().single();input.setSelection(1,4);Ui.setLanguage(activity,"en");assertEquals("Cell contents",input.contentDescription.toString());assertTrue(texts(root).contains("24 pt"));assertTrue(texts(root).contains("Serif"));assertEquals("Bewaren",input.text.toString());assertEquals(1,input.selectionStart);assertEquals(4,input.selectionEnd);assertTrue(LocaleEngineShadow.writes.isEmpty())}
 @Test fun agendaOpenEditorChangesLabelsAndDateWhileKeepingDraft(){val root=AgendaApp(documentId=1).create(host);idle();host.actions.first{it.shortcutKey==KeyEvent.KEYCODE_N}.action();val dialog=PopupRegistry.active().last();val input=all(dialog.window!!.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Afspraaktekst"};input.setText("Bewaren");input.setSelection(1,5);Ui.setLanguage(activity,"en");assertEquals("Bewaren",input.text.toString());assertEquals(1,input.selectionStart);assertEquals(5,input.selectionEnd);assertEquals("Appointment text",input.contentDescription.toString());assertTrue(texts(dialog.window!!.decorView).contains("Start time"));assertTrue(texts(root).contains("View"));assertTrue(LocaleEngineShadow.writes.isEmpty())}
 @Test fun settingsPairingFieldsSurviveAndStatusDialogRefreshes(){ServerSetup.show(activity);val pairing=PopupRegistry.active().last();val fields=all(pairing.window!!.decorView).filterIsInstance<EditText>();fields[0].setText("https://typed.invalid");fields[1].setText("typed token");Ui.setLanguage(activity,"en");assertEquals("https://typed.invalid",fields[0].text.toString());assertEquals("typed token",fields[1].text.toString());assertEquals("Device token",fields[1].contentDescription.toString());assertTrue(texts(pairing.window!!.decorView).any{it.startsWith("Check server")});pairing.dismiss();idle();OfficeSync.install(activity);OfficeUpdates.showStatus(activity);val status=PopupRegistry.active().last();assertTrue(texts(status.window!!.decorView).any{it.contains("Server not configured")});Ui.setLanguage(activity,"nl");assertTrue(texts(status.window!!.decorView).any{it.contains("Server niet ingesteld")})}
 @Test fun conflictLabelsRefreshButPayloadTextIsNeverTranslated(){ConflictReview.show(activity);idle();val picker=PopupRegistry.active().last() as android.app.AlertDialog;picker.listView.performItemClick(null,0,0);val dialog=PopupRegistry.active().last();Ui.setLanguage(activity,"en");val text=texts(dialog.window!!.decorView);assertTrue(text.contains("Saved locally"));assertTrue(text.contains("Current version"));assertTrue(text.contains("Actuele versie"));assertTrue(text.contains("user content"));assertTrue(LocaleEngineShadow.writes.isEmpty())}
 @Test fun agendaMembershipConflictShowsAgendaNamesAndTwoMeaningfulChoices(){LocaleEngineShadow.membership=true;ConflictReview.show(activity);idle();val picker=PopupRegistry.active().last() as android.app.AlertDialog;picker.listView.performItemClick(null,0,0);val details=PopupRegistry.active().last() as android.app.AlertDialog;assertTrue(texts(details.window!!.decorView).containsAll(listOf("Werk A","Werk B")));details.getButton(-1).performClick();idle();val choices=PopupRegistry.active().last() as android.app.AlertDialog;assertEquals(2,choices.listView.count);Ui.setLanguage(activity,"en");assertTrue((0 until choices.listView.count).any{choices.listView.adapter.getItem(it).toString().contains("current agenda")})}
}
