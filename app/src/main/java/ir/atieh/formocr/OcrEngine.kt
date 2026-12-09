package ir.atieh.formocr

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
