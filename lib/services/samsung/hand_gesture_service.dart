import 'dart:async';
import 'package:flutter/services.dart';
import 'package:permission_handler/permission_handler.dart';

class HandGestureEvent {

  HandGestureEvent({
    required this.gesture,
    required this.confidence,
    required this.timestamp,
  });

  factory HandGestureEvent.fromMap(Map<dynamic, dynamic> map) {
    return HandGestureEvent(
      gesture: map['gesture'] as String? ?? 'None',
      confidence: (map['confidence'] as num?)?.toDouble() ?? 0.0,
      timestamp: (map['timestamp'] as num?)?.toInt() ?? 0,
    );
  }
  final String gesture;
  final double confidence;
  final int timestamp;
}

class HandGestureService {
  static const MethodChannel _controlChannel =
      MethodChannel('com.summationworks.smarttvremote/hand_gesture_control');
  static const EventChannel _eventChannel =
      EventChannel('com.summationworks.smarttvremote/hand_gesture_events');

  Stream<HandGestureEvent>? _gestureStream;
  bool _isRunning = false;

  bool get isRunning => _isRunning;

  Stream<HandGestureEvent> get events {
    _gestureStream ??= _eventChannel
        .receiveBroadcastStream()
        .map((dynamic event) => HandGestureEvent.fromMap(event as Map));
    return _gestureStream!;
  }

  Future<bool> startDetection() async {
    final status = await Permission.camera.request();
    if (!status.isGranted) {
      return false;
    }

    await _controlChannel.invokeMethod('startDetection');
    _isRunning = true;
    return true;
  }

  Future<void> stopDetection() async {
    if (!_isRunning) return;
    await _controlChannel.invokeMethod('stopDetection');
    _isRunning = false;
  }
}
