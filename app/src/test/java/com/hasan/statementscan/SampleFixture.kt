package com.hasan.statementscan

/**
 * The acceptance sample: statement of «شرکت آتیه تعاون سپاهان», page 142 of 178, Mehr 1405.
 * Rows 11, 12 and 25 are under the metal clip -> low confidence serials.
 */
object SampleFixture {
    private const val E = "اصفهان"
    private const val F = "فولاد"
    private const val FB = "فولاد و بالعکس"
    private const val B = "بهارستان"
    private const val BF = "باغ فردوس"
    private const val T = 15000000L

    data class R(
        val n: Int, val day: String, val o: String, val d: String,
        val km: Int, val hours: Int, val highway: Long, val serial: Int, val low: Boolean = false
    )

    val rows = listOf(
        R(1, "01", E, F, 80, 0, 0, 439), R(2, "01", E, FB, 160, 10, T, 1636),
        R(3, "04", F, E, 80, 0, T, 440), R(4, "04", E, FB, 160, 10, 0, 1637),
        R(5, "05", F, E, 80, 0, 0, 436), R(6, "05", E, F, 80, 0, T, 438),
        R(7, "05", E, FB, 160, 10, 0, 1638), R(8, "06", E, FB, 160, 10, 0, 1639),
        R(9, "07", F, B, 60, 0, 0, 437), R(10, "07", E, FB, 160, 10, 0, 1640),
        R(11, "08", E, FB, 160, 10, 0, 1641, low = true), R(12, "12", E, FB, 160, 10, 0, 1642, low = true),
        R(13, "12", F, E, 80, 0, 0, 2253), R(14, "12", E, F, 80, 0, 0, 2254),
        R(15, "13", E, FB, 160, 10, 0, 1643), R(16, "13", F, E, 80, 0, T, 2252),
        R(17, "14", E, FB, 160, 10, 0, 1644), R(18, "14", F, E, 80, 0, 0, 2251),
        R(19, "15", E, FB, 160, 10, 0, 1645), R(20, "18", F, BF, 100, 0, 0, 2660),
        R(21, "18", E, FB, 160, 10, 0, 3519), R(22, "19", F, E, 80, 0, 0, 2659),
        R(23, "19", E, FB, 160, 10, 0, 3520), R(24, "20", F, E, 80, 0, 0, 2658),
        R(25, "20", E, FB, 160, 10, 0, 3521, low = true), R(26, "21", F, E, 80, 0, T, 2657),
        R(27, "21", E, FB, 160, 10, 0, 3522), R(28, "22", E, FB, 160, 10, 0, 3523),
        R(29, "25", E, FB, 160, 10, 0, 3524), R(30, "25", F, E, 80, 0, T, 4764),
        R(31, "26", E, F, 80, 10, 0, 3525), R(32, "27", E, FB, 160, 10, 0, 3526),
        R(33, "27", F, E, 80, 0, 0, 3848), R(34, "27", F, B, 60, 0, 0, 3856),
        R(35, "28", E, FB, 160, 10, 0, 3527), R(36, "28", F, B, 60, 0, 0, 3855),
        R(37, "28", E, F, 80, 0, T, 4749), R(38, "28", F, E, 80, 0, 0, 4750)
    )

    fun toPersianDigits(s: String) = s.map { if (it in '0'..'9') '\u06F0' + (it - '0') else it }.joinToString("")

    /** JSON as the vision model would answer: Persian digits in some fields, fenced in markdown. */
    fun llmJson(rowsIn: List<R> = rows, month: String = "07"): String {
        val body = rowsIn.joinToString(",\n") { r ->
            """{"row": ${r.n}, "date": "${toPersianDigits("1405/$month/${r.day}")}", "origin": "${r.o}", "destination": "${r.d}",
 "km": ${r.km}, "hours": ${r.hours}, "highway_toll": ${if (r.highway == 0L) "null" else r.highway.toString()},
 "hotel": 0, "food": 0, "tolls": 0, "serial": "${toPersianDigits(r.serial.toString())}",
 "confidence": "${if (r.low) "low" else "high"}", "low_fields": ${if (r.low) "[\"serial\"]" else "[]"}}"""
        }
        return "```json\n{\"header\": {\"company\": \"شرکت آتیه تعاون سپاهان\", \"report_date\": \"۱۴۰۵/۰۸/۱۷\", " +
            "\"driver_code\": \"۲۴۵\", \"driver_name\": \"حسن رضائي خولنجاني\", \"vehicle\": \"41ط153\", " +
            "\"month\": \"مهر\", \"page\": \"142\", \"total_pages\": \"178\"},\n\"rows\": [$body],\n\"warnings\": []}\n```"
    }
}
