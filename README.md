# 2OCR — Persian Form Reader

Persian RTL Android application. OCR is performed locally on the phone; the app has no API key, account, cloud OCR service, or Android INTERNET permission.

## Implemented in this repository
- Android app identity: `ir.atieh.twoocr`, version 1.0.0, minSdk 26.
- CameraX capture and image import through Android's file picker.
- Multi-page PDF import through PdfRenderer (300-DPI target rasterization).
- Multi-page PDF export.
- Offline Persian OCR using Tesseract 5 and the official `fas` LSTM model from `tessdata_best`.
- Persian/Arabic digit normalization, Persian yeh/kaf normalization, preliminary date/row parsing, row-gap and implausible km/hour warnings, and basic totals.
- OCR processing runs on an IO coroutine. Recognized text and preliminary extracted rows are shown with a review warning.

## Known limitations — do not treat as production-validated
The official general-purpose Persian Tesseract model is not trained specifically for the Atieh driver statement layout. The current row parser is heuristic and does not yet reliably reconstruct all 11 columns, per-cell confidence, merged multi-page table rows, or the exact 38-row acceptance sample. The current result dialog is a review/debug view, not a fully editable spreadsheet grid.

XLSX/CSV export, Room-backed scan history, per-cell editing, full column geometry/table detection, robust perspective correction, and validation against the actual 38-row sample remain follow-up work. Exact acceptance values must be checked against the real sample image/PDF; they must never be hardcoded to force a passing test.

## Model source
The build workflow downloads `fas.traineddata` from:
https://raw.githubusercontent.com/tesseract-ocr/tessdata_best/main/fas.traineddata

The model is bundled into the APK under `assets/tessdata` so OCR works offline after installation. Tesseract documentation explains the model families and language data: https://tesseract-ocr.github.io/tessdoc/Data-Files.html

## Build
GitHub Actions uses JDK 17 and Gradle 8.11.1, downloads the Persian model, runs unit tests, and builds a debug APK. No signing secrets are needed.

Open **Actions → 2OCR Android Debug APK → Artifacts → 2ocr-debug-apk**.
