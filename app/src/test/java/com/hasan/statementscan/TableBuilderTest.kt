package com.hasan.statementscan

import com.hasan.statementscan.model.Field
import com.hasan.statementscan.ocr.Box
import com.hasan.statementscan.ocr.VisualOrder
import com.hasan.statementscan.ocr.TableBuilder
import com.hasan.statementscan.ocr.TextItem
import org.junit.Assert.assertEquals
import org.junit.Test

class TableBuilderTest {
    /** Builds synthetic OCR boxes on the real form geometry (1458 px table, 46 px rows). */
    private fun item(field: Field, rowY: Float, text: String): TextItem {
        val right = 1535f
        val sum = TableBuilder.COLUMNS.sumOf { it.second }
        var acc = 0.0
        var cx = 0f
        for ((f, frac) in TableBuilder.COLUMNS) {
            val start = acc
            acc += frac / sum
            if (f == field) { cx = right - (((start + acc) / 2) * 1458).toFloat(); break }
        }
        return TextItem(Box(cx - 18, rowY - 10, cx + 18, rowY + 10), text, 0.97f)
    }

    @Test
    fun columnsAreAssignedRightToLeft() {
        val items = mutableListOf<TextItem>()
        // header line
        items += item(Field.ROW, 300f, "ردیف")
        items += item(Field.DATE, 300f, "تاریخ")
        items += item(Field.DESTINATION, 300f, "مقصد")
        for (r in 0 until 3) {
            val y = 360f + r * 46f
            items += item(Field.ROW, y, "${r + 1}")
            items += item(Field.DATE, y, "1405/07/0${r + 1}")
            items += item(Field.ORIGIN, y, "اصفهان")
            items += item(Field.DESTINATION, y, "فولاد")
            items += item(Field.KM, y, "8·")
            items += item(Field.SERIAL, y, "${430 + r}")
        }
        val st = TableBuilder.build(items)
        assertEquals(3, st.rows.size)
        assertEquals(listOf(1, 2, 3), st.rows.map { it.row })
        assertEquals("1405/07/02", st.rows[1].date)
        assertEquals("اصفهان", st.rows[0].origin)
        assertEquals(80.0, st.rows[2].km!!, 0.0)
        assertEquals(432L, st.rows[2].serial)
    }

    @Test
    fun visualOrderIsFixed() {
        // visual (left-to-right) form of "صفحه: 142" -> digits kept, Persian letters reversed
        val visual = "142 :" + "صفحه".reversed()
        assertEquals("صفحه: 142", VisualOrder.fix(visual))
    }
}
