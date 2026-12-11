# اسکنر صورت‌حساب رانندگان (StatementScan)

اپ اندروید (Kotlin + Jetpack Compose + Material 3، minSdk 26، رابط کاملاً RTL) که جدول فارسی صورت‌حساب را از **عکس** یا **PDF** می‌خواند و به جدول ساختاریافته (قابل ویرایش، با جمع‌ها و هشدارها) تبدیل می‌کند و خروجی **xlsx** و **CSV (UTF-8 BOM)** می‌دهد.

## ساختار پوشه‌ها
```
StatementScan/
├─ settings.gradle.kts / build.gradle.kts / gradle.properties
├─ gradle/libs.versions.toml            ← نسخه‌ها (AGP 8.7.3، Kotlin 2.1.0، Compose BOM 2024.12.01، …)
├─ gradle/wrapper/gradle-wrapper.properties   (Gradle 8.9)
├─ .github/workflows/android.yml        ← build APK + unit test روی GitHub Actions
└─ app/
   ├─ build.gradle.kts
   └─ src/
      ├─ main/java/com/hasan/statementscan/
      │  ├─ App.kt, MainActivity.kt
      │  ├─ model/    Models, Normalizer(+Jalali), StatementParser, StatementValidator   (Kotlin خالص، تست‌پذیر)
      │  ├─ ocr/      OcrEngine, VisionLlmEngine (Claude)، PaddleOcrEngine (ONNX)، TableBuilder، ModelStore
      │  ├─ imaging/  ImageIO (HEIC/EXIF، PdfRenderer 300dpi)، Preprocess (کنتراست، نویز، تشخیص تاری)
      │  ├─ data/     SettingsStore (EncryptedSharedPreferences)، Room (تاریخچه)
      │  ├─ export/   Exporter (CSV + xlsx بدون کتابخانه خارجی)
      │  └─ ui/       Home، Camera(CameraX)، Result(جدول+تصویر+ویرایش)، Settings، History
      ├─ main/assets/models/              ← (اختیاری) مدل‌های آفلاین
      └─ test/…                           ← unit test با نمونه ۳۸ ردیفی
```

## Build
### با GitHub (پیشنهادی)
1. محتویات همین پوشه را در یک repo بریزید و push کنید (شاخه `main` یا `master`).
2. در تب **Actions** گردش‌کار «Android CI» اجرا می‌شود؛ فایل `app-debug.apk` در Artifacts است. (Gradle wrapper نیاز نیست؛ workflow خودش Gradle 8.9 را نصب می‌کند.)
3. یک job جدا (`unit-tests`) تست‌ها را اجرا و گزارش را آپلود می‌کند؛ شکست تست جلوی ساخت APK را نمی‌گیرد.

### محلی (Android Studio)
پوشه را باز کنید (Android Studio Ladybug یا جدیدتر، JDK 17) و Sync کنید. برای ساخت از ترمینال یک‌بار `gradle wrapper --gradle-version 8.9` بزنید تا `gradlew` ساخته شود (فایل jar رپر داخل zip نیست).

## تنظیم API key (موتور آنلاین)
اپ → ⚙ تنظیمات → **API key** را وارد کنید و «ذخیره». کلید فقط در `EncryptedSharedPreferences` نگهداری می‌شود و در کد/Gradle نیست.
نام مدل قابل تغییر است؛ پیش‌فرض `claude-sonnet-5-5` (آخرین Sonnet). اگر خطای «مدل پیدا نشد» دیدید نام را در تنظیمات عوض کنید.

## موتور آفلاین (PaddleOCR + ONNX Runtime Mobile)
سه فایل لازم است (حجم مدل‌ها داخل پروژه نیست؛ بدون دسترسی اینترنت از این محیط نتوانستم لینک مستقیم را راستی‌آزمایی کنم):

| فایل | چیست | از کجا |
|---|---|---|
| `det.onnx` | تشخیص ناحیه متن (DB) | مدل `Multilingual_PP-OCRv3_det_infer` (یا ch_PP-OCRv4_det) از مستندات PaddleOCR، تبدیل به ONNX |
| `rec.onnx` | تشخیص حروف عربی/فارسی (CTC) | مدل `arabic_PP-OCRv3_rec_infer` از مستندات PaddleOCR، تبدیل به ONNX |
| `dict.txt` | دیکشنری حروف | فایل `ppocr/utils/dict/arabic_dict.txt` در ریپوی PaddleOCR (باید همان دیکشنری مدل rec باشد) |

