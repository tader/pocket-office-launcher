package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.os.SystemClock
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import java.io.File

/** Synthetic menu commands only: no documents, accounts or provider writes. */
object MenuChecks {
 fun run(i:Instrumentation,a:Activity){
  val host=a as EpocActivity
  val oldStyle=UiStyle.current().id
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun ui(f:()->Unit){var failure:Throwable?=null;i.runOnMainSync{try{f()}catch(t:Throwable){failure=t}};failure?.let{throw it};i.waitForIdleSync()}
  fun row(tag:String)=all(a.window.decorView).first{it.tag==tag}
  fun key(code:Int){ui{val now=SystemClock.uptimeMillis();host.dispatchKeyEvent(KeyEvent(now,now,KeyEvent.ACTION_DOWN,code,0));host.dispatchKeyEvent(KeyEvent(now,now,KeyEvent.ACTION_UP,code,0))}}
  fun shot(name:String){SystemClock.sleep(100);val bitmap=i.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).takeScreenshot()?:error("Screenshot unavailable");File(i.targetContext.filesDir,"menu-check-$name.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
  try{
   for(style in listOf("light","dark"))for(locale in listOf("nl","en")){
    ui{
     UiStyle.set(a,style);Ui.setLanguage(a,locale)
     host.open(object:EpocApp{
      override val name="Menu validation"
      override fun create(h:EpocHost):View{
       h.commands(listOf(
        EpocCommand("Bewaren",id="fixture.save"){},
        EpocCommand("HTML importeren…",id="fixture.import",menuPath=listOf("Meer")){},
        EpocCommand("PDF exporteren…",id="fixture.pdf",menuPath=listOf("Meer","Invoegen")){},
        EpocCommand("Vet",id="fixture.bold",group="Tekst"){},
        EpocCommand("Alineakader",id="fixture.border",group="Alinea"){}
       ))
       return h.shell(name,TextView(a),emptyList())
      }
     });host.commandMenu()
    }
    ui{row("menu-tab:Bestand").performClick()}
    ui{row("submenu:Bestand/Meer").performClick()}
    ui{row("submenu:Bestand/Meer/Invoegen").performClick()}
    ui{check(host.captureUiContext().getString("commandId")=="fixture.pdf")}
    shot("$style-$locale-deep")
    ui{host.commandMenu();host.commandMenu();check(host.captureUiContext().getString("commandId")=="fixture.pdf")}
    key(KeyEvent.KEYCODE_DPAD_RIGHT)
    ui{check(host.captureUiContext().getString("menuGroup")=="Beeld")}
    key(KeyEvent.KEYCODE_DPAD_LEFT)
    ui{check(host.captureUiContext().getString("commandId")=="fixture.pdf")}
    key(KeyEvent.KEYCODE_ESCAPE);key(KeyEvent.KEYCODE_ESCAPE)
    ui{row("menu-tab:Alinea").performClick()};SystemClock.sleep(100);i.waitForIdleSync()
    ui{
     val p=row("menu-panel");val tab=row("menu-tab:Alinea");val overlay=p.parent as View
     val parentPos=IntArray(2);overlay.getLocationOnScreen(parentPos);val tabPos=IntArray(2);tab.getLocationOnScreen(tabPos)
     val expected=(tabPos[0]-parentPos[0]).coerceIn(0,(overlay.width-p.width).coerceAtLeast(0))
     check(p.left==expected){"Panel ${p.left} expected $expected"}
     check(p.right<=overlay.width);check(p.top==row("menu-bar").bottom)
    }
    shot("$style-$locale-aligned")
    ui{row("menu-tab:Extra").performClick()};SystemClock.sleep(100);i.waitForIdleSync()
    ui{val p=row("menu-panel");check(p.right<=(p.parent as View).width)}
    shot("$style-$locale-right")
    val stage=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
    val originalWidth=stage.layoutParams.width
    try{
     ui{stage.layoutParams=stage.layoutParams.apply{width=(400*a.resources.displayMetrics.density).toInt()}}
     SystemClock.sleep(100);i.waitForIdleSync()
     ui{
      val p=row("menu-panel");val overlay=p.parent as View
      val tabPos=IntArray(2);val parentPos=IntArray(2);row("menu-tab:Extra").getLocationOnScreen(tabPos);overlay.getLocationOnScreen(parentPos)
      check(p.left==(tabPos[0]-parentPos[0]).coerceIn(0,(overlay.width-p.width).coerceAtLeast(0)))
      check(p.right==overlay.width){"Expected right-edge alignment"}
     }
     shot("$style-$locale-narrow")
    }finally{ui{stage.layoutParams=stage.layoutParams.apply{width=originalWidth}}}
    ui{host.commandMenu()}
    val cases=mapOf(
     "Agenda" to listOf("agenda.edit","agenda.new","agenda.view","agenda.commands"),
     "Email" to listOf("email.search","email.new","email.back","email.refresh","email.accounts"),
     "Browser" to listOf("browser.tab.new","browser.tabs.visible","browser.back","browser.bookmark.add"),
     "Chat" to listOf("chat.new","chat.search","chat.send","chat.agent.activity","chat.sources"),
     "SSH" to listOf("ssh.connect","ssh.paste","ssh.tab.hosts","ssh.host.new","ssh.keys.view"),
     "Mijnenveger" to listOf("mines.new","mines.level","mines.level.beginner"),
     "Memo" to listOf("memo.delete","memo.record","memo.play","memo.side"))
    for((app,ids) in cases){
     ui{
      host.open(object:EpocApp{
       override val name="Menu validation $app"
       override fun create(h:EpocHost):View{
        h.commands(emptyList())
        return h.shell(name,object:LinearLayout(a),EpocCommandProvider{
         override fun menuOrder()=AppMenus.order(app)
         override fun menuCommands()=ids.map{id->EpocCommand(id,id=id,group=when(id){"email.search"->"Bewerken";"email.back"->"Beeld";"chat.send"->"Bericht";"chat.sources"->"Extra";else->"Bestand"}){} }
        },emptyList())
       }
      });host.commandMenu()
      val actual=all(a.window.decorView).mapNotNull{(it.tag as?String)?.takeIf{tag->tag.startsWith("menu-tab:")}?.removePrefix("menu-tab:")}
      val expected=AppMenus.order(app).filter{it in actual}
      check(actual==expected){"$app order: $actual expected $expected"}
      row("menu-tab:Extra").performClick()
     }
     shot("remaining-$app-$style-$locale")
     ui{host.commandMenu()}
    }
   }
  }finally{ui{UiStyle.set(a,oldStyle);host.activate("System")}}
 }
}
