package uz.anime

import android.content.Context
import androidx.camera.core.ImageProxy
import kotlin.math.abs

class Sample(val features: FloatArray, val light: Float)

/** Markazdagi kvadratdan rang gistogrammasi va yorug'likni oladi. */
fun describe(image: ImageProxy): Sample {
    val plane = image.planes[0]
    val side = minOf(image.width, image.height) / 3
    val bins = FloatArray(64)
    var light = 0f
    var n = 0
    for (y in (image.height - side) / 2 until (image.height + side) / 2 step 3)
        for (x in (image.width - side) / 2 until (image.width + side) / 2 step 3) {
            val p = y * plane.rowStride + x * plane.pixelStride
            val r = plane.buffer.get(p).toInt() and 255
            val g = plane.buffer.get(p + 1).toInt() and 255
            val b = plane.buffer.get(p + 2).toInt() and 255
            bins[r / 64 * 16 + g / 64 * 4 + b / 64]++
            light += (r + g + b) / 765f
            n++
        }
    for (i in bins.indices) bins[i] /= n
    return Sample(bins, light / n)
}

fun distance(a: FloatArray, b: FloatArray) = a.indices.sumOf { abs(a[it] - b[it]).toDouble() }.toFloat() / 2

class Memory(context: Context) {
    private val prefs = context.getSharedPreferences("memory", Context.MODE_PRIVATE)
    private val items = prefs.getStringSet("items", emptySet())!!.map { line ->
        val (name, values) = line.split("|")
        name to values.split(",").map(String::toFloat).toFloatArray()
    }.toMutableList()

    fun learn(name: String, s: Sample) {
        items.add(name.replace("|", " ") to s.features)
        prefs.edit().putStringSet("items",
            items.map { "${it.first}|${it.second.joinToString(",")}" }.toSet()).apply()
    }

    fun find(s: Sample): String? = items.minByOrNull { distance(it.second, s.features) }
        ?.takeIf { distance(it.second, s.features) < 0.35f }?.first
}
