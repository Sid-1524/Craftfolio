package io.github.sid1524.craftfolio.pdfcraft

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A private camera for document scans. The parent owns the output and the scan session. */
class ScanCameraActivity : ComponentActivity() {
    companion object { const val OUTPUT = "scan_output" }

    private lateinit var preview: TextureView
    private lateinit var flashButton: TextView
    private lateinit var edgeOverlay: EdgeOverlay
    private lateinit var guide: TextView
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var previewRequest: CaptureRequest.Builder? = null
    private var sensorOrientation = 90
    private var previewSize: Size? = null
    private var flashAvailable = false
    private var flashOn = false
    private var focusMode = CaptureRequest.CONTROL_AF_MODE_OFF
    private var sensorRect: Rect? = null
    private var maxZoom = 1f
    private var zoom = 1f
    private lateinit var zoomSlider: SeekBar
    private var resumed = false
    private var forwardingReview = false
    private var captured = false
    private var opening = false
    private val capturing = AtomicBoolean(false)
    private var worker: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var detection: Job? = null
    private var previewGeneration = 0
    private val mainHandler = Handler(android.os.Looper.getMainLooper())

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openCamera() else {
            message(getString(R.string.scan_camera_permission))
            finish()
        }
    }
    private val review = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        setResult(result.resultCode, result.data)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        forwardingReview = savedInstanceState?.getBoolean("reviewing") == true
        captured = savedInstanceState?.getBoolean("captured") == true
        if (intent.getStringExtra(OUTPUT).isNullOrBlank()) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        buildUi()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun background(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }

    private fun label(text: String, size: Float = 16f) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = TextureView(this)
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        edgeOverlay = EdgeOverlay()
        root.addView(edgeOverlay, FrameLayout.LayoutParams(-1, -1))
        preview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) { openCamera() }
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                // TextureView resets this to the view's dimensions whenever it resizes.
                previewSize?.let { texture.setDefaultBufferSize(it.width, it.height) }
                previewGeneration++
                edgeOverlay.update(null)
            }
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { closeCamera(); return true }
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12)); setBackgroundColor(0x99000000.toInt())
        }
        val back = label(getString(R.string.common_back)).apply { contentDescription = getString(R.string.scan_camera_close); setOnClickListener { finish() } }
        top.addView(back, LinearLayout.LayoutParams(dp(64), dp(48)))
        top.addView(label(getString(R.string.scan_camera_title), 18f), LinearLayout.LayoutParams(0, dp(48), 1f))
        flashButton = label(getString(R.string.scan_camera_flash_off), 14f).apply {
            contentDescription = getString(R.string.scan_camera_turn_flash_on); setOnClickListener { toggleFlash() }; isEnabled = false
        }
        top.addView(flashButton, LinearLayout.LayoutParams(dp(80), dp(48)))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(22)); setBackgroundColor(0x99000000.toInt())
        }
        guide = label(getString(R.string.scan_camera_guide), 14f)
        bottom.addView(guide, LinearLayout.LayoutParams(-1, dp(32)))
        zoomSlider = SeekBar(this).apply {
            max = 100; progress = 0; isEnabled = false; contentDescription = getString(R.string.scan_camera_zoom)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) setZoom(1f + (maxZoom - 1f) * progress / 100f)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        bottom.addView(zoomSlider, LinearLayout.LayoutParams(dp(200), dp(40)))
        val shutter = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(4), 0xffb8ded7.toInt())
            }
            contentDescription = getString(R.string.scan_camera_capture_page); isClickable = true; isFocusable = true
            setOnClickListener { capture() }
        }
        bottom.addView(shutter, LinearLayout.LayoutParams(dp(72), dp(72)).apply { topMargin = dp(12) })
        bottom.addView(label(getString(R.string.scan_camera_capture), 14f), LinearLayout.LayoutParams(-1, dp(32)))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            top.setPadding(dp(16) + bars.left, dp(12) + bars.top, dp(16) + bars.right, dp(12))
            bottom.setPadding(dp(16) + bars.left, dp(12), dp(16) + bars.right, dp(22) + bars.bottom)
            insets
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (forwardingReview || isFinishing) return
        resumed = true
        worker = HandlerThread("scan-camera").also { it.start() }
        cameraHandler = Handler(worker!!.looper)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.CAMERA)
        } else if (preview.isAvailable) openCamera()
    }

    override fun onPause() {
        resumed = false
        capturing.set(false)
        detection?.cancel(); detection = null
        edgeOverlay.update(null)
        closeCamera()
        worker?.quitSafely()
        worker = null
        cameraHandler = null
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("reviewing", forwardingReview)
        outState.putBoolean("captured", captured)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (isFinishing && !captured && intent.getBooleanExtra("scan_direct_review", false)) {
            intent.getStringExtra(OUTPUT)?.let { File(it).delete() }
        }
        super.onDestroy()
    }

    private fun openCamera() {
        if (!resumed || !preview.isAvailable || opening || device != null ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        try {
            val manager = getSystemService(CameraManager::class.java)
            val id = manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: throw IllegalStateException("No rear camera is available")
            val info = manager.getCameraCharacteristics(id)
            val map = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: throw IllegalStateException("Camera cannot capture photos")
            val photos = map.getOutputSizes(ImageFormat.JPEG).orEmpty().filter { it.width > 0 && it.height > 0 }
            val photo = chooseScanPhotoSize(photos.map { it.width to it.height })?.let { Size(it.first, it.second) }
                ?: throw IllegalStateException("Camera cannot capture JPEG images")
            val targetRatio = photo.width.toFloat() / photo.height
            val sizes = map.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            val chosen = sizes.filter { it.width <= 1920 && it.height <= 1920 }
                .minByOrNull { kotlin.math.abs(it.width.toFloat() / it.height - targetRatio) * 10 + kotlin.math.abs(it.width - 1280) / 1280f }
                ?: sizes.firstOrNull() ?: throw IllegalStateException("Camera preview is unavailable")
            sensorOrientation = info.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            previewSize = chosen
            flashAvailable = info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val focusModes = info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
            focusMode = when {
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE in focusModes -> CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                CaptureRequest.CONTROL_AF_MODE_AUTO in focusModes -> CaptureRequest.CONTROL_AF_MODE_AUTO
                else -> CaptureRequest.CONTROL_AF_MODE_OFF
            }
            sensorRect = info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            maxZoom = (info.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f).coerceIn(1f, 5f)
            zoomSlider.isEnabled = maxZoom > 1.01f && sensorRect != null
            flashButton.isEnabled = flashAvailable
            flashButton.alpha = if (flashAvailable) 1f else .45f
            reader = ImageReader.newInstance(photo.width, photo.height, ImageFormat.JPEG, 2).apply {
                setOnImageAvailableListener({ source ->
                    val image = source.acquireNextImage() ?: return@setOnImageAvailableListener
                    val success = try {
                        image.use {
                            val bytes = ByteArray(it.planes[0].buffer.remaining())
                            it.planes[0].buffer.get(bytes)
                            File(requireNotNull(intent.getStringExtra(OUTPUT))).outputStream().use { out -> out.write(bytes) }
                        }
                        true
                    } catch (_: Exception) { false }
                    mainHandler.post {
                        if (success) {
                            captured = true
                            if (intent.getBooleanExtra("scan_direct_review", false)) {
                                forwardingReview = true
                                review.launch(Intent(this@ScanCameraActivity, MainActivity::class.java)
                                    .setAction("io.github.sid1524.craftfolio.SCAN_REVIEW")
                                    .putExtra(OUTPUT, intent.getStringExtra(OUTPUT)))
                                @Suppress("DEPRECATION")
                                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                            } else {
                                setResult(Activity.RESULT_OK); finish()
                                @Suppress("DEPRECATION")
                                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                            }
                        }
                        else { capturing.set(false); message(getString(R.string.scan_camera_save_failed)) }
                    }
                }, cameraHandler)
            }
            preview.surfaceTexture?.setDefaultBufferSize(chosen.width, chosen.height)
            // Keep the preview and the frame sampled for edge detection in the same coordinates.
            @Suppress("DEPRECATION")
            val rotation = when (windowManager.defaultDisplay.rotation) {
                Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0
            }
            val frameRatio = displayedPreviewAspect(chosen.width, chosen.height, sensorOrientation, rotation)
            val parent = preview.parent as View
            val width = minOf(parent.width, (parent.height * frameRatio).toInt()).coerceAtLeast(1)
            val height = (width / frameRatio).toInt().coerceAtLeast(1)
            preview.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.CENTER)
            opening = true
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    opening = false
                    if (!resumed || !preview.isAvailable) { camera.close(); return }
                    device = camera
                    startPreview(camera)
                }
                override fun onDisconnected(camera: CameraDevice) { opening = false; camera.close(); device = null; message(getString(R.string.scan_camera_disconnected)); finish() }
                override fun onError(camera: CameraDevice, error: Int) { opening = false; camera.close(); device = null; message(getString(R.string.scan_camera_open_failed)); finish() }
            }, mainHandler)
        } catch (_: Exception) {
            opening = false
            closeCamera()
            message(getString(R.string.scan_camera_device_failed))
            finish()
        }
    }

    @Suppress("DEPRECATION")
    private fun startPreview(camera: CameraDevice) {
        try {
            val surface = Surface(requireNotNull(preview.surfaceTexture))
            previewSurface = surface
            val imageSurface = requireNotNull(reader).surface
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AF_MODE, focusMode)
            }
            previewRequest = builder
            camera.createCaptureSession(listOf(surface, imageSurface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(configured: CameraCaptureSession) {
                    if (!resumed || device !== camera) { configured.close(); return }
                    session = configured
                    try { configured.setRepeatingRequest(builder.build(), null, cameraHandler); startEdgeDetection() }
                    catch (_: CameraAccessException) { message(getString(R.string.scan_camera_preview_failed)); finish() }
                }
                override fun onConfigureFailed(configured: CameraCaptureSession) { message(getString(R.string.scan_camera_preview_unavailable)); finish() }
            }, mainHandler)
        } catch (_: Exception) { message(getString(R.string.scan_camera_preview_unavailable)); finish() }
    }

    private fun toggleFlash() {
        if (!flashAvailable) return
        val builder = previewRequest ?: return
        val active = session ?: return
        flashOn = !flashOn
        try {
            builder.set(CaptureRequest.FLASH_MODE, if (flashOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
            active.setRepeatingRequest(builder.build(), null, cameraHandler)
            flashButton.text = getString(if (flashOn) R.string.scan_camera_flash_on else R.string.scan_camera_flash_off)
            flashButton.contentDescription = getString(if (flashOn) R.string.scan_camera_turn_flash_off else R.string.scan_camera_turn_flash_on)
        } catch (_: Exception) { flashOn = false; message(getString(R.string.scan_camera_flash_unavailable)) }
    }

    private fun zoomCrop(): Rect? {
        val rect = sensorRect ?: return null
        val width = (rect.width() / zoom).toInt()
        val height = (rect.height() / zoom).toInt()
        return Rect(rect.centerX() - width / 2, rect.centerY() - height / 2,
            rect.centerX() - width / 2 + width, rect.centerY() - height / 2 + height)
    }

    private fun setZoom(value: Float) {
        zoom = value.coerceIn(1f, maxZoom)
        previewGeneration++
        edgeOverlay.update(null)
        val builder = previewRequest ?: return
        val active = session ?: return
        try {
            builder.set(CaptureRequest.SCALER_CROP_REGION, zoomCrop())
            active.setRepeatingRequest(builder.build(), null, cameraHandler)
        } catch (_: Exception) { message(getString(R.string.scan_camera_zoom_unavailable)) }
    }

    @Suppress("DEPRECATION")
    private fun capture() {
        val camera = device ?: return
        val active = session ?: return
        val viewSurface = previewSurface ?: return
        if (reader?.surface == null) return
        if (!capturing.compareAndSet(false, true)) return
        guide.text = getString(R.string.scan_camera_focusing)
        val started = AtomicBoolean(false)
        val takeWhenReady = {
            if (started.compareAndSet(false, true) && resumed && device === camera && session === active) {
                captureFocused(camera, active)
            }
        }
        if (focusMode == CaptureRequest.CONTROL_AF_MODE_OFF) {
            takeWhenReady()
            return
        }
        try {
            val focus = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(viewSurface)
                set(CaptureRequest.CONTROL_AF_MODE, focusMode)
                set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                zoomCrop()?.let { set(CaptureRequest.SCALER_CROP_REGION, it) }
                if (flashOn) set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
            }
            val callback = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    val state = result.get(CaptureResult.CONTROL_AF_STATE)
                    if (state == null || state == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED || state == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED) {
                        mainHandler.post { takeWhenReady() }
                    }
                }
                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: android.hardware.camera2.CaptureFailure) {
                    mainHandler.post { takeWhenReady() }
                }
            }
            previewRequest?.let { active.setRepeatingRequest(it.build(), callback, cameraHandler) }
            active.capture(focus.build(), callback, cameraHandler)
            // A camera may not report a lock; never leave the shutter stuck waiting for one.
            mainHandler.postDelayed({ takeWhenReady() }, 1200)
        } catch (_: Exception) { takeWhenReady() }
    }

    @Suppress("DEPRECATION")
    private fun captureFocused(camera: CameraDevice, active: CameraCaptureSession) {
        val imageSurface = reader?.surface ?: run { capturing.set(false); return }
        guide.text = getString(R.string.scan_camera_capturing)
        try {
            val rotation = when (windowManager.defaultDisplay.rotation) {
                Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0
            }
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(imageSurface)
                set(CaptureRequest.CONTROL_AF_MODE, focusMode)
                set(CaptureRequest.JPEG_ORIENTATION, (sensorOrientation - rotation + 360) % 360)
                set(CaptureRequest.JPEG_QUALITY, 97.toByte())
                zoomCrop()?.let { set(CaptureRequest.SCALER_CROP_REGION, it) }
                if (flashOn) set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
            }
            active.capture(request.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: android.hardware.camera2.CaptureFailure) {
                    capturing.set(false); mainHandler.post { guide.text = getString(R.string.scan_camera_guide); message(getString(R.string.scan_camera_capture_failed)) }
                }
            }, cameraHandler)
        } catch (_: Exception) { capturing.set(false); guide.text = getString(R.string.scan_camera_guide); message(getString(R.string.scan_camera_capture_failed)) }
    }

    private fun closeCamera() {
        session?.close(); session = null
        device?.close(); device = null
        reader?.close(); reader = null
        previewSurface?.release(); previewSurface = null
        previewRequest = null
        opening = false
    }

    /** Sample only a small preview frame at a time; the existing offline detector runs off UI. */
    private fun startEdgeDetection() {
        if (detection?.isActive == true) return
        detection = lifecycleScope.launch {
            val engine = (application as? PdfcraftApplication)?.engine?.await()?.getOrNull() ?: return@launch
            while (isActive && resumed) {
                if (preview.isAvailable && preview.width > 0 && preview.height > 0 && !capturing.get()) {
                    val generation = previewGeneration
                    val width = 320
                    val height = (width.toFloat() * preview.height / preview.width).toInt().coerceIn(1, 640)
                    val bitmap = runCatching { preview.getBitmap(width, height) }.getOrNull()
                    if (bitmap != null) {
                        val file = File(cacheDir, "scan-edge-${System.nanoTime()}.jpg")
                        val corners = try {
                            withContext(Dispatchers.IO) {
                                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                            }
                            val found = engine.tool("photo_find_document", mapOf("path" to file.absolutePath))
                            found.optJSONArray("corners")?.takeIf { found.optBoolean("found") && it.length() == 8 }
                                ?.let { a -> FloatArray(8) { a.optDouble(it).toFloat().coerceIn(0f, 1f) } }
                        } catch (_: Exception) { null }
                        finally { bitmap.recycle(); file.delete() }
                        if (resumed && generation == previewGeneration && !capturing.get()) {
                            edgeOverlay.update(corners)
                            guide.text = getString(if (corners == null) R.string.scan_camera_guide else R.string.scan_camera_edges_found)
                        }
                    }
                }
                delay(900)
            }
        }
    }

    private inner class EdgeOverlay : View(this@ScanCameraActivity) {
        private var corners: FloatArray? = null
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x5533d8be; style = Paint.Style.FILL }
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xff66f3d7.toInt(); style = Paint.Style.STROKE; strokeWidth = dp(3).toFloat(); strokeJoin = Paint.Join.ROUND
        }
        fun update(next: FloatArray?) {
            val old = corners
            corners = if (next != null && old != null) FloatArray(8) { old[it] * .4f + next[it] * .6f } else next
            invalidate()
        }
        override fun onDraw(canvas: Canvas) {
            val points = corners ?: return
            val path = Path()
            for (i in 0 until 4) {
                val x = preview.left + points[2 * i] * preview.width
                val y = preview.top + points[2 * i + 1] * preview.height
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            canvas.drawPath(path, fill); canvas.drawPath(path, outline)
        }
    }

    private fun message(text: String) = android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()
}
