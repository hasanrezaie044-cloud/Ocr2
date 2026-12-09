package ir.atieh.formocr

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AtiehScannerScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AtiehScannerScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    var cameraGranted by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraBinding by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("برای شروع، سند را مقابل دوربین قرار دهید.") }
    val pages = remember { mutableStateListOf<File>() }
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGranted = granted
        if (!granted) cameraError = "دسترسی دوربین داده نشد. می‌توانید از گالری تصویر وارد کنید."
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val target = File(context.cacheDir, "import_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: error("امکان خواندن تصویر وجود ندارد")
                pages.add(target)
                message = "تصویر از گالری اضافه شد."
            }.onFailure { message = "خطا در خواندن تصویر: ${it.localizedMessage}" }
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            busy = true
            runCatching { writePdf(context, uri, pages.toList()) }
                .onSuccess { message = "فایل PDF با موفقیت ذخیره شد." }
                .onFailure { message = "ساخت PDF ناموفق بود: ${it.localizedMessage}" }
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!cameraGranted) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("فرم‌خوان آتیه", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F6E55),
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(Color(0xFFF5F7F5)).padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("اسکن سند", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("از سند عکس بگیرید یا تصویر آماده را از گالری وارد کنید.")
                        Spacer(Modifier.height(12.dp))
                        if (cameraGranted) {
                            AndroidView(
                                modifier = Modifier.fillMaxWidth().height(300.dp),
                                factory = { viewContext ->
                                    PreviewView(viewContext).apply {
                                        scaleType = PreviewView.ScaleType.FILL_CENTER
                                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    }
                                },
                                update = { previewView ->
                                    if (!cameraBinding && imageCapture == null) {
                                        cameraBinding = true
                                        val providerFuture = ProcessCameraProvider.getInstance(context)
                                        providerFuture.addListener({
                                            runCatching {
                                                val provider = providerFuture.get()
                                                val preview = Preview.Builder().build().also {
                                                    it.surfaceProvider = previewView.surfaceProvider
                                                }
                                                val capture = ImageCapture.Builder()
                                                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                                    .build()
                                                provider.unbindAll()
                                                provider.bindToLifecycle(
                                                    lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA,
                                                    preview, capture
                                                )
                                                imageCapture = capture
                                                cameraError = null
                                            }.onFailure {
                                                cameraError = "راه‌اندازی دوربین ناموفق بود: ${it.localizedMessage}"
                                                cameraBinding = false
                                            }
                                        }, executor)
                                    }
                                }
                            )
                        } else {
                            Box(
                                Modifier.fillMaxWidth().height(180.dp).background(Color(0xFFE7ECE8), RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center
                            ) { Text("برای استفاده از دوربین، مجوز لازم است.", color = Color.DarkGray) }
                        }
                        cameraError?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, color = MaterialTheme.colorScheme.error)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val capture = imageCapture
                                    if (capture == null) {
                                        message = "دوربین هنوز آماده نیست."
                                    } else {
                                        busy = true
                                        val file = File(context.cacheDir, "atieh_${System.currentTimeMillis()}.jpg")
                                        val options = ImageCapture.OutputFileOptions.Builder(file).build()
                                        capture.takePicture(options, executor, object : ImageCapture.OnImageSavedCallback {
                                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                                pages.add(file)
                                                message = "تصویر ثبت و به فهرست اسناد اضافه شد."
                                                busy = false
                                            }
                                            override fun onError(exception: ImageCaptureException) {
                                                message = "ثبت تصویر ناموفق بود: ${exception.localizedMessage}"
                                                busy = false
                                            }
                                        })
                                    }
                                },
                                enabled = cameraGranted && !busy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.AddAPhoto, contentDescription = null)
                                Spacer(Modifier.width(6.dp)); Text("عکس گرفتن")
                            }
                            OutlinedButton(
                                onClick = { galleryLauncher.launch("image/*") },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null)
                                Spacer(Modifier.width(6.dp)); Text("گالری")
                            }
                        }
                    }
                }
            }
            item {
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Description, contentDescription = null, tint = Color(0xFF0F6E55))
                            Spacer(Modifier.width(8.dp))
                            Text("وضعیت پردازش", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(message)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "OCR فارسی: مدل آموزش‌دیده هنوز به برنامه متصل نشده است. متن یا اعداد به‌صورت خودکار حدس زده نمی‌شوند.",
                            color = Color(0xFF8A4B08),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("صفحات اسکن‌شده", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text("${pages.size} صفحه", color = Color.Gray)
                }
            }
            if (pages.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("هنوز تصویری اضافه نشده است.", color = Color.Gray)
                    }
                }
            } else {
                items(pages.toList()) { file ->
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val bmp = remember(file) { BitmapFactory.decodeFile(file.absolutePath) }
                            if (bmp != null) {
                                Image(bmp.asImageBitmap(), null, Modifier.size(64.dp, 76.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(file.name, fontWeight = FontWeight.Medium)
                                Text("تصویر آمادهٔ خروجی PDF", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { pages.remove(file); file.delete() }) {
                                Icon(Icons.Default.Delete, contentDescription = "حذف صفحه", tint = Color(0xFFB3261E))
                            }
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = { pdfLauncher.launch("atieh_scan_${timestamp()}.pdf") },
                    enabled = pages.isNotEmpty() && !busy,
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("ساخت PDF از ${pages.size} صفحه")
                }
            }
            item {
                Text(
                    "نسخهٔ آزمایشی: ثبت دوربین، ورود از گالری و ساخت PDF چندصفحه‌ای فعال است. تشخیص خودکار جدول و OCR دقیق پس از اتصال و ارزیابی مدل فارسی واقعی فعال خواهد شد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }
        }
    }
}

private fun timestamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

private fun writePdf(context: Context, destination: Uri, files: List<File>) {
    require(files.isNotEmpty()) { "هیچ صفحه‌ای برای تبدیل وجود ندارد." }
    val document = PdfDocument()
    try {
        files.forEachIndexed { index, file ->
            val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                ?: throw IllegalStateException("خواندن تصویر ${file.name} ناموفق بود")
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, index + 1).create()
            val page = document.startPage(pageInfo)
            val bounds = RectF(24f, 24f, 571f, 818f)
            val scale = minOf(bounds.width() / bitmap.width, bounds.height() / bitmap.height)
            val width = bitmap.width * scale
            val height = bitmap.height * scale
            val left = (595f - width) / 2f
            val top = (842f - height) / 2f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            page.canvas.drawBitmap(bitmap, null, RectF(left, top, left + width, top + height), paint)
            document.finishPage(page)
            bitmap.recycle()
        }
        context.contentResolver.openOutputStream(destination)?.use { document.writeTo(it) }
            ?: throw IllegalStateException("امکان ذخیره فایل PDF وجود ندارد")
    } finally {
        document.close()
    }
}
