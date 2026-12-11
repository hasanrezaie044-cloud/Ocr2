package com.hasan.statementscan.ocr

import com.hasan.statementscan.model.Confidence
import com.hasan.statementscan.model.Field
import com.hasan.statementscan.model.Header
import com.hasan.statementscan.model.Jalali
import com.hasan.statementscan.model.Normalizer
import com.hasan.statementscan.model.Row
import com.hasan.statementscan.model.Statement
import kotlin.math.abs

/** Plain rectangle (no android.graphics dependency, so it can be unit-tested on the JVM). */
data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    val cx get() = (l + r) / 2f
    val cy get() = (t + b) / 2f
    val h get() = b - t
}

data class TextItem(val box: Box, val text: String, val conf: Float)

/**
 * Turns OCR text boxes into a table: Y-clustering gives rows, X position inside the table
 * (right-to-left, fixed column fractions of this form) gives columns.
 */
object TableBuilder {
    /** Column widths as fractions of the table width, from the right edge (RTL). */
    val COLUMNS: List<Pair<Field, Double>> = listOf(
        Field.ROW to 0.043, Field.DATE to 0.1145, Field.ORIGIN to 0.137, Field.DESTINATION to 0.177,
        Field.KM to 0.054, Field.HOURS to 0.051, Field.HIGHWAY_TOLL to 0.084, Field.HOTEL to 0.105,
        Field.FOOD to 0.095, Field.TOLLS to 0.084, Field.SERIAL to 0.053
    )

    const val LOW_CONF = 0.85f

    private val headerWords = listOf("ردیف", "مبداء", "مبدا", "مقصد", "کیلومتر", "ساعات", "برزگراه", "بزرگراه")

    fun build(rawItems: List<TextItem>): Statement {
        val items = rawItems.map { it.copy(text = Normalizer.text(it.text)) }.filter { it.text.isNotEmpty() }
        if (items.isEmpty()) return Statement(warnings = listOf("هیچ متنی در تصویر تشخیص داده نشد"))

        val rows = clusterRows(items)
        val headerIdx = rows.indexOfLast { r -> r.any { i -> headerWords.any { w -> i.text.contains(w) } } }
        val headerRows = if (headerIdx >= 0) rows.subList(0, headerIdx + 1) else emptyList()
        val candidate = if (headerIdx >= 0) rows.drop(headerIdx + 1) else rows
        val dataRows = candidate.filter { it.size >= 4 }
        val warnings = mutableListOf<String>()
        if (dataRows.isEmpty()) {
            return Statement(parseHeader(headerRows), emptyList(), listOf("ردیف داده‌ای پیدا نشد"))
        }
        if (headerIdx < 0) warnings += "سرستون‌های جدول پیدا نشد؛ ستون‌ها فقط از روی موقعیت حدس زده شد"

        val all = dataRows.flatten()
        val rights = all.map { it.box.r }.sorted()
        val lefts = all.map { it.box.l }.sorted()
        val rightEdge = rights[((rights.size - 1) * 0.98).toInt()]
        val leftEdge = lefts[((lefts.size - 1) * 0.02).toInt()]
        val pad = (rightEdge - leftEdge) * 0.01f
        val tr = rightEdge + pad
        val width = (rightEdge - leftEdge) + 2 * pad
        val sum = COLUMNS.sumOf { it.second }
        val bounds = ArrayList<Float>() // distance from right edge where each column ends
        var acc = 0.0
        for ((_, frac) in COLUMNS) { acc += frac / sum; bounds += (acc * width).toFloat() }

        fun columnOf(cx: Float): Field {
            val d = tr - cx
            for ((i, b) in bounds.withIndex()) if (d <= b) return COLUMNS[i].first
            return COLUMNS.last().first
        }

        val parsed = dataRows.map { line ->
            val cells = HashMap<Field, MutableList<TextItem>>()
            for (item in line) cells.getOrPut(columnOf(item.box.cx)) { mutableListOf() }.add(item)
            cellsToRow(cells)
        }
        return Statement(parseHeader(headerRows), parsed, warnings)
    }

    private fun clusterRows(items: List<TextItem>): List<List<TextItem>> {
        val heights = items.filter { it.text.length >= 2 }.map { it.box.h }.sorted()
            .ifEmpty { items.map { it.box.h }.sorted() }
        val med = heights[heights.size / 2]
        val tol = med * 0.7f
        val clusters = ArrayList<MutableList<TextItem>>()
        var mean = 0f
        for (item in items.sortedBy { it.box.cy }) {
            val last = clusters.lastOrNull()
            if (last == null || abs(item.box.cy - mean) > tol) {
                clusters += mutableListOf(item); mean = item.box.cy
            } else {
                last += item; mean = last.map { x -> x.box.cy }.average().toFloat()
            }
        }
        return clusters.map { c -> c.sortedByDescending { it.box.cx } }
    }

