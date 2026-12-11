package com.hasan.statementscan.ocr

import android.graphics.Bitmap
import com.hasan.statementscan.data.SettingsStore
import com.hasan.statementscan.imaging.ImageIO
import com.hasan.statementscan.model.InvalidJsonException
import com.hasan.statementscan.model.Statement
import com.hasan.statementscan.model.StatementParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Online engine: sends the page image to the Claude Messages API and parses the JSON answer. */
class VisionLlmEngine(
    private val settings: SettingsStore,
    private val http: OkHttpClient
) : OcrEngine {
    override val id = "claude-vision"

    override suspend fun recognize(
        page: Bitmap,
        pageIndex: Int,
        onProgress: (Float, String) -> Unit
    ): Statement = withContext(Dispatchers.IO) {
        val s = settings.state.value
        if (s.apiKey.isBlank()) {
            throw OcrException(OcrException.Kind.API_KEY_MISSING, "کلید API در تنظیمات وارد نشده است")
        }
        onProgress(0.05f, "آماده‌سازی تصویر")
        val b64 = ImageIO.toJpegBase64(page, maxSide = 2048, quality = 90)

        var previousAnswer: String? = null
        var lastError: Exception? = null
        for (attempt in 0..1) {
            onProgress(0.15f + 0.4f * attempt, if (attempt == 0) "ارسال به Claude و خواندن جدول…" else "پاسخ نامعتبر بود؛ تلاش مجدد…")
            val answer = callApi(s.model, s.apiKey, b64, previousAnswer)
            try {
                val st = StatementParser.parse(answer)
                onProgress(1f, "تحلیل پاسخ")
                return@withContext st
            } catch (e: InvalidJsonException) {
                lastError = e
                previousAnswer = answer
            }
        }
        throw OcrException(OcrException.Kind.INVALID_JSON, "پاسخ مدل JSON معتبر نبود (حتی بعد از یک تلاش مجدد)", lastError)
    }

    private suspend fun callApi(model: String, apiKey: String, imageB64: String, previous: String?): String {
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", 16000)
            put("system", SYSTEM_PROMPT)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        addJsonObject {
                            put("type", "image")
                            putJsonObject("source") {
                                put("type", "base64")
                                put("media_type", "image/jpeg")
                                put("data", imageB64)
                            }
                        }
                        addJsonObject {
                            put("type", "text")
                            put("text", USER_PROMPT)
                        }
                    }
                }
                if (previous != null) {
                    addJsonObject {
                        put("role", "assistant")
                        put("content", previous.take(30000).trim().ifEmpty { "{}" })
                    }
                    addJsonObject {
                        put("role", "user")
                        put("content", "خروجی قبلی JSON معتبر و کامل نبود. دوباره کل جدول را بخوان و فقط یک JSON معتبر و کامل (بدون هیچ متن اضافه و بدون markdown) برگردان.")
                    }
                }
            }
        }.toString()

        val req = Request.Builder()
            .url(API_URL)
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        val resp = try {
            http.newCall(req).await()
        } catch (e: UnknownHostException) {
            throw OcrException(OcrException.Kind.NO_INTERNET, "اتصال اینترنت برقرار نیست", e)
        } catch (e: ConnectException) {
            throw OcrException(OcrException.Kind.NO_INTERNET, "اتصال به سرور برقرار نشد", e)
        } catch (e: SocketTimeoutException) {
            throw OcrException(OcrException.Kind.NO_INTERNET, "پاسخی از سرور نرسید (timeout)", e)
        } catch (e: IOException) {
            throw OcrException(OcrException.Kind.NO_INTERNET, "خطای شبکه: ${e.message}", e)
        }

        return resp.use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw mapHttp(r.code, text)
            val root = try { Json.parseToJsonElement(text) as JsonObject } catch (e: Exception) {
                throw OcrException(OcrException.Kind.SERVER, "پاسخ سرور قابل خواندن نبود", e)
            }
            val content = root["content"] as? JsonArray ?: JsonArray(emptyList())
            content.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                if ((o["type"] as? JsonPrimitive)?.content == "text") (o["text"] as? JsonPrimitive)?.content else null
            }.joinToString("")
        }
    }

    private fun mapHttp(code: Int, body: String): OcrException {
        val parsedMsg: String? = try {
            ((Json.parseToJsonElement(body) as JsonObject)["error"] as? JsonObject)
                ?.get("message")?.let { (it as? JsonPrimitive)?.content }
        } catch (e: Exception) {
            null
        }
        val msg = parsedMsg ?: body.take(200)
        return when {
            code == 401 || code == 403 -> OcrException(OcrException.Kind.INVALID_API_KEY, "کلید API نامعتبر است یا دسترسی ندارد")
            code == 404 -> OcrException(OcrException.Kind.MODEL_MISSING, "مدل پیدا نشد؛ نام مدل را در تنظیمات بررسی کنید ($msg)")
            code == 429 || code == 529 -> OcrException(OcrException.Kind.RATE_LIMIT, "محدودیت درخواست یا شلوغی سرور؛ کمی بعد دوباره تلاش کنید")
            code == 400 && msg.contains("image", ignoreCase = true) -> OcrException(OcrException.Kind.BAD_IMAGE, "تصویر پذیرفته نشد: $msg")
            else -> OcrException(OcrException.Kind.SERVER, "خطای سرور ($code): $msg")
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                cont.resume(response)
            }
        })
    }

    companion object {
        const val API_URL = "https://api.anthropic.com/v1/messages"

        val SYSTEM_PROMPT = """
این تصویر یک جدول فارسی است (صورت‌حساب راننده). فقط JSON معتبر برگردان، بدون توضیح و بدون markdown.
اعداد فارسی را به لاتین تبدیل کن.
اگر خانه‌ای خوانا نیست مقدار null بگذار و در فیلد warnings توضیح بده، هرگز حدس نزن.

نکات مهم این فرم:
- در فونت این فرم، رقم صفر فارسی «۰» به شکل یک نقطه کوچک (·) چاپ شده است. نقطه داخل عدد یعنی رقم 0 (مثلاً «۸·» یعنی 80 و «۱۵······» یعنی 15000000). خانه‌ای که فقط یک نقطه دارد یعنی مقدار 0.
- خانه‌ای که کاملاً خالی است (بدون هیچ نقطه‌ای) مقدار null می‌گیرد و نیازی به warning ندارد.
- جدول راست‌به‌چپ است؛ ستون‌ها از راست: ردیف، تاریخ، مبداء، مقصد، کیلومتر، ساعات در اختیار، عوارض بزرگراه، هتل، غذا، عوارض، سری.
- تاریخ‌ها شمسی و با قالب YYYY/MM/DD (مثلاً 1405/07/01) باشند.
- حروف عربی را فارسی کن (ي→ی، ك→ک).
- همه ردیف‌ها را بدون جاافتادن و بدون تکرار بخوان؛ شماره ردیف‌ها را از ستون «ردیف» بردار نه از شمارش خودت.
- اگر خانه‌ای زیر سایه، گیره فلزی یا چیز دیگری پنهان یا ناقص دیده می‌شود: مقدار قابل‌خواندن را بنویس (یا null اگر هیچ نیست)، confidence همان ردیف را "low" بگذار، نام فیلد را در low_fields ردیف بیاور و در warnings توضیح بده.

قالب خروجی دقیقاً این است:
{
  "header": {"company": "", "report_date": "1405/08/17", "driver_code": "", "driver_name": "", "vehicle": "", "month": "", "page": "", "total_pages": ""},
  "rows": [{"row": 1, "date": "1405/07/01", "origin": "", "destination": "", "km": 80, "hours": 0, "highway_toll": null, "hotel": 0, "food": 0, "tolls": 0, "serial": 439, "confidence": "high", "low_fields": []}],
  "warnings": []
}
- confidence فقط "high" یا "low" است. low_fields آرایه‌ای از نام فیلدها (مثلاً ["serial"]) است.
- driver_name نام کامل راننده بعد از «صورت حساب:»، month فقط نام ماه شمسی (مثل «مهر»)، vehicle پلاک به ترتیب خوانش راست‌به‌چپ، page و total_pages از «صفحه: X از Y».
""".trim()

        const val USER_PROMPT = "جدول این صورت‌حساب را کامل استخراج کن و فقط JSON برگردان."
    }
}
