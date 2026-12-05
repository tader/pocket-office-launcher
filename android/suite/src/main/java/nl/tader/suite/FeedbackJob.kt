package nl.tader.suite
import android.app.job.*
class FeedbackJob:JobService(){
 private var active:JobParameters?=null
 override fun onStartJob(params:JobParameters):Boolean{active=params
  // Feedback has its own HTTP worker and starts independently of Office completion.
  FeedbackSync.run(applicationContext){if(active===params){active=null;jobFinished(params,false)}}
  OfficeSync.run(applicationContext,background=true){}
  return true
 }
 override fun onStopJob(params:JobParameters):Boolean{if(active===params)active=null;return true}
}
