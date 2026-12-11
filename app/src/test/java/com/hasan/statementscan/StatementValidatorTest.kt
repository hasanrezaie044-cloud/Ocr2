package com.hasan.statementscan

import com.hasan.statementscan.model.Field
import com.hasan.statementscan.model.Jalali
import com.hasan.statementscan.model.Normalizer
import com.hasan.statementscan.model.StatementParser
import com.hasan.statementscan.model.StatementValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatementValidatorTest {
    private fun load(json: String = SampleFixture.llmJson()) =
        StatementValidator.normalize(StatementParser.parse(json))

    @Test
    fun acceptanceSample_totals() {
        val st = load()
        val report = StatementValidator.validate(st)
        val t = report.totals
        assertEquals(38, t.rowCount)
        assertEquals(4440.0, t.km, 0.0)
        assertEquals(190.0, t.hours, 0.0)
        assertEquals(7, t.highwayTollCount)
        assertEquals(105_000_000L, t.highwayTollSum)
    }

    @Test
    fun acceptanceSample_headerAndNormalisation() {
        val st = load()
        assertEquals("1405/08/17", st.header.reportDate)
        assertEquals("245", st.header.driverCode)
        assertEquals("حسن رضائی خولنجانی", st.header.driverName)
        assertEquals("1405/07/01", st.rows.first().date)
        assertEquals(439L, st.rows.first().serial)
    }

    @Test
    fun acceptanceSample_noSequenceOrDateWarnings_onlyExpectedFlags() {
        val report = StatementValidator.validate(load())
        assertFalse(report.warnings.any { it.contains("جا افتاده") || it.contains("تکراری") })
        assertFalse(report.warnings.any { it.contains("تاریخ") })
        // 80 km with 10 hours is row 31 (list index 30)
        assertEquals(setOf(30), report.inconsistentRows)
        // clipped rows
        assertEquals(listOf(11, 12, 25), report.lowRows)
        assertEquals(com.hasan.statementscan.model.CellFlag.LOW, report.flag(10, Field.SERIAL))
    }

    @Test
    fun missingRow_isReported() {
        val rows = SampleFixture.rows.filter { it.n != 5 }
        val report = StatementValidator.validate(load(SampleFixture.llmJson(rows)))
        assertTrue(report.warnings.any { it.contains("جا افتاده") && it.contains("5") })
    }

    @Test
    fun dateInOtherMonth_isReported() {
        val rows = SampleFixture.rows.map { if (it.n == 20) it.copy(day = "18") else it }
        val json = SampleFixture.llmJson(rows).replace("۱۴۰۵/۰۷/۱۸", "۱۴۰۵/۰۸/۱۸")
        val report = StatementValidator.validate(load(json))
        assertTrue(report.warnings.any { it.contains("یک ماه") })
    }

    @Test
    fun invalidDate_isFlagged() {
        val json = SampleFixture.llmJson().replaceFirst("۱۴۰۵/۰۷/۰۱", "۱۴۰۵/۰۷/۳۵")
        val report = StatementValidator.validate(load(json))
        assertTrue(report.warnings.any { it.contains("معتبر نیست") })
    }

    @Test
    fun digitsAndLettersAreNormalised() {
        assertEquals("1405/07/01", Normalizer.digits("۱۴۰۵/۰۷/۰۱"))
        assertEquals("1405/07/01", Normalizer.digits("١٤٠٥/٠٧/٠١"))
        assertEquals("اصفهان کتاب", Normalizer.text("اصفهان  كتاب"))
        assertEquals("علی", Normalizer.text("علي"))
        assertEquals(15000000L, Normalizer.parseLong("۱۵٬۰۰۰٬۰۰۰"))
        assertEquals(80.0, Normalizer.parseDouble(Normalizer.dotsToZero("۸·")))
        assertEquals(15000000.0, Normalizer.parseDouble(Normalizer.dotsToZero("15······")))
        assertNull(Normalizer.parseDouble("abc"))
    }

    @Test
    fun jalaliHelpers() {
        assertEquals("1405/07/01", Jalali.normalize("1405/7/1"))
        assertEquals(7, Jalali.monthFromName("مهر"))
        assertEquals(1, Jalali.monthFromName("فروردین ۱۴۰۵"))
        assertEquals(10, Jalali.monthFromName("دی"))
        assertTrue(Jalali.isValid(1405, 6, 31))
        assertFalse(Jalali.isValid(1405, 7, 31))
    }

    @Test
    fun cellEditClearsLowConfidenceAndRecomputes() {
        val st = load()
        val idx = 10
        val edited = st.rows[idx].with(Field.SERIAL, "۱۶۴۱")
        assertEquals(1641L, edited.serial)
        assertTrue(edited.lowFields.isEmpty())
        val st2 = st.copy(rows = st.rows.toMutableList().also { it[idx] = edited })
        assertEquals(listOf(12, 25), StatementValidator.validate(st2).lowRows)
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val st = load()
        val back = StatementParser.parse(StatementParser.encode(st))
        assertEquals(st.rows, back.rows)
        assertEquals(st.header, back.header)
    }
}
