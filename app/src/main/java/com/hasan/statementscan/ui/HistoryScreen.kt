package com.hasan.statementscan.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hasan.statementscan.model.Jalali
import java.util.Calendar

private fun jalaliStamp(ts: Long): String {
    val c = Calendar.getInstance()
    c.timeInMillis = ts
    val j = Jalali.fromGregorian(
        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
    )
    return "%04d/%02d/%02d %02d:%02d".format(
        j.y, j.m, j.d,
        c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(vm: MainViewModel) {
    val scans by vm.history.collectAsState(initial = emptyList())
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تاریخچه اسکن‌ها") },
                navigationIcon = { IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } }
            )
        }
    ) { pad ->
        if (scans.isEmpty()) {
            Column(Modifier.padding(pad).fillMaxSize().padding(24.dp)) { Text("هنوز اسکنی ذخیره نشده است.") }
        } else {
            LazyColumn(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
                items(scans, key = { it.id }) { e ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { vm.openHistory(e.id) }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.title)
                                Text("${jalaliStamp(e.createdAt)}  •  ${e.pageCount} صفحه", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { vm.deleteHistory(e.id) }) { Icon(Icons.Default.Delete, "حذف") }
                        }
                    }
                }
            }
        }
    }
}
