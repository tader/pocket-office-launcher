package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.os.SystemClock
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import java.io.File
import org.json.JSONObject

/** Real native rendering with synthetic chat data; no live chat is opened or sent. */
object ContextLayoutChecks{
 fun run(i:Instrumentation,a:Activity){
  fun ui(f:()->Unit){var error:Throwable?=null;i.runOnMainSync{try{f()}catch(t:Throwable){error=t}};error?.let{throw it};i.waitForIdleSync()}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  val oldStyle=UiStyle.current().id
  val oldLanguage=a.getSharedPreferences("global",0).getString("language","system")?:"system"
  val prefs=a.getSharedPreferences("context-layout-qa",0)
  var card:LinearLayout?=null
  try{
   for(style in listOf("light","dark"))for(language in listOf("nl","en"))for(width in listOf(700,320)){
    ui{
     UiStyle.set(a,style);Ui.setLanguage(a,language)
     (a as EpocActivity).open(object:EpocApp{
      override val name="Layout check"
      override fun create(host:EpocHost):View{
       ContextAgentPopup.javaClass.getDeclaredField("pocketId").apply{isAccessible=true}.set(ContextAgentPopup,"")
       val view=ContextAgentPopup.createCard(a,prefs);card=view
       val spinner=view.findViewWithTag<Spinner>("context-profile")
       spinner.adapter=object:ArrayAdapter<String>(a,android.R.layout.simple_spinner_dropdown_item,listOf(if(language=="nl")"Algemeen"else "General")){
        override fun getView(position:Int,convertView:View?,parent:ViewGroup):View=super.getView(position,convertView,parent).also{(it as TextView).textSize=14f;applyPopupTheme(it)}
       }
       ContextAgentPopup.javaClass.getDeclaredField("renderedRows").apply{isAccessible=true}.set(ContextAgentPopup,null)
       ContextAgentPopup.javaClass.getDeclaredMethod("renderRows",List::class.java).apply{isAccessible=true}.invoke(ContextAgentPopup,listOf("user" to if(language=="nl")"Kun je deze tekst korter maken?"else "Can you shorten this text?","assistant" to if(language=="nl")"Zeker. Selecteer de tekst en vertel wat je wilt behouden."else "Sure. Select the text and tell me what to keep."))
       ContextAgentPopup.renderActivity(if(language=="nl")"2 toolaanroepen"else "2 tool calls","Read document\nPropose replacement")
       val proposal=JSONObject().put("id","fixture-proposal").put("status","prepared").put("preview",JSONObject().put("operation","word.replace").put("documentTitle","Sample document").put("before","This paragraph can be shorter.").put("after","A shorter paragraph."))
       ContextAgentPopup.javaClass.getDeclaredField("proposals").apply{isAccessible=true}.set(ContextAgentPopup,listOf(proposal))
       ContextAgentPopup.javaClass.getDeclaredMethod("renderProposals").apply{isAccessible=true}.invoke(ContextAgentPopup)
       return FrameLayout(a).apply{
        UiStyle.bindSurface(this)
        val d=a.resources.displayMetrics.density
        addView(view,FrameLayout.LayoutParams(minOf((width*d).toInt(),(a.resources.displayMetrics.widthPixels*.85f).toInt()),(a.resources.displayMetrics.heightPixels*.78f).toInt(),Gravity.CENTER))
       }
      }
     })
    }
    SystemClock.sleep(150);i.waitForIdleSync()
    ui{
     val view=card!!
     check(all(view).filterIsInstance<CheckBox>().single().isChecked==false)
     check(all(view).filterIsInstance<Button>().filter{it.tag in setOf("context-new","context-close","context-send")}.map{it.text.toString()}.toSet()==setOf("＋","×","↑"))
     check(view.findViewWithTag<View>("context-proposal-preview").isShown)
     check(view.findViewWithTag<View>("context-tool-summary").isShown)
     val compose=view.findViewWithTag<View>("context-screenshot").parent as ViewGroup
     check(compose.getChildAt(2).right<=compose.width)
     val bar=view.findViewWithTag<View>("context-profile").parent as ViewGroup
     check(bar.childCount==4&&bar.getChildAt(2).right<=bar.width)
     check(view.findViewWithTag<View>("context-open-agent").visibility==View.GONE)
    }
    val bitmap=i.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).takeScreenshot()?:error("No screenshot")
    File(i.targetContext.cacheDir,"context-layout-$style-$language-$width.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
   }
  }finally{ui{prefs.edit().clear().apply();UiStyle.set(a,oldStyle);Ui.setLanguage(a,oldLanguage);(a as EpocActivity).activate("System")}}
 }
}
