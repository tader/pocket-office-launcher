package nl.tader.suite

import android.content.Context

internal data class HumanChatGrant(val credentialBinding:String,val revision:Long)
/** One process owns both consent UI and broker admission. A revoked preflight cannot admit a write. */
internal object HumanChatAccess {
 private val lock=Any()
 private fun prefs(context:Context)=context.getSharedPreferences("human-chat-access",0)
 fun approve(context:Context,displayed:String,current:String)=synchronized(lock){
  check(displayed==current){"chat_binding_changed"}
  val p=prefs(context);val next=if(p.getString("approved",null)==displayed&&p.getLong("revision",0)>0)p.getLong("revision",0)else Math.addExact(p.getLong("revision",0),1)
  check(p.edit().putString("approved",displayed).putLong("revision",next).commit()){"chat_local_storage_failed"}
 }
 fun revoke(context:Context)=synchronized(lock){val p=prefs(context);check(p.edit().remove("approved").putLong("revision",Math.addExact(p.getLong("revision",0),1)).commit()){"chat_local_storage_failed"}}
 fun snapshot(context:Context,binding:String):HumanChatGrant=synchronized(lock){val p=prefs(context);check(p.getString("approved",null)==binding&&p.getLong("revision",0)>0){"chat_setup_required"};HumanChatGrant(binding,p.getLong("revision",0))}
 /** This is the dispatch admission point. Revocation cannot retract work already admitted. */
 fun admit(context:Context,grant:HumanChatGrant,current:String,admission:()->Unit={})=synchronized(lock){
  val p=prefs(context);check(current==grant.credentialBinding){"chat_binding_changed"}
  check(p.getString("approved",null)==grant.credentialBinding&&p.getLong("revision",0)==grant.revision){"chat_access_revoked"}
  admission()
 }
}
