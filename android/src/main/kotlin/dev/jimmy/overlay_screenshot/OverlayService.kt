package dev.jimmy.overlay_screenshot

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.*
import android.widget.ImageButton
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

class OverlayService : Service() {

    companion object {
        private const val NOTIF_ID = 8484
        private const val CHANNEL_ID = "overlay_service_channel"
        private const val TAG = "OverlayService"
        var instance: OverlayService? = null
            private set
    }

    private lateinit var windowManager: WindowManager
    private var floatingView: View? = null
    private var mediaProjection: MediaProjection? = null
    private var projectionManager: MediaProjectionManager? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    var savePath: String = ""
        private set

    private val handler = Handler(Looper.getMainLooper())

    // Touch handling variables
    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isMoving = false
    private var clickStartTime = 0L

    override fun onCreate() {
        super.onCreate()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        createNotificationChannel()
        Log.d(TAG, "Service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand called")

        // Update savePath
        savePath = intent?.getStringExtra("savePath")
            ?: "${getExternalFilesDir(null)?.absolutePath}/temp_screenshots"
        Log.d(TAG, "Save path: $savePath")

        // MUST call startForeground first (within 5 seconds of service start)
        startForeground(NOTIF_ID, buildNotification())
        Log.d(TAG, "Foreground notification started")

        // Handle MediaProjection result
        intent?.let {
            val resultCode = it.getIntExtra("resultCode", -1)
            val data = it.getParcelableExtra<Intent>("data")

            Log.d(TAG, "Intent extras - resultCode: $resultCode, data: ${data != null}")

            if (resultCode != -1 && data != null) {
                try {
                    mediaProjection = projectionManager?.getMediaProjection(resultCode, data)
                    Log.d(TAG, "MediaProjection created successfully")
                    showFloatingButton()
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to create MediaProjection: ${e.message}", e)
                    sendErrorEvent("Failed to start MediaProjection: ${e.message}")
                }
            } else {
                Log.w(TAG, "No MediaProjection data in intent")
            }
        }

        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Restart service if task is removed
        val restartIntent = Intent(applicationContext, OverlayService::class.java).apply {
            putExtra("savePath", savePath)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            applicationContext.startForegroundService(restartIntent)
        } else {
            applicationContext.startService(restartIntent)
        }

        super.onTaskRemoved(rootIntent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_description)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_content))
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    fun showFloatingButton() {
        Log.d(TAG, "showFloatingButton called")

        if (!Settings.canDrawOverlays(this)) {
            Log.e(TAG, "Overlay permission not granted!")
            sendErrorEvent("Overlay permission not granted")
            return
        }

        if (floatingView != null) {
            Log.w(TAG, "Floating view already exists")
            return
        }

        try {
            // Create layout params
            layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 300
            }

            // Inflate layout
            val inflater = LayoutInflater.from(this)
            floatingView = inflater.inflate(R.layout.overlay_button, null)
            Log.d(TAG, "Layout inflated successfully")

            val button = floatingView!!.findViewById<ImageButton>(R.id.overlay_button)

            // Setup touch listener for dragging
            floatingView!!.setOnTouchListener { view, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = layoutParams!!.x
                        initialY = layoutParams!!.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        clickStartTime = System.currentTimeMillis()
                        isMoving = false
                        true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val deltaX = event.rawX - initialTouchX
                        val deltaY = event.rawY - initialTouchY

                        // Check if user is actually moving
                        if (abs(deltaX) > 10 || abs(deltaY) > 10) {
                            isMoving = true
                            layoutParams!!.x = initialX + deltaX.toInt()
                            layoutParams!!.y = initialY + deltaY.toInt()
                            windowManager.updateViewLayout(floatingView, layoutParams)
                        }
                        true
                    }

                    MotionEvent.ACTION_UP -> {
                        val clickDuration = System.currentTimeMillis() - clickStartTime

                        if (!isMoving && clickDuration < 200) {
                            // It's a click, take screenshot
                            Log.d(TAG, "Button clicked - taking screenshot")
                            takeScreenshot()
                        } else if (isMoving) {
                            // Snap to nearest edge
                            snapToEdge()
                        }
                        true
                    }

                    else -> false
                }
            }

            windowManager.addView(floatingView, layoutParams)
            Log.d(TAG, "Floating button added to window!")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to show overlay button: ${e.message}", e)
            sendErrorEvent("Failed to show overlay button: ${e.message}")
        }
    }

    private fun snapToEdge() {
        val display = windowManager.defaultDisplay
        val size = Point()
        display.getSize(size)
        val screenWidth = size.x

        // Snap to left or right edge
        layoutParams?.let { params ->
            params.x = if (params.x + 35 <= screenWidth / 2) {
                0 // Snap to left
            } else {
                screenWidth - floatingView!!.width // Snap to right
            }

            try {
                windowManager.updateViewLayout(floatingView, params)
            } catch (e: Exception) {
                // View might be detached
            }
        }
    }

    private fun takeScreenshot() {
        if (mediaProjection == null) {
            sendErrorEvent("MediaProjection not available")
            return
        }

        try {
            val metrics = DisplayMetrics()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display?.getRealMetrics(metrics)
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay.getRealMetrics(metrics)
            }

            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val density = metrics.densityDpi

            val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)

            val virtualDisplay = mediaProjection!!.createVirtualDisplay(
                "Screenshot",
                width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface,
                null, handler
            )

            imageReader.setOnImageAvailableListener({ reader ->
                var image: android.media.Image? = null
                var bitmap: Bitmap? = null
                var croppedBitmap: Bitmap? = null

                try {
                    image = reader.acquireLatestImage()
                    if (image == null) {
                        sendErrorEvent("Failed to acquire image")
                        return@setOnImageAvailableListener
                    }

                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * width

                    bitmap = Bitmap.createBitmap(
                        width + rowPadding / pixelStride,
                        height,
                        Bitmap.Config.ARGB_8888
                    )
                    bitmap.copyPixelsFromBuffer(buffer)

                    croppedBitmap = Bitmap.createBitmap(bitmap, 0, 0, width, height)

                    // Save to file
                    val dir = File(savePath)
                    if (!dir.exists()) {
                        dir.mkdirs()
                    }

                    val fileName = "screenshot_${System.currentTimeMillis()}.png"
                    val file = File(dir, fileName)

                    FileOutputStream(file).use { out ->
                        croppedBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        out.flush()
                    }

                    // Send success event
                    sendSuccessEvent(file.absolutePath)

                } catch (e: Exception) {
                    sendErrorEvent("Screenshot failed: ${e.message}")
                } finally {
                    image?.close()
                    bitmap?.recycle()
                    croppedBitmap?.recycle()
                    reader.close()
                    virtualDisplay.release()
                }
            }, handler)

        } catch (e: Exception) {
            sendErrorEvent("Failed to initialize screenshot: ${e.message}")
        }
    }

    private fun sendSuccessEvent(path: String) {
        val intent = Intent(OverlayScreenshotPlugin.ACTION_SCREENSHOT_EVENT).apply {
            putExtra(OverlayScreenshotPlugin.EXTRA_EVENT_TYPE, OverlayScreenshotPlugin.EVENT_TYPE_SUCCESS)
            putExtra(OverlayScreenshotPlugin.EXTRA_EVENT_DATA, path)
        }
        sendBroadcast(intent)
    }

    private fun sendErrorEvent(message: String) {
        val intent = Intent(OverlayScreenshotPlugin.ACTION_SCREENSHOT_EVENT).apply {
            putExtra(OverlayScreenshotPlugin.EXTRA_EVENT_TYPE, OverlayScreenshotPlugin.EVENT_TYPE_ERROR)
            putExtra(OverlayScreenshotPlugin.EXTRA_EVENT_DATA, message)
        }
        sendBroadcast(intent)
    }

    override fun onDestroy() {
        floatingView?.let {
            try {
                windowManager.removeView(it)
            } catch (e: Exception) {
                // View already removed
            }
        }
        floatingView = null

        mediaProjection?.stop()
        mediaProjection = null

        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}