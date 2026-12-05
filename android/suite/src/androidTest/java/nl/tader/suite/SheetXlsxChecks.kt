package nl.tader.suite

import android.app.Instrumentation
import nl.tader.sheet.SheetXlsx
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

object SheetXlsxChecks {
 fun run(i:Instrumentation){
  val cells=JSONObject().put("A1","Bedrag & tekst").put("A2","12.5").put("B2","=A2*2").put("C2","WAAR").put("D2","10%").put("E2","=ALS(WAAR;SOM(A2;1);\"SOM;WAAR\")").put("F2","=IFS(WAAR;CONCAT(\"a\";\"b\"))").put("A3","'0123")
  val formats=JSONObject().put("A1",JSONObject().put("bold",true).put("fill",0xffd9e3cd.toInt())).put("A2",JSONObject().put("number","euro").put("align","right")).put("B4",JSONObject().put("border",true))
  val file=File(i.targetContext.filesDir,"qa-sheet-export.xlsx")
  file.outputStream().use{SheetXlsx.write(cells,formats,JSONObject().put("A",180),it)}
  ZipFile(file).use{zip->check(zip.getEntry("xl/worksheets/sheet1.xml")!=null);check(zip.getEntry("xl/styles.xml")!=null)}
 }
}
