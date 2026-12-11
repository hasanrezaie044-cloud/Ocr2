package com.hasan.statementscan.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hasan.statementscan.App
import com.hasan.statementscan.data.EngineType
import com.hasan.statementscan.data.ScanEntity
import com.hasan.statementscan.data.Settings
import com.hasan.statementscan.imaging.ImageIO
import com.hasan.statementscan.imaging.PdfDoc
import com.hasan.statementscan.imaging.Preprocess
import com.hasan.statementscan.model.Field
import com.hasan.statementscan.model.Report
import com.hasan.statementscan.model.Statement
import com.hasan.statementscan.model.StatementMerge
import com.hasan.statementscan.model.StatementParser
import com.hasan.statementscan.model.StatementValidator
import com.hasan.statementscan.ocr.ModelStore
import com.hasan.statementscan.ocr.OcrEngine
import com.hasan.statementscan.ocr.OcrException
import com.hasan.statementscan.ocr.VisionLlmEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

sealed interface Screen {
    data object Home : Screen
    data object Camera : Screen
    data object Result : Screen
    data object History : Screen
    data object Settings : Screen
}

sealed interface ScanSource {
    data class Images(val uris: List<Uri>) : ScanSource
    data class Pdf(val uri: Uri) : ScanSource
}

data class Processing(val running: Boolean = false, val progress: Float = 0f, val message: String = "")

