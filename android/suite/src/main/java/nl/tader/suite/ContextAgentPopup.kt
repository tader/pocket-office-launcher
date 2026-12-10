package nl.tader.suite

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.*
import nl.tader.agent.AgentIo
import nl.tader.agent.AgentQuery
import nl.tader.agent.contextExtension
import nl.tader.agent.AgentProviderRegistry
import nl.tader.agent.AgentCapability
import nl.tader.agent.AgentSource
import nl.tader.agent.AgentTransport
import nl.tader.agent.AgentFailure
import nl.tader.agent.AgentActions
import nl.tader.agent.AgentAction
import nl.tader.agent.AgentRichText
import nl.tader.agent.AgentQuestionCard
import nl.tader.agent.AgentStore
import nl.tader.agent.AgentControl
import nl.tader.agent.AgentCancellation
import nl.tader.agent.agentStateLabel
import nl.tader.agent.agentActivitySummary
import nl.tader.agent.agentVisibleAssistantText
import nl.tader.agent.agentPartialResponse
import nl.tader.agent.readAgentEventSnapshot
import nl.tader.agent.agentActivityDetails
import nl.tader.toolkit.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import android.util.Base64

/** A service-owned, cross-app chat surface. It never launches or foregrounds Pocket Office. */
/**
 * Clip to the display-level insets and the visible frame reported for this window. Invalid
 * frames can arrive before attachment or during rotation and should not constrain the panel.
 */
internal fun contextPopupPlacement(
    displayHeight: Int,
    parentTop: Int,
    insetBottom: Int,
    visibleTop: Int,
    visibleBottom: Int,
    desiredHeight: Int
): Pair<Int, Int> {
    val topLimit = parentTop.coerceIn(0, displayHeight - 1)
    val bottomLimit = (displayHeight - insetBottom).coerceIn(topLimit + 1, displayHeight)
    val frameTop = maxOf(topLimit, visibleTop)
    val frameBottom = minOf(bottomLimit, visibleBottom)
    val (top, bottom) = if (frameTop < frameBottom) frameTop to frameBottom else topLimit to bottomLimit
    val (y, height) = popupWindowBounds(displayHeight, top, displayHeight - bottom, desiredHeight)
    return (y - topLimit) to height
}

/**
 * Command bar (option C): anchored to the bottom of the usable frame, growing upward with its
 * content up to [cap]. Same frame clipping as [contextPopupPlacement]; y is relative to the top limit.
 */
internal fun commandBarPlacement(
    displayHeight: Int,
    parentTop: Int,
    insetBottom: Int,
    visibleTop: Int,
    visibleBottom: Int,
    contentHeight: Int,
    cap: Int,
    margin: Int
): Pair<Int, Int> {
    val topLimit = parentTop.coerceIn(0, displayHeight - 1)
    val bottomLimit = (displayHeight - insetBottom).coerceIn(topLimit + 1, displayHeight)
    val frameTop = maxOf(topLimit, visibleTop)
    val frameBottom = minOf(bottomLimit, visibleBottom)
    val (top, bottom) = if (frameTop < frameBottom) frameTop to frameBottom else topLimit to bottomLimit
    val available = (bottom - top - margin).coerceAtLeast(1)
    val height = contentHeight.coerceIn(1, minOf(cap.coerceAtLeast(1), available))
    return ((bottom - margin - height).coerceAtLeast(top) - topLimit) to height
}

internal object ContextAgentPopup {
    private val main = Handler(Looper.getMainLooper())
    private val providers = AgentProviderRegistry.DEFAULT
    @Volatile private var providerCapabilities = JSONObject()
    private fun supports(capability: AgentCapability, selected: AgentSource? = source): Boolean =
        selected?.let { providers.find(it)?.capabilities(providerCapabilities, it)?.contains(capability) } == true

    private fun extension(io: AgentIo, selected: AgentSource? = source) =
        selected?.let { providers.contextExtension(io, providerCapabilities, it) }
            ?: throw AgentFailure(code = "agent_source_unavailable")

    private fun read(io: AgentIo, binding: String, selected: AgentSource, query: AgentQuery) =
        providers.require(selected).read(io, binding, selected, query)

    private val ioPool = Executors.newSingleThreadExecutor()
    private val streamPool = Executors.newSingleThreadExecutor()
    private var streamCancel: AgentCancellation? = null
    private var streamRun = ""
    private var streamRefreshScheduled = false
    private val runRefreshGate = RefreshGate()
    private val streamRefresh = Runnable { streamRefreshScheduled = false; if (visible()) refreshRun() }
    private var layer: LinearLayout? = null
    private var viewGeneration = 0L
    private var service: AccessibilityService? = null
    private var log: LinearLayout? = null
    private var renderedRows: List<Pair<String,String>>? = null
    private var historyRows = emptyList<Pair<String,String>>()
    private var partialResponse = ""
    private var historyOffset = 0
    private var historyMore = false
    private var olderButton: Button? = null
    private var newerButton: Button? = null
    private var scroll: ScrollView? = null
    private var input: EditText? = null
    private var status: TextView? = null
    private var runStatus: TextView? = null
    private var runBarView: View? = null
    private var historyBarView: View? = null
    private var activityStatus: TextView? = null
    private var activityDetails: TextView? = null
    private var activityExpanded = false
    private var activitySummary = ""
    private var stopButton: Button? = null
    private var activeRun = ""
    private var selectedRunId = ""
    private var stopPending = false
    private var stopUncertain = false
    private var agentControls: LinearLayout? = null
    private var controlKeys = emptyList<String>()
    private var sourcePicker: Spinner? = null
    private var sources = emptyList<AgentSource>()
    private var sourcesLoading = false
    private var sourcesLoaded = false
    private var binding = ""
    private var source: AgentSource? = null
    private var captureOp = ""
    private var createInFlight = false
    private var contextId = ""
    private var pocketId = ""
    private var openFullButton:Button?=null
    private var contextLabel: TextView? = null
    /** What the agent will see: the captured app and document, never the raw excerpt. */
    internal fun contextStripText(): String {
        val c = suppliedCapture
        val parts = listOf(c?.optString("app").orEmpty(), c?.optJSONObject("context")?.optString("label").orEmpty())
            .filter { it.isNotBlank() && it != "Screen" && it != "Current screen" }.distinct()
        return parts.joinToString(" · ").ifBlank { UiStyle.label("Current screen", "Huidig scherm") }
    }
    private var nativeSessionId = ""
    private var sendingOp = ""
    private var sendInFlight = false
    private var sendingText = ""
    private var sendingScreenshot: String? = null
    private var unresolvedRunOp = ""
    private var sessionCheckPending = false
    private var polling: Runnable? = null
    private var suppliedCapture: JSONObject? = null
    private var captureBitmap: Bitmap? = null
    private var capturePending = false
    private var captureEncoding = false
    private var autoCaptureAttempted = false
    private var reviewedDataUrl: String? = null
    private var reviewedSha256: String? = null
    private var screenshotToggle: CheckBox? = null
    private var screenshotEnabled = false
    private var screenshotRevision = 0L
    private var newSessionButton: Button? = null
    private var newSessionRequested = false
    private var cardRoot: LinearLayout? = null
    private var confirmSlot: LinearLayout? = null
    private var proposalSlot: LinearLayout? = null
    private var proposals: List<JSONObject> = emptyList()
    private var pendingSendAfterCreate = false
    private val documentAppliesInFlight = mutableSetOf<String>()
    private val documentResultsInFlight = mutableSetOf<String>()
    private fun segment(value: String) = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun visible() = layer != null

    fun toggle(owner: AccessibilityService) {
        if (layer != null) hide() else { suppliedCapture = null; show(owner) }
    }

    fun toggle(owner: AccessibilityService, capture: JSONObject?) {
        if (layer != null) { hide(); return }
        suppliedCapture = capture?.let { JSONObject(it.toString()) }
        show(owner)
    }

