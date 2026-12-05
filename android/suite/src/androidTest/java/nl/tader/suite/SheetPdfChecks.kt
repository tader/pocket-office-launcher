package nl.tader.suite

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import nl.tader.sheet.SheetPdf
import org.json.JSONObject
import java.io.File
import java.util.Locale

object SheetPdfChecks {
 fun run(i:Instrumentation){
  val cells=JSONObject()
  for(row in 1..100)for(col in 'A'..'K')cells.put("$col$row","$col-$row")
  cells.put("B3","Een langere celwaarde die op meerdere regels past en volledig zichtbaar moet zijn.")
  cells.put("K1",(1..150).joinToString(" "){"tekst"+it.toString().padStart(3,'0')})
  cells.put("J1",(1..90).joinToString(" "){"ander"+it.toString().padStart(3,'0')})
  cells.put("C2","=1+2")
  val results=JSONObject().put("C2",JSONObject().put("t","n").put("v","3"))
  val formats=JSONObject().put("A1",JSONObject().put("bold",true).put("fill",0xffd9e3cd.toInt())).put("C2",JSONObject().put("number","decimal")).put("J1",JSONObject().put("size",18))
  val file=File(i.targetContext.filesDir,"qa-sheet-export.pdf")
  file.outputStream().use{SheetPdf.write("Testwerkblad",cells,formats,JSONObject().put("B",120),results,Locale.US,it)}
  val fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)
  PdfRenderer(fd).use{pdf->
   check(pdf.pageCount>=4){"Expected horizontal and vertical pagination: ${pdf.pageCount}"}
   pdf.openPage(0).use{page->val image=Bitmap.createBitmap(page.width,page.height,Bitmap.Config.ARGB_8888);image.eraseColor(Color.WHITE);page.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);File(i.targetContext.filesDir,"qa-sheet-export.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()}
  }
 }
}
