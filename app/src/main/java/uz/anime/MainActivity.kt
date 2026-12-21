package uz.anime

import android.content.ContentValues
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.MediaItem
import androidx.media3.effect.FrameDropEffect
import androidx.media3.transformer.*
import java.io.File

class MainActivity : ComponentActivity() {
    private lateinit var statusText: TextView
    private lateinit var pickButton: Button
    private lateinit var fpsGroup: RadioGroup
    private var transformer: Transformer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val progressHolder = ProgressHolder()

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) convertToAnime(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val title = TextView(this).apply {
            text = "Anime Video Konverter"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 40)
        }

        val fpsLabel = TextView(this).apply {
            text = "Kadr tezligini tanlang (FPS):"
            textSize = 16f
            setTextColor(Color.LTGRAY)
            setPadding(0, 0, 0, 16)
        }

        fpsGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER
            listOf(24 to "24 FPS (Anime)", 30 to "30 FPS (Silliq)").forEach { (fps, label) ->
                addView(RadioButton(this@MainActivity).apply {
                    id = fps
                    text = label
                    textSize = 16f
                    setTextColor(Color.WHITE)
                    isChecked = (fps == 24)
                    setPadding(16, 12, 32, 12)
                })
            }
        }

        pickButton = Button(this).apply {
            text = "Galereyadan video tanlash"
            textSize = 18f
            setPadding(48, 32, 48, 32)
            setOnClickListener { pickVideo.launch("video/*") }
        }

        statusText = TextView(this).apply {
            text = "Tayyor. Galereyadan istalgan videoni tanlang."
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(32, 48, 32, 0)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF121212.toInt())
            setPadding(48, 48, 48, 48)
            addView(title)
            addView(fpsLabel)
            addView(fpsGroup)
            addView(Space(this@MainActivity).apply { minimumHeight = 48 })
            addView(pickButton)
            addView(statusText)
        }
        setContentView(root)
    }

    private fun convertToAnime(inputUri: Uri) {
        val targetFps = fpsGroup.checkedRadioButtonId.takeIf { it > 0 }?.toFloat() ?: 24f
        val tempFile = File(cacheDir, "anime_temp_${System.currentTimeMillis()}.mp4")

        pickButton.isEnabled = false
        statusText.text = "Tayyorlanmoqda (0%)..."

        val effects = listOf(
            FrameDropEffect.createDefaultFrameDropEffect(targetFps),
            AnimeEffect()
        )
        val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
            .setEffects(Effects(emptyList(), effects))
            .build()

        transformer = Transformer.Builder(this)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacksAndMessages(null)
                    saveToGallery(tempFile)
                    pickButton.isEnabled = true
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacksAndMessages(null)
                    tempFile.delete()
                    pickButton.isEnabled = true
                    statusText.text = "Xatolik yuz berdi: ${exportException.message}"
                }
            })
            .build()

        transformer?.start(editedMediaItem, tempFile.absolutePath)
        trackProgress()
    }

    private fun trackProgress() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                val state = transformer?.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    statusText.text = "Anime uslubiga o‘tkazilmoqda: ${progressHolder.progress}%\nIltimos, ilovadan chiqmang..."
                }
                if (!pickButton.isEnabled) handler.postDelayed(this, 500)
            }
        }, 500)
    }

    private fun saveToGallery(tempFile: File) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "anime_${System.currentTimeMillis()}.mp4")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/AnimeKamera")
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.use { out ->
                tempFile.inputStream().use { input -> input.copyTo(out) }
            }
            tempFile.delete()
            statusText.text = "✅ Tayyor! Video galereyaga saqlandi:\nMovies / AnimeKamera"
            Toast.makeText(this, "Video saqlandi!", Toast.LENGTH_LONG).show()
        } else {
            statusText.text = "Faylni saqlashda xatolik."
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        transformer?.cancel()
    }
}
