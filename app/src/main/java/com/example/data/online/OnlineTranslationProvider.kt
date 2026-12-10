package com.example.data.online

import com.example.domain.model.AppLanguage
import com.example.domain.model.OnlineProviderType
import com.example.domain.model.TranslationMode
import com.example.domain.model.TranslationResult
import com.example.domain.model.TranslationStyle
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class OnlineProviderConfig(
  val providerType: OnlineProviderType,
  val endpointUrl: String,
  val apiKey: String,
  val timeoutSeconds: Int = 12,
  val modelName: String = "gpt-4o-mini",
)

interface OnlineTranslationProvider {
  suspend fun translate(
    text: String,
    source: AppLanguage,
    target: AppLanguage,
    style: TranslationStyle,
    config: OnlineProviderConfig,
  ): TranslationResult
}

class ConfigurableOnlineTranslationProvider(
  private val baseClient: OkHttpClient = OkHttpClient(),
) : OnlineTranslationProvider {

  private val json = Json { ignoreUnknownKeys = true }
  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

  override suspend fun translate(
    text: String,
    source: AppLanguage,
    target: AppLanguage,
    style: TranslationStyle,
    config: OnlineProviderConfig,
  ): TranslationResult =
    withContext(Dispatchers.IO) {
      val startMs = System.currentTimeMillis()
      val endpoint = config.endpointUrl.trim().ifEmpty { config.providerType.defaultEndpoint }
      require(endpoint.isNotBlank()) { "Online provider endpoint URL is empty." }
      require(isEndpointSecure(endpoint)) {
        "Insecure endpoint rejected. Use HTTPS (or localhost for local testing)."
      }

      if (config.providerType.requiresApiKeyByDefault && config.apiKey.isBlank()) {
        throw IllegalStateException("${config.providerType.displayName} requires an API key.")
      }

      val client =
        baseClient
          .newBuilder()
          .connectTimeout(config.timeoutSeconds.toLong(), TimeUnit.SECONDS)
          .readTimeout(config.timeoutSeconds.toLong(), TimeUnit.SECONDS)
          .writeTimeout(config.timeoutSeconds.toLong(), TimeUnit.SECONDS)
          .callTimeout(config.timeoutSeconds.toLong(), TimeUnit.SECONDS)
          .build()

      val request = buildHttpRequest(text, source, target, style, config, endpoint)
      val bodyString =
        client.newCall(request).execute().use { response ->
          val raw = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            throw IOException(
              "HTTP ${response.code} from ${config.providerType.displayName}: ${raw.take(180)}"
            )
          }
          raw
        }

      val translated = parseTranslatedText(config.providerType, bodyString)
      if (translated.isBlank()) {
        throw IOException("Empty translation response from ${config.providerType.displayName}")
      }

      TranslationResult(
        sourceText = text,
        translatedText = translated,
        effectiveSourceLanguage = source,
        targetLanguage = target,
        modeUsed = TranslationMode.ONLINE,
        engineLabel = config.providerType.displayName,
        isPivotTranslation = false,
        styleApplied = style,
        fromCache = false,
        latencyMs = System.currentTimeMillis() - startMs,
      )
    }

  internal fun buildHttpRequest(
    text: String,
    source: AppLanguage,
    target: AppLanguage,
    style: TranslationStyle,
    config: OnlineProviderConfig,
    endpoint: String,
  ): Request {
    return when (config.providerType) {
      OnlineProviderType.LIBRE_TRANSLATE -> {
        val payload =
          buildJsonObject {
            put("q", text)
            put("source", source.code)
            put("target", target.code)
            put("format", "text")
            if (config.apiKey.isNotBlank()) put("api_key", config.apiKey)
          }.toString()
        Request.Builder()
          .url(endpoint)
          .post(payload.toRequestBody(jsonMediaType))
          .build()
      }

      OnlineProviderType.GOOGLE_CLOUD -> {
        val payload =
          buildJsonObject {
            put("q", text)
            put("source", source.code)
            put("target", target.code)
            put("format", "text")
          }.toString()
        val urlWithKey =
          if (endpoint.contains("key=")) endpoint
          else "$endpoint${if (endpoint.contains("?")) "&" else "?"}key=${config.apiKey}"
        Request.Builder()
          .url(urlWithKey)
          .post(payload.toRequestBody(jsonMediaType))
          .build()
      }

      OnlineProviderType.DEEPL -> {
        val payload =
          buildJsonObject {
            put("text", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(text)) })
            put("source_lang", source.code.uppercase())
            put("target_lang", target.code.uppercase())
            if (style == TranslationStyle.FORMAL) put("formality", "more")
            else if (style == TranslationStyle.CONVERSATIONAL) put("formality", "less")
          }.toString()
        Request.Builder()
          .url(endpoint)
          .addHeader("Authorization", "DeepL-Auth-Key ${config.apiKey}")
          .post(payload.toRequestBody(jsonMediaType))
          .build()
      }

      OnlineProviderType.OPENAI_COMPATIBLE -> {
        val systemPrompt =
          "You are a precision translator from ${source.englishName} (${source.code}) to ${target.englishName} (${target.code}). " +
            "Style: ${style.label} (${style.description}). " +
            "Preserve paragraph breaks, punctuation, and exact meaning without adding commentary. Return ONLY the translated text."
        val payload =
          buildJsonObject {
            put("model", config.modelName.ifBlank { "gpt-4o-mini" })
            put("temperature", 0.2)
            put(
              "messages",
              buildJsonArray {
                add(
                  buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                  }
                )
                add(
                  buildJsonObject {
                    put("role", "user")
                    put("content", text)
                  }
                )
              },
            )
          }.toString()
        Request.Builder()
          .url(endpoint)
          .addHeader("Authorization", "Bearer ${config.apiKey}")
          .post(payload.toRequestBody(jsonMediaType))
          .build()
      }

      OnlineProviderType.CUSTOM_JSON -> {
        val payload =
          buildJsonObject {
            put("text", text)
            put("source", source.code)
            put("target", target.code)
            put("style", style.name.lowercase())
          }.toString()
        Request.Builder()
          .url(endpoint)
          .apply {
            if (config.apiKey.isNotBlank()) {
              addHeader("Authorization", "Bearer ${config.apiKey}")
            }
          }
          .post(payload.toRequestBody(jsonMediaType))
          .build()
      }
    }
  }

  internal fun parseTranslatedText(
    providerType: OnlineProviderType,
    rawBody: String,
  ): String {
    val root = json.parseToJsonElement(rawBody).jsonObject
    return when (providerType) {
      OnlineProviderType.LIBRE_TRANSLATE ->
        root["translatedText"]?.jsonPrimitive?.content.orEmpty()

      OnlineProviderType.GOOGLE_CLOUD ->
        root["data"]
          ?.jsonObject
          ?.get("translations")
          ?.jsonArray
          ?.firstOrNull()
          ?.jsonObject
          ?.get("translatedText")
          ?.jsonPrimitive
          ?.content
          .orEmpty()

      OnlineProviderType.DEEPL ->
        root["translations"]
          ?.jsonArray
          ?.firstOrNull()
          ?.jsonObject
          ?.get("text")
          ?.jsonPrimitive
          ?.content
          .orEmpty()

      OnlineProviderType.OPENAI_COMPATIBLE ->
        root["choices"]
          ?.jsonArray
          ?.firstOrNull()
          ?.jsonObject
          ?.get("message")
          ?.jsonObject
          ?.get("content")
          ?.jsonPrimitive
          ?.content
          ?.trim()
          .orEmpty()

      OnlineProviderType.CUSTOM_JSON ->
        (root["translatedText"]
          ?: root["translation"]
          ?: root["text"]
          ?: root["result"])
          ?.jsonPrimitive
          ?.content
          .orEmpty()
    }
  }

  companion object {
    fun isEndpointSecure(endpoint: String): Boolean {
      val lower = endpoint.trim().lowercase()
      return lower.startsWith("https://") ||
        lower.startsWith("http://localhost") ||
        lower.startsWith("http://127.0.0.1")
    }
  }
}
