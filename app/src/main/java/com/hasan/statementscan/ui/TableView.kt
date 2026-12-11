package com.hasan.statementscan.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hasan.statementscan.model.CellFlag
import com.hasan.statementscan.model.Field
import com.hasan.statementscan.model.Report
import com.hasan.statementscan.model.Statement
import java.util.Locale

val ColLow = Color(0xFFFFE082)
val ColMissing = Color(0xFFFFCDD2)
val ColInconsistent = Color(0xFFD1C4E9)

private fun widthOf(f: Field): Dp = when (f) {
    Field.ROW -> 48.dp
    Field.DATE -> 100.dp
    Field.ORIGIN -> 92.dp
    Field.DESTINATION -> 130.dp
    Field.KM -> 66.dp
    Field.HOURS -> 78.dp
    Field.HIGHWAY_TOLL -> 108.dp
    Field.HOTEL, Field.FOOD, Field.TOLLS -> 76.dp
    Field.SERIAL -> 76.dp
}

private fun display(f: Field, raw: String): String {
    if (raw.isEmpty()) return ""
    return when (f) {
        Field.HIGHWAY_TOLL, Field.HOTEL, Field.FOOD, Field.TOLLS ->
            raw.toLongOrNull()?.let { String.format(Locale.US, "%,d", it) } ?: raw
        else -> raw
    }
}

/** Scrollable (both axes) table with a sticky header; tap a cell to edit it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StatementTable(
    statement: Statement,
    report: Report,
    onCell: (rowIndex: Int, field: Field) -> Unit,
    modifier: Modifier = Modifier
) {
    val hScroll = rememberScrollState()
    val border = MaterialTheme.colorScheme.outlineVariant
    LazyColumn(modifier) {
        stickyHeader {
            Row(Modifier.horizontalScroll(hScroll).background(MaterialTheme.colorScheme.primaryContainer)) {
                Field.values().forEach { f ->
                    Box(
                        Modifier.width(widthOf(f)).height(44.dp).border(0.5.dp, border),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(f.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
                    }
                }
            }
        }
        itemsIndexed(statement.rows) { i, r ->
            Row(Modifier.horizontalScroll(hScroll)) {
                Field.values().forEach { f ->
                    val flag = report.flag(i, f)
                    val bg = when (flag) {
                        CellFlag.LOW -> ColLow
                        CellFlag.MISSING -> ColMissing
                        CellFlag.INCONSISTENT -> ColInconsistent
                        null -> Color.Transparent
                    }
                    val text = display(f, r.text(f))
                    Box(
                        Modifier.width(widthOf(f)).height(40.dp).background(bg).border(0.5.dp, border)
                            .clickable { onCell(i, f) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (text.isEmpty()) "—" else text,
                            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (text.isEmpty()) Color.Gray else Color.Unspecified
                        )
                    }
                }
            }
        }
    }
}
