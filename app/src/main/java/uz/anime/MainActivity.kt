package uz.anime

import android.Manifest
import android.app.AlertDialog
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.media3.effect.Media3Effect
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private lateinit var info: TextView
    private lateinit var recordButton: Button
    private lateinit var videoCapture: VideoCapture<Recorder>
    private lateinit var memory: Memory
    private var recording: Recording? = null
    private var sample: Sample? = null
    private var steady = 0
    private var asking = false
    private var lastAsk = 0L
    private val analysisThread = Executors.newSingleThreadExecutor()

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (granted(Manifest.permission.CAMERA)) startCamera() else info.text = "Kameraga ruxsat kerak"
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        memory = Memory(this)
        preview = PreviewView(this)
        info = TextView(this).apply {
            setTextColor(Color.WHITE); setBackgroundColor(0x99000000.toInt())
            textSize = 16f; setPadding(32, 80, 32, 24)
        }
        recordButton = Button(this).apply { text = "Yozish"; setOnClickListener { toggleRecording() } }
        val teach = Button(this).apply { text = "O‘rgatish"; setOnClickListener { ask() } }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER; setPadding(0, 0, 0, 80); addView(recordButton); addView(teach)
        }
        val mark = TextView(this).apply { text = "＋"; textSize = 40f; setTextColor(Color.WHITE) }
        setContentView(FrameLayout(this).apply {
            addView(preview)
            addView(mark, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(info, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        })
        permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        val main = ContextCompat.getMainExecutor(this)
        future.addListener({
            val view = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
            videoCapture = VideoCapture.withOutput(
                Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build())
            val analysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
            analysis.setAnalyzer(analysisThread) { image ->
                val s = image.use { describe(it) }
                runOnUiThread { onSample(s) }
            }
            // Bitta effekt ham ekranga, ham yozilayotgan videoga qo'llanadi
            val effect = Media3Effect(this, CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE, main) {
                info.text = "Effekt xatosi: ${it.message}"
            }
            effect.setEffects(listOf(AnimeEffect()))
            val group = UseCaseGroup.Builder().addUseCase(view).addUseCase(videoCapture)
                .addUseCase(analysis).addEffect(effect).build()
            future.get().unbindAll()
            future.get().bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, group)
        }, main)
    }

    private fun onSample(s: Sample) {
        steady = if (sample?.let { distance(it.features, s.features) < 0.12f } == true) steady + 1 else 0
        sample = s
        val name = memory.find(s)
        val light = when { s.light < 0.3f -> "soya / qorong‘i"; s.light > 0.65f -> "juda yorug‘"; else -> "o‘rtacha" }
        info.text = "Ko‘ryapman: ${name ?: "notanish"}\nYorug‘lik: $light"
        // Notanish narsa ~3 soniya qimirlamasa, o'zi so'raydi
        if (name == null && steady > 90 && recording == null &&
            System.currentTimeMillis() - lastAsk > 20000) ask()
    }

    private fun ask() {
        val s = sample ?: return
        if (asking) return
        asking = true
        val input = EditText(this).apply { hint = "Masalan: yuz, soch, daraxt" }
        AlertDialog.Builder(this).setTitle("Bu nima?").setView(input)
            .setPositiveButton("Eslab qol") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) memory.learn(name, s)
            }
            .setNegativeButton("Bekor", null)
            .setOnDismissListener { asking = false; lastAsk = System.currentTimeMillis() }
            .show()
    }

    private fun toggleRecording() {
        recording?.let { it.stop(); recording = null; return }
        if (!::videoCapture.isInitialized) return
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "anime_${System.currentTimeMillis()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/AnimeKamera")
        }
        val output = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values).build()
        var pending = videoCapture.output.prepareRecording(this, output)
        if (granted(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            if (event is VideoRecordEvent.Start) recordButton.text = "To‘xtatish"
            if (event is VideoRecordEvent.Finalize) {
                recording = null
                recordButton.text = "Yozish"
                Toast.makeText(this, if (event.hasError()) "Yozishda xato" else "Video saqlandi",
                    Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onDestroy() { super.onDestroy(); analysisThread.shutdown() }
}
