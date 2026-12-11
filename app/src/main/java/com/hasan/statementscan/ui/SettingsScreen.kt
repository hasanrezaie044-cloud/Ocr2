package com.hasan.statementscan.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.hasan.statementscan.data.EngineType
import com.hasan.statementscan.data.Settings
import com.hasan.statementscan.ocr.ModelStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val saved by vm.settings.collectAsState()
    val models by vm.modelStatus.collectAsState()
    var engine by remember { mutableStateOf(saved.engine) }
    var apiKey by remember { mutableStateOf(saved.apiKey) }
    var model by remember { mutableStateOf(saved.model) }
    var preprocess by remember { mutableStateOf(saved.preprocess) }
    var showKey by remember { mutableStateOf(false) }
    var savedHint by remember { mutableStateOf(false) }

    val pickDet = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importModel(u, ModelStore.DET) } }
    val pickRec = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importModel(u, ModelStore.REC) } }
    val pickDict = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importModel(u, ModelStore.DICT) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تنظیمات") },
                navigationIcon = { IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("موتور OCR", style = MaterialTheme.typography.titleMedium)
            EngineRow("آنلاین — Claude Vision (دقیق‌ترین)", engine == EngineType.VISION) { engine = EngineType.VISION }
            EngineRow("آفلاین — PaddleOCR (جایگزین، تقریبی)", engine == EngineType.OFFLINE) { engine = EngineType.OFFLINE }

            HorizontalDivider()
            Text("Claude API", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = apiKey, onValueChange = { apiKey = it }, label = { Text("API key") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, null)
                    }
                },
                supportingText = { Text("فقط به‌صورت رمزنگاری‌شده (EncryptedSharedPreferences) روی دستگاه ذخیره می‌شود.") }
            )
            OutlinedTextField(
                value = model, onValueChange = { model = it }, label = { Text("نام مدل") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("پیش‌فرض: ${Settings.DEFAULT_MODEL}") }
            )

            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("بهبود کنتراست و کاهش نویز قبل از OCR", modifier = Modifier.weight(1f))
                Switch(checked = preprocess, onCheckedChange = { preprocess = it })
            }

            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                vm.saveSettings(Settings(engine, model, apiKey, preprocess))
                savedHint = true
            }) { Text("ذخیره تنظیمات") }
            if (savedHint) Text("ذخیره شد.", color = MaterialTheme.colorScheme.secondary)

            HorizontalDivider()
            Text("مدل‌های آفلاین (PaddleOCR / ONNX)", style = MaterialTheme.typography.titleMedium)
            Text(
                "فایل‌ها را از README دریافت کنید و اینجا وارد کنید (یا در assets/models بگذارید).",
                style = MaterialTheme.typography.bodySmall
            )
            ModelRow("det.onnx — تشخیص متن", models.present[ModelStore.DET] == true) { pickDet.launch(arrayOf("*/*")) }
            ModelRow("rec.onnx — تشخیص حروف (عربی/فارسی)", models.present[ModelStore.REC] == true) { pickRec.launch(arrayOf("*/*")) }
            ModelRow("dict.txt — دیکشنری حروف", models.present[ModelStore.DICT] == true) { pickDict.launch(arrayOf("*/*")) }
        }
    }
}

@Composable
private fun EngineRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@Composable
private fun ModelRow(label: String, present: Boolean, onImport: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(label)
            Text(if (present) "✓ موجود" else "✗ موجود نیست", style = MaterialTheme.typography.bodySmall,
                color = if (present) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
        }
        OutlinedButton(onClick = onImport) { Text("وارد کردن") }
    }
}
