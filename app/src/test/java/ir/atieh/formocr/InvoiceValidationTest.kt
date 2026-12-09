package ir.atieh.formocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoiceValidationTest {
    @Test
    fun normalizesPersianAndArabicDigitsAndLetters() {
        assertEquals("1405/08/17 کیلومتر 123", normalizePersian("۱۴۰۵/۰۸/۱۷ كيلومتر ١٢٣"))
    }

    @Test
    fun calculatesInvoiceTotalsWithoutInventingMissingValues() {
        val rows = listOf(
            InvoiceRow(1, "1405/08/01", "row1", 80, 4, "high"),
            InvoiceRow(2, "1405/08/02", "row2", 120, 6, "low"),
            InvoiceRow(3, "1405/08/03", "row3", null, 2, "low")
        )
        val totals = calculateTotals(rows)
        assertEquals(3, totals.rowCount)
        assertEquals(200, totals.totalKm)
        assertEquals(12, totals.totalHours)
    }

    @Test
    fun warnsWhenInvoiceRowNumbersHaveGaps() {
        val parsed = parseInvoiceLines(
            listOf("1 1405/08/01 مسیر 80 4", "3 1405/08/03 مسیر 90 5"),
            80
        )
        assertTrue(parsed.second.any { it.contains("پیوسته نیست") })
    }
}
