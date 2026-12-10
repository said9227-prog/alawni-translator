# ALAWNI TRANSLATOR — العوني للترجمة

Professional Android Offline + Online Translation Application for **Arabic (`ar`)**, **English (`en`)**, and **Indonesian (`id`)**, inspired by [`DavidVentura/offline-translator`](https://github.com/DavidVentura/offline-translator).

## Key Features

1. **Six Translation Directions**:
   - Arabic ↔ English (`ar` ↔ `en`)
   - English ↔ Indonesian (`en` ↔ `id`)
   - Arabic ↔ Indonesian (`ar` ↔ `id`) — via transparent two-step English pivot (`ar → en → id` and `id → en → ar`) offline, displaying intermediate English clearly without pretending direct offline weights exist.
2. **Automatic Language Detection**:
   - Hybrid detector combining `com.google.mlkit:language-id` with deterministic Arabic Unicode script (`0x0600–0x06FF`) and Indonesian/English lexical heuristics.
3. **Three Translation Modes**:
   - **OFFLINE**: Runs strictly on-device (`MlKitOfflineTranslationEngine`), zero network access.
   - **ONLINE**: Uses user-configured HTTPS provider (`LibreTranslate`, `DeepL`, `Google Cloud`, `OpenAI-Compatible`, or `Custom JSON`).
   - **AUTO**: Uses online provider when connected & configured, with automatic fallback to offline translation.
4. **Offline Model Management (< 500 MB budget)**:
   - Separately downloadable ML Kit language packs (~30 MB each for `ar`, `en`, `id` = ~90 MB total).
   - Mozilla Firefox Translations / Bergamot `models.json` catalog sync, HTTP `Range` pause/resume downloader, SHA-256 integrity verification, and model deletion.
   - Single-active-translator RAM guard with post-translation memory release.
5. **WhatsApp & Messaging Integration (Privacy-Safe)**:
   - Zero Accessibility Service surveillance.
   - `ACTION_SEND` intake from WhatsApp / messaging apps.
   - `ACTION_PROCESS_TEXT` translucent Quick Translate overlay when selecting text inside WhatsApp.
   - Direct "Share to WhatsApp" and one-tap Clipboard Copy.
   - Optional user-permitted floating translation bubble (`SYSTEM_ALERT_WINDOW`).
6. **SQLite History, Favorites & Online Cache**:
   - Local Room SQLite database with live search, favorite toggling, individual/bulk deletion, and SHA-256-keyed online response cache.
7. **Arabic RTL & Emerald Material 3 UI**:
   - Emerald Green, crisp White, and Obsidian Dark themes with bundled `Cairo` (Arabic + Latin), `Plus Jakarta Sans`, and `JetBrains Mono` fonts.
8. **Android Text-to-Speech (TTS)**:
   - Supports Arabic, English, and Indonesian with offline voice preference and adjustable speech speed (`0.5x – 1.75x`).

## Build via GitHub Actions

Push to `main`/`master` or trigger **Actions → Alawni Translator Android CI** (`workflow_dispatch`).
The workflow runs:
- `./gradlew :app:testDebugUnitTest`
- `./gradlew :app:assembleDebug` (and `assembleRelease` when signing secrets are configured)
- APK size & `arm64-v8a` native library inspection
- Artifact uploads (`alawni-translator-apk`, `test-reports`, `build-logs`)

## Installation

1. Download `alawni-translator-apk` from the GitHub Actions workflow run artifacts.
2. Install the APK on Android 7.0+ (optimized for Android 12 ARM64).
3. Open **Models** tab to download the `ar`, `en`, and `id` offline packs (~90 MB total).

## License

Licensed under **GPL-3.0-or-later**. See `LICENSE` and `THIRD_PARTY_LICENSES.md`.
