package com.example.data.offline

import com.example.domain.model.AppLanguage
import com.example.domain.model.LanguageDetectionResult
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.languageid.LanguageIdentifier
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

interface LanguageDetector {
  suspend fun detect(text: String): LanguageDetectionResult

  fun release()
}

class HybridLanguageDetector(
  private val useMlKit: Boolean = true,
) : LanguageDetector {

  private val client: LanguageIdentifier? by lazy {
    if (!useMlKit) null
    else {
      runCatching {
        LanguageIdentification.getClient(
          LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.35f).build()
        )
      }.getOrNull()
    }
  }

  override suspend fun detect(text: String): LanguageDetectionResult {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) {
      return LanguageDetectionResult(
        language = null,
        rawTag = "und",
        confidence = 0f,
        method = "empty",
      )
    }

    // Fast, 100% deterministic Arabic script detection handles mixed Arabic/emoji/punctuation cleanly.
    if (containsSignificantArabicScript(trimmed)) {
      return LanguageDetectionResult(
        language = AppLanguage.ARABIC,
        rawTag = "ar",
        confidence = 0.99f,
        method = "unicode-script",
      )
    }

    // Try ML Kit on-device Language Identification if available.
    val mlKitClient = client
    if (mlKitClient != null) {
      val mlResult = runCatching { detectWithMlKit(mlKitClient, trimmed) }.getOrNull()
      if (mlResult?.language != null) {
        return mlResult
      }
    }

    // Deterministic lexical fallback for Indonesian vs English (useful in JVM tests or short inputs).
    return detectIndonesianOrEnglishHeuristic(trimmed)
  }

  private suspend fun detectWithMlKit(
    identifier: LanguageIdentifier,
    text: String,
  ): LanguageDetectionResult = suspendCancellableCoroutine { cont ->
    identifier
      .identifyPossibleLanguages(text)
      .addOnSuccessListener { candidates ->
        val bestSupported =
          candidates.firstOrNull { AppLanguage.fromCode(it.languageTag) != null }
        val lang = AppLanguage.fromCode(bestSupported?.languageTag)
        if (cont.isActive) {
          cont.resume(
            LanguageDetectionResult(
              language = lang,
              rawTag = bestSupported?.languageTag ?: "und",
              confidence = bestSupported?.confidence ?: 0f,
              method = "mlkit-language-id",
            )
          )
        }
      }
      .addOnFailureListener {
        if (cont.isActive) {
          cont.resume(
            LanguageDetectionResult(
              language = null,
              rawTag = "und",
              confidence = 0f,
              method = "mlkit-error",
            )
          )
        }
      }
  }

  override fun release() {
    runCatching { client?.close() }
  }

  companion object {
    private val INDONESIAN_COMMON_WORDS =
      setOf(
        "saya",
        "aku",
        "kamu",
        "anda",
        "tidak",
        "bukan",
        "yang",
        "dan",
        "dengan",
        "untuk",
        "dari",
        "ini",
        "itu",
        "apa",
        "bagaimana",
        "kabar",
        "terima",
        "kasih",
        "selamat",
        "pagi",
        "siang",
        "malam",
        "tolong",
        "maaf",
        "sudah",
        "belum",
        "bisa",
        "akan",
        "ada",
        "di",
        "ke",
        "pada",
        "kami",
        "kita",
        "mereka",
        "juga",
        "sangat",
        "sekali",
        "halo",
        "hai",
        "ya",
      )

    private val ENGLISH_COMMON_WORDS =
      setOf(
        "the",
        "is",
        "are",
        "am",
        "was",
        "were",
        "and",
        "with",
        "for",
        "from",
        "this",
        "that",
        "what",
        "how",
        "thank",
        "thanks",
        "please",
        "sorry",
        "good",
        "morning",
        "evening",
        "hello",
        "you",
        "your",
        "we",
        "they",
        "have",
        "has",
        "will",
        "would",
        "can",
        "not",
        "in",
        "on",
        "to",
      )

    fun containsSignificantArabicScript(text: String): Boolean {
      var arabicCount = 0
      var letterCount = 0
      for (ch in text) {
        if (ch.isLetter()) {
          letterCount++
          val code = ch.code
          if (
            code in 0x0600..0x06FF ||
              code in 0x0750..0x077F ||
              code in 0x08A0..0x08FF ||
              code in 0xFB50..0xFDFF ||
              code in 0xFE70..0xFEFF
          ) {
            arabicCount++
          }
        }
      }
      return arabicCount > 0 && (arabicCount * 100f / maxOf(1, letterCount)) >= 25f
    }

    fun detectIndonesianOrEnglishHeuristic(text: String): LanguageDetectionResult {
      val tokens =
        text
          .lowercase()
          .split(Regex("[^a-zA-Z]+"))
          .filter { it.isNotBlank() }

      if (tokens.isEmpty()) {
        return LanguageDetectionResult(
          language = AppLanguage.ENGLISH,
          rawTag = "en",
          confidence = 0.25f,
          method = "default-latin",
        )
      }

      var idScore = 0
      var enScore = 0
      for (token in tokens) {
        if (token in INDONESIAN_COMMON_WORDS) idScore += 2
        if (token in ENGLISH_COMMON_WORDS) enScore += 2
        if (token.startsWith("meng") || token.startsWith("ber") || token.endsWith("nya")) {
          idScore += 1
        }
      }

      return if (idScore > enScore) {
        LanguageDetectionResult(
          language = AppLanguage.INDONESIAN,
          rawTag = "id",
          confidence = (0.55f + (idScore - enScore) * 0.08f).coerceAtMost(0.95f),
          method = "lexical-heuristic",
        )
      } else {
        LanguageDetectionResult(
          language = AppLanguage.ENGLISH,
          rawTag = "en",
          confidence = (0.55f + (enScore - idScore) * 0.08f).coerceAtMost(0.95f),
          method = "lexical-heuristic",
        )
      }
    }
  }
}
