package dev.jimmy.overlay_screenshot

import android.app.Activity
import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.NonNull
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.PluginRegistry

class OverlayScreenshotPlugin : FlutterPlugin, MethodChannel.MethodCallHandler, ActivityAware,
  PluginRegistry.ActivityResultListener {

  private var mActivity: Activity? = null
  private lateinit var channel: MethodChannel
  private lateinit var eventChannel: EventChannel
  private var eventSink: EventChannel.EventSink? = null
  private var applicationContext: Context? = null
  private var pendingResult: MethodChannel.Result? = null
  private var screenshotReceiver: BroadcastReceiver? = null
  private val handler = Handler(Looper.getMainLooper())

  private val REQUEST_CODE_OVERLAY_PERMISSION = 1248
  private val REQUEST_CODE_BATTERY_OPTIMIZATION = 1249

  companion object {
    const val ACTION_SCREENSHOT_EVENT = "overlay_screenshot_plugin.SCREENSHOT_EVENT"
    const val EXTRA_EVENT_TYPE = "event_type"
    const val EXTRA_EVENT_DATA = "event_data"
    const val EVENT_TYPE_SUCCESS = "success"
    const val EVENT_TYPE_ERROR = "error"
  }

  // -----------------------------
  // FlutterPlugin lifecycle
  // -----------------------------
  override fun onAttachedToEngine(@NonNull binding: FlutterPlugin.FlutterPluginBinding) {
    applicationContext = binding.applicationContext

    channel = MethodChannel(binding.binaryMessenger, "overlay_screenshot_plugin")
    channel.setMethodCallHandler(this)

    eventChannel = EventChannel(binding.binaryMessenger, "overlay_screenshot_plugin/events")
    eventChannel.setStreamHandler(object : EventChannel.StreamHandler {
      override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
        eventSink = events
      }

      override fun onCancel(arguments: Any?) {
        eventSink = null
      }
    })

    // Register broadcast receiver for screenshot events
    screenshotReceiver = object : BroadcastReceiver() {
      override fun onReceive(context: Context?, intent: Intent?) {
        val eventType = intent?.getStringExtra(EXTRA_EVENT_TYPE) ?: return
        val eventData = intent.getStringExtra(EXTRA_EVENT_DATA)

        val eventMap = mapOf(
          "type" to eventType,
          "data" to eventData
        )
        eventSink?.success(eventMap)
      }
    }

    applicationContext?.registerReceiver(
      screenshotReceiver,
      IntentFilter(ACTION_SCREENSHOT_EVENT),
      Context.RECEIVER_NOT_EXPORTED
    )
  }

  override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {
    channel.setMethodCallHandler(null)
    screenshotReceiver?.let {
      try {
        applicationContext?.unregisterReceiver(it)
      } catch (e: Exception) {
        // Already unregistered
      }
    }
    screenshotReceiver = null
    applicationContext = null
  }

  // -----------------------------
  // ActivityAware lifecycle
  // -----------------------------
  override fun onAttachedToActivity(binding: ActivityPluginBinding) {
    mActivity = binding.activity
    binding.addActivityResultListener(this)
  }

  override fun onDetachedFromActivityForConfigChanges() {
    mActivity = null
  }

  override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) {
    onAttachedToActivity(binding)
  }

  override fun onDetachedFromActivity() {
    mActivity = null
  }

  // -----------------------------
  // MethodCallHandler
  // -----------------------------
  override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
    when (call.method) {
      "checkOverlayPermission" -> result.success(checkOverlayPermission())
      "requestOverlayPermission" -> requestOverlayPermission(result)
      "startService" -> handleStartService(call, result)
      "stopService" -> handleStopService(result)
      "startProjectionActivity" -> handleProjectionActivity(result)
      "checkBatteryOptimization" -> result.success(checkBatteryOptimization())
      "requestIgnoreBatteryOptimization" -> requestIgnoreBatteryOptimization(result)
      else -> result.notImplemented()
    }
  }

  // -----------------------------
  // Overlay permission
  // -----------------------------
  private fun checkOverlayPermission(): Boolean {
    val context = applicationContext ?: return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      Settings.canDrawOverlays(context)
    } else true
  }

  private fun requestOverlayPermission(result: MethodChannel.Result) {
    val activity = mActivity

    // Check if activity is available and valid
    if (activity == null || activity.isFinishing || activity.isDestroyed) {
      // Retry after a short delay
      handler.postDelayed({
        if (mActivity != null && !mActivity!!.isFinishing && !mActivity!!.isDestroyed) {
          requestOverlayPermission(result)
        } else {
          result.error("NO_ACTIVITY", "Activity not available after retry", null)
        }
      }, 500)
      return
    }

    try {
      pendingResult = result
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val intent = Intent(
          Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
          Uri.parse("package:${activity.packageName}")
        )
        activity.startActivityForResult(intent, REQUEST_CODE_OVERLAY_PERMISSION)
      } else {
        result.success(true)
      }
    } catch (e: Exception) {
      result.error("PERMISSION_ERROR", "Failed to open overlay permission: ${e.message}", null)
    }
  }

  // -----------------------------
  // Battery Optimization
  // -----------------------------
  private fun checkBatteryOptimization(): Boolean {
    val context = applicationContext ?: return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
      return pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    return true
  }

  private fun requestIgnoreBatteryOptimization(result: MethodChannel.Result) {
    val activity = mActivity

    if (activity == null || activity.isFinishing || activity.isDestroyed) {
      handler.postDelayed({
        if (mActivity != null && !mActivity!!.isFinishing && !mActivity!!.isDestroyed) {
          requestIgnoreBatteryOptimization(result)
        } else {
          result.error("NO_ACTIVITY", "Activity not available", null)
        }
      }, 500)
      return
    }

    try {
      pendingResult = result
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
          data = Uri.parse("package:${activity.packageName}")
        }
        activity.startActivityForResult(intent, REQUEST_CODE_BATTERY_OPTIMIZATION)
      } else {
        result.success(true)
      }
    } catch (e: Exception) {
      result.error("BATTERY_ERROR", "Failed to open battery settings: ${e.message}", null)
    }
  }

  // -----------------------------
  // Service handling
  // -----------------------------
  private fun handleStartService(call: MethodCall, result: MethodChannel.Result) {
    val savePath = call.argument<String>("savePath")
    val context = applicationContext ?: run {
      result.error("NO_CONTEXT", "No context available", null)
      return
    }

    try {
      val intent = Intent(context, OverlayService::class.java).apply {
        putExtra("savePath", savePath)
      }

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
      } else {
        context.startService(intent)
      }
      result.success(null)
    } catch (e: Exception) {
      result.error("SERVICE_ERROR", "Failed to start service: ${e.message}", null)
    }
  }

  private fun handleStopService(result: MethodChannel.Result) {
    val context = applicationContext ?: run {
      result.error("NO_CONTEXT", "No context available", null)
      return
    }

    try {
      context.stopService(Intent(context, OverlayService::class.java))
      result.success(null)
    } catch (e: Exception) {
      result.error("SERVICE_ERROR", "Failed to stop service: ${e.message}", null)
    }
  }

  // -----------------------------
  // Projection Activity
  // -----------------------------
  private fun handleProjectionActivity(result: MethodChannel.Result) {
    val activity = mActivity

    if (activity == null || activity.isFinishing || activity.isDestroyed) {
      result.error("NO_ACTIVITY", "Activity not available", null)
      return
    }

    try {
      val intent = Intent(activity, ProjectionPermissionActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      activity.startActivity(intent)
      result.success(null)
    } catch (e: Exception) {
      result.error("ACTIVITY_ERROR", "Failed to start projection activity: ${e.message}", null)
    }
  }

  // -----------------------------
  // Activity result handling
  // -----------------------------
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
    when (requestCode) {
      REQUEST_CODE_OVERLAY_PERMISSION -> {
        pendingResult?.success(checkOverlayPermission())
        pendingResult = null
        return true
      }
      REQUEST_CODE_BATTERY_OPTIMIZATION -> {
        pendingResult?.success(checkBatteryOptimization())
        pendingResult = null
        return true
      }
    }
    return false
  }
}