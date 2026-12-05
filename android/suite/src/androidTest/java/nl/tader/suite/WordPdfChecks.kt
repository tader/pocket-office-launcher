package nl.tader.suite

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import nl.tader.word.WordPdf
import java.io.File

object WordPdfChecks {
 fun run(i:Instrumentation){
  val text=SpannableString((1..160).joinToString("\n"){"Regel $it — Pocket Office"})
  text.setSpan(StyleSpan(Typeface.BOLD),0,7,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
  val file=File(i.targetContext.filesDir,"qa-word-export.pdf")
  file.outputStream().use{WordPdf.write(text,it)}
  check(file.length()>1000)
  val fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)
  PdfRenderer(fd).use{pdf->
   check(pdf.pageCount>=3){"Expected multiple PDF pages: ${pdf.pageCount}"}
   pdf.openPage(0).use{page->
    val image=Bitmap.createBitmap(page.width,page.height,Bitmap.Config.ARGB_8888);image.eraseColor(Color.WHITE)
    page.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    File(i.targetContext.filesDir,"qa-word-export.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
    image.recycle()
   }
  }
 }
}
