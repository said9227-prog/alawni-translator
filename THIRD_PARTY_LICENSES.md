# Third-Party Licenses & Notices

## 1. Upstream Inspiration & Architecture Attribution
- **offline-translator** (`https://github.com/DavidVentura/offline-translator`)
  - License: GNU General Public License v3.0 or later (GPL-3.0-or-later)
  - Role: Architectural foundation for offline privacy-first translation, local SQLite storage, automatic language detection, TTS, and model catalog management.

## 2. Offline Translation & Model Ecosystems
- **Mozilla Firefox Translations / Bergamot Model Registry** (`mozilla/firefox-translations-models`)
  - License: MPL-2.0 / CC-BY-4.0 (varies per dataset/model)
  - Role: Curated `models.json` catalog, resumable HTTP Range download, and SHA-256 verification.
- **Google ML Kit On-Device Translation & Language ID** (`com.google.mlkit:translate`, `com.google.mlkit:language-id`)
  - License: Google APIs Terms of Service (`https://developers.google.com/ml-kit/terms`)
  - Role: Active on-device neural machine translation and language detection for Arabic (`ar`), English (`en`), and Indonesian (`id`).

## 3. AndroidX, Kotlin, Networking & Persistence
- **AndroidX Compose, Lifecycle, Navigation, Room, DataStore**: Apache License 2.0
- **Kotlin Coroutines & Kotlinx Serialization**: Apache License 2.0
- **OkHttp & Logging Interceptor**: Apache License 2.0
- **Robolectric & JUnit**: MIT / Eclipse Public License 1.0

## 4. Bundled Typography
- **Plus Jakarta Sans, Cairo, JetBrains Mono**: SIL Open Font License 1.1 (OFL-1.1)
