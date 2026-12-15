package com.example.data.remote

import com.example.BuildConfig
import com.example.data.local.SessionPreferences
import com.example.domain.model.OfflineAllowance
import com.example.domain.model.RollConsumeResult
import com.example.domain.model.RollError
import com.example.domain.model.RollOutboxTransaction
import com.example.domain.model.RollRegisterResult
import com.example.domain.model.RollServerConfig
import com.example.domain.model.RollServerState
import com.example.domain.model.RollUser
import com.example.domain.model.optNullableString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class RollHttpResponse(
    val statusCode: Int,
    val body: String
)

interface RollHttpTransport {
    suspend fun execute(
        method: String,
        path: String,
        bodyJson: String? = null,
        bearerToken: String? = null,
        timeoutMs: Long = RollServerConfig.REQUEST_TIMEOUT_MS
    ): RollHttpResponse
}

class OkHttpRollTransport(
    private val baseUrl: String = RollServerConfig.ROLL_API_BASE,
    private val apiKeyProvider: () -> String = {
        RollServerConfig.sanitizeApiKey(BuildConfig.ROLL_CLIENT_API_KEY)
    }
) : RollHttpTransport {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val pool = ConnectionPool(3, 5, TimeUnit.MINUTES)

    private val fastClient = buildClient(RollServerConfig.REQUEST_TIMEOUT_MS)
    private val batchClient = buildClient(RollServerConfig.BATCH_TIMEOUT_MS)
    private val authClient = buildClient(RollServerConfig.AUTH_TIMEOUT_MS)

    private fun buildClient(timeoutMs: Long): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .connectionPool(pool)
        .retryOnConnectionFailure(false)
        .build()

    private fun selectClient(timeoutMs: Long): OkHttpClient = when {
        timeoutMs >= RollServerConfig.AUTH_TIMEOUT_MS -> authClient
        timeoutMs >= RollServerConfig.BATCH_TIMEOUT_MS -> batchClient
        timeoutMs == RollServerConfig.REQUEST_TIMEOUT_MS -> fastClient
        else -> fastClient.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
    }

    override suspend fun execute(
        method: String,
        path: String,
        bodyJson: String?,
        bearerToken: String?,
        timeoutMs: Long
    ): RollHttpResponse = withContext(Dispatchers.IO) {
        val apiKey = RollServerConfig.sanitizeApiKey(apiKeyProvider())
        if (apiKey.isBlank()) {
            throw RollError(
                code = "MISSING_API_KEY",
                message = "ROLL_CLIENT_API_KEY belum diisi pada Secrets panel AI Studio.",
                httpStatus = 0
            )
        }
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        val reqBuilder = Request.Builder()
            .url("$cleanBase$cleanPath")
            .header("Accept", "application/json")
            .header("X-Roll-Key", apiKey)

        if (!bearerToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer ${bearerToken.trim()}")
        }

        if (method.equals("POST", ignoreCase = true)) {
            reqBuilder.header("Content-Type", "application/json")
            reqBuilder.post((bodyJson ?: "{}").toRequestBody(jsonMediaType))
        } else {
            reqBuilder.get()
        }

        selectClient(timeoutMs).newCall(reqBuilder.build()).execute().use { resp ->
            RollHttpResponse(
                statusCode = resp.code,
                body = resp.body?.string().orEmpty()
            )
        }
    }
}

interface RollStateStorage {
    suspend fun load(): RollServerState
    suspend fun save(state: RollServerState)
    suspend fun clear()
}

class SessionPrefsRollStorage(
    private val sessionPrefs: SessionPreferences
) : RollStateStorage {
    override suspend fun load(): RollServerState = sessionPrefs.getRollServerState()
    override suspend fun save(state: RollServerState) = sessionPrefs.saveRollServerState(state)
    override suspend fun clear() = sessionPrefs.clearRollServerState()
}

