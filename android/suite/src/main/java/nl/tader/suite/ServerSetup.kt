package nl.tader.suite
import android.app.AlertDialog
import android.widget.*
import nl.tader.bridge.Engine
import nl.tader.chat.ChatTransport
import nl.tader.toolkit.*
import org.json.JSONObject

/** Review the destination before changing credentials or the durable dataset binding. */
object ServerSetup{
 fun show(host:EpocActivity){
  val context=host;val transport=ChatTransport(context);val engine=Engine(context)
  val wasOffice=OfficeSync.suspended;val wasFeedback=FeedbackSync.suspended
  host.flushDocuments();FeedbackSync.suspended=true;LiveSync.pause(host)
  OfficeSync.pauseForSetup{
   val url=EditText(context).apply{setSingleLine(true);setText(transport.url());hintUi("https://server");descriptionUi("Server URL")}
   val token=EditText(context).apply{setSingleLine(true);inputType=129;hintUi("Apparaattoken");descriptionUi("Apparaattoken")}
   val panel=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;addView(url);addView(token)}
   val info=TextView(context).apply{textUi("Controleer de server voordat je verbindt. Verhuizen kan alleen binnen dezelfde dataset.")};panel.addView(info)
   val dialog=EpocDialogBuilder(context).titleUi("Eigen server").setView(panel).positiveUi("Server controleren",null).negativeUi("Annuleren",null).createUi()
   dialog.setOnDismissListener{OfficeSync.suspended=wasOffice;FeedbackSync.suspended=wasFeedback;LiveSync.resume(host);OfficeSync.authenticationBlocked=false;LiveUpdates.authenticationBlocked=false;OfficeSync.request(0);FeedbackSync.run(context)}
   dialog.showUi();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
    val destination=url.text.toString().trim().trimEnd('/');val secret=token.text.toString();val button=dialog.getButton(AlertDialog.BUTTON_POSITIVE);button.isEnabled=false
    fun error(message:String){info.textUi{Ui.errorText(message)};button.isEnabled=true}
    transport.probe(destination,secret,{capabilities->
     val identity=capabilities.optJSONObject("dataset");if(identity==null){error("Deze server biedt nog geen dataset-identiteit. Werk de server eerst bij.");return@probe}
     engine.call(JSONObject().put("op","office_dataset_check").put("peer",destination).put("identity",identity),{v->
      val review=v as JSONObject
      val pendingChats=nl.tader.chat.ChatStore(context).use{store->store.readableDatabase.rawQuery("SELECT count(*) FROM messages WHERE state IN ('queued','uncertain')",null).use{c->c.moveToFirst();c.getInt(0)}}
      if(review.optBoolean("reviewRequired")&&pendingChats>0){info.textUi{Ui.count("pairing_pending",pendingChats)};button.isEnabled=true;return@call}
      val message={Ui.format("Dataset: %1\$s\nHerstelgeneratie: %2\$s\nLokale wijzigingen: %3\$d\n",identity.getString("datasetId"),identity.getString("generation"),review.optInt("pending"))+(if(review.optBoolean("reviewRequired"))Ui.text("Controleer eerst dat de oude server geen wijzigingen meer ontvangt. ")else "")+Ui.text("Er wordt eerst een lokale Office-back-up gemaakt. Bij herstel blijven lokale afwijkingen als conflict bewaard.")}
      EpocDialogBuilder(context).titleUi("Verbinden met deze dataset?").messageUi(message).negativeUi("Nee"){_,_->button.isEnabled=true}.positiveUi("Ja"){_,_->
       engine.call(JSONObject().put("op","backup"),{backup->
        engine.call(JSONObject().put("op","office_rebind").put("peer",destination).put("identity",identity),{
         try{transport.configure(destination,secret);context.getSharedPreferences("dataset-binding",0).edit().putString("backup",(backup as JSONObject).getString("path")).putString("previousUrl",review.optString("previousServer")).commit();dialog.dismiss()}catch(e:Exception){error(e.message?:"Verbinding mislukt")}
        },{error(it)})
       },{error(it)})
      }.showUi()
     },{error(it)})
    },{error(it)})
   }
  }
 }
}
