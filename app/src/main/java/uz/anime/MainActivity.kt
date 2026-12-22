package uz.anime

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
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
    private lateinit var pickVideoButton: Button
    private lateinit var pickImageButton: Button
    private lateinit var fpsGroup: RadioGroup
    private var transformer: Transformer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val progressHolder = ProgressHolder()

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) convertVideoToAnime(uri)
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) convertImageToAnime(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val title = TextView(this).apply {
            text = "Anime Konverter"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 40)
        }

        val fpsLabel = TextView(this).apply {
            text = "Video kadr tezligi (FPS):"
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

        pickVideoButton = Button(this).apply {
            text = "Galereyadan video tanlash"
            textSize = 18f
            setPadding(48, 32, 48, 32)
            setOnClickListener { pickVideo.launch("video/*") }
        }

        pickImageButton = Button(this).apply {
            text = "Galereyadan rasm tanlash"
            textSize = 18f
            setPadding(48, 32, 48, 32)
            setOnClickListener { pickImage.launch("image/*") }
        }

        statusText = TextView(this).apply {
            text = "Tayyor. Galereyadan video yoki rasm tanlang."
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
            addView(Space(this@MainActivity).apply { minimumHeight = 40 })
            addView(pickVideoButton)
            addView(Space(this@MainActivity).apply { minimumHeight = 24 })
            addView(pickImageButton)
            addView(statusText)
        }
        setContentView(root)
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        pickVideoButton.isEnabled = enabled
        pickImageButton.isEnabled = enabled
    }
        private fun convertImageToAnime(inputUri: Uri) {
        setButtonsEnabled(false)
        statusText.text = "Rasm anime uslubiga o‘tkazilmoqda..."

        Thread {
            try {
                val rawBitmap = contentResolver.openInputStream(inputUri)?.use {
                    BitmapFactory.decodeStream(it)
                } ?: throw IllegalStateException("Rasmni ochib bo‘lmadi")

                val rotatedBitmap = fixOrientation(inputUri, rawBitmap)
                val scaledBitmap = limitSize(rotatedBitmap, 2048)
                val animeBitmap = AnimeEffect.processImage(scaledBitmap)

                val saved = saveImageToGallery(animeBitmap)

                if (rotatedBitmap !== rawBitmap) rawBitmap.recycle()
                if (scaledBitmap !== rotatedBitmap) rotatedBitmap.recycle()
                animeBitmap.recycle()

                runOnUiThread {
                    setButtonsEnabled(true)
                    if (saved) {
                        statusText.text = "Tayyor! Rasm galereyaga saqlandi: Pictures / AnimeKamera"
                        Toast.makeText(this, "Rasm saqlandi!", Toast.LENGTH_LONG).show()
                    } else {
                        statusText.text = "Rasmni saqlashda xatolik."
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setButtonsEnabled(true)
                    statusText.text = "Xatolik yuz berdi: ${e.message}"
                }
            }
        }.start()
    }

    private fun fixOrientation(uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun limitSize(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt(),
            (bitmap.height * ratio).toInt(),
            true
        )
    }

    private fun saveImageToGallery(bitmap: Bitmap): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "anime_${System.currentTimeMillis()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/AnimeKamera")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        return true
    }

    private fun convertVideoToAnime(inputUri: Uri) {
        val targetFps = fpsGroup.checkedRadioButtonId.takeIf { it > 0 }?.toFloat() ?: 24f
        val tempFile = File(cacheDir, "anime_temp_${System.currentTimeMillis()}.mp4")

        setButtonsEnabled(false)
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
                    saveVideoToGallery(tempFile)
                    setButtonsEnabled(true)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacksAndMessages(null)
                    tempFile.delete()
                    setButtonsEnabled(true)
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
                    statusText.text = "Anime uslubiga o‘tkazilmoqda: ${progressHolder.progress}%"
                }
                if (!pickVideoButton.isEnabled) handler.postDelayed(this, 500)
            }
        }, 500)
    }

    private fun saveVideoToGallery(tempFile: File) {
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
            statusText.text = "Tayyor! Video galereyaga saqlandi: Movies / AnimeKamera"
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
