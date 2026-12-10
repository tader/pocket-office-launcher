package nl.tader.suite

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import nl.tader.agent.AgentControl
import nl.tader.agent.AgentSource
import nl.tader.agent.AgentAction
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

class FixtureAccessibilityService : AccessibilityService() {
 override fun onAccessibilityEvent(event:AccessibilityEvent?) {}
 override fun onInterrupt() {}
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ContextAgentControlsTest {
 private lateinit var owner:FixtureAccessibilityService
 private lateinit var slot:LinearLayout
 private val source=AgentSource("source","Agent","profile","connection","backend",true,true,JSONObject().put("transport","hermes-rest-v1"))
 private val popup=ContextAgentPopup
 private fun set(name:String,value:Any?){popup.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(popup,value)}
 private fun views(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList())
 private fun render(controls:List<AgentControl>,claimed:Set<String> = emptySet()){
  popup.javaClass.getDeclaredMethod("renderAgentControls",List::class.java,Set::class.java,AgentSource::class.java,String::class.java,String::class.java).apply{isAccessible=true}.invoke(popup,controls,claimed,source,"binding","session")
 }
 @Before fun setup(){owner=Robolectric.buildService(FixtureAccessibilityService::class.java).create().get();owner.getSharedPreferences("context-agent-popup",0).edit().clear().commit();slot=LinearLayout(owner);ScrollView(owner).addView(slot);set("service",owner);set("providerCapabilities",JSONObject().put("hermesProtocol",1).put("contextAgentProtocol",1));set("agentControls",slot);set("controlKeys",emptyList<String>());set("sourcesLoading",false);set("sourcesLoaded",false);set("captureOp","");set("contextId","");set("status",android.widget.TextView(owner))}
 @After fun cleanup(){set("sourcesLoading",false);set("sourcesLoaded",false);set("source",null);set("sources",emptyList<AgentSource>());set("status",null);set("sourcePicker",null);set("captureOp","");set("contextId","");set("service",null);set("providerCapabilities",JSONObject());set("agentControls",null);set("confirmSlot",null);set("pocketId","");set("binding","");set("controlKeys",emptyList<String>())}
 private fun get(name:String)=popup.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(popup)
 private fun applySources(items:List<AgentSource>){popup.javaClass.getDeclaredMethod("applySources",List::class.java).apply{isAccessible=true}.invoke(popup,items);org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()}
 @Test fun loadingDoesNotReportMissingProfileOrAllocateAnOperation(){
  set("sourcesLoading",true)
  popup.javaClass.getDeclaredMethod("beginSession",Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(popup,false)
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
  assertEquals("",get("captureOp"))
  val text=(get("status") as android.widget.TextView).text.toString()
  assertTrue(text.contains("Loading")||text.contains("laden"))
 }
 @Test fun successfulDiscoveryClearsMissingProfileStatusAndIgnoresInvalidSpinnerSelection(){
  val picker=android.widget.Spinner(owner);set("sourcePicker",picker)
  (get("status") as android.widget.TextView).text="Geen beschikbaar agentprofiel."
  set("sourcesLoading",true);applySources(listOf(source))
  assertEquals(source,get("source"));assertEquals(false,get("sourcesLoading"));assertEquals(true,get("sourcesLoaded"))
  assertFalse((get("status") as android.widget.TextView).text.toString().contains("Geen beschikbaar"))
  picker.onItemSelectedListener!!.onItemSelected(picker,null,-1,-1)
  assertEquals(source,get("source"))
 }
 @Test fun pendingAdmissionNeverChangesToAnotherAvailableProfile(){
  owner.getSharedPreferences("context-agent-popup",0).edit().putString("sourceId","original").putString("capturePayload","frozen capture").commit()
  set("captureOp","pending-operation");set("sourcesLoading",true)
  applySources(listOf(source))
  assertNull(get("source"));assertEquals("pending-operation",get("captureOp"))
  val prefs=owner.getSharedPreferences("context-agent-popup",0)
  assertEquals("original",prefs.getString("sourceId",null));assertEquals("frozen capture",prefs.getString("capturePayload",null))
 }
 @Test fun emptyDiscoveryIsDistinctFromLoading(){
  set("sourcesLoading",true);applySources(emptyList())
  assertEquals(false,get("sourcesLoading"));assertEquals(true,get("sourcesLoaded"));assertNull(get("source"))
 }
 @Test fun newSessionDetachesUncertainWorkWithoutWaitingOrSending(){
  val prefs=owner.getSharedPreferences("context-agent-popup",0)
  prefs.edit().putString("contextSessionId","old-chat").putString("captureOp","old-admission").putString("capturePayload","frozen").putString("sendingOp","old-send").putString("sourceId",source.id).commit()
  set("contextId","old-chat");set("captureOp","old-admission");set("sendingOp","old-send");set("sessionCheckPending",true);set("createInFlight",true);set("sendInFlight",true)
  set("proposals",listOf(JSONObject().put("status","prepared")))
  set("input",EditText(owner).apply{setText("Keep this draft")});set("log",LinearLayout(owner))
  set("sources",listOf(source));set("sourcesLoaded",true);set("sourcesLoading",false)
  val generation=get("viewGeneration") as Long
  popup.javaClass.getDeclaredMethod("updateStatus",String::class.java).apply{isAccessible=true}.invoke(popup,"Old request pending")
  popup.javaClass.getDeclaredMethod("requestNewSession").apply{isAccessible=true}.invoke(popup)
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
  for(name in listOf("contextId","captureOp","sendingOp"))assertEquals(name,"",get(name))
  for(name in listOf("sessionCheckPending","createInFlight","sendInFlight"))assertEquals(name,false,get(name))
  assertEquals("",(get("input") as EditText).text.toString())
  assertEquals("",(get("status") as android.widget.TextView).text.toString())
  assertTrue((get("viewGeneration") as Long)>generation)
  assertFalse(prefs.contains("captureOp"));assertFalse(prefs.contains("sendingOp"))
  val archive=JSONObject(prefs.getString("detached:old-admission",null)!!)
  assertEquals("old-send",archive.getString("sendingOp"));assertEquals("frozen",archive.getString("capturePayload"));assertEquals("Keep this draft",archive.getString("draft"))
  assertEquals(source.id,prefs.getString("sourceId",null))
  set("input",null);set("log",null);set("proposals",emptyList<JSONObject>())
 }
 @Test fun questionDraftSurvivesRebuildAndBlankCtrlEnterDoesNotDispatch(){
  val question=AgentControl("run","clarify","q",1,JSONObject().put("question","What next?"))
  render(listOf(question));val field=views(slot).filterIsInstance<EditText>().single();val answer=views(slot).filterIsInstance<Button>().single()
  val enter=KeyEvent(0,0,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER,0,KeyEvent.META_CTRL_ON)
  assertTrue(field.dispatchKeyEvent(enter));assertTrue(answer.isEnabled)
  field.setText("Keep this answer");render(emptyList());render(listOf(question));assertEquals("Keep this answer",views(slot).filterIsInstance<EditText>().single().text.toString())
 }
 @Test fun claimedApprovalCannotBeSubmittedAgain(){
  val approval=AgentControl("run","approval","a",null,JSONObject().put("command","fixture command"))
  render(listOf(approval),setOf(approval.identity));val buttons=views(slot).filterIsInstance<Button>();assertEquals(2,buttons.size);assertTrue(buttons.all{!it.isEnabled});val minimum=(48*owner.resources.displayMetrics.density+.5f).toInt();assertTrue(buttons.all{it.minimumHeight>=minimum&&it.minimumWidth>=minimum})
 }
 @Test fun offeredChoiceSelectionSurvivesRefreshAndOtherRevealsFreeText(){
  val question=AgentControl("run","clarify","choice",1,JSONObject().put("question","Choose").put("choices",org.json.JSONArray().put("Option A").put("Option B")))
  render(listOf(question));views(slot).first{it.tag=="agent-question-choice-2"}.performClick()
  val other={views(slot).filterIsInstance<EditText>().first{it.tag=="agent-question-other"}}
  assertEquals(View.GONE,other().visibility);assertNotNull(views(slot).filterIsInstance<EditText>().firstOrNull{it.tag=="agent-question-comment"})
  render(emptyList());render(listOf(question))
  assertTrue((views(slot).first{it.tag=="agent-question-choice-2"} as android.widget.TextView).text.startsWith("◉"))
  views(slot).first{it.tag=="agent-question-choice-3"}.performClick();assertEquals(View.VISIBLE,other().visibility)
 }

 @Test fun selectingRunResetsPartialOutputAndCanReturnToFollowingLatest(){
  set("pocketId","");set("selectedRunId","");set("partialResponse","old partial")
  val select=popup.javaClass.getDeclaredMethod("selectRun",String::class.java).apply{isAccessible=true}
  select.invoke(popup,"run-1");assertEquals("run-1",popup.javaClass.getDeclaredField("selectedRunId").apply{isAccessible=true}.get(popup));assertEquals("",popup.javaClass.getDeclaredField("partialResponse").apply{isAccessible=true}.get(popup))
  select.invoke(popup,"");assertEquals("",popup.javaClass.getDeclaredField("selectedRunId").apply{isAccessible=true}.get(popup))
 }

 @Test fun uncertainReceiptCanBeInspectedWithoutAnotherWrite(){
  val receiptSlot=LinearLayout(owner);set("confirmSlot",receiptSlot);set("pocketId","session");set("binding","binding");set("viewGeneration",42L)
  val action=AgentAction("op",source.scope("binding"),source.id,"approval","run","/fixture",JSONObject().put("choice","once"),"uncertain",null)
  popup.javaClass.getDeclaredMethod("showReceipt",AgentAction::class.java,AgentSource::class.java,String::class.java,String::class.java,Long::class.javaPrimitiveType).apply{isAccessible=true}.invoke(popup,action,source,"binding","session",42L)
  val labels=views(receiptSlot).filterIsInstance<android.widget.TextView>().map{it.text.toString()}
  assertTrue(labels.any{it.contains("once")});assertTrue(views(receiptSlot).filterIsInstance<Button>().any{it.text.toString().contains("receipt",ignoreCase=true) || it.text.toString().contains("bewijs",ignoreCase=true)})
 }

 @Test fun repeatedSendWhileInFlightDoesNotAllocateAnotherOperation(){
  val field=EditText(owner).apply{setText("second keystroke")};set("input",field);set("sendingOp","original-operation");set("sendingText","original text");set("sendInFlight",true)
  popup.javaClass.getDeclaredMethod("send").apply{isAccessible=true}.invoke(popup)
  assertEquals("original-operation",popup.javaClass.getDeclaredField("sendingOp").apply{isAccessible=true}.get(popup))
  assertEquals("original text",popup.javaClass.getDeclaredField("sendingText").apply{isAccessible=true}.get(popup));assertEquals("second keystroke",field.text.toString())
  set("sendInFlight",false);set("sendingOp","");set("sendingText","");set("input",null)
 }

 @Test fun repeatedSessionStartWhileInFlightKeepsOriginalOperation(){
  set("captureOp","existing-create");set("createInFlight",true)
  popup.javaClass.getDeclaredMethod("beginSession",Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(popup,false)
  assertEquals("existing-create",popup.javaClass.getDeclaredField("captureOp").apply{isAccessible=true}.get(popup))
  set("createInFlight",false);set("captureOp","")
 }

}
