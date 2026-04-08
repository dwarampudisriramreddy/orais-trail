package com.ram.orais

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Size as AndroidSize
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.serenegiant.usb.USBMonitor
import com.serenegiant.usb.UVCCamera
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.common.ops.NormalizeOp
import org.tensorflow.lite.support.image.ImageProcessor
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.support.image.ops.ResizeOp
import org.tensorflow.lite.support.image.ops.Rot90Op
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

class MainActivity : AppCompatActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var uvcTextureView: TextureView
    private lateinit var overlay: OverlayView
    private lateinit var status: TextView
    private lateinit var debugText: TextView
    private lateinit var btnToggleDetection: MaterialButton
    private lateinit var btnSwitch: MaterialButton
    private lateinit var btnAbout: MaterialButton
    private lateinit var btnSettings: MaterialButton

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var interpreter: Interpreter? = null
    private val modelFileName = "yolov8_640_float32.tflite"
    private val classNames = listOf(
        "Normal", "Initial Caries", "Moderate Caries", "Severe Caries",
        "Tooth Stain", "Dental Calculus", "Other Lesions"
    )
    private val numClasses = classNames.size
    private val inputSize = 640
    private val confThreshold = 0.25f
    private val iouThreshold = 0.5f

    private var currentCameraId: String? = null
    private var availableCameras = mutableListOf<CameraInfo>()
    private var currentCameraIndex = 0
    private lateinit var imageCapture: ImageCapture
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null

    private val mediaFolder: File by lazy {
        File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "DentalMedia").apply { mkdirs() }
    }

    private var modelLoaded = false
    private var isLiveDetectionEnabled = true
    private var cameraProvider: ProcessCameraProvider? = null

    // UVC Camera support
    private var usbMonitor: USBMonitor? = null
    private var uvcCamera: UVCCamera? = null
    private var isUvcCameraActive = false
    private var currentSurface: Surface? = null
    private val uvcFrameExecutor = Executors.newSingleThreadExecutor()
    private var uvcDeviceMap = mutableMapOf<String, UsbDevice>()
    private var currentUvcFormat: Int = UVCCamera.FRAME_FORMAT_MJPEG
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isUvcCameraInitialized = false
    private var previewStarted = false
    private var pendingUvcDevice: UsbDevice? = null
    private var surfaceAvailable = false

    // FPS tracking
    private var fpsFrameCount = 0
    private var fpsStartTime = 0L
    private var currentFps = 0f
    private val fpsUpdateHandler = Handler(Looper.getMainLooper())

    // Frame processing - throttle to every 3rd frame
    private val isProcessingFrame = AtomicBoolean(false)
    private var lastDetections = listOf<DetectionBox>()
    private var frameCounter = 0
    private val processEveryNthFrame = 3

    // Universal button detection
    private var hidParser: UniversalHidParser? = null
    private var lastButtonPressTime = 0L
    private var buttonDebounceMs = 500L
    private var isLongPressEnabled = false
    private var longPressHandler: Handler? = null
    private var longPressRunnable: Runnable? = null
    private var longPressThresholdMs = 800L
    private var customCapturePattern: String? = null
    private var customLightPattern: String? = null
    private var isTestMode = false

    private lateinit var sharedPreferences: SharedPreferences
    private var captureKeyCode: Int = KeyEvent.KEYCODE_VOLUME_UP
    private var lightKeyCode: Int = KeyEvent.KEYCODE_VOLUME_DOWN

    data class CameraInfo(
        val id: String,
        val name: String,
        val isExternal: Boolean,
        val lensFacing: Int,
        val isUvc: Boolean = false
    )

    private enum class ButtonType {
        CAPTURE, LIGHT, UNKNOWN
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        sharedPreferences = getSharedPreferences("OraiPrefs", Context.MODE_PRIVATE)

        previewView = findViewById(R.id.previewView)
        overlay = findViewById(R.id.overlay)
        status = findViewById(R.id.status)
        debugText = findViewById(R.id.debug_text)
        btnToggleDetection = findViewById(R.id.btnToggleDetection)
        btnSwitch = findViewById(R.id.btnSwitch)
        uvcTextureView = findViewById(R.id.uvcTextureView)
        btnAbout = findViewById(R.id.btnAbout)
        btnSettings = findViewById(R.id.btnSettings)

        uvcTextureView.surfaceTextureListener = surfaceTextureListener
        uvcTextureView.visibility = android.view.View.VISIBLE
        uvcTextureView.requestLayout()

        uvcTextureView.setOnClickListener {
            if (isUvcCameraActive && previewStarted) {
                runOnUiThread {
                    Toast.makeText(this, "📸 Capturing...", Toast.LENGTH_SHORT).show()
                }
                takePhoto(withBoxes = false)
            }
        }

        val btnPhoto: MaterialButton = findViewById(R.id.btnPhoto)
        val btnPhotoWithBoxes: MaterialButton = findViewById(R.id.btnPhotoWithBoxes)
        val btnVideo: MaterialButton = findViewById(R.id.btnVideo)
        val btnGallery: MaterialButton = findViewById(R.id.btnGallery)

        loadModel()
        initializeUsbMonitor()
        updateKeyMappings()
        loadButtonSettings()

        if (allPermissionsGranted()) {
            mainHandler.postDelayed({
                setupCameras()
            }, 1000)
        } else {
            requestPermissions.launch(REQUIRED_PERMISSIONS)
        }

        btnToggleDetection.setOnClickListener {
            isLiveDetectionEnabled = !isLiveDetectionEnabled
            updateToggleButton()
        }

        btnSwitch.setOnClickListener {
            switchToNextCamera()
        }

        btnAbout.setOnClickListener {
            showAboutDialog()
        }

        btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        btnPhoto.setOnClickListener {
            takePhoto(false)
        }

        btnPhotoWithBoxes.setOnClickListener {
            takePhoto(true)
        }

        btnVideo.setOnClickListener {
            toggleVideo()
        }

        btnGallery.setOnClickListener {
            openGallery()
        }

        startFpsUpdateLoop()
    }

    private fun loadButtonSettings() {
        buttonDebounceMs = sharedPreferences.getInt("button_debounce_ms", 500).toLong()
        longPressThresholdMs = sharedPreferences.getInt("long_press_threshold_ms", 800).toLong()
        isLongPressEnabled = sharedPreferences.getBoolean("enable_long_press_recording", false)
        customCapturePattern = sharedPreferences.getString("capture_pattern", null)
        customLightPattern = sharedPreferences.getString("light_pattern", null)
        isTestMode = sharedPreferences.getBoolean("test_mode", false)

        Log.d("BUTTON_SETTINGS", "Loaded: debounce=${buttonDebounceMs}ms, longPress=${longPressThresholdMs}ms, enabled=$isLongPressEnabled")
    }

    private fun showAboutDialog() {
        val builder = AlertDialog.Builder(this)
        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.dialog_about, null)
        builder.setView(view)
        builder.setPositiveButton("OK", null)
        builder.show()
    }

    private fun startFpsUpdateLoop() {
        fpsUpdateHandler.postDelayed(object : Runnable {
            override fun run() {
                if (isUvcCameraActive) {
                    updateDebugTextWithFps()
                }
                fpsUpdateHandler.postDelayed(this, 500)
            }
        }, 500)
    }

    private val surfaceTextureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            surface.setDefaultBufferSize(width, height)

            surfaceAvailable = true
            currentSurface = Surface(surface)

            runOnUiThread {
                status.text = "Surface Ready"
            }

            if (pendingUvcDevice != null) {
                val device = pendingUvcDevice
                pendingUvcDevice = null
                startUvcCamera(device!!)
            } else if (isUvcCameraInitialized && !isUvcCameraActive) {
                startUvcPreview()
            }
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            surface.setDefaultBufferSize(width, height)
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            surfaceAvailable = false
            currentSurface?.release()
            currentSurface = null
            return true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
            fpsFrameCount++
            val currentTime = System.currentTimeMillis()

            if (fpsStartTime == 0L) {
                fpsStartTime = currentTime
            }

            val elapsedTime = currentTime - fpsStartTime
            if (elapsedTime >= 1000) {
                currentFps = fpsFrameCount * 1000f / elapsedTime
                fpsFrameCount = 0
                fpsStartTime = currentTime
            }

            frameCounter++
            if (frameCounter % processEveryNthFrame != 0) {
                return
            }

            if (isUvcCameraActive && previewStarted && isLiveDetectionEnabled && !isProcessingFrame.get()) {
                val bitmap = uvcTextureView.bitmap
                if (bitmap != null) {
                    isProcessingFrame.set(true)
                    uvcFrameExecutor.execute {
                        processUvcFrame(bitmap)
                        isProcessingFrame.set(false)
                    }
                }
            }
        }
    }

    private fun initializeUsbMonitor() {
        usbMonitor = USBMonitor(this, object : USBMonitor.OnDeviceConnectListener {
            override fun onAttach(device: UsbDevice?) {
                device?.let {
                    if (isUvcDevice(it)) {
                        usbMonitor?.requestPermission(it)
                    }
                }
                enumerateCameras()
            }

            override fun onConnect(device: UsbDevice?, ctrlBlock: USBMonitor.UsbControlBlock?, createNew: Boolean) {
                enumerateCameras()
            }

            override fun onDisconnect(device: UsbDevice?, ctrlBlock: USBMonitor.UsbControlBlock?) {
                stopUvcCamera()
                enumerateCameras()
            }

            override fun onDettach(device: UsbDevice?) {
                enumerateCameras()
            }

            override fun onCancel(device: UsbDevice?) {
            }
        })

        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        registerReceiver(usbReceiver, filter)
    }

    private fun isUvcDevice(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == 14) {
                return true
            }
        }
        return false
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    enumerateCameras()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    enumerateCameras()
                }
            }
        }
    }

    private fun startUvcCamera(device: UsbDevice) {
        try {
            if (!surfaceAvailable || currentSurface == null) {
                pendingUvcDevice = device
                runOnUiThread {
                    status.text = "Waiting for surface..."
                    uvcTextureView.visibility = android.view.View.VISIBLE
                    uvcTextureView.requestLayout()
                }
                return
            }

            if (!usbMonitor!!.hasPermission(device)) {
                usbMonitor?.requestPermission(device)
                return
            }

            val ctrlBlock = usbMonitor?.openDevice(device)
            if (ctrlBlock == null) {
                runOnUiThread {
                    status.text = "Failed to open USB camera"
                }
                return
            }

            uvcCamera = UVCCamera()
            uvcCamera?.open(ctrlBlock)

            val formatsToTry = listOf(
                Triple(UVCCamera.FRAME_FORMAT_MJPEG, 640, 480),
                Triple(UVCCamera.FRAME_FORMAT_MJPEG, 1280, 720),
                Triple(UVCCamera.FRAME_FORMAT_YUYV, 640, 480),
                Triple(UVCCamera.FRAME_FORMAT_MJPEG, 320, 240)
            )

            var formatSet = false
            for ((format, width, height) in formatsToTry) {
                try {
                    uvcCamera?.setPreviewSize(width, height, 1, 30, format, 1.5f)
                    currentUvcFormat = format
                    formatSet = true
                    break
                } catch (e: Exception) {
                    // Try next format
                }
            }

            if (!formatSet) {
                uvcCamera?.close()
                uvcCamera = null
                return
            }

            try {
                uvcCamera?.setBrightness(128)
                uvcCamera?.setContrast(128)
                uvcCamera?.setSaturation(180)
                uvcCamera?.setSharpness(128)
                uvcCamera?.setGamma(100)
            } catch (e: Exception) {
                // Color settings not critical
            }

            // START UNIVERSAL BUTTON MONITORING
            startUniversalButtonMonitoring(device)

            isUvcCameraInitialized = true
            previewStarted = false
            fpsFrameCount = 0
            fpsStartTime = System.currentTimeMillis()

            runOnUiThread {
                status.text = "Initializing camera..."
            }

            startUvcPreview()

        } catch (e: Exception) {
            runOnUiThread {
                status.text = "Camera error: ${e.message}"
            }
        }
    }

    private fun startUniversalButtonMonitoring(device: UsbDevice) {
        try {
            // Reload settings in case they changed
            loadButtonSettings()

            // Stop any existing parser
            hidParser?.stop()

            // Create new parser with callback
            hidParser = UniversalHidParser(this) { buttonData ->
                handleButtonPress(buttonData)
            }

            // Start monitoring
            hidParser?.start(device)

            Log.d("BUTTON", "Universal button monitoring started for device: ${device.productName}")
            runOnUiThread {
                Toast.makeText(this, "Button detection active", Toast.LENGTH_SHORT).show()
            }

        } catch (e: Exception) {
            Log.e("BUTTON", "Failed to start universal button monitoring: ${e.message}", e)
        }
    }

    private fun handleButtonPress(buttonData: ByteArray) {
        val currentTime = System.currentTimeMillis()

        // Log for debugging
        val hexString = buttonData.joinToString(" ") { "%02X".format(it) }
        Log.d("BUTTON_RAW", "Data: $hexString")

        // Test mode logging
        if (isTestMode) {
            logToTestMode(hexString)
        }

        // Detect button type
        val buttonType = detectButtonType(buttonData)

        when (buttonType) {
            ButtonType.CAPTURE -> {
                // Debounce check
                if (currentTime - lastButtonPressTime < buttonDebounceMs) {
                    Log.d("BUTTON", "Debounced - too soon")
                    return
                }
                lastButtonPressTime = currentTime

                if (isLongPressEnabled) {
                    handleLongPressCapture(buttonData)
                } else {
                    handleSimpleCapture()
                }
            }
            ButtonType.LIGHT -> {
                handleLightButton(buttonData)
            }
            ButtonType.UNKNOWN -> {
                Log.d("BUTTON", "Unknown button pattern: $hexString")
                if (isTestMode) {
                    runOnUiThread {
                        Toast.makeText(this, "Unknown: $hexString", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun logToTestMode(hexString: String) {
        val timestamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.getDefault())
            .format(java.util.Date())

        Log.d("TEST_MODE", "[$timestamp] $hexString")

        // You can broadcast this to SettingsActivity if it's open
        val intent = Intent("com.ram.orais.BUTTON_TEST_DATA")
        intent.putExtra("timestamp", timestamp)
        intent.putExtra("data", hexString)
        sendBroadcast(intent)
    }

    private fun detectButtonType(data: ByteArray): ButtonType {
        if (data.isEmpty()) return ButtonType.UNKNOWN

        // Check custom patterns first
        if (!customCapturePattern.isNullOrBlank() &&
            SettingsActivity.matchesPattern(data, customCapturePattern!!)) {
            return ButtonType.CAPTURE
        }

        if (!customLightPattern.isNullOrBlank() &&
            SettingsActivity.matchesPattern(data, customLightPattern!!)) {
            return ButtonType.LIGHT
        }

        // Default pattern detection
        val isCapturePattern = when {
            // Pattern 1: First byte is 0x01
            data[0] == 0x01.toByte() && data.size <= 4 -> true
            // Pattern 2: First byte non-zero, rest zeros
            data[0] != 0.toByte() && data.drop(1).all { it == 0.toByte() } -> true
            // Pattern 3: Single byte, non-zero
            data.size == 1 && data[0] != 0.toByte() -> true
            // Pattern 4: Button press (any non-zero in first 2 bytes)
            data.size >= 2 && (data[0] != 0.toByte() || data[1] != 0.toByte()) && data.count { it != 0.toByte() } <= 2 -> true
            else -> false
        }

        val isLightPattern = when {
            // Pattern 1: Different byte position
            data.size > 1 && data[0] == 0.toByte() && data[1] != 0.toByte() -> true
            // Pattern 2: Multiple non-zero bytes (continuous control)
            data.count { it != 0.toByte() } > 2 -> true
            // Pattern 3: High frequency (light dimming)
            false -> false
            else -> false
        }

        return when {
            isCapturePattern && !isLightPattern -> ButtonType.CAPTURE
            isLightPattern -> ButtonType.LIGHT
            else -> ButtonType.UNKNOWN
        }
    }
    private fun handleSimpleCapture() {
        mainHandler.post {
            runOnUiThread {
                Toast.makeText(this@MainActivity, "📸 Capturing...", Toast.LENGTH_SHORT).show()
            }
            takePhoto(withBoxes = false)
        }
    }
    private fun handleLongPressCapture(buttonData: ByteArray) {
        // Check if button is pressed (non-zero) or released (all zeros)
        val isPressed = buttonData.any { it != 0.toByte() }

        if (isPressed) {
            // Button pressed - start long press timer
            if (longPressHandler == null) {
                longPressHandler = Handler(Looper.getMainLooper())
            }

            longPressRunnable?.let { longPressHandler?.removeCallbacks(it) }

            longPressRunnable = Runnable {
                // Long press detected - start video (if supported)
                Log.d("BUTTON", "Long press detected")
                mainHandler.post {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "🎥 Long press (video not supported for UVC)", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            longPressRunnable?.let { longPressHandler?.postDelayed(it, longPressThresholdMs) }

        } else {
            // Button released
            longPressRunnable?.let { longPressHandler?.removeCallbacks(it) }

            // Take photo on release (short press)
            mainHandler.post {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "📸 Capturing...", Toast.LENGTH_SHORT).show()
                }
                takePhoto(withBoxes = false)
            }
        }
    }

    private fun handleLightButton(buttonData: ByteArray) {
        Log.d("LIGHT", "Light button data: ${buttonData.joinToString(" ") { "%02X".format(it) }}")

        // Extract light level if available
        val lightLevel = if (buttonData.size > 1) buttonData[1].toInt() and 0xFF else 128

        // Send light control command
        hidParser?.controlLight(buttonData)

        mainHandler.post {
            Toast.makeText(this@MainActivity, "💡 Light: $lightLevel", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startUvcPreview() {
        try {
            if (!isUvcCameraInitialized || uvcCamera == null) {
                return
            }

            currentSurface?.let { surface ->
                uvcCamera?.setPreviewDisplay(surface)
                uvcCamera?.startPreview()

                previewStarted = true
                isUvcCameraActive = true

                runOnUiThread {
                    previewView.visibility = android.view.View.GONE
                    uvcTextureView.visibility = android.view.View.VISIBLE
                    status.text = "Intraoral Camera Active"
                    Toast.makeText(this, "Camera ready", Toast.LENGTH_SHORT).show()
                }

            }

        } catch (e: Exception) {
            runOnUiThread {
                status.text = "Preview error: ${e.message}"
            }
        }
    }

    private fun stopUvcCamera() {
        try {
            hidParser?.stop()
            hidParser = null
            longPressHandler?.removeCallbacksAndMessages(null)

            uvcCamera?.stopPreview()
            uvcCamera?.close()
            uvcCamera?.destroy()
            uvcCamera = null

            isUvcCameraActive = false
            isUvcCameraInitialized = false
            previewStarted = false
            pendingUvcDevice = null
            currentFps = 0f
            fpsFrameCount = 0

            runOnUiThread {
                previewView.visibility = android.view.View.VISIBLE
                uvcTextureView.visibility = android.view.View.GONE
                overlay.clear()
                status.text = "UVC Camera Disconnected"
            }

        } catch (e: Exception) {
            Log.e("UVC", "Error stopping camera: ${e.message}")
        }
    }

    private fun processUvcFrame(bitmap: Bitmap?) {
        bitmap ?: return
        if (!modelLoaded || interpreter == null) return

        try {
            val imageProcessor = ImageProcessor.Builder()
                .add(ResizeOp(inputSize, inputSize, ResizeOp.ResizeMethod.BILINEAR))
                .add(NormalizeOp(0f, 255f))
                .build()

            val tensorImage = TensorImage.fromBitmap(bitmap)
            val processedImage = imageProcessor.process(tensorImage)
            val outputArray = Array(1) { Array(300) { FloatArray(6) } }

            interpreter?.run(processedImage.buffer, outputArray)
            val detections = processDetections(outputArray[0], processedImage.width, processedImage.height)
            lastDetections = detections

            runOnUiThread {
                overlay.setDetections(detections, processedImage.width, processedImage.height, previewView.scaleType, CameraSelector.LENS_FACING_BACK)
                updateDebugText(detections)
            }
        } catch (e: Exception) {
            Log.e("FRAME", "Error processing frame: ${e.message}")
        }
    }

    private fun updateDebugText(detections: List<DetectionBox>) {
        val sb = StringBuilder()

        sb.append("Detections: ${detections.size}\n")

        if (detections.isEmpty()) {
            sb.append("No issues detected")
        } else {
            sb.append("\n")
            for ((index, detection) in detections.withIndex()) {
                val confidence = (detection.score * 100).toInt()
                sb.append("${index + 1}. ${detection.label} ($confidence%)\n")
            }
        }

        debugText.text = sb.toString().trim()
    }

    private fun updateDebugTextWithFps() {
        if (isUvcCameraActive) {
            runOnUiThread {
                val sb = StringBuilder()
                sb.append("Detections: ${lastDetections.size}\n")

                if (lastDetections.isEmpty()) {
                    sb.append("No issues detected")
                } else {
                    sb.append("\n")
                    for ((index, detection) in lastDetections.withIndex()) {
                        val confidence = (detection.score * 100).toInt()
                        sb.append("${index + 1}. ${detection.label} ($confidence%)\n")
                    }
                }

                debugText.text = sb.toString().trim()
            }
        }
    }

    private fun updateToggleButton() {
        if (isLiveDetectionEnabled) {
            btnToggleDetection.text = "Live: ON"
            btnToggleDetection.setIconTintResource(android.R.color.holo_green_light)
        } else {
            btnToggleDetection.text = "Live: OFF"
            btnToggleDetection.setIconTintResource(android.R.color.holo_red_light)
            overlay.clear()
            debugText.text = "Detection OFF"
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            captureKeyCode -> {
                runOnUiThread {
                    Toast.makeText(this, "📸 Capturing...", Toast.LENGTH_SHORT).show()
                }
                mainHandler.post {
                    takePhoto(withBoxes = false)
                }
                return true
            }
            lightKeyCode -> {
                toggleLight()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun toggleLight() {
        Toast.makeText(this, "Light button pressed", Toast.LENGTH_SHORT).show()
    }

    private fun updateKeyMappings() {
        captureKeyCode = sharedPreferences.getInt("capture_key", KeyEvent.KEYCODE_VOLUME_UP)
        lightKeyCode = sharedPreferences.getInt("light_key", KeyEvent.KEYCODE_VOLUME_DOWN)
    }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (allPermissionsGranted()) {
            mainHandler.postDelayed({ setupCameras() }, 1000)
        } else {
            Toast.makeText(this, "Permissions not granted.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupCameras() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
                enumerateCameras()
                if (availableCameras.isNotEmpty()) {
                    val firstRegularCamera = availableCameras.firstOrNull { !it.isUvc }
                    if (firstRegularCamera != null) {
                        startCamera(firstRegularCamera.id)
                    } else if (availableCameras.isNotEmpty()) {
                        switchToNextCamera()
                    }
                } else {
                    Toast.makeText(this, "No cameras found", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e("CAMERA", "Error setting up cameras", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun enumerateCameras() {
        availableCameras.clear()
        uvcDeviceMap.clear()

        usbMonitor?.deviceList?.forEach { device ->
            if (isUvcDevice(device)) {
                val cameraId = "uvc_${device.deviceId}"
                availableCameras.add(
                    CameraInfo(
                        id = cameraId,
                        name = device.productName ?: "USB Intraoral Camera",
                        isExternal = true,
                        lensFacing = CameraSelector.LENS_FACING_BACK,
                        isUvc = true
                    )
                )
                uvcDeviceMap[cameraId] = device
            }
        }

        cameraProvider?.let { provider ->
            provider.availableCameraInfos.forEach { cameraInfo ->
                try {
                    val camera2Info = androidx.camera.camera2.interop.Camera2CameraInfo.from(cameraInfo)
                    val cameraId = camera2Info.cameraId
                    val lensFacing = cameraInfo.lensFacing ?: CameraSelector.LENS_FACING_BACK
                    val name = if (lensFacing == CameraSelector.LENS_FACING_FRONT) "Front Camera" else "Back Camera"

                    availableCameras.add(CameraInfo(cameraId, name, false, lensFacing, false))
                } catch (e: Exception) {
                    Log.e("CAMERA", "Error processing camera", e)
                }
            }
        }

        updateSwitchButton()
    }

    private fun switchToNextCamera() {
        if (availableCameras.isEmpty()) {
            Toast.makeText(this, "No cameras available", Toast.LENGTH_SHORT).show()
            return
        }

        currentCameraIndex = (currentCameraIndex + 1) % availableCameras.size
        val nextCamera = availableCameras[currentCameraIndex]

        runOnUiThread {
            status.text = "Switching to ${nextCamera.name}..."
        }

        if (nextCamera.isUvc) {
            stopRegularCamera()
            val device = uvcDeviceMap[nextCamera.id]
            if (device != null) {
                if (usbMonitor?.hasPermission(device) == true) {
                    runOnUiThread {
                        uvcTextureView.visibility = android.view.View.VISIBLE
                        uvcTextureView.requestLayout()
                    }
                    startUvcCamera(device)
                } else {
                    usbMonitor?.requestPermission(device)
                }
            }
        } else {
            stopUvcCamera()
            startCamera(nextCamera.id)
        }
    }

    private fun stopRegularCamera() {
        try {
            cameraProvider?.unbindAll()
        } catch (e: Exception) {
            Log.e("CAMERA", "Error stopping regular camera", e)
        }
    }

    private fun updateSwitchButton() {
        runOnUiThread {
            btnSwitch.text = if (availableCameras.size > 1) {
                "Switch (${availableCameras.size})"
            } else {
                "Switch"
            }
            btnSwitch.isEnabled = availableCameras.size > 1
        }
    }

    private fun startCamera(cameraId: String) {
        currentCameraId = cameraId
        cameraProvider?.let { provider ->
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            val cameraSelector = try {
                CameraSelector.Builder()
                    .addCameraFilter { cameraInfoList ->
                        cameraInfoList.filter { cameraInfo ->
                            try {
                                val camera2Info = androidx.camera.camera2.interop.Camera2CameraInfo.from(cameraInfo)
                                camera2Info.cameraId == cameraId
                            } catch (e: Exception) {
                                false
                            }
                        }
                    }
                    .build()
            } catch (e: Exception) {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            val currentCamera = availableCameras.find { it.id == cameraId }
            val isFrontCamera = currentCamera?.lensFacing == CameraSelector.LENS_FACING_FRONT

            imageCapture = ImageCapture.Builder()
                .setTargetRotation(windowManager.defaultDisplay.rotation)
                .build()

            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.HIGHEST))
                .build()

            videoCapture = VideoCapture.Builder(recorder)
                .setMirrorMode(if (isFrontCamera) MirrorMode.MIRROR_MODE_ON else MirrorMode.MIRROR_MODE_OFF)
                .build()

            val imageAnalyzer = ImageAnalysis.Builder()
                .setTargetResolution(AndroidSize(inputSize, inputSize))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor, ::analyzeImage)
                }

            try {
                provider.unbindAll()
                val camera = provider.bindToLifecycle(this, cameraSelector, preview, imageCapture, videoCapture, imageAnalyzer)

                runOnUiThread {
                    previewView.visibility = android.view.View.VISIBLE
                    uvcTextureView.visibility = android.view.View.GONE
                    val cameraName = if (camera.cameraInfo.lensFacing == CameraSelector.LENS_FACING_FRONT) "Front Camera" else "Back Camera"
                    status.text = "$cameraName Active"
                }

            } catch (e: Exception) {
                Log.e("CAMERA", "Camera binding failed", e)
                runOnUiThread {
                    status.text = "Camera failed: ${e.message}"
                }
            }
        }
    }

    @SuppressLint("UnsafeOptInUsageError")
    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun analyzeImage(imageProxy: ImageProxy) {
        frameCounter++
        if (frameCounter % processEveryNthFrame != 0) {
            imageProxy.close()
            return
        }

        if (!modelLoaded || interpreter == null) {
            imageProxy.close()
            return
        }

        if (!isLiveDetectionEnabled) {
            runOnUiThread {
                overlay.clear()
                debugText.text = "Detection OFF"
            }
            imageProxy.close()
            return
        }

        if (isProcessingFrame.get()) {
            imageProxy.close()
            return
        }

        isProcessingFrame.set(true)

        try {
            val rotationDegrees = imageProxy.imageInfo.rotationDegrees
            val image = imageProxy.image ?: run {
                imageProxy.close()
                isProcessingFrame.set(false)
                return
            }

            val imageProcessor = ImageProcessor.Builder()
                .add(Rot90Op(-rotationDegrees / 90))
                .add(ResizeOp(inputSize, inputSize, ResizeOp.ResizeMethod.BILINEAR))
                .add(NormalizeOp(0f, 255f))
                .build()

            val tensorImage = TensorImage.fromBitmap(imageProxy.toBitmap())
            val processedImage = imageProcessor.process(tensorImage)
            val outputArray = Array(1) { Array(300) { FloatArray(6) } }

            interpreter?.run(processedImage.buffer, outputArray)
            val detections = processDetections(outputArray[0], processedImage.width, processedImage.height)
            lastDetections = detections

            val currentCamera = availableCameras.find { it.id == currentCameraId }
            val lensFacing = currentCamera?.lensFacing ?: CameraSelector.LENS_FACING_BACK

            runOnUiThread {
                overlay.setDetections(detections, processedImage.width, processedImage.height, previewView.scaleType, lensFacing)
                updateDebugText(detections)
            }
        } catch (e: Exception) {
            Log.e("ANALYSIS", "Error analyzing image", e)
        } finally {
            imageProxy.close()
            isProcessingFrame.set(false)
        }
    }

    private fun processDetections(output: Array<FloatArray>, imageWidth: Int, imageHeight: Int): List<DetectionBox> {
        val rawBoxes = mutableListOf<DetectionBox>()
        for (detection in output) {
            val confidence = detection[4]
            if (confidence < confThreshold) continue

            val classId = detection[5].toInt()
            if (classId < 0 || classId >= numClasses) continue

            val x1 = detection[0] * imageWidth
            val y1 = detection[1] * imageHeight
            val x2 = detection[2] * imageWidth
            val y2 = detection[3] * imageHeight

            val finalX1 = minOf(x1, x2).coerceIn(0f, imageWidth.toFloat())
            val finalY1 = minOf(y1, y2).coerceIn(0f, imageHeight.toFloat())
            val finalX2 = maxOf(x1, x2).coerceIn(0f, imageWidth.toFloat())
            val finalY2 = maxOf(y1, y2).coerceIn(0f, imageHeight.toFloat())

            if (finalX2 > finalX1 && finalY2 > finalY1) {
                val rect = RectF(finalX1, finalY1, finalX2, finalY2)
                rawBoxes.add(DetectionBox(rect, classNames[classId], confidence))
            }
        }
        return nms(rawBoxes)
    }

    private fun nms(boxes: List<DetectionBox>): List<DetectionBox> {
        if (boxes.isEmpty()) return emptyList()
        val sortedBoxes = boxes.sortedByDescending { it.score }
        val selectedBoxes = mutableListOf<DetectionBox>()

        for (boxA in sortedBoxes) {
            var shouldAdd = true
            for (boxB in selectedBoxes) {
                if (iou(boxA.rect, boxB.rect) > iouThreshold) {
                    shouldAdd = false
                    break
                }
            }
            if (shouldAdd) selectedBoxes.add(boxA)
        }
        return selectedBoxes
    }

    private fun iou(rectA: RectF, rectB: RectF): Float {
        val intersectionLeft = max(rectA.left, rectB.left)
        val intersectionTop = max(rectA.top, rectB.top)
        val intersectionRight = min(rectA.right, rectB.right)
        val intersectionBottom = min(rectA.bottom, rectB.bottom)

        val intersectionWidth = max(0f, intersectionRight - intersectionLeft)
        val intersectionHeight = max(0f, intersectionBottom - intersectionTop)
        val intersectionArea = intersectionWidth * intersectionHeight

        val areaA = (rectA.right - rectA.left) * (rectA.bottom - rectA.top)
        val areaB = (rectB.right - rectB.left) * (rectB.bottom - rectB.top)
        val unionArea = areaA + areaB - intersectionArea

        return if (unionArea > 0) intersectionArea / unionArea else 0f
    }

    private fun loadModel() {
        try {
            val fileDescriptor = assets.openFd(modelFileName)
            val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
            val fileChannel = inputStream.channel
            val startOffset = fileDescriptor.startOffset
            val declaredLength = fileDescriptor.declaredLength

            val mappedByteBuffer = fileChannel.map(FileChannel.MapMode.READ_ONLY, startOffset, declaredLength)
            val options = Interpreter.Options().apply {
                setNumThreads(4)
            }

            interpreter = Interpreter(mappedByteBuffer, options)
            modelLoaded = true

            runOnUiThread {
                status.text = "Model loaded successfully"
            }
        } catch (e: Exception) {
            modelLoaded = false
            Log.e("MODEL", "Model load failed", e)
            runOnUiThread {
                status.text = "Model load failed: ${e.message}"
            }
        }
    }

    private fun takePhoto(withBoxes: Boolean) {
        if (isUvcCameraActive) {
            takeUvcPhoto(withBoxes)
            return
        }

        val name = if (withBoxes) "IMG_${System.currentTimeMillis()}_annotated.jpg" else "IMG_${System.currentTimeMillis()}.jpg"
        val file = File(mediaFolder, name)
        val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()

        val currentCamera = availableCameras.find { it.id == currentCameraId }
        val isFrontCamera = currentCamera?.lensFacing == CameraSelector.LENS_FACING_FRONT

        imageCapture.takePicture(outputOptions, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                try {
                    var bitmap = BitmapFactory.decodeFile(file.absolutePath)
                    val exif = ExifInterface(file.absolutePath)
                    val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)

                    bitmap = when (orientation) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> rotateBitmap(bitmap, 90f)
                        ExifInterface.ORIENTATION_ROTATE_180 -> rotateBitmap(bitmap, 180f)
                        ExifInterface.ORIENTATION_ROTATE_270 -> rotateBitmap(bitmap, 270f)
                        else -> bitmap
                    }

                    if (isFrontCamera) {
                        bitmap = flipBitmapHorizontally(bitmap)
                    }

                    if (withBoxes) {
                        val mutableBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                        val canvas = Canvas(mutableBitmap)
                        val detections = overlay.getDetectionBoxes()
                        val scaleX = mutableBitmap.width.toFloat() / inputSize
                        val scaleY = mutableBitmap.height.toFloat() / inputSize

                        val scaledDetections = if (isFrontCamera) {
                            detections.map { detection ->
                                val flippedLeft = mutableBitmap.width - (detection.rect.right * scaleX)
                                val flippedRight = mutableBitmap.width - (detection.rect.left * scaleX)
                                val scaledRect = RectF(
                                    flippedLeft,
                                    detection.rect.top * scaleY,
                                    flippedRight,
                                    detection.rect.bottom * scaleY
                                )
                                DetectionBox(scaledRect, detection.label, detection.score)
                            }
                        } else {
                            detections.map { detection ->
                                val scaledRect = RectF(
                                    detection.rect.left * scaleX,
                                    detection.rect.top * scaleY,
                                    detection.rect.right * scaleX,
                                    detection.rect.bottom * scaleY
                                )
                                DetectionBox(scaledRect, detection.label, detection.score)
                            }
                        }

                        drawDetections(canvas, scaledDetections)
                        FileOutputStream(file).use { out ->
                            mutableBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                        }
                        bitmap.recycle()
                        mutableBitmap.recycle()
                    } else {
                        FileOutputStream(file).use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                        }
                        bitmap.recycle()
                    }

                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Error processing photo: ${e.message}", Toast.LENGTH_SHORT).show()
                }

                MediaScannerConnection.scanFile(this@MainActivity, arrayOf(file.toString()), arrayOf("image/jpeg"), null)
                Toast.makeText(this@MainActivity, "Photo saved", Toast.LENGTH_SHORT).show()
            }

            override fun onError(exc: ImageCaptureException) {
                Toast.makeText(this@MainActivity, "Photo failed: ${exc.message}", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun takeUvcPhoto(withBoxes: Boolean) {
        try {
            if (!isUvcCameraActive || !previewStarted) {
                runOnUiThread {
                    Toast.makeText(this, "Camera not ready", Toast.LENGTH_SHORT).show()
                }
                return
            }

            val bitmap = uvcTextureView.bitmap

            if (bitmap == null) {
                runOnUiThread {
                    Toast.makeText(this, "Failed to capture image", Toast.LENGTH_SHORT).show()
                }
                return
            }

            val timestamp = System.currentTimeMillis()
            val name = if (withBoxes) {
                "IMG_${timestamp}_annotated.jpg"
            } else {
                "IMG_${timestamp}.jpg"
            }

            val file = File(mediaFolder, name)

            if (withBoxes && lastDetections.isNotEmpty()) {
                val mutableBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                val canvas = Canvas(mutableBitmap)

                val scaleX = mutableBitmap.width.toFloat() / inputSize
                val scaleY = mutableBitmap.height.toFloat() / inputSize

                val scaledDetections = lastDetections.map { detection ->
                    val scaledRect = RectF(
                        detection.rect.left * scaleX,
                        detection.rect.top * scaleY,
                        detection.rect.right * scaleX,
                        detection.rect.bottom * scaleY
                    )
                    DetectionBox(scaledRect, detection.label, detection.score)
                }

                drawDetections(canvas, scaledDetections)
                FileOutputStream(file).use { out ->
                    mutableBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                }
                mutableBitmap.recycle()
            } else {
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                }
            }

            bitmap.recycle()

            MediaScannerConnection.scanFile(
                this,
                arrayOf(file.toString()),
                arrayOf("image/jpeg"),
                null
            )

            runOnUiThread {
                val message = if (withBoxes && lastDetections.isNotEmpty()) {
                    "Photo saved with ${lastDetections.size} detection(s)"
                } else {
                    "Photo saved"
                }
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }

        } catch (e: Exception) {
            Log.e("PHOTO", "Error: ${e.message}")
            runOnUiThread {
                Toast.makeText(this, "Error saving photo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix()
        matrix.postRotate(degrees)
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun flipBitmapHorizontally(bitmap: Bitmap): Bitmap {
        val matrix = Matrix()
        matrix.preScale(-1f, 1f)
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun drawDetections(canvas: Canvas, boxes: List<DetectionBox>) {
        val paintBox = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 12f
            isAntiAlias = true
        }

        val paintText = Paint().apply {
            color = Color.WHITE
            textSize = 50f
            isAntiAlias = true
        }

        val paintTextBg = Paint().apply {
            style = Paint.Style.FILL
            isAntiAlias = true
        }

        for (box in boxes) {
            paintBox.color = if (box.label == "Normal") Color.GREEN else Color.RED
            paintTextBg.color = if (box.label == "Normal") Color.argb(180, 0, 100, 0) else Color.argb(180, 100, 0, 0)

            canvas.drawRect(box.rect, paintBox)
            val label = "${box.label}: ${String.format("%.2f", box.score)}"
            val textHeight = paintText.fontSpacing
            val rectTop = max(box.rect.top, textHeight)

            canvas.drawRect(box.rect.left, rectTop - textHeight, box.rect.left + paintText.measureText(label) + 16f, rectTop, paintTextBg)
            canvas.drawText(label, box.rect.left + 8f, rectTop - 8f, paintText)
        }
    }
    @SuppressLint("MissingPermission")
    private fun toggleVideo() {
        if (isUvcCameraActive) {
            Toast.makeText(this, "Video recording not supported for UVC camera", Toast.LENGTH_SHORT).show()
            return
        }

        if (recording != null) {
            recording?.stop()
            recording = null
            Toast.makeText(this, "Video saved", Toast.LENGTH_SHORT).show()
        } else {
            val name = "VID_${System.currentTimeMillis()}.mp4"
            val file = File(mediaFolder, name)

            val recorder = videoCapture?.output as? Recorder
            if (recorder != null) {
                val outputOptions = FileOutputOptions.Builder(file).build()

                recording = if (allPermissionsGranted()) {
                    recorder.prepareRecording(this, outputOptions).withAudioEnabled().start(
                        ContextCompat.getMainExecutor(this)
                    ) { event ->
                        when (event) {
                            is VideoRecordEvent.Start -> {
                                Toast.makeText(this@MainActivity, "Recording...", Toast.LENGTH_SHORT).show()
                            }
                            is VideoRecordEvent.Finalize -> {
                                if (!event.hasError()) {
                                    MediaScannerConnection.scanFile(this@MainActivity, arrayOf(file.toString()), null, null)
                                    Toast.makeText(this@MainActivity, "Video saved", Toast.LENGTH_SHORT).show()
                                } else {
                                    recording?.close()
                                    recording = null
                                    Toast.makeText(this@MainActivity, "Video error: ${event.cause}", Toast.LENGTH_SHORT).show()
                                }
                            }
                            else -> {}
                        }
                    }
                } else {
                    recorder.prepareRecording(this, outputOptions).start(
                        ContextCompat.getMainExecutor(this)
                    ) { event ->
                        when (event) {
                            is VideoRecordEvent.Start -> {
                                Toast.makeText(this@MainActivity, "Recording...", Toast.LENGTH_SHORT).show()
                            }
                            is VideoRecordEvent.Finalize -> {
                                if (!event.hasError()) {
                                    MediaScannerConnection.scanFile(this@MainActivity, arrayOf(file.toString()), null, null)
                                    Toast.makeText(this@MainActivity, "Video saved", Toast.LENGTH_SHORT).show()
                                } else {
                                    recording?.close()
                                    recording = null
                                    Toast.makeText(this@MainActivity, "Video error: ${event.cause}", Toast.LENGTH_SHORT).show()
                                }
                            }
                            else -> {}
                        }
                    }
                }
            } else {
                Toast.makeText(this, "Video recording not available", Toast.LENGTH_SHORT).show()
            }
        }
    }
    private fun openGallery() {
        val intent = Intent(this, GalleryActivity::class.java)
        intent.putExtra("folder", mediaFolder.absolutePath)
        startActivity(intent)
    }

    override fun onResume() {
        super.onResume()
        usbMonitor?.register()
        updateKeyMappings()
        loadButtonSettings()
    }

    override fun onPause() {
        super.onPause()
        usbMonitor?.unregister()
    }

    override fun onDestroy() {
        super.onDestroy()

        try {
            unregisterReceiver(usbReceiver)
        } catch (e: Exception) {
            Log.e("LIFECYCLE", "Error unregistering receiver", e)
        }

        fpsUpdateHandler.removeCallbacksAndMessages(null)
        longPressHandler?.removeCallbacksAndMessages(null)
        hidParser?.stop()
        stopUvcCamera()
        usbMonitor?.destroy()
        cameraExecutor.shutdown()
        uvcFrameExecutor.shutdown()
        interpreter?.close()
    }

    companion object {
        private val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
    }
}

data class DetectionBox(val rect: RectF, val label: String, val score: Float)