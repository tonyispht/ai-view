package app.aiview

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor()

    private lateinit var preview: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var status: TextView
    private lateinit var speakButton: Button
    private lateinit var namesButton: Button
    private lateinit var speedButton: Button
    private lateinit var permissionButton: Button

    @Volatile private var minScore = 0.45f
    @Volatile private var manyNames = true   // 365 object types rather than 80
    @Volatile private var accurate = false
    @Volatile private var speakOn = false

    // Touched only by the camera thread.
    private var detector: Detector? = null
    private var loaded: Model? = null
    private val tracker = Tracker()
    private var frameMs = 0f

    // Touched only by the UI thread.
    private val announcer = Announcer()
    private var speaker: Speaker? = null
    private var cameraStarted = false

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else showNoCamera()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        minScore = prefs.getInt("minScore", 45) / 100f
        manyNames = prefs.getBoolean("manyNames", true)
        // Earlier versions stored a mode number: 0 was Fast, anything higher was a slower one.
        accurate = prefs.getBoolean("accurate", prefs.getInt("mode", 0) > 0)
        speakOn = prefs.getBoolean("speak", false)
        buildScreen()
        if (speakOn) startSpeaker()
        if (hasCamera()) startCamera() else askCamera.launch(Manifest.permission.CAMERA)
    }

    override fun onResume() {
        super.onResume()
        if (!cameraStarted && hasCamera()) startCamera()
    }

    override fun onPause() {
        super.onPause()
        speaker?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        speaker?.shutdown()
        worker.execute { detector?.close(); detector = null }
        worker.shutdown()
    }

    private fun hasCamera() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun showNoCamera() {
        status.text = "Camera permission is needed to see objects"
        permissionButton.visibility = View.VISIBLE
    }

    private fun startCamera() {
        cameraStarted = true
        permissionButton.visibility = View.GONE
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            // The view port is only known once the preview has been laid out.
            preview.post {
                if (isDestroyed) return@post
                try {
                    val provider = future.get()
                    val view = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(
                            ResolutionSelector.Builder().setResolutionStrategy(
                                ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                            ).build()
                        )
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()
                    analysis.setAnalyzer(worker, ::analyze)
                    // Sharing one view port makes the analysed crop match what is on screen.
                    val group = UseCaseGroup.Builder().addUseCase(view).addUseCase(analysis)
                    preview.viewPort?.let { group.setViewPort(it) }
                    provider.unbindAll()
                    val back = CameraSelector.DEFAULT_BACK_CAMERA
                    val camera = if (provider.hasCamera(back)) back else CameraSelector.DEFAULT_FRONT_CAMERA
                    provider.bindToLifecycle(this, camera, group.build())
                } catch (e: Exception) {
                    Log.e(TAG, "camera failed", e)
                    cameraStarted = false
                    status.text = "Could not open the camera: ${e.message}"
                }
            }
        }, mainExecutor)
    }

    private fun analyze(image: ImageProxy) {
        try {
            val start = SystemClock.elapsedRealtime()
            val want = model()
            if (detector == null || loaded != want) {
                detector?.close()
                detector = null
                runOnUiThread { overlay.show(emptyList()); status.text = "Loading model…" }
                detector = Detector(this, want.asset, want.labels)
                loaded = want
                tracker.reset()
                frameMs = 0f
            }
            val found = detector!!.detect(upright(image), minScore)
            // Positions are stamped with the capture-side clock so drawing can catch up.
            val tracks = tracker.update(found, start)
            val spent = (SystemClock.elapsedRealtime() - start).toFloat()
            frameMs = if (frameMs == 0f) spent else 0.9f * frameMs + 0.1f * spent
            val labels = tracks.map {
                // A track that was missed this frame is held where it was, not pushed further.
                val live = it.seenAt == start
                OverlayView.Label(
                    it.id, "${it.label} ${(it.score * 100).roundToInt()}%", if (live) it.box else it.predict(start),
                    if (live) it.vx else 0f, if (live) it.vy else 0f, start
                )
            }
            val names = tracks.map { it.id to it.label }
            val ms = frameMs.roundToInt()
            runOnUiThread { showResults(labels, names, ms) }
        } catch (e: Exception) {
            Log.e(TAG, "detection failed", e)
            runOnUiThread { status.text = "Detection error: ${e.message}" }
        } finally {
            image.close()
        }
    }

    /** Crops to the on-screen area and turns the frame the right way up. */
    private fun upright(image: ImageProxy): Bitmap {
        val raw = image.toBitmap()
        val crop = image.cropRect
        val turn = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(raw, crop.left, crop.top, crop.width(), crop.height(), turn, true)
    }

    private fun showResults(labels: List<OverlayView.Label>, names: List<Pair<Int, String>>, ms: Int) {
        if (isDestroyed) return
        overlay.show(labels)
        val count = if (labels.size == 1) "1 object" else "${labels.size} objects"
        status.text = "$count  •  $ms ms  •  offline"
        val voice = speaker
        if (speakOn && voice != null && voice.idle) {
            announcer.next(names, SystemClock.elapsedRealtime())?.let(voice::say)
        }
    }

    private fun startSpeaker() {
        speaker = Speaker(this) {
            runOnUiThread {
                Toast.makeText(
                    this, "No offline English voice found. Install a speech engine (for example RHVoice) " +
                        "and select it in Settings > Text-to-speech.", Toast.LENGTH_LONG
                ).show()
                speakOn = false
                updateButtons()
            }
        }
    }

    private fun toggleSpeech() {
        speakOn = !speakOn
        prefs.edit().putBoolean("speak", speakOn).apply()
        if (speakOn) {
            announcer.reset()
            if (speaker?.failed == true) { speaker?.shutdown(); speaker = null }
            if (speaker == null) startSpeaker()
        } else {
            speaker?.stop()
        }
        updateButtons()
    }

    private fun model() = when {
        manyNames && accurate -> Model("m_obj365.onnx", "labels365.txt")
        manyNames -> Model("s_obj365.onnx", "labels365.txt")
        accurate -> Model("m_obj2coco.onnx", "labels80.txt")
        else -> Model("s_obj2coco.onnx", "labels80.txt")
    }

    private fun toggleNames() {
        manyNames = !manyNames
        prefs.edit().putBoolean("manyNames", manyNames).apply()
        announcer.reset()
        updateButtons()
    }

    private fun toggleSpeed() {
        accurate = !accurate
        prefs.edit().putBoolean("accurate", accurate).apply()
        updateButtons()
    }

    private fun updateButtons() {
        speakButton.text = if (speakOn) "🔊 Speech on" else "🔇 Speech off"
        speakButton.background = pill(if (speakOn) 0xFF3DF5A6.toInt() else 0xCC222A33.toInt())
        speakButton.setTextColor(if (speakOn) Color.BLACK else Color.WHITE)
        namesButton.text = if (manyNames) "365 types" else "80 types"
        speedButton.text = if (accurate) "Accurate" else "Fast"
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private fun pill(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(24).toFloat() }

    private fun button(onClick: () -> Unit) = Button(this).apply {
        isAllCaps = false
        textSize = 15f
        setTextColor(Color.WHITE)
        background = pill(0xCC222A33.toInt())
        setOnClickListener { onClick() }
    }

    private fun buildScreen() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        overlay = OverlayView(this)
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        status = TextView(this).apply {
            text = "Starting…"
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = pill(0xAA000000.toInt())
        }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        permissionButton = button {
            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                askCamera.launch(Manifest.permission.CAMERA)
            } else {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
        }.apply { text = "Allow camera"; visibility = View.GONE }
        root.addView(permissionButton, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        val sliderText = TextView(this).apply { setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER }
        fun describe() { sliderText.text = "Show objects above ${(minScore * 100).roundToInt()}% confidence" }
        describe()
        val slider = SeekBar(this).apply {
            max = 60   // 25% to 85%
            progress = (minScore * 100).roundToInt() - 25
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    minScore = (value + 25) / 100f
                    prefs.edit().putInt("minScore", value + 25).apply()
                    describe()
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }
        speakButton = button { toggleSpeech() }
        namesButton = button { toggleNames() }
        speedButton = button { toggleSpeed() }
        val buttons = LinearLayout(this).apply {
            addView(speakButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
            addView(namesButton, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
            addView(speedButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
            setBackgroundColor(0x99000000.toInt())
            addView(sliderText)
            addView(slider, LinearLayout.LayoutParams(-1, dp(36)))
            addView(buttons)
        }
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        // Keep controls clear of the status bar, notch and navigation bar.
        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            run {
                (status.layoutParams as FrameLayout.LayoutParams).topMargin = insets.systemWindowInsetTop + dp(8)
                panel.setPadding(
                    dp(14) + insets.systemWindowInsetLeft, dp(10),
                    dp(14) + insets.systemWindowInsetRight, dp(12) + insets.systemWindowInsetBottom
                )
                status.requestLayout()
            }
            insets
        }
        setContentView(root)
        updateButtons()
    }

    private data class Model(val asset: String, val labels: String)

    private companion object {
        const val TAG = "AIView"
    }
}
