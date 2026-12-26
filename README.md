# Kare - Manga Translator

**An Android manga and webtoon reader that translates pages into Turkish.**

Kare detects the text on a page, translates it and typesets the result into a copy of the page. You can switch back to the original at any time or export the translated image.

[![Android](https://github.com/KerimDemirkaynak/Kare/actions/workflows/android.yml/badge.svg)](https://github.com/KerimDemirkaynak/Kare/actions/workflows/android.yml)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue)](LICENSE)

[Download](https://github.com/KerimDemirkaynak/Kare/releases) · [User guide (Turkish)](docs/guide-tr.md)

## Features

- **Page and chapter translation:** Translate a single page, turn on automatic translation, or create a separate `-tr.cbz` when downloading a chapter.
- **On-device engines:** Translation with Google ML Kit. Optional PaddleOCR (PP-OCRv5 / v6).
- **Reading modes:** Right-to-left, left-to-right, vertical, Webtoon and spaced vertical.
- **File support:** PDF, CBZ/ZIP, individual images and local folders.
- **Sources:** Search and download chapters with many Mihon-compatible extensions.
- **Library:** Categories, history, update notifications and backups.

## Installation

Requires Android 8.0 (API 26) or later.

| Edition | Best for |
| --- | --- |
| **Standard** | A smaller install with ML Kit and optional PaddleOCR |
| **Tesseract** | English pages where a second OCR pass with Tesseract may help |

Both editions are the same app, so only one can be installed at a time.

> **Before updating:** In-place updates require APKs signed with the same key. GitHub Actions builds use a temporary debug key. Back up your library before uninstalling a previous build.

## Quick start

1. Open a file or folder, or add a trusted extension repository under **Browse**.
2. Select the source language in **Settings**.
3. Tap the center of the page, then tap **Translate**.

Download the language models before going offline. Decorative fonts, unusual letter spacing and text over artwork can reduce recognition quality.

## Privacy and security

- Local OCR and ML Kit translation do not send your images to a server. ML Kit text recognition uses Google Play services.
- If you choose remote OCR, **page images** are sent to the server you configure.
- DeepL, OpenAI, Gemini, Claude, DeepSeek, Grok, NVIDIA and OpenRouter receive the **recognized text**. These services may charge for usage.
- Extensions run with Kare's permissions and can access sensitive app data. Install extensions only from publishers you trust. No repository is enabled by default.
- Backups are not encrypted. They do not include API keys, extensions or chapter files.

## Building

### GitHub Actions

Fork the repository and go to **Actions → Android → Run workflow**. When the run finishes, download the ZIP from **Artifacts**. It contains the APK and its SHA-256 checksum. No signing secrets or API keys are required.

### Local build

Install JDK 21 and the Android SDK command-line tools. Set `JAVA_HOME` and `ANDROID_HOME`, add `sdkmanager` to your PATH and accept the SDK licenses. The first build needs an internet connection.

```sh
sdkmanager "platforms;android-37.0" "build-tools;35.0.0"
# AGP 8.9.2 expects the "android-37" name: apply the copy step from .github/workflows/android.yml

# Standard
bash ./gradlew --max-workers=2 -ParmOnly :app:assembleDebug :app:testDebugUnitTest

# Tesseract
bash ./gradlew --max-workers=2 -ParmOnly -Ptesseract :app:assembleDebug :app:testDebugUnitTest
```

On Windows, use `gradlew.bat` in place of `bash ./gradlew`. The output is `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`. Both commands write to the same file, so copy the first APK before building the other edition. Omit `-ParmOnly` to build all ABI splits and a universal APK.

For an unsigned release, run `:app:assembleRelease` and follow the [Android signing guide](https://developer.android.com/studio/publish/app-signing). Never commit a keystore or passwords.

### Tests

The test report is at `app/build/reports/tests/testDebugUnitTest/index.html`. Tests that need private samples, models or extensions are skipped if those files are missing from `fixtures/`.

To check Mihon class compatibility offline (this does not prove full runtime compatibility):

```sh
python3 tools/check_extensions.py app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

## Credits and license

Developed by [Kerim Demirkaynak](https://github.com/KerimDemirkaynak). Distributed under the [Apache License 2.0](LICENSE).

Kare includes modified code, icons and translations from [Mihon](https://github.com/mihonapp/mihon) and Tachiyomi contributors. For third-party licenses, see [NOTICE](NOTICE), the [asset licenses](app/src/main/assets) and the [Tesseract credits](app/src/tesseract/assets/Tesseract.txt).
