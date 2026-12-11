package com.hasan.statementscan.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import com.hasan.statementscan.model.Statement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Offline engine: PaddleOCR (DB text detection + CTC recognition, Arabic/Persian dictionary)
 * running on ONNX Runtime Mobile. All pre/post-processing is plain Kotlin (no OpenCV).
 * Model files: see ModelStore / README.
 */
class PaddleOcrEngine(private val models: ModelStore) : OcrEngine, AutoCloseable {
    override val id = "paddle-onnx"

    private var env: OrtEnvironment? = null
    private var det: OrtSession? = null
    private var rec: OrtSession? = null
    private var charset: List<String> = emptyList()
    private var recHeight = 48
    private var recFixedWidth = -1

    /** PaddleOCR's Arabic recogniser emits characters in visual (left-to-right) order. */
    private val reverseVisualOrder = true

    @Synchronized
    private fun ensureLoaded() {
        if (det != null && rec != null) return
        val st = models.status()
        if (!st.allPresent) {
            throw OcrException(
                OcrException.Kind.MODEL_MISSING,
                "فایل‌های مدل آفلاین کامل نیست (${st.missing.joinToString()}). از تنظیمات وارد کنید یا README را ببینید."
            )
        }
        try {
            val e = OrtEnvironment.getEnvironment()
            val detS = e.createSession(models.readBytes(ModelStore.DET), OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) })
            val recS = e.createSession(models.readBytes(ModelStore.REC), OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) })

            val lines = models.readText(ModelStore.DICT).split('\n').map { it.trimEnd('\r') }.toMutableList()
            if (lines.isNotEmpty() && lines.last().isEmpty()) lines.removeAt(lines.size - 1)

            val inShape = (recS.inputInfo.values.first().info as TensorInfo).shape
            if (inShape.size >= 4) {
                if (inShape[2] > 0) recHeight = inShape[2].toInt()
                recFixedWidth = if (inShape[3] > 0) inShape[3].toInt() else -1
            }
            val classes = (recS.outputInfo.values.first().info as TensorInfo).shape.getOrNull(2) ?: -1L
            val withSpace = classes <= 0L || classes == (lines.size + 2).toLong()
            charset = buildList {
                add("") // CTC blank
                addAll(lines)
                if (withSpace) add(" ")
            }
            env = e; det = detS; rec = recS
        } catch (e: OcrException) {
            throw e
        } catch (e: Exception) {
            throw OcrException(OcrException.Kind.MODEL_MISSING, "بارگذاری مدل آفلاین ناموفق بود: ${e.message}", e)
        }
    }

    @Synchronized
    fun reset() {
        try { det?.close() } catch (_: Exception) {}
        try { rec?.close() } catch (_: Exception) {}
        det = null; rec = null
    }

    override fun close() = reset()

    override suspend fun recognize(
        page: Bitmap,
        pageIndex: Int,
        onProgress: (Float, String) -> Unit
    ): Statement = withContext(Dispatchers.Default) {
        onProgress(0.02f, "بارگذاری مدل آفلاین")
        ensureLoaded()
        val e = env!!
        onProgress(0.08f, "تشخیص نواحی متن")
        val boxes = detect(page, e, det!!)
        if (boxes.isEmpty()) return@withContext Statement(warnings = listOf("متنی تشخیص داده نشد"))

        val items = ArrayList<TextItem>(boxes.size)
        for ((i, b) in boxes.withIndex()) {
            currentCoroutineContext().ensureActive()
            val (text, conf) = recognizeBox(page, b, e, rec!!)
            if (text.isNotBlank()) items += TextItem(b, text, conf)
            if (i % 8 == 0) onProgress(0.1f + 0.85f * i / boxes.size, "خواندن متن ${i + 1} از ${boxes.size}")
        }
        onProgress(0.97f, "ساخت جدول")
        val st = TableBuilder.build(items)
        onProgress(1f, "پایان")
        st.copy(warnings = st.warnings + "خروجی موتور آفلاین تقریبی است؛ مقادیر را با تصویر مقایسه کنید.")
    }

    // ---------------------------------------------------------------- detection (DB)
    private fun detect(bmp: Bitmap, e: OrtEnvironment, s: OrtSession): List<Box> {
        val maxSide = 1600
        val ratio = min(1f, maxSide.toFloat() / max(bmp.width, bmp.height))
        val nw = max(32, ((bmp.width * ratio / 32f).roundToInt()) * 32)
        val nh = max(32, ((bmp.height * ratio / 32f).roundToInt()) * 32)
        val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
        val px = IntArray(nw * nh)
        scaled.getPixels(px, 0, nw, 0, 0, nw, nh)
        if (scaled !== bmp) scaled.recycle()

        val plane = nw * nh
        val data = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = px[i]
            val r = (p shr 16) and 255
            val g = (p shr 8) and 255
            val b = p and 255
            // BGR order with ImageNet mean/std (as PaddleOCR/RapidOCR do)
            data[i] = (b / 255f - 0.485f) / 0.229f
            data[plane + i] = (g / 255f - 0.456f) / 0.224f
            data[2 * plane + i] = (r / 255f - 0.406f) / 0.225f
        }

        val prob = FloatArray(plane)
        OnnxTensor.createTensor(e, FloatBuffer.wrap(data), longArrayOf(1, 3, nh.toLong(), nw.toLong())).use { t ->
            s.run(mapOf(s.inputNames.first() to t)).use { res ->
                val out = res[0] as OnnxTensor
                val fb = out.floatBuffer
                fb.rewind()
                fb.get(prob, 0, min(plane, fb.remaining()))
            }
        }

        val sx = bmp.width.toFloat() / nw
        val sy = bmp.height.toFloat() / nh
        val visited = BooleanArray(plane)
        val stack = IntArray(plane)
        val boxes = ArrayList<Box>()
        val thr = 0.3f
        for (start in 0 until plane) {
            if (visited[start] || prob[start] <= thr) continue
            var sp = 0
            stack[sp++] = start
            visited[start] = true
            var minX = Int.MAX_VALUE; var minY = Int.MAX_VALUE; var maxX = -1; var maxY = -1
            var area = 0
            var sumP = 0.0
            while (sp > 0) {
                val cur = stack[--sp]
                val x = cur % nw
                val y = cur / nw
                area++
                sumP += prob[cur]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (x > 0 && !visited[cur - 1] && prob[cur - 1] > thr) { visited[cur - 1] = true; stack[sp++] = cur - 1 }
                if (x < nw - 1 && !visited[cur + 1] && prob[cur + 1] > thr) { visited[cur + 1] = true; stack[sp++] = cur + 1 }
                if (y > 0 && !visited[cur - nw] && prob[cur - nw] > thr) { visited[cur - nw] = true; stack[sp++] = cur - nw }
                if (y < nh - 1 && !visited[cur + nw] && prob[cur + nw] > thr) { visited[cur + nw] = true; stack[sp++] = cur + nw }
            }
            if (area < 12 || sumP / area < 0.5) continue
            val w = (maxX - minX + 1).toFloat()
            val h = (maxY - minY + 1).toFloat()
            val d = (w * h * 1.6f) / (2f * (w + h)) // DB "unclip"
            val l = ((minX - d) * sx).coerceIn(0f, bmp.width - 1f)
            val t = ((minY - d) * sy).coerceIn(0f, bmp.height - 1f)
            val r = ((maxX + 1 + d) * sx).coerceIn(l + 1f, bmp.width.toFloat())
            val b = ((maxY + 1 + d) * sy).coerceIn(t + 1f, bmp.height.toFloat())
            if (r - l >= 3f && b - t >= 3f) boxes += Box(l, t, r, b)
        }
        return boxes
    }

    // ---------------------------------------------------------------- recognition (CTC)
    private fun recognizeBox(bmp: Bitmap, box: Box, e: OrtEnvironment, s: OrtSession): Pair<String, Float> {
        val l = box.l.toInt().coerceIn(0, bmp.width - 1)
        val t = box.t.toInt().coerceIn(0, bmp.height - 1)
        val w = (box.r.toInt() - l).coerceIn(1, bmp.width - l)
        val h = (box.b.toInt() - t).coerceIn(1, bmp.height - t)
        val crop = Bitmap.createBitmap(bmp, l, t, w, h)

        val H = recHeight
        val resizedW = max(8, ceil(H * w / h.toDouble()).toInt()).coerceAtMost(if (recFixedWidth > 0) recFixedWidth else 1600)
        val targetW = if (recFixedWidth > 0) recFixedWidth else resizedW
        val resized = Bitmap.createScaledBitmap(crop, resizedW, H, true)
        if (crop !== bmp) crop.recycle()
        val px = IntArray(resizedW * H)
        resized.getPixels(px, 0, resizedW, 0, 0, resizedW, H)
        resized.recycle()

        val plane = H * targetW
        val data = FloatArray(3 * plane) // zero padding on the right
        for (y in 0 until H) for (x in 0 until resizedW) {
            val p = px[y * resizedW + x]
            val idx = y * targetW + x
            data[idx] = (((p and 255) / 255f) - 0.5f) / 0.5f
            data[plane + idx] = ((((p shr 8) and 255) / 255f) - 0.5f) / 0.5f
            data[2 * plane + idx] = ((((p shr 16) and 255) / 255f) - 0.5f) / 0.5f
        }

        return OnnxTensor.createTensor(e, FloatBuffer.wrap(data), longArrayOf(1, 3, H.toLong(), targetW.toLong())).use { tensor ->
            s.run(mapOf(s.inputNames.first() to tensor)).use { res ->
                val out = res[0] as OnnxTensor
                val shape = out.info.shape
                val steps = shape[1].toInt()
                val classes = shape[2].toInt()
                val fb = out.floatBuffer
                val sb = StringBuilder()
                var last = 0
                var confSum = 0f
                var n = 0
                for (step in 0 until steps) {
                    var best = 0
                    var bp = -Float.MAX_VALUE
                    val base = step * classes
                    for (c in 0 until classes) {
                        val v = fb.get(base + c)
                        if (v > bp) { bp = v; best = c }
                    }
                    if (best != 0 && best != last && best < charset.size) {
                        sb.append(charset[best])
                        confSum += if (bp in 0f..1.0001f) min(bp, 1f) else 1f
                        n++
                    }
                    last = best
                }
                val text = if (reverseVisualOrder) VisualOrder.fix(sb.toString()) else sb.toString()
                text to (if (n == 0) 0f else confSum / n)
            }
        }
    }
}