    fun requestScreenshot(owner: AccessibilityService) {
        capturePending = true
        hide()
        try { owner.startActivity(Intent(owner, ScreenCaptureConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { capturePending = false; autoCaptureAttempted = true; show(owner); updateStatus("Schermopname niet beschikbaar; er is niets vastgelegd.") }
    }
    fun captureDenied(owner: AccessibilityService) {
        if (Looper.myLooper() != main.looper) { main.post { captureDenied(owner) }; return }
        capturePending = false; autoCaptureAttempted = true; screenshotEnabled = false
        show(owner); updateStatus(UiStyle.label("Screenshot declined.", "Schermopname geweigerd."))
    }
    fun captureFailed(owner: AccessibilityService) {
        if (Looper.myLooper() != main.looper) { main.post { captureFailed(owner) }; return }
        capturePending = false; autoCaptureAttempted = true
        show(owner); updateStatus("Schermopname mislukt.")
    }
    fun receiveScreenshot(owner: AccessibilityService, bitmap: Bitmap) {
        if (Looper.myLooper() != main.looper) { main.post { receiveScreenshot(owner, bitmap) }; return }
        capturePending = false; autoCaptureAttempted = true
        captureBitmap?.recycle(); captureBitmap = bitmap; show(owner)
    }

    private var draftLoading = false
    private var applyingDraft = false
    private var draftRevision = 0L
    private var draftSession = ""

    private fun saveSessionDraft(owner: android.content.Context, text: String, cursor: Int) {
        val selected = source ?: return
        val session = pocketId.ifEmpty { return }
        if (applyingDraft || draftLoading) return
        val expected = binding
        draftRevision = maxOf(draftRevision + 1, System.currentTimeMillis() * 1000)
        val revision = draftRevision
        ioPool.execute {
            runCatching { AgentStore(owner).use { it.saveDraft(selected.scope(expected), session, text, cursor, revision) } }
                .onFailure { main.post { if (service === owner && binding == expected && pocketId == session) updateStatus("Concept kon niet worden opgeslagen.") } }
        }
    }

    private fun loadSessionDraft(owner: AccessibilityService, selected: AgentSource) {
        val session = pocketId.ifEmpty { return }
        val expected = binding
        val generation = viewGeneration
        val prefs = owner.getSharedPreferences("context-agent-popup", 0)
        val legacyKey = "draft:$contextId"
        val legacy = prefs.getString(legacyKey, "").orEmpty()
        draftLoading = true
        input?.isEnabled = false
        ioPool.execute {
            val result = runCatching {
                AgentStore(owner).use { store ->
                    val scope = selected.scope(expected)
                    if (store.draftRevision(scope, session) == 0L && legacy.isNotEmpty())
                        store.saveDraft(scope, session, legacy, legacy.length, 1)
                    store.sessionDraft(scope, session)
                }
            }
            main.post {
                if (service !== owner || viewGeneration != generation || binding != expected || pocketId != session) return@post
                result.onFailure { updateStatus("Concept kon niet worden geladen.") }.onSuccess { draft ->
                    applyingDraft = true
                    input?.apply { setText(draft.text); setSelection(draft.cursor.coerceIn(0, length())) }
                    applyingDraft = false
                    draftRevision = draft.revision; draftSession = session
                    draftLoading = false
                    prefs.edit().remove(legacyKey).apply()
                    updateComposerAvailability()
                }
            }
        }
    }

    private fun updateComposerAvailability() {
        val writable = !sessionCheckPending && !draftLoading && source?.canSend == true && supports(AgentCapability.SEND)
        input?.isEnabled = writable
        layer?.findViewWithTag<View>("context-send")?.isEnabled = writable || !sourcesLoaded && !sourcesLoading
    }

    /** Explicit handoff only; a popup never foregrounds Core while receiving a response. */
    private fun openInAgent(){
        val owner=service?:return;val selected=source?:return;val session=pocketId
        if(session.isBlank()||draftLoading||sessionCheckPending)return
        val expected=binding
        val generation=viewGeneration
        input?.let { saveSessionDraft(owner, it.text.toString(), it.selectionStart.coerceAtLeast(0)) }
        ioPool.execute{try{
            AgentStore(owner).use{store->store.putSource(expected,selected);store.putSession(selected.scope(expected),store.session(selected.scope(expected),session)?:JSONObject().put("id",session).put("sourceId",selected.id).put("title",selected.label))}
            main.post{if(service!==owner||binding!=expected||pocketId!=session||viewGeneration!=generation)return@post
                val intent=Intent(owner,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("app","Agent").putExtra("agentSessionId",session).putExtra("agentSourceId",selected.id).putExtra("agentProviderId",selected.providerId)
                hide();owner.startActivity(intent)
            }
        }catch(_:Exception){main.post{updateStatus(UiStyle.label("Could not open this session. Try again.","Deze sessie kon niet worden geopend. Probeer opnieuw."))}}}
    }

    private fun chooseContextSession(offset: Int) {
        val owner = service ?: return
        if (sessionCheckPending || captureOp.isNotEmpty() || sendingOp.isNotEmpty() || proposals.any { it.optString("status") in listOf("prepared", "pending", "confirming", "uncertain", "awaiting_device") }) { updateStatus(UiStyle.label("Finish the current request first.", "Rond eerst de lopende aanvraag af.")); return }
        val selected = source ?: return
        if (!supports(AgentCapability.SESSIONS, selected)) return
        val expected = binding; val original = contextId; val generation = viewGeneration
        updateStatus(UiStyle.label("Loading sessions…", "Sessies laden…"))
        ioPool.execute { try {
            val page = extension(AgentTransport(owner), selected).sessions(expected,offset)
            val rows = page.optJSONArray("sessions") ?: JSONArray(); val next = (page.opt("nextOffset") as? Number)?.toInt()
            main.post { if (service !== owner || binding != expected || contextId != original || viewGeneration != generation) return@post
                updateStatus(""); val slot = confirmSlot ?: return@post; slot.removeAllViews(); slot.visibility = View.VISIBLE
                val list = LinearLayout(owner).apply { orientation = LinearLayout.VERTICAL }
                if (rows.length() == 0) list.addView(TextView(owner).apply { text = UiStyle.label("No available sessions", "Geen beschikbare sessies"); setTextColor(UiStyle.current().ink) })
                for (i in 0 until rows.length()) { val item = rows.optJSONObject(i) ?: continue; val id = item.optString("contextSessionId"); val sourceId = item.optString("sourceId"); if (id.isBlank() || item.optString("providerId", selected.providerId) != selected.providerId || contextSource(sources, selected.providerId, sourceId) == null) continue
                    list.addView(Button(owner).apply { text = listOf(item.optString("app"), item.optString("label"), sourceId).filter { it.isNotBlank() }.joinToString(" · "); isAllCaps = false; setOnClickListener { switchContextSession(id, selected.providerId, sourceId) } })
                }
                slot.addView(ScrollView(owner).apply { addView(list) }, LinearLayout.LayoutParams(-1, (160 * owner.resources.displayMetrics.density).toInt()))
                val bar = LinearLayout(owner)
                if (offset > 0) bar.addView(Button(owner).apply { text = UiStyle.label("Previous", "Vorige"); setOnClickListener { chooseContextSession((offset - 50).coerceAtLeast(0)) } })
                if (next != null) bar.addView(Button(owner).apply { text = UiStyle.label("Next", "Volgende"); setOnClickListener { chooseContextSession(next) } })
                bar.addView(Button(owner).apply { text = UiStyle.label("Close", "Sluiten"); setOnClickListener { slot.removeAllViews(); slot.visibility = View.GONE } }); slot.addView(bar); applyPopupTheme(slot)
            }
        } catch (_: Exception) { main.post { if (service === owner && binding == expected && contextId == original && viewGeneration == generation) updateStatus(UiStyle.label("Sessions unavailable.", "Sessies niet beschikbaar.")) } } }
    }

    private fun switchContextSession(id: String, providerId: String, sourceId: String) {
        val owner = service ?: return; val selected = contextSource(sources, providerId, sourceId) ?: run { updateStatus(UiStyle.label("Source unavailable.", "Bron niet beschikbaar.")); return }
        viewGeneration++
        polling?.let(main::removeCallbacks); polling = null; stopAgentStream()
        contextId = id; pocketId = ""; nativeSessionId = ""; selectedRunId = ""; runBarView?.visibility = View.GONE; historyBarView?.visibility = View.GONE; activityStatus?.visibility = View.GONE; (activityDetails?.parent as? View)?.visibility = View.GONE; source = selected; unresolvedRunOp = ""; sendingOp = ""; sendingText = ""; sendingScreenshot = null
        val prefs = owner.getSharedPreferences("context-agent-popup", 0)
        prefs.edit().putString("contextSessionId", id).putString("sourceId", sourceId).putString("providerId", selected.providerId).putString("providerBinding", binding).putString("providerSourceScope", selected.scope(binding)).remove("pocketSessionId").remove("nativeSessionId").remove("sendingOp").remove("sendingText").remove("sendingScreenshot").remove("sendingDraftRevision").apply()
        draftLoading=false; draftSession=""; input?.setText(prefs.getString("draft:$id", "")); sourcePicker?.setSelection(sources.indexOf(selected)); sourcePicker?.isEnabled = false
        confirmSlot?.removeAllViews(); confirmSlot?.visibility = View.GONE; proposalSlot?.removeAllViews(); proposals = emptyList(); log?.removeAllViews(); renderedRows = null; historyRows = emptyList(); partialResponse = ""; historyOffset = 0; historyMore = false
        activeRun = ""; stopButton?.isEnabled = false; agentControls?.removeAllViews(); (agentControls?.parent as? View)?.visibility = View.GONE; controlKeys = emptyList()
        reviewedDataUrl = null; reviewedSha256 = null; screenshotToggle?.isChecked = false; newSessionButton?.visibility = View.VISIBLE
        recoverSession()
    }

    private fun requestNewSession() {
        service?.let { startNewSession(it) }
    }

    private fun startNewSession(owner: AccessibilityService) {
        val prefs = owner.getSharedPreferences("context-agent-popup", 0)
        resetContextSession(prefs, input?.text?.toString().orEmpty(), binding)
        viewGeneration++
        polling?.let(main::removeCallbacks); polling = null; stopAgentStream()
        draftLoading=false; draftSession=""
        contextId = ""; pocketId = ""; nativeSessionId = ""; selectedRunId = ""; captureOp = ""
        unresolvedRunOp = ""; sendingOp = ""; sendingText = ""; sendingScreenshot = null
        sessionCheckPending = false; createInFlight = false; sendInFlight = false; pendingSendAfterCreate = false
        activeRun = ""; stopPending = false; stopUncertain = false
        activityStatus?.visibility=View.GONE;activityDetails?.text="";(activityDetails?.parent as? View)?.visibility=View.GONE;activityExpanded=false
        suppliedCapture = if (GlobalAltAccessibilityService.pocketOfficeForeground) GlobalAltAccessibilityService.contextCaptureProvider?.invoke() else null
        proposals = emptyList(); proposalSlot?.removeAllViews(); proposalSlot?.visibility = View.GONE
        confirmSlot?.removeAllViews(); confirmSlot?.visibility = View.GONE
        agentControls?.removeAllViews(); (agentControls?.parent as? View)?.visibility = View.GONE; controlKeys = emptyList()
        log?.removeAllViews(); renderedRows = null; historyRows = emptyList(); partialResponse = ""; historyOffset = 0; historyMore = false
        input?.setText(""); input?.requestFocus()
        reviewedDataUrl = null; reviewedSha256 = null; captureBitmap?.recycle(); captureBitmap = null; capturePending = false
        screenshotEnabled = false; screenshotToggle?.isChecked = false; autoCaptureAttempted = false
        updateStatus("")
        if (sourcesLoaded && !sourcesLoading) applySources(sources) else loadSources()
    }

    /** Encode off the UI thread; a revoked opt-in cannot publish a late image. */
    private fun useScreenshot(bitmap: Bitmap) {
        if (screenshotToggle?.isChecked != true) { bitmap.recycle();captureBitmap=null;return }
        val owner=service ?: run{bitmap.recycle();captureBitmap=null;return}
        val generation=viewGeneration;val revision=screenshotRevision
        captureBitmap=null;capturePending=true;captureEncoding=true
        ioPool.execute {
        var scaled: Bitmap? = null
        var dataUrl:String?=null;var digest:String?=null
        try {
            fun encode(image: Bitmap, format: Bitmap.CompressFormat, quality: Int): ByteArray {
                val out = ByteArrayOutputStream()
                check(image.compress(format, quality, out))
                return out.toByteArray()
            }
            // The Switchboard peer frame is capped at 2 MiB, including base64 and JSON.
            // Keep enough room for the request envelope and a full-length user message.
            val limit = 900 * 1024
            var bytes = encode(bitmap, Bitmap.CompressFormat.PNG, 100)
            var mime = "png"
            if (bytes.size > limit) {
                mime = "jpeg"
                var image = bitmap
                while (true) {
                    for (quality in listOf(85, 70, 55)) {
                        bytes = encode(image, Bitmap.CompressFormat.JPEG, quality)
                        if (bytes.size <= limit) break
                    }
                    if (bytes.size <= limit) break
                    require(image.width > 320 && image.height > 160) { "Schermbeeld te groot" }
                    val next = Bitmap.createScaledBitmap(image, (image.width * .8f).toInt(), (image.height * .8f).toInt(), true)
                    scaled?.recycle(); scaled = next; image = next
                }
            }
            require(bytes.isNotEmpty() && bytes.size <= limit) { "Schermbeeld te groot" }
            dataUrl = "data:image/$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
            digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        } catch (_: Exception) { }
        finally { scaled?.recycle();bitmap.recycle() }
        main.post{
            if(service!==owner||viewGeneration!=generation||screenshotRevision!=revision)return@post
            capturePending=false;captureEncoding=false
            if(screenshotToggle?.isChecked==true){reviewedDataUrl=dataUrl;reviewedSha256=digest;if(dataUrl==null)updateStatus(UiStyle.label("Screenshot could not be prepared.","Screenshot kon niet worden voorbereid."))}
        }
        }
    }

    fun hide() {
        val old = layer ?: return
        viewGeneration++
        polling?.let(main::removeCallbacks); polling = null; stopAgentStream()
        // A hidden popup may recover session admission later, but reopening it must
        // never turn that recovery into a new model request.
        pendingSendAfterCreate = false
        val s = service
        if(captureEncoding){captureEncoding=false;capturePending=false}
        if (!capturePending) autoCaptureAttempted = false
        if (!capturePending) { screenshotRevision++;screenshotEnabled=false;reviewedDataUrl=null;reviewedSha256=null;captureBitmap?.recycle();captureBitmap=null }
        layer = null; service = null; log = null; scroll = null; input = null; status = null; sourcePicker = null; screenshotToggle = null; newSessionButton = null; runBarView = null; historyBarView = null
        try { if (s != null) (s.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager).removeView(old) } catch (_: Exception) { }
    }

    fun onKey(event: KeyEvent): Boolean {
        val root = layer ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && event.isCtrlPressed && event.keyCode == KeyEvent.KEYCODE_PAGE_UP && historyMore) { historyOffset += 100; refreshHistory(); return true }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && event.isCtrlPressed && event.keyCode == KeyEvent.KEYCODE_PAGE_DOWN && historyOffset > 0) { historyOffset = (historyOffset - 100).coerceAtLeast(0); refreshHistory(); return true }
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ESCAPE) { if (proposals.any { it.optString("status") == "prepared" }) cancelProposal(proposals.last { it.optString("status") == "prepared" }) else hide(); return true }
        val focusedControl = root.findFocus()?.let { focused -> var parent: android.view.ViewParent? = focused.parent; var inside = false; while (parent != null) { if (parent === agentControls) { inside = true; break }; parent = parent.parent }; inside } == true
        if (!focusedControl && event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER && event.isCtrlPressed) { proposals.lastOrNull { it.optString("status") in listOf("prepared", "awaiting_device") }?.let { confirmProposal(it); return true } }
        // AccessibilityService receives global key events before the overlay's editor. Forward
        // ordinary keyboard input to the focused child so physical keyboard chat works globally.
        if (event.keyCode in setOf(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT)) return false
        val focused = root.findFocus() ?: input
        return focused?.dispatchKeyEvent(event) ?: false
    }

    private fun show(owner: AccessibilityService) {
        viewGeneration++
        service = owner
        renderedRows = null; historyRows = emptyList(); partialResponse = ""; historyOffset = 0; historyMore = false; selectedRunId = ""; sendInFlight = false; createInFlight = false
        val density = owner.resources.displayMetrics.density
        fun dp(n: Int) = (n * density + .5f).toInt()
        val t = UiStyle.current()
        val prefs = owner.getSharedPreferences("context-agent-popup", 0)
        binding = AgentTransport(owner).binding()
        draftLoading = false; draftRevision = 0L; draftSession = ""
        contextId = prefs.getString("contextSessionId", "").orEmpty()
        sessionCheckPending = contextId.isNotEmpty(); unresolvedRunOp = ""
        pocketId = prefs.getString("pocketSessionId", "").orEmpty()
        nativeSessionId = prefs.getString("nativeSessionId", "").orEmpty()
        captureOp = prefs.getString("captureOp", "").orEmpty()
        sendingOp = prefs.getString("sendingOp", "").orEmpty()
        sendingText = prefs.getString("sendingText", "").orEmpty()
        sendingScreenshot = prefs.getString("sendingScreenshot", null)
        val orphanDraft = prefs.getString("draft:", "").orEmpty()
        val restoreDraft = contextId.isNotEmpty() && prefs.getString("draft:$contextId", "").isNullOrEmpty() && orphanDraft.isNotEmpty()
        if (restoreDraft) prefs.edit().putString("draft:$contextId", orphanDraft).remove("draft:").apply()

        val card = createCard(owner,prefs)

        val wm = owner.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager
        // Starts as the bar alone; queueResize grows it upward to fit the conversation, at most 62% of the display.
        val desired = (owner.resources.displayMetrics.heightPixels * .62f).toInt()
        val params = WindowManager.LayoutParams(
            (owner.resources.displayMetrics.widthPixels * .84f).toInt(),
            dp(96),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL // y comes from commandBarPlacement
            y = (owner.resources.displayMetrics.heightPixels - dp(96) - dp(6)).coerceAtLeast(0)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                setFitInsetsTypes(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                setFitInsetsIgnoringVisibility(false)
            }
        }
        try { wm.addView(card, params); layer = card; input?.requestFocus() } catch (_: Exception) { layer = null; service = null; return }

        val visible = android.graphics.Rect()
        val offsets = IntArray(2)
        var resizeQueued = false
        fun queueResize() {
            if (resizeQueued || layer !== card) return
            resizeQueued = true
            card.postOnAnimation {
                resizeQueued = false
                if (layer !== card) return@postOnAnimation
                card.getWindowVisibleDisplayFrame(visible)
                val metrics = if (android.os.Build.VERSION.SDK_INT >= 30) runCatching { wm.maximumWindowMetrics }.getOrNull() else null
                val bounds = if (android.os.Build.VERSION.SDK_INT >= 30) metrics?.bounds else null
                val displayHeight = bounds?.height()?.takeIf { it > 0 } ?: owner.resources.displayMetrics.heightPixels
                if (displayHeight <= 0) return@postOnAnimation
                val displayTop = bounds?.top ?: 0
                var parentTop = 0
                var insetBottom = 0
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    // Local overlay insets measure intersections with the card. Query display
                    // bounds so a keyboard beneath the shrunken card stays accounted for.
                    val insets = runCatching { metrics?.windowInsets }.getOrNull()
                    val bars = insets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    parentTop = bars?.top ?: 0
                    insetBottom = maxOf(bars?.bottom ?: 0, insets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0)
                    val overlap = card.rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0
                    if (overlap > 0) {
                        card.getLocationOnScreen(offsets)
                        insetBottom = maxOf(insetBottom, displayHeight - (offsets[1] - displayTop + card.height - overlap))
                    }
                }
                // Content height: measure with unbounded height so the transcript reports its full size.
                card.measure(View.MeasureSpec.makeMeasureSpec(params.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                val cap = desired.coerceAtMost((displayHeight * .62f).toInt())
                val (y, height) = commandBarPlacement(displayHeight, parentTop, insetBottom, visible.top - displayTop, visible.bottom - displayTop, card.measuredHeight, cap, dp(6))
                if (params.y == y && params.height == height) return@postOnAnimation
                params.y = y
                params.height = height
                runCatching { wm.updateViewLayout(card, params) }
            }
        }
        card.viewTreeObserver.addOnGlobalLayoutListener { queueResize() }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            card.setOnApplyWindowInsetsListener { _, insets -> queueResize(); insets }
            card.requestApplyInsets()
        }
        queueResize()
        loadSources()
        updateComposerAvailability()
        if (restoreDraft) updateStatus("Concept hersteld. Controleer de uitkomst van de vorige aanvraag voordat je opnieuw verstuurt.")
        captureBitmap?.let { useScreenshot(it) }
        if (screenshotToggle?.isChecked == true && !autoCaptureAttempted && !capturePending && reviewedDataUrl == null && captureBitmap == null) {
            autoCaptureAttempted = true
            requestScreenshot(owner)
        }
    }

    /** Pure view construction, also used for native layout checks without a global overlay. */
    internal fun createCard(owner:android.content.Context,prefs:android.content.SharedPreferences):LinearLayout {
        val density=owner.resources.displayMetrics.density
        fun dp(n:Int)=(n*density+.5f).toInt()
        val t=UiStyle.current()
        // Option C, command bar: transcript above, a slim context strip, and the input bar at the bottom.
        // The window starts as just the bar and grows upward as the conversation needs room (see commandBarPlacement).
        val card = LinearLayout(owner).apply {
            orientation = LinearLayout.VERTICAL
            tag = "popup-root"
            setPadding(dp(6), dp(3), dp(6), dp(4))
            background = GradientDrawable().apply { setColor(t.paper); setStroke(dp(1), t.ink); cornerRadius = dp(5).toFloat() }
            elevation = dp(8).toFloat()
        }
        cardRoot = card
        fun compactButton(glyph:String,label:String,action:()->Unit)=Button(owner).apply {
            text=glyph;contentDescription=label;tooltipText=label;isAllCaps=false;textSize=16f
            minWidth=0;minimumWidth=0;minHeight=0;minimumHeight=0;setPadding(0,0,0,0)
            setOnClickListener{action()}
        }
        // Only actionable questions/proposals appear, inline with the conversation.
        confirmSlot = LinearLayout(owner).apply { orientation=LinearLayout.VERTICAL;visibility=View.GONE }
        proposalSlot = LinearLayout(owner).apply { orientation=LinearLayout.VERTICAL;visibility=View.GONE }
        agentControls = LinearLayout(owner).apply { orientation=LinearLayout.VERTICAL }
        runBarView=null;historyBarView=null;runStatus=null;stopButton=null;olderButton=null;newerButton=null
        activityExpanded=false
        activityDetails=TextView(owner).apply{tag="context-tool-details";textSize=11f;setTextIsSelectable(true)}
        val toolDetails=LinearLayout(owner).apply{orientation=LinearLayout.VERTICAL;visibility=View.GONE;addView(activityDetails)}
        activityStatus=TextView(owner).apply{
            tag="context-tool-summary";textSize=11f;visibility=View.GONE;minHeight=dp(24);gravity=Gravity.CENTER_VERTICAL;maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END
            isFocusable=true
            setOnClickListener{activityExpanded=!activityExpanded;renderActivity(activitySummary,activityDetails?.text?.toString().orEmpty())}
        }
        controlKeys=emptyList();activeRun="";stopPending=false;stopUncertain=false
        scroll = ScrollView(owner).apply { tag="context-transcript"; isFillViewport = true; isVerticalScrollBarEnabled=true; log = LinearLayout(owner).apply { orientation = LinearLayout.VERTICAL }; addView(LinearLayout(owner).apply{orientation=LinearLayout.VERTICAL;addView(log);addView(activityStatus);addView(toolDetails);addView(confirmSlot);addView(proposalSlot);addView(LinearLayout(owner).apply{orientation=LinearLayout.VERTICAL;visibility=View.GONE;addView(agentControls)})}) }
        card.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Context strip: what the agent will see, plus session actions. Kept at 28dp so the bar stays slim.
        val strip = LinearLayout(owner).apply { gravity = Gravity.CENTER_VERTICAL; tag="context-strip" }
        contextLabel = TextView(owner).apply { tag="context-label";textSize=11f;setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.END;setTextColor(t.muted);text=contextStripText() }
        strip.addView(contextLabel, LinearLayout.LayoutParams(0, -2, 1f))
        newSessionButton = compactButton("＋",UiStyle.label("New session (Ctrl+N)","Nieuwe sessie (Ctrl+N)")){requestNewSession()}.apply{tag="context-new"}
        strip.addView(newSessionButton, LinearLayout.LayoutParams(dp(32), dp(28)))
        openFullButton=compactButton("↗",UiStyle.label("Open this session in Agent","Deze sessie in Agent openen")){openInAgent()}.apply{tag="context-open-agent";visibility=if(pocketId.isNotEmpty())View.VISIBLE else View.GONE}
        strip.addView(openFullButton,LinearLayout.LayoutParams(dp(32),dp(28)))
        strip.addView(compactButton("×",UiStyle.label("Close (Esc)","Sluiten (Esc)")){hide()}.apply{tag="context-close"}, LinearLayout.LayoutParams(dp(32), dp(28)))
        card.addView(strip)
        status = TextView(owner).apply { textSize = 11f; setTextColor(t.muted);visibility=View.GONE;tag="context-status" }
        card.addView(status)

        // Input bar: @profile chip, message, screen toggle, send.
        sourcePicker = Spinner(owner).apply { tag="context-profile";minimumHeight=dp(32);contentDescription=UiStyle.label("Agent profile (type @name to switch)","Agentprofiel (typ @naam om te wisselen)") }
        sourcePicker?.isEnabled = contextId.isEmpty() && captureOp.isEmpty()

        input = EditText(owner).apply {
            hint = UiStyle.label("Ask about this screen…", "Vraag iets over dit scherm…");textSize=14f;setPadding(dp(6),dp(4),dp(6),dp(4));minHeight=dp(32); minLines = 1; maxLines = 4; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND; setText(prefs.getString("draft:$contextId", ""))
            setOnEditorActionListener { _, action, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN && !event.isShiftPressed
                if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEND || enter) { send(); true } else false
            }
            setOnKeyListener { _, key, e -> if (key == KeyEvent.KEYCODE_ENTER && !e.isShiftPressed) { if (e.action == KeyEvent.ACTION_DOWN) send(); true } else false }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (applyingDraft) return
                    val text = s?.toString().orEmpty()
                    if (pocketId.isEmpty()) prefs.edit().putString("draft:$contextId", text).apply()
                    else saveSessionDraft(owner, text, (start + count).coerceIn(0, text.length))
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        val compose = LinearLayout(owner).apply { gravity = Gravity.CENTER_VERTICAL; tag="context-bar" }
        compose.addView(sourcePicker, LinearLayout.LayoutParams(-2, dp(32)).apply{marginEnd=dp(4)})
        compose.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        screenshotToggle=CheckBox(owner).apply{
            tag="context-screenshot";text=UiStyle.label("Screen","Scherm");textSize=11f;contentDescription=UiStyle.label("Include screenshot","Screenshot meesturen")
            minWidth=0;minimumWidth=0;minHeight=0;minimumHeight=0;setPadding(0,0,dp(2),0);isChecked=screenshotEnabled
            setOnCheckedChangeListener{_,checked->
                screenshotRevision++
                screenshotEnabled=checked
                if(!checked){capturePending=false;captureEncoding=false;reviewedDataUrl=null;reviewedSha256=null;captureBitmap?.recycle();captureBitmap=null}
                else if(reviewedDataUrl==null&&!capturePending){service?.let{autoCaptureAttempted=true;requestScreenshot(it)}}
            }
        }
        compose.addView(screenshotToggle,LinearLayout.LayoutParams(-2,dp(32)))
        compose.addView(compactButton("↑",UiStyle.label("Send (Enter)","Stuur (Enter)")){send()}.apply{tag="context-send"},LinearLayout.LayoutParams(dp(32),dp(32)))
        card.addView(compose)
        UiStyle.watch(card, "context-popup-theme") { applyPopupTheme(card) }

        return card
    }

    private fun sourcesReady(): Boolean {
        if (sourcesLoading) { updateStatus(UiStyle.label("Loading agent profiles…", "Agentprofielen laden…")); return false }
        if (!sourcesLoaded) { loadSources(); return false }
        if (source == null) {
            updateStatus(if (captureOp.isNotEmpty() || contextId.isNotEmpty())
                UiStyle.label("The original agent profile is unavailable. The pending request has been preserved.", "Het oorspronkelijke agentprofiel is niet beschikbaar. De lopende aanvraag is bewaard.")
                else UiStyle.label("No available agent profile.", "Geen beschikbaar agentprofiel."))
            return false
        }
        return true
    }

    private fun applySources(found: List<AgentSource>) {
        val owner = service ?: return
        sourcesLoading = false; sourcesLoaded = true; sources = found
        val prefs = owner.getSharedPreferences("context-agent-popup", 0)
        val pinned = contextId.isNotEmpty() || captureOp.isNotEmpty()
        val savedBinding = prefs.getString("providerBinding", binding)
        val savedScope = prefs.getString("providerSourceScope", null)
        val restored = contextSource(found, prefs.getString("providerId", "").orEmpty(), prefs.getString("sourceId", "").orEmpty())
        source = if (pinned) restored?.takeIf {
            savedBinding == binding && (savedScope == null || savedScope == it.scope(binding))
        } else restored ?: found.firstOrNull()
        sourcePicker?.onItemSelectedListener = null
        val names = found.map { "${it.label} · ${it.profile}" }
        sourcePicker?.adapter = object : ArrayAdapter<String>(owner, android.R.layout.simple_spinner_dropdown_item, names) {
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View = super.getView(position, convertView, parent).also { (it as? TextView)?.apply{textSize=13f;setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.END;maxWidth=(150*resources.displayMetrics.density).toInt();found.getOrNull(position)?.let{s->text="@"+s.label}};applyPopupTheme(it) }
            override fun getDropDownView(position: Int, convertView: View?, parent: android.view.ViewGroup): View = super.getDropDownView(position, convertView, parent).also { (it as? TextView)?.textSize=14f;it.setBackgroundColor(UiStyle.current().surface); applyPopupTheme(it) }
        }
        sourcePicker?.isEnabled = !pinned && found.isNotEmpty()
        source?.let { selected ->
            sourcePicker?.setSelection(found.indexOf(selected))
            sourcePicker?.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (contextId.isEmpty() && captureOp.isEmpty()) sources.getOrNull(position)?.let { source = it; updateComposerAvailability() }
                }
            }
        }
        updateComposerAvailability()
        if (!sourcesReady()) return
        if (contextId.isEmpty() && captureOp.isNotEmpty()) { pendingSendAfterCreate = false; recoverPendingAdmission() }
        else if (contextId.isEmpty()) updateStatus(if (supports(AgentCapability.SEND) && source?.canSend == true) "" else UiStyle.label("Read-only agent source.", "Agentbron is alleen-lezen."))
        else recoverSession()
    }

    private fun loadSources() {
        val owner = service ?: return; val expected = binding; val generation = viewGeneration; val transport = AgentTransport(owner)
        sourcesLoading = true; sourcesLoaded = false; source = null; sources = emptyList()
        sourcePicker?.isEnabled = false
        if (contextId.isEmpty()) updateStatus(UiStyle.label("Loading agent profiles…", "Agentprofielen laden…"))
        ioPool.execute { try {
            val result = transport.request(expected, "/v1/chat/sources")
            val capabilities=transport.request(expected,"/v1/capabilities")
            val rows = result.getJSONArray("sources")
            val found = contextSources(providers, transport, capabilities, (0 until rows.length()).mapNotNull { AgentSource.parse(rows.getJSONObject(it)) })
            main.post { if (service !== owner || binding != expected || viewGeneration != generation) return@post; providerCapabilities=capabilities; applySources(found) }
        } catch (_: Exception) { main.post {
            if (service !== owner || binding != expected || viewGeneration != generation) return@post
            sourcesLoading = false
            updateComposerAvailability()
            updateStatus(UiStyle.label("Agent profiles unavailable. Press Send to retry.", "Agentprofielen laden mislukt. Druk op Stuur om opnieuw te proberen."))
        } } }
    }

    private fun beginSession(forceNew: Boolean) {
        val owner = service ?: return
        if (createInFlight || !sourcesReady() || !supports(AgentCapability.SEND) || source?.canSend != true) return
        val prefs = owner.getSharedPreferences("context-agent-popup", 0)
        val selected = (if (captureOp.isNotEmpty()) contextSource(sources, prefs.getString("providerId", "").orEmpty(), prefs.getString("sourceId", "").orEmpty()) else source) ?: run { updateStatus("Geen beschikbaar agentprofiel."); return }
        if (!forceNew && contextId.isNotEmpty()) return
        // An explicit retry uses the original UUID and the exact frozen capture.
        val retryingCreate = captureOp.isNotEmpty()
        val createNew = forceNew && !retryingCreate
        val op = if (retryingCreate) captureOp else UUID.randomUUID().toString()
        captureOp = op; prefs.edit().putString("captureOp", op).putString("sourceId", selected.id).putString("providerId", selected.providerId).putString("providerBinding", binding).putString("providerSourceScope", selected.scope(binding)).apply()
        sourcePicker?.isEnabled = false
        val bindingAtStart = binding; val generation = viewGeneration
        val savedCapture = prefs.getString("capturePayload", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (retryingCreate && savedCapture == null) { createInFlight = false; updateStatus(UiStyle.label("The original capture is unavailable; the request cannot be retried.", "De oorspronkelijke context ontbreekt; de aanvraag kan niet opnieuw worden verstuurd.")); return }
        val capture = savedCapture
            ?: suppliedCapture?.let { JSONObject(it.toString()) }
            ?: JSONObject().put("version", 1).put("captureId", UUID.randomUUID().toString()).put("capturedAt", java.time.Instant.now().toString()).put("app", "Screen").put("context", JSONObject().put("kind", "screen").put("label", "Current screen").put("refs", JSONObject()).put("excerpt", ""))
        val screenshot = reviewedDataUrl
        val sha = reviewedSha256
        if (savedCapture == null && screenshot != null && sha != null) capture.put("screenshot", JSONObject().put("dataUrl", screenshot).put("sha256", sha).put("reviewed", true).put("sensitiveDataChecked", true).put("redacted", false))
        prefs.edit().putString("capturePayload", capture.toString()).apply()
        val transport = AgentTransport(owner); createInFlight = true
        updateStatus(UiStyle.label("Starting session…", "Sessie starten…"))
        ioPool.execute { try {
            val result = extension(transport, selected).create(bindingAtStart, JSONObject().put("opId", op).put("agentSourceId", selected.id).put("capture", capture))
            if (result.optString("status") == "rejected") {
                main.post {
                    if (service !== owner || binding != bindingAtStart || captureOp != op || viewGeneration != generation) return@post
                    createInFlight = false; captureOp = ""; pendingSendAfterCreate = false; sourcePicker?.isEnabled = true
                    prefs.edit().remove("captureOp").remove("capturePayload").apply()
                    updateStatus("Sessie geweigerd. Druk opnieuw op Enter om een nieuwe sessie te starten.")
                }
                return@execute
            }
            if (result.optString("status") != "accepted") throw IllegalStateException("Sessieacceptatie is onzeker; dezelfde aanvraag wordt hersteld.")
            main.post {
                if (service !== owner || binding != bindingAtStart || captureOp != op || viewGeneration != generation) return@post
                createInFlight = false
                try { acceptContextAdmission(owner, selected, result, op, createNew) } catch (_: Exception) { recoverPendingAdmission() }
            }
        } catch (e: Exception) { main.post { if (service !== owner || binding != bindingAtStart || captureOp != op || viewGeneration != generation) return@post; createInFlight = false; val reason = (e as? AgentFailure)?.code ?: "agent_connection_failed"; if (reason == "stale_capture") { captureOp = ""; suppliedCapture = null; pendingSendAfterCreate = false; sourcePicker?.isEnabled = true; prefs.edit().remove("captureOp").remove("capturePayload").apply(); updateStatus("Schermcontext verlopen. Druk opnieuw op Enter.") } else if (reason == "agent_session_admission_failed") { pendingSendAfterCreate = false; updateStatus(UiStyle.label("Agent connection failed. Send retries the same request.", "Agentverbinding mislukt. Stuur probeert dezelfde aanvraag opnieuw.")) } else { updateStatus(UiStyle.label("Checking session admission…", "Sessieaanvraag controleren…")); recoverPendingAdmission() } } } }
    }

    private fun acceptContextAdmission(owner: AccessibilityService, selected: AgentSource, result: JSONObject, op: String, createNew: Boolean) {
        require(result.optString("contextSessionId") == op && result.optString("status") == "accepted" && result.optString("sourceId") == selected.id && result.optString("providerId", selected.providerId) == selected.providerId)
        val nextId = result.getString("id"); val native = result.getJSONObject("native").getString("sessionId"); require(nextId.isNotBlank() && native.isNotBlank())
        val prefs = owner.getSharedPreferences("context-agent-popup", 0); val oldContext = contextId
        val currentDraft = input?.text?.toString().orEmpty().ifEmpty { prefs.getString("draft:", "").orEmpty() }
        contextId = op; pocketId = nextId; openFullButton?.visibility=View.VISIBLE; nativeSessionId = native; runBarView?.visibility = if (supportsRuns(selected)) View.VISIBLE else View.GONE; historyBarView?.visibility = if (supports(AgentCapability.HISTORY, selected)) View.VISIBLE else View.GONE
        captureOp = ""; newSessionButton?.visibility = View.VISIBLE
        val edit = prefs.edit().putString("contextSessionId", contextId).putString("pocketSessionId", pocketId).putString("nativeSessionId", nativeSessionId).putString("sourceId", selected.id).putString("providerId", selected.providerId).putString("providerBinding", binding).putString("providerSourceScope", selected.scope(binding)).remove("captureOp").remove("capturePayload")
        if (oldContext.isEmpty() && !createNew) edit.putString("draft:$contextId", currentDraft).remove("draft:")
        edit.apply(); confirmSlot?.removeAllViews(); confirmSlot?.visibility = View.GONE
        if (createNew) { input?.setText(""); prefs.edit().putString("draft:$contextId", "").apply(); log?.removeAllViews(); renderedRows = null }
        else if (input?.text.isNullOrEmpty() && currentDraft.isNotEmpty()) input?.setText(currentDraft)
        draftSession = pocketId
        if (!createNew) input?.let { saveSessionDraft(owner, it.text.toString(), it.selectionStart.coerceAtLeast(0)) }
        suppliedCapture = null; updateStatus(""); refreshHistory(); startPolling()
        val unresolved = result.optJSONObject("unresolvedRun")?.optString("opId").orEmpty()
        if (unresolved.isNotEmpty()) { pendingSendAfterCreate = false; unresolvedRunOp = unresolved; recoverSession() }
        else if (pendingSendAfterCreate) { pendingSendAfterCreate = false; send() }
    }

    private fun recoverPendingAdmission() {
        val owner = service ?: return; val expected = binding; val op = captureOp.ifEmpty { return }; val generation = viewGeneration
        if (createInFlight) return
        val selected = source ?: run { updateStatus(UiStyle.label("Agent source unavailable.", "Agentbron niet beschikbaar.")); return }
        createInFlight = true; updateStatus(UiStyle.label("Checking session admission…", "Sessieaanvraag controleren…"))
        ioPool.execute {
            val result = runCatching { recoverContextAdmission(extension(AgentTransport(owner), selected), expected, op, supports(AgentCapability.RECEIPTS, selected)) }.getOrNull()
            main.post { if (service !== owner || binding != expected || captureOp != op || viewGeneration != generation) return@post
                createInFlight = false
                if (result?.optString("status") == "accepted") {
                    try { acceptContextAdmission(owner, selected, result, op, false); return@post } catch (_: Exception) { }
                } else if (result?.optString("status") == "rejected") {
                    captureOp = ""; pendingSendAfterCreate = false; owner.getSharedPreferences("context-agent-popup", 0).edit().remove("captureOp").remove("capturePayload").apply(); sourcePicker?.isEnabled = true
                    updateStatus(UiStyle.label("Session was rejected.", "Sessie is geweigerd.")); return@post
                }
                pendingSendAfterCreate = false
                updateStatus(UiStyle.label("Session not confirmed. Send retries the same request.", "Sessie niet bevestigd. Stuur probeert dezelfde aanvraag opnieuw."))
            }
        }
    }

    private fun recoverSession() {
        val owner = service ?: return; val expected = binding; val id = contextId; val generation = viewGeneration; val pendingOp = sendingOp; val expectedPocket = pocketId; val transport = AgentTransport(owner)
        val selected = source ?: return
        val prefs = owner.getSharedPreferences("context-agent-popup", 0)
        val pendingRevision = prefs.getLong("sendingDraftRevision", 0L)
        sessionCheckPending = true; updateComposerAvailability()
        ioPool.execute { try {
            val context = extension(transport, selected)
            fun readContextSession() = context.session(expected,id).also { envelope ->
                require(envelope.optString("sourceId", selected.id) == selected.id && envelope.optString("providerId", selected.providerId) == selected.providerId)
            }
            val envelope = readContextSession()
            val n = envelope.optJSONObject("native")?.optString("sessionId").orEmpty(); val pocket = envelope.optString("id")
            require(pocket.isNotEmpty() && (expectedPocket.isEmpty() || pocket == expectedPocket))
            val unresolved = envelope.optJSONObject("unresolvedRun")?.optString("opId").orEmpty().ifEmpty { pendingOp }
            val resolution = if (unresolved.isNotEmpty() && supports(AgentCapability.RECEIPTS, selected)) runCatching { context.reconcile(expected,unresolved).optString("status") }.getOrNull() else null
            val remaining = if (resolution in listOf("accepted", "rejected")) runCatching { readContextSession().optJSONObject("unresolvedRun")?.optString("opId").orEmpty() }.getOrNull() ?: "recovery-failed" else unresolved
            if (resolution == "accepted" && unresolved == pendingOp && pendingRevision > 0 && pocket.isNotEmpty())
                AgentStore(owner).use { it.retireSessionDraft(selected.scope(expected), pocket, pendingRevision) }
            main.post { if (service !== owner || contextId != id || binding != expected || viewGeneration != generation) return@post; sessionCheckPending = false; if (n.isNotEmpty()) nativeSessionId = n; if (pocket.isNotEmpty()) { pocketId = pocket; openFullButton?.visibility=View.VISIBLE; runBarView?.visibility = if (supportsRuns(selected)) View.VISIBLE else View.GONE; historyBarView?.visibility = if (supports(AgentCapability.HISTORY, selected)) View.VISIBLE else View.GONE }
                prefs.edit().putString("nativeSessionId", nativeSessionId).putString("pocketSessionId", pocketId)
                    .putString("providerId", selected.providerId).putString("providerBinding", binding)
                    .putString("providerSourceScope", selected.scope(binding)).apply()
                if (unresolved.isNotEmpty() && resolution in listOf("accepted", "rejected") && sendingOp == unresolved) {
                    val previousText = sendingText; sendingOp = ""; sendingText = ""; sendingScreenshot = null
                    val edit = prefs.edit().remove("sendingOp").remove("sendingText").remove("sendingScreenshot").remove("sendingDraftRevision")
                    if (resolution == "accepted" && (pendingRevision == 0L || draftRevision == pendingRevision) && input?.text?.toString()?.trim() == previousText) {
                        applyingDraft = true; input?.setText(""); applyingDraft = false; edit.remove("draft:$id")
                    }
                    edit.apply(); updateStatus(if (resolution == "accepted") "Vorige aanvraag geaccepteerd." else "Vorige aanvraag niet geaccepteerd.")
                }
                unresolvedRunOp = remaining
                if (remaining.isNotEmpty()) updateStatus("Vorige aanvraag heeft een onzekere uitkomst. Controleer deze of begin een nieuwe sessie.")
                if (pocketId.isNotEmpty() && draftSession != pocketId) loadSessionDraft(owner, selected)
                updateComposerAvailability(); refreshHistory(); startPolling()
            }
        } catch (_: Exception) { main.post { if (service === owner && contextId == id && binding == expected && viewGeneration == generation) { sessionCheckPending = false; updateComposerAvailability(); unresolvedRunOp = "recovery-failed"; updateStatus("Sessieherstel mislukt. Probeer opnieuw via Alt+Spatie.") } } } }
    }

    /** `@name rest`: name matches a profile label or id (unique case-insensitive prefix). Returns true when send must stop here. */
    private fun applyProfileMention(owner: AccessibilityService): Boolean {
        val field = input ?: return false
        val match = Regex("^@(\\S+)\\s*(.*)$", RegexOption.DOT_MATCHES_ALL).find(field.text.toString().trim()) ?: return false
        val token = match.groupValues[1].lowercase(); val rest = match.groupValues[2].trim()
        val target = contextMentionTarget(sources, token)
            ?: run { updateStatus(UiStyle.label("No profile matches @$token.", "Geen profiel past bij @$token.")); return true }
        applyingDraft = true; field.setText(rest); field.setSelection(rest.length); applyingDraft = false
        if (source == target && (contextId.isNotEmpty() || captureOp.isNotEmpty())) return rest.isEmpty()
        if (contextId.isNotEmpty() || captureOp.isNotEmpty()) {
            if (sendingOp.isNotEmpty() || createInFlight || sendInFlight) { updateStatus(UiStyle.label("Wait for the current request before switching profile.", "Wacht op de huidige aanvraag voordat je van profiel wisselt.")); return true }
            startNewSession(owner); field.setText(rest); field.setSelection(rest.length)
        }
        source = target; sourcePicker?.setSelection(sources.indexOf(target)); updateComposerAvailability()
        updateStatus(UiStyle.label("Profile: ${target.label}", "Profiel: ${target.label}"))
        if (rest.isNotEmpty()) main.post { send() }
        return true
    }

    private fun send() {
        val owner = service ?: return
        if (applyProfileMention(owner)) return
        val selected = source ?: run { sourcesReady(); return }
        if (!selected.canSend || !supports(AgentCapability.SEND, selected) || sendInFlight || draftLoading) return
        if (sessionCheckPending) { updateStatus("Sessie wordt gecontroleerd."); return }
        if (unresolvedRunOp.isNotEmpty()) { updateStatus("Vorige aanvraag heeft een onzekere uitkomst. Controleer deze of begin een nieuwe sessie."); return }
        if (sendingOp.isNotEmpty()) { updateStatus(UiStyle.label("Checking the previous request…", "Vorige aanvraag wordt gecontroleerd…")); recoverSession(); return }
        val text = input?.text?.toString()?.trim().orEmpty(); if (text.isEmpty()) return
        if (screenshotToggle?.isChecked == true && (reviewedDataUrl == null || reviewedSha256 == null)) {
            updateStatus(if (capturePending) UiStyle.label("Capturing screenshot…", "Screenshot wordt gemaakt…") else UiStyle.label("Screenshot unavailable. Turn off Add screenshot or try again.", "Screenshot niet beschikbaar. Schakel Screenshot toevoegen uit of probeer opnieuw."))
            return
        }
        if (contextId.isEmpty()) { if (!sourcesReady()) return; pendingSendAfterCreate = true; beginSession(false); return }
        val prefs = owner.getSharedPreferences("context-agent-popup", 0); val op = UUID.randomUUID().toString(); sendingOp = op; sendingText = text; sendInFlight = true
        updateStatus(UiStyle.label("Sending…", "Verzenden…"))
        val omitScreenshot = screenshotToggle?.isChecked != true
        val image = if (screenshotToggle?.isChecked != false && reviewedDataUrl != null && reviewedSha256 != null) JSONObject().put("dataUrl", reviewedDataUrl).put("sha256", reviewedSha256).put("reviewed", true).put("sensitiveDataChecked", true).put("redacted", false).toString() else null
        sendingScreenshot = if (omitScreenshot) OMIT_SCREENSHOT else image
        val sentRevision = draftRevision; val draftTarget = pocketId
        val save = prefs.edit().putString("sendingOp", op).putString("sendingText", text).putLong("sendingDraftRevision", sentRevision)
        save.putString("sendingScreenshot", sendingScreenshot)
        save.apply()
        val expected = binding; val contextSession = contextId; val generation = viewGeneration; val transport = AgentTransport(owner)
        ioPool.execute { try {
            val body = JSONObject().put("opId", op).put("input", text); if (omitScreenshot) body.put("screenshot", JSONObject.NULL) else image?.let { body.put("screenshot", JSONObject(it)) }
            val result = extension(transport, selected).send(expected,contextSession,body)
            if (result.optString("status") == "accepted" && draftTarget.isNotEmpty() && sentRevision > 0)
                AgentStore(owner).use { it.retireSessionDraft(selected.scope(expected), draftTarget, sentRevision) }
            main.post { if (service !== owner || contextId != contextSession || binding != expected || viewGeneration != generation) return@post; sendInFlight = false; when (result.optString("status")) {
                "accepted" -> {
                    val clear = draftRevision == sentRevision && contextShouldClearDraft(input?.text?.toString().orEmpty(), text)
                    sendingOp = ""; sendingText = ""; sendingScreenshot = null
                    val edit = prefs.edit().remove("sendingOp").remove("sendingText").remove("sendingScreenshot").remove("sendingDraftRevision")
                    if (clear) { applyingDraft = true; input?.setText(""); applyingDraft = false; edit.remove("draft:$contextSession") }
                    edit.apply(); selectedRunId = ""; stopAgentStream(); updateStatus(""); refreshRun()
                }
                "rejected" -> { sendingOp = ""; sendingText = ""; sendingScreenshot = null; prefs.edit().remove("sendingOp").remove("sendingText").remove("sendingScreenshot").remove("sendingDraftRevision").apply(); updateStatus("Verzoek niet geaccepteerd.") }
                else -> { unresolvedRunOp = op; updateStatus(UiStyle.label("Outcome uncertain; checking the existing request.", "Uitkomst onzeker; de bestaande aanvraag wordt gecontroleerd.")); recoverSession() }
            }; refreshHistory() }
        } catch (_: Exception) { main.post { if (service === owner && contextId == contextSession && binding == expected && viewGeneration == generation) {
            sendInFlight = false; unresolvedRunOp = op; updateStatus(UiStyle.label("Outcome uncertain; checking the existing request.", "Uitkomst onzeker; de bestaande aanvraag wordt gecontroleerd.")); recoverSession()
        } } } }
    }

    private fun refreshHistory() {
        val owner = service ?: return; val id = pocketId.ifEmpty { return }; val expected = binding; val offset = historyOffset; val generation = viewGeneration; val transport = AgentTransport(owner)
        val selected = source ?: return
        if (!supports(AgentCapability.HISTORY, selected)) return
        ioPool.execute { try {
            val response = read(transport, expected, selected, AgentQuery.History(id,offset))
            require(response.optString("sessionId", id) == id)
            val page = response.optJSONObject("page") ?: return@execute; val data = page.optJSONArray("data") ?: return@execute
            val rows = mutableListOf<Pair<String,String>>()
            for (i in 0 until data.length()) { val m = data.optJSONObject(i) ?: continue; val role = m.optString("role"); if (role !in listOf("user", "assistant")) continue; val body = if (role == "assistant") agentVisibleAssistantText(m) else contextTranscriptText(role, m.opt("content")); if (body.isNotBlank()) rows += role to body }
            val more = contextHistoryHasMore(page, data.length())
            main.post { if (service !== owner || pocketId != id || binding != expected || historyOffset != offset || viewGeneration != generation) return@post
                historyMore = more; olderButton?.isEnabled = more; newerButton?.isEnabled = offset > 0; historyRows = rows; renderRows(rows)
            }
        } catch (_: Exception) { main.post { if (service === owner && pocketId == id && historyOffset == offset && viewGeneration == generation) updateStatus(UiStyle.label("History unavailable; try again.", "Geschiedenis niet beschikbaar; probeer opnieuw.")) } } }
    }

    private fun renderRows(history: List<Pair<String,String>>) { val target = log ?: return; val owner = target.context; val partial = partialResponse.takeIf { historyOffset == 0 && it.isNotBlank() && history.lastOrNull()?.let { row -> row.first == "assistant" && row.second == it } != true }; val rows = if (partial == null) history else history + ("assistant" to partial); if (renderedRows == rows) return; renderedRows = rows.toList(); val viewport = scroll; val oldY = viewport?.scrollY ?: 0; val follow = viewport == null || target.height - (oldY + viewport.height) <= (24 * owner.resources.displayMetrics.density).toInt(); val density = owner.resources.displayMetrics.density; val dp = { n: Int -> (n * density + .5f).toInt() }; target.removeAllViews(); rows.forEach { (role, body) -> target.addView(AgentRichText.bubble(owner, body, role == "user", compact = true), LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(1), 0, dp(1)) }) }; scroll?.post { if (follow) scroll?.fullScroll(View.FOCUS_DOWN) else scroll?.scrollTo(0, oldY) } }
    private fun startPolling() { polling?.let(main::removeCallbacks); refreshProposals(); refreshRun(); val task = object : Runnable { override fun run() { if (!visible()) return; refreshHistory(); refreshProposals(); refreshRun(); main.postDelayed(this, 5000) } }; polling = task; main.postDelayed(task, 5000) }

    private fun chooseRun(offset: Int) {
        val owner = service ?: return; val session = pocketId.ifEmpty { return }; val expected = binding; val generation = viewGeneration
        val selected = source ?: return
        if (!supportsRuns(selected)) return
        ioPool.execute { try {
            val page = read(AgentTransport(owner), expected, selected, AgentQuery.Runs(session,offset))
            require(page.optString("sessionId") == session)
            val runs = page.optJSONArray("runs") ?: JSONArray(); val next = (page.opt("nextOffset") as? Number)?.toInt()
            main.post { if (service !== owner || pocketId != session || binding != expected || viewGeneration != generation) return@post
                val slot = confirmSlot ?: return@post; slot.removeAllViews(); slot.visibility = View.VISIBLE
                val list = LinearLayout(owner).apply { orientation = LinearLayout.VERTICAL }
                if (offset == 0) list.addView(Button(owner).apply { text = UiStyle.label("Follow latest run", "Nieuwste uitvoering volgen"); isAllCaps = false; setOnClickListener { selectRun("") } })
                for (i in 0 until runs.length()) { val run = runs.optJSONObject(i) ?: continue; val id = run.optString("id"); if (id.isBlank()) continue
                    list.addView(Button(owner).apply { text = agentStateLabel(run.optString("status")) + " · " + id; isAllCaps = false; setOnClickListener { selectRun(id) } })
                }
                slot.addView(ScrollView(owner).apply { addView(list) }, LinearLayout.LayoutParams(-1, (160 * owner.resources.displayMetrics.density).toInt()))
                val bar = LinearLayout(owner)
                if (offset > 0) bar.addView(Button(owner).apply { text = UiStyle.label("Previous", "Vorige"); setOnClickListener { chooseRun((offset - 50).coerceAtLeast(0)) } })
                if (next != null) bar.addView(Button(owner).apply { text = UiStyle.label("Next", "Volgende"); setOnClickListener { chooseRun(next) } })
                bar.addView(Button(owner).apply { text = UiStyle.label("Close", "Sluiten"); setOnClickListener { slot.removeAllViews(); slot.visibility = View.GONE } }); slot.addView(bar); applyPopupTheme(slot)
            }
        } catch (_: Exception) { main.post { if (service === owner && pocketId == session && binding == expected && viewGeneration == generation) updateStatus(UiStyle.label("Runs unavailable.", "Uitvoeringen niet beschikbaar.")) } } }
    }

    private fun selectRun(id: String) {
        selectedRunId = id; stopAgentStream(); activeRun = ""; partialResponse = ""; renderRows(historyRows)
        confirmSlot?.removeAllViews(); confirmSlot?.visibility = View.GONE; stopButton?.isEnabled = false
        refreshRun()
    }

    private fun chooseReceipt(offset: Int) {
        if (!supports(AgentCapability.RECEIPTS)) return
        val owner = service ?: return; val selected = source ?: return; val session = pocketId.ifEmpty { return }; val expected = binding; val generation = viewGeneration
        ioPool.execute { try {
            val store = AgentStore(owner); val actions = try { store.actions(selected.scope(expected), offset = offset, limit = 51) } finally { store.close() }
            main.post { if (service !== owner || pocketId != session || binding != expected || viewGeneration != generation || source?.scope(expected) != selected.scope(expected)) return@post
                val slot = confirmSlot ?: return@post; slot.removeAllViews(); slot.visibility = View.VISIBLE
                val list = LinearLayout(owner).apply { orientation = LinearLayout.VERTICAL }
                if (actions.isEmpty()) list.addView(TextView(owner).apply { text = UiStyle.label("No action receipts", "Geen actiebewijzen"); setTextColor(UiStyle.current().ink) })
                actions.take(50).forEach { action -> list.addView(Button(owner).apply { text = agentStateLabel(action.kind) + " · " + agentStateLabel(action.status) + " · " + action.opId; isAllCaps = false; setOnClickListener { showReceipt(action, selected, expected, session, generation) } }) }
                slot.addView(ScrollView(owner).apply { addView(list) }, LinearLayout.LayoutParams(-1, (160 * owner.resources.displayMetrics.density).toInt()))
                val bar = LinearLayout(owner)
                if (offset > 0) bar.addView(Button(owner).apply { text = UiStyle.label("Previous", "Vorige"); setOnClickListener { chooseReceipt((offset - 50).coerceAtLeast(0)) } })
                if (actions.size > 50) bar.addView(Button(owner).apply { text = UiStyle.label("Next", "Volgende"); setOnClickListener { chooseReceipt(offset + 50) } })
                bar.addView(Button(owner).apply { text = UiStyle.label("Close", "Sluiten"); setOnClickListener { slot.removeAllViews(); slot.visibility = View.GONE } }); slot.addView(bar); applyPopupTheme(slot)
            }
        } catch (_: Exception) { main.post { if (service === owner && pocketId == session && viewGeneration == generation) updateStatus(UiStyle.label("Receipts unavailable.", "Actiebewijzen niet beschikbaar.")) } } }
    }

    private fun showReceipt(action: AgentAction, selected: AgentSource, expected: String, session: String, generation: Long) {
        val owner = service ?: return; val slot = confirmSlot ?: return
        if (pocketId != session || binding != expected || viewGeneration != generation) return
        slot.removeAllViews(); slot.visibility = View.VISIBLE
        val text = TextView(owner).apply { this.text = (action.receipt ?: action.body).toString(2); textSize = 13f; setTextColor(UiStyle.current().ink); setTextIsSelectable(true) }
        slot.addView(ScrollView(owner).apply { addView(text) }, LinearLayout.LayoutParams(-1, (160 * owner.resources.displayMetrics.density).toInt()))
        val bar = LinearLayout(owner)
        if (action.status == "uncertain") bar.addView(Button(owner).apply { this.text = UiStyle.label("Check receipt", "Bewijs controleren"); isAllCaps = false; setOnClickListener {
            isEnabled = false
            ioPool.execute {
                val result = try { val store = AgentStore(owner); try { AgentActions(store, AgentTransport(owner), providers).reconcile(expected, selected, action.opId) } finally { store.close() } } catch (_: Exception) { null }
                main.post { if (service === owner && pocketId == session && binding == expected && viewGeneration == generation && source?.scope(expected) == selected.scope(expected)) {
                    if (result == null || result.action.status == "uncertain") { updateStatus(UiStyle.label("Receipt still uncertain.", "Bewijs nog onzeker.")); isEnabled = true }
                    else { showReceipt(result.action, selected, expected, session, generation); refreshRun() }
                } }
            }
        } })
        bar.addView(Button(owner).apply { this.text = UiStyle.label("Back", "Terug"); setOnClickListener { chooseReceipt(0) } })
        bar.addView(Button(owner).apply { this.text = UiStyle.label("Close", "Sluiten"); setOnClickListener { slot.removeAllViews(); slot.visibility = View.GONE } }); slot.addView(bar); applyPopupTheme(slot)
    }

    private fun supportsRuns(selected: AgentSource) = listOf(AgentCapability.EVENTS, AgentCapability.CANCEL, AgentCapability.APPROVALS, AgentCapability.QUESTIONS).any { supports(it, selected) }

    private fun refreshRun() {
        val owner = service ?: return; val id = pocketId.ifEmpty { return }; val expected = binding; val previousPartial = partialResponse; val previousRun = activeRun; val generation = viewGeneration; val selectedRun = selectedRunId
        val selected = source ?: return
        if (!supportsRuns(selected) || !runRefreshGate.request()) return
        ioPool.execute { try {
            val session = read(AgentTransport(owner), expected, selected, AgentQuery.Session(id))
            require(session.optString("id") == id)
            require(session.optString("sourceId", selected.id) == selected.id)
            val run = session.optJSONArray("runs")?.optJSONObject(0)
            val state = run?.optString("status").orEmpty()
            val runId = selectedRun.ifEmpty { run?.optString("id").orEmpty() }
            val fresh = if (runId.isNotEmpty()) read(AgentTransport(owner), expected, selected, AgentQuery.Run(runId)).also { require(it.optString("id") == runId && it.optString("sessionId") == id) } else null
            val running = fresh?.optString("status").orEmpty().ifBlank { state } in listOf("queued", "started", "running")
            val now = System.currentTimeMillis()
            var details = ""
            var streamCursor: Long? = null
            var partial = if (fresh?.optString("status") in listOf("queued", "started", "running") && runId == previousRun) previousPartial else ""
            val activity = if (fresh != null && supports(AgentCapability.EVENTS, selected)) try {
                val snapshot = readAgentEventSnapshot(fresh) { after -> read(AgentTransport(owner), expected, selected, AgentQuery.Events(runId, after)) }
                if (!snapshot.incomplete) streamCursor = snapshot.cursor
                val events = snapshot.events
                val projected = JSONObject(fresh.toString())
                if (snapshot.incomplete) projected.put("clientGap", true)
                details = agentActivityDetails(emptyList(), projected, events)
                partial = agentPartialResponse(projected, events)
                agentActivitySummary(emptyList(), projected, events)
            } catch (_: Exception) { UiStyle.label("Activity unavailable", "Activiteit niet beschikbaar") } else ""
            val controls = fresh?.let { AgentControl.current(it, now, now) }.orEmpty().filter { supports(controlCapability(it), selected) }
            val scope = selected.scope(expected)
            val agentStore = AgentStore(owner)
            var claimedControls = emptySet<String>()
            val unresolved = try {
                val actions = AgentActions(agentStore, AgentTransport(owner), providers)
                val pending = if (runId.isEmpty()) emptyList() else agentStore.actions(scope, runId).filter { it.kind == "stop" && it.status == "uncertain" }
                if (supports(AgentCapability.RECEIPTS, selected) && supports(AgentCapability.CANCEL, selected)) pending.forEach { actions.reconcile(expected, selected, it.opId) }
                if (runId.isNotEmpty() && supports(AgentCapability.RECEIPTS, selected)) agentStore.actions(scope, runId).filter { it.status == "uncertain" && (it.kind == "approval" && supports(AgentCapability.APPROVALS, selected) || it.kind == "clarify" && supports(AgentCapability.QUESTIONS, selected)) }.forEach { actions.reconcile(expected, selected, it.opId) }
                claimedControls = controls.filter { agentStore.claimed(scope, it.identity) }.map { it.identity }.toSet()
                runId.isNotEmpty() && agentStore.unresolved(scope, "stop", runId)
            } finally { agentStore.close() }
            main.post { if (service === owner && pocketId == id && binding == expected && viewGeneration == generation && selectedRunId == selectedRun) {
                activeRun = if (running) runId else ""
                if (running && streamCursor != null) startAgentStream(owner, expected, id, runId, streamCursor!!) else stopAgentStream()
                if (partialResponse != partial) { partialResponse = partial; renderRows(historyRows) }
                renderActivity(activity,details)
                renderAgentControls(controls, claimedControls, selected, expected, id)
                val currentState = fresh?.optString("status").orEmpty().ifBlank { state }
                val activityGap = fresh?.optBoolean("gap") == true || fresh?.optBoolean("payloadRetired") == true
                runStatus?.text = listOfNotNull(if (controls.any { it.identity !in claimedControls }) UiStyle.label("Agent needs your attention", "Agent vraagt je aandacht") else currentState.takeIf { it.isNotBlank() }?.let { agentStateLabel(it) }, if (activityGap) UiStyle.label("Activity incomplete", "Activiteit onvolledig") else null).joinToString(" · ")
                stopButton?.isEnabled = running && runId.isNotEmpty() && !stopPending && !unresolved && selected.canSend && supports(AgentCapability.CANCEL, selected)
                if (unresolved) updateStatus(UiStyle.label("Stop outcome uncertain; checking the receipt.", "Uitkomst van stoppen onzeker; ontvangst wordt gecontroleerd."))
                else if (stopUncertain) updateStatus("")
                stopUncertain = unresolved
            } }
        } catch (_: Exception) { main.post { if (service === owner && pocketId == id && viewGeneration == generation && selectedRunId == selectedRun) { activeRun = ""; stopButton?.isEnabled = false } } }
        finally { main.post { if (runRefreshGate.finish() && visible()) refreshRun() } } }
    }

    internal fun renderActivity(summary:String,details:String){
        activitySummary=summary
        activityStatus?.apply{text=summary+if(activityExpanded)" ▾"else " ▸";contentDescription=summary+" · "+if(activityExpanded)UiStyle.label("Collapse activity","Activiteit inklappen")else UiStyle.label("Expand activity","Activiteit uitklappen");visibility=if(summary.isBlank())View.GONE else View.VISIBLE}
        activityDetails?.text=details.take(24000)
        (activityDetails?.parent as? View)?.visibility=if(activityExpanded&&summary.isNotBlank()&&details.isNotBlank())View.VISIBLE else View.GONE
    }

    private fun stopAgentStream() {
        streamCancel?.cancel(); streamCancel = null; streamRun = ""
        main.removeCallbacks(streamRefresh); streamRefreshScheduled = false
    }

    /** Stream frames wake the existing validated snapshot path; they never acknowledge or write actions. */
    private fun startAgentStream(owner: AccessibilityService, expected: String, session: String, run: String, cursor: Long) {
        val selected = source ?: return
        if (!supports(AgentCapability.STREAM, selected)) return
        if (streamRun == run && streamCancel?.cancelled == false) return
        stopAgentStream(); val cancellation = AgentCancellation(); streamCancel = cancellation; streamRun = run
        streamPool.execute {
            try { providers.require(selected).stream(AgentTransport(owner), expected, selected, run, cursor, cancellation, null) { frame ->
                if (frame.type == "agent.event" || frame.type == "resync") main.post {
                    if (service === owner && pocketId == session && binding == expected && streamCancel === cancellation && !streamRefreshScheduled) {
                        streamRefreshScheduled = true; main.postDelayed(streamRefresh, 300)
                    }
                }
                if (frame.type == "resync") cancellation.cancel()
            } } catch (_: Exception) { /* The next foreground poll retries from a fresh snapshot. */ }
            finally { main.post { if (streamCancel === cancellation) { streamCancel = null; streamRun = "" } } }
        }
    }

    private fun renderAgentControls(controls: List<AgentControl>, claimed: Set<String>, selected: AgentSource, expected: String, session: String) {
        val owner = service ?: return; val slot = agentControls ?: return
        val keys = controls.map { it.identity + if (it.identity in claimed) ":claimed" else ":available" }; if (controlKeys == keys) return
        controlKeys = keys; slot.removeAllViews(); (slot.parent as? View)?.visibility = if (controls.isEmpty()) View.GONE else View.VISIBLE
        controls.forEach { control ->
            val draftKey = "control-draft:" + MessageDigest.getInstance("SHA-256").digest((selected.scope(expected) + control.identity).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
            val drafts = owner.getSharedPreferences("context-agent-popup", 0)
            lateinit var card: AgentQuestionCard
            card = AgentQuestionCard(owner, control, drafts.getString(draftKey, "").orEmpty(), { drafts.edit().putString(draftKey, it).apply() }, { answer, choice ->
                card.setClaimed(true, UiStyle.label("Sending…", "Versturen…"))
                submitAgentControl(control, selected, expected, session, answer, choice, draftKey)
            }, compact = true)
            if (control.identity in claimed) card.setClaimed(true, UiStyle.label("Answer sent; waiting for the agent.", "Antwoord verstuurd; wacht op de agent."))
            slot.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (3 * owner.resources.displayMetrics.density).toInt() })
        }
        applyPopupTheme(slot)
        // Questions take focus so 1–9 work at once, unless the user is typing a message.
        if (input?.text.isNullOrEmpty()) (slot.getChildAt(0) as? AgentQuestionCard)?.focusFirst()
    }

    private fun controlCapability(control: AgentControl) = if (control.kind == "approval") AgentCapability.APPROVALS else AgentCapability.QUESTIONS

    private fun submitAgentControl(control: AgentControl, selected: AgentSource, expected: String, session: String, answer: String, choice: String, draftKey: String) {
        val owner = service ?: return; val generation = viewGeneration
        if (!supports(controlCapability(control), selected) || !selected.canSend) return
        ioPool.execute {
            val result = try {
                val transport = AgentTransport(owner); val store = AgentStore(owner)
                try {
                    val run = read(transport, expected, selected, AgentQuery.Run(control.runId))
                    require(run.optString("id") == control.runId && run.optString("sessionId", session) == session)
                    store.putRun(selected.scope(expected), session, run)
                    AgentActions(store, transport, providers).answer(expected, selected, control, answer, choice)
                } finally { store.close() }
            } catch (_: Exception) { null }
            main.post { if (service === owner && pocketId == session && binding == expected && viewGeneration == generation) {
                updateStatus(if (result?.action?.status == "accepted") "" else UiStyle.label("Response not confirmed; review its status before retrying.", "Antwoord niet bevestigd; controleer de status voordat je opnieuw probeert."))
                if (result?.action?.status == "accepted") {
                    val drafts = owner.getSharedPreferences("context-agent-popup", 0)
                    if (drafts.getString(draftKey, "") == answer) drafts.edit().remove(draftKey).apply()
                }
                // Rebuild from the durable claim state: a failure before dispatch remains
                // retryable; an uncertain or accepted action stays claimed.
                controlKeys = emptyList(); refreshRun()
            } }
        }
    }

    private fun stopRun() {
        val owner = service ?: return; val selected = source ?: return; val run = activeRun.ifEmpty { return }; val expected = binding; val id = pocketId; val generation = viewGeneration
        if (stopPending || !selected.enabled || !selected.canSend || !supports(AgentCapability.CANCEL, selected)) return
        stopPending = true; stopButton?.isEnabled = false
        ioPool.execute {
            val result = try {
                val transport = AgentTransport(owner); val agentStore = AgentStore(owner)
                try { AgentActions(agentStore, transport, providers).dispatch(expected, selected, "stop", run, JSONObject().put("opId", UUID.randomUUID().toString()).put("kind", "stop")) } finally { agentStore.close() }
            } catch (_: Exception) { null }
            main.post { if (service === owner && pocketId == id && binding == expected && viewGeneration == generation) {
                stopPending = false
                when (result?.action?.status) {
                    "accepted" -> updateStatus("")
                    "rejected" -> updateStatus(UiStyle.label("Stop was rejected.", "Stoppen is geweigerd."))
                    else -> updateStatus(UiStyle.label("Stop outcome uncertain; check the run before trying again.", "Uitkomst van stoppen onzeker; controleer de sessie voordat je opnieuw probeert."))
                }
                refreshRun()
            } }
        }
    }

    private fun refreshProposals() {
        val owner = service ?: return; val id = contextId.ifEmpty { return }; val selected = source ?: return; val expected = binding; val transport = AgentTransport(owner);val generation=viewGeneration
        if (!supports(AgentCapability.CONTEXT_PROPOSALS, selected)) return
        ioPool.execute { try {
            val page = extension(transport, selected).proposals(expected,id)
            val array = page.optJSONArray("proposals") ?: JSONArray(); val rows = (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let { JSONObject(it.toString()) } }
            main.post { if (service !== owner || contextId != id || viewGeneration!=generation) return@post; proposals = rows; renderProposals(); recoverDocumentResults(owner,rows) }
        } catch (_: Exception) { }
        }
    }

    private fun renderProposals() {
        val slot = proposalSlot ?: return; val owner = slot.context; slot.removeAllViews()
        val pending = proposals.filter { it.optString("status") in listOf("prepared", "awaiting_device") }
        proposals.filter { it.optString("status") !in listOf("prepared", "awaiting_device", "cancelled") }.takeLast(3).forEach { p ->
            slot.addView(TextView(owner).apply { text = "Voorstel ${p.optString("status")}: ${p.optJSONObject("receipt")?.optString("status") ?: ""}"; textSize = 12f; setTextColor(UiStyle.current().muted) })
        }
        pending.takeLast(3).forEach { p ->
            val preview = p.optJSONObject("preview") ?: JSONObject()
            val card = LinearLayout(owner).apply { orientation = LinearLayout.VERTICAL; tag = "popup-paper"; setPadding(8, 6, 8, 6); background = GradientDrawable().apply { setColor(UiStyle.current().paper); setStroke(1, UiStyle.current().ink) } }
            val details = ScrollView(owner).apply { addView(TextView(owner).apply { tag="context-proposal-preview";text = contextProposalPreview(preview); setTextColor(UiStyle.current().ink); textSize = 13f;setTextIsSelectable(true) }) }
            val height = (100 * owner.resources.displayMetrics.density + .5f).toInt()
            card.addView(details, LinearLayout.LayoutParams(-1, height))
            val actions = LinearLayout(owner).apply { gravity = Gravity.END }
            if (p.optString("status") == "prepared") actions.addView(Button(owner).apply { tag="context-proposal-cancel";text = UiStyle.label("Cancel","Annuleren");tooltipText="Esc"; setOnClickListener { cancelProposal(p) } })
            actions.addView(Button(owner).apply { tag="context-proposal-confirm";text = UiStyle.label("Confirm","Bevestigen");tooltipText="Ctrl+Enter"; setOnClickListener { confirmProposal(p) } })
            card.addView(actions); slot.addView(card)
        }
        applyPopupTheme(slot)
        slot.visibility=if(slot.childCount>0)View.VISIBLE else View.GONE
    }

    private fun proposalKey(kind:String, id:String, selected:AgentSource, expected:String=binding):String =
        if (selected.providerId=="hermes") "$kind:$id" else "$kind:${selected.scope(expected)}:$id"

    private fun cancelProposal(p: JSONObject) {
        val owner = service ?: return; val selected = source ?: return; val id = p.optString("id"); if (id.isEmpty() || !supports(AgentCapability.CONTEXT_PROPOSALS, selected)) return
        val transport = AgentTransport(owner); val expected = binding;val generation=viewGeneration
        ioPool.execute { try { extension(transport, selected).cancelProposal(expected,id); main.post { if (service === owner && viewGeneration==generation) { updateStatus("Voorstel geannuleerd."); refreshProposals() } } } catch (_: Exception) { main.post { if(service===owner&&viewGeneration==generation)updateStatus("Annuleren kon niet worden bevestigd; controleer de voorstelstatus.") } } }
    }

    private fun confirmProposal(p: JSONObject) {
        val owner = service ?: return; val selected = source ?: return; val id = p.optString("id"); val state=p.optString("status")
        if (id.isEmpty() || !supports(AgentCapability.CONTEXT_PROPOSALS, selected) || state !in listOf("prepared", "awaiting_device")) return
        val preview=p.optJSONObject("preview") ?: return
        val document=preview.optString("operation") in listOf("word.replace", "sheet.update")
        val prefs = owner.getSharedPreferences("context-agent-popup", 0); val key = proposalKey("confirmOp", id, selected)
        if(document && prefs.getString(proposalKey("documentApply", id, selected),null)==null){
            val editor=GlobalAltAccessibilityService.documentEditorProvider?.invoke()
            val problem=editor?.validateAgentEdit(preview) ?: if(editor==null) "Open het oorspronkelijke document om dit voorstel te bevestigen." else null
            if(problem!=null){updateStatus(problem);return}
        }
        val op = prefs.getString(key, null) ?: if(state=="awaiting_device") p.optString("confirmOp").takeIf{it.isNotEmpty()} else null
        val operation=op ?: UUID.randomUUID().toString().also { prefs.edit().putString(key, it).commit() }
        if(document && state=="awaiting_device"){applyDocumentProposal(owner,p,operation);return}
        val body = JSONObject().put("opId", operation).put("proposalRevision", p.optInt("revision")).put("argumentHash", p.optString("argumentHash")).put("contextDigest", p.optString("contextDigest"))
        val transport = AgentTransport(owner); val expected = binding; val generation=viewGeneration
        updateStatus("Voorstel wordt uitgevoerd…")
        ioPool.execute { try { val result = extension(transport, selected).confirmProposal(expected,id,body); main.post { if (service === owner && viewGeneration==generation) {
            if(document && result.optString("status")=="awaiting_device")applyDocumentProposal(owner,result,operation)
            else {if (result.optString("status") in listOf("accepted", "rejected")) prefs.edit().remove(key).apply(); updateStatus(if (result.optString("status") == "accepted") "Voorstel geaccepteerd." else "Voorstelstatus bijgewerkt."); refreshProposals()}
        } } } catch (_: Exception) { main.post { if(service===owner&&viewGeneration==generation){updateStatus("Uitkomst onzeker. Dezelfde bevestiging blijft bewaard; controleer voorstelstatus."); refreshProposals()} } } }
    }

    private fun applyDocumentProposal(owner:AccessibilityService,p:JSONObject,op:String){
        val selected=source?:return;val expected=binding;val id=p.optString("id");val preview=p.optJSONObject("preview")?:return;val prefs=owner.getSharedPreferences("context-agent-popup",0);val stateKey=proposalKey("documentApply", id, selected, expected)
        when(prefs.getString(stateKey,null)){
            "accepted"->{sendDocumentResult(owner,id,op,"accepted","applied");return}
            "rejected"->{sendDocumentResult(owner,id,op,"rejected","stale_document");return}
            "save_failed"->{sendDocumentResult(owner,id,op,"uncertain","save_failed");return}
            "claimed"->{sendDocumentResult(owner,id,op,"uncertain","local_outcome_unknown");return}
        }
        val editor=GlobalAltAccessibilityService.documentEditorProvider?.invoke();val problem=editor?.validateAgentEdit(preview) ?: if(editor==null) "Het oorspronkelijke document is niet meer actief." else null
        if(problem!=null){prefs.edit().putString(stateKey,"rejected").commit();updateStatus(problem);sendDocumentResult(owner,id,op,"rejected","stale_document");return}
        if(!prefs.edit().putString(stateKey,"claimed").commit()){updateStatus("Voorstel kan niet veilig worden vastgelegd.");return}
        documentAppliesInFlight.add(id)
        try{editor!!.applyAgentEdit(preview){ok,message->
            documentAppliesInFlight.remove(id)
            val recorded=prefs.edit().putString(stateKey,if(ok)"accepted" else "save_failed").commit();updateStatus(message)
            if(recorded)sendDocumentResult(owner,id,op,if(ok)"accepted" else "uncertain",if(ok)"applied" else "save_failed",selected,expected)
            else sendDocumentResult(owner,id,op,"uncertain","local_outcome_unknown",selected,expected)
        }}catch(_:Exception){documentAppliesInFlight.remove(id);updateStatus("Uitkomst onzeker; controleer het document.");sendDocumentResult(owner,id,op,"uncertain","local_outcome_unknown")}
    }

    private fun recoverDocumentResults(owner:AccessibilityService,rows:List<JSONObject>){
        val selected=source?:return
        val prefs=owner.getSharedPreferences("context-agent-popup",0)
        rows.filter{it.optString("status")=="awaiting_device"}.forEach{p->
            val id=p.optString("id");val op=p.optString("confirmOp");if(id.isEmpty()||op.isEmpty()||id in documentAppliesInFlight)return@forEach
            when(prefs.getString(proposalKey("documentApply", id, selected),null)){
                "accepted"->sendDocumentResult(owner,id,op,"accepted","applied")
                "rejected"->sendDocumentResult(owner,id,op,"rejected","stale_document")
                "save_failed"->sendDocumentResult(owner,id,op,"uncertain","save_failed")
                "claimed"->sendDocumentResult(owner,id,op,"uncertain","local_outcome_unknown")
            }
        }
    }
    private fun sendDocumentResult(owner:AccessibilityService,id:String,op:String,state:String,code:String, selected:AgentSource? = source, expected:String = binding){
        if(selected==null||!documentResultsInFlight.add(id))return
        val transport=AgentTransport(owner);val prefs=owner.getSharedPreferences("context-agent-popup",0)
        ioPool.execute{try{
            extension(transport, selected).proposalResult(expected,id,JSONObject().put("opId",op).put("status",state).put("code",code))
            prefs.edit().remove(proposalKey("confirmOp", id, selected, expected)).apply()
            main.post{documentResultsInFlight.remove(id);if(service===owner){updateStatus(if(state=="accepted")"Document bijgewerkt." else "Controleer de documentstatus.");refreshProposals()}}
        }catch(_:Exception){main.post{documentResultsInFlight.remove(id);if(service===owner){updateStatus("Documentstatus kon niet worden bevestigd; controleer het voorstel.")}}}}
    }
    private fun updateStatus(message: String) { val target=status;val generation=viewGeneration;main.post { if(status===target&&viewGeneration==generation)target?.apply { text = message; visibility = if (message.isEmpty()) View.GONE else View.VISIBLE } } }
    private const val OMIT_SCREENSHOT = "__omit_screenshot__"
}
