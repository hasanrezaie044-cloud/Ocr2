package com.hasan.statementscan.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import com.hasan.statementscan.ocr.OcrException
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

object ImageIO {
    /** Decodes an image Uri (JPG/PNG/HEIC/...) honouring EXIF rotation, downscaled to [maxSide]. */
    fun decodeUri(ctx: Context, uri: Uri, maxSide: Int = 4200): Bitmap {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                val src = ImageDecoder.createSource(ctx.contentResolver, uri)
                return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val m = max(w, h)
                    if (m > maxSide) {
                        val r = maxSide.toFloat() / m
                        decoder.setTargetSize((w * r).roundToInt(), (h * r).roundToInt())
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: throw OcrException(OcrException.Kind.BAD_IMAGE, "تصویر خوانده نشد")
            val orientation = ctx.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
            val deg = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (deg == 0f) return bmp
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
            bmp.recycle()
            return rotated
        } catch (e: OcrException) {
            throw e
        } catch (e: Exception) {
            throw OcrException(OcrException.Kind.BAD_IMAGE, "خواندن تصویر ممکن نشد: ${e.message}", e)
        }
    }

    fun scaleToMax(bmp: Bitmap, maxSide: Int): Bitmap {
        val m = max(bmp.width, bmp.height)
        if (m <= maxSide) return bmp
        val r = maxSide.toFloat() / m
        return Bitmap.createScaledBitmap(bmp, (bmp.width * r).roundToInt(), (bmp.height * r).roundToInt(), true)
    }

    fun saveJpeg(bmp: Bitmap, file: File, quality: Int = 90) {
        file.parentFile?.mkdirs()
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    }

    /** JPEG (white background) as base64, below ~4.5 MB (API limit is 5 MB per image). */
    fun toJpegBase64(bmp: Bitmap, maxSide: Int, quality: Int): String {
        val scaled = scaleToMax(bmp, maxSide)
        var q = quality
        var bytes: ByteArray
        while (true) {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
            bytes = out.toByteArray()
            if (bytes.size <= 4_500_000 || q <= 50) break
            q -= 10
        }
        if (scaled !== bmp) scaled.recycle()
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun copyToCache(ctx: Context, uri: Uri, name: String = "input.pdf"): File {
        val f = File(ctx.cacheDir, name)
        ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            ?: throw OcrException(OcrException.Kind.BAD_IMAGE, "فایل خوانده نشد")
        return f
    }
}

/** PDF reader: every page is rendered to a Bitmap at [dpi] (default 300). */
class PdfDoc(file: File) : Closeable {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    val pageCount: Int get() = renderer.pageCount

    fun render(index: Int, dpi: Int = 300, maxSide: Int = 4200): Bitmap {
        val page = renderer.openPage(index)
        try {
            var scale = dpi / 72f
            val longest = max(page.width, page.height) * scale
            if (longest > maxSide) scale *= maxSide / longest
            val w = (page.width * scale).roundToInt().coerceAtLeast(1)
            val h = (page.height * scale).roundToInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        } finally {
            page.close()
        }
    }

    override fun close() {
        try { renderer.close() } catch (_: Exception) {}
        try { pfd.close() } catch (_: Exception) {}
    }
}
