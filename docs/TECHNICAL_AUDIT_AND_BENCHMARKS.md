# Technical Audit, Engine Evaluation & Benchmark Dataset

## Phase 1–2: Audit of `DavidVentura/offline-translator`
- **Original Repository**: `https://github.com/DavidVentura/offline-translator` (GPL-3.0-or-later)
- **Original Core Engine**: Mozilla Project Bergamot (`bergamot-translator`, a mobile-optimized fork of Marian NMT) compiled via CMake + Android NDK into native `.so` JNI shared libraries (`arm64-v8a`, `armeabi-v7a`, `x86_64`), paired with Mozilla's `firefox-translations-models` GCS registry (`models.json`), `cld2` language detection, SQLite storage, and local TTS.
- **Architectural Constraints Found**:
  1. `bergamot-translator` is not published as an official Maven/JitPack `.aar` and requires cross-compiling `marian-dev`, `ruy`/`OpenBLAS`, `sentencepiece`, `pcre2`, and `yaml-cpp` via NDK CMake.
  2. Mozilla's `firefox-translations-models` repository publishes direct English-anchored pairs (`ar-en`, `en-ar`, `id-en`, `en-id`) in `base`/`base-memory`/`tiny` INT8 `.intgemm.alphas.bin` (~31–36 MB each) and does **not** ship a direct `ar-id` or `id-ar` model—requiring a two-step pivot through English (`ar → en → id` and `id → en → ar`).

## Phase 3–4: Engine Compatibility & Model Size Evaluation

| Engine / Model Option | `ar ↔ en` | `id ↔ en` | `ar ↔ id` | Approx. Size (AR+EN+ID) | ARM64 Support | Build Integration |
|---|---|---|---|---|---|---|
| **Mozilla Bergamot / Marian NMT** | Direct (`ar-en`, `en-ar`) | Direct (`id-en`, `en-id`) | 2-Step Pivot via `en` | ~133 MB (`base-memory` 4 pairs) | Requires custom NDK CMake (`ruy` + `OpenBLAS`) | Heavy C++ submodule build; not on Maven |
| **OPUS-MT (ONNX Runtime)** | Direct (exported) | Direct (exported) | 2-Step Pivot via `en` | ~220–350 MB (quantized INT8) | `onnxruntime-android` (`arm64-v8a`) | Requires external Python ONNX conversion & SentencePiece JNI |
| **ML Kit On-Device NMT (`17.0.3`)** | Direct | Direct | Explicit 2-Step Pivot (`ar→en→id`) | **~90 MB** (~30 MB × 3 packs) | Native `.so` (`arm64-v8a`, `armeabi-v7a`) | Official Gradle dependency (`com.google.mlkit:translate`) |

### Selected Architecture for Alawni Translator
- **Active On-Device NMT Inference**: `MlKitOfflineTranslationEngine` (`com.google.mlkit:translate:17.0.3` + `com.google.mlkit:language-id:17.0.6`), wrapped behind a modular `OfflineTranslationEngine` interface with single-translator Mutex locking, post-translation memory release, paragraph preservation, and explicit `ar → en → id` / `id → en → ar` two-step pivot transparency.
- **Bergamot Model Management Layer**: `BergamotModelRepository` implements Mozilla `models.json` parsing, HTTP `Range` resumable downloads, SHA-256 verification, corruption detection, and deletion, ready for an optional `libbergamot_jni.so` native plugin.

## Phase 5: Conversational Translation Quality Evaluation Dataset (Reference Corpus)

| # | Direction | Category | Source Text | Reference Expected Meaning |
|---|---|---|---|---|
| 1 | `ar → en` | Conversational / Greeting | السلام عليكم، كيف حالك اليوم؟ اشتقت إليك كثيراً. | Peace be upon you, how are you today? I missed you a lot. |
| 2 | `en → ar` | Romantic / Emotional | Even when we are miles apart, my heart stays close to yours. | حتى عندما تفصلنا الأميال، يظل قلبي قريباً من قلبك. |
| 3 | `ar → id` (Pivot) | Informal / WhatsApp | طمني عليك أول ما توصل البيت، ولا تنسى تشرب ماء. | Beri tahu aku begitu kamu sampai rumah, dan jangan lupa minum air. |
| 4 | `id → ar` (Pivot) | Formal / Respectful | Terima kasih banyak atas kerja sama dan kesabaran Anda selama ini. | شكراً جزيلاً على تعاونكم وصبركم طوال هذه الفترة. |
| 5 | `en → id` | Idiom | Let's not jump to conclusions before hearing the whole story. | Jangan terburu-buru mengambil kesimpulan sebelum mendengar keseluruhan ceritanya. |
| 6 | `id → en` | Abbreviation / Chat | Maaf baru balas, tadi lagi di jalan. Nanti malam aku kabari ya! | Sorry for the late reply, I was on the road earlier. I'll update you tonight! |

*Note: Automated Robolectric tests verify pipeline routing, pivot transparency, RTL/Unicode preservation, and formatting across this dataset using deterministic engine test doubles; live neural inference accuracy depends on on-device ML Kit / online provider execution on Android hardware.*
