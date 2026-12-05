package nl.tader.suite

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.KeyEvent
import android.view.MotionEvent
import android.content.Context
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ImageView
import android.content.ComponentName
import nl.tader.toolkit.DockItem
import nl.tader.toolkit.DockStore
import nl.tader.toolkit.EpocAppIcon
import nl.tader.toolkit.MenuKeys
import nl.tader.toolkit.UiStyle
import android.view.accessibility.AccessibilityEvent

/** A tap must activate even when touch mode first moves focus to the tile. */
internal class GlobalDrawerTile(context:Context):LinearLayout(context) {
    private var touching=false
    override fun onTouchEvent(event:MotionEvent):Boolean {
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if(!isEnabled)return false;touching=true;isPressed=true;return true }
            MotionEvent.ACTION_MOVE -> { isPressed=touching && event.x>=0 && event.y>=0 && event.x<width && event.y<height;return true }
            MotionEvent.ACTION_CANCEL -> { touching=false;isPressed=false;return true }
            MotionEvent.ACTION_UP -> { val click=touching && isPressed;touching=false;isPressed=false;if(click)performClick();return true }
        }
        return touching
    }
}

/** Filters only keyboard events; no window or screen content is requested. */
class GlobalAltAccessibilityService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val gesture = GlobalAltGesture()
    private val altSpace = GlobalAltSpaceGesture()
    private var pendingSingle: Runnable? = null
    private var drawer: FrameLayout? = null
    private var drawerItems = emptyList<DockItem>()
    private var drawerSelection = 0
    private var drawerTiles = emptyList<View>()
    private var drawerScroll: HorizontalScrollView? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
        contextPopupToggle = { ContextAgentPopup.toggle(it) }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val (consume, toggleContext) = altSpace.onKeyEvent(event)
        if (consume) {
            pendingSingle?.let(main::removeCallbacks)
            pendingSingle = null
            gesture.reset()
            hideDrawer()
            if (toggleContext) toggleContextPopup()
            return true
        }
        if (ContextAgentPopup.onKey(event)) return true
        if (!pocketOfficeForeground && drawer != null && handleDrawerKey(event)) return true
        if (pocketOfficeForeground) {
            gesture.reset()
            return false
        }

        // A non-Alt key breaks a pending pair. Commit its first tap before forwarding the key.
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode != KeyEvent.KEYCODE_ALT_LEFT) {
            flushSingle()
        }

        val action = gesture.onKeyEvent(event) ?: return false
        if (action) {
            pendingSingle?.let(main::removeCallbacks)
            pendingSingle = null
            hideDrawer()
            launchPocketOffice(doubleTap = true)
        } else {
            pendingSingle?.let(main::removeCallbacks)
            val single = Runnable {
                pendingSingle = null
                if (!pocketOfficeForeground) showDrawer()
            }
            pendingSingle = single
            main.postDelayed(single, DOUBLE_TAP_MS)
        }
        // Keep Alt+key combinations available to the focused app. A clean Alt tap is observed
        // here and also reaches the focused app, matching Android's normal key dispatch.
        return false
    }

    /** Implemented by the context-agent overlay; never starts MainActivity over another app. */
    private fun toggleContextPopup() {
        if (pocketOfficeForeground) ContextAgentPopup.toggle(this, contextCaptureProvider?.invoke())
        else contextPopupToggle?.invoke(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit

    override fun onInterrupt() {
        hideDrawer()
        ContextAgentPopup.hide()
        gesture.reset()
        pendingSingle?.let(main::removeCallbacks)
        pendingSingle = null
    }

    override fun onDestroy() {
        onInterrupt()
        if (contextPopupToggle != null) contextPopupToggle = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun flushSingle() {
        val pending = pendingSingle ?: return
        main.removeCallbacks(pending)
        pendingSingle = null
        if (!pocketOfficeForeground) showDrawer()
    }

    private fun launchPocketOffice(doubleTap: Boolean) {
        val intent = Intent(this, MainActivity::class.java)
            .setAction(ACTION_GLOBAL_ALT)
            .putExtra(EXTRA_DOUBLE_TAP, doubleTap)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(intent)
    }

    /** Draw the app bar in the accessibility layer so the current app stays in front. */
    private fun showDrawer() {
        if (drawer != null) { hideDrawer(); return }
        val density = resources.displayMetrics.density
        fun dp(n: Int) = (n * density + .5f).toInt()
        val panel = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(UiStyle.current().paper); setStroke(dp(1), UiStyle.current().ink)
            }
            elevation = dp(5).toFloat()
        }
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            isFocusable = false
        }
        drawerScroll = scroll
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), 0)
        }
        val rail = object : View(this) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = UiStyle.current().paper; textSize = 11 * resources.displayMetrics.scaledDensity
                textAlign = Paint.Align.CENTER
            }
            override fun onDraw(canvas: android.graphics.Canvas) {
                super.onDraw(canvas); canvas.drawColor(UiStyle.current().ink)
                canvas.save(); canvas.rotate(-90f, width / 2f, height / 2f)
                canvas.drawText("Apps", width / 2f, height / 2f + paint.textSize * .35f, paint)
                canvas.restore()
            }
        }
        panel.addView(rail, LinearLayout.LayoutParams(dp(20), -1))
        panel.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        scroll.addView(row, FrameLayout.LayoutParams(-2, -1))
        drawerItems = DockStore(this, SuiteDock.appNames).items(SuiteDock.appNames)
        val tiles = mutableListOf<View>()
        drawerItems.forEachIndexed { index, item ->
            val tile = GlobalDrawerTile(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(3), dp(4), dp(3), dp(2))
                isFocusable = true; isFocusableInTouchMode = true
                contentDescription = item.label
                val iconName = if (item.kind in listOf("document", "ssh", "bookmark")) item.app
                    else if (item.kind == "app") item.target else "Android"
                if (item.kind == "launch") {
                    try {
                        val component = ComponentName.unflattenFromString(item.target)
                        if (component != null) addView(ImageView(this@GlobalAltAccessibilityService).apply {
                            setImageDrawable(packageManager.getActivityIcon(component)); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        }, LinearLayout.LayoutParams(dp(44), dp(44)))
                    } catch (_: Exception) { addView(EpocAppIcon(this@GlobalAltAccessibilityService, iconName), LinearLayout.LayoutParams(dp(44), dp(44))) }
                } else addView(EpocAppIcon(this@GlobalAltAccessibilityService, iconName), LinearLayout.LayoutParams(dp(44), dp(44)))
                addView(TextView(this@GlobalAltAccessibilityService).apply {
                    text = item.label; textSize = 12f; gravity = Gravity.CENTER; maxLines = 1
                    setTextColor(UiStyle.current().ink); includeFontPadding = false
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(-1, dp(18)))
                setOnFocusChangeListener { _, focused ->
                    if (focused) drawerSelection = index
                    val t = UiStyle.current()
                    background = if (focused) GradientDrawable().apply {
                        setColor(t.selection); setStroke(dp(1), t.ink)
                        cornerRadius = dp(3).toFloat()
                    } else null
                }
                setOnClickListener { hideDrawer(); launchItem(item) }
            }
            tiles += tile
            row.addView(tile, LinearLayout.LayoutParams(dp(96), -1).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) })
        }
        val layer = FrameLayout(this).apply {
            isFocusable = true
            setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ESCAPE) { hideDrawer(); true } else false
            }
            addView(panel, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        }
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        drawerTiles = tiles
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, dp(72),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
        layer.setOnApplyWindowInsetsListener { _, insets ->
            val bottom = if (android.os.Build.VERSION.SDK_INT >= 30)
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            params.y = bottom
            try { wm.updateViewLayout(layer, params) } catch (_: Exception) { }
            insets
        }
        try {
            wm.addView(layer, params); drawer = layer
            drawerSelection = 0
            val selected = tiles.firstOrNull()
            selected?.requestFocus()
            selected?.let { scroll.post { it.requestRectangleOnScreen(android.graphics.Rect(0, 0, it.width, it.height), false) } }
        } catch (_: Exception) { drawer = null }
    }

    private fun handleDrawerKey(event: KeyEvent): Boolean {
        val delta = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> MenuKeys.groupDelta(event.keyCode)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> MenuKeys.itemDelta(event.keyCode)
            KeyEvent.KEYCODE_TAB -> if (event.isShiftPressed) -1 else 1
            else -> 0
        }
        val handled = delta != 0 || event.keyCode in setOf(
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK
        )
        if (!handled) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true
        when {
            delta != 0 -> {
                if (drawerTiles.isNotEmpty()) {
                    drawerSelection = MenuKeys.nextItem(
                        List(drawerTiles.size) { true }, drawerSelection, delta
                    )
                    drawerTiles[drawerSelection].requestFocus()
                    drawerTiles[drawerSelection].let { tile ->
                        drawerScroll?.post { tile.requestRectangleOnScreen(android.graphics.Rect(0, 0, tile.width, tile.height), false) }
                    }
                }
            }
            event.keyCode == KeyEvent.KEYCODE_ESCAPE || event.keyCode == KeyEvent.KEYCODE_BACK -> hideDrawer()
            event.keyCode in setOf(KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE) ->
                drawerItems.getOrNull(drawerSelection)?.let { hideDrawer(); launchItem(it) }
        }
        return true
    }

    private fun hideDrawer() {
        val layer = drawer ?: return
        drawer = null
        drawerItems = emptyList()
        drawerTiles = emptyList()
        drawerScroll = null
        try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(layer) } catch (_: Exception) {}
    }

    private fun launchItem(item: DockItem) {
        try {
            when (item.kind) {
                "launch" -> ComponentName.unflattenFromString(item.target)?.let {
                    startActivity(Intent(Intent.ACTION_MAIN).setComponent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                "app", "ssh", "document" -> startActivity(Intent(this, MainActivity::class.java)
                    .putExtra("app", if (item.kind == "app") item.target else item.app)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                "bookmark" -> startActivity(Intent(this, MainActivity::class.java)
                    .putExtra("dock-id", item.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        } catch (_: Exception) { }
    }

    companion object {
        const val ACTION_GLOBAL_ALT = "nl.tader.pocketoffice.action.GLOBAL_ALT"
        const val EXTRA_DOUBLE_TAP = "nl.tader.pocketoffice.extra.DOUBLE_TAP"
        const val DOUBLE_TAP_MS = 400L

        @Volatile
        var contextPopupToggle: ((GlobalAltAccessibilityService) -> Unit)? = null

        @Volatile
        var contextCaptureProvider: (() -> org.json.JSONObject)? = null
        var documentEditorProvider: (() -> nl.tader.toolkit.AgentDocumentEditor?)? = null

        @Volatile
        var instance: GlobalAltAccessibilityService? = null

        @Volatile
        var pocketOfficeForeground: Boolean = false
    }
}
