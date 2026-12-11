package com.hasan.statementscan.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.hasan.statementscan.model.Field
import com.hasan.statementscan.model.Report
import com.hasan.statementscan.model.Statement
import com.hasan.statementscan.model.Totals
import com.hasan.statementscan.model.fmt
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Exporter {
    private fun dir(ctx: Context) = File(ctx.cacheDir, "exports").apply { mkdirs() }

    private fun baseName(st: Statement): String {
        val n = listOf(st.header.driverCode, st.header.month).filter { it.isNotBlank() }.joinToString("_")
        return ("statement_" + n.ifBlank { System.currentTimeMillis().toString() }).replace(Regex("[^\\p{L}\\p{N}_-]"), "_")
    }

    private fun tableRows(st: Statement): List<List<String>> =
        st.rows.map { r -> Field.values().map { r.text(it) } }

    private fun totalsRow(t: Totals): List<String> = Field.values().map {
        when (it) {
            Field.DATE -> "جمع"
            Field.KM -> t.km.fmt()
            Field.HOURS -> t.hours.fmt()
            Field.HIGHWAY_TOLL -> t.highwayToll()
            Field.HOTEL -> t.hotelSum.toString()
            Field.FOOD -> t.foodSum.toString()
            Field.TOLLS -> t.tollsSum.toString()
            else -> ""
        }
    }

    private fun Totals.highwayToll() = highwayTollSum.toString()

    // ------------------------------------------------------------------ CSV (UTF-8 BOM)
    fun exportCsv(ctx: Context, st: Statement, report: Report): File {
        fun esc(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        val sb = StringBuilder("\uFEFF")
        sb.append(Field.values().joinToString(",") { esc(it.label) }).append("\r\n")
        tableRows(st).forEach { sb.append(it.joinToString(",") { c -> esc(c) }).append("\r\n") }
        sb.append(totalsRow(report.totals).joinToString(",") { esc(it) }).append("\r\n")
        val f = File(dir(ctx), baseName(st) + ".csv")
        f.writeText(sb.toString(), Charsets.UTF_8)
        return f
    }

    // ------------------------------------------------------------------ XLSX (hand-written OOXML, no library)
    fun exportXlsx(ctx: Context, st: Statement, report: Report): File {
        val f = File(dir(ctx), baseName(st) + ".xlsx")
        val fields = Field.values()
        val sheet1 = StringBuilder()
        sheet1.append(sheetHead(fields.size))
        sheet1.append("<sheetData>")
        sheet1.append(rowXml(1, fields.map { Cell(it.label, style = 1) }))
        st.rows.forEachIndexed { i, r ->
            val low = r.lowFields
            sheet1.append(rowXml(i + 2, fields.map { fld ->
                val v = r.text(fld)
                val hl = if (fld in low || (low.isEmpty() && r.confidence == com.hasan.statementscan.model.Confidence.LOW && fld == Field.ROW)) 2 else 0
                if (fld.numeric && v.isNotEmpty()) Cell(v, number = true, style = hl) else Cell(v, style = hl)
            }))
        }
        val tot = totalsRow(report.totals)
        sheet1.append(rowXml(st.rows.size + 2, fields.mapIndexed { i, fld ->
            val v = tot[i]
            if (fld.numeric && v.isNotEmpty()) Cell(v, number = true, style = 1) else Cell(v, style = 1)
        }))
        sheet1.append("</sheetData></worksheet>")

        val h = st.header
        val t = report.totals
        val summary = listOf(
            "شرکت" to h.company, "تاریخ گزارش" to h.reportDate, "کد راننده" to h.driverCode,
            "نام راننده" to h.driverName, "شماره خودرو" to h.vehicle, "ماه" to h.month,
            "صفحه" to h.page, "از" to h.totalPages,
            "تعداد ردیف" to t.rowCount.toString(), "جمع کیلومتر" to t.km.fmt(), "جمع ساعت" to t.hours.fmt(),
            "تعداد عوارض بزرگراه" to t.highwayTollCount.toString(), "جمع عوارض بزرگراه" to t.highwayTollSum.toString(),
            "جمع هتل" to t.hotelSum.toString(), "جمع غذا" to t.foodSum.toString(), "جمع عوارض" to t.tollsSum.toString()
        )
        val sheet2 = StringBuilder()
        sheet2.append(sheetHead(2, freeze = false)).append("<sheetData>")
        var rn = 1
        summary.forEach { (k, v) ->
            val isNum = v.isNotEmpty() && v.toDoubleOrNull() != null && k.startsWith("جمع", true).or(k.startsWith("تعداد"))
            sheet2.append(rowXml(rn++, listOf(Cell(k, style = 1), if (isNum) Cell(v, number = true) else Cell(v))))
        }
        rn++
        sheet2.append(rowXml(rn++, listOf(Cell("هشدارها", style = 1))))
        (st.warnings + report.warnings).distinct().forEach { sheet2.append(rowXml(rn++, listOf(Cell(it)))) }
        sheet2.append("</sheetData></worksheet>")

        ZipOutputStream(f.outputStream().buffered()).use { z ->
            fun put(name: String, content: String) {
                z.putNextEntry(ZipEntry(name)); z.write(content.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
            put("[Content_Types].xml", CONTENT_TYPES)
            put("_rels/.rels", ROOT_RELS)
            put("xl/workbook.xml", WORKBOOK)
            put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheet1.toString())
            put("xl/worksheets/sheet2.xml", sheet2.toString())
        }
        return f
    }

    private data class Cell(val value: String, val number: Boolean = false, val style: Int = 0)

    private fun colName(i: Int) = ('A' + i).toString()

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun rowXml(r: Int, cells: List<Cell>): String {
        val sb = StringBuilder("<row r=\"$r\">")
        cells.forEachIndexed { i, c ->
            val ref = "${colName(i)}$r"
            val s = if (c.style != 0) " s=\"${c.style}\"" else ""
            when {
                c.value.isEmpty() -> if (c.style != 0) sb.append("<c r=\"$ref\"$s/>")
                c.number -> sb.append("<c r=\"$ref\"$s><v>${esc(c.value)}</v></c>")
                else -> sb.append("<c r=\"$ref\"$s t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(c.value)}</t></is></c>")
            }
        }
        return sb.append("</row>").toString()
    }

    private fun sheetHead(cols: Int, freeze: Boolean = true): String {
        val pane = if (freeze) "<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>" else ""
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
            "<sheetViews><sheetView rightToLeft=\"1\" workbookViewId=\"0\">$pane</sheetView></sheetViews>" +
            "<cols><col min=\"1\" max=\"$cols\" width=\"16\" customWidth=\"1\"/></cols>"
    }

    private const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private const val CONTENT_TYPES = XML +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
        "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
        "<Override PartName=\"/xl/worksheets/sheet2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
        "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
        "</Types>"
    private const val ROOT_RELS = XML +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
        "</Relationships>"
    private const val WORKBOOK = XML +
        "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
        "<bookViews><workbookView/></bookViews>" +
        "<sheets><sheet name=\"صورتحساب\" sheetId=\"1\" r:id=\"rId1\"/><sheet name=\"خلاصه\" sheetId=\"2\" r:id=\"rId2\"/></sheets></workbook>"
    private const val WORKBOOK_RELS = XML +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet2.xml\"/>" +
        "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
        "</Relationships>"
    private const val STYLES = XML +
        "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
        "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
        "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>" +
        "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFFFE082\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>" +
        "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
        "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
        "<cellXfs count=\"3\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
        "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
        "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFill=\"1\"/></cellXfs>" +
        "</styleSheet>"

    fun share(ctx: Context, file: File, mime: String) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "اشتراک‌گذاری").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