data class CurrentScan(
    val id: Long?,
    val statement: Statement,
    val imagePaths: List<String>,
    val report: Report
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val sl = (app as App).services
    private val dao = sl.db.scanDao()

    private val _screen = MutableStateFlow<Screen>(Screen.Home)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _processing = MutableStateFlow(Processing())
    val processing: StateFlow<Processing> = _processing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _current = MutableStateFlow<CurrentScan?>(null)
    val current: StateFlow<CurrentScan?> = _current.asStateFlow()

    private val _modelStatus = MutableStateFlow(sl.modelStore.status())
    val modelStatus: StateFlow<ModelStore.Status> = _modelStatus.asStateFlow()

    val settings: StateFlow<Settings> = sl.settings.state
    val history = dao.observeAll()

    private var job: Job? = null

    // ----------------------------------------------------------------- navigation
    fun go(s: Screen) { _screen.value = s }
    fun back() { _screen.value = Screen.Home }
    fun dismissError() { _error.value = null }
    fun showError(msg: String) { _error.value = msg }

    // ----------------------------------------------------------------- settings / models
    fun saveSettings(s: Settings) = sl.settings.save(s)

    fun importModel(uri: Uri, name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                sl.modelStore.import(uri, name)
                sl.paddle.reset()
            } catch (e: Exception) {
                _error.value = "وارد کردن فایل مدل ناموفق بود: ${e.message}"
            }
            _modelStatus.value = sl.modelStore.status()
        }
    }

    // ----------------------------------------------------------------- scanning
    fun cancelScan() { job?.cancel() }

    fun startScan(source: ScanSource) {
        if (_processing.value.running) return
        job?.cancel()
        job = viewModelScope.launch {
            _processing.value = Processing(true, 0f, "در حال آماده‌سازی…")
            try {
                val scan = runScan(source)
                _current.value = scan
                _screen.value = Screen.Result
            } catch (e: CancellationException) {
                _error.value = "پردازش لغو شد"
                throw e
            } catch (e: OcrException) {
                _error.value = e.message ?: "خطای نامشخص"
            } catch (e: Exception) {
                _error.value = "خطا: ${e.message}"
            } finally {
                _processing.value = Processing()
            }
        }
    }

    private suspend fun runScan(source: ScanSource): CurrentScan = withContext(Dispatchers.Default) {
        val ctx = getApplication<Application>()
        val settings = sl.settings.state.value
        val engine: OcrEngine = when (settings.engine) {
            EngineType.VISION -> VisionLlmEngine(sl.settings, sl.http)
            EngineType.OFFLINE -> sl.paddle
        }
        val dir = File(ctx.filesDir, "scans/${System.currentTimeMillis()}").apply { mkdirs() }
        val closeables = mutableListOf<Closeable>()
        val pageStatements = mutableListOf<Statement>()
        val paths = mutableListOf<String>()
        try {
            val total: Int
            val loader: (Int) -> android.graphics.Bitmap
            when (source) {
                is ScanSource.Images -> {
                    total = source.uris.size
                    loader = { i -> ImageIO.decodeUri(ctx, source.uris[i]) }
                }
                is ScanSource.Pdf -> {
                    val doc = PdfDoc(ImageIO.copyToCache(ctx, source.uri))
                    closeables += doc
                    total = doc.pageCount
                    loader = { i -> doc.render(i, 300) }
                }
            }
            if (total == 0) throw OcrException(OcrException.Kind.BAD_IMAGE, "هیچ صفحه‌ای برای پردازش نیست")

            for (i in 0 until total) {
                if (!isActive) throw CancellationException()
                fun prog(p: Float, msg: String) {
                    _processing.value = Processing(true, ((i + p) / total).coerceIn(0f, 1f), "صفحه ${i + 1} از $total: $msg")
                }
                prog(0f, "بارگذاری تصویر")
                val raw = loader(i)
                val work = ImageIO.scaleToMax(raw, WORK_MAX)
                if (work !== raw) raw.recycle()
                val file = File(dir, "page_${i + 1}.jpg")
                ImageIO.saveJpeg(work, file, 88)
                paths += file.absolutePath
                val sharp = Preprocess.sharpness(work)
                prog(0.05f, "بهبود تصویر")
                val input = if (settings.preprocess) Preprocess.enhance(work) else work
                try {
                    val st = engine.recognize(input, i) { p, m -> prog(0.1f + 0.9f * p, m) }
                    var page = st.copy(rows = st.rows.map { it.copy(srcPage = i) })
                    if (sharp < Preprocess.BLUR_THRESHOLD) {
                        page = page.copy(warnings = page.warnings + "تصویر صفحه ${i + 1} احتمالاً تار است؛ نتیجه را با دقت بررسی کنید")
                    }
                    pageStatements += page
                } catch (e: OcrException) {
                    if (e.isFatal || total == 1) throw e
                    pageStatements += Statement(warnings = listOf("پردازش صفحه ${i + 1} ناموفق بود: ${e.message}"))
                } finally {
                    if (input !== work) input.recycle()
                    work.recycle()
                }
            }

            val merged = StatementValidator.normalize(StatementMerge.merge(pageStatements))
            if (merged.rows.isEmpty()) {
                throw OcrException(OcrException.Kind.OTHER, "ردیفی استخراج نشد. " + merged.warnings.joinToString(" "))
            }
            val title = listOf(merged.header.driverName, merged.header.month)
                .filter { it.isNotBlank() }.joinToString(" - ").ifBlank { "اسکن ${merged.rows.size} ردیفی" }
            val id = dao.insert(
                ScanEntity(
                    createdAt = System.currentTimeMillis(), title = title,
                    statementJson = StatementParser.encode(merged), pageCount = total, imageDir = dir.absolutePath
                )
            )
            CurrentScan(id, merged, paths, StatementValidator.validate(merged))
        } finally {
            closeables.forEach { runCatching { it.close() } }
        }
    }

    // ----------------------------------------------------------------- editing
    fun editCell(rowIndex: Int, field: Field, text: String) = update { st ->
        st.copy(rows = st.rows.toMutableList().also { it[rowIndex] = it[rowIndex].with(field, text) })
    }

    fun deleteRow(rowIndex: Int) = update { st ->
        st.copy(rows = st.rows.toMutableList().also { it.removeAt(rowIndex) })
    }

    private fun update(f: (Statement) -> Statement) {
        val cur = _current.value ?: return
        val ns = f(cur.statement)
        _current.value = cur.copy(statement = ns, report = StatementValidator.validate(ns))
        val id = cur.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            dao.get(id)?.let { dao.update(it.copy(statementJson = StatementParser.encode(ns))) }
        }
    }

    // ----------------------------------------------------------------- history
    fun openHistory(id: Long) {
        viewModelScope.launch {
            val e = withContext(Dispatchers.IO) { dao.get(id) } ?: return@launch
            try {
                val st = StatementParser.parse(e.statementJson)
                val imgs = File(e.imageDir).listFiles { f -> f.extension == "jpg" }
                    ?.sortedBy { it.name }?.map { it.absolutePath }.orEmpty()
                _current.value = CurrentScan(e.id, st, imgs, StatementValidator.validate(st))
                _screen.value = Screen.Result
            } catch (ex: Exception) {
                _error.value = "باز کردن اسکن ذخیره‌شده ممکن نشد"
            }
        }
    }

    fun deleteHistory(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.get(id)?.let { File(it.imageDir).deleteRecursively() }
            dao.delete(id)
        }
    }

    companion object {
        private const val WORK_MAX = 2600
    }
}
