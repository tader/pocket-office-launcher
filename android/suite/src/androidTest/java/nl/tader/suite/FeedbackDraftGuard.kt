package nl.tader.suite

import android.content.Context
import android.util.Base64
import nl.tader.toolkit.FeedbackStore
import org.json.JSONObject
import java.io.File

/** Ctrl+Alt+F opens the "resume feedback?" prompt instead of the editor while an unsent capture draft exists, and
 *  cancelling the editor keeps that draft (by design). A check that cancels the popup therefore made every later
 *  Ctrl+Alt+F check on the device fail. [fresh] runs [block] with no capture draft and then puts the user's own draft
 *  back, dropping whatever the check left behind. The backup is a private file, so a crash mid-check loses nothing:
 *  the next [fresh] call restores it first. */
object FeedbackDraftGuard {
 private fun backup(c:Context)=File(c.filesDir,"qa-feedback-guard-backup.json")
 private fun restore(c:Context){val f=backup(c);if(!f.exists())return;val data=JSONObject(f.readText());FeedbackStore(c).use{s->s.discardCapture();if(data.optBoolean("present"))s.saveCapture(data.getJSONObject("draft"),Base64.decode(data.getString("bytes"),Base64.NO_WRAP))};check(f.delete())}
 fun <T> fresh(c:Context,block:()->T):T{
  restore(c)
  FeedbackStore(c).use{s->val old=s.captureDraft();val data=JSONObject().put("present",old!=null);if(old!=null)data.put("draft",old.first).put("bytes",Base64.encodeToString(old.second,Base64.NO_WRAP));backup(c).writeText(data.toString());s.discardCapture()}
  try{return block()}finally{restore(c)}
 }
}
