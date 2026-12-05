package nl.tader.suite

import android.content.Intent
import android.provider.Settings
import nl.tader.toolkit.*

/** Both in-app entry points must explain an unavailable overlay host instead of silently doing nothing. */
internal fun openContextChat(activity:EpocActivity) {
 val service=GlobalAltAccessibilityService.instance
 if(service!=null){ContextAgentPopup.toggle(service,activity.captureAgentContext());return}
 EpocDialogBuilder(activity).titleUi{UiStyle.label("Context chat","Contextchat")}
  .messageUi{UiStyle.label(
   "The Pocket Office accessibility service is not connected. Open Android accessibility settings and turn Pocket Office off and on again.",
   "De Pocket Office-toegankelijkheidsservice is niet verbonden. Open de Android-toegankelijkheidsinstellingen en schakel Pocket Office uit en weer in."
  )}
  .negativeUi("Annuleren",null)
  .positiveUi(UiStyle.label("Accessibility settings","Toegankelijkheidsinstellingen")){_,_->activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
  .showUi()
}
