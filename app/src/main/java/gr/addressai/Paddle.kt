package gr.addressai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.*
import gr.addressai.engine.Rows
import gr.addressai.engine.Word
import java.nio.FloatBuffer
import kotlin.math.*

/** PaddleOCR PP-OCRv5 (mobile detector + Greek recogniser) on the phone with ONNX Runtime. */
class Paddle(context: Context) : AutoCloseable {
    data class Result(val text: String, val confidence: Int, val lines: Int)

    private val env = OrtEnvironment.getEnvironment()
    private val detector: OrtSession
    private val recognizer: OrtSession
    private val letters: List<String>

    init {
        fun bytes(name: String) = context.assets.open("paddle/$name").use { it.readBytes() }
        detector = env.createSession(bytes("det.onnx"))
        recognizer = env.createSession(bytes("rec.onnx"))
        letters = String(bytes("dict.txt"), Charsets.UTF_8).split("\n")
    }

    override fun close() { detector.close(); recognizer.close() }

    fun read(image: Bitmap): Result {
        val words = detect(image).mapNotNull { quad ->
            val line = straighten(image, quad) ?: return@mapNotNull null
            // receipt "double height" letters are very narrow: also try a widened copy, keep the surer one
            val best = listOf(1f, 1.6f).map { recognize(line, it) }.maxBy { it.second }
            line.recycle()
            if (best.first.isBlank() || best.second < 0.5f) return@mapNotNull null
            val xs = listOf(quad[0], quad[2], quad[4], quad[6])
            val ys = listOf(quad[1], quad[3], quad[5], quad[7])
            Word(best.first.trim(), xs.min().toInt(), ys.min().toInt(), xs.max().toInt(), ys.max().toInt(), best.second * 100)
        }
        val confidence = if (words.isEmpty()) 0 else Rows.sure(words).toInt()
        return Result(Rows.build(words), confidence, words.size)
    }

    /** NCHW, blue-green-red, as PaddleOCR was trained. */
    private fun tensor(bitmap: Bitmap, mean: FloatArray, std: FloatArray): OnnxTensor {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        val data = FloatArray(3 * w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            data[i] = ((p and 255) / 255f - mean[0]) / std[0]
            data[w * h + i] = ((p shr 8 and 255) / 255f - mean[1]) / std[1]
            data[2 * w * h + i] = ((p shr 16 and 255) / 255f - mean[2]) / std[2]
        }
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, h.toLong(), w.toLong()))
    }

    /** Text line boxes as four corners (x,y clockwise from top left), tilted if the text is tilted. */
    private fun detect(image: Bitmap): List<FloatArray> {
        val scale = min(1f, 1600f / max(image.width, image.height))
        val w = max(32, (image.width * scale / 32).roundToInt() * 32)
        val h = max(32, (image.height * scale / 32).roundToInt() * 32)
        val resized = Bitmap.createScaledBitmap(image, w, h, true)
        val map = FloatArray(w * h)
        tensor(resized, floatArrayOf(0.485f, 0.456f, 0.406f), floatArrayOf(0.229f, 0.224f, 0.225f)).use { input ->
            detector.run(mapOf(detector.inputNames.first() to input)).use { out ->
                (out[0] as OnnxTensor).floatBuffer.get(map)
            }
        }
        if (resized !== image) resized.recycle()
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        val boxes = mutableListOf<FloatArray>()
        for (start in map.indices) {
            if (seen[start] || map[start] <= 0.3f) continue
            var top = 0
            val points = mutableListOf<Int>()
            var total = 0.0
            stack[top++] = start; seen[start] = true
            while (top > 0) {
                val p = stack[--top]
                points += p; total += map[p]
                val x = p % w
                for (n in intArrayOf(if (x > 0) p - 1 else -1, if (x < w - 1) p + 1 else -1, p - w, p + w)) {
                    if (n >= 0 && n < w * h && !seen[n] && map[n] > 0.3f) { seen[n] = true; stack[top++] = n }
                }
            }
            if (points.size < 12 || total / points.size < 0.6) continue
            // direction of the line from the spread of its pixels
            val cx = points.sumOf { (it % w).toDouble() } / points.size
            val cy = points.sumOf { (it / w).toDouble() } / points.size
            var xx = 0.0; var yy = 0.0; var xy = 0.0
            for (p in points) { val dx = p % w - cx; val dy = p / w - cy; xx += dx * dx; yy += dy * dy; xy += dx * dy }
            var angle = 0.5 * atan2(2 * xy, xx - yy)
            if (xx < 2 * yy || abs(angle) > PI / 6) angle = 0.0
            val c = cos(angle); val s = sin(angle)
            var u0 = 1e9; var u1 = -1e9; var v0 = 1e9; var v1 = -1e9
            for (p in points) {
                val dx = p % w - cx; val dy = p / w - cy
                val u = dx * c + dy * s; val v = -dx * s + dy * c
                u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
            }
            val bw = u1 - u0 + 1; val bh = v1 - v0 + 1
            if (bh < 4) continue
            val grow = bw * bh * 1.6 / (2 * (bw + bh))
            u0 -= grow; u1 += grow; v0 -= grow; v1 += grow
            val quad = FloatArray(8)
            listOf(u0 to v0, u1 to v0, u1 to v1, u0 to v1).forEachIndexed { i, (u, v) ->
                quad[2 * i] = ((cx + u * c - v * s) * image.width / w).toFloat().coerceIn(0f, image.width - 1f)
                quad[2 * i + 1] = ((cy + u * s + v * c) * image.height / h).toFloat().coerceIn(0f, image.height - 1f)
            }
            boxes += quad
        }
        return boxes.take(120)
    }

    /** Cuts one line out and removes its tilt. */
    private fun straighten(image: Bitmap, q: FloatArray): Bitmap? {
        val w = hypot(q[2] - q[0], q[3] - q[1]).toInt()
        val h = hypot(q[6] - q[0], q[7] - q[1]).toInt()
        if (w < 4 || h < 4) return null
        val matrix = Matrix()
        val target = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())
        if (!matrix.setPolyToPoly(q, 0, target, 0, 4)) return null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(image, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    private fun recognize(line: Bitmap, widen: Float): Pair<String, Float> {
        val width = ceil(48f * widen * line.width / line.height).toInt().coerceIn(16, 1600)
        val resized = Bitmap.createScaledBitmap(line, width, 48, true)
        val half = floatArrayOf(0.5f, 0.5f, 0.5f)
        try {
            tensor(resized, half, half).use { input ->
                recognizer.run(mapOf(recognizer.inputNames.first() to input)).use { out ->
                    val output = out[0] as OnnxTensor
                    val steps = output.info.shape[1].toInt()
                    val classes = output.info.shape[2].toInt()
                    check(classes == letters.size + 2) { "Dictionary does not fit the model: $classes / ${letters.size}" }
                    val scores = output.floatBuffer
                    val text = StringBuilder()
                    var previous = 0
                    var sum = 0f
                    var count = 0
                    for (t in 0 until steps) {
                        var best = 0
                        var value = scores.get(t * classes)
                        for (k in 1 until classes) {
                            val v = scores.get(t * classes + k)
                            if (v > value) { value = v; best = k }
                        }
                        // class 0 is "nothing", the last one is the space
                        if (best != 0 && best != previous) {
                            text.append(if (best == classes - 1) " " else letters[best - 1])
                            sum += value; count++
                        }
                        previous = best
                    }
                    return text.toString() to (if (count == 0) 0f else sum / count)
                }
            }
        } finally {
            if (resized !== line) resized.recycle()
        }
    }
}
