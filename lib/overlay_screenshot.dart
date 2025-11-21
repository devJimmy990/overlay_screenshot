import 'dart:async';

import 'package:flutter/services.dart';

/// Event types for screenshot stream
enum ScreenshotEventType { success, error }

/// Screenshot event data class
class ScreenshotEvent {
  final ScreenshotEventType type;
  final String? data;

  const ScreenshotEvent({required this.type, this.data});

  factory ScreenshotEvent.fromMap(Map<dynamic, dynamic> map) {
    final typeStr = map['type'] as String?;
    final type =
        typeStr == 'success'
            ? ScreenshotEventType.success
            : ScreenshotEventType.error;

    return ScreenshotEvent(type: type, data: map['data'] as String?);
  }

  bool get isSuccess => type == ScreenshotEventType.success;
  bool get isError => type == ScreenshotEventType.error;

  /// Get file path (only available for success events)
  String? get filePath => isSuccess ? data : null;

  /// Get error message (only available for error events)
  String? get errorMessage => isError ? data : null;

  @override
  String toString() {
    return 'ScreenshotEvent(type: $type, data: $data)';
  }
}

/// Main plugin class for Overlay Screenshot functionality
class OverlayScreenshot {
  static const MethodChannel _channel = MethodChannel(
    'overlay_screenshot_plugin',
  );
  static const EventChannel _eventChannel = EventChannel(
    'overlay_screenshot_plugin/events',
  );

  /// Check if overlay permission is granted
  static Future<bool> checkOverlayPermission() async {
    try {
      final result = await _channel.invokeMethod<bool>(
        'checkOverlayPermission',
      );
      return result ?? false;
    } on PlatformException catch (e) {
      print('Error checking overlay permission: ${e.message}');
      return false;
    }
  }

  /// Request overlay permission (opens system settings)
  /// Returns true if permission was granted
  static Future<bool> requestOverlayPermission() async {
    try {
      final result = await _channel.invokeMethod<bool>(
        'requestOverlayPermission',
      );
      return result ?? false;
    } on PlatformException catch (e) {
      if (e.code == 'NO_ACTIVITY') {
        // Wait and retry once
        await Future.delayed(const Duration(milliseconds: 500));
        try {
          final retryResult = await _channel.invokeMethod<bool>(
            'requestOverlayPermission',
          );
          return retryResult ?? false;
        } catch (_) {
          return false;
        }
      }
      print('Error requesting overlay permission: ${e.message}');
      return false;
    }
  }

  /// Check if battery optimization is disabled (ignored)
  static Future<bool> checkBatteryOptimization() async {
    try {
      final result = await _channel.invokeMethod<bool>(
        'checkBatteryOptimization',
      );
      return result ?? false;
    } on PlatformException catch (e) {
      print('Error checking battery optimization: ${e.message}');
      return false;
    }
  }

  /// Request to ignore battery optimization (important for background service)
  /// Returns true if user allowed it
  static Future<bool> requestIgnoreBatteryOptimization() async {
    try {
      final result = await _channel.invokeMethod<bool>(
        'requestIgnoreBatteryOptimization',
      );
      return result ?? false;
    } on PlatformException catch (e) {
      if (e.code == 'NO_ACTIVITY') {
        // Wait and retry once
        await Future.delayed(const Duration(milliseconds: 500));
        try {
          final retryResult = await _channel.invokeMethod<bool>(
            'requestIgnoreBatteryOptimization',
          );
          return retryResult ?? false;
        } catch (_) {
          return false;
        }
      }
      print('Error requesting battery optimization: ${e.message}');
      return false;
    }
  }

  /// Start the overlay service
  /// [savePath] - Optional custom path to save screenshots (defaults to app directory)
  static Future<void> startService({String? savePath}) async {
    try {
      await _channel.invokeMethod('startService', {'savePath': savePath});
    } on PlatformException catch (e) {
      print('Failed to start service: ${e.message}');
      rethrow;
    }
  }

  /// Stop the overlay service and remove floating button
  static Future<void> stopService() async {
    try {
      await _channel.invokeMethod('stopService');
    } on PlatformException catch (e) {
      print('Failed to stop service: ${e.message}');
      rethrow;
    }
  }

  /// Start media projection permission activity
  /// This will show the system permission dialog for screen capture
  static Future<void> startProjectionActivity() async {
    try {
      await _channel.invokeMethod('startProjectionActivity');
    } on PlatformException catch (e) {
      print('Failed to start projection activity: ${e.message}');
      rethrow;
    }
  }

  /// Stream of screenshot events (success and errors)
  /// Listen to this stream to receive screenshot file paths or error messages
  static Stream<ScreenshotEvent> get onScreenshotEvent {
    return _eventChannel.receiveBroadcastStream().map((dynamic event) {
      if (event is Map) {
        return ScreenshotEvent.fromMap(event);
      }
      // Fallback for backward compatibility (if receiving just string path)
      return ScreenshotEvent(
        type: ScreenshotEventType.success,
        data: event.toString(),
      );
    });
  }

  /// Convenience method - Stream of only successful screenshot paths
  static Stream<String> get onScreenshotTaken {
    return onScreenshotEvent
        .where((event) => event.isSuccess && event.filePath != null)
        .map((event) => event.filePath!);
  }

  /// Convenience method - Stream of only error messages
  static Stream<String> get onScreenshotError {
    return onScreenshotEvent
        .where((event) => event.isError && event.errorMessage != null)
        .map((event) => event.errorMessage!);
  }
}
