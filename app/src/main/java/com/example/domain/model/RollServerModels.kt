package com.example.domain.model

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object RollServerConfig {
    const val ROLL_API_BASE = "https://mahika.mitraweb.it/serverol/api/v1"
    const val ROLL_STOREFRONT_URL = "https://mahika.mitraweb.it/serverol"
    const val REQUEST_TIMEOUT_MS = 3000L
    const val AUTH_TIMEOUT_MS = 10000L
    const val BATCH_TIMEOUT_MS = 8000L
    const val SYNC_COOLDOWN_MS = 5000L
    const val MAINTENANCE_POLL_MS = 30000L
    const val MAX_BATCH_SIZE = 100

    fun sanitizeApiKey(raw: String?): String {
        val trimmed = raw.orEmpty().trim()
        if (trimmed.isEmpty() || trimmed.equals("CONFIGURE_IN_SECRETS_PANEL", ignoreCase = true)) {
            return ""
        }
        val unquoted = if (trimmed.length >= 2 &&
            ((trimmed.startsWith("[") && trimmed.endsWith("]")) ||
                (trimmed.startsWith("\"") && trimmed.endsWith("\"")) ||
                (trimmed.startsWith("'") && trimmed.endsWith("'")))
        ) {
            trimmed.substring(1, trimmed.length - 1).trim()
        } else {
            trimmed
        }
        return if (unquoted.equals("CONFIGURE_IN_SECRETS_PANEL", ignoreCase = true)) "" else unquoted
    }

    fun parseIsoEpochMs(raw: String?): Long {
        val clean = raw.orEmpty().trim()
        if (clean.isEmpty()) return 0L
        // Normalize trailing timezone like +07:00 or -05:00 or Z, and trim fractional seconds to millis
        val normalized = clean.replace(Regex("""\.(\d{3})\d+"""), ".$1")
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }
                val parsed = sdf.parse(normalized)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        // Fallback manual ISO-8601 parsing for API 24 compatibility with Z or offset without colon
        return runCatching {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val basePart = normalized.substringBefore('.').substringBefore('Z').substringBefore('+')
            sdf.parse(basePart)?.time ?: 0L
        }.getOrDefault(0L)
    }

    fun nowIsoUtc(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(nowMs))
    }
}

data class OfflineAllowance(
    val storeId: String = "",
    val maxOfflineRolls: Int = 0,
    val ledgerVersion: Long = 0L,
    val expiresAt: String = "",
    val signature: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("store_id", storeId)
        put("max_offline_rolls", maxOfflineRolls)
        put("ledger_version", ledgerVersion)
        put("expires_at", expiresAt)
        put("signature", signature)
    }

    companion object {
        fun fromJson(obj: JSONObject?): OfflineAllowance? {
            if (obj == null) return null
            val storeId = obj.optString("store_id").trim()
            val expiresAt = obj.optString("expires_at").trim()
            if (storeId.isEmpty() && expiresAt.isEmpty()) return null
            return OfflineAllowance(
                storeId = storeId,
                maxOfflineRolls = obj.optInt("max_offline_rolls", 0).coerceAtLeast(0),
                ledgerVersion = obj.optLong("ledger_version", 0L).coerceAtLeast(0L),
                expiresAt = expiresAt,
                signature = obj.optString("signature").trim()
            )
        }
    }
}

data class RollOutboxTransaction(
    val referenceUuid: String,
    val note: String = "",
    val queuedAt: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("reference_uuid", referenceUuid)
        put("note", note)
        put("queued_at", queuedAt)
    }

    companion object {
        fun fromJson(obj: JSONObject?): RollOutboxTransaction? {
            if (obj == null) return null
            val ref = obj.optString("reference_uuid").trim()
            if (ref.isEmpty()) return null
            return RollOutboxTransaction(
                referenceUuid = ref,
                note = obj.optString("note"),
                queuedAt = obj.optString("queued_at")
            )
        }
    }
}

data class RollUser(
    val userId: String = "",
    val name: String = "",
    val role: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("user_id", userId)
        put("name", name)
        put("role", role)
    }

    companion object {
        fun fromJson(obj: JSONObject?): RollUser? {
            if (obj == null) return null
            val uid = obj.optString("user_id").trim()
            val name = obj.optString("name").trim()
            val role = obj.optString("role").trim()
            if (uid.isEmpty() && name.isEmpty()) return null
            return RollUser(userId = uid, name = name, role = role)
        }
    }
}

