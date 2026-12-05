package nl.tader.suite

import android.content.Context
import android.os.*
import nl.tader.bridge.Engine
import nl.tader.chat.ChatTransport
import nl.tader.toolkit.*
import org.json.*

object OfficeSync{
 private var calendarAppearance=false
 private val handler=Handler(Looper.getMainLooper())
 var suspended=false
 private var foreground=false
 var authenticationBlocked=false
 private var busy=false
 private var rerun=false
 private var forceNext=false
 private var nextPublishAt=0L
 private val waiters=mutableListOf<()->Unit>()
 private var lastError=""
 private var lastSuccess=0L
 private var conflicts=0
 private var pending=0
 private var deferred=0
 private var host:java.lang.ref.WeakReference<EpocActivity>?=null
 private var app:Context?=null
 private var retryDelay=5000L
 private val poll=object:Runnable{override fun run(){if(foreground){request(0);handler.postDelayed(this,60000)}}}
 private val scheduled=Runnable{app?.let{run(it,background=!foreground)}}
 fun install(activity:EpocActivity,runtimeContext:Context=activity.applicationContext){handler.removeCallbacks(poll);host=java.lang.ref.WeakReference(activity);app=runtimeContext;Engine.changed={request()};OfficeUpdates.request={forceNext=true;LiveSync.refresh();request(0);app?.let{FeedbackSync.run(it)}};OfficeUpdates.status={if(!ChatTransport(app!!).configured())Ui.text("Server niet ingesteld")+"\n"+FeedbackSync.status(app!!)else Ui.format("Laatste sync: %1\$s\nWachtende wijzigingen: %2\$d\nOpen documenten met serverwijzigingen: %3\$d\nBewaarde conflicten: %4\$d\n%5\$s",if(lastSuccess==0L)Ui.text("nog niet")else Ui.time(lastSuccess,java.text.DateFormat.MEDIUM),pending,deferred,conflicts,if(authenticationBlocked)Ui.text("Synchronisatie gepauzeerd: controleer het apparaattoken")else if(lastError.isEmpty())Ui.text("Geen verbindingsfout")else Ui.errorText(lastError))+"\n"+FeedbackSync.status(app!!)+"\n"+LiveSync.status()};request(0)}
 fun pauseForSetup(done:()->Unit){suspended=true;handler.removeCallbacks(scheduled);if(busy)waiters.add(done)else done()}
 fun setForeground(value:Boolean){foreground=value;handler.removeCallbacks(poll);if(value){handler.postDelayed(poll,60000);request(0)}else{app?.let{Engine(it).call(JSONObject().put("op","office_flush"),{request(0)},{})};handler.removeCallbacks(scheduled)}}
 fun request(delay:Long=1200){handler.removeCallbacks(scheduled);handler.postDelayed(scheduled,delay)}
 fun run(context:Context,background:Boolean=false,finished:()->Unit={}){
  if(suspended||authenticationBlocked){finished();return}
  if(background&&!foreground){Engine(context).call(JSONObject().put("op","office_status"),{value->if((value as JSONObject).optInt("pending")>0)run(context,finished=finished)else finished()},{finished()});return}
  if(busy){rerun=true;waiters.add(finished);return}
  if(!ChatTransport(context).configured()){finished();return}
  busy=true;val force=forceNext;forceNext=false;nextPublishAt=0L;val transport=ChatTransport(context);val(datasetBinding,datasetPeer)=transport.captureBinding();val engine=Engine(context);var pages=0;var agendaLocation=false;var agendaMembership=false;var bindingRelease:(()->Unit)?=null
  fun protection()=host?.get()?.protectedDocuments()?:JSONArray()
  fun finish(error:String=""){
   val release=bindingRelease;bindingRelease=null;release?.invoke();busy=false;lastError=error;if(error in listOf("Serverfout 401","Serverfout 403")){authenticationBlocked=true;LiveUpdates.authenticationBlocked=true}
   if(error.isEmpty()){if(foreground&&nextPublishAt>0)request((nextPublishAt-System.currentTimeMillis()).coerceAtLeast(50));lastSuccess=System.currentTimeMillis();retryDelay=5000}else{if(foreground&&!authenticationBlocked)request(retryDelay);retryDelay=(retryDelay*2).coerceAtMost(15*60*1000)}
   finished();val callbacks=waiters.toList();waiters.clear();callbacks.forEach{it()};if(rerun){rerun=false;if(foreground&&!authenticationBlocked)request(300)}
  }
  fun round(){
   if(suspended){finish();return}
   engine.call(JSONObject().put("op","office_prepare").put("peer",datasetPeer).put("publicationPolicy",true).put("force",force).put("protected",protection()),{v->
    val request=v as JSONObject;nextPublishAt=request.optLong("nextPublishAt",0);pending=request.optInt("pending");request.put("kinds",JSONArray(listOf("word","sheet","agenda-item","agenda-mark","calendar-source","calendar-command","agenda-view-set","folder","shortcut")+(if(calendarAppearance)listOf("calendar-appearance")else emptyList())+(if(agendaLocation)listOf("agenda-document")else emptyList())+(if(agendaMembership)listOf("agenda-membership")else emptyList())));host?.get()?.syncFinished(request)
    transport.requestBound(datasetBinding,"/v1/sync",request,{response->
     engine.call(JSONObject().put("op","office_apply").put("response",response).put("protected",protection()),{result->
      val r=result as JSONObject;pending=r.optInt("pending");conflicts=r.optInt("conflicts");deferred=r.optJSONArray("deferredDocuments")?.length()?:0;host?.get()?.syncFinished(r)
      if(r.optBoolean("again")&&++pages<100)round()else{if(r.optBoolean("again"))rerun=true;finish()}
     },{finish(it)})
    },{error->if(error=="Serverfout 409"&&request.optLong("cursor")>0){engine.call(JSONObject().put("op","office_reset_cursor"),{round()},{finish(it)})}else finish(error)})
   },{finish(it)})
  }
  transport.verifyDatasetBinding(datasetBinding,{release->
   bindingRelease=release
   transport.requestBound(datasetBinding,"/v1/capabilities",null,{v->
   fun negotiate(){calendarAppearance=v.optBoolean("calendarAppearance");engine.call(JSONObject().put("op","office_calendar_appearance_capability").put("enabled",calendarAppearance));if(v.optBoolean("officeSync")&&v.optInt("protocol")==1)engine.call(JSONObject().put("op","office_calendar_capabilities").put("enabled",v.optBoolean("calendarCommands")&&v.optInt("calendarWriteProtocol")==1),{engine.call(JSONObject().put("op","office_agenda_sets_capability").put("enabled",v.optBoolean("agendaViewSets")),{engine.call(JSONObject().put("op","office_checkpoint_capability").put("enabled",v.optBoolean("documentCheckpoints")),{agendaLocation=v.optBoolean("agendaDocumentLocations");engine.call(JSONObject().put("op","office_location_capability").put("enabled",agendaLocation),{agendaMembership=agendaLocation&&v.optBoolean("agendaDocumentMembership");engine.call(JSONObject().put("op","office_location_membership_capability").put("enabled",agendaMembership),{round()},{finish(it)})},{finish(it)})},{finish(it)})},{finish(it)})},{finish(it)})else finish("Deze server ondersteunt Office-sync nog niet")}
   if(v.has("dataset")){
    val identity=v.getJSONObject("dataset")
    fun failed(error:String){finish(error)}
    engine.call(JSONObject().put("op","office_dataset_check").put("peer",datasetPeer).put("identity",identity),{result->
     val proof=result as? JSONObject
     if(proof==null)transport.blockUnreadDataset(datasetBinding){failed("Datasetcontrole mislukt")}
     else if(proof.optBoolean("reviewRequired"))transport.blockUnreadDataset(datasetBinding){failed("Server hersteld of verplaatst: controleer de binding via Eigen server")}
     else {
      fun enroll(){engine.call(JSONObject().put("op","office_dataset").put("peer",datasetPeer).put("identity",identity),{negotiate()},{failed(it)})}
      transport.prepareUnreadDataset(datasetBinding,identity,proof,{enroll()},{enroll()})
     }
    },{error->transport.blockUnreadDataset(datasetBinding){failed(error)}})
   }else negotiate()
   },{finish(it)})
  },{finish(it)})
 }
}
