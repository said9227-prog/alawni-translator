package com.example.data.offline

import com.example.domain.model.AppLanguage
import com.example.domain.model.MissingOfflineModelException
import com.example.domain.model.TranslationMode
import com.example.domain.model.TranslationResult
import com.example.domain.model.TranslationStyle
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Real on-device NMT engine backed by Google ML Kit On-Device Translation (`com.google.mlkit:translate`).
 * - Downloads individual language packs (~30 MB each) separately on demand.
 * - Never keeps multiple translation models resident simultaneously (single active Translator guarded by Mutex).
 * - Implements an explicit, transparent two-step pivot pipeline for Arabic <-> Indonesian via English
 *   when pivot mode is enabled, surfacing the intermediate English translation clearly.
 */
class MlKitOfflineTranslationEngine : OfflineTranslationEngine {

  override val engineName: String = "ML Kit On-Device NMT"

  private val engineMutex = Mutex()
  private var activeTranslator: Translator? = null
  private var activePair: Pair<AppLanguage, AppLanguage>? = null

  private val modelManager: RemoteModelManager by lazy { RemoteModelManager.getInstance() }

  override suspend fun getInstalledLanguages(): Set<AppLanguage> =
    withContext(Dispatchers.IO) {
      val downloaded = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).awaitTask()
      downloaded.mapNotNull { model -> AppLanguage.fromCode(model.language) }.toSet()
    }

  override suspend fun downloadLanguageModel(
    language: AppLanguage,
    requireWifi: Boolean,
  ) {
    withContext(Dispatchers.IO) {
      val mlCode = language.toMlKitCode()
      val model = TranslateRemoteModel.Builder(mlCode).build()
      val conditions =
        DownloadConditions.Builder()
          .apply { if (requireWifi) requireWifi() }
          .build()
      modelManager.download(model, conditions).awaitTask()
    }
  }

  override suspend fun deleteLanguageModel(language: AppLanguage) {
    engineMutex.withLock {
      if (activePair?.first == language || activePair?.second == language) {
        releaseMemoryInternal()
      }
      withContext(Dispatchers.IO) {
        val model = TranslateRemoteModel.Builder(language.toMlKitCode()).build()
        modelManager.deleteDownloadedModel(model).awaitTask()
      }
    }
  }

  override suspend fun translate(
    text: String,
    source: AppLanguage,
    target: AppLanguage,
    style: TranslationStyle,
    enableTwoStepPivot: Boolean,
    releaseMemoryAfter: Boolean,
  ): TranslationResult =
    engineMutex.withLock {
      val startMs = System.currentTimeMillis()
      val trimmed = text.trim()
      if (source == target) {
        return@withLock TranslationResult(
          sourceText = text,
          translatedText = text,
          effectiveSourceLanguage = source,
          targetLanguage = target,
          modeUsed = TranslationMode.OFFLINE,
          engineLabel = engineName,
          styleApplied = style,
          latencyMs = System.currentTimeMillis() - startMs,
        )
      }

      val installed = getInstalledLanguages()
      val requiresPivot =
        enableTwoStepPivot &&
          ((source == AppLanguage.ARABIC && target == AppLanguage.INDONESIAN) ||
            (source == AppLanguage.INDONESIAN && target == AppLanguage.ARABIC))

      val requiredLanguages =
        if (requiresPivot) listOf(source, AppLanguage.ENGLISH, target)
        else listOf(source, target)

      val missing = requiredLanguages.filter { it !in installed }.distinct()
      if (missing.isNotEmpty()) {
        val names = missing.joinToString(", ") { "${it.englishName} (${it.code})" }
        throw MissingOfflineModelException(
          missingLanguages = missing,
          message = "Offline model(s) not downloaded: $names. Download them in Offline Models.",
        )
      }

      try {
        if (requiresPivot) {
          // Step 1: Source -> English (releases immediately before loading Step 2 so only 1 pair is in RAM).
          val intermediateEnglish = translatePreservingParagraphs(trimmed, source, AppLanguage.ENGLISH)
          releaseMemoryInternal()
          // Step 2: English -> Target
          val finalTranslated =
            translatePreservingParagraphs(intermediateEnglish, AppLanguage.ENGLISH, target)
          return@withLock TranslationResult(
            sourceText = text,
            translatedText = finalTranslated,
            effectiveSourceLanguage = source,
            targetLanguage = target,
            modeUsed = TranslationMode.OFFLINE,
            engineLabel = "$engineName (2-Step Pivot)",
            isPivotTranslation = true,
            intermediateEnglishText = intermediateEnglish,
            pivotRouteLabel = "${source.code} → en → ${target.code}",
            styleApplied = style,
            latencyMs = System.currentTimeMillis() - startMs,
          )
        } else {
          val translated = translatePreservingParagraphs(trimmed, source, target)
          return@withLock TranslationResult(
            sourceText = text,
            translatedText = translated,
            effectiveSourceLanguage = source,
            targetLanguage = target,
            modeUsed = TranslationMode.OFFLINE,
            engineLabel = engineName,
            isPivotTranslation = false,
            styleApplied = style,
            latencyMs = System.currentTimeMillis() - startMs,
          )
        }
      } finally {
        if (releaseMemoryAfter) {
          releaseMemoryInternal()
        }
      }
    }

  private suspend fun translatePreservingParagraphs(
    text: String,
    source: AppLanguage,
    target: AppLanguage,
  ): String {
    val translator = getOrCreateSingleTranslator(source, target)
    // Preserve paragraph breaks and line formatting by translating line-by-line within paragraphs.
    val lines = text.split("\n")
    val translatedLines =
      lines.map { line ->
        if (line.isBlank()) {
          line
        } else {
          translator.translate(line).awaitTask()
        }
      }
    return translatedLines.joinToString("\n")
  }

  private fun getOrCreateSingleTranslator(
    source: AppLanguage,
    target: AppLanguage,
  ): Translator {
    val pair = source to target
    val existing = activeTranslator
    if (existing != null && activePair == pair) {
      return existing
    }
    releaseMemoryInternal()
    val options =
      TranslatorOptions.Builder()
        .setSourceLanguage(source.toMlKitCode())
        .setTargetLanguage(target.toMlKitCode())
        .build()
    return Translation.getClient(options).also {
      activeTranslator = it
      activePair = pair
    }
  }

  override fun releaseMemory() {
    releaseMemoryInternal()
  }

  private fun releaseMemoryInternal() {
    runCatching { activeTranslator?.close() }
    activeTranslator = null
    activePair = null
  }

  private fun AppLanguage.toMlKitCode(): String =
    when (this) {
      AppLanguage.ARABIC -> TranslateLanguage.ARABIC
      AppLanguage.ENGLISH -> TranslateLanguage.ENGLISH
      AppLanguage.INDONESIAN -> TranslateLanguage.INDONESIAN
    }
}

internal suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
  addOnSuccessListener { result ->
    if (cont.isActive) cont.resume(result)
  }
  addOnFailureListener { exception ->
    if (cont.isActive) cont.resumeWithException(exception)
  }
  addOnCanceledListener {
    if (cont.isActive) cont.cancel()
  }
}
