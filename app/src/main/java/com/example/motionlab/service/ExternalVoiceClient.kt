package com.example.motionlab.service

import android.content.Context
import android.media.MediaMetadataRetriever
import android.util.Base64
import com.example.motionlab.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Extensible Voice Provider Adapter Architecture for External Voice Studio & Voice API Providers.
 *
 * Implements real protocol-specific HTTP clients for:
 * 1. ElevenLabs (/v1/user/subscription, /v1/voices, /v1/text-to-speech/{voice_id}, /v1/voices/add)
 * 2. Cartesia (/voices, /tts/bytes using X-API-Key + Cartesia-Version & Cartesia JSON schema)
 * 3. Google Cloud Text-to-Speech (/v1/voices, /v1/text:synthesize with Base64 audioContent decode)
 * 4. OpenAI Audio (/v1/audio/speech)
 * 5. PlayHT (/api/v2/voices, /api/v2/tts/stream)
 * 6. On-Device Android TTS (RealTtsEngine WAV fallback, zero cost)
 * 7. Custom Voice API (extensible configurable endpoint + request template + binary/base64 response)
 *
 * Audio outputs are saved to permanent app storage (`filesDir/external_voice/`), never temp cache.
 */
interface VoiceProviderAdapter {
  val supportedType: VoiceProviderType

  suspend fun testAndDiscover(config: VoiceProviderConfig, apiKey: String): VoiceConnectionResult

  suspend fun synthesize(
    config: VoiceProviderConfig,
    apiKey: String,
    text: String,
    voiceId: String,
    voiceName: String,
    modelId: String,
    params: VoiceGenerationParams,
    outputDir: File
  ): Result<GeneratedVoiceAsset>

  suspend fun cloneVoice(
    config: VoiceProviderConfig,
    apiKey: String,
    voiceName: String,
    description: String,
    sampleAudioFile: File
  ): Result<VoiceCatalogEntry> = Result.failure(
    UnsupportedOperationException("${supportedType.displayName} does not support instant voice cloning via this adapter.")
  )
}

data class VoiceConnectionResult(
  val success: Boolean,
  val httpStatus: Int,
  val latencyMs: Long,
  val voices: List<VoiceCatalogEntry>,
  val quotaSummary: String,
  val canUseVoiceCloning: Boolean,
  val message: String
)

