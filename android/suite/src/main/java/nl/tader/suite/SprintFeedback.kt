package nl.tader.suite

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.EditText
import nl.tader.toolkit.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors

/** Keyboard-first sprint review. All network and durable writes run off the UI thread. */
internal object SprintFeedback {
 private val worker=Executors.newSingleThreadExecutor()
 private val main=Handler(Looper.getMainLooper())
 @Volatile private var memoryPending:JSONObject?=null
 private fun tr(nl:String,en:String)=UiStyle.label(en,nl)
 private fun id()=UUID.randomUUID().toString()
 private fun alive(host:Activity)=!host.isFinishing&&!host.isDestroyed
 private fun prefs(context:Context)=context.applicationContext.getSharedPreferences("sprint-operations",0)
 private fun showMessage(host:Activity,title:String,message:String,after:(()->Unit)?=null){
  if(!alive(host))return
  EpocDialogBuilder(host).titleUi(title).messageUi(message).positiveUi(tr("OK","OK")){_,_->after?.invoke()}.showUi()
 }
 private fun <T> load(host:Activity,task:(FeedbackTransport)->T,success:(T)->Unit){
  val dialog=EpocDialogBuilder(host).titleUi(tr("Feedbacksprints","Feedback sprints")).messageUi(tr("Laden…","Loading…")).negativeUi(tr("Sluiten","Close"),null).showUi()
  var dismissed=false;dialog.setOnDismissListener{dismissed=true}
  worker.execute{
   try{val result=task(FeedbackTransport(host.applicationContext));main.post{val display=!dismissed&&alive(host);dialog.dismiss();if(display)success(result)}}
   catch(e:Exception){main.post{val display=!dismissed&&alive(host);dialog.dismiss();if(display)showMessage(host,tr("Niet beschikbaar","Unavailable"),tr("Kan de sprint niet laden. Controleer de verbinding en probeer opnieuw.","Cannot load the sprint. Check the connection and try again."))}}
  }
 }
 private fun pending(context:Context):JSONObject?=prefs(context).getString("pending",null)?.let{JSONObject(it)}?:memoryPending
 private fun sendPending(transport:FeedbackTransport,pending:JSONObject){
  check(pending.getString("server")==transport.server){"Server changed"}
  transport.request(pending.getString("path"),pending.getJSONObject("body"))
 }
 private fun submit(host:Activity,path:String,body:JSONObject,after:()->Unit){
  val dialog=EpocDialogBuilder(host).titleUi(tr("Feedbacksprints","Feedback sprints")).messageUi(tr("Versturen…","Sending…")).negativeUi(tr("Sluiten","Close"),null).showUi()
  var dismissed=false;dialog.setOnDismissListener{dismissed=true}
  worker.execute{
   try{
    val transport=FeedbackTransport(host.applicationContext);val p=prefs(host);val old=pending(host)
    val operation=JSONObject().put("server",transport.server).put("path",path).put("body",body)
    check(old==null||old.toString()==operation.toString()){ "Pending operation" }
    if(old==null){memoryPending=operation;check(p.edit().putString("pending",operation.toString()).commit()){ "Cannot save operation" }}
    sendPending(transport,old?:operation);check(p.edit().remove("pending").commit()){ "Cannot clear operation" };memoryPending=null
    main.post{val display=!dismissed&&alive(host);dialog.dismiss();if(display)after()}
   }catch(e:Exception){main.post{val display=!dismissed&&alive(host);dialog.dismiss();if(display)showPending(host)}}
  }
 }
 private fun showPending(host:Activity){
  if(!alive(host))return
  EpocDialogBuilder(host).titleUi(tr("Actie niet bevestigd","Action not confirmed"))
   .messageUi(tr("De vorige actie kan zijn uitgevoerd. Probeer dezelfde actie opnieuw of controleer eerst de sprint.","The previous action may have completed. Retry the same action or check the sprint first."))
   .positiveUi(tr("Dezelfde actie proberen","Retry same action")){_,_->retry(host)}
   .neutralUi(tr("Actie loslaten","Discard action")){_,_->discard(host)}
   .negativeUi(tr("Later","Later"),null).showUi()
 }
 private fun discard(host:Activity){
  EpocDialogBuilder(host).titleUi(tr("Actie loslaten?","Discard action?"))
   .messageUi(tr("Controleer eerst of de actie al is uitgevoerd. Een reactie kan al zijn opgeslagen.","Check whether the action already completed. A comment may already have been saved."))
   .negativeUi(tr("Annuleren","Cancel"),null).positiveUi(tr("Loslaten","Discard")){_,_->worker.execute{val cleared=prefs(host).edit().remove("pending").commit();if(cleared)memoryPending=null;main.post{if(alive(host)){if(cleared)show(host)else showPending(host)}}}}.showUi()
 }
 private fun retry(host:Activity){
  load(host,{transport->val op=pending(host)?:error("No pending operation");val p=prefs(host);check(p.edit().putString("pending",op.toString()).commit());sendPending(transport,op);check(p.edit().remove("pending").commit());memoryPending=null;Unit},{show(host)})
 }
 fun show(context:Context){
  val host=context as? Activity?:return
  load(host,{transport->if(pending(host)!=null) null else Pair(transport.request("/v1/feedback/sprints"),allRuns(transport))}){data->
   if(data==null){showPending(host);return@load}
   val rows=data.first.getJSONArray("sprints");val runs=data.second
   if(rows.length()==0){showMessage(host,tr("Feedbacksprints","Feedback sprints"),tr("Er zijn nog geen sprints.","There are no sprints yet."));return@load}
   val values=(0 until rows.length()).map{rows.getJSONObject(it)}
   val labels=values.map{s->val matches=runs.filter{it.optString("sprintId")==s.getString("id")};val run=matches.firstOrNull{it.optString("state") !in listOf("done","failed")}?:matches.lastOrNull();s.getString("name")+" · "+(run?.let{status(it.optString("state"))}?:tr("niet gestart","not started"))}.toTypedArray()
   EpocDialogBuilder(host).titleUi(tr("Feedbacksprints","Feedback sprints")).itemsUi(labels){_,index->detail(host,values[index].getString("id"))}.negativeUi(tr("Sluiten","Close"),null).showUi()
  }
 }
 private fun allRuns(transport:FeedbackTransport):List<JSONObject>{
  val rows=mutableListOf<JSONObject>();var cursor:Long?=null
  do{val result=transport.request("/v1/feedback/runs"+(cursor?.let{"?after=$it"}?:""));val page=result.getJSONArray("runs");for(i in 0 until page.length())rows.add(page.getJSONObject(i));cursor=if(result.isNull("nextCursor"))null else result.getLong("nextCursor")}while(cursor!=null)
  return rows
 }
 private fun status(value:String)=when(value){"queued"->tr("in wachtrij","queued");"planning"->tr("plan wordt gemaakt","planning");"awaiting_answers"->tr("antwoord nodig","answer needed");"awaiting_approval"->tr("plan goedkeuren","approval needed");"building"->tr("uitvoering","building");"publishing"->tr("publiceren","publishing");"done"->tr("afgerond","done");"failed"->tr("gestopt","stopped");else->value}
 private data class Detail(val sprint:JSONObject,val run:JSONObject?)
 private fun detail(host:Activity,sprint:String){
  load(host,{transport->val manifest=transport.request("/v1/feedback/sprints/$sprint");val rows=allRuns(transport).filter{it.optString("sprintId")==sprint};val selected=rows.firstOrNull{it.optString("state") !in listOf("done","failed")}?:rows.lastOrNull();Detail(manifest,selected?.let{transport.request("/v1/feedback/runs/"+it.getString("id"))})}){view->
   val run=view.run;val sprintName=view.sprint.getJSONObject("sprint").getString("name");val actions=mutableListOf<String>();val handlers=mutableListOf<()->Unit>()
   fun action(label:String,handler:()->Unit){actions.add(label);handlers.add(handler)}
   if(run==null||run.optString("state") in listOf("done","failed"))action(tr("Sprint starten","Start sprint")){submit(host,"/v1/feedback/sprints/$sprint/start",JSONObject().put("id",id()).put("opId",id()).put("planningRevision",view.sprint.getLong("planningRevision"))){detail(host,sprint)}}
   action(tr("Feedback toevoegen","Add feedback")){addFeedback(host,sprint)}
   if(run!=null){action(tr("Feedback en reacties","Feedback and comments")){items(host,view)};if(run.optJSONObject("payload")?.optJSONObject("plan")!=null)action(tr("Plan bekijken","View plan")){plan(host,sprint,run)}}
   action(tr("Vernieuwen","Refresh")){detail(host,sprint)}
   EpocDialogBuilder(host).titleUi(sprintName+" · "+(run?.let{status(it.optString("state"))}?:tr("niet gestart","not started"))).itemsUi(actions.toTypedArray()){_,i->handlers[i]()}.negativeUi(tr("Terug","Back")){_,_->show(host)}.showUi()
  }
 }
 private fun plan(host:Activity,sprint:String,run:JSONObject){
  val payload=run.getJSONObject("payload");val plan=payload.getJSONObject("plan");val builder=EpocDialogBuilder(host).titleUi(tr("Sprintplan","Sprint plan")).messageUi(plan.optString("text"))
   .negativeUi(tr("Terug","Back")){_,_->detail(host,sprint)}
  if(run.optString("state")=="awaiting_approval")builder.positiveUi(tr("Plan goedkeuren","Approve plan")){_,_->submit(host,"/v1/feedback/runs/"+run.getString("id")+"/approve",JSONObject().put("opId",id()).put("revision",run.getLong("revision")).put("planHash",payload.getString("planHash"))){detail(host,sprint)}}
  builder.showUi()
 }
 private fun addFeedback(host:Activity,sprint:String){
  load(host,{transport->val snapshot=transport.request("/v1/feedback/plan");val backlog=snapshot.getJSONObject("plan").getJSONArray("backlog");val list=(0 until backlog.length()).map{key->transport.request("/v1/feedback/items/"+backlog.getString(key))};snapshot to list}){(snapshot,list)->
   if(list.isEmpty()){showMessage(host,tr("Feedback toevoegen","Add feedback"),tr("De backlog is leeg.","The backlog is empty.")){detail(host,sprint)};return@load}
   val labels=list.map{it.getJSONObject("payload").optString("text").lineSequence().firstOrNull().orEmpty().ifBlank{tr("Feedback zonder tekst","Untitled feedback")}}.toTypedArray()
   EpocDialogBuilder(host).titleUi(tr("Feedback toevoegen","Add feedback")).itemsUi(labels){_,index->
    val plan=JSONObject(snapshot.getJSONObject("plan").toString());val backlog=plan.getJSONArray("backlog");val key=list[index].getString("id");val at=(0 until backlog.length()).firstOrNull{backlog.getString(it)==key}?:return@itemsUi
    backlog.remove(at);val sprints=plan.getJSONArray("sprints");val entry=(0 until sprints.length()).map{sprints.getJSONObject(it)}.firstOrNull{it.getString("id")==sprint}?:return@itemsUi
    entry.getJSONArray("items").put(key);submit(host,"/v1/feedback/plan",JSONObject().put("revision",snapshot.getLong("revision")).put("opId",id()).put("plan",plan)){detail(host,sprint)}
   }.negativeUi(tr("Terug","Back")){_,_->detail(host,sprint)}.showUi()
  }
 }
 private fun items(host:Activity,view:Detail){
  val rows=view.sprint.getJSONArray("items");val ids=view.run!!.getJSONObject("payload").getJSONArray("items");val ordered=(0 until ids.length()).map{ids.getJSONObject(it).getString("id")}
  val labels=ordered.mapIndexed{index,key->val row=(0 until rows.length()).map{rows.getJSONObject(it)}.firstOrNull{it.optString("id")==key};"${index+1}. "+(row?.optString("text")?.lineSequence()?.firstOrNull()?:key)}.toTypedArray()
  EpocDialogBuilder(host).titleUi(tr("Feedback en reacties","Feedback and comments")).itemsUi(labels){_,i->comments(host,view,ordered[i])}.negativeUi(tr("Terug","Back")){_,_->detail(host,view.sprint.getJSONObject("sprint").getString("id"))}.showUi()
 }
 private fun comments(host:Activity,view:Detail,feedback:String){
  val run=view.run!!.getString("id");val base="/v1/feedback/runs/$run/items/$feedback"
  load(host,{transport->val rows=mutableListOf<JSONObject>();var cursor:Long?=null;do{val page=transport.request("$base/comments"+(cursor?.let{"?after=$it"}?:""));val values=page.getJSONArray("comments");for(i in 0 until values.length())rows.add(values.getJSONObject(i));cursor=if(page.isNull("nextCursor"))null else page.getLong("nextCursor")}while(cursor!=null);rows}){rows->
   val answered=rows.mapNotNull{it.getJSONObject("body").optJSONObject("answerTo")}.map{it.optString("commentId")+"/"+it.optString("questionId")}.toSet()
   val labels=mutableListOf(tr("Reactie plaatsen…","Add comment…"));val actions=mutableListOf<()->Unit>({textEntry(host,tr("Reactie","Comment")){text->submit(host,"$base/comments",JSONObject().put("id",id()).put("body",JSONObject().put("text",text))){comments(host,view,feedback)}}})
   for(row in rows){val body=row.getJSONObject("body");val text=body.optString("text");labels.add((if(row.optString("author")=="agent")"Agent: " else tr("Jij: ","You: "))+text.lineSequence().firstOrNull().orEmpty());actions.add{showMessage(host,tr("Reactie","Comment"),text){comments(host,view,feedback)}}
    val questions=body.optJSONArray("questions")?:JSONArray();for(i in 0 until questions.length()){val q=questions.getJSONObject(i);if(row.getString("id")+"/"+q.getString("id") in answered)continue;labels.add(tr("Antwoord nodig: ","Answer needed: ")+q.getString("prompt"));actions.add{answer(host,view,feedback,row,q)}}
   }
   EpocDialogBuilder(host).titleUi(tr("Reacties","Comments")).itemsUi(labels.toTypedArray()){_,i->actions[i]()}.negativeUi(tr("Terug","Back")){_,_->items(host,view)}.showUi()
  }
 }
 private fun answer(host:Activity,view:Detail,feedback:String,comment:JSONObject,question:JSONObject){
  val base="/v1/feedback/runs/"+view.run!!.getString("id")+"/items/$feedback/answers"
  val send:(String)->Unit={value->submit(host,base,JSONObject().put("id",id()).put("questionCommentId",comment.getString("id")).put("questionId",question.getString("id")).put("value",value)){comments(host,view,feedback)}}
  if(question.getString("type")=="choice"){val options=question.getJSONArray("options");val values=Array(options.length()){options.getString(it)};EpocDialogBuilder(host).titleUi(question.getString("prompt")).itemsUi(values){_,i->send(values[i])}.negativeUi(tr("Terug","Back")){_,_->comments(host,view,feedback)}.showUi()}
  else textEntry(host,question.getString("prompt"),send)
 }
 private fun textEntry(host:Activity,title:String,done:(String)->Unit){
  val field=EditText(host).apply{inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE;minLines=2;maxLines=5;hintUi("Tekst")}
  val dialog=EpocDialogBuilder(host).titleUi(title).setView(field).negativeUi(tr("Annuleren","Cancel"),null).positiveUi(tr("Versturen","Send"),null).createUi()
  dialog.showUi();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{val value=field.text.toString();if(value.isBlank()){field.error=tr("Vul een antwoord in","Enter text");return@setOnClickListener};dialog.dismiss();done(value)};field.requestFocus()
 }
}
