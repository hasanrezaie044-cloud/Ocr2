package com.hasan.statementscan.model

enum class Field(val key: String, val label: String, val numeric: Boolean) {
    ROW("row", "ردیف", true),
    DATE("date", "تاریخ", false),
    ORIGIN("origin", "مبداء", false),
    DESTINATION("destination", "مقصد", false),
    KM("km", "کیلومتر", true),
    HOURS("hours", "ساعات در اختیار", true),
    HIGHWAY_TOLL("highway_toll", "عوارض بزرگراه", true),
    HOTEL("hotel", "هتل", true),
    FOOD("food", "غذا", true),
    TOLLS("tolls", "عوارض", true),
    SERIAL("serial", "سری", true);

    companion object {
        fun fromKey(k: String): Field? = values().firstOrNull { it.key == k.trim().lowercase() }
    }
}

enum class Confidence { HIGH, LOW }

data class Header(
    val company: String = "",
    val reportDate: String = "",
    val driverCode: String = "",
    val driverName: String = "",
    val vehicle: String = "",
    val month: String = "",
    val page: String = "",
    val totalPages: String = ""
)

fun Double?.fmt(): String = this?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: ""

data class Row(
    val row: Int? = null,
    val date: String? = null,
    val origin: String? = null,
    val destination: String? = null,
    val km: Double? = null,
    val hours: Double? = null,
    val highwayToll: Long? = null,
    val hotel: Long? = null,
    val food: Long? = null,
    val tolls: Long? = null,
    val serial: Long? = null,
    val confidence: Confidence = Confidence.HIGH,
    val lowFields: Set<Field> = emptySet(),
    /** Index of the source page (0-based) – not part of the LLM schema. */
    val srcPage: Int = 0
) {
    fun text(f: Field): String = when (f) {
        Field.ROW -> row?.toString() ?: ""
        Field.DATE -> date ?: ""
        Field.ORIGIN -> origin ?: ""
        Field.DESTINATION -> destination ?: ""
        Field.KM -> km.fmt()
        Field.HOURS -> hours.fmt()
        Field.HIGHWAY_TOLL -> highwayToll?.toString() ?: ""
        Field.HOTEL -> hotel?.toString() ?: ""
        Field.FOOD -> food?.toString() ?: ""
        Field.TOLLS -> tolls?.toString() ?: ""
        Field.SERIAL -> serial?.toString() ?: ""
    }

    fun isBlank(f: Field): Boolean = text(f).isEmpty()

    /** Returns false if [input] cannot be stored in field [f]. */
    fun canSet(f: Field, input: String): Boolean {
        val t = input.trim()
        if (t.isEmpty() || !f.numeric) return true
        return Normalizer.parseDouble(t) != null
    }

    /** Sets a cell from user/OCR text (digits are normalised; empty -> null). */
    fun with(f: Field, input: String): Row {
        val t = input.trim()
        val num = Normalizer.parseDouble(t)
        val txt = t.takeIf { it.isNotEmpty() }
        val updated = when (f) {
            Field.ROW -> copy(row = num?.toInt())
            Field.DATE -> copy(date = txt?.let { Jalali.normalize(Normalizer.text(it)) })
            Field.ORIGIN -> copy(origin = txt?.let { Normalizer.text(it) })
            Field.DESTINATION -> copy(destination = txt?.let { Normalizer.text(it) })
            Field.KM -> copy(km = num)
            Field.HOURS -> copy(hours = num)
            Field.HIGHWAY_TOLL -> copy(highwayToll = num?.toLong())
            Field.HOTEL -> copy(hotel = num?.toLong())
            Field.FOOD -> copy(food = num?.toLong())
            Field.TOLLS -> copy(tolls = num?.toLong())
            Field.SERIAL -> copy(serial = num?.toLong())
        }
        val remaining = updated.lowFields - f
        return updated.copy(
            lowFields = remaining,
            confidence = if (remaining.isEmpty()) Confidence.HIGH else Confidence.LOW
        )
    }
}

data class Statement(
    val header: Header = Header(),
    val rows: List<Row> = emptyList(),
    val warnings: List<String> = emptyList()
)

object StatementMerge {
    /** Merges per-page statements into one table; header = first non-blank value per field. */
    fun merge(pages: List<Statement>): Statement {
        fun pick(sel: (Header) -> String) = pages.map { sel(it.header) }.firstOrNull { it.isNotBlank() } ?: ""
        val header = Header(
            company = pick { it.company }, reportDate = pick { it.reportDate },
            driverCode = pick { it.driverCode }, driverName = pick { it.driverName },
            vehicle = pick { it.vehicle }, month = pick { it.month },
            page = pick { it.page }, totalPages = pick { it.totalPages }
        )
        val warnings = pages.flatMapIndexed { i, p ->
            p.warnings.map { if (pages.size > 1) "صفحه ${i + 1}: $it" else it }
        }
        return Statement(header, pages.flatMap { it.rows }, warnings)
    }
}
