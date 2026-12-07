package nl.tader.suite

import android.view.View
import android.widget.*
import android.content.Intent
import nl.tader.handoff.HumanChatProtocol
import nl.tader.toolkit.*

/** A launcher link to the independent package, never an embedded human workspace. */
class HumanChatEntry:EpocApp {
 override val name="Chat"
 override fun create(host:EpocHost):View {
  val context=host.activity
  fun open(){
   val intent=context.packageManager.getLaunchIntentForPackage(HumanChatProtocol.CHAT)
   if(intent!=null)try{check(context.packageManager.checkSignatures(context.packageName,HumanChatProtocol.CHAT)==android.content.pm.PackageManager.SIGNATURE_MATCH);context.startActivity(intent)}catch(_:Exception){host.error(UiStyle.label("Chat could not be opened. Check that Chat and Core are from the same publisher.","Chat kon niet worden geopend. Controleer of Chat en Core van dezelfde uitgever zijn."))}
   else host.error(UiStyle.label("Chat is not installed. Open the App store in System to obtain it. A release may not be available yet.","Chat is niet geïnstalleerd. Open de App store in System om Chat te verkrijgen. Er is mogelijk nog geen release beschikbaar."))
  }
  val commands=listOf(EpocCommand(UiStyle.label("Open Chat","Chat openen"),id="human.chat.open"){open()},EpocCommand(UiStyle.label("App store","App store"),id="human.chat.store"){context.startActivity(Intent(context,nl.tader.system.store.AppStoreActivity::class.java))})
  val panel=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;setPadding(24,16,24,16)
   addView(TextView(context).apply{UiStyle.bindText(this);text=UiStyle.label("Human conversations are now in the separate Chat app. Chat starts with fresh local storage and loads normal server history. Old local drafts and pending messages remain in Core and are not sent.","Menselijke gesprekken staan nu in de aparte Chat-app. Chat begint met een nieuwe lokale opslag en laadt normale servergeschiedenis. Oude lokale concepten en wachtende berichten blijven in Core en worden niet verstuurd.")})
   commands.forEach{command->addView(Button(context).apply{text=command.label;isAllCaps=false;setOnClickListener{command.action()}})}
  }
  host.commands(commands);return host.shell(name,panel,commands)
 }
}
