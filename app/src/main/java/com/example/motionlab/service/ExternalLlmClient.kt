package com.example.motionlab.service

import com.example.motionlab.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Real multi-protocol AI provider client with automatic transient error (HTTP 503/429/502/504)
 * exponential backoff retry and same-provider model failover.
 *
 * Supports:
 * - Firebase AI Logic (built-in keyless Gemini via GeminiAiService)
 * - Anthropic Messages API (/v1/messages, /v1/models with x-api-key + anthropic-version)
 * - OpenAI-compatible APIs (FreeModel, OpenAI, OpenRouter, Groq, Local Ollama/LM Studio)
 * - Custom HTTP JSON APIs
 */
class ExternalLlmClient(
  private val keyVault: SecureKeyVault,
  private val geminiAi: GeminiAiService,
  private val httpClient: OkHttpClient = defaultHttpClient(),
  private val retryBaseDelayMs: Long = 450L,
  private val maxRetriesPerModel: Int = 2
) {

  companion object {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    const val ANTHROPIC_VERSION = "2023-06-01"
    private val TRANSIENT_HTTP_CODES = setOf(408, 429, 500, 502, 503, 504, 520, 522, 524)

    fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(60, TimeUnit.SECONDS)
      .writeTimeout(30, TimeUnit.SECONDS)
      .retryOnConnectionFailure(true)
      .build()

    fun isTransientOverload(httpStatus: Int, errorMessage: String?): Boolean {
      if (httpStatus in TRANSIENT_HTTP_CODES) return true
      val msg = errorMessage.orEmpty().lowercase()
      return msg.contains("very busy") ||
        msg.contains("overloaded") ||
        msg.contains("temporarily unavailable") ||
        msg.contains("try again") ||
        msg.contains("retry in a few seconds") ||
        msg.contains("rate limit") ||
        msg.contains("timeout") ||
        msg.contains("timed out")
    }
  }

  data class ProviderTestResult(
    val success: Boolean,
    val httpStatus: Int,
    val latencyMs: Long,
    val discoveredModels: List<String>,
    val message: String,
    val usageNote: String = ""
  )

  data class ChatCompletionResult(
    val success: Boolean,
    val text: String,
    val httpStatus: Int,
    val latencyMs: Long,
    val tokenUsage: String = "",
    val error: String? = null,
    val resolvedModelId: String = ""
  )

  suspend fun testConnectionAndDiscoverModels(provider: ExternalAiProvider): ProviderTestResult {
    if (!provider.enabled) {
      return ProviderTestResult(false, 0, 0L, emptyList(), "Provider is disabled.")
    }

    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) {
      val started = System.currentTimeMillis()
      return try {
        val ping = geminiAi.runDeveloperPrompt(
          systemPrompt = "Reply with OK.",
          userPrompt = "Ping"
        )
        val elapsed = System.currentTimeMillis() - started
        ProviderTestResult(
          success = true,
          httpStatus = 200,
          latencyMs = elapsed,
          discoveredModels = listOf(GeminiAiService.MODEL_NAME),
          message = "Connected to Firebase AI Logic (${GeminiAiService.MODEL_NAME}): ${ping.take(40)}",
          usageNote = "Authenticated via Firebase App Check (no client API key required)"
        )
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        ProviderTestResult(
          success = false,
          httpStatus = 0,
          latencyMs = System.currentTimeMillis() - started,
          discoveredModels = listOf(GeminiAiService.MODEL_NAME),
          message = "Firebase AI Logic check failed: ${e.localizedMessage ?: "Network/App Check error"}"
        )
      }
    }

    val allowLocal = provider.protocol == LlmProtocol.LOCAL_LLM
    val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(
      rawUrl = provider.baseUrl,
      allowLocalHttp = allowLocal,
      requireApiPath = provider.protocol == LlmProtocol.CUSTOM_HTTP
    )
    if (!urlCheck.isValid) {
      return ProviderTestResult(false, 0, 0L, emptyList(), urlCheck.error ?: "Invalid Base URL")
    }

    val secret = if (provider.authMethod == AuthMethod.NONE) "" else keyVault.getKey(provider.vaultKeyId).orEmpty()
    if (provider.authMethod != AuthMethod.NONE && secret.isBlank()) {
      return ProviderTestResult(false, 0, 0L, emptyList(), "API key is missing. Configure a key in API Key Management or Provider settings.")
    }

    if (!EndpointSecurityValidator.checkRateLimit("test_${provider.id}", maxCallsPerMinute = 30)) {
      return ProviderTestResult(false, 429, 0L, emptyList(), "Rate limit exceeded. Wait a moment before testing again.")
    }

    return withContext(Dispatchers.IO) {
      val started = System.currentTimeMillis()
      var lastResult: ProviderTestResult? = null
      for (attempt in 0..1) {
        if (attempt > 0) {
          delay(retryBaseDelayMs)
        }
        try {
          val modelsEndpoint = resolveModelsEndpoint(urlCheck.normalizedUrl, provider.protocol)
          val reqBuilder = Request.Builder().url(modelsEndpoint).get()
          applyAuthHeaders(reqBuilder, provider, secret)
          if (provider.protocol == LlmProtocol.ANTHROPIC) {
            reqBuilder.addHeader("anthropic-version", ANTHROPIC_VERSION)
          }

          val attemptResult = httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val elapsed = System.currentTimeMillis() - started
            val body = resp.body?.string().orEmpty()
            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            val trimmedBody = body.trim()
            if (resp.isSuccessful) {
              val isHtmlOrNonJson = contentType.contains("text/html") ||
                trimmedBody.startsWith("<!doctype", ignoreCase = true) ||
                trimmedBody.startsWith("<html", ignoreCase = true) ||
                (trimmedBody.isNotEmpty() && !trimmedBody.startsWith("{") && !trimmedBody.startsWith("["))
              if (isHtmlOrNonJson) {
                ProviderTestResult(
                  success = false,
                  httpStatus = resp.code,
                  latencyMs = elapsed,
                  discoveredModels = emptyList(),
                  message = "Endpoint returned HTML/non-JSON instead of an API response. Verify the OpenAI-compatible base URL (for example https://freemodel.in/v1)."
                )
              } else {
                val models = parseModelIdsFromResponse(body, provider.protocol)
                val msg = if (models.isNotEmpty()) {
                  "Connected (HTTP ${resp.code}) • Discovered ${models.size} models from /v1/models"
                } else {
                  "Connected (HTTP ${resp.code}) • /v1/models returned no models; register a model manually if supported."
                }
                ProviderTestResult(
                  success = true,
                  httpStatus = resp.code,
                  latencyMs = elapsed,
                  discoveredModels = models,
                  message = msg,
                  usageNote = if (provider.isBillable) "External billable API • usage billed by provider" else "OpenAI-compatible endpoint • ${models.size} live models"
                )
              }
            } else {
              val safeErr = EndpointSecurityValidator.redactSecrets(extractHttpErrorMessage(body, resp.code), listOf(secret))
              ProviderTestResult(
                success = false,
                httpStatus = resp.code,
                latencyMs = elapsed,
                discoveredModels = emptyList(),
                message = "HTTP ${resp.code}: $safeErr"
              )
            }
          }
          lastResult = attemptResult
          if (attemptResult.success || !isTransientOverload(attemptResult.httpStatus, attemptResult.message)) {
            return@withContext attemptResult
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val safeErr = EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Network request failed", listOf(secret))
          lastResult = ProviderTestResult(false, 0, System.currentTimeMillis() - started, emptyList(), safeErr)
          if (e !is IOException) {
            return@withContext lastResult!!
          }
        }
      }
      lastResult ?: ProviderTestResult(false, 0, System.currentTimeMillis() - started, emptyList(), "Connection failed")
    }
  }

  suspend fun sendChatCompletion(
    provider: ExternalAiProvider,
    modelId: String,
    systemPrompt: String,
    messages: List<Pair<String, String>>, // (role: "user"|"assistant", content)
    maxTokens: Int = 1500
  ): ChatCompletionResult {
    if (!provider.enabled) {
      return ChatCompletionResult(false, "", 0, 0L, error = "Provider '${provider.name}' is disabled.")
    }

    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) {
      val started = System.currentTimeMillis()
      return try {
        val compiledConversation = messages.joinToString("\n\n") { (role, text) ->
          "${role.uppercase()}: $text"
        }
        val reply = geminiAi.runDeveloperPrompt(systemPrompt = systemPrompt, userPrompt = compiledConversation)
        ChatCompletionResult(
          success = true,
          text = reply,
          httpStatus = 200,
          latencyMs = System.currentTimeMillis() - started,
          tokenUsage = "Firebase AI Logic (${GeminiAiService.MODEL_NAME})",
          resolvedModelId = GeminiAiService.MODEL_NAME
        )
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        ChatCompletionResult(
          success = false,
          text = "",
          httpStatus = 0,
          latencyMs = System.currentTimeMillis() - started,
          error = e.localizedMessage ?: "Gemini request failed."
        )
      }
    }

    val chosenModel = modelId.ifBlank { provider.activeModel }.ifBlank {
      provider.discoveredModels.firstOrNull().orEmpty()
    }
    if (chosenModel.isBlank()) {
      return ChatCompletionResult(false, "", 0, 0L, error = "No model selected for '${provider.name}'. Discover or register a model first.")
    }

    val allowLocal = provider.protocol == LlmProtocol.LOCAL_LLM
    val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(
      rawUrl = provider.baseUrl,
      allowLocalHttp = allowLocal,
      requireApiPath = provider.protocol == LlmProtocol.CUSTOM_HTTP
    )
    if (!urlCheck.isValid) {
      return ChatCompletionResult(false, "", 0, 0L, error = urlCheck.error)
    }

    val secret = if (provider.authMethod == AuthMethod.NONE) "" else keyVault.getKey(provider.vaultKeyId).orEmpty()
    if (provider.authMethod != AuthMethod.NONE && secret.isBlank()) {
      return ChatCompletionResult(false, "", 0, 0L, error = "API key for '${provider.name}' is not configured.")
    }

    if (!EndpointSecurityValidator.checkRateLimit("chat_${provider.id}", maxCallsPerMinute = 90)) {
      return ChatCompletionResult(false, "", 429, 0L, error = "Rate limit exceeded for '${provider.name}'.")
    }

    // Build candidate models list: primary chosenModel first, followed by backup discovered models
    // on the same provider so if one model (e.g. claude-haiku-5.5 on FreeModel) returns HTTP 503 Busy,
    // we retry it and then seamlessly rotate to another discovered live model on the same provider.
    val backupModels = selectBackupModels(chosenModel, provider.discoveredModels)
    val candidateModels = listOf(chosenModel) + backupModels

    return withContext(Dispatchers.IO) {
      var lastResult: ChatCompletionResult? = null

      for ((modelIndex, candidateModel) in candidateModels.withIndex()) {
        val maxAttemptsForThisModel = if (modelIndex == 0) (1 + maxRetriesPerModel) else 1

        for (attempt in 0 until maxAttemptsForThisModel) {
          if (attempt > 0 || modelIndex > 0) {
            val waitMs = if (attempt > 0) retryBaseDelayMs * attempt else (retryBaseDelayMs / 2).coerceAtLeast(50L)
            delay(waitMs)
          }

          val singleResult = executeSingleChatCall(
            provider = provider,
            normalizedBaseUrl = urlCheck.normalizedUrl,
            secret = secret,
            candidateModel = candidateModel,
            systemPrompt = systemPrompt,
            messages = messages,
            maxTokens = maxTokens
          )
          lastResult = singleResult

          if (singleResult.success) {
            val usageNote = if (candidateModel != chosenModel) {
              val base = singleResult.tokenUsage.ifBlank { candidateModel }
              "$base • Auto-failover to $candidateModel ($chosenModel was busy)"
            } else {
              singleResult.tokenUsage
            }
            return@withContext singleResult.copy(
              tokenUsage = usageNote,
              resolvedModelId = candidateModel
            )
          }

          // Only retry or rotate model when the failure is a transient overload/503/429/timeout
          // or model-specific unavailability (404/503/502/429)
          val canRetrySameModel = isTransientOverload(singleResult.httpStatus, singleResult.error)
          if (!canRetrySameModel) {
            break
          }
        }

        // Decide whether we should try the next backup model on the same provider
        val last = lastResult
        val shouldTryBackupModel = last != null && (
          isTransientOverload(last.httpStatus, last.error) ||
            last.httpStatus in setOf(400, 404, 422)
          )
        if (!shouldTryBackupModel) {
          break
        }
      }

      lastResult ?: ChatCompletionResult(false, "", 0, 0L, error = "Request failed")
    }
  }

  private fun selectBackupModels(primaryModel: String, discoveredModels: List<String>): List<String> {
    if (discoveredModels.size <= 1) return emptyList()
    val nonChatKeywords = listOf("embed", "whisper", "tts", "moderation", "dall-e", "audio", "rerank")
    return discoveredModels
      .asSequence()
      .map { it.trim() }
      .filter { it.isNotBlank() && !it.equals(primaryModel, ignoreCase = true) }
      .filter { candidate -> nonChatKeywords.none { kw -> candidate.lowercase().contains(kw) } }
      .sortedBy { candidate ->
        val lower = candidate.lowercase()
        when {
          lower.contains("sonnet") || lower.contains("gpt-4o") || lower.contains("gemini") -> 0
          lower.contains("qwen") || lower.contains("llama") || lower.contains("deepseek") -> 1
          lower.contains("haiku") || lower.contains("mini") || lower.contains("flash") -> 2
          else -> 3
        }
      }
      .take(3)
      .toList()
  }

  private fun executeSingleChatCall(
    provider: ExternalAiProvider,
    normalizedBaseUrl: String,
    secret: String,
    candidateModel: String,
    systemPrompt: String,
    messages: List<Pair<String, String>>,
    maxTokens: Int
  ): ChatCompletionResult {
    val started = System.currentTimeMillis()
    return try {
      val (endpoint, payloadJson) = buildChatRequestPayload(
        baseUrl = normalizedBaseUrl,
        protocol = provider.protocol,
        modelId = candidateModel,
        systemPrompt = systemPrompt,
        messages = messages,
        maxTokens = maxTokens
      )

      val reqBuilder = Request.Builder()
        .url(endpoint)
        .post(payloadJson.toString().toRequestBody(JSON_MEDIA_TYPE))
      applyAuthHeaders(reqBuilder, provider, secret)
      if (provider.protocol == LlmProtocol.ANTHROPIC) {
        reqBuilder.addHeader("anthropic-version", ANTHROPIC_VERSION)
      }

      httpClient.newCall(reqBuilder.build()).execute().use { resp ->
        val elapsed = System.currentTimeMillis() - started
        val body = resp.body?.string().orEmpty()
        if (resp.isSuccessful) {
          val (text, usage) = parseChatResponse(body, provider.protocol)
          if (text.isBlank()) {
            ChatCompletionResult(
              success = false,
              text = "",
              httpStatus = resp.code,
              latencyMs = elapsed,
              error = "Provider returned an empty response body.",
              resolvedModelId = candidateModel
            )
          } else {
            ChatCompletionResult(
              success = true,
              text = text,
              httpStatus = resp.code,
              latencyMs = elapsed,
              tokenUsage = usage,
              resolvedModelId = candidateModel
            )
          }
        } else {
          val safeErr = EndpointSecurityValidator.redactSecrets(extractHttpErrorMessage(body, resp.code), listOf(secret))
          ChatCompletionResult(
            success = false,
            text = "",
            httpStatus = resp.code,
            latencyMs = elapsed,
            error = "HTTP ${resp.code}: $safeErr",
            resolvedModelId = candidateModel
          )
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      val safeErr = EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "Network request failed", listOf(secret))
      ChatCompletionResult(
        success = false,
        text = "",
        httpStatus = if (e is IOException) 503 else 0,
        latencyMs = System.currentTimeMillis() - started,
        error = safeErr,
        resolvedModelId = candidateModel
      )
    }
  }

  fun resolveModelsEndpoint(baseUrl: String, protocol: LlmProtocol): String {
    val clean = baseUrl.trimEnd('/')
    return when (protocol) {
      LlmProtocol.ANTHROPIC -> if (clean.endsWith("/v1")) "$clean/models" else "$clean/v1/models"
      LlmProtocol.OPENROUTER -> if (clean.endsWith("/v1")) "$clean/models" else "$clean/v1/models"
      LlmProtocol.OPENAI_COMPATIBLE, LlmProtocol.GROQ ->
        if (clean.endsWith("/v1")) "$clean/models" else "$clean/v1/models"
      LlmProtocol.LOCAL_LLM ->
        if (clean.endsWith("/v1")) "$clean/models" else "$clean/v1/models"
      LlmProtocol.CUSTOM_HTTP -> clean
      LlmProtocol.FIREBASE_GEMINI -> "firebase://ai-logic"
    }
  }

  fun buildChatRequestPayload(
    baseUrl: String,
    protocol: LlmProtocol,
    modelId: String,
    systemPrompt: String,
    messages: List<Pair<String, String>>,
    maxTokens: Int
  ): Pair<String, JSONObject> {
    val clean = baseUrl.trimEnd('/')
    return when (protocol) {
      LlmProtocol.ANTHROPIC -> {
        val endpoint = if (clean.endsWith("/v1")) "$clean/messages" else "$clean/v1/messages"
        val msgArray = JSONArray()
        messages.forEach { (role, content) ->
          val normalizedRole = if (role.equals("assistant", ignoreCase = true)) "assistant" else "user"
          msgArray.put(JSONObject().put("role", normalizedRole).put("content", content))
        }
        val body = JSONObject()
          .put("model", modelId)
          .put("max_tokens", maxTokens.coerceIn(128, 8192))
          .put("messages", msgArray)
        if (systemPrompt.isNotBlank()) {
          body.put("system", systemPrompt)
        }
        endpoint to body
      }
      LlmProtocol.CUSTOM_HTTP -> {
        val msgArray = JSONArray()
        if (systemPrompt.isNotBlank()) {
          msgArray.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        messages.forEach { (role, content) ->
          msgArray.put(JSONObject().put("role", role).put("content", content))
        }
        val body = JSONObject()
          .put("model", modelId)
          .put("messages", msgArray)
          .put("max_tokens", maxTokens)
        clean to body
      }
      else -> {
        val endpoint = if (clean.endsWith("/v1")) "$clean/chat/completions" else "$clean/v1/chat/completions"
        val msgArray = JSONArray()
        if (systemPrompt.isNotBlank()) {
          msgArray.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        messages.forEach { (role, content) ->
          val normalizedRole = when (role.lowercase()) {
            "assistant" -> "assistant"
            "system" -> "system"
            else -> "user"
          }
          msgArray.put(JSONObject().put("role", normalizedRole).put("content", content))
        }
        val body = JSONObject()
          .put("model", modelId)
          .put("messages", msgArray)
          .put("max_tokens", maxTokens.coerceIn(128, 8192))
          .put("temperature", 0.4)
        endpoint to body
      }
    }
  }

  suspend fun runRealChatHealthCheck(
    provider: ExternalAiProvider,
    modelId: String
  ): ChatCompletionResult {
    return sendChatCompletion(
      provider = provider,
      modelId = modelId,
      systemPrompt = "You are verifying API connectivity. Reply briefly.",
      messages = listOf("user" to "Reply with OK."),
      maxTokens = 32
    )
  }

  fun parseModelIdsFromResponse(body: String, protocol: LlmProtocol): List<String> {
    if (body.isBlank()) return emptyList()
    return try {
      val trimmed = body.trim()
      val out = mutableListOf<String>()
      val dataArr = if (trimmed.startsWith("[")) {
        JSONArray(trimmed)
      } else {
        val root = JSONObject(trimmed)
        root.optJSONArray("data") ?: root.optJSONArray("models")
      }
      if (dataArr != null) {
        for (i in 0 until dataArr.length().coerceAtMost(250)) {
          val obj = dataArr.optJSONObject(i)
          val id = if (obj != null) {
            obj.optString("id").takeIf { it.isNotBlank() }
              ?: obj.optString("name").takeIf { it.isNotBlank() }
          } else {
            dataArr.optString(i).takeIf { it.isNotBlank() }
          }
          if (id != null) out.add(id)
        }
      }
      out.distinct()
    } catch (_: Exception) {
      emptyList()
    }
  }

  fun parseChatResponse(body: String, protocol: LlmProtocol): Pair<String, String> {
    val root = JSONObject(body)
    return when (protocol) {
      LlmProtocol.ANTHROPIC -> {
        val contentArr = root.optJSONArray("content")
        val sb = StringBuilder()
        if (contentArr != null) {
          for (i in 0 until contentArr.length()) {
            val block = contentArr.optJSONObject(i)
            if (block?.optString("type") == "text") {
              sb.append(block.optString("text"))
            }
          }
        }
        val usage = root.optJSONObject("usage")
        val usageStr = if (usage != null) {
          "in: ${usage.optInt("input_tokens")} • out: ${usage.optInt("output_tokens")} tok"
        } else ""
        sb.toString().trim() to usageStr
      }
      else -> {
        val choices = root.optJSONArray("choices")
        val first = choices?.optJSONObject(0)
        val text = first?.optJSONObject("message")?.optString("content")
          ?: first?.optString("text")
          ?: root.optString("output_text")
          ?: root.optString("response")
          ?: ""
        val usage = root.optJSONObject("usage")
        val usageStr = if (usage != null) {
          val total = usage.optInt("total_tokens", 0)
          if (total > 0) "$total tokens" else "in: ${usage.optInt("prompt_tokens")} • out: ${usage.optInt("completion_tokens")}"
        } else ""
        text.trim() to usageStr
      }
    }
  }

  private fun applyAuthHeaders(builder: Request.Builder, provider: ExternalAiProvider, secret: String) {
    if (provider.protocol == LlmProtocol.OPENROUTER) {
      builder.addHeader("HTTP-Referer", "https://motionlab.ai")
      builder.addHeader("X-Title", "MOTIONLAB AI Studio")
    }
    if (secret.isBlank() || provider.authMethod == AuthMethod.NONE) return
    val headerName = when (provider.authMethod) {
      AuthMethod.CUSTOM_HEADER -> provider.customHeaderName.ifBlank { "X-API-Key" }
      else -> provider.authMethod.defaultHeader
    }
    if (headerName.isNotBlank()) {
      builder.addHeader(headerName, "${provider.authMethod.prefix}$secret")
    }
  }

  private fun extractHttpErrorMessage(body: String, code: Int): String {
    return try {
      val obj = JSONObject(body)
      obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
        ?: obj.optString("message").takeIf { it.isNotBlank() }
        ?: obj.optString("detail").takeIf { it.isNotBlank() }
        ?: "Request rejected with HTTP $code"
    } catch (_: Exception) {
      body.take(180).ifBlank { "Request failed with HTTP $code" }
    }
  }
}
