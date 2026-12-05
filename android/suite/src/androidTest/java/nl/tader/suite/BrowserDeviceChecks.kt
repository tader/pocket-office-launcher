package nl.tader.suite

import android.app.Activity
import android.app.DownloadManager
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebView
import android.webkit.ValueCallback
import android.widget.EditText

/** Requires the disposable fixture package and an adb-reversed local-only HTTP server. */
object BrowserDeviceChecks {
 fun run(i: Instrumentation, activity: Activity) {
  check(i.targetContext.packageName == "nl.tader.pocketoffice.fixture")
  fun <T> ui(block: () -> T): T { var value: Any? = null; var error: Throwable? = null
   i.runOnMainSync { try { value = block() } catch (t: Throwable) { error = t } }; error?.let { throw it }
   @Suppress("UNCHECKED_CAST") return value as T
  }
  fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
  fun await(label: String, predicate: () -> Boolean) { val end = SystemClock.uptimeMillis() + 60000
   while (!predicate()) { check(SystemClock.uptimeMillis() < end) { "Browser fixture timeout: $label" }; SystemClock.sleep(150) }
  }
  ui { (activity as nl.tader.toolkit.EpocActivity).activate("Browser") }
  val root = activity.findViewById<ViewGroup>(android.R.id.content)
  val web = ui { all(root).filterIsInstance<WebView>().single() }
  val input = ui { all(root).filterIsInstance<EditText>().single() }
  fun ctrl(key: Int) {
   i.sendKeySync(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT))
   i.sendKeySync(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, key, 0, KeyEvent.META_CTRL_ON))
   i.sendKeySync(KeyEvent(0, 0, KeyEvent.ACTION_UP, key, 0, KeyEvent.META_CTRL_ON))
   i.sendKeySync(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT))
  }
  ctrl(KeyEvent.KEYCODE_N)
  await("second tab") { ui { all(root).filterIsInstance<WebView>().size == 2 } }
  ctrl(KeyEvent.KEYCODE_TAB)
  await("switch back to first tab") { ui { all(root).any { it.contentDescription?.toString()?.startsWith("Tab 1:") == true && it.contentDescription?.toString()?.contains("geselecteerd") == true } } }
  ctrl(KeyEvent.KEYCODE_W)
  await("close first tab") { ui { all(root).filterIsInstance<WebView>().size == 1 } }
  ctrl(KeyEvent.KEYCODE_N)
  await("replace closed tab") { ui { all(root).filterIsInstance<WebView>().size == 2 } }
  ctrl(KeyEvent.KEYCODE_W)
  await("close replacement tab") { ui { all(root).filterIsInstance<WebView>().size == 1 } }
  val remainingWeb = ui { all(root).filterIsInstance<WebView>().single() }
  ui { input.setText("http://127.0.0.1:18791/download.html"); input.onEditorAction(EditorInfo.IME_ACTION_GO) }
  await("test page") { ui { remainingWeb.title == "Download fixture" && remainingWeb.progress == 100 } }
  val point = ui { IntArray(2).also { remainingWeb.getLocationOnScreen(it) } }
  val now = SystemClock.uptimeMillis()
  i.sendPointerSync(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, (point[0] + 30).toFloat(), (point[1] + 35).toFloat(), 0))
  i.sendPointerSync(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, (point[0] + 30).toFloat(), (point[1] + 35).toFloat(), 0))
  val manager = activity.getSystemService(DownloadManager::class.java)
  var id = -1L
  try {
   await("download completed") {
    manager.query(DownloadManager.Query()).use { cursor ->
     while (cursor.moveToNext()) if (cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) == "pocket-browser-fixture.bin") {
      id = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
      val state = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
      check(state != DownloadManager.STATUS_FAILED) { "Download failed: " + cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)) }
      if (state == DownloadManager.STATUS_SUCCESSFUL) return@use true
     }; false
    }
   }
   val bytes = android.os.ParcelFileDescriptor.AutoCloseInputStream(manager.openDownloadedFile(id)).use { it.readBytes() }
   check(String(bytes, Charsets.UTF_8) == "Pocket Office fixture download\n")
   ui { input.setText("http://127.0.0.1:18791/upload.html"); input.onEditorAction(EditorInfo.IME_ACTION_GO) }
   await("upload page") { ui { remainingWeb.title == "Upload fixture" && remainingWeb.progress == 100 } }
   val uploadPoint = ui { IntArray(2).also { remainingWeb.getLocationOnScreen(it) } }
   val tap = SystemClock.uptimeMillis()
   i.sendPointerSync(MotionEvent.obtain(tap, tap, MotionEvent.ACTION_DOWN, (uploadPoint[0] + 35).toFloat(), (uploadPoint[1] + 35).toFloat(), 0))
   i.sendPointerSync(MotionEvent.obtain(tap, tap + 50, MotionEvent.ACTION_UP, (uploadPoint[0] + 35).toFloat(), (uploadPoint[1] + 35).toFloat(), 0))
   val picker = nl.tader.browser.BrowserFilePicker
   val pending = picker.javaClass.getDeclaredField("pending").apply { isAccessible = true }
   await("native file chooser") { pending.get(picker) != null }
   val uri = manager.getUriForDownloadedFile(id) ?: error("Downloaded file has no content URI")
   ui { check(picker.result(activity, 7193, Activity.RESULT_OK, Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))) }
   i.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
   fun pageValue(): String { val latch = java.util.concurrent.CountDownLatch(1); var text = ""
    ui { remainingWeb.evaluateJavascript("document.getElementById('result').textContent", ValueCallback { text = it; latch.countDown() }) }
    check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS)); return text
   }
   await("selected file read by page") { pageValue().contains("Pocket Office fixture download") }
   val systemPin = nl.tader.toolkit.DockItem.bookmark("http://127.0.0.1:18791/download.html", "System bookmark fixture")!!
   val drawerPin = nl.tader.toolkit.DockItem.bookmark("http://127.0.0.1:18791/upload.html", "Drawer bookmark fixture")!!
   val systemStore = nl.tader.toolkit.PinStore(activity)
   val drawerStore = nl.tader.toolkit.DockStore(activity, SuiteDock.appNames)
   try {
    systemStore.add(systemPin); drawerStore.add(drawerPin)
    ui { (activity as nl.tader.toolkit.EpocActivity).openItem(systemStore.items().single { it.id == systemPin.id }) }
    await("system bookmark opens in a new tab") { ui { all(root).filterIsInstance<WebView>().any { it !== remainingWeb && it.url == systemPin.target && it.progress == 100 } } }
    val beforeDrawer = ui { all(root).filterIsInstance<WebView>().size }
    val monitor = i.addMonitor(MainActivity::class.java.name, null, false)
    activity.startActivity(Intent(activity, MainActivity::class.java).putExtra("dock-id", drawerPin.id)
     .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    val drawerActivity = i.waitForMonitorWithTimeout(monitor, 3000) ?: activity
    i.removeMonitor(monitor)
    val drawerRoot = drawerActivity.findViewById<ViewGroup>(android.R.id.content)
    await("drawer bookmark opens through activity intent") { ui {
     val views = all(drawerRoot).filterIsInstance<WebView>()
     views.any { it.url == drawerPin.target && it.progress == 100 } &&
      (drawerActivity !== activity || (views.size == beforeDrawer + 1 && remainingWeb.url == drawerPin.target))
    } }
   } finally { systemStore.remove(systemPin.id); drawerStore.remove(drawerPin.id) }
  } finally { if (id >= 0) manager.remove(id) }
 }
}
