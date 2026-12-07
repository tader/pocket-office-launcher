package nl.tader.suite

import android.app.Activity
import android.os.Bundle
import android.content.pm.PackageManager
import nl.tader.handoff.HumanChatProtocol
import nl.tader.network.OfficeTransport
import nl.tader.toolkit.*

/** Explicit consent grants this signed package human-chat operations, never a credential. */
class HumanChatSetupActivity:Activity() {
 override fun onCreate(state:Bundle?){super.onCreate(state);Ui.init(this);UiStyle.init(this)
  if(callingPackage!=HumanChatProtocol.CHAT||packageManager.checkSignatures(packageName,HumanChatProtocol.CHAT)!=PackageManager.SIGNATURE_MATCH){finish();return}
  val transport=OfficeTransport(this)
  if(!transport.configured()){
   EpocDialogBuilder(this).titleUi{UiStyle.label("Set up the Core server","Server instellen in Core")}.messageUi{UiStyle.label("Open Pocket Office Core and configure its server first. Then return to Chat.","Open Pocket Office Core en stel eerst de server in. Keer daarna terug naar Chat.")}.positiveUi({UiStyle.label("Open Core setup","Core instellen")}){_,_->startActivity(android.content.Intent(this,MainActivity::class.java).putExtra("showServerSetup",true).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP));finish()}.negativeUi("Annuleren"){_,_->finish()}.setOnCancelListener{finish()}.showUi();return
  }
  val (displayedBinding,displayedServer)=transport.captureBinding()
  EpocDialogBuilder(this).titleUi{UiStyle.label("Connect Chat?","Chat verbinden?")}.messageUi{UiStyle.label("Chat gets access to human conversations on:","Chat krijgt toegang tot menselijke gesprekken op:")+"\n"+displayedServer+"\n\n"+UiStyle.label("Your device token stays in Core. Chat starts with fresh local storage. Old locally pending messages are not sent.","Je apparaattoken blijft in Core. Chat begint met een nieuwe lokale opslag. Oude lokale wachtende berichten worden niet verstuurd.")}
   .positiveUi("Verbinden"){_,_->try{transport.withBindingKey(displayedBinding){HumanChatAccess.approve(this,displayedBinding,transport.bindingKey())};setResult(RESULT_OK);finish()}catch(_:Exception){EpocDialogBuilder(this).titleUi{UiStyle.label("Server changed","Server gewijzigd")}.messageUi{UiStyle.label("The displayed server changed. Close setup and connect again to review the new destination.","De getoonde server is gewijzigd. Sluit de instellingen en verbind opnieuw om de nieuwe bestemming te controleren.")}.positiveUi("OK"){_,_->finish()}.showUi()}}
   .neutralUi({UiStyle.label("Disconnect Chat","Chat loskoppelen")}){_,_->HumanChatAccess.revoke(this);setResult(RESULT_CANCELED);finish()}
   .negativeUi("Annuleren"){_,_->finish()}.setOnCancelListener{finish()}.showUi()
 }
}