تبدیل به ONNX (روی کامپیوتر): `pip install paddle2onnx` و سپس
`paddle2onnx --model_dir <پوشه_مدل> --model_filename inference.pdmodel --params_filename inference.pdiparams --save_file rec.onnx --opset_version 11`
(خروجی‌های PaddleOCR به‌صورت پیش‌فرض ابعاد پویا دارند.) اگر مدل‌های ONNX آماده (مثلاً در مخزن مدل‌های RapidOCR) پیدا کردید، می‌توانید مستقیم استفاده کنید.

محل قرار دادن: یا از **تنظیمات ← وارد کردن** سه فایل را انتخاب کنید، یا قبل از build در `app/src/main/assets/models/` با همین سه نام بگذارید.

## قالب خروجی و اعتبارسنجی
خروجی دقیقاً طبق schema شما (`header`, `rows`, `warnings`) است. دو فیلد اختیاری اضافه دارد: `low_fields` در هر ردیف (برای رنگی‌کردن خود سلول مشکوک) و `src_page` (فقط داخلی). بعد از OCR:
- ارقام فارسی/عربی → لاتین، یکدست‌سازی ی/ي و ک/ك، تاریخ شمسی `YYYY/MM/DD`
- بررسی هم‌ماه‌بودن تاریخ‌ها (و تطبیق با ماه هدر)، پشت‌سرهم‌بودن شماره ردیف‌ها، ناسازگاری کیلومتر/ساعت (کمتر از ۱۰ کیلومتر به ازای هر ساعت، مثل ۸۰ کیلومتر با ۱۰ ساعت)
- جمع کیلومتر، جمع ساعت، تعداد و جمع عوارض بزرگراه (+ هتل/غذا/عوارض)
- رنگ سلول‌ها: زرد = کم‌اطمینان، قرمز = خالی/نامعتبر، بنفش = ناسازگار. لمس سلول = ویرایش دستی (حذف ردیف هم از همان پنجره).

نکته فرم: در این فرم رقم صفر «۰» به شکل نقطه چاپ شده (۸۰ ← «۸·»). prompt مدل و موتور آفلاین این را در نظر گرفته‌اند.

## تست پذیرش
`app/src/test/.../StatementValidatorTest.kt` نمونه «آتیه تعاون سپاهان، صفحه ۱۴۲ از ۱۷۸، مهر ۱۴۰۵» را (۳۸ ردیف) بررسی می‌کند: ۳۸ ردیف، جمع کیلومتر ۴۴۴۰، جمع ساعت ۱۹۰، ۷ ردیف با عوارض بزرگراه ۱۵٬۰۰۰٬۰۰۰، فقط ردیف ۳۱ ناسازگار، و ردیف‌های ۱۱ و ۱۲ و ۲۵ کم‌اطمینان.
اجرا: `gradle testDebugUnitTest`. این تست‌ها **منطق parse/validate/جمع** را روی خروجی فرضی مدل می‌سنجند؛ خود خواندن عکس را فقط اجرای واقعی اپ با API key می‌سنجد.

## محدودیت‌های شناخته‌شده
- موتور آنلاین دقیق‌ترین است؛ موتور آفلاین «تقریبی» است (ارقام فارسی چاپی را معمولاً خوب می‌خواند ولی تضمینی نیست) و ستون‌ها را با نسبت‌های ثابت همین فرم (`TableBuilder.COLUMNS`) تشخیص می‌دهد؛ برای فرم دیگر باید آن نسبت‌ها را عوض کنید.
- ML Kit Document Scanner به Google Play Services نیاز دارد؛ اگر نبود، اپ خودکار به CameraX می‌رود (بدون برش خودکار).
- HEIC فقط روی اندروید ۹ (API 28) به بالا خوانده می‌شود.
- ML Kit Text Recognition برای فارسی عمداً استفاده نشده است.
