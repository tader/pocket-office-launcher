package nl.tader.suite

import android.app.AlertDialog
import android.provider.Settings
import nl.tader.toolkit.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ContextChatEntryTest {
 @Test fun missingServiceExplainsRecoveryAndOpensSettings(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get()
  val previous=GlobalAltAccessibilityService.instance
  try {
   GlobalAltAccessibilityService.instance=null
   openContextChat(activity)
   val dialog=PopupRegistry.active().last() as AlertDialog
   assertTrue(dialog.isShowing)
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
   Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
   assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS,Shadows.shadowOf(activity).nextStartedActivity.action)
  } finally {
   PopupRegistry.active().reversed().forEach{it.dismiss()}
   GlobalAltAccessibilityService.instance=previous
   activity.finish()
  }
 }
}
