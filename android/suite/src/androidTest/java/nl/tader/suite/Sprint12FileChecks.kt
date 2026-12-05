package nl.tader.suite

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.graphics.pdf.PdfRenderer
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import nl.tader.bridge.Native
import nl.tader.sheet.SheetApp
import nl.tader.toolkit.EpocActivity
import nl.tader.toolkit.EpocCommandProvider
import nl.tader.toolkit.PopupRegistry
import nl.tader.word.WordApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** Exercises real app actions, the Activity result bridge, background I/O and isolated documents. */
object Sprint12FileChecks {
 fun run(i:Instrumentation,a:Activity){
  fun request(r:JSONObject):Any{r.put("db",File(i.targetContext.filesDir,"pocket.sqlite").absolutePath);val v=JSONObject(String(Native.request(r.toString().toByteArray()),Charsets.UTF_8));check(v.getBoolean("ok")){v.toString()};return v.get("value")}
  fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
  fun waitFor(message:String,test:()->Boolean){val end=SystemClock.uptimeMillis()+12000;while(!test()){check(SystemClock.uptimeMillis()<end){message};SystemClock.sleep(60);i.waitForIdleSync()}}
  fun saved(id:Long):JSONObject{val a=request(JSONObject().put("op","list")) as JSONArray;return (0 until a.length()).map{a.getJSONObject(it)}.first{it.optLong("id")==id}}
  fun action(id:String){i.runOnMainSync{val p=all(a.window.decorView).filterIsInstance<EpocCommandProvider>().first{provider->provider.menuCommands().any{it.id==id}};p.menuCommands().single{it.id==id}.action()};i.waitForIdleSync()}
  fun intercept(intent:String,file:File):Instrumentation.ActivityMonitor{
   val filter=IntentFilter(intent).apply{addCategory(Intent.CATEGORY_OPENABLE);addDataType("*/*")}
   return i.addMonitor(filter,Instrumentation.ActivityResult(Activity.RESULT_OK,Intent().setData(Uri.fromFile(file))),true)
  }
  fun interceptResult(result:Int,data:Intent?):Instrumentation.ActivityMonitor{
   val filter=IntentFilter(Intent.ACTION_CREATE_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);addDataType("*/*")}
   return i.addMonitor(filter,Instrumentation.ActivityResult(result,data),true)
  }
  val host=a as EpocActivity;val suffix=System.currentTimeMillis();val initial=(request(JSONObject().put("op","save").put("kind","word").put("title","QA-file-$suffix").put("body",JSONObject().put("text","Voorheen"))) as JSONObject).getLong("id")
  val sheet=(request(JSONObject().put("op","save").put("kind","sheet").put("title","QA-sheet-file-$suffix").put("body",JSONObject().put("cells",JSONObject().put("A1","oud")))) as JSONObject).getLong("id")
  val importedTitle="QA-import-$suffix";val source=File(i.targetContext.filesDir,"$importedTitle.html").apply{writeText("<p>Geïmporteerde <strong>tekst</strong></p>")}
  val markdownSource=File(i.targetContext.filesDir,"QA-markdown-$suffix.md").apply{writeText("Een **nieuw** document")}
  val html=File(i.targetContext.filesDir,"qa-export-flow.html").apply{delete()};val markdown=File(i.targetContext.filesDir,"qa-export-flow.md").apply{delete()};val wordPdf=File(i.targetContext.filesDir,"qa-word-flow.pdf").apply{delete()};val xlsx=File(i.targetContext.filesDir,"qa-export-flow.xlsx").apply{delete()};val pdf=File(i.targetContext.filesDir,"qa-export-flow.pdf").apply{delete()}
  try{
   i.runOnMainSync{host.open(WordApp(saved(initial)))};i.waitForIdleSync()
   i.runOnMainSync{all(a.window.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Word tekst"}.setText("Niet opgeslagen Word-inhoud")}
   var monitor=intercept(Intent.ACTION_CREATE_DOCUMENT,html);action("word.export.html")
   waitFor("Word HTML export ontbreekt"){html.exists()&&html.readText().contains("Niet opgeslagen Word-inhoud")};i.removeMonitor(monitor)
   monitor=intercept(Intent.ACTION_CREATE_DOCUMENT,markdown);action("word.export.markdown")
   waitFor("Word Markdown export ontbreekt"){markdown.exists()&&markdown.readText().contains("Niet opgeslagen Word")&&markdown.readText().contains("inhoud")};i.removeMonitor(monitor)
   monitor=intercept(Intent.ACTION_CREATE_DOCUMENT,wordPdf);action("word.export.pdf")
   waitFor("Word-PDF ontbreekt"){try{PdfRenderer(ParcelFileDescriptor.open(wordPdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{it.pageCount>0}}catch(_:Exception){false}};i.removeMonitor(monitor)
   monitor=interceptResult(Activity.RESULT_CANCELED,null);action("word.export.html");i.removeMonitor(monitor)
   i.runOnMainSync{check(all(a.window.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Word tekst"}.text.toString()=="Niet opgeslagen Word-inhoud")}
   monitor=interceptResult(Activity.RESULT_OK,Intent().setData(Uri.parse("content://nl.tader.missing.provider/document")));action("word.export.html")
   waitFor("Schrijffout wordt niet getoond"){var active=false;i.runOnMainSync{active=PopupRegistry.active().isNotEmpty()};active}
   i.runOnMainSync{PopupRegistry.active().last().dismiss()};i.removeMonitor(monitor)
   monitor=intercept(Intent.ACTION_OPEN_DOCUMENT,source);action("word.import.html")
   waitFor("Word HTML import ontbreekt"){val docs=request(JSONObject().put("op","list")) as JSONArray;(0 until docs.length()).any{docs.getJSONObject(it).optJSONObject("body")?.optString("text")=="Geïmporteerde tekst"}}
   i.removeMonitor(monitor)
   monitor=intercept(Intent.ACTION_OPEN_DOCUMENT,markdownSource);action("word.import.markdown")
   waitFor("Word Markdown import ontbreekt"){val docs=request(JSONObject().put("op","list")) as JSONArray;(0 until docs.length()).any{docs.getJSONObject(it).optJSONObject("body")?.optString("text")=="Een nieuw document"}}
   i.removeMonitor(monitor)
   i.runOnMainSync{host.open(SheetApp(saved(sheet)))};i.waitForIdleSync()
   i.runOnMainSync{all(a.window.decorView).filterIsInstance<EditText>().first{it.contentDescription=="Celinhoud"}.setText("Onbewaarde cel")}
   monitor=intercept(Intent.ACTION_CREATE_DOCUMENT,xlsx);action("sheet.export.xlsx")
   waitFor("XLSX-export bevat cel niet"){try{ZipFile(xlsx).use{z->z.getInputStream(z.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().readText().contains("Onbewaarde cel")}}catch(_:Exception){false}};i.removeMonitor(monitor)
   monitor=intercept(Intent.ACTION_CREATE_DOCUMENT,pdf);action("sheet.export.pdf")
   waitFor("Sheet-PDF ontbreekt"){try{PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{it.pageCount>0}}catch(_:Exception){false}};i.removeMonitor(monitor)
  }finally{
   val docs=request(JSONObject().put("op","list")) as JSONArray
   for(n in 0 until docs.length()){val d=docs.getJSONObject(n);if(d.optString("title") in listOf("QA-file-$suffix","QA-sheet-file-$suffix",importedTitle,"QA-markdown-$suffix")||d.optJSONObject("body")?.optString("text") in listOf("Geïmporteerde tekst","Een nieuw document"))request(JSONObject().put("op","delete").put("id",d.getLong("id")))}
   source.delete();markdownSource.delete()
  }
 }
}
