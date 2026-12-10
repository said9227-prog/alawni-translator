package com.example.data.offline

import android.content.Context
import com.example.domain.model.CorruptedModelException
import com.example.domain.model.ModelDownloadStatus
import com.example.domain.model.OfflineBackendType
import com.example.domain.model.OfflineModelPack
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

object BergamotRuntimeInspector {
  val isNativeBergamotBundled: Boolean by lazy {
    runCatching {
      System.loadLibrary("bergamot_jni")
      true
    }.getOrDefault(false)
  }

  fun runtimeSummary(): String =
    if (isNativeBergamotBundled) {
      "Bergamot Native C++ JNI (libbergamot_jni.so) loaded"
    } else {
      "Active inference: ML Kit On-Device NMT (ARM64/ARMv7). Bergamot/Mozilla model packs can be downloaded, paused/resumed, and SHA-256 verified for modular engine use."
    }
}

/**
 * Manages Mozilla Firefox Translations (Bergamot / Marian NMT) model discovery,
 * resumable HTTP Range downloads, SHA-256 verification, compatibility checks, and deletion.
 */
class BergamotModelRepository(
  context: Context,
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(30, TimeUnit.SECONDS)
      .build(),
) {
  private val modelsDir = File(context.filesDir, "bergamot_models").apply { mkdirs() }
  private val activeJobs = ConcurrentHashMap<String, Job>()
  private val pausedFlags = ConcurrentHashMap<String, Boolean>()

  private val _packs = MutableStateFlow(createCuratedCatalog())
  val packs: StateFlow<List<OfflineModelPack>> = _packs.asStateFlow()

  private val json = Json { ignoreUnknownKeys = true }

  init {
    refreshLocalFileStates()
  }

  fun refreshLocalFileStates() {
    _packs.update { current ->
      current.map { pack ->
        val file = modelFileFor(pack.id)
        val partFile = partialFileFor(pack.id)
        when {
          file.exists() && file.length() > 0L -> {
            val verified =
              if (pack.sha256Expected.isNotBlank()) {
                Sha256Verifier.verifyFile(file, pack.sha256Expected)
              } else true
            pack.copy(
              downloadedBytes = file.length(),
              status = if (verified) ModelDownloadStatus.INSTALLED else ModelDownloadStatus.CORRUPTED,
              sha256Actual = runCatching { Sha256Verifier.computeSha256(file) }.getOrNull(),
            )
          }
          partFile.exists() && partFile.length() > 0L ->
            pack.copy(
              downloadedBytes = partFile.length(),
              status = ModelDownloadStatus.PAUSED,
            )
          else ->
            pack.copy(
              downloadedBytes = 0L,
              status = ModelDownloadStatus.NOT_INSTALLED,
              sha256Actual = null,
            )
        }
      }
    }
  }

  /**
   * Fetches Mozilla's official Firefox Translations `models.json` registry and updates
   * real GCS URLs, byte sizes, and SHA-256 hashes for ar<->en and id<->en models when online.
   */
  suspend fun syncWithMozillaRegistry(): Result<Int> =
    withContext(Dispatchers.IO) {
      runCatching {
        val request = Request.Builder().url(MOZILLA_MODELS_INDEX_URL).get().build()
        val bodyText =
          httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
              error("Mozilla registry returned HTTP ${response.code}")
            }
            response.body?.string().orEmpty()
          }
        val parsed = parseMozillaModelsJson(bodyText)
        if (parsed.isNotEmpty()) {
          _packs.update { existing ->
            existing.map { pack ->
              parsed[pack.id] ?: pack
            }
          }
          refreshLocalFileStates()
        }
        parsed.size
      }
    }

  internal fun parseMozillaModelsJson(rawJson: String): Map<String, OfflineModelPack> {
    if (rawJson.isBlank()) return emptyMap()
    val root = json.parseToJsonElement(rawJson).jsonObject
    val modelsObj = root["models"]?.jsonObject ?: root
    val targetPairs = listOf("ar-en", "en-ar", "id-en", "en-id")
    val updates = mutableMapOf<String, OfflineModelPack>()

    for (pairKey in targetPairs) {
      val entries = modelsObj[pairKey]?.jsonArray ?: continue
      val preferred =
        entries.firstOrNull {
          it.jsonObject["architecture"]?.jsonPrimitive?.content == "base-memory"
        } ?: entries.firstOrNull {
          it.jsonObject["architecture"]?.jsonPrimitive?.content == "base"
        } ?: entries.firstOrNull() ?: continue

      val obj = preferred.jsonObject
      val files = obj["files"]?.jsonObject ?: continue
      val modelEntry = files["model"]?.jsonObject ?: continue
      val url = modelEntry["url"]?.jsonPrimitive?.content ?: continue
      val size = modelEntry["size"]?.jsonPrimitive?.longOrNull ?: 0L
      val sha256 = modelEntry["sha256"]?.jsonPrimitive?.content.orEmpty()
      val (src, tgt) = pairKey.split("-")
      val packId = "bergamot-$pairKey"
      updates[packId] =
        OfflineModelPack(
          id = packId,
          title = "Bergamot ${src.uppercase()} → ${tgt.uppercase()}",
          subtitle = "Mozilla Firefox Translations (Marian INT8 quantized)",
          engineType = OfflineBackendType.BERGAMOT_OPUS,
          sourceCode = src,
          targetCode = tgt,
          estimatedSizeBytes = if (size > 0L) size else DEFAULT_SIZES[packId] ?: 32_000_000L,
          sha256Expected = sha256,
          downloadUrl = url,
          compatibilityNote = "Bergamot Marian intgemm • Validated via Mozilla models.json",
        )
    }
    return updates
  }

  /**
   * Downloads or resumes a Bergamot model file using HTTP Range headers and verifies SHA-256.
   */
  suspend fun downloadOrResume(packId: String): Result<OfflineModelPack> =
    withContext(Dispatchers.IO) {
      val pack = _packs.value.firstOrNull { it.id == packId }
        ?: return@withContext Result.failure(IllegalArgumentException("Unknown model pack: $packId"))
      val url = pack.downloadUrl
        ?: return@withContext Result.failure(IllegalStateException("Download URL missing; sync registry first."))

      pausedFlags[packId] = false
      val partFile = partialFileFor(packId)
      val finalFile = modelFileFor(packId)
      val existingBytes = if (partFile.exists()) partFile.length() else 0L

      updatePack(packId) {
        it.copy(
          status = ModelDownloadStatus.DOWNLOADING,
          downloadedBytes = existingBytes,
          errorMessage = null,
        )
      }

      runCatching {
        val reqBuilder = Request.Builder().url(url).get()
        if (existingBytes > 0L) {
          reqBuilder.addHeader("Range", "bytes=$existingBytes-")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
          if (!response.isSuccessful && response.code != 206) {
            error("Download failed with HTTP ${response.code}")
          }
          val isAppend = response.code == 206 && existingBytes > 0L
          val body = response.body ?: error("Empty response body")
          val totalSize =
            if (isAppend) existingBytes + body.contentLength().coerceAtLeast(0L)
            else body.contentLength().takeIf { it > 0L } ?: pack.estimatedSizeBytes

          if (!isAppend && partFile.exists()) {
            partFile.delete()
          }

          RandomAccessFile(partFile, "rw").use { raf ->
            if (isAppend) raf.seek(existingBytes)
            val buffer = ByteArray(16 * 1024)
            var downloaded = if (isAppend) existingBytes else 0L
            body.byteStream().use { input ->
              while (true) {
                if (pausedFlags[packId] == true) {
                  updatePack(packId) {
                    it.copy(
                      status = ModelDownloadStatus.PAUSED,
                      downloadedBytes = downloaded,
                    )
                  }
                  return@runCatching _packs.value.first { p -> p.id == packId }
                }
                val read = input.read(buffer)
                if (read <= 0) break
                raf.write(buffer, 0, read)
                downloaded += read
                updatePack(packId) {
                  it.copy(
                    status = ModelDownloadStatus.DOWNLOADING,
                    downloadedBytes = downloaded,
                    estimatedSizeBytes = maxOf(it.estimatedSizeBytes, totalSize),
                  )
                }
              }
            }
          }

          // Verify integrity using SHA-256
          updatePack(packId) { it.copy(status = ModelDownloadStatus.VERIFYING) }
          val actualHash = Sha256Verifier.computeSha256(partFile)
          val valid =
            pack.sha256Expected.isBlank() ||
              actualHash.equals(pack.sha256Expected, ignoreCase = true)

          if (!valid) {
            partFile.delete()
            updatePack(packId) {
              it.copy(
                status = ModelDownloadStatus.CORRUPTED,
                sha256Actual = actualHash,
                downloadedBytes = 0L,
                errorMessage = "SHA-256 mismatch: expected ${pack.sha256Expected.take(12)}…, got ${actualHash.take(12)}…",
              )
            }
            throw CorruptedModelException(
              modelId = packId,
              message = "SHA-256 verification failed for $packId",
            )
          }

          if (finalFile.exists()) finalFile.delete()
          if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
          }

          val completed =
            pack.copy(
              status = ModelDownloadStatus.INSTALLED,
              downloadedBytes = finalFile.length(),
              estimatedSizeBytes = finalFile.length(),
              sha256Actual = actualHash,
              errorMessage = null,
            )
          updatePack(packId) { completed }
          completed
        }
      }.onFailure { err ->
        if (err !is CorruptedModelException) {
          updatePack(packId) {
            it.copy(
              status = ModelDownloadStatus.ERROR,
              errorMessage = err.message ?: "Download interrupted",
            )
          }
        }
      }
    }

  fun pauseDownload(packId: String) {
    pausedFlags[packId] = true
    updatePack(packId) {
      if (it.status == ModelDownloadStatus.DOWNLOADING) {
        it.copy(status = ModelDownloadStatus.PAUSED)
      } else it
    }
  }

  fun deleteModel(packId: String) {
    pausedFlags[packId] = true
    activeJobs.remove(packId)?.cancel()
    modelFileFor(packId).delete()
    partialFileFor(packId).delete()
    updatePack(packId) {
      it.copy(
        status = ModelDownloadStatus.NOT_INSTALLED,
        downloadedBytes = 0L,
        sha256Actual = null,
        errorMessage = null,
      )
    }
  }

  fun verifyInstalledModel(packId: String): Boolean {
    val pack = _packs.value.firstOrNull { it.id == packId } ?: return false
    val file = modelFileFor(packId)
    val ok = Sha256Verifier.verifyFile(file, pack.sha256Expected)
    updatePack(packId) {
      it.copy(
        status = if (ok) ModelDownloadStatus.INSTALLED else ModelDownloadStatus.CORRUPTED,
        sha256Actual = if (file.exists()) runCatching { Sha256Verifier.computeSha256(file) }.getOrNull() else null,
      )
    }
    return ok
  }

  @androidx.annotation.VisibleForTesting
  internal fun registerPackForTest(pack: OfflineModelPack) {
    _packs.update { list ->
      val filtered = list.filterNot { it.id == pack.id }
      filtered + pack
    }
    refreshLocalFileStates()
  }

  private fun modelFileFor(packId: String): File = File(modelsDir, "$packId.bin")

  private fun partialFileFor(packId: String): File = File(modelsDir, "$packId.bin.part")

  private fun updatePack(packId: String, transform: (OfflineModelPack) -> OfflineModelPack) {
    _packs.update { list -> list.map { if (it.id == packId) transform(it) else it } }
  }

  companion object {
    const val MOZILLA_MODELS_INDEX_URL =
      "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/db/models.json"

    private val DEFAULT_SIZES =
      mapOf(
        "bergamot-ar-en" to 34_600_000L,
        "bergamot-en-ar" to 35_200_000L,
        "bergamot-id-en" to 31_800_000L,
        "bergamot-en-id" to 32_100_000L,
      )

    fun createCuratedCatalog(): List<OfflineModelPack> =
      listOf(
        OfflineModelPack(
          id = "bergamot-ar-en",
          title = "Bergamot AR → EN",
          subtitle = "Mozilla Firefox Translations (Marian base-memory)",
          engineType = OfflineBackendType.BERGAMOT_OPUS,
          sourceCode = "ar",
          targetCode = "en",
          estimatedSizeBytes = 34_600_000L,
          downloadUrl =
            "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/ar-en/model.aren.intgemm.alphas.bin",
          compatibilityNote = "Sync registry to verify latest Mozilla revision & SHA-256",
        ),
        OfflineModelPack(
          id = "bergamot-en-ar",
          title = "Bergamot EN → AR",
          subtitle = "Mozilla Firefox Translations (Marian base-memory)",
          engineType = OfflineBackendType.BERGAMOT_OPUS,
          sourceCode = "en",
          targetCode = "ar",
          estimatedSizeBytes = 35_200_000L,
          downloadUrl =
            "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/en-ar/model.enar.intgemm.alphas.bin",
          compatibilityNote = "Sync registry to verify latest Mozilla revision & SHA-256",
        ),
        OfflineModelPack(
          id = "bergamot-id-en",
          title = "Bergamot ID → EN",
          subtitle = "Mozilla Firefox Translations (Marian base-memory)",
          engineType = OfflineBackendType.BERGAMOT_OPUS,
          sourceCode = "id",
          targetCode = "en",
          estimatedSizeBytes = 31_800_000L,
          downloadUrl =
            "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/id-en/model.iden.intgemm.alphas.bin",
          compatibilityNote = "Sync registry to verify latest Mozilla revision & SHA-256",
        ),
        OfflineModelPack(
          id = "bergamot-en-id",
          title = "Bergamot EN → ID",
          subtitle = "Mozilla Firefox Translations (Marian base-memory)",
          engineType = OfflineBackendType.BERGAMOT_OPUS,
          sourceCode = "en",
          targetCode = "id",
          estimatedSizeBytes = 32_100_000L,
          downloadUrl =
            "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/en-id/model.enid.intgemm.alphas.bin",
          compatibilityNote = "Sync registry to verify latest Mozilla revision & SHA-256",
        ),
      )
  }
}
