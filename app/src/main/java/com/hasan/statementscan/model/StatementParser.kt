package com.hasan.statementscan.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToLong

class InvalidJsonException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Lenient parser for the fixed output schema (accepts numbers as strings, Persian digits, fences). */
object StatementParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun extractJson(text: String): String {
        val s = text.indexOf('{')
        val e = text.lastIndexOf('}')
        if (s < 0 || e <= s) throw InvalidJsonException("JSON object not found")
        return text.substring(s, e + 1)
    }

    private fun JsonElement?.prim(): JsonPrimitive? =
        if (this is JsonPrimitive && this !is JsonNull) this else null

    private fun JsonElement?.str(): String? =
        prim()?.content?.let { Normalizer.text(it) }?.takeIf { it.isNotEmpty() && it != "null" }

    private fun JsonElement?.dbl(): Double? = prim()?.content?.let { Normalizer.parseDouble(it) }
    private fun JsonElement?.lng(): Long? = dbl()?.roundToLong()

    fun parse(text: String): Statement {
        val root: JsonObject = try {
            json.parseToJsonElement(extractJson(text)) as? JsonObject
                ?: throw InvalidJsonException("root is not an object")
        } catch (e: InvalidJsonException) {
            throw e
        } catch (e: Exception) {
            throw InvalidJsonException("invalid JSON: ${e.message}", e)
        }

        val h = root["header"] as? JsonObject
        fun hs(key: String) = h?.get(key).str() ?: ""
        fun hd(key: String) = Normalizer.digits(hs(key))
        val header = Header(
            company = hs("company"),
            reportDate = hd("report_date").let { if (it.isEmpty()) it else Jalali.normalize(it) },
            driverCode = hd("driver_code"),
            driverName = hs("driver_name"),
            vehicle = Normalizer.digits(hs("vehicle")),
            month = hs("month"),
            page = hd("page"),
            totalPages = hd("total_pages")
        )

        val arr = root["rows"] as? JsonArray ?: throw InvalidJsonException("rows array missing")
        val rows = arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val low = (o["low_fields"] as? JsonArray)
                ?.mapNotNull { it.str() }?.mapNotNull { Field.fromKey(it) }?.toSet().orEmpty()
            val isLow = o["confidence"].str()?.lowercase() == "low" || low.isNotEmpty()
            Row(
                row = o["row"].dbl()?.toInt(),
                date = o["date"].str()?.let { Jalali.normalize(it) },
                origin = o["origin"].str(),
                destination = o["destination"].str(),
                km = o["km"].dbl(),
                hours = o["hours"].dbl(),
                highwayToll = o["highway_toll"].lng(),
                hotel = o["hotel"].lng(),
                food = o["food"].lng(),
                tolls = o["tolls"].lng(),
                serial = o["serial"].lng(),
                confidence = if (isLow) Confidence.LOW else Confidence.HIGH,
                lowFields = low,
                srcPage = o["src_page"].dbl()?.toInt() ?: 0
            )
        }

        val warnings = when (val w = root["warnings"]) {
            is JsonArray -> w.mapNotNull { it.str() }
            is JsonPrimitive -> listOfNotNull(w.str())
            else -> emptyList()
        }
        return Statement(header, rows, warnings)
    }

    /** Serialises a statement (used for Room history) in the same schema + src_page / low_fields. */
    fun encode(st: Statement): String = buildJsonObject {
        putJsonObject("header") {
            put("company", st.header.company)
            put("report_date", st.header.reportDate)
            put("driver_code", st.header.driverCode)
            put("driver_name", st.header.driverName)
            put("vehicle", st.header.vehicle)
            put("month", st.header.month)
            put("page", st.header.page)
            put("total_pages", st.header.totalPages)
        }
        putJsonArray("rows") {
            st.rows.forEach { r ->
                addJsonObject {
                    put("row", r.row)
                    put("date", r.date)
                    put("origin", r.origin)
                    put("destination", r.destination)
                    put("km", r.km)
                    put("hours", r.hours)
                    put("highway_toll", r.highwayToll)
                    put("hotel", r.hotel)
                    put("food", r.food)
                    put("tolls", r.tolls)
                    put("serial", r.serial)
                    put("confidence", if (r.confidence == Confidence.LOW) "low" else "high")
                    putJsonArray("low_fields") { r.lowFields.forEach { add(it.key) } }
                    put("src_page", r.srcPage)
                }
            }
        }
        putJsonArray("warnings") { st.warnings.forEach { add(it) } }
    }.toString()
}
