package nl.tader.suite
import android.widget.*
import nl.tader.bridge.Engine
import nl.tader.toolkit.*
import org.json.*
object ConflictReview{
 fun show(host:EpocActivity,engine:Engine=Engine(host)){host.flushDocuments();host.releaseInactiveEditors();engine.call(JSONObject().put("op","office_conflicts"),{v->val rows=v as JSONArray;if(rows.length()==0){EpocDialogBuilder(host).titleUi("Conflicten").messageUi("Geen lokale Office-conflicten. Gekoppelde agenda-opdrachten bekijk je in Agenda; serverconflicten staan ook in de webinterface.").negativeUi("Sluiten",null).showUi();return@call};EpocDialogBuilder(host).titleUi("Bewaarde conflicten").setItems(Array(rows.length()){n->val r=rows.getJSONObject(n);"${r.optString("kind")} · ${r.getJSONObject("local").optString("title","Item")}"}){_,n->detail(host,engine,rows.getJSONObject(n))}.negativeUi("Sluiten",null).showUi()},{host.error(it)})}
 private fun detail(host:EpocActivity,engine:Engine,row:JSONObject){
  val panel=LinearLayout(host).apply{orientation=LinearLayout.VERTICAL}
  val membership=row.optString("kind")=="agenda-membership"
  fun text(p:JSONObject):String{val body=p.optJSONObject("body");return body?.optString("text")?.takeIf{it.isNotEmpty()}?:p.toString(2)}
  for((label,key)in listOf("Lokaal bewaard" to "local","Actuele versie" to "current")){panel.addView(TextView(host).apply{setTypeface(null,android.graphics.Typeface.BOLD);textUi(label)});panel.addView(TextView(host).apply{this.text=if(membership)row.optString(if(key=="local")"localAgenda" else "currentAgenda",Ui.text("Agenda")) else text(row.getJSONObject(key));setTextIsSelectable(true)})}
  val scroll=ScrollView(host).apply{addView(panel)}
  val labels=if(membership)arrayOf("Afspraak in actuele agenda houden","Afspraak in lokaal gekozen agenda plaatsen")else arrayOf("Actuele versie behouden","Bewaarde lokale versie gebruiken","Lokale versie als extra kopie")
  EpocDialogBuilder(host).titleUi("Conflict vergelijken").setView(scroll).positiveUi("Keuze…"){_,_->EpocDialogBuilder(host).titleUi("Conflict oplossen").itemsUi(labels){_,n->val action=listOf("server","local","copy")[n];EpocDialogBuilder(host).titleUi("Deze keuze toepassen?").messageUi("De huidige revisie wordt gecontroleerd. Bestaande conflict-kopieën blijven bewaard.").negativeUi("Nee",null).positiveUi("Ja"){_,_->engine.call(JSONObject().put("op","office_conflict_resolve").put("id",row.getString("id")).put("action",action).put("revision",row.getLong("revision")).put("current",row.getJSONObject("current")).put("protected",host.protectedDocuments()),{host.syncFinished(it as JSONObject);show(host,engine)},{host.error(it)})}.showUi()}.negativeUi("Annuleren",null).showUi()}.negativeUi("Sluiten",null).showUi()
 }
}
