package ir.atieh.formocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

data class OcrPageResult(
    val text: String,
    val confidence: Int,
    val lines: List<String>
)

interface OcrEngine {
    fun recognize(bitmap: Bitmap): OcrPageResult
    fun initialize(): String
}

class PersianTesseractEngine(context: Context) : OcrEngine {
    private val appContext = context.applicationContext
    private val tessDataDir: File = File(appContext.filesDir, "tesseract")
    private val api = TessBaseAPI()
    private var initialized = false

    @Synchronized
    private fun ensureInitialized() {
        if (initialized) return
        val dataDir = File(tessDataDir, "tessdata")
        if (!dataDir.exists()) dataDir.mkdirs()
        val model = File(dataDir, "fas.traineddata")
        if (!model.exists() || model.length() < 500_000L) {
            val asset = runCatching { appContext.assets.open("tessdata/fas.traineddata") }
                .getOrElse { throw IllegalStateException("فایل مدل فارسی داخل APK نیست؛ بسته نصب ناقص است.", it) }
            asset.use { input -> model.outputStream().use { output -> input.copyTo(output) } }
        }
        check(model.length() >= 500_000L) { "فایل مدل فارسی ناقص است (${model.length()} بایت)." }
        check(api.init(tessDataDir.absolutePath, "fas")) {
            "مدل فارسی OCR بارگذاری نشد."
        }
        api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
        initialized = true
    }

    @Synchronized
    override fun initialize(): String {
        ensureInitialized()
        return "موتور فارسی آماده است؛ مدل ${File(tessDataDir, "tessdata/fas.traineddata").length() / 1024} کیلوبایت بارگذاری شد."
    }

    @Synchronized
    override fun recognize(bitmap: Bitmap): OcrPageResult {
        ensureInitialized()
        val prepared = enhanceForOcr(bitmap)
        try {
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setImage(prepared)
            var text = api.getUTF8Text().orEmpty()
            var confidence = api.meanConfidence()
            if (text.isBlank()) {
                api.clear()
                api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                api.setImage(prepared)
                text = api.getUTF8Text().orEmpty()
                confidence = api.meanConfidence()
            }
            return OcrPageResult(
                text = normalizePersian(text),
                confidence = confidence,
                lines = text.lineSequence().map(::normalizePersian)
                    .map(String::trim).filter(String::isNotEmpty).toList()
            )
        } finally {
            if (prepared !== bitmap) prepared.recycle()
            api.clear()
        }
    }

    @Synchronized
    fun close() {
        api.recycle()
        initialized = false
    }
}

fun enhanceForOcr(source: Bitmap): Bitmap {
    val width = source.width.coerceAtMost(2400)
    val scale = width.toFloat() / source.width
    val height = (source.height * scale).toInt().coerceAtLeast(1)
    val scaled = if (width != source.width) Bitmap.createScaledBitmap(source, width, height, true) else source
    val output = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val matrix = android.graphics.ColorMatrix().apply { setSaturation(0f) }
    paint.colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
    canvas.drawBitmap(scaled, 0f, 0f, paint)
    if (scaled !== source) scaled.recycle()
    return output
}

fun normalizePersian(input: String): String = buildString(input.length) {
    input.forEach { ch ->
        append(
            when (ch) {
                '٠' -> '0'; '١' -> '1'; '٢' -> '2'; '٣' -> '3'; '٤' -> '4'
                '٥' -> '5'; '٦' -> '6'; '٧' -> '7'; '٨' -> '8'; '٩' -> '9'
                '۰' -> '0'; '۱' -> '1'; '۲' -> '2'; '۳' -> '3'; '۴' -> '4'
                '۵' -> '5'; '۶' -> '6'; '۷' -> '7'; '۸' -> '8'; '۹' -> '9'
                'ي', 'ى' -> 'ی'
                'ك' -> 'ک'
                '\u0640' -> '\u0000'
                else -> ch
            }
        )
    }
}.replace("\u0000", "")

data class InvoiceRow(
    val row: Int,
    val date: String,
    val rawText: String,
    val km: Int?,
    val hours: Int?,
    val confidence: String
)

data class InvoiceTotals(val rowCount: Int, val totalKm: Int, val totalHours: Int)

fun parseInvoiceLines(lines: List<String>, pageConfidence: Int): Pair<List<InvoiceRow>, List<String>> {
    val warnings = mutableListOf<String>()
    val rows = lines.mapNotNull { line ->
        val date = Regex("(14\\d{2}/\\d{1,2}/\\d{1,2})").find(line)?.value ?: return@mapNotNull null
        val nums = Regex("\\d+").findAll(line.substringAfter(date)).mapNotNull { it.value.toIntOrNull() }.toList()
        val rowNo = Regex("^\\s*(\\d{1,3})").find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val km = nums.firstOrNull()
        val hours = nums.getOrNull(1)
        InvoiceRow(rowNo ?: 0, date, line, km, hours, if (pageConfidence >= 75) "high" else "low")
    }.sortedBy { it.row.takeIf { n -> n > 0 } ?: Int.MAX_VALUE }

    if (rows.isEmpty()) warnings += "هیچ ردیف دارای تاریخ شمسی شناسایی نشد؛ جدول را دستی بررسی کنید."
    val months = rows.map { it.date.substring(0, 7) }.distinct()
    if (months.size > 1) warnings += "تاریخ‌های استخراج‌شده در بیش از یک ماه هستند؛ ماه گزارش را بررسی کنید."
    if (rows.any { it.row == 0 }) warnings += "شماره بعضی ردیف‌ها از متن OCR قابل تشخیص نبود."
    val numbered = rows.map { it.row }.filter { it > 0 }
    if (numbered.isNotEmpty() && numbered != (numbered.min()..numbered.max()).toList()) {
        warnings += "شماره ردیف‌ها پیوسته نیست."
    }
    rows.filter { it.km != null && it.hours != null && it.hours > 0 && it.km > it.hours * 35 }
        .forEach { warnings += "ردیف ${it.row}: نسبت کیلومتر به ساعت غیرعادی است؛ بررسی شود." }
    return rows to warnings
}

fun calculateTotals(rows: List<InvoiceRow>) = InvoiceTotals(
    rowCount = rows.size,
    totalKm = rows.sumOf { it.km ?: 0 },
    totalHours = rows.sumOf { it.hours ?: 0 }
)