class RollServerClient(
    private val storage: RollStateStorage,
    transport: RollHttpTransport = OkHttpRollTransport(),
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(sessionPrefs: SessionPreferences) : this(
        storage = SessionPrefsRollStorage(sessionPrefs)
    )

    @Volatile
    private var activeTransport: RollHttpTransport = transport

    internal fun overrideTransportForTesting(testTransport: RollHttpTransport) {
        activeTransport = testTransport
    }

    private val _state = MutableStateFlow(RollServerState())
    val state: StateFlow<RollServerState> = _state.asStateFlow()

    private val initMutex = Mutex()
    private val stateWriteMutex = Mutex()
    private val syncMutex = Mutex()
    private val flushMutex = Mutex()
    private val consumeMutex = Mutex()

    @Volatile
    private var initialized = false

    @Volatile
    private var lifecycleScope: CoroutineScope? = null

    @Volatile
    private var isForegroundCheck: () -> Boolean = { true }

    private var maintenanceWatcherJob: Job? = null

    suspend fun ensureInitialized(): RollServerState {
        if (initialized) return _state.value
        return initMutex.withLock {
            if (!initialized) {
                val loaded = runCatching { storage.load() }.getOrDefault(RollServerState())
                _state.value = loaded
                initialized = true
            }
            reconcileMaintenanceWatcher()
            _state.value
        }
    }

    private fun reconcileMaintenanceWatcher() {
        val scope = lifecycleScope ?: return
        val current = _state.value
        val needWatch = !current.token.isNullOrBlank() &&
            current.authRequiredReason.isNullOrBlank() &&
            current.maintenanceMode &&
            current.outbox.isNotEmpty()

        if (needWatch) {
            if (maintenanceWatcherJob?.isActive != true) {
                maintenanceWatcherJob = scope.launch {
                    while (isActive) {
                        delay(RollServerConfig.MAINTENANCE_POLL_MS)
                        val s = _state.value
                        if (s.token.isNullOrBlank() || !s.authRequiredReason.isNullOrBlank() ||
                            !s.maintenanceMode || s.outbox.isEmpty()
                        ) {
                            break
                        }
                        if (isForegroundCheck()) {
                            syncDelta(force = true)
                        }
                    }
                }
            }
        } else {
            maintenanceWatcherJob?.cancel()
            maintenanceWatcherJob = null
        }
    }

    fun attachLifecycleListeners(
        scope: CoroutineScope,
        isForeground: () -> Boolean = { true }
    ): () -> Unit {
        lifecycleScope = scope
        isForegroundCheck = isForeground
        reconcileMaintenanceWatcher()
        return {
            if (lifecycleScope === scope) {
                lifecycleScope = null
            }
            maintenanceWatcherJob?.cancel()
            maintenanceWatcherJob = null
        }
    }

    private suspend fun updateAndPersistState(transform: (RollServerState) -> RollServerState): RollServerState {
        ensureInitialized()
        return stateWriteMutex.withLock {
            val next = transform(_state.value)
            _state.value = next
            runCatching { storage.save(next) }
            reconcileMaintenanceWatcher()
            next
        }
    }

    private suspend fun requestJson(
        method: String,
        path: String,
        payload: JSONObject? = null,
        bearerToken: String? = _state.value.token,
        timeoutMs: Long = RollServerConfig.REQUEST_TIMEOUT_MS
    ): JSONObject {
        val response = activeTransport.execute(
            method = method,
            path = path,
            bodyJson = payload?.toString(),
            bearerToken = bearerToken,
            timeoutMs = timeoutMs
        )
        val parsed = runCatching {
            val trimmed = response.body.trim()
            if (trimmed.isNotEmpty()) JSONObject(trimmed) else JSONObject()
        }.getOrDefault(JSONObject())

        if (response.statusCode !in 200..299) {
            val errCode = parsed.optNullableString("error") ?: "HTTP_${response.statusCode}"
            val errMsg = parsed.optNullableString("message") ?: "Server error (${response.statusCode})"
            val isMaintenance = response.statusCode == 503 ||
                errCode == "MAINTENANCE_MODE_ACTIVE" ||
                parsed.optBoolean("maintenance_mode", false)
            throw RollError(
                code = errCode,
                message = errMsg,
                httpStatus = response.statusCode,
                maintenanceMode = isMaintenance
            )
        }
        return parsed
    }

    suspend fun registerStore(
        storeName: String,
        whatsapp: String,
        email: String,
        password: String
    ): Result<RollRegisterResult> {
        ensureInitialized()
        val cleanName = storeName.trim()
        val cleanWa = whatsapp.trim()
        val cleanEmail = email.trim()
        if (cleanName.isBlank() || cleanWa.isBlank() || cleanEmail.isBlank() || password.isBlank()) {
            return Result.failure(
                RollError("VALIDATION_ERROR", "Nama toko, WhatsApp, email, dan password wajib diisi.")
            )
        }
        return try {
            val body = JSONObject().apply {
                put("store_name", cleanName)
                put("whatsapp", cleanWa)
                put("email", cleanEmail)
                put("password", password)
            }
            val data = requestJson(
                method = "POST",
                path = "/auth/register",
                payload = body,
                bearerToken = null,
                timeoutMs = RollServerConfig.AUTH_TIMEOUT_MS
            )
            val now = clockMs()
            val updated = updateAndPersistState { prev ->
                prev.copy(
                    token = data.optNullableString("token"),
                    user = RollUser.fromJson(data.optJSONObject("user")),
                    storeId = data.optNullableString("store_id"),
                    storeCode = data.optNullableString("store_code"),
                    storeName = data.optNullableString("store_name") ?: cleanName,
                    isVerified = data.optBoolean("is_verified", false),
                    rollBalance = data.optInt("roll_balance", 0).coerceAtLeast(0),
                    reserveRollBalance = data.optInt("reserve_roll_balance", 0).coerceAtLeast(0),
                    reserveResetAt = data.optNullableString("reserve_reset_at"),
                    reserveResetWib = data.optNullableString("reserve_reset_wib"),
                    unlimitedActive = data.optBoolean("unlimited_active", false),
                    unlimitedUntil = data.optNullableString("unlimited_until"),
                    unlimitedUntilWib = data.optNullableString("unlimited_until_wib"),
                    ledgerVersion = data.optLong("ledger_version", 0L).coerceAtLeast(0L),
                    offlineAllowance = OfflineAllowance.fromJson(data.optJSONObject("offline_allowance")),
                    lastSyncedAt = now,
                    authRequiredReason = null
                )
            }
            Result.success(
                RollRegisterResult(
                    storeCode = updated.storeCode.orEmpty(),
                    sandboxOtpCode = data.optNullableString("sandbox_otp_code"),
                    state = updated
                )
            )
        } catch (e: RollError) {
            Result.failure(e)
        } catch (e: IOException) {
            Result.failure(
                RollError("NETWORK_ERROR", "Gagal terhubung ke Roll Server: ${e.message ?: "periksa koneksi internet"}")
            )
        } catch (e: Exception) {
            Result.failure(RollError("REGISTER_FAILED", e.message ?: "Registrasi toko gagal."))
        }
    }

    suspend fun verifyOtp(otpCode: String): Result<RollServerState> {
        val current = ensureInitialized()
        val token = current.token
        if (token.isNullOrBlank()) {
            return Result.failure(RollError("NOT_AUTHENTICATED", "Sesi toko tidak ditemukan. Silakan masuk atau daftar dulu.", 401))
        }
        val cleanOtp = otpCode.trim()
        if (cleanOtp.isBlank()) {
            return Result.failure(RollError("VALIDATION_ERROR", "Kode OTP wajib diisi."))
        }
        return try {
            val data = requestJson(
                method = "POST",
                path = "/auth/verify-otp",
                payload = JSONObject().put("otp_code", cleanOtp),
                bearerToken = token,
                timeoutMs = RollServerConfig.AUTH_TIMEOUT_MS
            )
            val now = clockMs()
            val updated = updateAndPersistState { prev ->
                prev.copy(
                    isVerified = data.optBoolean("is_verified", true),
                    rollBalance = if (data.has("roll_balance")) data.optInt("roll_balance", prev.rollBalance) else prev.rollBalance,
                    reserveRollBalance = if (data.has("reserve_roll_balance")) data.optInt("reserve_roll_balance", prev.reserveRollBalance) else prev.reserveRollBalance,
                    ledgerVersion = if (data.has("ledger_version")) data.optLong("ledger_version", prev.ledgerVersion) else prev.ledgerVersion,
                    offlineAllowance = OfflineAllowance.fromJson(data.optJSONObject("offline_allowance")) ?: prev.offlineAllowance,
                    lastSyncedAt = now,
                    authRequiredReason = null
                )
            }
            Result.success(updated)
        } catch (e: RollError) {
            if (e.httpStatus == 401 || e.code == "STORE_NOT_ACTIVE") {
                updateAndPersistState { it.copy(authRequiredReason = e.message) }
            }
            Result.failure(e)
        } catch (e: IOException) {
            Result.failure(RollError("NETWORK_ERROR", "Gagal menghubungi server verifikasi OTP."))
        } catch (e: Exception) {
            Result.failure(RollError("OTP_FAILED", e.message ?: "Verifikasi OTP gagal."))
        }
    }

    suspend fun login(
        email: String = "",
        password: String = "",
        cashierCode: String = "",
        deviceInfo: String = "Kasir KU Android"
    ): Result<RollServerState> {
        ensureInitialized()
        val cleanEmail = email.trim()
        val cleanCashierCode = cashierCode.trim()
        if (cleanCashierCode.isBlank() && (cleanEmail.isBlank() || password.isBlank())) {
            return Result.failure(
                RollError("VALIDATION_ERROR", "Masukkan Email + Password atau Kode Kasir.")
            )
        }
        return try {
            val payload = JSONObject().apply {
                if (cleanCashierCode.isNotBlank()) {
                    put("cashier_code", cleanCashierCode)
                } else {
                    put("email", cleanEmail)
                    put("password", password)
                }
                if (deviceInfo.isNotBlank()) {
                    put("device_info", deviceInfo.trim())
                }
            }
            val data = requestJson(
                method = "POST",
                path = "/auth/login",
                payload = payload,
                bearerToken = null,
                timeoutMs = RollServerConfig.AUTH_TIMEOUT_MS
            )
            val now = clockMs()
            val storeObj = data.optJSONObject("store") ?: data
            val isMaintenance = data.optBoolean("maintenance_mode", false)
            val updated = updateAndPersistState { prev ->
                prev.copy(
                    token = data.optNullableString("token"),
                    user = RollUser.fromJson(data.optJSONObject("user")),
                    storeId = storeObj.optNullableString("store_id") ?: data.optNullableString("store_id"),
                    storeCode = storeObj.optNullableString("store_code") ?: data.optNullableString("store_code"),
                    storeName = storeObj.optNullableString("store_name") ?: data.optNullableString("store_name"),
                    isVerified = if (storeObj.has("is_verified")) storeObj.optBoolean("is_verified", false) else data.optBoolean("is_verified", false),
                    rollBalance = (if (storeObj.has("roll_balance")) storeObj.optInt("roll_balance", 0) else data.optInt("roll_balance", 0)).coerceAtLeast(0),
                    reserveRollBalance = (if (storeObj.has("reserve_roll_balance")) storeObj.optInt("reserve_roll_balance", 0) else data.optInt("reserve_roll_balance", 0)).coerceAtLeast(0),
                    reserveResetAt = storeObj.optNullableString("reserve_reset_at") ?: data.optNullableString("reserve_reset_at"),
                    reserveResetWib = storeObj.optNullableString("reserve_reset_wib") ?: data.optNullableString("reserve_reset_wib"),
                    unlimitedActive = if (storeObj.has("unlimited_active")) storeObj.optBoolean("unlimited_active", false) else data.optBoolean("unlimited_active", false),
                    unlimitedUntil = storeObj.optNullableString("unlimited_until") ?: data.optNullableString("unlimited_until"),
                    unlimitedUntilWib = storeObj.optNullableString("unlimited_until_wib") ?: data.optNullableString("unlimited_until_wib"),
                    maintenanceMode = isMaintenance,
                    ledgerVersion = (if (storeObj.has("ledger_version")) storeObj.optLong("ledger_version", 0L) else data.optLong("ledger_version", 0L)).coerceAtLeast(0L),
                    offlineAllowance = OfflineAllowance.fromJson(data.optJSONObject("offline_allowance")),
                    lastSyncedAt = now,
                    authRequiredReason = null
                )
            }
            if (updated.outbox.isNotEmpty() && !updated.maintenanceMode) {
                flushOutbox()
            }
            Result.success(_state.value)
        } catch (e: RollError) {
            Result.failure(e)
        } catch (e: IOException) {
            Result.failure(RollError("NETWORK_ERROR", "Tidak dapat terhubung ke Roll Server. Periksa internet Anda."))
        } catch (e: Exception) {
            Result.failure(RollError("LOGIN_FAILED", e.message ?: "Login Roll Server gagal."))
        }
    }

    suspend fun logout() {
        ensureInitialized()
        maintenanceWatcherJob?.cancel()
        maintenanceWatcherJob = null
        stateWriteMutex.withLock {
            _state.value = RollServerState()
            runCatching { storage.clear() }
        }
    }

    suspend fun syncDelta(force: Boolean = false): Result<RollServerState> {
        val current = ensureInitialized()
        if (current.token.isNullOrBlank()) {
            return Result.failure(RollError("NOT_AUTHENTICATED", "Belum login ke Roll Server", 401))
        }
        val now = clockMs()
        if (!force && (now - current.lastSyncedAt) < RollServerConfig.SYNC_COOLDOWN_MS && current.outbox.isEmpty()) {
            return Result.success(current)
        }

        return syncMutex.withLock {
            val latestBefore = _state.value
            if (latestBefore.token.isNullOrBlank()) {
                return@withLock Result.failure(RollError("NOT_AUTHENTICATED", "Belum login ke Roll Server", 401))
            }
            val lockNow = clockMs()
            if (!force && (lockNow - latestBefore.lastSyncedAt) < RollServerConfig.SYNC_COOLDOWN_MS && latestBefore.outbox.isEmpty()) {
                return@withLock Result.success(latestBefore)
            }

            if (latestBefore.outbox.isNotEmpty() && !latestBefore.maintenanceMode) {
                flushOutbox()
            }

            val stateForSync = _state.value
            val token = stateForSync.token
            if (token.isNullOrBlank()) {
                return@withLock Result.failure(RollError("NOT_AUTHENTICATED", "Belum login ke Roll Server", 401))
            }

            try {
                val data = requestJson(
                    method = "GET",
                    path = "/rolls/sync?v=${stateForSync.ledgerVersion}",
                    payload = null,
                    bearerToken = token,
                    timeoutMs = RollServerConfig.REQUEST_TIMEOUT_MS
                )
                val syncedAt = clockMs()
                val updated = updateAndPersistState { prev ->
                    applyBalancePatch(prev = prev, data = data, nowMs = syncedAt)
                }
                if (!updated.maintenanceMode && updated.outbox.isNotEmpty()) {
                    flushOutbox()
                }
                Result.success(_state.value)
            } catch (e: RollError) {
                if (e.httpStatus == 503 || e.code == "MAINTENANCE_MODE_ACTIVE" || e.maintenanceMode) {
                    val maintState = updateAndPersistState { it.copy(maintenanceMode = true) }
                    return@withLock Result.success(maintState)
                }
                if (e.httpStatus == 401 || e.code == "STORE_NOT_ACTIVE") {
                    updateAndPersistState { it.copy(authRequiredReason = e.message) }
                }
                Result.failure(e)
            } catch (e: IOException) {
                // Offline/timeout: preserve token, balance cache, and outbox
                Result.failure(RollError("NETWORK_ERROR", "Offline: gagal sinkronisasi saldo Roll Server."))
            } catch (e: Exception) {
                Result.failure(RollError("SYNC_FAILED", e.message ?: "Sinkronisasi saldo gagal."))
            }
        }
    }

    suspend fun syncDeltaIfLoggedInSilent(force: Boolean = false) {
        val current = ensureInitialized()
        if (current.isLoggedIn() || (!current.token.isNullOrBlank() && current.outbox.isNotEmpty())) {
            syncDelta(force = force)
        }
    }

    private suspend fun queueLocallyForMaintenance(
        cleanRef: String,
        note: String,
        nowMs: Long
    ): Result<RollConsumeResult> {
        val latest = _state.value
        if (latest.outbox.any { it.referenceUuid == cleanRef }) {
            val updated = if (!latest.maintenanceMode) {
                updateAndPersistState { it.copy(maintenanceMode = true) }
            } else latest
            return Result.success(RollConsumeResult.Maintenance(updated.outbox.size))
        }
        if (!latest.isUnlimitedValid(nowMs) && latest.getEffectiveRemainingRolls(nowMs) <= 0) {
            return Result.failure(
                RollError(
                    code = "INSUFFICIENT_ROLLS",
                    message = "Saldo Rol habis selama Maintenance Mode. Tunggu maintenance selesai untuk isi ulang.",
                    httpStatus = 402
                )
            )
        }
        val queuedItem = RollOutboxTransaction(
            referenceUuid = cleanRef,
            note = note,
            queuedAt = RollServerConfig.nowIsoUtc(nowMs)
        )
        val updated = updateAndPersistState { prev ->
            val nextOutbox = if (prev.outbox.any { it.referenceUuid == cleanRef }) {
                prev.outbox
            } else {
                prev.outbox + queuedItem
            }
            prev.copy(
                maintenanceMode = true,
                outbox = nextOutbox
            )
        }
        return Result.success(RollConsumeResult.Maintenance(updated.outbox.size))
    }

    suspend fun consumeRollForTransaction(
        referenceUuid: String,
        note: String = ""
    ): Result<RollConsumeResult> {
        val cleanRef = referenceUuid.trim()
        if (cleanRef.isEmpty()) {
            return Result.failure(RollError("VALIDATION_ERROR", "reference_uuid transaksi tidak valid."))
        }
        return consumeMutex.withLock {
            val current = ensureInitialized()
            if (!current.isLoggedIn()) {
                return@withLock Result.failure(
                    RollError(
                        code = "NOT_AUTHENTICATED",
                        message = current.authRequiredReason
                            ?: "Sesi Roll Server tidak aktif. Silakan masuk atau daftar toko terlebih dahulu.",
                        httpStatus = 401
                    )
                )
            }

            val now = clockMs()
            if (current.outbox.any { it.referenceUuid == cleanRef }) {
                return@withLock Result.success(
                    if (current.maintenanceMode) RollConsumeResult.Maintenance(current.outbox.size)
                    else RollConsumeResult.Offline(current.outbox.size)
                )
            }
            if (!current.isUnlimitedValid(now) && current.getEffectiveRemainingRolls(now) <= 0) {
                return@withLock Result.failure(
                    RollError(
                        code = "INSUFFICIENT_ROLLS",
                        message = "Saldo rol utama dan rol cadangan habis. Silakan isi ulang rol atau aktifkan Unlimited.",
                        httpStatus = 402
                    )
                )
            }

            // Jika client sudah tahu server sedang Maintenance Mode, langsung simpan lokal tanpa menunggu timeout
            if (current.maintenanceMode) {
                return@withLock queueLocallyForMaintenance(cleanRef, note, now)
            }

            try {
                val payload = JSONObject().apply {
                    put("reference_uuid", cleanRef)
                    put("note", note)
                }
                val data = requestJson(
                    method = "POST",
                    path = "/rolls/consume",
                    payload = payload,
                    bearerToken = current.token,
                    timeoutMs = RollServerConfig.REQUEST_TIMEOUT_MS
                )
                if (data.optBoolean("maintenance_mode", false) && !data.has("deducted_from")) {
                    return@withLock queueLocallyForMaintenance(cleanRef, note, clockMs())
                }
                val responseTime = clockMs()
                updateAndPersistState { prev ->
                    applyBalancePatch(prev = prev, data = data, nowMs = responseTime)
                }
                Result.success(RollConsumeResult.Online(deductedFrom = data.optNullableString("deducted_from")))
            } catch (e: RollError) {
                if (e.httpStatus == 503 || e.code == "MAINTENANCE_MODE_ACTIVE" || e.maintenanceMode) {
                    return@withLock queueLocallyForMaintenance(cleanRef, note, clockMs())
                }
                if (e.httpStatus == 401 || e.code == "STORE_NOT_ACTIVE") {
                    updateAndPersistState { it.copy(authRequiredReason = e.message) }
                } else if (e.httpStatus == 402 || e.code == "INSUFFICIENT_ROLLS") {
                    updateAndPersistState {
                        it.copy(
                            rollBalance = 0,
                            reserveRollBalance = 0,
                            unlimitedActive = false
                        )
                    }
                }
                Result.failure(e)
            } catch (_: IOException) {
                // Fast-fail 3s timeout / offline network fallback -> queue into persistent outbox
                val latest = _state.value
                if (latest.outbox.any { it.referenceUuid == cleanRef }) {
                    return@withLock Result.success(RollConsumeResult.Offline(latest.outbox.size))
                }
                val allowance = latest.offlineAllowance
                val offlineNow = clockMs()
                if (allowance == null || latest.storeId.isNullOrBlank() || allowance.storeId != latest.storeId ||
                    RollServerConfig.parseIsoEpochMs(allowance.expiresAt) <= offlineNow
                ) {
                    return@withLock Result.failure(
                        RollError(
                            code = "OFFLINE_ALLOWANCE_EXPIRED",
                            message = "Batas transaksi offline sudah kedaluwarsa. Hubungkan internet untuk sinkronisasi.",
                            httpStatus = 0
                        )
                    )
                }
                if (latest.outbox.size >= allowance.maxOfflineRolls) {
                    return@withLock Result.failure(
                        RollError(
                            code = "OFFLINE_LIMIT_REACHED",
                            message = "Batas antrean offline (${allowance.maxOfflineRolls} transaksi) tercapai. Hubungkan internet untuk sinkronisasi.",
                            httpStatus = 0
                        )
                    )
                }
                if (!latest.isUnlimitedValid(offlineNow) && latest.getEffectiveRemainingRolls(offlineNow) <= 0) {
                    return@withLock Result.failure(
                        RollError(
                            code = "INSUFFICIENT_ROLLS",
                            message = "Saldo rol habis untuk transaksi offline.",
                            httpStatus = 402
                        )
                    )
                }
                val queuedItem = RollOutboxTransaction(
                    referenceUuid = cleanRef,
                    note = note,
                    queuedAt = RollServerConfig.nowIsoUtc(offlineNow)
                )
                val updated = updateAndPersistState { prev ->
                    if (prev.outbox.any { it.referenceUuid == cleanRef }) prev
                    else prev.copy(outbox = prev.outbox + queuedItem)
                }
                Result.success(RollConsumeResult.Offline(updated.outbox.size))
            } catch (e: Exception) {
                Result.failure(RollError("CONSUME_FAILED", e.message ?: "Gagal memotong rol transaksi."))
            }
        }
    }

    suspend fun flushOutbox() {
        ensureInitialized()
        flushMutex.withLock {
            while (true) {
                val snapshot = _state.value
                val token = snapshot.token
                if (token.isNullOrBlank() || !snapshot.authRequiredReason.isNullOrBlank() || snapshot.outbox.isEmpty()) {
                    break
                }
                val batch = snapshot.outbox.take(RollServerConfig.MAX_BATCH_SIZE)
                val batchUuids = batch.map { it.referenceUuid }.toSet()
                try {
                    val txArray = JSONArray().apply {
                        batch.forEach { put(it.toJson()) }
                    }
                    val data = requestJson(
                        method = "POST",
                        path = "/rolls/sync-batch",
                        payload = JSONObject().put("transactions", txArray),
                        bearerToken = token,
                        timeoutMs = RollServerConfig.BATCH_TIMEOUT_MS
                    )
                    if (data.optBoolean("maintenance_mode", false) && !data.has("roll_balance")) {
                        updateAndPersistState { it.copy(maintenanceMode = true) }
                        break
                    }
                    val now = clockMs()
                    updateAndPersistState { prev ->
                        val remaining = prev.outbox.filterNot { it.referenceUuid in batchUuids }
                        applyBalancePatch(prev = prev, data = data, nowMs = now).copy(
                            outbox = remaining
                        )
                    }
                } catch (e: RollError) {
                    if (e.httpStatus == 503 || e.code == "MAINTENANCE_MODE_ACTIVE" || e.maintenanceMode) {
                        updateAndPersistState { it.copy(maintenanceMode = true) }
                    } else if (e.httpStatus == 401 || e.code == "STORE_NOT_ACTIVE") {
                        updateAndPersistState { it.copy(authRequiredReason = e.message) }
                    }
                    // Keep outbox intact
                    break
                } catch (_: Exception) {
                    // Network/timeout/transient failure: keep outbox intact for next lifecycle sync
                    break
                }
            }
        }
    }

    private fun applyBalancePatch(
        prev: RollServerState,
        data: JSONObject,
        nowMs: Long
    ): RollServerState {
        val nextMaintenance = data.optBoolean("maintenance_mode", false)
        val changed = !data.has("changed") || data.optBoolean("changed", true)
        if (!changed) {
            return prev.copy(
                maintenanceMode = nextMaintenance,
                lastSyncedAt = nowMs,
                authRequiredReason = null
            )
        }
        return prev.copy(
            user = RollUser.fromJson(data.optJSONObject("user")) ?: prev.user,
            storeId = data.optNullableString("store_id") ?: prev.storeId,
            storeCode = data.optNullableString("store_code") ?: prev.storeCode,
            storeName = data.optNullableString("store_name") ?: prev.storeName,
            isVerified = if (data.has("is_verified")) data.optBoolean("is_verified", prev.isVerified) else prev.isVerified,
            rollBalance = if (data.has("roll_balance")) data.optInt("roll_balance", prev.rollBalance).coerceAtLeast(0) else prev.rollBalance,
            reserveRollBalance = if (data.has("reserve_roll_balance")) data.optInt("reserve_roll_balance", prev.reserveRollBalance).coerceAtLeast(0) else prev.reserveRollBalance,
            reserveResetAt = if (data.has("reserve_reset_at")) data.optNullableString("reserve_reset_at") else prev.reserveResetAt,
            reserveResetWib = if (data.has("reserve_reset_wib")) data.optNullableString("reserve_reset_wib") else prev.reserveResetWib,
            unlimitedActive = if (data.has("unlimited_active")) data.optBoolean("unlimited_active", prev.unlimitedActive) else prev.unlimitedActive,
            unlimitedUntil = if (data.has("unlimited_until")) data.optNullableString("unlimited_until") else prev.unlimitedUntil,
            unlimitedUntilWib = if (data.has("unlimited_until_wib")) data.optNullableString("unlimited_until_wib") else prev.unlimitedUntilWib,
            maintenanceMode = nextMaintenance,
            ledgerVersion = if (data.has("ledger_version")) data.optLong("ledger_version", prev.ledgerVersion).coerceAtLeast(0L) else prev.ledgerVersion,
            offlineAllowance = OfflineAllowance.fromJson(data.optJSONObject("offline_allowance")) ?: prev.offlineAllowance,
            lastSyncedAt = nowMs,
            authRequiredReason = null
        )
    }
}
