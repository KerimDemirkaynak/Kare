# Kare - Manga Translator

**An Android manga and webtoon reader that translates pages into the language you choose.**

Kare detects the text on a page, translates it and typesets the result into a copy of the page. You can switch back to the original at any time or export the translated image.

[![Android](https://github.com/KerimDemirkaynak/Kare/actions/workflows/android.yml/badge.svg)](https://github.com/KerimDemirkaynak/Kare/actions/workflows/android.yml)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue)](LICENSE)

[Download](https://github.com/KerimDemirkaynak/Kare/releases) · [User guide (Turkish)](docs/guide-tr.md)

## Features

- **Page and chapter translation:** Translate a single page, turn on automatic translation, or save a separate translated CBZ when downloading a chapter.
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
2. In **Settings**, choose the source and translation languages, then tap **Save**.
3. Tap the center of the page, then tap **Translate**.

Download the language models before going offline. Decorative fonts, unusual spacing and text over artwork can reduce recognition quality.

## Choose a translation language

Under **Settings**, choose the source language printed on the page and a different **Translation language**, then tap **Save**. **System default** follows your device language and falls back to English when unsupported. On English devices the initial source is Japanese. A saved language takes precedence over the system default. Changing the interface language only changes menu labels.

- **ML Kit** lists the languages supported by the installed SDK. Offline translation requires models for the selected pair.
- **DeepL** starts with a built-in list. Enter your key and plan, then use the language refresh button to retrieve the current list of supported text translation languages from DeepL. This request sends no manga content.
- **AI providers** use a general language list. Availability and quality depend on your chosen model. External API keys stay in memory. After restart Kare uses ML Kit until you configure the external provider again.

In the download queue, choose **Translate** again after switching languages to create an additional copy. Kare opens the copy matching your current selection when available. Earlier Turkish downloads remain available by selecting Turkish.

Decorative lettering, unusual spacing and text over detailed art can reduce recognition quality.

## Privacy and security

- Local OCR and ML Kit translation do not send your images to a server. ML Kit text recognition uses Google Play services.
- If you choose remote OCR, **page images** are sent to the server you configure.
- DeepL, OpenAI, Gemini, Claude, DeepSeek, Grok, NVIDIA and OpenRouter receive the **recognized text**. These services may charge for usage.
- Extensions run with Kare's permissions and can access sensitive app data. Install extensions only from publishers you trust. No repository is enabled by default.
- Backups are not encrypted. They do not include API keys, extensions or chapter files.

## Build with GitHub Actions

1. Extract the source archive. Make the contents of the **Kare** folder the root of your Git repository. Include the hidden `.github` directory, `gradlew` and `gradle/wrapper/gradle-wrapper.jar`.
2. Push the repository to GitHub with Actions enabled. The [Android workflow](.github/workflows/android.yml) runs on pushes and pull requests. You can also start it from **Actions → Android → Run workflow** once the workflow is on the default branch.
3. Open the run and download a ZIP from **Artifacts**. Extract it to get an APK and its SHA-256 checksum. Choose **one** edition for your device.

| Artifact | Best for |
| --- | --- |
| `Kare-standard-arm64-debug` | A smaller install with ML Kit and optional PaddleOCR |
| `Kare-tesseract-arm64-debug` | English pages where a second OCR pass with Tesseract may help |

Both jobs build for **arm64-v8a**, run JVM and Robolectric tests, verify the APK signature and check the extension API. No signing secrets, translation API keys or private test files are required.

**Signing matters.** These are test APKs. A fresh runner generates a temporary debug key. Android requires matching signing certificates for in-place updates, including when switching editions. Back up your library before uninstalling a previous build. To distribute updates, sign your release APKs with the same private key every time.

## Build locally

Install JDK 21 and the Android SDK command-line tools. Set `JAVA_HOME` and `ANDROID_HOME`, add `sdkmanager` to your PATH and accept the Android SDK licenses. The repository includes Gradle Wrapper 8.11.1. The first build needs internet access to Google Maven, Maven Central, the Gradle services and JitPack.

```sh
sdkmanager "platforms;android-37.0" "build-tools;35.0.0"
# AGP 8.9.2 expects the "android-37" name: apply the copy step from .github/workflows/android.yml

# Standard edition
bash ./gradlew --max-workers=2 -ParmOnly :app:assembleDebug :app:testDebugUnitTest

# Tesseract edition
bash ./gradlew --max-workers=2 -ParmOnly -Ptesseract :app:assembleDebug :app:testDebugUnitTest
```

On Windows use `gradlew.bat` in place of `bash ./gradlew`. Both commands write to `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`. Copy the first APK before building the other edition. Omit `-ParmOnly` to build additional ABI splits and a universal APK.

For an unsigned ARM64 release, run `bash ./gradlew -ParmOnly :app:assembleRelease`. Add `-Ptesseract` for the Tesseract edition. Find the output in `app/build/outputs/apk/release/` and follow the [Android signing guide](https://developer.android.com/studio/publish/app-signing). Never commit a keystore or passwords.

## Verification

Open `app/build/reports/tests/testDebugUnitTest/index.html` after running the tests. Tests that require private samples, model weights or extension APKs skip when the corresponding inputs are absent from the ignored `fixtures/` directory. Verify live sites, model downloads and recognition quality on a device.

To check the host APK against the Mihon class rules, run the following from the repository root with Python 3. Append paths to trusted extension APKs to inspect their direct references. This offline check cannot establish full runtime compatibility.

```sh
python3 tools/check_extensions.py app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

## Credits and license

Kare by [Kerim Demirkaynak](https://github.com/KerimDemirkaynak). Distributed under the [Apache License 2.0](LICENSE).

Kare incorporates modified code, icons and translations from [Mihon](https://github.com/mihonapp/mihon) and Tachiyomi contributors. See [NOTICE](NOTICE), [asset licenses](app/src/main/assets) and [Tesseract credits](app/src/tesseract/assets/Tesseract.txt) for third-party attribution and license terms.
