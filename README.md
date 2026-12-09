# 2OCR — Persian Offline Form Scanner

2OCR is an Android-native Kotlin application for scanning Persian driver work forms. Camera capture, image import, multi-page PDF import/export and on-device OCR are provided.

## OCR engine

The OCR runtime is the official PaddleOCR Android SDK (ONNX Runtime + OpenCV), using:
- PP-OCRv5 Mobile text detection ONNX model.
- `arabic_PP-OCRv5_mobile_rec` recognition ONNX model. PaddleOCR's multilingual model documentation lists Persian as supported by this Arabic-script recognition model.
- Recognition model dictionary/config file `inference.yml`.

The GitHub Actions workflow downloads the SDK source and model assets during the build and packages them into the APK. No model download, cloud API, account, or internet connection is needed while using the installed app.

Official model sources:
- https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx
- https://huggingface.co/PaddlePaddle/arabic_PP-OCRv5_mobile_rec_onnx
- https://huggingface.co/PaddlePaddle/arabic_PP-OCRv5_mobile_rec

Android runtime uses ONNX Runtime 1.21.1 and OpenCV 4.5.3, following PaddleOCR's Android deployment documentation. The APK is restricted to `arm64-v8a` to avoid bundling unused native ABIs on the target Galaxy S23 FE class of devices.

## Current functionality

- Camera capture, gallery image import, multi-page PDF import and PDF export.
- Offline Persian text detection and recognition.
- Per-text confidence and quadrilateral bounding boxes from PaddleOCR.
- Approximate visual-line grouping; Persian fragments are ordered right-to-left within each line.
- Persian/Arabic digit and letter normalization.
- Model initialization errors are surfaced in the app rather than silently returning an empty OCR result.

## Important validation scope

This is the first PaddleOCR integration stage. It recognizes text regions and groups them into visual lines; it does **not yet** perform reliable 11-column table-cell reconstruction, table grid detection, robust perspective correction, editable spreadsheet review, CSV/XLSX export, or Room history. OCR accuracy on the specific Atieh driver statement layout still requires a real sample image/PDF and on-device validation. Do not treat visual-line grouping as final table parsing.

## Build

GitHub Actions uses JDK 17 and Gradle 8.11.1. It builds a Debug APK only:
`gradle :app:assembleDebug`

Workflow artifacts are published as `2ocr-debug-apk`.
