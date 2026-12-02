package com.example.motionlab.service

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Validates outbound API URLs and enforces per-provider request rate limiting.
 *
 * Security checks:
 * - Only https:// allowed for cloud providers; http:// allowed ONLY when explicitly marked
 *   for local developer endpoints (e.g., Ollama / LM Studio / local MCP bridge).
 * - Blocks dangerous URI schemes (file://, javascript:, content:, data:) and cloud instance
 *   metadata IP ranges (169.254.169.254, 169.254.170.2, metadata.google.internal).
 * - Rejects bare website homepage URLs for custom API endpoints when no API path is configured.
 * - Redacts potential API key strings from error/diagnostic messages before display or logging.
 */
object EndpointSecurityValidator {

  private val blockedMetadataHosts = setOf(
    "169.254.169.254",
    "169.254.170.2",
    "metadata.google.internal",
    "metadata.goog",
    "0.0.0.0"
  )

  private val lastCallTimestamps = ConcurrentHashMap<String, MutableList<Long>>()

  data class UrlValidationResult(
    val isValid: Boolean,
    val normalizedUrl: String = "",
    val error: String? = null
  )

  fun validateApiBaseUrl(
    rawUrl: String,
    allowLocalHttp: Boolean = false,
    requireApiPath: Boolean = false
  ): UrlValidationResult {
    val trimmed = rawUrl.trim().trimEnd('/')
    if (trimmed.isBlank()) {
      return UrlValidationResult(false, error = "API endpoint URL cannot be empty.")
    }
    if (trimmed.length > 512) {
      return UrlValidationResult(false, error = "API URL exceeds maximum length (512 characters).")
    }

    val uri = try {
      URI(trimmed)
    } catch (_: Exception) {
      return UrlValidationResult(false, error = "Invalid URL syntax. Use a full URL such as https://api.example.com/v1")
    }

    val scheme = uri.scheme?.lowercase()
    if (scheme != "https" && !(allowLocalHttp && scheme == "http")) {
      return UrlValidationResult(
        false,
        error = if (allowLocalHttp) {
          "Only https:// or http:// endpoints are supported."
        } else {
          "Cloud API endpoints must use HTTPS (https://)."
        }
      )
    }

    val host = uri.host?.lowercase()
    if (host.isNullOrBlank()) {
      return UrlValidationResult(false, error = "Endpoint URL is missing a valid hostname.")
    }

    if (host in blockedMetadataHosts || host.startsWith("169.254.")) {
      return UrlValidationResult(false, error = "Blocked cloud metadata / link-local address.")
    }

    if (!allowLocalHttp && isPrivateOrLoopbackHost(host)) {
      return UrlValidationResult(
        false,
        error = "Local/private IP endpoints require selecting Local LLM or enabling Local HTTP dev mode."
      )
    }

    if (requireApiPath) {
      val path = uri.path?.trim('/').orEmpty()
      if (path.isBlank()) {
        return UrlValidationResult(
          false,
          error = "A website URL alone cannot be used as an API endpoint. Include the actual API route path (for example /v1 or /v1/chat/completions)."
        )
      }
    }

    return UrlValidationResult(true, normalizedUrl = trimmed)
  }

  private fun isPrivateOrLoopbackHost(host: String): Boolean {
    return host == "localhost" ||
      host == "::1" ||
      host.startsWith("127.") ||
      host.startsWith("10.") ||
      host.startsWith("192.168.") ||
      Regex("""^172\.(1[6-9]|2\d|3[0-1])\.""").containsMatchIn(host)
  }

  /**
   * Sliding-window rate limiter per provider to protect free-tier quotas and prevent runaway loops.
   */
  fun checkRateLimit(bucketId: String, maxCallsPerMinute: Int = 25): Boolean {
    val now = System.currentTimeMillis()
    val windowStart = now - 60_000L
    val list = lastCallTimestamps.computeIfAbsent(bucketId) { mutableListOf() }
    synchronized(list) {
      list.removeAll { it < windowStart }
      if (list.size >= maxCallsPerMinute) return false
      list.add(now)
      return true
    }
  }

  fun redactSecrets(message: String, secrets: List<String> = emptyList()): String {
    var safe = message
    secrets.filter { it.length >= 6 }.forEach { secret ->
      safe = safe.replace(secret, "[REDACTED]")
    }
    safe = safe.replace(Regex("""(sk-[A-Za-z0-9_-]{8,}|AIza[A-Za-z0-9_-]{12,}|gsk_[A-Za-z0-9_-]{8,}|fm_[A-Za-z0-9_-]{8,})"""), "[REDACTED_KEY]")
    return safe
  }
}
