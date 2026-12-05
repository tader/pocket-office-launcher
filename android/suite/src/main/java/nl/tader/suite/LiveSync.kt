package nl.tader.suite

import android.content.*
import android.net.ConnectivityManager
import android.net.Network
import android.os.*
import nl.tader.chat.*
import nl.tader.toolkit.*
import org.json.JSONObject

/** Suite lifecycle glue. No provider endpoints or provider-specific identifiers. */
object LiveSync{
 private val main=Handler(Looper.getMainLooper())
 private var host:java.lang.ref.WeakReference<EpocActivity>?=null
 private var context:Context?=null
 private var connection:LiveConnection?=null
 private var resumed=false
 private var receiver:BroadcastReceiver?=null
 private var network:ConnectivityManager.NetworkCallback?=null
 private val dirty=mutableSetOf<Pair<String,String?>>()
 private var refreshPosted=false
 private var label="Niet verbonden"
 private var nextAllowed=0L
 private val refreshViews=Runnable{
  refreshPosted=false;if(LiveUpdates.active){val resources=dirty.toList();dirty.clear();if(resources.any{it.first in listOf("all","office","agenda")})OfficeSync.request(0);resources.forEach{host?.get()?.liveChanged(it.first,it.second)}}
 }
 fun install(activity:EpocActivity,runtimeContext:Context=activity.applicationContext){
  dispose();host=java.lang.ref.WeakReference(activity);context=runtimeContext
  connection=ChatTransport(runtimeContext).liveConnection(object:LiveConnection.Listener{
   override fun onState(value:JSONObject){val changed=LiveUpdates.state.optJSONArray("sources")?.toString()!=value.optJSONArray("sources")?.toString()||LiveUpdates.state.optJSONObject("upstream")?.toString()!=value.optJSONObject("upstream")?.toString();LiveUpdates.state=value;LiveUpdates.ready=true;if(changed){ChatStore(runtimeContext).use{it.applySources(value.optJSONArray("sources")?:org.json.JSONArray())};host?.get()?.liveChanged("connection")}}
   override fun onInvalidated(resource:String){onChange(resource,null)}
   override fun onChange(resource:String,connection:String?){dirty.add(resource to connection);if(!refreshPosted){refreshPosted=true;main.postDelayed(refreshViews,200)}}
   override fun onStatus(state:String,nextAllowed:Long){LiveSync.nextAllowed=nextAllowed;if(state in listOf("connecting","backoff","auth_required","inactive","not_configured"))LiveUpdates.ready=false;if(state in listOf("unsupported","live"))LiveUpdates.ready=true;LiveUpdates.available=connection?.supported==true;label=when(state){"live"->"Push verbonden";"connecting"->"Push verbinden…";"inactive"->"Push gepauzeerd (achtergrond/scherm uit)";"not_configured"->"Server niet ingesteld";"unsupported"->"Server ondersteunt push nog niet";"auth_required"->"Apparaattoken ongeldig; pas de serverinstelling aan";"backoff"->"Verbinding onderbroken; opnieuw verbinden";else->state};if(state=="auth_required"){LiveUpdates.authenticationBlocked=true;OfficeSync.authenticationBlocked=true};host?.get()?.liveChanged("connection")}
   override fun onConfigurationChanged(){LiveUpdates.authenticationBlocked=false;OfficeSync.authenticationBlocked=false;LiveUpdates.state=JSONObject();LiveUpdates.ready=false;dirty.add("all" to null);if(LiveUpdates.active)OfficeSync.request(0)}
  })
  receiver=object:BroadcastReceiver(){override fun onReceive(c:Context,intent:Intent){updateActivity()}}
  activity.registerReceiver(receiver,IntentFilter().apply{addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_USER_PRESENT)})
  network=object:ConnectivityManager.NetworkCallback(){override fun onAvailable(n:Network){main.post{connection?.networkChanged()}}}
  try{activity.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network!!)}catch(_:Exception){}
 }
 fun resume(activity:EpocActivity){if(host?.get()===activity){resumed=true;updateActivity()}}
 fun pause(activity:EpocActivity){if(host?.get()===activity){resumed=false;updateActivity()}}
 private fun updateActivity(){val active=resumed&&!OfficeSync.suspended&&context?.getSystemService(PowerManager::class.java)?.isInteractive==true;val changed=LiveUpdates.active!=active;if(changed)LiveUpdates.ready=false;LiveUpdates.active=active;if(changed){OfficeSync.setForeground(active);if(active)context?.let{AgentUnreadMonitor.start(it)} else AgentUnreadMonitor.stop()};connection?.setActive(active);if(changed){if(active){dirty.add("all" to null);main.removeCallbacks(refreshViews);main.post(refreshViews)}else{main.removeCallbacks(refreshViews);refreshPosted=false};host?.get()?.liveChanged("activity")}}
 fun refresh(){if(LiveUpdates.active){connection?.refresh();OfficeSync.request(0)}}
 fun status():String=Ui.text(label)+(if(nextAllowed>System.currentTimeMillis())Ui.format(" · volgende poging %1\$s",Ui.time(nextAllowed))else "")+run{val sources=LiveUpdates.state.optJSONArray("sources");if(sources==null)""else(0 until sources.length()).map{sources.getJSONObject(it)}.filter{it.optString("status") in listOf("auth_required","access_revoked","backoff")}.joinToString(separator="",prefix=""){"\n"+Ui.format("Bron: %1\$s",Ui.text(when(it.optString("status")){"auth_required"->"opnieuw aanmelden vereist";"access_revoked"->"toegang ingetrokken";else->"wacht op volgende poging"}))}}
 fun dispose(activity:EpocActivity?=null){
  if(activity!=null&&host?.get()!==activity)return
  resumed=false;AgentUnreadMonitor.stop();LiveUpdates.active=false;LiveUpdates.ready=false;LiveUpdates.available=false;OfficeSync.setForeground(false);main.removeCallbacks(refreshViews);refreshPosted=false;dirty.clear();connection?.close();connection=null
  val a=host?.get();receiver?.let{try{a?.unregisterReceiver(it)}catch(_:Exception){}};receiver=null
  network?.let{try{a?.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it)}catch(_:Exception){}};network=null;host=null;context=null
 }
}