data class RollServerState(
    val token: String? = null,
    val user: RollUser? = null,
    val storeId: String? = null,
    val storeCode: String? = null,
    val storeName: String? = null,
    val isVerified: Boolean = false,
    val rollBalance: Int = 0,
    val reserveRollBalance: Int = 0,
    val reserveResetAt: String? = null,
    val reserveResetWib: String? = null,
    val unlimitedActive: Boolean = false,
    val unlimitedUntil: String? = null,
    val unlimitedUntilWib: String? = null,
    val maintenanceMode: Boolean = false,
    val ledgerVersion: Long = 0L,
    val offlineAllowance: OfflineAllowance? = null,
    val outbox: List<RollOutboxTransaction> = emptyList(),
    val lastSyncedAt: Long = 0L,
    val authRequiredReason: String? = null
) {
    fun isLoggedIn(): Boolean = !token.isNullOrBlank() && authRequiredReason.isNullOrBlank()

    fun isUnlimitedValid(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!unlimitedActive || unlimitedUntil.isNullOrBlank()) return false
        return RollServerConfig.parseIsoEpochMs(unlimitedUntil) > nowMs
    }

    fun getEffectiveRemainingRolls(nowMs: Long = System.currentTimeMillis()): Int {
        if (isUnlimitedValid(nowMs)) return Int.MAX_VALUE
        val total = rollBalance.coerceAtLeast(0) + reserveRollBalance.coerceAtLeast(0)
        return (total - outbox.size).coerceAtLeast(0)
    }

    fun getTopUpUrl(): String {
        val code = storeCode?.trim().orEmpty()
        return if (code.isNotEmpty()) {
            val encoded = URLEncoder.encode(code, "UTF-8").replace("+", "%20")
            "${RollServerConfig.ROLL_STOREFRONT_URL}/?store=$encoded"
        } else {
            "${RollServerConfig.ROLL_STOREFRONT_URL}/"
        }
    }

    fun isOfflineAllowanceValid(nowMs: Long = System.currentTimeMillis()): Boolean {
        val allowance = offlineAllowance ?: return false
        if (storeId.isNullOrBlank() || allowance.storeId != storeId) return false
        return RollServerConfig.parseIsoEpochMs(allowance.expiresAt) > nowMs
    }

    fun toJsonString(): String = JSONObject().apply {
        put("token", token ?: JSONObject.NULL)
        put("user", user?.toJson() ?: JSONObject.NULL)
        put("store_id", storeId ?: JSONObject.NULL)
        put("store_code", storeCode ?: JSONObject.NULL)
        put("store_name", storeName ?: JSONObject.NULL)
        put("is_verified", isVerified)
        put("roll_balance", rollBalance)
        put("reserve_roll_balance", reserveRollBalance)
        put("reserve_reset_at", reserveResetAt ?: JSONObject.NULL)
        put("reserve_reset_wib", reserveResetWib ?: JSONObject.NULL)
        put("unlimited_active", unlimitedActive)
        put("unlimited_until", unlimitedUntil ?: JSONObject.NULL)
        put("unlimited_until_wib", unlimitedUntilWib ?: JSONObject.NULL)
        put("maintenance_mode", maintenanceMode)
        put("ledger_version", ledgerVersion)
        put("offline_allowance", offlineAllowance?.toJson() ?: JSONObject.NULL)
        put("outbox", JSONArray().apply { outbox.forEach { put(it.toJson()) } })
        put("last_synced_at", lastSyncedAt)
        put("auth_required_reason", authRequiredReason ?: JSONObject.NULL)
    }.toString()

    companion object {
        fun fromJsonString(raw: String?): RollServerState {
            val clean = raw.orEmpty().trim()
            if (clean.isEmpty()) return RollServerState()
            return runCatching {
                val obj = JSONObject(clean)
                val outboxArr = obj.optJSONArray("outbox")
                val outboxList = buildList {
                    if (outboxArr != null) {
                        for (i in 0 until outboxArr.length()) {
                            RollOutboxTransaction.fromJson(outboxArr.optJSONObject(i))?.let { add(it) }
                        }
                    }
                }
                RollServerState(
                    token = obj.optNullableString("token"),
                    user = RollUser.fromJson(obj.optJSONObject("user")),
                    storeId = obj.optNullableString("store_id"),
                    storeCode = obj.optNullableString("store_code"),
                    storeName = obj.optNullableString("store_name"),
                    isVerified = obj.optBoolean("is_verified", false),
                    rollBalance = obj.optInt("roll_balance", 0).coerceAtLeast(0),
                    reserveRollBalance = obj.optInt("reserve_roll_balance", 0).coerceAtLeast(0),
                    reserveResetAt = obj.optNullableString("reserve_reset_at"),
                    reserveResetWib = obj.optNullableString("reserve_reset_wib"),
                    unlimitedActive = obj.optBoolean("unlimited_active", false),
                    unlimitedUntil = obj.optNullableString("unlimited_until"),
                    unlimitedUntilWib = obj.optNullableString("unlimited_until_wib"),
                    maintenanceMode = obj.optBoolean("maintenance_mode", false),
                    ledgerVersion = obj.optLong("ledger_version", 0L).coerceAtLeast(0L),
                    offlineAllowance = OfflineAllowance.fromJson(obj.optJSONObject("offline_allowance")),
                    outbox = outboxList,
                    lastSyncedAt = obj.optLong("last_synced_at", 0L).coerceAtLeast(0L),
                    authRequiredReason = obj.optNullableString("auth_required_reason")
                )
            }.getOrDefault(RollServerState())
        }
    }
}

internal fun JSONObject.optNullableString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val value = optString(key, "").trim()
    return value.ifEmpty { null }
}

class RollError(
    val code: String,
    override val message: String,
    val httpStatus: Int = 0,
    val maintenanceMode: Boolean = false
) : Exception(message)

sealed interface RollConsumeResult {
    val isOffline: Boolean

    data class Online(val deductedFrom: String?) : RollConsumeResult {
        override val isOffline: Boolean = false
    }

    data class Offline(val queuedCount: Int) : RollConsumeResult {
        override val isOffline: Boolean = true
    }

    data class Maintenance(val queuedCount: Int) : RollConsumeResult {
        override val isOffline: Boolean = false
    }
}

data class RollRegisterResult(
    val storeCode: String,
    val sandboxOtpCode: String?,
    val state: RollServerState
)