    private fun numeric(s: String): Double? = Normalizer.parseDouble(Normalizer.dotsToZero(s))

    private fun cellsToRow(cells: Map<Field, List<TextItem>>): Row {
        val low = mutableSetOf<Field>()
        fun text(f: Field): String? {
            val l = cells[f] ?: return null
            val t = l.sortedByDescending { it.box.cx }.joinToString(" ") { it.text }
            if (l.any { it.conf < LOW_CONF }) low += f
            return t
        }
        val dateRaw = text(Field.DATE)
        val row = Row(
            row = text(Field.ROW)?.let { numeric(it) }?.toInt(),
            date = dateRaw?.let { Jalali.normalize(Normalizer.dotsToZero(it)) },
            origin = text(Field.ORIGIN),
            destination = text(Field.DESTINATION),
            km = text(Field.KM)?.let { numeric(it) },
            // The form prints a dot (= 0) in empty numeric cells; detection often skips them.
            hours = text(Field.HOURS)?.let { numeric(it) } ?: 0.0,
            highwayToll = text(Field.HIGHWAY_TOLL)?.let { numeric(it) }?.toLong(),
            hotel = text(Field.HOTEL)?.let { numeric(it) }?.toLong() ?: 0L,
            food = text(Field.FOOD)?.let { numeric(it) }?.toLong() ?: 0L,
            tolls = text(Field.TOLLS)?.let { numeric(it) }?.toLong() ?: 0L,
            serial = text(Field.SERIAL)?.let { numeric(it) }?.toLong()
        )
        return row.copy(lowFields = low, confidence = if (low.isEmpty()) Confidence.HIGH else Confidence.LOW)
    }

    private val numRx = Regex("\\d+")
    private val dateRx = Regex("\\d{4}\\D\\d{1,2}\\D\\d{1,2}")

    private fun parseHeader(headerRows: List<List<TextItem>>): Header {
        var company = ""; var date = ""; var code = ""; var name = ""
        var vehicle = ""; var month = ""; var page = ""; var total = ""
        for (line in headerRows) {
            for ((idx, item) in line.withIndex()) {
                val t = item.text
                val d = Normalizer.dotsToZero(t)
                when {
                    t.contains("شرکت") -> company = t
                    t.contains("تاریخ گزارش") || (date.isEmpty() && dateRx.containsMatchIn(d)) ->
                        date = dateRx.find(d)?.value?.let { v -> Jalali.normalize(v) } ?: date
                    t.contains("کد راننده") -> code = numRx.find(d)?.value ?: ""
                    t.contains("شماره خودرو") -> vehicle = t.substringAfter(":", "").trim()
                    t.contains("صفحه") -> {
                        val n = numRx.findAll(d).map { m -> m.value }.toList()
                        page = n.getOrElse(0) { "" }; total = n.getOrElse(1) { "" }
                    }
                    t.contains("صورت حساب") || t.contains("صورتحساب") -> {
                        val first = t.substringAfter(":", "").trim()
                        val next = line.getOrNull(idx + 1)?.text.orEmpty()
                        name = (first + " " + next).trim()
                    }
                    t.contains("ماه") -> month = Jalali.months.firstOrNull { m -> t.split(' ').contains(m) } ?: month
                }
            }
        }
        return Header(company, date, code, name, vehicle, month, page, total)
    }
}


/** Visual (left-to-right) order -> logical order for the Arabic/Persian CTC output. */
object VisualOrder {
    private fun isLtr(c: Char) =
        c.isDigit() || c in 'a'..'z' || c in 'A'..'Z' || c == '/' || c == '.' || c == '%' || c == '-' || c == '+' || c == ','

    /** Keeps runs of digits / latin letters as they are and reverses everything else. */
    fun fix(s: String): String {
        val segments = ArrayList<String>()
        val run = StringBuilder()
        for (c in s) {
            if (isLtr(c)) run.append(c) else {
                if (run.isNotEmpty()) { segments += run.toString(); run.setLength(0) }
                segments += c.toString()
            }
        }
        if (run.isNotEmpty()) segments += run.toString()
        return segments.asReversed().joinToString("")
    }
}
