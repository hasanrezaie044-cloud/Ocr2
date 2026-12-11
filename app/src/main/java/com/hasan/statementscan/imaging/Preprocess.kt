package com.hasan.statementscan.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.roundToInt

object Preprocess {
    /**
     * Contrast stretch (1st..95th luminance percentile -> 0..255, lifts shaded paper)
     * + edge-preserving 3x3 denoise. Returns a new bitmap.
     */
    fun enhance(src: Bitmap, denoise: Boolean = true): Bitmap {
        val w = src.width
        val h = src.height
        var px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        val hist = IntArray(256)
        for (p in px) {
            val l = (((p shr 16) and 255) * 299 + ((p shr 8) and 255) * 587 + (p and 255) * 114) / 1000
            hist[l]++
        }
        val total = px.size
        fun percentile(q: Double): Int {
            val target = (total * q).toLong()
            var acc = 0L
            for (i in 0..255) { acc += hist[i]; if (acc >= target) return i }
            return 255
        }
        val lo = percentile(0.01)
        val hi = percentile(0.95)
        if (hi - lo >= 40) {
            val lut = IntArray(256) { v -> ((v - lo) * 255f / (hi - lo)).coerceIn(0f, 255f).roundToInt() }
            for (i in px.indices) {
                val p = px[i]
                val r = lut[(p shr 16) and 255]
                val g = lut[(p shr 8) and 255]
                val b = lut[p and 255]
                px[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        if (denoise && w > 2 && h > 2) px = denoise3x3(px, w, h)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun denoise3x3(px: IntArray, w: Int, h: Int): IntArray {
        val out = px.copyOf()
        val offs = intArrayOf(-w - 1, -w, -w + 1, -1, 0, 1, w - 1, w, w + 1)
        val wts = intArrayOf(1, 2, 1, 2, 4, 2, 1, 2, 1)
        val t = 14
        for (y in 1 until h - 1) {
            val base = y * w
            for (x in 1 until w - 1) {
                val i = base + x
                var r = 0; var g = 0; var b = 0
                for (k in 0 until 9) {
                    val p = px[i + offs[k]]
                    val wt = wts[k]
                    r += ((p shr 16) and 255) * wt
                    g += ((p shr 8) and 255) * wt
                    b += (p and 255) * wt
                }
                r = r shr 4; g = g shr 4; b = b shr 4
                val c = px[i]
                val cr = (c shr 16) and 255
                val cg = (c shr 8) and 255
                val cb = c and 255
                val nr = if (abs(r - cr) < t) r else cr
                val ng = if (abs(g - cg) < t) g else cg
                val nb = if (abs(b - cb) < t) b else cb
                out[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        return out
    }

    /** Variance of the Laplacian on a ~800px-wide grayscale copy; low value = blurry. */
    fun sharpness(src: Bitmap): Double {
        val scale = if (src.width > 800) 800f / src.width else 1f
        val small = if (scale < 1f) Bitmap.createScaledBitmap(src, 800, (src.height * scale).roundToInt().coerceAtLeast(3), true) else src
        val w = small.width
        val h = small.height
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()
        val gray = IntArray(w * h) { i ->
            val p = px[i]
            (((p shr 16) and 255) * 299 + ((p shr 8) and 255) * 587 + (p and 255) * 114) / 1000
        }
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val lap = gray[i - 1] + gray[i + 1] + gray[i - w] + gray[i + w] - 4 * gray[i]
            sum += lap
            sumSq += lap.toDouble() * lap
            n++
        }
        if (n == 0) return 0.0
        val mean = sum / n
        return sumSq / n - mean * mean
    }

    /** Heuristic threshold: below this the image is probably out of focus. */
    const val BLUR_THRESHOLD = 25.0
}
