package com.summationworks.smarttvremote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class HandGesturePlugin(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    messenger: BinaryMessenger
) : MethodChannel.MethodCallHandler, EventChannel.StreamHandler {

    private val methodChannel = MethodChannel(messenger, "com.summationworks.smarttvremote/hand_gesture_control")
    private val eventChannel = EventChannel(messenger, "com.summationworks.smarttvremote/hand_gesture_events")

    private var eventSink: EventChannel.EventSink? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private var gestureRecognizer: GestureRecognizer? = null
    private var cameraProvider: ProcessCameraProvider? = null

    // Debounce & repeat-hold tuning
    private var candidateGesture: String = "None"
    private var candidateStartMs: Long = 0L
    private var lastDispatchedGesture: String = "None"
    private var lastDispatchMs: Long = 0L

    // Wave / Swipe tracking (Index finger tip landmark #8)
    private var swipeAnchorX: Float? = null
    private var swipeAnchorTimeMs: Long = 0L

    private val holdThresholdMs = 350L
    private val singleFireCooldownMs = 1100L
    private val repeatFireIntervalMs = 450L

    init {
        methodChannel.setMethodCallHandler(this)
        eventChannel.setStreamHandler(this)
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "startDetection" -> {
                startCameraAndRecognizer()
                result.success(true)
            }
            "stopDetection" -> {
                stopCameraAndRecognizer()
                result.success(true)
            }
            else -> result.notImplemented()
        }
    }

    override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
        eventSink = events
    }

    override fun onCancel(arguments: Any?) {
        eventSink = null
    }

    private fun startCameraAndRecognizer() {
        if (gestureRecognizer != null) return

        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("gesture_recognizer.task")
            .build()

        val options = GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumHands(1)
            .setMinHandDetectionConfidence(0.6f)
            .setMinHandPresenceConfidence(0.6f)
            .setMinTrackingConfidence(0.6f)
            .setResultListener(this::onGestureResult)
            .setErrorListener { error ->
                Log.e("HandGesturePlugin", "MediaPipe error: ${error.message}")
            }
            .build()

        gestureRecognizer = GestureRecognizer.createFromOptions(context, options)

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            cameraProvider = cameraProviderFuture.get()

            val imageAnalyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
                .also { analysis ->
                    analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                        processImageProxy(imageProxy)
                    }
                }

            try {
                cameraProvider?.unbindAll()
                cameraProvider?.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    imageAnalyzer
                )
            } catch (exc: Exception) {
                Log.e("HandGesturePlugin", "CameraX bind failed", exc)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun processImageProxy(imageProxy: ImageProxy) {
        val recognizer = gestureRecognizer ?: run {
            imageProxy.close()
            return
        }

        val frameTime = SystemClock.uptimeMillis()
        val bitmapBuffer = Bitmap.createBitmap(
            imageProxy.width,
            imageProxy.height,
            Bitmap.Config.ARGB_8888
        )
        imageProxy.use { proxy ->
            bitmapBuffer.copyPixelsFromBuffer(proxy.planes[0].buffer)
        }

        // Rotate + mirror horizontally for front camera
        val matrix = Matrix().apply {
            postRotate(imageProxy.imageInfo.rotationDegrees.toFloat())
            postScale(-1f, 1f, imageProxy.width / 2f, imageProxy.height / 2f)
        }
        val rotatedBitmap = Bitmap.createBitmap(
            bitmapBuffer, 0, 0, bitmapBuffer.width, bitmapBuffer.height, matrix, true
        )

        val mpImage = BitmapImageBuilder(rotatedBitmap).build()
        recognizer.recognizeAsync(mpImage, frameTime)
    }

    private fun onGestureResult(result: GestureRecognizerResult, input: MPImage) {
        val now = SystemClock.uptimeMillis()

        // 1. Check horizontal wave/swipe via Index Finger Tip (landmark 8)
        val indexTip = result.landmarks().firstOrNull()?.getOrNull(8)
        if (indexTip != null) {
            val anchorX = swipeAnchorX
            if (anchorX == null || (now - swipeAnchorTimeMs) > 400L) {
                swipeAnchorX = indexTip.x()
                swipeAnchorTimeMs = now
            } else {
                val deltaX = indexTip.x() - anchorX
                if (deltaX > 0.25f && (now - lastDispatchMs) > singleFireCooldownMs) {
                    swipeAnchorX = null
                    dispatchEvent("Swipe_Right", 0.90, now)
                    return
                } else if (deltaX < -0.25f && (now - lastDispatchMs) > singleFireCooldownMs) {
                    swipeAnchorX = null
                    dispatchEvent("Swipe_Left", 0.90, now)
                    return
                }
            }
        } else {
            swipeAnchorX = null
        }

        // 2. Check static hand poses
        val topCategory = result.gestures().firstOrNull()?.firstOrNull()
        val gestureName = topCategory?.categoryName() ?: "None"
        val confidence = topCategory?.score() ?: 0f

        if (gestureName == "None" || confidence < 0.65f) {
            candidateGesture = "None"
            return
        }

        if (gestureName != candidateGesture) {
            candidateGesture = gestureName
            candidateStartMs = now
            return
        }

        if (now - candidateStartMs < holdThresholdMs) return

        val isRepeatable = gestureName == "Thumb_Up" || gestureName == "Thumb_Down"
        val requiredCooldown = if (isRepeatable) repeatFireIntervalMs else singleFireCooldownMs

        if (gestureName == lastDispatchedGesture && (now - lastDispatchMs) < requiredCooldown) {
            return
        }

        dispatchEvent(gestureName, confidence.toDouble(), now)
    }

    private fun dispatchEvent(gestureName: String, confidence: Double, now: Long) {
        lastDispatchedGesture = gestureName
        lastDispatchMs = now

        val payload = mapOf(
            "gesture" to gestureName,
            "confidence" to confidence,
            "timestamp" to now
        )
        mainHandler.post {
            eventSink?.success(payload)
        }
    }

    fun stopCameraAndRecognizer() {
        cameraProvider?.unbindAll()
        gestureRecognizer?.close()
        gestureRecognizer = null
        swipeAnchorX = null
    }

    fun dispose() {
        stopCameraAndRecognizer()
        cameraExecutor.shutdown()
    }
}
