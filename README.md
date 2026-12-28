# Kare

Kare is an Android manga and webtoon reader that translates pages into the language you choose. It detects text, translates it and draws the typeset result into a copy of the page. You can switch back to the original at any time or export the translated image.

**Version 0.4.4** · Android 8.0+ (API 26) · `app.kare.reader` · [Turkish user guide](docs/guide-tr.md)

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

## Reading and translation

- Open a PDF, a CBZ/ZIP, individual images or a local folder. Add trusted source extensions to search catalogs and download chapters.
- Tap the center of a page to reveal the reader controls. Use the reading-mode button at the bottom left to select right-to-left, left-to-right, vertical paging, continuous Webtoon or spaced vertical reading. Kare remembers the mode per series and the last page per chapter.
- Set the source language in Settings. Tap **Translate** to process one page or enable automatic translation in the reader settings. In Webtoon mode, Kare also checks for text across adjacent image boundaries.
- Select chapter translation when downloading to keep the original CBZ and save a separate file for each translation, such as `-tr.cbz` or `-de.cbz`. You can also translate an existing download from the download queue.
- Use the library to organize titles, resume reading, check for updates and back up reading progress. Store backups securely. They are unencrypted and exclude chapter files, extensions and API keys.

### Choose a translation language

Under **Settings**, choose the source language printed on the page and a different **Translation language**, then tap **Save**. **System default** follows your device language and falls back to English when unsupported. On English devices the initial source is Japanese. A saved language takes precedence over the system default. Changing the interface language only changes menu labels.

- **ML Kit** lists the languages supported by the installed SDK. Offline translation requires models for the selected pair.
- **DeepL** starts with a built-in list. Enter your key and plan, then use the language refresh button to retrieve the current list of supported text translation languages from DeepL. This request sends no manga content.
- **AI providers** use a general language list. Availability and quality depend on your chosen model. External API keys stay in memory. After restart Kare uses ML Kit until you configure the external provider again.

In the download queue, choose **Translate** again after switching languages to create an additional copy. Kare opens the copy matching your current selection when available. Earlier Turkish downloads remain available by selecting Turkish.

Decorative lettering, unusual spacing and text over detailed art can reduce recognition quality.

## OCR, translation and privacy

Google ML Kit provides the default on-device translation. Download the necessary language models before going offline. ML Kit text recognition uses Google Play services. The Tesseract edition bundles English recognition data and can combine Tesseract with ML Kit.

Under **More → Settings**, you can download PP-OCRv5 English Mobile or PP-OCRv6 Small for local inference with ONNX Runtime. Both share a detector. Kare verifies model sizes and SHA-256 hashes before installation. Model weights are downloaded separately from [PaddlePaddle](https://huggingface.co/PaddlePaddle).

Remote OCR sends images to the configured server. Optional providers such as DeepL, OpenAI, Gemini, Claude, DeepSeek, Grok, NVIDIA and OpenRouter receive recognized text and may charge for usage. Keep keys out of source control.

Kare supports many Mihon-compatible extensions. Add a trusted HTTPS repository in Browse or import an extension APK. Check the publisher and certificate before installation. Extensions run with Kare's permissions and can access sensitive app data. Compatibility depends on the extension, its upstream site and the APIs it uses. No extension repository is enabled by default.

## Build locally

Install JDK 21 and the Android SDK command-line tools. Set `JAVA_HOME` and `ANDROID_HOME`, add `sdkmanager` to your PATH and accept the Android SDK licenses. The repository includes Gradle Wrapper 8.11.1. The first build needs internet access to Google Maven, Maven Central, the Gradle services and JitPack.

```sh
sdkmanager "platforms;android-37" "build-tools;35.0.0"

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
