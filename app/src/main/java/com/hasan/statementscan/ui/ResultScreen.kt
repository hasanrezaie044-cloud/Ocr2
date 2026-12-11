package com.hasan.statementscan.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.hasan.statementscan.export.Exporter
import com.hasan.statementscan.model.Field
import com.hasan.statementscan.model.Statement
import com.hasan.statementscan.model.Totals
import com.hasan.statementscan.model.fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private fun money(v: Long) = String.format(Locale.US, "%,d", v)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(vm: MainViewModel) {
    val cur by vm.current.collectAsState()
    val scan = cur ?: run { vm.back(); return }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showImage by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Pair<Int, Field>?>(null) }
    var showWarnings by remember { mutableStateOf(false) }

    val allWarnings = (scan.statement.warnings + scan.report.warnings).distinct()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("نتیجه") },
                navigationIcon = { IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } },
                actions = {
                    IconButton(onClick = { showImage = !showImage }) { Icon(Icons.Default.Image, "تصویر اصلی") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.Share, "خروجی") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("اشتراک‌گذاری Excel (xlsx)") }, onClick = {
                                menu = false
                                scope.launch {
                                    val f = withContext(Dispatchers.IO) { Exporter.exportXlsx(context, scan.statement, scan.report) }
                                    Exporter.share(context, f, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                                }
                            })
                            DropdownMenuItem(text = { Text("اشتراک‌گذاری CSV") }, onClick = {
                                menu = false
                                scope.launch {
                                    val f = withContext(Dispatchers.IO) { Exporter.exportCsv(context, scan.statement, scan.report) }
                                    Exporter.share(context, f, "text/csv")
                                }
                            })
                        }
                    }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (showImage && scan.imagePaths.isNotEmpty()) {
                val idx = page.coerceIn(0, scan.imagePaths.lastIndex)
                if (scan.imagePaths.size > 1) {
                    Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        scan.imagePaths.indices.forEach { i ->
                            FilterChip(selected = i == idx, onClick = { page = i }, label = { Text("صفحه ${i + 1}") })
                        }
                    }
                }
                ZoomableImage(scan.imagePaths[idx], Modifier.fillMaxWidth().weight(0.8f).background(Color(0xFFEEEEEE)))
            }

            HeaderSummary(scan.statement, scan.report.totals)

            if (allWarnings.isNotEmpty()) {
                Surface(
                    color = Color(0xFFFFF3E0),
                    modifier = Modifier.fillMaxWidth().clickable { showWarnings = !showWarnings }
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(
                            (if (showWarnings) "▲ " else "▼ ") + "هشدارها (${allWarnings.size})",
                            fontSize = 13.sp, color = Color(0xFFE65100)
                        )
                        if (showWarnings) {
                            Column(Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState())) {
                                allWarnings.forEach { Text("• $it", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }

            Legend()

            StatementTable(
                statement = scan.statement,
                report = scan.report,
                onCell = { i, f ->
                    page = scan.statement.rows[i].srcPage
                    editing = i to f
                },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        }
    }

    editing?.let { (i, f) ->
        if (i in scan.statement.rows.indices) {
            EditDialog(
                title = "ردیف ${scan.statement.rows[i].row ?: (i + 1)} — ${f.label}",
                initial = scan.statement.rows[i].text(f),
                numeric = f.numeric,
                canSet = { scan.statement.rows[i].canSet(f, it) },
                onSave = { vm.editCell(i, f, it); editing = null },
                onDeleteRow = { vm.deleteRow(i); editing = null },
                onDismiss = { editing = null }
            )
        } else editing = null
    }
}

@Composable
private fun HeaderSummary(st: Statement, t: Totals) {
    val h = st.header
    Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val line1 = listOf(h.company, h.driverName.let { if (it.isBlank()) "" else "راننده: $it" }, if (h.driverCode.isBlank()) "" else "کد ${h.driverCode}")
                .filter { it.isNotBlank() }.joinToString(" | ")
            val line2 = listOf(
                if (h.vehicle.isBlank()) "" else "خودرو: ${h.vehicle}",
                if (h.month.isBlank()) "" else "ماه ${h.month}",
                if (h.page.isBlank()) "" else "صفحه ${h.page} از ${h.totalPages}",
                if (h.reportDate.isBlank()) "" else "گزارش: ${h.reportDate}"
            ).filter { it.isNotBlank() }.joinToString(" | ")
            if (line1.isNotEmpty()) Text(line1, fontSize = 13.sp)
            if (line2.isNotEmpty()) Text(line2, fontSize = 12.sp)
            Text(
                "ردیف: ${t.rowCount}   جمع کیلومتر: ${t.km.fmt()}   جمع ساعت: ${t.hours.fmt()}",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.primary
            )
            Text(
                "عوارض بزرگراه: ${t.highwayTollCount} ردیف، جمع ${money(t.highwayTollSum)}",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.primary
            )
            if (t.hotelSum + t.foodSum + t.tollsSum > 0) {
                Text("هتل ${money(t.hotelSum)}  غذا ${money(t.foodSum)}  عوارض ${money(t.tollsSum)}", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun Legend() {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LegendDot(ColLow, "کم‌اطمینان")
        LegendDot(ColMissing, "خالی/نامعتبر")
        LegendDot(ColInconsistent, "ناسازگار")
        Text("(لمس سلول = ویرایش)", fontSize = 11.sp, color = Color.Gray)
    }
}

@Composable
private fun LegendDot(c: Color, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(12.dp).background(c, RoundedCornerShape(3.dp)))
        Text(label, fontSize = 11.sp)
    }
}

@Composable
private fun EditDialog(
    title: String,
    initial: String,
    numeric: Boolean,
    canSet: (String) -> Boolean,
    onSave: (String) -> Unit,
    onDeleteRow: () -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    val valid = canSet(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true, isError = !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
                    supportingText = { if (!valid) Text("عدد معتبر وارد کنید") else Text("خالی = بدون مقدار (null)") }
                )
                TextButton(onClick = onDeleteRow) { Text("حذف کل ردیف", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(text) }) { Text("ذخیره") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("لغو") } }
    )
}

@Composable
fun ZoomableImage(path: String, modifier: Modifier = Modifier) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }
    var scale by remember(path) { mutableFloatStateOf(1f) }
    var offset by remember(path) { mutableStateOf(Offset.Zero) }
    Box(
        modifier.clipToBounds().pointerInput(path) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 6f)
                offset = if (scale <= 1f) Offset.Zero else offset + pan
            }
        }
    ) {
        bmp?.let {
            Image(
                bitmap = it, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offset.x; translationY = offset.y
                }
            )
        }
    }
}
