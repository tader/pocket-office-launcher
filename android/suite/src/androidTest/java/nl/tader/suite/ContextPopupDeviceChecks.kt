package nl.tader.suite

import android.app.Instrumentation
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import nl.tader.network.OfficeTransport
import org.json.JSONObject

/** Runs only in the disposable fixture package against the authenticated loopback fixture. */
object ContextPopupDeviceChecks {
 fun run(i: Instrumentation, cfg: JSONObject, control: () -> JSONObject): String {
  check(i.targetContext.packageName.endsWith(".fixture"))
  fun <T> ui(block: () -> T): T {
   var value: Any? = null; var failure: Throwable? = null
   i.runOnMainSync { try { value = block() } catch (t: Throwable) { failure = t } }
   failure?.let { throw it }
   @Suppress("UNCHECKED_CAST") return value as T
  }
  fun <T> field(name: String): T {
   val f = ContextAgentPopup.javaClass.getDeclaredField(name); f.isAccessible = true
   @Suppress("UNCHECKED_CAST") return f.get(ContextAgentPopup) as T
  }
  fun children(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { children(v.getChildAt(it)) } else emptyList()
  fun await(label: String, predicate: () -> Boolean) {
   val deadline = SystemClock.uptimeMillis() + 45000
   while (!predicate()) { check(SystemClock.uptimeMillis() < deadline) { "Popup fixture timeout: $label" }; SystemClock.sleep(100) }
  }
  fun key(code: Int, meta: Int = 0) {
   val now = SystemClock.uptimeMillis()
   i.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
   i.sendKeySync(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, meta))
   i.waitForIdleSync()
  }
  OfficeTransport(i.targetContext).configure(cfg.getString("url"), cfg.getString("token"))
  await("accessibility service") { GlobalAltAccessibilityService.instance != null }
  val service = GlobalAltAccessibilityService.instance!!
  val screenshot = ContextAgentPopup.javaClass.getDeclaredField("screenshotEnabled").apply { isAccessible = true }
  try {
   ui { screenshot.setBoolean(ContextAgentPopup, false); ContextAgentPopup.toggle(service, null) }
   await("agent profile") { ui { field<List<*>>("sources").isNotEmpty() } }
   ui { field<EditText>("input").apply { setText("Popup fixture message"); requestFocus() } }
   key(KeyEvent.KEYCODE_ENTER)
   await("question and approval") { ui { field<LinearLayout>("agentControls").childCount == 2 } }
   i.waitForIdleSync()
   val image = i.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).takeScreenshot() ?: error("Fixture screenshot unavailable")
   java.io.File(i.targetContext.cacheDir, "popup-controls-fixture.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
   image.recycle()
   fun button(label: String): Button = children(field<LinearLayout>("agentControls")).filterIsInstance<Button>().single { it.text.toString() == label }
   ui { button("Eenmaal toestaan").requestFocus() }
   key(KeyEvent.KEYCODE_ENTER)
   await("approval receipt") { control().getJSONObject("counts").getInt("approvals") == 1 }
   await("question available") { ui { children(field<LinearLayout>("agentControls")).filterIsInstance<Button>().any { it.text.toString() == "Fixture A" && it.isEnabled } } }
   ui { button("Fixture A").requestFocus() }
   key(KeyEvent.KEYCODE_ENTER)
   key(KeyEvent.KEYCODE_ENTER, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
   await("question receipt") { control().getJSONObject("counts").getInt("clarifications") == 1 }
   val counts = control().getJSONObject("counts")
   check(counts.getInt("runs") == 1 && counts.getInt("sessions") == 1)
   return "PASS: context popup real transport, keyboard send, approval and Ctrl+Enter answer through inert fixture"
  } finally { ui { ContextAgentPopup.hide() } }
 }
}
