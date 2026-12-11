package com.hasan.statementscan.model

import kotlin.math.floor

/** Pure-Kotlin text/number helpers (no Android dependencies, unit-testable). */
object Normalizer {
    private val bidiMarks = Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
    private val spaces = Regex("\\s+")

    /** Persian / Arabic-Indic digits -> Latin digits. */
    fun digits(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            when (c) {
                in '\u06F0'..'\u06F9' -> sb.append('0' + (c - '\u06F0'))
                in '\u0660'..'\u0669' -> sb.append('0' + (c - '\u0660'))
                '\u066B' -> sb.append('.')
                '\u066C', '\u060C' -> sb.append(',')
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Unifies Arabic/Persian letter variants (ي->ی, ك->ک), strips tatweel and bidi marks. */
    fun text(s: String): String = s
        .replace(bidiMarks, "")
        .replace('\u064A', '\u06CC')
        .replace('\u0649', '\u06CC')
        .replace('\u0643', '\u06A9')
        .replace("\u0640", "")
        .replace('\u00A0', ' ')
        .replace(spaces, " ")
        .trim()

    private fun isDotLike(c: Char) = c == '.' || c == '\u00B7' || c == '\u2022' || c == '\u2219'

    /**
     * In this form's font the Persian zero "۰" is printed as a small dot.
     * Used by the offline engine: every dot-like character becomes the digit 0.
     */
    fun dotsToZero(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in digits(s)) sb.append(if (isDotLike(c)) '0' else c)
        return sb.toString()
    }

    fun parseDouble(raw: String?): Double? {
        if (raw == null) return null
        var s = digits(raw).trim()
        if (s.isEmpty()) return null
        if (s.all { isDotLike(it) }) return 0.0
        s = s.replace(",", "").replace(" ", "")
        return s.toDoubleOrNull()
    }

    fun parseLong(raw: String?): Long? {
        val d = parseDouble(raw) ?: return null
        return if (d == floor(d)) d.toLong() else null
    }
}

/** Jalali (Shamsi) date helpers. */
object Jalali {
    val months = listOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )

    data class Ymd(val y: Int, val m: Int, val d: Int) : Comparable<Ymd> {
        override fun compareTo(other: Ymd): Int =
            compareValuesBy(this, other, { it.y }, { it.m }, { it.d })
    }

    private val dateRx = Regex("(\\d{1,4})\\D+(\\d{1,2})\\D+(\\d{1,4})")

    fun monthFromName(raw: String): Int? {
        val t = Normalizer.text(raw)
        val tokens = t.split(' ', '/', '-', ':', '،')
        months.forEachIndexed { i, name -> if (tokens.any { it == name }) return i + 1 }
        months.forEachIndexed { i, name -> if (name.length > 3 && t.contains(name)) return i + 1 }
        return null
    }

    fun daysIn(month: Int): Int = if (month <= 6) 31 else 30

    fun isValid(y: Int, m: Int, d: Int): Boolean = y in 1300..1500 && m in 1..12 && d in 1..daysIn(m)

    fun parse(raw: String?): Ymd? {
        if (raw == null) return null
        val s = Normalizer.digits(raw)
        val g = dateRx.find(s)?.groupValues ?: return null
        val a = g[1]
        val b = g[2].toIntOrNull() ?: return null
        val c = g[3]
        val ymd = when {
            a.length == 4 -> Ymd(a.toInt(), b, c.toIntOrNull() ?: return null)
            c.length == 4 -> Ymd(c.toInt(), b, a.toIntOrNull() ?: return null)
            else -> return null
        }
        return ymd
    }

    fun format(v: Ymd): String = "%04d/%02d/%02d".format(v.y, v.m, v.d)

    /** Gregorian date -> Jalali (Shamsi) date. gm is 1..12, gd is 1..31. */
    fun fromGregorian(gy: Int, gm: Int, gd: Int): Ymd {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400 + gd + gdm[gm - 1]
        var jy = -1595 + 33 * (days / 12053)
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        return if (days < 186) {
            Ymd(jy, 1 + days / 31, 1 + days % 31)
        } else {
            Ymd(jy, 7 + (days - 186) / 30, 1 + (days - 186) % 30)
        }
    }

    /** "1405/7/1" -> "1405/07/01"; leaves unparsable input untouched. */
    fun normalize(raw: String): String = parse(raw)?.let { format(it) } ?: raw.trim()
}
