package com.example.motionlab.service

import com.example.motionlab.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Real Model Context Protocol (MCP) JSON-RPC 2.0 over HTTP/Streamable-HTTP client.
 * - Sends real `initialize` and `tools/list` JSON-RPC 2.0 calls.
 * - Enforces granular ToolPermission checks before invoking any `tools/call`.
 * - Never fabricates discovered tools or claims success when a server is unreachable.
 */
class McpClient(
  private val keyVault: SecureKeyVault,
  private val httpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .build()
) {
  companion object {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }

  data class McpDiscoveryResult(
    val success: Boolean,
    val httpStatus: Int,
    val latencyMs: Long,
    val serverVersion: String,
    val tools: List<McpToolInfo>,
    val message: String
  )

  data class McpCallResult(
    val success: Boolean,
    val output: String,
    val httpStatus: Int,
    val latencyMs: Long,
    val error: String? = null
  )

  suspend fun testAndDiscoverTools(server: McpServerConfig): McpDiscoveryResult {
    if (!server.enabled) {
      return McpDiscoveryResult(false, 0, 0L, "", emptyList(), "MCP server is disabled.")
    }
    val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(
      rawUrl = server.serverUrl,
      allowLocalHttp = server.allowLocalHttp,
      requireApiPath = false
    )
    if (!urlCheck.isValid) {
      return McpDiscoveryResult(false, 0, 0L, "", emptyList(), urlCheck.error ?: "Invalid MCP URL")
    }
    val token = if (server.authMethod == AuthMethod.NONE) "" else keyVault.getKey(server.vaultKeyId).orEmpty()

    return withContext(Dispatchers.IO) {
      val started = System.currentTimeMillis()
      try {
        // 1. JSON-RPC initialize
        val initReq = JSONObject()
          .put("jsonrpc", "2.0")
          .put("id", 1)
          .put("method", "initialize")
          .put(
            "params",
            JSONObject()
              .put("protocolVersion", "2024-11-05")
              .put("capabilities", JSONObject())
              .put("clientInfo", JSONObject().put("name", "MOTIONLAB AI").put("version", "1.0.0"))
          )

        var serverVersion = ""
        val initCall = executeRpc(urlCheck.normalizedUrl, server, token, initReq)
        if (!initCall.first) {
          return@withContext McpDiscoveryResult(
            success = false,
            httpStatus = initCall.second,
            latencyMs = System.currentTimeMillis() - started,
            serverVersion = "",
            tools = emptyList(),
            message = initCall.third
          )
        }
        try {
          val initJson = JSONObject(initCall.third)
          val info = initJson.optJSONObject("result")?.optJSONObject("serverInfo")
          serverVersion = listOfNotNull(
            info?.optString("name")?.takeIf { it.isNotBlank() },
            info?.optString("version")?.takeIf { it.isNotBlank() }
          ).joinToString(" ")
        } catch (_: Exception) {}

        // 2. JSON-RPC tools/list
        val listReq = JSONObject()
          .put("jsonrpc", "2.0")
          .put("id", 2)
          .put("method", "tools/list")
          .put("params", JSONObject())

        val listCall = executeRpc(urlCheck.normalizedUrl, server, token, listReq)
        val elapsed = System.currentTimeMillis() - started
        if (!listCall.first) {
          return@withContext McpDiscoveryResult(
            success = true,
            httpStatus = initCall.second,
            latencyMs = elapsed,
            serverVersion = serverVersion.ifBlank { "MCP JSON-RPC" },
            tools = emptyList(),
            message = "Initialized MCP server, but tools/list returned: ${listCall.third}"
          )
        }

        val tools = parseToolsList(listCall.third)
        McpDiscoveryResult(
          success = true,
          httpStatus = listCall.second,
          latencyMs = elapsed,
          serverVersion = serverVersion.ifBlank { "MCP JSON-RPC" },
          tools = tools,
          message = "MCP connected • Discovered ${tools.size} tools"
        )
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        McpDiscoveryResult(
          false,
          0,
          System.currentTimeMillis() - started,
          "",
          emptyList(),
          EndpointSecurityValidator.redactSecrets(e.localizedMessage ?: "MCP connection failed", listOf(token))
        )
      }
    }
  }

  suspend fun callTool(
    server: McpServerConfig,
    toolName: String,
    argumentsJson: JSONObject,
    requiredPermission: ToolPermission
  ): McpCallResult {
    if (!server.enabled) {
      return McpCallResult(false, "", 0, 0L, error = "MCP server '${server.name}' is disabled.")
    }
    if (requiredPermission !in server.grantedPermissions) {
      return McpCallResult(
        false,
        "",
        403,
        0L,
        error = "Permission Denied: '${requiredPermission.label}' is not granted for MCP server '${server.name}'."
      )
    }
    if (server.discoveredTools.isNotEmpty() && server.discoveredTools.none { it.name == toolName }) {
      return McpCallResult(
        false,
        "",
        403,
        0L,
        error = "Tool Denied: '$toolName' is not in the approved discovered tools list for '${server.name}'."
      )
    }
    val urlCheck = EndpointSecurityValidator.validateApiBaseUrl(server.serverUrl, allowLocalHttp = server.allowLocalHttp)
    if (!urlCheck.isValid) {
      return McpCallResult(false, "", 0, 0L, error = urlCheck.error)
    }
    val token = if (server.authMethod == AuthMethod.NONE) "" else keyVault.getKey(server.vaultKeyId).orEmpty()

    return withContext(Dispatchers.IO) {
      val started = System.currentTimeMillis()
      val rpc = JSONObject()
        .put("jsonrpc", "2.0")
        .put("id", System.currentTimeMillis())
        .put("method", "tools/call")
        .put("params", JSONObject().put("name", toolName).put("arguments", argumentsJson))

      try {
        val (ok, code, body) = executeRpc(urlCheck.normalizedUrl, server, token, rpc)
        val elapsed = System.currentTimeMillis() - started
        if (ok) {
          McpCallResult(true, body.take(4000), code, elapsed)
        } else {
          McpCallResult(false, "", code, elapsed, error = body)
        }
      } catch (e: Exception) {
        val elapsed = System.currentTimeMillis() - started
        val safeErr = EndpointSecurityValidator.redactSecrets(e.message ?: "MCP call failed", listOf(token))
        McpCallResult(false, "", 0, elapsed, error = safeErr)
      }
    }
  }

  private fun executeRpc(
    url: String,
    server: McpServerConfig,
    token: String,
    payload: JSONObject
  ): Triple<Boolean, Int, String> {
    val reqBuilder = Request.Builder()
      .url(url)
      .addHeader("Accept", "application/json, text/event-stream")
      .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
    if (token.isNotBlank() && server.authMethod != AuthMethod.NONE) {
      val header = if (server.authMethod == AuthMethod.CUSTOM_HEADER) {
        server.customHeaderName.ifBlank { "Authorization" }
      } else {
        server.authMethod.defaultHeader
      }
      if (header.isNotBlank()) {
        reqBuilder.addHeader(header, "${server.authMethod.prefix}$token")
      }
    }
    return httpClient.newCall(reqBuilder.build()).execute().use { resp ->
      val raw = resp.body?.string().orEmpty()
      val safeBody = EndpointSecurityValidator.redactSecrets(raw, listOf(token))
      if (resp.isSuccessful) {
        Triple(true, resp.code, safeBody)
      } else {
        Triple(false, resp.code, "HTTP ${resp.code}: ${safeBody.take(240)}")
      }
    }
  }

  fun parseToolsList(rawBody: String): List<McpToolInfo> {
    return try {
      val cleaned = if (rawBody.contains("data:")) {
        rawBody.lineSequence().firstOrNull { it.trim().startsWith("data:") }?.substringAfter("data:")?.trim() ?: rawBody
      } else rawBody
      val json = JSONObject(cleaned)
      val arr = json.optJSONObject("result")?.optJSONArray("tools") ?: JSONArray()
      val list = mutableListOf<McpToolInfo>()
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val name = obj.optString("name")
        if (name.isNotBlank()) {
          list.add(McpToolInfo(name = name, description = obj.optString("description", "MCP Tool")))
        }
      }
      list
    } catch (_: Exception) {
      emptyList()
    }
  }
}
