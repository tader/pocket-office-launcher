package nl.tader.suite

import android.app.Activity
import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import android.widget.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ContextChatExtrasTest {
 private val popup=ContextAgentPopup
 private lateinit var activity:Activity
 private lateinit var card:LinearLayout
 private fun set(name:String,value:Any?){popup.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(popup,value)}
 private fun get(name:String)=popup.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(popup)
 private fun render(){popup.javaClass.getDeclaredMethod("renderProposals").apply{isAccessible=true}.invoke(popup)}
 @Before fun setup(){
  activity=Robolectric.buildActivity(Activity::class.java).setup().get()
  set("service",null);set("screenshotEnabled",false);set("capturePending",false);set("captureEncoding",false);set("proposals",emptyList<JSONObject>())
  card=popup.createCard(activity,activity.getSharedPreferences("extras-fixture",0));activity.setContentView(card)
 }
 @After fun cleanup(){
  set("service",null);set("screenshotEnabled",false);set("capturePending",false);set("captureEncoding",false);set("reviewedDataUrl",null);set("reviewedSha256",null);set("proposals",emptyList<JSONObject>())
  set("viewGeneration",(get("viewGeneration") as Long)+1)
 }
 @Test fun pendingDocumentPreviewIsVisibleBeforeConfirmationAndDisappearsWhenCancelled(){
  val proposal=JSONObject().put("id","proposal").put("status","prepared").put("preview",JSONObject().put("operation","word.replace").put("documentTitle","Fixture document").put("before","Original paragraph").put("after","Shorter paragraph"))
  set("proposals",listOf(proposal));render()
  val preview=card.findViewWithTag<TextView>("context-proposal-preview")
  assertTrue(preview.isShown);assertTrue(preview.text.contains("Original paragraph"));assertTrue(preview.text.contains("Shorter paragraph"))
  proposal.put("status","cancelled");render()
  assertEquals(View.GONE,(get("proposalSlot") as View).visibility)
 }
 @Test fun toolSummaryExpandsFromKeyboardAndRetainsStateWhenUpdated(){
  popup.renderActivity("2 tool calls","Read document\nPropose change")
  val summary=card.findViewWithTag<TextView>("context-tool-summary")
  val details=card.findViewWithTag<TextView>("context-tool-details")
  assertTrue(summary.isShown);assertFalse(details.isShown)
  summary.requestFocusFromTouch()
  summary.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_ENTER))
  summary.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_ENTER))
  assertTrue(details.isShown)
  popup.renderActivity("3 tool calls","Read document\nPropose change\nCheck result")
  assertTrue(details.isShown);assertTrue(details.text.contains("Check result"))
  summary.performClick();assertFalse(details.isShown)
  popup.renderActivity("","");assertFalse(summary.isShown)
 }
 @Test fun screenshotStartsOffAndRevokingItDiscardsImageAndDigest(){
  val checkbox=card.findViewWithTag<CheckBox>("context-screenshot")
  assertFalse(checkbox.isChecked)
  checkbox.isChecked=true
  set("reviewedDataUrl","data:image/png;base64,fixture");set("reviewedSha256","digest")
  checkbox.isChecked=false
  assertNull(get("reviewedDataUrl"));assertNull(get("reviewedSha256"));assertEquals(false,get("screenshotEnabled"))
 }
 @Test fun screenshotEncodingCannotPublishAfterOptInIsRevoked(){
  val checkbox=card.findViewWithTag<CheckBox>("context-screenshot");checkbox.isChecked=true
  val owner=Robolectric.buildService(FixtureAccessibilityService::class.java).create().get();set("service",owner)
  val release=CountDownLatch(1);val started=CountDownLatch(1)
  val executor=get("ioPool") as ExecutorService
  executor.submit{started.countDown();release.await(5,TimeUnit.SECONDS)}
  assertTrue(started.await(5,TimeUnit.SECONDS))
  val bitmap=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888)
  try{
   popup.javaClass.getDeclaredMethod("useScreenshot",Bitmap::class.java).apply{isAccessible=true}.invoke(popup,bitmap)
   assertEquals(true,get("capturePending"));checkbox.isChecked=false
  }finally{release.countDown()}
  executor.submit{}.get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()
  assertNull(get("reviewedDataUrl"));assertNull(get("reviewedSha256"));assertEquals(false,get("capturePending"));assertTrue(bitmap.isRecycled)
 }
 @Test fun optedInScreenshotIsEncodedAndReadyWithoutBlockingTheUi(){
  card.findViewWithTag<CheckBox>("context-screenshot").isChecked=true
  set("service",Robolectric.buildService(FixtureAccessibilityService::class.java).create().get())
  val bitmap=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888)
  popup.javaClass.getDeclaredMethod("useScreenshot",Bitmap::class.java).apply{isAccessible=true}.invoke(popup,bitmap)
  (get("ioPool") as ExecutorService).submit{}.get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()
  assertTrue((get("reviewedDataUrl") as String).startsWith("data:image/png;base64,"))
  assertEquals(64,(get("reviewedSha256") as String).length);assertEquals(false,get("capturePending"));assertTrue(bitmap.isRecycled)
 }
}