class ExternalVoiceClient(
  private val appContext: Context,
  private val keyVault: SecureKeyVault,
  private val localTtsEngine: RealTtsEngine,
  private val httpClient: OkHttpClient = defaultVoiceHttpClient()
) {

  companion object {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    const val CARTESIA_API_VERSION = "2025-04-16"

    fun defaultVoiceHttpClient(): OkHttpClient = OkHttpClient.Builder()
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(60, TimeUnit.SECONDS)
      .writeTimeout(45, TimeUnit.SECONDS)
      .build()
  }

  private val adapters: Map<VoiceProviderType, VoiceProviderAdapter> = listOf(
    ElevenLabsVoiceAdapter(httpClient),
    CartesiaVoiceAdapter(httpClient),
    GoogleCloudTtsAdapter(httpClient),
    OpenAiAudioAdapter(httpClient),
    PlayHtVoiceAdapter(httpClient),
    AndroidLocalVoiceAdapter(localTtsEngine),
    CustomVoiceAdapter(httpClient)
  ).associateBy { it.supportedType }

  private val permanentVoiceDir: File
    get() = File(appContext.filesDir, "external_voice").apply { mkdirs() }

  fun getAdapter(type: VoiceProviderType): VoiceProviderAdapter =
    adapters[type] ?: adapters.getValue(VoiceProviderType.CUSTOM)

  suspend fun testConnection(config: VoiceProviderConfig): VoiceConnectionResult {
    if (!config.enabled) {
      return VoiceConnectionResult(false, 0, 0L, emptyList(), "Disabled", false, "Provider is disabled.")
    }
    if (config.type == VoiceProviderType.CUSTOM) {
      val base = config.baseUrl.trim().trimEnd('/')
      val path = config.endpointPath.trim()
      val combined = when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.isNotBlank() -> "$base/${path.trimStart('/')}"
        else -> base
      }
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(
        combined,
        allowLocalHttp = true,
        requireApiPath = true
      )
      if (!urlCheck.isValid) {
        return VoiceConnectionResult(
          success = false,
          httpStatus = 0,
          latencyMs = 0L,
          voices = emptyList(),
          quotaSummary = "Invalid API endpoint",
          canUseVoiceCloning = false,
          message = urlCheck.error ?: "Custom voice provider requires a valid API endpoint path."
        )
      }
    }
    val apiKey = if (config.type == VoiceProviderType.ANDROID_LOCAL_TTS || config.authMethod == AuthMethod.NONE) {
      ""
    } else {
      keyVault.getKey(config.vaultKeyId).orEmpty()
    }
    if (config.type != VoiceProviderType.ANDROID_LOCAL_TTS && config.authMethod != AuthMethod.NONE && apiKey.isBlank()) {
      return VoiceConnectionResult(
        success = false,
        httpStatus = 0,
        latencyMs = 0L,
        voices = emptyList(),
        quotaSummary = "API key required",
        canUseVoiceCloning = false,
        message = "Configure an API key for ${config.name} before testing connection."
      )
    }
    if (!EndpointSecurityValidator.checkRateLimit("voice_test_${config.id}", maxCallsPerMinute = 20)) {
      return VoiceConnectionResult(false, 429, 0L, emptyList(), config.quotaSummary, false, "Rate limit exceeded.")
    }
    return getAdapter(config.type).testAndDiscover(config, apiKey)
  }

  suspend fun generateSpeech(
    config: VoiceProviderConfig,
    text: String,
    voiceId: String,
    voiceName: String,
    modelId: String,
    params: VoiceGenerationParams
  ): Result<GeneratedVoiceAsset> {
    if (!config.enabled) {
      return Result.failure(IllegalStateException("${config.name} is currently disabled."))
    }
    if (text.trim().isEmpty()) {
      return Result.failure(IllegalArgumentException("Enter text to synthesize."))
    }
    if (text.length > 5000) {
      return Result.failure(IllegalArgumentException("Text exceeds the 5,000-character safety limit per request."))
    }
    val apiKey = if (config.type == VoiceProviderType.ANDROID_LOCAL_TTS || config.authMethod == AuthMethod.NONE) {
      ""
    } else {
      keyVault.getKey(config.vaultKeyId).orEmpty()
    }
    if (config.type != VoiceProviderType.ANDROID_LOCAL_TTS && config.authMethod != AuthMethod.NONE && apiKey.isBlank()) {
      return Result.failure(IllegalStateException("API key is missing for ${config.name}."))
    }
    if (!EndpointSecurityValidator.checkRateLimit("voice_gen_${config.id}", maxCallsPerMinute = 20)) {
      return Result.failure(IllegalStateException("Rate limit exceeded for ${config.name}. Please wait."))
    }
    return getAdapter(config.type).synthesize(
      config = config,
      apiKey = apiKey,
      text = text.trim(),
      voiceId = voiceId,
      voiceName = voiceName,
      modelId = modelId,
      params = params,
      outputDir = permanentVoiceDir
    )
  }

  suspend fun cloneVoice(
    config: VoiceProviderConfig,
    voiceName: String,
    description: String,
    sampleAudioFile: File
  ): Result<VoiceCatalogEntry> {
    if (!config.type.supportsVoiceCloningApi || !config.canUseVoiceCloning) {
      return Result.failure(
        IllegalStateException("Voice cloning is not enabled on your ${config.name} API plan. Test connection to verify account entitlements.")
      )
    }
    if (!sampleAudioFile.exists() || sampleAudioFile.length() < 1024L) {
      return Result.failure(IllegalArgumentException("Select a valid audio sample file (at least 1 KB)."))
    }
    val apiKey = keyVault.getKey(config.vaultKeyId).orEmpty()
    if (apiKey.isBlank()) {
      return Result.failure(IllegalStateException("API key missing for ${config.name}."))
    }
    return getAdapter(config.type).cloneVoice(config, apiKey, voiceName, description, sampleAudioFile)
  }

  // ------------------------------------------------------------------
  // 1. ElevenLabs Real Adapter
  // ------------------------------------------------------------------
  private class ElevenLabsVoiceAdapter(private val http: OkHttpClient) : VoiceProviderAdapter {
    override val supportedType = VoiceProviderType.ELEVENLABS

    override suspend fun testAndDiscover(config: VoiceProviderConfig, apiKey: String): VoiceConnectionResult {
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) {
        return VoiceConnectionResult(false, 0, 0L, emptyList(), "Invalid URL", false, urlCheck.error ?: "Invalid URL")
      }
      val base = urlCheck.normalizedUrl
      return withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        try {
          var quota = "Connected"
          var canClone = false
          var subCode = 200

          // 1. Real subscription & quota check
          val subReq = Request.Builder()
            .url("$base/v1/user/subscription")
            .addHeader("xi-api-key", apiKey)
            .get()
            .build()
          http.newCall(subReq).execute().use { resp ->
            subCode = resp.code
            val body = resp.body?.string().orEmpty()
            if (resp.isSuccessful) {
              val json = JSONObject(body)
              val used = json.optInt("character_count", -1)
              val limit = json.optInt("character_limit", -1)
              val tier = json.optString("tier", "standard")
              canClone = json.optBoolean("can_use_instant_voice_cloning", false)
              quota = if (used >= 0 && limit > 0) {
                "Tier: $tier • ${limit - used} / $limit chars left"
              } else {
                "Tier: $tier"
              }
            } else if (resp.code == 401 || resp.code == 403) {
              val err = EndpointSecurityValidator.redactSecrets(parseApiErr(body, resp.code), listOf(apiKey))
              return@withContext VoiceConnectionResult(false, resp.code, System.currentTimeMillis() - started, emptyList(), "Auth Failed", false, err)
            }
          }

          // 2. Real voice list discovery
          val voicesReq = Request.Builder()
            .url("$base/v1/voices")
            .addHeader("xi-api-key", apiKey)
            .get()
            .build()
          http.newCall(voicesReq).execute().use { resp ->
            val elapsed = System.currentTimeMillis() - started
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              val err = EndpointSecurityValidator.redactSecrets(parseApiErr(body, resp.code), listOf(apiKey))
              return@withContext VoiceConnectionResult(false, resp.code, elapsed, emptyList(), quota, canClone, err)
            }
            val arr = JSONObject(body).optJSONArray("voices") ?: JSONArray()
            val voices = mutableListOf<VoiceCatalogEntry>()
            for (i in 0 until arr.length()) {
              val v = arr.optJSONObject(i) ?: continue
              val id = v.optString("voice_id")
              val name = v.optString("name")
              if (id.isNotBlank() && name.isNotBlank()) {
                val labels = v.optJSONObject("labels")
                val accent = labels?.optString("accent").orEmpty()
                voices.add(
                  VoiceCatalogEntry(
                    voiceId = id,
                    name = if (accent.isNotBlank()) "$name ($accent)" else name,
                    language = labels?.optString("language").orEmpty().ifBlank { "Multilingual" },
                    category = v.optString("category", "premade"),
                    previewUrl = v.optString("preview_url", "")
                  )
                )
              }
            }
            VoiceConnectionResult(
              success = true,
              httpStatus = subCode,
              latencyMs = elapsed,
              voices = voices,
              quotaSummary = quota,
              canUseVoiceCloning = canClone,
              message = "ElevenLabs connected • ${voices.size} voices loaded ($quota)"
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val safe = EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Network error", listOf(apiKey))
          VoiceConnectionResult(false, 0, System.currentTimeMillis() - started, emptyList(), "Connection Failed", false, safe)
        }
      }
    }

    override suspend fun synthesize(
      config: VoiceProviderConfig,
      apiKey: String,
      text: String,
      voiceId: String,
      voiceName: String,
      modelId: String,
      params: VoiceGenerationParams,
      outputDir: File
    ): Result<GeneratedVoiceAsset> {
      if (voiceId.isBlank()) return Result.failure(IllegalArgumentException("Select an ElevenLabs voice first."))
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) return Result.failure(IllegalArgumentException(urlCheck.error))

      return withContext(Dispatchers.IO) {
        try {
          val chosenModel = modelId.ifBlank { "eleven_multilingual_v2" }
          val voiceSettings = JSONObject()
            .put("stability", params.stability.coerceIn(0f, 1f).toDouble())
            .put("similarity_boost", params.similarityBoost.coerceIn(0f, 1f).toDouble())
            .put("style", params.style.coerceIn(0f, 1f).toDouble())
            .put("use_speaker_boost", params.useSpeakerBoost)
            .put("speed", params.speed.coerceIn(0.7f, 1.2f).toDouble())

          val payload = JSONObject()
            .put("text", text)
            .put("model_id", chosenModel)
            .put("voice_settings", voiceSettings)

          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/v1/text-to-speech/$voiceId")
            .addHeader("xi-api-key", apiKey)
            .addHeader("Accept", "audio/mpeg")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

          http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
              val err = EndpointSecurityValidator.redactSecrets(parseApiErr(resp.body?.string().orEmpty(), resp.code), listOf(apiKey))
              return@withContext Result.failure(IllegalStateException("ElevenLabs HTTP ${resp.code}: $err"))
            }
            val bytes = resp.body?.bytes() ?: return@withContext Result.failure(IllegalStateException("Empty audio response."))
            val outFile = File(outputDir, "elevenlabs_${System.currentTimeMillis()}.mp3")
            outFile.writeBytes(bytes)
            val durMs = measureAudioDurationMs(outFile)
            Result.success(
              GeneratedVoiceAsset(
                id = "vgen_${UUID.randomUUID().toString().take(8)}",
                providerId = config.id,
                providerName = config.name,
                providerType = supportedType,
                voiceId = voiceId,
                voiceName = voiceName.ifBlank { voiceId },
                modelId = chosenModel,
                text = text,
                characterCount = text.length,
                filePath = outFile.absolutePath,
                format = "MP3",
                durationMs = durMs,
                sizeBytes = outFile.length(),
                costEstimateNote = "${text.length} ElevenLabs chars billed to your API account"
              )
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Result.failure(IllegalStateException(EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "ElevenLabs error", listOf(apiKey))))
        }
      }
    }

    override suspend fun cloneVoice(
      config: VoiceProviderConfig,
      apiKey: String,
      voiceName: String,
      description: String,
      sampleAudioFile: File
    ): Result<VoiceCatalogEntry> {
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) return Result.failure(IllegalArgumentException(urlCheck.error))
      return withContext(Dispatchers.IO) {
        try {
          val multi = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("name", voiceName.trim().take(60))
            .addFormDataPart("description", description.trim().take(200))
            .addFormDataPart(
              "files",
              sampleAudioFile.name,
              sampleAudioFile.asRequestBody("audio/mpeg".toMediaType())
            )
            .build()

          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/v1/voices/add")
            .addHeader("xi-api-key", apiKey)
            .post(multi)
            .build()

          http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              val err = EndpointSecurityValidator.redactSecrets(parseApiErr(body, resp.code), listOf(apiKey))
              return@withContext Result.failure(IllegalStateException("ElevenLabs Voice Clone HTTP ${resp.code}: $err"))
            }
            val newId = JSONObject(body).optString("voice_id")
            if (newId.isBlank()) {
              Result.failure(IllegalStateException("ElevenLabs returned no voice_id."))
            } else {
              Result.success(VoiceCatalogEntry(voiceId = newId, name = voiceName.trim(), language = "Cloned", category = "cloned"))
            }
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Result.failure(IllegalStateException(EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Clone error", listOf(apiKey))))
        }
      }
    }
  }

  // ------------------------------------------------------------------
  // 2. Cartesia Real Adapter (Cartesia API Spec: X-API-Key + Cartesia-Version)
  // ------------------------------------------------------------------
  private class CartesiaVoiceAdapter(private val http: OkHttpClient) : VoiceProviderAdapter {
    override val supportedType = VoiceProviderType.CARTESIA

    override suspend fun testAndDiscover(config: VoiceProviderConfig, apiKey: String): VoiceConnectionResult {
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) {
        return VoiceConnectionResult(false, 0, 0L, emptyList(), "Invalid URL", false, urlCheck.error ?: "Invalid URL")
      }
      return withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        try {
          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/voices")
            .addHeader("X-API-Key", apiKey)
            .addHeader("Cartesia-Version", CARTESIA_API_VERSION)
            .get()
            .build()
          http.newCall(req).execute().use { resp ->
            val elapsed = System.currentTimeMillis() - started
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              val err = EndpointSecurityValidator.redactSecrets(parseApiErr(body, resp.code), listOf(apiKey))
              return@withContext VoiceConnectionResult(false, resp.code, elapsed, emptyList(), "Connection Failed", false, err)
            }
            val voices = parseCartesiaVoices(body)
            VoiceConnectionResult(
              success = true,
              httpStatus = resp.code,
              latencyMs = elapsed,
              voices = voices,
              quotaSummary = "Cartesia API v$CARTESIA_API_VERSION connected (check Cartesia dashboard for credits)",
              canUseVoiceCloning = false,
              message = "Cartesia connected • ${voices.size} voices discovered"
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val safe = EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Network error", listOf(apiKey))
          VoiceConnectionResult(false, 0, System.currentTimeMillis() - started, emptyList(), "Failed", false, safe)
        }
      }
    }

    override suspend fun synthesize(
      config: VoiceProviderConfig,
      apiKey: String,
      text: String,
      voiceId: String,
      voiceName: String,
      modelId: String,
      params: VoiceGenerationParams,
      outputDir: File
    ): Result<GeneratedVoiceAsset> {
      if (voiceId.isBlank()) return Result.failure(IllegalArgumentException("Select a Cartesia voice first."))
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) return Result.failure(IllegalArgumentException(urlCheck.error))

      return withContext(Dispatchers.IO) {
        try {
          val chosenModel = modelId.ifBlank { "sonic-2" }
          val speedTag = when {
            params.speed <= 0.8f -> "slow"
            params.speed >= 1.2f -> "fast"
            else -> "normal"
          }
          val voiceObj = JSONObject()
            .put("mode", "id")
            .put("id", voiceId)
          val experimentalControls = JSONObject().put("speed", speedTag)
          if (params.emotion.isNotBlank() && params.emotion != "neutral") {
            experimentalControls.put("emotion", JSONArray().put("${params.emotion}:high"))
          }
          voiceObj.put("__experimental_controls", experimentalControls)

          val outputFormat = JSONObject()
            .put("container", "wav")
            .put("encoding", "pcm_s16le")
            .put("sample_rate", 44100)

          val payload = JSONObject()
            .put("model_id", chosenModel)
            .put("transcript", text)
            .put("voice", voiceObj)
            .put("language", params.languageCode.ifBlank { "en" })
            .put("output_format", outputFormat)

          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/tts/bytes")
            .addHeader("X-API-Key", apiKey)
            .addHeader("Cartesia-Version", CARTESIA_API_VERSION)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

          http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
              val err = EndpointSecurityValidator.redactSecrets(parseApiErr(resp.body?.string().orEmpty(), resp.code), listOf(apiKey))
              return@withContext Result.failure(IllegalStateException("Cartesia HTTP ${resp.code}: $err"))
            }
            val bytes = resp.body?.bytes() ?: return@withContext Result.failure(IllegalStateException("Empty WAV response from Cartesia."))
            val outFile = File(outputDir, "cartesia_${System.currentTimeMillis()}.wav")
            outFile.writeBytes(bytes)
            val durMs = measureAudioDurationMs(outFile)
            Result.success(
              GeneratedVoiceAsset(
                id = "vgen_${UUID.randomUUID().toString().take(8)}",
                providerId = config.id,
                providerName = config.name,
                providerType = supportedType,
                voiceId = voiceId,
                voiceName = voiceName.ifBlank { voiceId },
                modelId = chosenModel,
                text = text,
                characterCount = text.length,
                filePath = outFile.absolutePath,
                format = "WAV",
                durationMs = durMs,
                sizeBytes = outFile.length(),
                costEstimateNote = "${text.length} chars billed via Cartesia Sonic API"
              )
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Result.failure(IllegalStateException(EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Cartesia error", listOf(apiKey))))
        }
      }
    }

    private fun parseCartesiaVoices(body: String): List<VoiceCatalogEntry> {
      val list = mutableListOf<VoiceCatalogEntry>()
      val trimmed = body.trim()
      val arr = when {
        trimmed.startsWith("[") -> JSONArray(trimmed)
        trimmed.startsWith("{") -> JSONObject(trimmed).optJSONArray("data") ?: JSONArray()
        else -> JSONArray()
      }
      for (i in 0 until arr.length().coerceAtMost(80)) {
        val v = arr.optJSONObject(i) ?: continue
        val id = v.optString("id")
        val name = v.optString("name")
        if (id.isNotBlank() && name.isNotBlank()) {
          list.add(
            VoiceCatalogEntry(
              voiceId = id,
              name = name,
              language = v.optString("language", "en"),
              category = if (v.optBoolean("is_public", true)) "public" else "custom"
            )
          )
        }
      }
      return list
    }
  }

  // ------------------------------------------------------------------
  // 3. Google Cloud Text-to-Speech Real Adapter
  // ------------------------------------------------------------------
  private class GoogleCloudTtsAdapter(private val http: OkHttpClient) : VoiceProviderAdapter {
    override val supportedType = VoiceProviderType.GOOGLE_CLOUD_TTS

    override suspend fun testAndDiscover(config: VoiceProviderConfig, apiKey: String): VoiceConnectionResult {
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) return VoiceConnectionResult(false, 0, 0L, emptyList(), "Invalid URL", false, urlCheck.error ?: "Invalid URL")
      return withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        try {
          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/v1/voices")
            .addHeader("X-Goog-Api-Key", apiKey)
            .get()
            .build()
          http.newCall(req).execute().use { resp ->
            val elapsed = System.currentTimeMillis() - started
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              return@withContext VoiceConnectionResult(false, resp.code, elapsed, emptyList(), "Auth/API Failed", false, EndpointSecurityValidator.redactSecrets(parseApiErr(body, resp.code), listOf(apiKey)))
            }
            val arr = JSONObject(body).optJSONArray("voices") ?: JSONArray()
            val voices = mutableListOf<VoiceCatalogEntry>()
            for (i in 0 until arr.length().coerceAtMost(100)) {
              val v = arr.optJSONObject(i) ?: continue
              val name = v.optString("name")
              val langArr = v.optJSONArray("languageCodes")
              val lang = langArr?.optString(0) ?: "en-US"
              if (name.isNotBlank()) {
                voices.add(VoiceCatalogEntry(voiceId = name, name = "$name ($lang)", language = lang, category = v.optString("ssmlGender", "")))
              }
            }
            VoiceConnectionResult(true, resp.code, elapsed, voices, "Google Cloud TTS connected (${voices.size} voices)", false, "Connected • ${voices.size} voices loaded")
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          VoiceConnectionResult(false, 0, System.currentTimeMillis() - started, emptyList(), "Failed", false, EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Error", listOf(apiKey)))
        }
      }
    }

    override suspend fun synthesize(
      config: VoiceProviderConfig,
      apiKey: String,
      text: String,
      voiceId: String,
      voiceName: String,
      modelId: String,
      params: VoiceGenerationParams,
      outputDir: File
    ): Result<GeneratedVoiceAsset> {
      val chosenVoice = voiceId.ifBlank { "en-US-Neural2-F" }
      val langCode = chosenVoice.split("-").take(2).joinToString("-").ifBlank { "en-US" }
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) return Result.failure(IllegalArgumentException(urlCheck.error))

      return withContext(Dispatchers.IO) {
        try {
          val payload = JSONObject()
            .put("input", JSONObject().put("text", text))
            .put("voice", JSONObject().put("languageCode", langCode).put("name", chosenVoice))
            .put(
              "audioConfig",
              JSONObject()
                .put("audioEncoding", "MP3")
                .put("speakingRate", params.speed.coerceIn(0.25f, 4.0f).toDouble())
                .put("pitch", params.pitch.coerceIn(-20f, 20f).toDouble())
            )

          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/v1/text:synthesize")
            .addHeader("X-Goog-Api-Key", apiKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

          http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              return@withContext Result.failure(IllegalStateException("Google Cloud TTS HTTP ${resp.code}: ${EndpointSecurityValidator.redactSecrets(parseApiErr(body, resp.code), listOf(apiKey))}"))
            }
            val b64 = JSONObject(body).optString("audioContent")
            if (b64.isBlank()) return@withContext Result.failure(IllegalStateException("Missing audioContent in Google TTS response."))
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            val outFile = File(outputDir, "gtts_${System.currentTimeMillis()}.mp3")
            outFile.writeBytes(bytes)
            Result.success(
              GeneratedVoiceAsset(
                id = "vgen_${UUID.randomUUID().toString().take(8)}",
                providerId = config.id,
                providerName = config.name,
                providerType = supportedType,
                voiceId = chosenVoice,
                voiceName = voiceName.ifBlank { chosenVoice },
                modelId = modelId.ifBlank { "Neural2" },
                text = text,
                characterCount = text.length,
                filePath = outFile.absolutePath,
                format = "MP3",
                durationMs = measureAudioDurationMs(outFile),
                sizeBytes = outFile.length(),
                costEstimateNote = "${text.length} chars billed to Google Cloud project"
              )
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Result.failure(IllegalStateException(EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Google TTS error", listOf(apiKey))))
        }
      }
    }
  }

  // ------------------------------------------------------------------
  // 4. OpenAI Audio Speech Real Adapter
  // ------------------------------------------------------------------
  private class OpenAiAudioAdapter(private val http: OkHttpClient) : VoiceProviderAdapter {
    override val supportedType = VoiceProviderType.OPENAI_AUDIO

    private val officialVoices = listOf(
      VoiceCatalogEntry("alloy", "Alloy (Balanced)", "Multi", "openai"),
      VoiceCatalogEntry("ash", "Ash (Clear)", "Multi", "openai"),
      VoiceCatalogEntry("coral", "Coral (Warm)", "Multi", "openai"),
      VoiceCatalogEntry("echo", "Echo (Deep)", "Multi", "openai"),
      VoiceCatalogEntry("fable", "Fable (Storyteller)", "Multi", "openai"),
      VoiceCatalogEntry("nova", "Nova (Energetic)", "Multi", "openai"),
      VoiceCatalogEntry("onyx", "Onyx (Authoritative)", "Multi", "openai"),
      VoiceCatalogEntry("sage", "Sage (Calm)", "Multi", "openai"),
      VoiceCatalogEntry("shimmer", "Shimmer (Bright)", "Multi", "openai")
    )

    override suspend fun testAndDiscover(config: VoiceProviderConfig, apiKey: String): VoiceConnectionResult {
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) return VoiceConnectionResult(false, 0, 0L, emptyList(), "Invalid URL", false, urlCheck.error ?: "Invalid URL")
      return withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        try {
          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/v1/models")
            .addHeader("Authorization", "Bearer $apiKey")
            .get()
            .build()
          http.newCall(req).execute().use { resp ->
            val elapsed = System.currentTimeMillis() - started
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              return@withContext VoiceConnectionResult(false, resp.code, elapsed, emptyList(), "Auth Failed", false, EndpointSecurityValidator.redactSecrets(parseApiErr(body, resp.code), listOf(apiKey)))
            }
            VoiceConnectionResult(true, resp.code, elapsed, officialVoices, "OpenAI Audio API verified", false, "Connected • ${officialVoices.size} OpenAI speech voices available")
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          VoiceConnectionResult(false, 0, System.currentTimeMillis() - started, emptyList(), "Failed", false, EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Error", listOf(apiKey)))
        }
      }
    }

    override suspend fun synthesize(
      config: VoiceProviderConfig,
      apiKey: String,
      text: String,
      voiceId: String,
      voiceName: String,
      modelId: String,
      params: VoiceGenerationParams,
      outputDir: File
    ): Result<GeneratedVoiceAsset> {
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) return Result.failure(IllegalArgumentException(urlCheck.error))
      return withContext(Dispatchers.IO) {
        try {
          val chosenModel = modelId.ifBlank { "gpt-4o-mini-tts" }
          val chosenVoice = voiceId.ifBlank { "alloy" }
          val payload = JSONObject()
            .put("model", chosenModel)
            .put("voice", chosenVoice)
            .put("input", text)
            .put("speed", params.speed.coerceIn(0.25f, 4.0f).toDouble())
            .put("response_format", "mp3")

          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/v1/audio/speech")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

          http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
              return@withContext Result.failure(IllegalStateException("OpenAI Audio HTTP ${resp.code}: ${EndpointSecurityValidator.redactSecrets(parseApiErr(resp.body?.string().orEmpty(), resp.code), listOf(apiKey))}"))
            }
            val bytes = resp.body?.bytes() ?: return@withContext Result.failure(IllegalStateException("Empty MP3 response."))
            val outFile = File(outputDir, "openai_tts_${System.currentTimeMillis()}.mp3")
            outFile.writeBytes(bytes)
            Result.success(
              GeneratedVoiceAsset(
                id = "vgen_${UUID.randomUUID().toString().take(8)}",
                providerId = config.id,
                providerName = config.name,
                providerType = supportedType,
                voiceId = chosenVoice,
                voiceName = voiceName.ifBlank { chosenVoice },
                modelId = chosenModel,
                text = text,
                characterCount = text.length,
                filePath = outFile.absolutePath,
                format = "MP3",
                durationMs = measureAudioDurationMs(outFile),
                sizeBytes = outFile.length(),
                costEstimateNote = "${text.length} chars billed to OpenAI Audio API"
              )
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Result.failure(IllegalStateException(EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "OpenAI Audio error", listOf(apiKey))))
        }
      }
    }
  }

  // ------------------------------------------------------------------
  // 5. PlayHT Real Adapter
  // ------------------------------------------------------------------
  private class PlayHtVoiceAdapter(private val http: OkHttpClient) : VoiceProviderAdapter {
    override val supportedType = VoiceProviderType.PLAYHT

    override suspend fun testAndDiscover(config: VoiceProviderConfig, apiKey: String): VoiceConnectionResult {
      if (config.secondaryUserId.isBlank()) {
        return VoiceConnectionResult(false, 0, 0L, emptyList(), "X-USER-ID required", false, "PlayHT requires both API Secret Key and X-USER-ID.")
      }
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) return VoiceConnectionResult(false, 0, 0L, emptyList(), "Invalid URL", false, urlCheck.error ?: "Invalid URL")
      return withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        try {
          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/api/v2/voices")
            .addHeader("AUTHORIZATION", apiKey)
            .addHeader("X-USER-ID", config.secondaryUserId.trim())
            .addHeader("Accept", "application/json")
            .get()
            .build()
          http.newCall(req).execute().use { resp ->
            val elapsed = System.currentTimeMillis() - started
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              return@withContext VoiceConnectionResult(false, resp.code, elapsed, emptyList(), "Failed", false, EndpointSecurityValidator.redactSecrets(parseApiErr(body, resp.code), listOf(apiKey)))
            }
            val arr = if (body.trim().startsWith("[")) JSONArray(body) else JSONArray()
            val voices = mutableListOf<VoiceCatalogEntry>()
            for (i in 0 until arr.length().coerceAtMost(60)) {
              val v = arr.optJSONObject(i) ?: continue
              val id = v.optString("id")
              val name = v.optString("name")
              if (id.isNotBlank() && name.isNotBlank()) {
                voices.add(VoiceCatalogEntry(voiceId = id, name = name, language = v.optString("language", "en"), category = v.optString("style", "")))
              }
            }
            VoiceConnectionResult(true, resp.code, elapsed, voices, "PlayHT connected (${voices.size} voices)", false, "Connected • ${voices.size} PlayHT voices loaded")
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          VoiceConnectionResult(false, 0, System.currentTimeMillis() - started, emptyList(), "Failed", false, EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Error", listOf(apiKey)))
        }
      }
    }

    override suspend fun synthesize(
      config: VoiceProviderConfig,
      apiKey: String,
      text: String,
      voiceId: String,
      voiceName: String,
      modelId: String,
      params: VoiceGenerationParams,
      outputDir: File
    ): Result<GeneratedVoiceAsset> {
      if (config.secondaryUserId.isBlank()) return Result.failure(IllegalArgumentException("PlayHT X-USER-ID is required."))
      if (voiceId.isBlank()) return Result.failure(IllegalArgumentException("Select a PlayHT voice first."))
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(config.baseUrl.ifBlank { supportedType.defaultBaseUrl })
      if (!urlCheck.isValid) return Result.failure(IllegalArgumentException(urlCheck.error))

      return withContext(Dispatchers.IO) {
        try {
          val chosenModel = modelId.ifBlank { "Play3.0-mini" }
          val payload = JSONObject()
            .put("text", text)
            .put("voice", voiceId)
            .put("voice_engine", chosenModel)
            .put("output_format", "mp3")
            .put("speed", params.speed.coerceIn(0.5f, 2.0f).toDouble())

          val req = Request.Builder()
            .url("${urlCheck.normalizedUrl}/api/v2/tts/stream")
            .addHeader("AUTHORIZATION", apiKey)
            .addHeader("X-USER-ID", config.secondaryUserId.trim())
            .addHeader("Accept", "audio/mpeg")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

          http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
              return@withContext Result.failure(IllegalStateException("PlayHT HTTP ${resp.code}: ${EndpointSecurityValidator.redactSecrets(parseApiErr(resp.body?.string().orEmpty(), resp.code), listOf(apiKey))}"))
            }
            val bytes = resp.body?.bytes() ?: return@withContext Result.failure(IllegalStateException("Empty audio response."))
            val outFile = File(outputDir, "playht_${System.currentTimeMillis()}.mp3")
            outFile.writeBytes(bytes)
            Result.success(
              GeneratedVoiceAsset(
                id = "vgen_${UUID.randomUUID().toString().take(8)}",
                providerId = config.id,
                providerName = config.name,
                providerType = supportedType,
                voiceId = voiceId,
                voiceName = voiceName.ifBlank { voiceId },
                modelId = chosenModel,
                text = text,
                characterCount = text.length,
                filePath = outFile.absolutePath,
                format = "MP3",
                durationMs = measureAudioDurationMs(outFile),
                sizeBytes = outFile.length(),
                costEstimateNote = "${text.length} chars billed to PlayHT"
              )
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Result.failure(IllegalStateException(EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "PlayHT error", listOf(apiKey))))
        }
      }
    }
  }

  // ------------------------------------------------------------------
  // 6. On-Device Android TTS Adapter (Zero-Cost Local Fallback)
  // ------------------------------------------------------------------
  private class AndroidLocalVoiceAdapter(private val tts: RealTtsEngine) : VoiceProviderAdapter {
    override val supportedType = VoiceProviderType.ANDROID_LOCAL_TTS

    private val localVoices = listOf(
      VoiceCatalogEntry("local_bn", "Bengali Narrator (On-Device)", "Bengali", "local"),
      VoiceCatalogEntry("local_en", "English Studio (On-Device)", "English", "local"),
      VoiceCatalogEntry("local_hi", "Hindi Narrator (On-Device)", "Hindi", "local"),
      VoiceCatalogEntry("local_es", "Spanish Narrator (On-Device)", "Spanish", "local")
    )

    override suspend fun testAndDiscover(config: VoiceProviderConfig, apiKey: String): VoiceConnectionResult {
      return VoiceConnectionResult(
        success = true,
        httpStatus = 200,
        latencyMs = 5L,
        voices = localVoices,
        quotaSummary = "Unlimited • Free On-Device Android TTS WAV Engine",
        canUseVoiceCloning = false,
        message = "On-Device Android TTS ready (4 language presets)"
      )
    }

    override suspend fun synthesize(
      config: VoiceProviderConfig,
      apiKey: String,
      text: String,
      voiceId: String,
      voiceName: String,
      modelId: String,
      params: VoiceGenerationParams,
      outputDir: File
    ): Result<GeneratedVoiceAsset> {
      val lang = when (voiceId) {
        "local_bn" -> "Bengali"
        "local_hi" -> "Hindi"
        "local_es" -> "Spanish"
        else -> "English"
      }
      val preset = VoicePreset(
        id = voiceId.ifBlank { "local_en" },
        name = voiceName.ifBlank { "$lang Narrator" },
        language = lang,
        gender = "Neutral",
        description = "On-device TTS",
        tags = listOf("Local")
      )
      val pitchNormalized = (1.0f + (params.pitch / 40f)).coerceIn(0.6f, 1.5f)
      val res = tts.synthesizeToWav(text, preset, params.speed.coerceIn(0.5f, 2.0f), pitchNormalized)
      return res.map { synth ->
        GeneratedVoiceAsset(
          id = "vgen_${UUID.randomUUID().toString().take(8)}",
          providerId = config.id,
          providerName = config.name,
          providerType = supportedType,
          voiceId = preset.id,
          voiceName = preset.name,
          modelId = "android.speech.tts",
          text = text,
          characterCount = text.length,
          filePath = synth.wavFile.absolutePath,
          format = "WAV",
          durationMs = synth.durationMs,
          sizeBytes = synth.sizeBytes,
          costEstimateNote = "Free • Synthesized locally on Android"
        )
      }
    }
  }

  // ------------------------------------------------------------------
  // 7. Extensible Custom Voice API Adapter
  // ------------------------------------------------------------------
  private class CustomVoiceAdapter(private val http: OkHttpClient) : VoiceProviderAdapter {
    override val supportedType = VoiceProviderType.CUSTOM

    override suspend fun testAndDiscover(config: VoiceProviderConfig, apiKey: String): VoiceConnectionResult {
      val fullUrl = buildCustomEndpoint(config)
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(fullUrl, allowLocalHttp = true, requireApiPath = true)
      if (!urlCheck.isValid) {
        return VoiceConnectionResult(false, 0, 0L, emptyList(), "Invalid API Endpoint", false, urlCheck.error ?: "Invalid endpoint")
      }
      return withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        try {
          val reqBuilder = Request.Builder().url(urlCheck.normalizedUrl).method("HEAD", null)
          applyCustomAuth(reqBuilder, config, apiKey)
          http.newCall(reqBuilder.build()).execute().use { resp ->
            val elapsed = System.currentTimeMillis() - started
            val reachable = resp.code in 200..405 // 405 Method Not Allowed still confirms POST-only TTS route exists
            val configuredVoice = config.selectedVoiceId.takeIf { it.isNotBlank() }?.let {
              listOf(VoiceCatalogEntry(it, it, "Custom", "custom"))
            } ?: emptyList()
            VoiceConnectionResult(
              success = reachable,
              httpStatus = resp.code,
              latencyMs = elapsed,
              voices = configuredVoice,
              quotaSummary = if (reachable) "Custom endpoint reachable (HTTP ${resp.code})" else "Unreachable (HTTP ${resp.code})",
              canUseVoiceCloning = false,
              message = if (reachable) "Custom Voice endpoint reachable (HTTP ${resp.code})" else "Endpoint returned HTTP ${resp.code}"
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          VoiceConnectionResult(false, 0, System.currentTimeMillis() - started, emptyList(), "Failed", false, EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Network error", listOf(apiKey)))
        }
      }
    }

    override suspend fun synthesize(
      config: VoiceProviderConfig,
      apiKey: String,
      text: String,
      voiceId: String,
      voiceName: String,
      modelId: String,
      params: VoiceGenerationParams,
      outputDir: File
    ): Result<GeneratedVoiceAsset> {
      val fullUrl = buildCustomEndpoint(config)
      val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(fullUrl, allowLocalHttp = true, requireApiPath = true)
      if (!urlCheck.isValid) return Result.failure(IllegalArgumentException(urlCheck.error))

      return withContext(Dispatchers.IO) {
        try {
          val escapedText = JSONObject.quote(text).removePrefix("\"").removeSuffix("\"")
          val bodyStr = config.customRequestTemplate
            .replace("{{text}}", escapedText)
            .replace("{{voice}}", voiceId.ifBlank { config.selectedVoiceId })
            .replace("{{model}}", modelId.ifBlank { config.selectedModel })

          val reqBuilder = Request.Builder()
            .url(urlCheck.normalizedUrl)
            .post(bodyStr.toRequestBody(JSON_MEDIA_TYPE))
          applyCustomAuth(reqBuilder, config, apiKey)

          http.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
              return@withContext Result.failure(IllegalStateException("Custom Voice API HTTP ${resp.code}: ${EndpointSecurityValidator.redactSecrets(parseApiErr(resp.body?.string().orEmpty(), resp.code), listOf(apiKey))}"))
            }
            val audioBytes = if (config.customResponseMode == "BASE64_JSON") {
              val json = JSONObject(resp.body?.string().orEmpty())
              val b64 = json.optString(config.customBase64Field.ifBlank { "audioContent" })
              if (b64.isBlank()) return@withContext Result.failure(IllegalStateException("Response JSON missing '${config.customBase64Field}'."))
              Base64.decode(b64, Base64.DEFAULT)
            } else {
              resp.body?.bytes() ?: return@withContext Result.failure(IllegalStateException("Empty binary audio response."))
            }
            val ext = if (config.outputFormat.equals("wav", ignoreCase = true)) "wav" else "mp3"
            val outFile = File(outputDir, "custom_voice_${System.currentTimeMillis()}.$ext")
            outFile.writeBytes(audioBytes)
            Result.success(
              GeneratedVoiceAsset(
                id = "vgen_${UUID.randomUUID().toString().take(8)}",
                providerId = config.id,
                providerName = config.name,
                providerType = supportedType,
                voiceId = voiceId.ifBlank { config.selectedVoiceId },
                voiceName = voiceName.ifBlank { voiceId.ifBlank { "Custom Voice" } },
                modelId = modelId.ifBlank { config.selectedModel },
                text = text,
                characterCount = text.length,
                filePath = outFile.absolutePath,
                format = ext.uppercase(),
                durationMs = measureAudioDurationMs(outFile),
                sizeBytes = outFile.length(),
                costEstimateNote = "Custom API • check provider billing"
              )
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Result.failure(IllegalStateException(EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Custom Voice error", listOf(apiKey))))
        }
      }
    }

    private fun buildCustomEndpoint(config: VoiceProviderConfig): String {
      val base = config.baseUrl.trim().trimEnd('/')
      val path = config.endpointPath.trim()
      return when {
        path.isBlank() -> base
        path.startsWith("/") -> "$base$path"
        else -> "$base/$path"
      }
    }

    private fun applyCustomAuth(builder: Request.Builder, config: VoiceProviderConfig, apiKey: String) {
      if (apiKey.isBlank() || config.authMethod == AuthMethod.NONE) return
      val header = when (config.authMethod) {
        AuthMethod.CUSTOM_HEADER -> config.customHeaderName.ifBlank { "X-API-Key" }
        else -> config.authMethod.defaultHeader
      }
      if (header.isNotBlank()) {
        builder.addHeader(header, "${config.authMethod.prefix}$apiKey")
      }
    }
  }
}

private fun parseApiErr(body: String, code: Int): String {
  return try {
    val obj = JSONObject(body)
    obj.optJSONObject("detail")?.optString("message")?.takeIf { it.isNotBlank() }
      ?: obj.optString("detail").takeIf { it.isNotBlank() && !it.startsWith("{") }
      ?: obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
      ?: obj.optString("message").takeIf { it.isNotBlank() }
      ?: "HTTP $code error"
  } catch (_: Exception) {
    body.take(180).ifBlank { "HTTP $code error" }
  }
}

private fun measureAudioDurationMs(file: File): Long {
  return try {
    val mmr = MediaMetadataRetriever()
    mmr.setDataSource(file.absolutePath)
    val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 3000L
    mmr.release()
    dur.coerceAtLeast(500L)
  } catch (_: Exception) {
    // Fallback estimate from byte size if MediaMetadataRetriever unavailable (e.g., Robolectric)
    ((file.length() / 16000.0) * 1000.0).toLong().coerceAtLeast(1000L)
  }
}
