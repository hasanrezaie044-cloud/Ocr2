# 2OCR — Persian Form Reader

A Persian RTL Android application with a fully offline-first design. No cloud OCR, API key, account, or network permission is used.

## Current implemented features
- CameraX live preview and photo capture.
- Import images from the Android document picker/gallery.
- Import multi-page PDF files using Android PdfRenderer; pages are rendered locally at 300 DPI.
- Export imported/captured pages as a multi-page PDF.
- Persian RTL interface.
- Separate Android application ID: `ir.atieh.twoocr` (does not update the older `ir.atieh.formocr` installation).

## OCR status — important
The current repository does not contain trained Persian OCR model weights. Therefore, automatic Persian text recognition, table extraction, confidence scoring, row validation, XLSX/CSV export, and Room scan history are not yet implemented. The app deliberately does not fabricate OCR results.

The requested offline OCR engine requires compatible detection and Persian recognition ONNX model files, a documented input/output tensor contract, and validation against real labeled Atieh forms. A synthetic/demo model is not suitable for claiming accuracy.

## Build
GitHub Actions uses JDK 17 and Gradle 8.11.1 to run unit tests and build a debug APK. No signing secrets or API keys are required.

Open **Actions → 2OCR Android Debug APK → Artifacts → 2ocr-debug-apk** to download the APK.
