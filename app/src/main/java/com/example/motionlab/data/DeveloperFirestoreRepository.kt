package com.example.motionlab.data

import android.content.Context
import com.example.R
import com.example.motionlab.firebase.OperationType
import com.example.motionlab.firebase.handleFirestoreError
import com.example.motionlab.model.*
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

/**
 * Firestore persistence for non-secret Developer Mode configuration & history
 * under `/users/{uid}/devItems/{itemId}`.
 *
 * SECURITY BOUNDARY:
 * - Raw API keys and MCP tokens are NEVER serialized here. Only non-secret `vaultKeyId`
 *   references are persisted, while actual secrets remain hardware-encrypted on-device
 *   in SecureKeyVault.
 */
class DeveloperFirestoreRepository private constructor(
  private val dbProvider: () -> FirebaseFirestore
) {

  constructor(db: FirebaseFirestore) : this({ db })

  constructor(context: Context) : this({
    val appCtx = context.applicationContext
    val dbIdRes = appCtx.resources.getIdentifier("firestore_database_id", "string", appCtx.packageName)
    val dbId = if (dbIdRes != 0) appCtx.getString(dbIdRes).ifBlank { "(default)" } else "(default)"
    FirebaseFirestore.getInstance(dbId)
  })

  private val db: FirebaseFirestore by lazy { dbProvider() }

  private val auth
    get() = runCatching { Firebase.auth }.getOrNull()

  fun isAuthenticated(): Boolean = auth?.currentUser != null

  data class DevWorkspaceSnapshot(
    val aiProviders: List<ExternalAiProvider> = emptyList(),
    val voiceProviders: List<VoiceProviderConfig> = emptyList(),
    val externalAgents: List<ExternalConnectedAgent> = emptyList(),
    val internalAgents: List<InternalAgentConfig> = emptyList(),
    val mcpServers: List<McpServerConfig> = emptyList(),
    val chatMessages: List<AgentChatMessage> = emptyList(),
    val voiceGenerations: List<GeneratedVoiceAsset> = emptyList()
  )

  private fun sanitizeId(raw: String): String {
    val clean = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(120)
    return clean.ifBlank { "dev_${System.currentTimeMillis()}" }
  }

  fun observeWorkspace(): Flow<DevWorkspaceSnapshot> = flow {
    val uid = auth?.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in to sync Developer Mode workspace.")
    val path = "users/$uid/devItems"
    emitAll(
      db.collection("users").document(uid).collection("devItems")
        .orderBy("updatedAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snap -> parseSnapshot(snap.documents) }
        .catch { error ->
          val fsErr = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (fsErr == null && error is CancellationException) throw error
          val toLog = fsErr ?: (error as? Exception)
          if (toLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(toLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun saveDevItem(itemId: String, itemType: String, title: String, payloadJson: String): Result<Unit> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val safeId = sanitizeId(itemId)
    val path = "users/$uid/devItems/$safeId"
    return try {
      val docRef = db.collection("users").document(uid).collection("devItems").document(safeId)
      val exists = docRef.get().await().exists()
      val map = mutableMapOf<String, Any>(
        "userId" to uid,
        "itemType" to itemType,
        "title" to title.ifBlank { itemType }.take(140),
        "payloadJson" to payloadJson.take(45000),
        "updatedAt" to FieldValue.serverTimestamp()
      )
      if (exists) {
        docRef.update(map).await()
      } else {
        map["createdAt"] = FieldValue.serverTimestamp()
        docRef.set(map).await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  suspend fun deleteDevItem(itemId: String): Result<Unit> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val safeId = sanitizeId(itemId)
    val path = "users/$uid/devItems/$safeId"
    return try {
      db.collection("users").document(uid).collection("devItems").document(safeId).delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, path)
      Result.failure(e)
    }
  }

  // Typed save helpers
  suspend fun saveAiProvider(p: ExternalAiProvider): Result<Unit> =
    saveDevItem(p.id, "AI_PROVIDER", p.name, serializeAiProvider(p))

  suspend fun saveVoiceProvider(v: VoiceProviderConfig): Result<Unit> =
    saveDevItem(v.id, "VOICE_PROVIDER", v.name, serializeVoiceProvider(v))

  suspend fun saveExternalAgent(a: ExternalConnectedAgent): Result<Unit> =
    saveDevItem(a.id, "EXTERNAL_AGENT", a.name, serializeExternalAgent(a))

  suspend fun saveInternalAgent(a: InternalAgentConfig): Result<Unit> =
    saveDevItem(a.id, "INTERNAL_AGENT", a.name, serializeInternalAgent(a))

  suspend fun saveMcpServer(m: McpServerConfig): Result<Unit> =
    saveDevItem(m.id, "MCP_SERVER", m.name, serializeMcpServer(m))

  suspend fun saveChatMessage(msg: AgentChatMessage): Result<Unit> =
    saveDevItem(msg.id, "CHAT_MESSAGE", "${msg.role}:${msg.threadId}", serializeChatMessage(msg))

  suspend fun saveVoiceGeneration(asset: GeneratedVoiceAsset): Result<Unit> =
    saveDevItem(asset.id, "VOICE_GENERATION", "${asset.providerName} - ${asset.voiceName}", serializeVoiceGeneration(asset))

  // ------------------------------------------------------------------
  // JSON Serializers / Parsers (Zero secret fields)
  // ------------------------------------------------------------------
  private fun parseSnapshot(docs: List<DocumentSnapshot>): DevWorkspaceSnapshot {
    val aiProviders = mutableListOf<ExternalAiProvider>()
    val voiceProviders = mutableListOf<VoiceProviderConfig>()
    val extAgents = mutableListOf<ExternalConnectedAgent>()
    val intAgents = mutableListOf<InternalAgentConfig>()
    val mcpServers = mutableListOf<McpServerConfig>()
    val messages = mutableListOf<AgentChatMessage>()
    val voiceGens = mutableListOf<GeneratedVoiceAsset>()

    docs.forEach { doc ->
      val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return@forEach
      val type = data["itemType"] as? String ?: return@forEach
      val rawJson = data["payloadJson"] as? String ?: return@forEach
      val updatedMs = (data["updatedAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
      try {
        val j = JSONObject(rawJson)
        when (type) {
          "AI_PROVIDER" -> aiProviders.add(parseAiProvider(doc.id, j, updatedMs))
          "VOICE_PROVIDER" -> voiceProviders.add(parseVoiceProvider(doc.id, j, updatedMs))
          "EXTERNAL_AGENT" -> extAgents.add(parseExternalAgent(doc.id, j))
          "INTERNAL_AGENT" -> intAgents.add(parseInternalAgent(doc.id, j, updatedMs))
          "MCP_SERVER" -> mcpServers.add(parseMcpServer(doc.id, j, updatedMs))
          "CHAT_MESSAGE" -> messages.add(parseChatMessage(doc.id, j))
          "VOICE_GENERATION" -> voiceGens.add(parseVoiceGeneration(doc.id, j))
        }
      } catch (_: Exception) {}
    }

    return DevWorkspaceSnapshot(
      aiProviders = aiProviders,
      voiceProviders = voiceProviders,
      externalAgents = extAgents,
      internalAgents = intAgents,
      mcpServers = mcpServers,
      chatMessages = messages.sortedBy { it.timestamp },
      voiceGenerations = voiceGens.sortedByDescending { it.createdAt }
    )
  }

  private fun serializeAiProvider(p: ExternalAiProvider): String = JSONObject().apply {
    put("name", p.name)
    put("protocol", p.protocol.name)
    put("baseUrl", p.baseUrl)
    put("authMethod", p.authMethod.name)
    put("customHeaderName", p.customHeaderName)
    put("vaultKeyId", p.vaultKeyId)
    put("enabled", p.enabled)
    put("isBuiltIn", p.isBuiltIn)
    put("isBillable", p.isBillable)
    put("discoveredModels", JSONArray(p.discoveredModels.take(60)))
    put("manualModels", JSONArray(p.manualModels.take(40)))
    put("selectedModel", p.selectedModel)
    put("supportsFileAttachments", p.supportsFileAttachments)
    put("connectionStatus", p.connectionStatus.name)
    put("lastLatencyMs", p.lastLatencyMs)
    put("lastError", p.lastError.take(240))
    put("usageInfo", p.usageInfo.take(200))
  }.toString()

  private fun parseAiProvider(id: String, j: JSONObject, updatedMs: Long): ExternalAiProvider {
    return ExternalAiProvider(
      id = id,
      name = j.optString("name", "Provider"),
      protocol = enumValues<LlmProtocol>().firstOrNull { it.name == j.optString("protocol") } ?: LlmProtocol.OPENAI_COMPATIBLE,
      baseUrl = j.optString("baseUrl"),
      authMethod = enumValues<AuthMethod>().firstOrNull { it.name == j.optString("authMethod") } ?: AuthMethod.BEARER_TOKEN,
      customHeaderName = j.optString("customHeaderName"),
      vaultKeyId = j.optString("vaultKeyId"),
      enabled = j.optBoolean("enabled", true),
      isBuiltIn = j.optBoolean("isBuiltIn", false),
      isBillable = j.optBoolean("isBillable", true),
      discoveredModels = j.optJSONArray("discoveredModels").toStringList(),
      manualModels = j.optJSONArray("manualModels").toStringList(),
      selectedModel = j.optString("selectedModel"),
      supportsFileAttachments = j.optBoolean("supportsFileAttachments", true),
      connectionStatus = enumValues<ConnectionStatus>().firstOrNull { it.name == j.optString("connectionStatus") } ?: ConnectionStatus.UNTESTED,
      lastLatencyMs = j.optLong("lastLatencyMs", 0L),
      lastError = j.optString("lastError"),
      usageInfo = j.optString("usageInfo"),
      updatedAt = updatedMs
    )
  }

  private fun serializeVoiceProvider(v: VoiceProviderConfig): String = JSONObject().apply {
    put("name", v.name)
    put("type", v.type.name)
    put("baseUrl", v.baseUrl)
    put("endpointPath", v.endpointPath)
    put("authMethod", v.authMethod.name)
    put("customHeaderName", v.customHeaderName)
    put("secondaryUserId", v.secondaryUserId)
    put("vaultKeyId", v.vaultKeyId)
    put("enabled", v.enabled)
    put("selectedModel", v.selectedModel)
    put("selectedVoiceId", v.selectedVoiceId)
    val voicesArr = JSONArray()
    v.discoveredVoices.take(60).forEach { entry ->
      voicesArr.put(
        JSONObject()
          .put("voiceId", entry.voiceId)
          .put("name", entry.name)
          .put("language", entry.language)
          .put("category", entry.category)
          .put("previewUrl", entry.previewUrl)
      )
    }
    put("discoveredVoices", voicesArr)
    put("customRequestTemplate", v.customRequestTemplate)
    put("customResponseMode", v.customResponseMode)
    put("customBase64Field", v.customBase64Field)
    put("outputFormat", v.outputFormat)
    put("connectionStatus", v.connectionStatus.name)
    put("quotaSummary", v.quotaSummary.take(240))
    put("canUseVoiceCloning", v.canUseVoiceCloning)
    put("lastError", v.lastError.take(240))
  }.toString()

  private fun parseVoiceProvider(id: String, j: JSONObject, updatedMs: Long): VoiceProviderConfig {
    val voices = mutableListOf<VoiceCatalogEntry>()
    val arr = j.optJSONArray("discoveredVoices")
    if (arr != null) {
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        voices.add(
          VoiceCatalogEntry(
            voiceId = o.optString("voiceId"),
            name = o.optString("name"),
            language = o.optString("language", "Multi"),
            category = o.optString("category"),
            previewUrl = o.optString("previewUrl")
          )
        )
      }
    }
    return VoiceProviderConfig(
      id = id,
      name = j.optString("name", "Voice Provider"),
      type = enumValues<VoiceProviderType>().firstOrNull { it.name == j.optString("type") } ?: VoiceProviderType.CUSTOM,
      baseUrl = j.optString("baseUrl"),
      endpointPath = j.optString("endpointPath"),
      authMethod = enumValues<AuthMethod>().firstOrNull { it.name == j.optString("authMethod") } ?: AuthMethod.BEARER_TOKEN,
      customHeaderName = j.optString("customHeaderName"),
      secondaryUserId = j.optString("secondaryUserId"),
      vaultKeyId = j.optString("vaultKeyId"),
      enabled = j.optBoolean("enabled", true),
      selectedModel = j.optString("selectedModel"),
      selectedVoiceId = j.optString("selectedVoiceId"),
      discoveredVoices = voices,
      customRequestTemplate = j.optString("customRequestTemplate", """{"text":"{{text}}","voice_id":"{{voice}}","model_id":"{{model}}"}"""),
      customResponseMode = j.optString("customResponseMode", "BINARY_AUDIO"),
      customBase64Field = j.optString("customBase64Field", "audioContent"),
      outputFormat = j.optString("outputFormat", "mp3"),
      connectionStatus = enumValues<ConnectionStatus>().firstOrNull { it.name == j.optString("connectionStatus") } ?: ConnectionStatus.NOT_CONFIGURED,
      quotaSummary = j.optString("quotaSummary"),
      canUseVoiceCloning = j.optBoolean("canUseVoiceCloning", false),
      lastError = j.optString("lastError"),
      updatedAt = updatedMs
    )
  }

  private fun serializeExternalAgent(a: ExternalConnectedAgent): String = JSONObject().apply {
    put("name", a.name)
    put("subtitle", a.subtitle)
    put("providerId", a.providerId)
    put("modelId", a.modelId)
    put("systemPrompt", a.systemPrompt.take(2000))
    put("enabled", a.enabled)
    put("supportsCodeAttachments", a.supportsCodeAttachments)
    put("defaultTask", a.defaultTask)
    put("createdAt", a.createdAt)
  }.toString()

  private fun parseExternalAgent(id: String, j: JSONObject): ExternalConnectedAgent = ExternalConnectedAgent(
    id = id,
    name = j.optString("name", "External Agent"),
    subtitle = j.optString("subtitle"),
    providerId = j.optString("providerId"),
    modelId = j.optString("modelId"),
    systemPrompt = j.optString("systemPrompt"),
    enabled = j.optBoolean("enabled", true),
    supportsCodeAttachments = j.optBoolean("supportsCodeAttachments", true),
    defaultTask = j.optString("defaultTask", "Script & Storyboard"),
    createdAt = j.optLong("createdAt", System.currentTimeMillis())
  )

  private fun serializeInternalAgent(a: InternalAgentConfig): String = JSONObject().apply {
    put("name", a.name)
    put("role", a.role.name)
    put("description", a.description)
    put("providerId", a.providerId)
    put("modelId", a.modelId)
    put("systemInstructions", a.systemInstructions.take(2500))
    put("permissions", JSONArray(a.permissions.map { it.name }))
    put("allowedProjectIds", JSONArray(a.allowedProjectIds.toList()))
    put("enabled", a.enabled)
    put("executionCount", a.executionCount)
    put("lastRunSummary", a.lastRunSummary.take(240))
  }.toString()

  private fun parseInternalAgent(id: String, j: JSONObject, updatedMs: Long): InternalAgentConfig {
    val perms = j.optJSONArray("permissions").toStringList().mapNotNull { code ->
      enumValues<ToolPermission>().firstOrNull { it.name == code }
    }.toSet()
    return InternalAgentConfig(
      id = id,
      name = j.optString("name", "Internal Agent"),
      role = enumValues<InternalAgentRole>().firstOrNull { it.name == j.optString("role") } ?: InternalAgentRole.PRODUCTION,
      description = j.optString("description"),
      providerId = j.optString("providerId"),
      modelId = j.optString("modelId"),
      systemInstructions = j.optString("systemInstructions"),
      permissions = perms,
      allowedProjectIds = j.optJSONArray("allowedProjectIds").toStringList().toSet(),
      enabled = j.optBoolean("enabled", true),
      executionCount = j.optInt("executionCount", 0),
      lastRunSummary = j.optString("lastRunSummary", "Not executed yet"),
      updatedAt = updatedMs
    )
  }

  private fun serializeMcpServer(m: McpServerConfig): String = JSONObject().apply {
    put("name", m.name)
    put("serverUrl", m.serverUrl)
    put("transport", m.transport)
    put("authMethod", m.authMethod.name)
    put("customHeaderName", m.customHeaderName)
    put("vaultKeyId", m.vaultKeyId)
    put("enabled", m.enabled)
    put("allowLocalHttp", m.allowLocalHttp)
    put("connectionStatus", m.connectionStatus.name)
    put("serverVersion", m.serverVersion)
    val toolsArr = JSONArray()
    m.discoveredTools.take(60).forEach { t ->
      toolsArr.put(JSONObject().put("name", t.name).put("description", t.description))
    }
    put("discoveredTools", toolsArr)
    put("grantedPermissions", JSONArray(m.grantedPermissions.map { it.name }))
    put("lastError", m.lastError.take(240))
  }.toString()

  private fun parseMcpServer(id: String, j: JSONObject, updatedMs: Long): McpServerConfig {
    val tools = mutableListOf<McpToolInfo>()
    val arr = j.optJSONArray("discoveredTools")
    if (arr != null) {
      for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        tools.add(McpToolInfo(o.optString("name"), o.optString("description")))
      }
    }
    val perms = j.optJSONArray("grantedPermissions").toStringList().mapNotNull { code ->
      enumValues<ToolPermission>().firstOrNull { it.name == code }
    }.toSet()
    return McpServerConfig(
      id = id,
      name = j.optString("name", "MCP Server"),
      serverUrl = j.optString("serverUrl"),
      transport = j.optString("transport", "HTTP_JSON_RPC"),
      authMethod = enumValues<AuthMethod>().firstOrNull { it.name == j.optString("authMethod") } ?: AuthMethod.BEARER_TOKEN,
      customHeaderName = j.optString("customHeaderName"),
      vaultKeyId = j.optString("vaultKeyId"),
      enabled = j.optBoolean("enabled", true),
      allowLocalHttp = j.optBoolean("allowLocalHttp", false),
      connectionStatus = enumValues<ConnectionStatus>().firstOrNull { it.name == j.optString("connectionStatus") } ?: ConnectionStatus.UNTESTED,
      serverVersion = j.optString("serverVersion"),
      discoveredTools = tools,
      grantedPermissions = perms,
      lastError = j.optString("lastError"),
      updatedAt = updatedMs
    )
  }

  private fun serializeChatMessage(m: AgentChatMessage): String = JSONObject().apply {
    put("threadId", m.threadId)
    put("role", m.role)
    put("content", m.content.take(16000))
    put("attachmentName", m.attachmentName)
    put("attachmentContent", m.attachmentContent.take(12000))
    put("providerName", m.providerName)
    put("modelId", m.modelId)
    put("latencyMs", m.latencyMs)
    put("tokenUsage", m.tokenUsage)
    put("isError", m.isError)
    put("timestamp", m.timestamp)
  }.toString()

  private fun parseChatMessage(id: String, j: JSONObject): AgentChatMessage = AgentChatMessage(
    id = id,
    threadId = j.optString("threadId"),
    role = j.optString("role", "user"),
    content = j.optString("content"),
    attachmentName = j.optString("attachmentName"),
    attachmentContent = j.optString("attachmentContent"),
    providerName = j.optString("providerName"),
    modelId = j.optString("modelId"),
    latencyMs = j.optLong("latencyMs", 0L),
    tokenUsage = j.optString("tokenUsage"),
    isError = j.optBoolean("isError", false),
    timestamp = j.optLong("timestamp", System.currentTimeMillis())
  )

  private fun serializeVoiceGeneration(v: GeneratedVoiceAsset): String = JSONObject().apply {
    put("providerId", v.providerId)
    put("providerName", v.providerName)
    put("providerType", v.providerType.name)
    put("voiceId", v.voiceId)
    put("voiceName", v.voiceName)
    put("modelId", v.modelId)
    put("text", v.text.take(4000))
    put("characterCount", v.characterCount)
    put("filePath", v.filePath)
    put("format", v.format)
    put("durationMs", v.durationMs)
    put("sizeBytes", v.sizeBytes)
    put("costEstimateNote", v.costEstimateNote)
    put("createdAt", v.createdAt)
  }.toString()

  private fun parseVoiceGeneration(id: String, j: JSONObject): GeneratedVoiceAsset = GeneratedVoiceAsset(
    id = id,
    providerId = j.optString("providerId"),
    providerName = j.optString("providerName"),
    providerType = enumValues<VoiceProviderType>().firstOrNull { it.name == j.optString("providerType") } ?: VoiceProviderType.CUSTOM,
    voiceId = j.optString("voiceId"),
    voiceName = j.optString("voiceName"),
    modelId = j.optString("modelId"),
    text = j.optString("text"),
    characterCount = j.optInt("characterCount", 0),
    filePath = j.optString("filePath"),
    format = j.optString("format", "MP3"),
    durationMs = j.optLong("durationMs", 0L),
    sizeBytes = j.optLong("sizeBytes", 0L),
    costEstimateNote = j.optString("costEstimateNote"),
    createdAt = j.optLong("createdAt", System.currentTimeMillis())
  )

  private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
  }
}
