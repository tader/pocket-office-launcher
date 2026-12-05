package nl.tader.suite

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder

/** One-shot screenshot capture; the bitmap stays local until the popup checkbox includes it. */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private val main = Handler(android.os.Looper.getMainLooper())
    @Volatile private var delivered = false
    private var timeout: Runnable? = null
    private var projectionCallback: MediaProjection.Callback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = intent?.getIntExtra(EXTRA_RESULT, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (result != Activity.RESULT_OK || data == null) { stopSelf(startId); return START_NOT_STICKY }
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NOTIFICATION, notification())
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val media = manager.getMediaProjection(result, data) ?: error("projection unavailable")
            projection = media
            // A Service can retain the app's default portrait Resources metrics while the
            // Gemini panel is physically landscape. Size the projection from the real display.
            val realSize = android.graphics.Point()
            (getSystemService(WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealSize(realSize)
            val width = realSize.x.coerceAtLeast(1)
            val height = realSize.y.coerceAtLeast(1)
            // The Gemini's Android 8 projection uses portrait-native coordinates even
            // when the physical display reports landscape. Match that surface first,
            // then rotate the frame to the physical screen orientation below.
            val geminiPortraitProjection = Build.VERSION.SDK_INT <= 27 && Build.DEVICE.startsWith("Gemini", ignoreCase = true) && width > height
            val captureWidth = if (geminiPortraitProjection) height else width
            val captureHeight = if (geminiPortraitProjection) width else height
            val densityDpi = resources.displayMetrics.densityDpi
            val imageReader = ImageReader.newInstance(captureWidth, captureHeight, android.graphics.PixelFormat.RGBA_8888, 2)
            reader = imageReader
            val worker = HandlerThread("context-screen-capture").apply { start() }; thread = worker
            // Android 14 requires a callback to be registered before the one-shot virtual
            // display is created. It also lets us fail closed if the user revokes capture.
            projectionCallback = object : MediaProjection.Callback() {
                override fun onStop() {
                    if (!delivered) {
                        delivered = true
                        GlobalAltAccessibilityService.instance?.let { ContextAgentPopup.captureFailed(it) }
                    }
                    stopSelf(startId)
                }
            }.also { media.registerCallback(it, main) }
            timeout = Runnable {
                if (!delivered) {
                    delivered = true
                    GlobalAltAccessibilityService.instance?.let { ContextAgentPopup.captureFailed(it) }
                    stopSelf(startId)
                }
            }.also { main.postDelayed(it, 10_000) }
            imageReader.setOnImageAvailableListener({ source ->
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                // The projection may deliver several frames before service teardown runs.
                // This is a one-frame capture; do not replace/recycle the bitmap while the
                // local redaction preview is drawing it.
                if (delivered) { image.close(); return@setOnImageAvailableListener }
                try {
                    val plane = image.planes[0]
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val frameWidth = image.width
                    val frameHeight = image.height
                    android.util.Log.d("ContextCapture", "display=${width}x${height} frame=${frameWidth}x${frameHeight} rowStride=$rowStride pixelStride=$pixelStride")
                    val paddedWidth = rowStride / pixelStride
                    val padded = Bitmap.createBitmap(paddedWidth, frameHeight, Bitmap.Config.ARGB_8888)
                    padded.copyPixelsFromBuffer(plane.buffer)
                    val raw = Bitmap.createBitmap(padded, 0, 0, frameWidth, frameHeight)
                    if (raw !== padded) padded.recycle()
                    val bitmap = if (geminiPortraitProjection || (width > height && frameWidth < frameHeight) || (height > width && frameHeight < frameWidth)) {
                        val matrix = android.graphics.Matrix().apply { postRotate(if (geminiPortraitProjection) -90f else 90f) }
                        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also { raw.recycle() }
                    } else raw
                    delivered = true
                    main.post {
                        GlobalAltAccessibilityService.instance?.let { ContextAgentPopup.receiveScreenshot(it, bitmap) } ?: bitmap.recycle()
                    }
                } catch (_: Exception) {
                    delivered = true
                    main.post { GlobalAltAccessibilityService.instance?.let { ContextAgentPopup.captureFailed(it) } }
                } finally { image.close(); stopSelf(startId) }
            }, Handler(worker.looper))
            display = media.createVirtualDisplay("PocketContextCapture", captureWidth, captureHeight, densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.surface, null, null)
        } catch (_: Exception) { delivered = true; GlobalAltAccessibilityService.instance?.let { ContextAgentPopup.captureFailed(it) }; stopSelf(startId) }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        timeout?.let(main::removeCallbacks); timeout = null
        display?.release(); display = null
        reader?.close(); reader = null
        projection?.let { media -> projectionCallback?.let(media::unregisterCallback); media.stop() }; projection = null
        projectionCallback = null
        thread?.quitSafely(); thread = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val channel = "context-screen-capture"
        if (Build.VERSION.SDK_INT >= 26) (getSystemService(NotificationManager::class.java)).createNotificationChannel(NotificationChannel(channel, "Context screenshot", NotificationManager.IMPORTANCE_LOW))
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel) else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle("Pocket Office").setContentText("Capturing screenshot").build()
    }

    companion object {
        const val EXTRA_RESULT = "result"
        const val EXTRA_DATA = "data"
        private const val NOTIFICATION = 7134
    }
}
