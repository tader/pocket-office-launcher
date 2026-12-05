package nl.tader.suite

import android.app.*
import android.view.*
import nl.tader.agenda.AgendaApp
import nl.tader.bridge.Engine
import nl.tader.toolkit.*
import org.json.*
import java.io.File
import java.util.concurrent.*

object AgendaColorChecks{
 fun run(i:Instrumentation,a:Activity){
  check(i.targetContext.packageName.endsWith(".fixture"))
  val database="agenda-colors-fixture.sqlite";i.targetContext.deleteDatabase(database)
  val engine=Engine(a,database)
  fun call(r:JSONObject):Any?{val latch=CountDownLatch(1);var value:Any?=null;var failure:String?=null;engine.call(r,{value=it;latch.countDown()},{failure=it;latch.countDown()});check(latch.await(10,TimeUnit.SECONDS));check(failure==null){failure.orEmpty()};return value}
  val date=java.time.LocalDate.now().toString();val changes=JSONArray()
  for((n,name)in listOf("Work","Personal").withIndex()){
   val source="fixture-$n"
   changes.put(JSONObject().put("entityId","calendar-source:$source").put("kind","calendar-source").put("revision",1).put("deleted",false).put("payload",JSONObject().put("sourceId",source).put("label",name).put("canWrite",true).put("timezone","Europe/Amsterdam")))
   changes.put(JSONObject().put("entityId","event-$n").put("kind","agenda-item").put("revision",1).put("deleted",false).put("payload",JSONObject().put("title",if(n==0)"Design review"else "Lunch").put("date",date).put("time",if(n==0)"09:00"else "12:00").put("duration",60).put("external",JSONObject().put("sourceId",source).put("eventId","event-$n"))))
  }
  for(n in 2..21)changes.put(JSONObject().put("entityId","event-$n").put("kind","agenda-item").put("revision",1).put("deleted",false).put("payload",JSONObject().put("title","Appointment $n").put("date",date).put("time","%02d:00".format(8+n%12)).put("duration",30).put("external",JSONObject().put("sourceId","fixture-${n%2}").put("eventId","event-$n"))))
  call(JSONObject().put("op","office_apply").put("response",JSONObject().put("receipts",JSONArray()).put("changes",changes).put("cursor",4).put("hasMore",false)))
  val initial=call(JSONObject().put("op","office_calendar_view")) as JSONObject
  check(!initial.has("documentId")&&initial.getJSONArray("offlineCalendars").length()==0&&initial.getJSONArray("entries").length()==22)
  call(JSONObject().put("op","office_calendar_color").put("calendarKey","fixture-0").put("color","#0072B2"))
  call(JSONObject().put("op","office_calendar_color").put("calendarKey","fixture-1").put("color","#D55E00"))
  val host=a as EpocActivity;val oldStyle=UiStyle.current().id
  try{
   for(style in listOf("light","dark"))for(mode in listOf("day","week","busy","year"))for(language in listOf("nl","en"))for(font in if(mode=="busy"||mode=="year")listOf(1f,1.3f)else listOf(1f)){
    i.runOnMainSync{val config=android.content.res.Configuration(a.resources.configuration);config.fontScale=font;a.resources.updateConfiguration(config,a.resources.displayMetrics);UiStyle.set(a,style);Ui.setLanguage(a,language);a.getSharedPreferences("agenda-view",0).edit().putString("mode",mode).commit();host.open(AgendaApp(database))}
    i.waitForIdleSync();Thread.sleep(300);i.waitForIdleSync()
    val image=i.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).takeScreenshot()!!
    File(i.targetContext.filesDir,"agenda-colors-$style-$mode-$language-$font.png").outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    if(mode in listOf("busy","year")&&language=="nl"&&font==1f){
     i.runOnMainSync{
      fun find(v:View):View? {if(v.javaClass.simpleName=="AgendaBook")return v;if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n))?.let{return it};return null}
      val book=find(a.window.decorView)!!;val field=book.javaClass.getDeclaredField("detailsTop").apply{isAccessible=true};val top=field.getFloat(book)
      for((action,y)in listOf(MotionEvent.ACTION_DOWN to top+30f,MotionEvent.ACTION_MOVE to top-200f,MotionEvent.ACTION_UP to top-200f)){val e=MotionEvent.obtain(0,10,action,100f,y,0);book.onTouchEvent(e);e.recycle()}
      check(book.javaClass.getDeclaredField("detailsScroll").apply{isAccessible=true}.getFloat(book)>0)
     };i.waitForIdleSync();Thread.sleep(200);i.waitForIdleSync()
     val scrolled=i.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).takeScreenshot()!!
     File(i.targetContext.filesDir,"agenda-details-$style-$mode-scrolled.png").outputStream().use{scrolled.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};scrolled.recycle()
    }
   }
  }finally{i.runOnMainSync{UiStyle.set(a,oldStyle);host.activate("System")}}
 }
}
