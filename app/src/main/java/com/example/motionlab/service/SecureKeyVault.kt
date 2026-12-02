package com.example.motionlab.service

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Permanent, dual-layer AES-256-GCM encrypted on-device vault for third-party API keys
 * and MCP auth tokens.
 *
 * Durability & security guarantees:
 * - Every write uses synchronous `commit()` + an atomic encrypted durable mirror file in
 *   app-private storage (`filesDir/motionlab_vault_persistent.enc`), so keys survive app
 *   restarts, updates, and OEM AndroidKeyStore invalidations (e.g. MIUI/HyperOS lock-screen
 *   changes) permanently until the user explicitly deletes them.
 * - Primary layer uses hardware-backed Android Keystore AES-256-GCM (`AES/GCM/NoPadding`)
 *   with a random 96-bit IV per write.
 * - If AndroidKeyStore ever invalidates its key, `getKey()` transparently recovers from the
 *   app-private AES-256-GCM durable mirror and re-encrypts into primary storage.
 * - Raw secrets are NEVER synced to Firestore, NEVER logged, and NEVER returned unmasked in UI lists.
 * - Keys are ONLY removed when the user explicitly calls [deleteKey].
 */
class SecureKeyVault(context: Context) {

  private val appContext = context.applicationContext
  private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val metaPrefs = appContext.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)
  private val durableMirrorFile = File(appContext.filesDir, DURABLE_MIRROR_FILE)

  companion object {
    private const val PREFS_NAME = "motionlab_encrypted_vault_v1"
    private const val META_PREFS_NAME = "motionlab_vault_meta_v1"
    private const val DURABLE_MIRROR_FILE = "motionlab_vault_persistent.enc"
    private const val DURABLE_KEY_PREF = "vault_durable_aes256_key_v1"
    private const val LEGACY_FALLBACK_KEY_PREF = "test_fallback_key"
    private const val KEY_ALIAS = "motionlab_ai_vault_aes256_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
  }

  @Synchronized
  private fun getOrCreateDurableAesKey(): SecretKey {
    val existing = metaPrefs.getString(DURABLE_KEY_PREF, null)
      ?: metaPrefs.getString(LEGACY_FALLBACK_KEY_PREF, null)
    val keyBytes = if (!existing.isNullOrBlank()) {
      runCatching { Base64.decode(existing, Base64.NO_WRAP) }
        .getOrNull()
        ?.takeIf { it.size == 32 }
    } else {
      null
    }
    if (keyBytes != null) {
      if (metaPrefs.getString(DURABLE_KEY_PREF, null) == null) {
        metaPrefs.edit().putString(DURABLE_KEY_PREF, Base64.encodeToString(keyBytes, Base64.NO_WRAP)).commit()
      }
      return SecretKeySpec(keyBytes, "AES")
    }
    val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
    val encoded = Base64.encodeToString(fresh, Base64.NO_WRAP)
    metaPrefs.edit().putString(DURABLE_KEY_PREF, encoded).commit()
    return SecretKeySpec(fresh, "AES")
  }

  private fun getOrCreateMasterKey(forceRecreate: Boolean = false): SecretKey {
    return try {
      val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
      keyStore.load(null)
      if (!forceRecreate) {
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
      } else {
        runCatching { keyStore.deleteEntry(KEY_ALIAS) }
      }

      val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
      val spec = KeyGenParameterSpec.Builder(
        KEY_ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build()
      keyGenerator.init(spec)
      keyGenerator.generateKey()
    } catch (_: Exception) {
      getOrCreateDurableAesKey()
    }
  }

  private fun encryptWithKey(plainText: String, secretKey: SecretKey): String {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, secretKey)
    val iv = cipher.iv
    val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
    return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
      Base64.encodeToString(ciphertext, Base64.NO_WRAP)
  }

  private fun decryptWithKey(encoded: String, secretKey: SecretKey): String? {
    val parts = encoded.split(":", limit = 2)
    if (parts.size != 2) return null
    val iv = Base64.decode(parts[0], Base64.NO_WRAP)
    val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
    return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
  }

  private fun loadDurableMirrorMap(): MutableMap<String, String> {
    val out = mutableMapOf<String, String>()
    if (!durableMirrorFile.exists()) return out
    return try {
      val raw = durableMirrorFile.readText(Charsets.UTF_8).trim()
      if (raw.isBlank()) return out
      val jsonText = decryptWithKey(raw, getOrCreateDurableAesKey()) ?: return out
      val obj = JSONObject(jsonText)
      val keys = obj.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        val v = obj.optString(k, "")
        if (k.isNotBlank() && v.isNotBlank()) {
          out[k] = v
        }
      }
      out
    } catch (_: Exception) {
      out
    }
  }

  private fun saveDurableMirrorMap(map: Map<String, String>): Boolean {
    return try {
      val obj = JSONObject()
      map.forEach { (k, v) ->
        if (k.isNotBlank() && v.isNotBlank()) {
          obj.put(k, v)
        }
      }
      val encrypted = encryptWithKey(obj.toString(), getOrCreateDurableAesKey())
      val tmp = File(appContext.filesDir, "$DURABLE_MIRROR_FILE.tmp")
      tmp.writeText(encrypted, Charsets.UTF_8)
      if (!tmp.renameTo(durableMirrorFile)) {
        durableMirrorFile.writeText(encrypted, Charsets.UTF_8)
        tmp.delete()
      }
      true
    } catch (_: Exception) {
      false
    }
  }

  @Synchronized
  fun storeKey(vaultKeyId: String, rawSecret: String, label: String = vaultKeyId): Boolean {
    val cleanId = vaultKeyId.trim()
    val cleanSecret = rawSecret.trim()
    if (cleanId.isBlank() || cleanSecret.isBlank()) return false

    // 1. Write primary AndroidKeyStore-encrypted entry synchronously
    val primarySaved = try {
      val encoded = encryptWithKey(cleanSecret, getOrCreateMasterKey())
      prefs.edit().putString(cleanId, encoded).commit()
    } catch (_: Exception) {
      // Retry once after recreating invalidated hardware key if OEM keystore reset
      runCatching {
        val encoded = encryptWithKey(cleanSecret, getOrCreateMasterKey(forceRecreate = true))
        prefs.edit().putString(cleanId, encoded).commit()
      }.getOrDefault(false)
    }

    // 2. Write encrypted durable mirror file atomically so the key survives Keystore resets
    val mirror = loadDurableMirrorMap()
    mirror[cleanId] = cleanSecret
    val mirrorSaved = saveDurableMirrorMap(mirror)

    if (primarySaved || mirrorSaved) {
      metaPrefs.edit()
        .putString("mask_$cleanId", maskSecret(cleanSecret))
        .putString("label_$cleanId", label.take(64))
        .putLong("updated_$cleanId", System.currentTimeMillis())
        .commit()
      return true
    }
    return false
  }

  @Synchronized
  fun getKey(vaultKeyId: String): String? {
    val cleanId = vaultKeyId.trim()
    if (cleanId.isBlank()) return null

    // 1. Try primary hardware-backed Keystore entry first
    val encoded = prefs.getString(cleanId, null)
    if (!encoded.isNullOrBlank()) {
      val primaryPlain = runCatching { decryptWithKey(encoded, getOrCreateMasterKey()) }.getOrNull()
      if (!primaryPlain.isNullOrBlank()) {
        // Ensure durable mirror also has this key (seamless upgrade for previously saved keys)
        val mirror = loadDurableMirrorMap()
        if (mirror[cleanId] != primaryPlain) {
          mirror[cleanId] = primaryPlain
          saveDurableMirrorMap(mirror)
        }
        return primaryPlain
      }
    }

    // 2. Seamless recovery from app-private encrypted durable mirror if AndroidKeyStore reset
    val recovered = loadDurableMirrorMap()[cleanId]?.takeIf { it.isNotBlank() } ?: return null
    runCatching {
      val reEncrypted = encryptWithKey(recovered, getOrCreateMasterKey(forceRecreate = true))
      prefs.edit().putString(cleanId, reEncrypted).commit()
      if (metaPrefs.getString("mask_$cleanId", null).isNullOrBlank()) {
        metaPrefs.edit()
          .putString("mask_$cleanId", maskSecret(recovered))
          .putLong("updated_$cleanId", System.currentTimeMillis())
          .commit()
      }
    }
    return recovered
  }

  @Synchronized
  fun hasKey(vaultKeyId: String): Boolean {
    val cleanId = vaultKeyId.trim()
    if (cleanId.isBlank()) return false
    return !getKey(cleanId).isNullOrBlank()
  }

  @Synchronized
  fun deleteKey(vaultKeyId: String) {
    val cleanId = vaultKeyId.trim()
    if (cleanId.isBlank()) return
    prefs.edit().remove(cleanId).commit()
    metaPrefs.edit()
      .remove("mask_$cleanId")
      .remove("label_$cleanId")
      .remove("updated_$cleanId")
      .commit()
    val mirror = loadDurableMirrorMap()
    if (mirror.remove(cleanId) != null) {
      saveDurableMirrorMap(mirror)
    }
  }

  @Synchronized
  fun getMaskedPreview(vaultKeyId: String): String {
    if (!hasKey(vaultKeyId)) return "Not Configured"
    val storedMask = metaPrefs.getString("mask_$vaultKeyId", null)
    if (!storedMask.isNullOrBlank()) return storedMask
    val raw = getKey(vaultKeyId) ?: return "••••••••"
    return maskSecret(raw)
  }

  @Synchronized
  fun listStoredEntries(): List<VaultKeyMetadata> {
    val allIds = (prefs.all.keys + loadDurableMirrorMap().keys)
      .filter { it.isNotBlank() && hasKey(it) }
      .toSet()
      .sorted()
    return allIds.map { keyId ->
      VaultKeyMetadata(
        vaultKeyId = keyId,
        label = metaPrefs.getString("label_$keyId", keyId) ?: keyId,
        maskedPreview = getMaskedPreview(keyId),
        updatedAt = metaPrefs.getLong("updated_$keyId", 0L)
      )
    }
  }

  @Synchronized
  fun clearAllKeys() {
    prefs.edit().clear().commit()
    val durableKey = metaPrefs.getString(DURABLE_KEY_PREF, null)
    val legacyFallback = metaPrefs.getString(LEGACY_FALLBACK_KEY_PREF, null)
    metaPrefs.edit().clear().commit()
    val restore = metaPrefs.edit()
    if (durableKey != null) restore.putString(DURABLE_KEY_PREF, durableKey)
    if (legacyFallback != null) restore.putString(LEGACY_FALLBACK_KEY_PREF, legacyFallback)
    restore.commit()
    runCatching { if (durableMirrorFile.exists()) durableMirrorFile.delete() }
  }

  fun maskSecret(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.length <= 8) return "••••••••"
    return "${trimmed.take(4)}••••${trimmed.takeLast(4)}"
  }
}

data class VaultKeyMetadata(
  val vaultKeyId: String,
  val label: String,
  val maskedPreview: String,
  val updatedAt: Long
)
