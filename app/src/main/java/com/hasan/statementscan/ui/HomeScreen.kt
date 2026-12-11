package com.hasan.statementscan.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel) {
    val context = LocalContext.current

    val scannerOptions = remember {
        GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(10)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
    }
    val scannerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val r = GmsDocumentScanningResult.fromActivityResultIntent(res.data)
            val uris = r?.pages?.map { it.imageUri }.orEmpty()
            if (uris.isNotEmpty()) vm.startScan(ScanSource.Images(uris))
        }
    }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.startScan(ScanSource.Images(uris))
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.startScan(ScanSource.Pdf(uri))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("اسکنر صورت‌حساب") },
                actions = {
                    IconButton(onClick = { vm.go(Screen.History) }) { Icon(Icons.Default.History, "تاریخچه") }
                    IconButton(onClick = { vm.go(Screen.Settings) }) { Icon(Icons.Default.Settings, "تنظیمات") }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("جدول صورت‌حساب را از عکس یا PDF بخوانید و به جدول ساختاریافته تبدیل کنید.")
            Spacer(Modifier.height(4.dp))

            Button(
                modifier = Modifier.fillMaxWidth().height(56.dp),
                onClick = {
                    val act = context.findActivity()
                    if (act == null) { vm.go(Screen.Camera); return@Button }
                    GmsDocumentScanning.getClient(scannerOptions).getStartScanIntent(act)
                        .addOnSuccessListener { sender -> scannerLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
                        .addOnFailureListener { vm.go(Screen.Camera) } // no Play services -> plain CameraX
                }
            ) {
                Icon(Icons.Default.DocumentScanner, null)
                Text("  اسکن با دوربین (برش و صاف‌کردن کاغذ)")
            }
            OutlinedButton(modifier = Modifier.fillMaxWidth().height(52.dp), onClick = { vm.go(Screen.Camera) }) {
                Icon(Icons.Default.CameraAlt, null)
                Text("  عکس سریع (CameraX)")
            }
            OutlinedButton(
                modifier = Modifier.fillMaxWidth().height(52.dp),
                onClick = { pickImages.launch(arrayOf("image/*")) }
            ) {
                Icon(Icons.Default.Image, null)
                Text("  انتخاب عکس")
            }
            OutlinedButton(
                modifier = Modifier.fillMaxWidth().height(52.dp),
                onClick = { pickPdf.launch(arrayOf("application/pdf")) }
            ) {
                Icon(Icons.Default.PictureAsPdf, null)
                Text("  انتخاب PDF")
            }
            Text(
                "نکته: برای دقت بهتر، کاغذ را کامل و صاف در کادر بگیرید. موتور OCR و کلید API را از تنظیمات انتخاب کنید.",
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall
            )
        }
    }
}
