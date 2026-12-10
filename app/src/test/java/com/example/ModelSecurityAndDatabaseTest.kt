package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AlawniDatabase
import com.example.data.local.HistoryRepository
import com.example.data.local.SecureKeyVault
import com.example.data.offline.BergamotModelRepository
import com.example.data.offline.Sha256Verifier
import com.example.data.online.ConfigurableOnlineTranslationProvider
import com.example.data.online.OnlineProviderConfig
import com.example.domain.model.AppLanguage
import com.example.domain.model.CorruptedModelException
import com.example.domain.model.ModelDownloadStatus
import com.example.domain.model.OnlineProviderType
import com.example.domain.model.TranslationMode
import com.example.domain.model.TranslationResult
import com.example.domain.model.TranslationStyle
import java.io.File
import java.net.ServerSocket
import java.security.MessageDigest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModelSecurityAndDatabaseTest {

  private lateinit var context: Context
  private lateinit var db: AlawniDatabase
  private lateinit var historyRepo: HistoryRepository

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, AlawniDatabase::class.java).allowMainThreadQueries().build()
    historyRepo = HistoryRepository(db.translationDao())
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `SHA-256 verification detects valid and corrupted model files`() {
    val tempFile = File(context.cacheDir, "test_model.bin")
    val payload = "alawni-bergamot-intgemm-weights-sample".toByteArray()
    tempFile.writeBytes(payload)

    val expectedHash =
      MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

    assertTrue(Sha256Verifier.verifyFile(tempFile, expectedHash))
    assertFalse(Sha256Verifier.verifyFile(tempFile, "00000000000000000000000000000000"))

    // Corrupt 1 byte
    payload[0] = (payload[0].toInt() xor 0xFF).toByte()
    tempFile.writeBytes(payload)
    assertFalse(Sha256Verifier.verifyFile(tempFile, expectedHash))
    tempFile.delete()
  }

  @Test
  fun `Mozilla models json parser extracts ar-en, en-ar, id-en, en-id packs`() {
    val repo = BergamotModelRepository(context)
    val sampleJson =
      """
      {
        "models": {
          "ar-en": [
            {
              "architecture": "base-memory",
              "files": {
                "model": {
                  "url": "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/ar-en/model.aren.bin",
                  "size": 34500000,
                  "sha256": "abcdef123456"
                }
              }
            }
          ],
          "en-id": [
            {
              "architecture": "base",
              "files": {
                "model": {
                  "url": "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/en-id/model.enid.bin",
                  "size": 32100000,
                  "sha256": "123456abcdef"
                }
              }
            }
          ]
        }
      }
      """.trimIndent()

    val parsed = repo.parseMozillaModelsJson(sampleJson)
    assertEquals(2, parsed.size)
    assertEquals(34_500_000L, parsed["bergamot-ar-en"]?.estimatedSizeBytes)
    assertEquals("abcdef123456", parsed["bergamot-ar-en"]?.sha256Expected)
    assertEquals("123456abcdef", parsed["bergamot-en-id"]?.sha256Expected)
  }

  @Test
  fun `resumable HTTP Range download completes and verifies SHA-256 while rejecting tampered files`() =
    runBlocking {
      val fullBytes = ByteArray(1024) { idx -> (idx % 251).toByte() }
      val expectedHash =
        MessageDigest.getInstance("SHA-256").digest(fullBytes).joinToString("") { "%02x".format(it) }

      val server = ServerSocket(0)
      val port = server.localPort
      val serverThread =
        Thread {
          repeat(2) {
            runCatching {
              val socket = server.accept()
              socket.use { s ->
                val reader = s.getInputStream().bufferedReader()
                var rangeStart = 0
                while (true) {
                  val line = reader.readLine() ?: break
                  if (line.isEmpty()) break
                  if (line.lowercase().startsWith("range: bytes=")) {
                    rangeStart = line.substringAfter("bytes=").substringBefore("-").toIntOrNull() ?: 0
                  }
                }
                val slice = fullBytes.copyOfRange(rangeStart, fullBytes.size)
                val out = s.getOutputStream()
                val status = if (rangeStart > 0) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
                out.write(
                  "$status\r\nContent-Length: ${slice.size}\r\nConnection: close\r\n\r\n".toByteArray()
                )
                out.write(slice)
                out.flush()
              }
            }
          }
        }
      serverThread.start()

      val repo = BergamotModelRepository(context)
      val testPackId = "test-bergamot-ar-en"
      val partFile = File(context.filesDir, "bergamot_models/$testPackId.bin.part").apply {
        parentFile?.mkdirs()
        writeBytes(fullBytes.copyOfRange(0, 400))
      }

      // 1. Resume download from byte 400 with valid expected SHA-256
      repo.registerPackForTest(
        com.example.domain.model.OfflineModelPack(
          id = testPackId,
          title = "Test AR -> EN",
          subtitle = "Test",
          engineType = com.example.domain.model.OfflineBackendType.BERGAMOT_OPUS,
          sourceCode = "ar",
          targetCode = "en",
          estimatedSizeBytes = 1024L,
          sha256Expected = expectedHash,
          downloadUrl = "http://127.0.0.1:$port/model.bin",
        )
      )
      assertEquals(ModelDownloadStatus.PAUSED, repo.packs.value.first { it.id == testPackId }.status)

      val resumeResult = repo.downloadOrResume(testPackId)
      assertTrue("Resumed download should succeed", resumeResult.isSuccess)
      assertEquals(
        ModelDownloadStatus.INSTALLED,
        repo.packs.value.first { it.id == testPackId }.status,
      )
      assertFalse(partFile.exists())

      // 2. Delete and verify corrupted SHA-256 rejection
      repo.deleteModel(testPackId)
      assertEquals(
        ModelDownloadStatus.NOT_INSTALLED,
        repo.packs.value.first { it.id == testPackId }.status,
      )

      repo.registerPackForTest(
        com.example.domain.model.OfflineModelPack(
          id = testPackId,
          title = "Test Corrupted",
          subtitle = "Test",
          engineType = com.example.domain.model.OfflineBackendType.BERGAMOT_OPUS,
          sourceCode = "ar",
          targetCode = "en",
          estimatedSizeBytes = 1024L,
          sha256Expected = "deadbeef00000000000000000000000000000000000000000000000000000000",
          downloadUrl = "http://127.0.0.1:$port/model.bin",
        )
      )
      val corruptedResult = repo.downloadOrResume(testPackId)
      assertTrue(corruptedResult.isFailure)
      assertTrue(corruptedResult.exceptionOrNull() is CorruptedModelException)
      assertEquals(
        ModelDownloadStatus.CORRUPTED,
        repo.packs.value.first { it.id == testPackId }.status,
      )

      server.close()
      serverThread.join(1000)
    }

  @Test
  fun `SQLite Room history persists Arabic RTL, search, favorites, delete, and cache`() = runBlocking {
    val result =
      TranslationResult(
        sourceText = "صباح الخير يا صديقي",
        translatedText = "Good morning my friend",
        effectiveSourceLanguage = AppLanguage.ARABIC,
        targetLanguage = AppLanguage.ENGLISH,
        modeUsed = TranslationMode.OFFLINE,
        engineLabel = "ML Kit On-Device NMT",
        styleApplied = TranslationStyle.CONVERSATIONAL,
      )

    val id = historyRepo.saveTranslation(result)
    val all = historyRepo.allHistory.first()
    assertEquals(1, all.size)
    assertEquals("صباح الخير يا صديقي", all.first().sourceText)

    val searchHit = historyRepo.searchHistory("صديقي").first()
    assertEquals(1, searchHit.size)

    historyRepo.setFavorite(id, true)
    assertEquals(1, historyRepo.favorites.first().size)

    historyRepo.saveCache(
      sourceText = "Hello",
      translatedText = "مرحبا",
      sourceCode = "en",
      targetCode = "ar",
      styleName = TranslationStyle.NATURAL.name,
      providerName = "LibreTranslate",
    )
    val cached =
      historyRepo.lookupCache("Hello", "en", "ar", TranslationStyle.NATURAL.name)
    assertEquals("مرحبا", cached?.translatedText)

    historyRepo.deleteEntry(id)
    assertTrue(historyRepo.allHistory.first().isEmpty())
    historyRepo.clearCache()
    assertEquals(null, historyRepo.lookupCache("Hello", "en", "ar", TranslationStyle.NATURAL.name))
  }

  @Test
  fun `SecureKeyVault saves, retrieves, and clears API keys without hardcoded credentials`() {
    val vault = SecureKeyVault(context)
    vault.clearAllKeys()
    assertFalse(vault.hasApiKey(OnlineProviderType.DEEPL))

    vault.saveApiKey(OnlineProviderType.DEEPL, "test-user-supplied-key-999")
    assertTrue(vault.hasApiKey(OnlineProviderType.DEEPL))
    assertEquals("test-user-supplied-key-999", vault.getApiKey(OnlineProviderType.DEEPL))

    vault.clearApiKey(OnlineProviderType.DEEPL)
    assertFalse(vault.hasApiKey(OnlineProviderType.DEEPL))
  }

  @Test
  fun `OnlineTranslationProvider rejects insecure non-localhost HTTP and parses provider payloads`() {
    assertFalse(ConfigurableOnlineTranslationProvider.isEndpointSecure("http://example.com/translate"))
    assertTrue(ConfigurableOnlineTranslationProvider.isEndpointSecure("https://libretranslate.com/translate"))
    assertTrue(ConfigurableOnlineTranslationProvider.isEndpointSecure("http://127.0.0.1:5000/translate"))

    val provider = ConfigurableOnlineTranslationProvider()
    assertEquals(
      "Selamat pagi",
      provider.parseTranslatedText(OnlineProviderType.LIBRE_TRANSLATE, """{"translatedText":"Selamat pagi"}"""),
    )
    assertEquals(
      "صباح الخير",
      provider.parseTranslatedText(
        OnlineProviderType.DEEPL,
        """{"translations":[{"text":"صباح الخير"}]}""",
      ),
    )
    assertEquals(
      "Hello world",
      provider.parseTranslatedText(
        OnlineProviderType.GOOGLE_CLOUD,
        """{"data":{"translations":[{"translatedText":"Hello world"}]}}""",
      ),
    )
    assertEquals(
      "Apa kabar?",
      provider.parseTranslatedText(
        OnlineProviderType.OPENAI_COMPATIBLE,
        """{"choices":[{"message":{"content":"Apa kabar?"}}]}""",
      ),
    )

    val req =
      provider.buildHttpRequest(
        text = "Hello",
        source = AppLanguage.ENGLISH,
        target = AppLanguage.INDONESIAN,
        style = TranslationStyle.FORMAL,
        config =
          OnlineProviderConfig(
            providerType = OnlineProviderType.DEEPL,
            endpointUrl = "https://api-free.deepl.com/v2/translate",
            apiKey = "user-key",
          ),
        endpoint = "https://api-free.deepl.com/v2/translate",
      )
    assertEquals("DeepL-Auth-Key user-key", req.header("Authorization"))
  }
}
