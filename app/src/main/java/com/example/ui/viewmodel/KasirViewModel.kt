package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.KasirDatabase
import com.example.data.local.SessionPreferences
import com.example.data.local.StoreProfileBackup
import android.os.Build
import com.example.data.remote.AuthApiResult
import com.example.data.remote.KasirRepository
import com.example.data.remote.OpnameDraftEntry
import com.example.data.remote.PrivateApiClient
import com.example.data.remote.PrivateApiException
import com.example.data.remote.RollServerClient
import com.example.data.remote.StartupDestination
import com.example.domain.model.ActivityLog
import com.example.domain.model.CartItem
import com.example.domain.model.CashFlowRecord
import com.example.domain.model.CashierDeviceRecord
import com.example.domain.model.CustomItemHistory
import com.example.domain.model.Customer
import com.example.domain.model.DashboardQuickMenu
import com.example.domain.model.DeviceAuditLogRecord
import com.example.domain.model.DeviceBindingErrorMapper
import com.example.domain.model.DeviceBindingUiStatus
import com.example.domain.model.DeviceTransferRequestRecord
import com.example.domain.model.EmailNormalizer
import com.example.domain.model.FinancialSummary
import com.example.domain.model.FriendlyDeviceAuthError
import com.example.domain.model.LoyaltyCalculator
import com.example.domain.model.LoyaltyConfig
import com.example.domain.model.MemberTier
import com.example.domain.model.PaymentOrderMode
import com.example.domain.model.PhoneNormalizer
import com.example.domain.model.Product
import com.example.domain.model.ProductDiscount
import com.example.domain.model.PromoVoucher
import com.example.domain.model.ReturnResolutionMode
import com.example.domain.model.ReturnedLineItem
import com.example.domain.model.RollConsumeResult
import com.example.domain.model.RollError
import com.example.domain.model.RollServerState
import com.example.domain.model.SalesReturnRecord
import com.example.domain.model.ScannerSettings
import com.example.domain.model.ServerKeepAliveStatus
import com.example.domain.model.SessionState
import com.example.domain.model.ShiftClosingRecord
import com.example.domain.model.SplitBillCalculationInput
import com.example.domain.model.SplitBillCalculator
import com.example.domain.model.SplitPaymentMode
import com.example.domain.model.SplitPaymentPart
import com.example.domain.model.StockMovement
import com.example.domain.model.StockOpnameRecord
import com.example.domain.model.StoreSettings
import com.example.domain.model.Supplier
import com.example.domain.model.TransactionRecord
import com.example.domain.model.UserAccount
import com.example.domain.model.WarehouseSummary
import com.example.sync.SyncCoordinator
import com.example.sync.SyncStatus
import com.example.util.EscPosPrinterManager
import com.example.util.ExcelManager
import com.example.util.Formatters
import com.example.util.NetworkConnectivityMonitor
import com.example.util.ReportExcelType
import com.example.util.WhatsAppManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface ServerConnectionStatus {
    data object NotConfigured : ServerConnectionStatus
    data class Checking(val url: String) : ServerConnectionStatus
    data class ValidConnected(val url: String, val checkedAt: String) : ServerConnectionStatus
    data class Disconnected(
        val url: String,
        val reason: String,
        val hasSavedCredentials: Boolean
    ) : ServerConnectionStatus
}

class KasirViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val sessionPrefs = SessionPreferences(context)
    private val db = KasirDatabase.getInstance(context)
    private val networkMonitor = NetworkConnectivityMonitor(context)
    val repository = KasirRepository(
        context = context,
        dao = db.kasirDao(),
        sessionPrefs = sessionPrefs,
        networkMonitor = networkMonitor
    )

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline

    val sessionState: StateFlow<SessionState> = repository.sessionFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionState())

    val deviceBindingStatus: StateFlow<DeviceBindingUiStatus> = repository.deviceBindingStatusFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, DeviceBindingUiStatus())

    val cashierDevices: StateFlow<List<CashierDeviceRecord>> = repository.cashierDevicesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val deviceTransferRequests: StateFlow<List<DeviceTransferRequestRecord>> = repository.deviceTransferRequestsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val deviceAuditLogs: StateFlow<List<DeviceAuditLogRecord>> = repository.deviceAuditLogsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _deviceAuthError = MutableStateFlow<FriendlyDeviceAuthError?>(null)
    val deviceAuthError: StateFlow<FriendlyDeviceAuthError?> = _deviceAuthError.asStateFlow()

    fun dismissDeviceAuthError() {
        _deviceAuthError.value = null
    }

    val users: StateFlow<List<UserAccount>> = repository.usersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val customers: StateFlow<List<Customer>> = repository.customersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val products: StateFlow<List<Product>> = repository.productsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val transactions: StateFlow<List<TransactionRecord>> = repository.transactionsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val cashFlows: StateFlow<List<CashFlowRecord>> = repository.cashFlowsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val suppliers: StateFlow<List<Supplier>> = repository.suppliersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val stockMovements: StateFlow<List<StockMovement>> = repository.stockMovementsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val stockOpnames: StateFlow<List<StockOpnameRecord>> = repository.stockOpnamesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val productDiscounts: StateFlow<List<ProductDiscount>> = repository.productDiscountsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val activityLogs: StateFlow<List<ActivityLog>> = repository.activityLogsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val tutupKasirRecords: StateFlow<List<ShiftClosingRecord>> = repository.tutupKasirFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val promoVouchers: StateFlow<List<PromoVoucher>> = repository.promoVouchersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val salesReturns: StateFlow<List<SalesReturnRecord>> = repository.salesReturnsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val customItemsHistory: StateFlow<List<CustomItemHistory>> = repository.customItemsHistoryFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val loyaltyConfig: StateFlow<LoyaltyConfig> = repository.loyaltyConfigFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, LoyaltyConfig())

    val keepAliveStatus: StateFlow<ServerKeepAliveStatus> = sessionPrefs.keepAliveStatusFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ServerKeepAliveStatus())

    val scannerSettings: StateFlow<ScannerSettings> = sessionPrefs.scannerSettingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, ScannerSettings())

    val profileSetupCompleted: StateFlow<Boolean> = sessionPrefs.profileSetupCompletedFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val savedOwnerProfile: StateFlow<Pair<String, String>> = sessionPrefs.savedOwnerProfileFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "" to "")

    val savedStoreProfileBackup: StateFlow<StoreProfileBackup> = sessionPrefs.savedStoreProfileBackupFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, StoreProfileBackup())

    val quickAccessMenuIds: StateFlow<List<String>> = sessionPrefs.quickAccessMenusFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, DashboardQuickMenu.DEFAULT_IDS)

    val webAppUrl: StateFlow<String> = sessionPrefs.webAppUrlFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionPreferences.DEFAULT_WEB_APP_URL)

    val localDailyTransactionCount: StateFlow<Int> = sessionPrefs.localDailyTransactionCountFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val warehouseSummary: StateFlow<WarehouseSummary> = products
        .map { KasirRepository.computeWarehouseSummary(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, WarehouseSummary())

    val pendingSyncCount: StateFlow<Int> = repository.pendingSyncCountFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val syncStatus: StateFlow<SyncStatus> = SyncCoordinator.syncStatus

    val apiBaseUrl: StateFlow<String> = sessionPrefs.apiBaseUrlFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, PrivateApiClient.resolveDefaultBaseUrl())

    val apiClientKey: StateFlow<String> = sessionPrefs.apiClientKeyFlow
        .map { saved ->
            PrivateApiClient.sanitizeClientKey(saved)
                .ifBlank { PrivateApiClient.sanitizeClientKey(BuildConfig.API_CLIENT_KEY) }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            PrivateApiClient.sanitizeClientKey(BuildConfig.API_CLIENT_KEY)
        )

    private val _serverConnectionStatus = MutableStateFlow<ServerConnectionStatus>(ServerConnectionStatus.NotConfigured)
    val serverConnectionStatus: StateFlow<ServerConnectionStatus> = _serverConnectionStatus.asStateFlow()

    val isDarkTheme: StateFlow<Boolean> = sessionPrefs.isDarkThemeFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val storeSettings: StateFlow<StoreSettings> = repository.storeSettingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, StoreSettings())

    val currentUser: StateFlow<UserAccount?> = combine(sessionState, users) { sess, list ->
        list.firstOrNull { it.id == sess.loggedInUserId }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val financialSummary: StateFlow<FinancialSummary> = combine(transactions, cashFlows) { trxList, kasList ->
        computeSummary(trxList, kasList)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, FinancialSummary())

    private val _cart = MutableStateFlow<List<CartItem>>(emptyList())
    val cart: StateFlow<List<CartItem>> = _cart.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _busyMessage = MutableStateFlow("")
    val busyMessage: StateFlow<String> = _busyMessage.asStateFlow()

    private val _lastCompletedTransaction = MutableStateFlow<TransactionRecord?>(null)
    val lastCompletedTransaction: StateFlow<TransactionRecord?> = _lastCompletedTransaction.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _welcomeTopPopup = MutableStateFlow<String?>(null)
    val welcomeTopPopup: StateFlow<String?> = _welcomeTopPopup.asStateFlow()

    private val _accountPurgedNotice = MutableStateFlow<String?>(null)
    val accountPurgedNotice: StateFlow<String?> = _accountPurgedNotice.asStateFlow()

    val transactionRetentionDays: StateFlow<Int> = sessionPrefs.transactionRetentionDaysFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionPreferences.DEFAULT_RETENTION_DAYS)

    val selectedUserRole: StateFlow<String> = sessionPrefs.selectedUserRoleFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private var previousOnlineState: Boolean? = null
    private var previousRollOnlineState: Boolean? = null
    private var welcomePopupAutoDismissJob: Job? = null
    @Volatile
    private var isAppForegroundForRoll: Boolean = true
    private var detachRollLifecycleListeners: (() -> Unit)? = null

    val rollClient = RollServerClient(sessionPrefs)
    val rollState: StateFlow<RollServerState> = rollClient.state

    private val _showRollAuthModal = MutableStateFlow(false)
    val showRollAuthModal: StateFlow<Boolean> = _showRollAuthModal.asStateFlow()

    private val _rollAuthOtpPending = MutableStateFlow(false)
    val rollAuthOtpPending: StateFlow<Boolean> = _rollAuthOtpPending.asStateFlow()

    private val _rollSandboxOtpHint = MutableStateFlow<String?>(null)
    val rollSandboxOtpHint: StateFlow<String?> = _rollSandboxOtpHint.asStateFlow()

    private val _rollAuthError = MutableStateFlow<String?>(null)
    val rollAuthError: StateFlow<String?> = _rollAuthError.asStateFlow()

    private val _rollAuthLoading = MutableStateFlow(false)
    val rollAuthLoading: StateFlow<Boolean> = _rollAuthLoading.asStateFlow()

    private val _showRollInsufficientModal = MutableStateFlow(false)
    val showRollInsufficientModal: StateFlow<Boolean> = _showRollInsufficientModal.asStateFlow()

    private val _rollInsufficientMessage = MutableStateFlow<String?>(null)
    val rollInsufficientMessage: StateFlow<String?> = _rollInsufficientMessage.asStateFlow()

    private val _rollSyncLoading = MutableStateFlow(false)
    val rollSyncLoading: StateFlow<Boolean> = _rollSyncLoading.asStateFlow()

    private var pendingDraftTrxId: String? = null

    init {
        detachRollLifecycleListeners = rollClient.attachLifecycleListeners(viewModelScope) {
            isAppForegroundForRoll
        }
        viewModelScope.launch {
            rollClient.ensureInitialized()
            if (networkMonitor.isCurrentlyOnline()) {
                rollClient.syncDeltaIfLoggedInSilent()
            }
        }
        viewModelScope.launch {
            isOnline.collect { online ->
                val prev = previousRollOnlineState
                previousRollOnlineState = online
                if (online && prev == false) {
                    rollClient.syncDeltaIfLoggedInSilent()
                }
            }
        }
        viewModelScope.launch {
            SyncCoordinator.accountPurgedEvents.collect { msg ->
                repository.purgeAllAccountDataLocally()
                _accountPurgedNotice.value = msg
            }
        }
        viewModelScope.launch {
            combine(sessionState, isOnline) { sess, online ->
                sess.isCloudDatabase to online
            }.distinctUntilChanged().collect { (isConnected, online) ->
                val wasOnline = previousOnlineState
                previousOnlineState = online
                if (online && isConnected) {
                    if (wasOnline == false) {
                        SyncCoordinator.onNetworkReconnected(context)
                    } else if (wasOnline == null) {
                        val hasPending = repository.hasRetryablePendingLocalChanges(
                            SyncCoordinator.unavailableOptionalTables.value
                        )
                        val hasPastFailures = sessionPrefs.getConsecutiveSyncFailures() > 0
                        if (hasPending || hasPastFailures) {
                            SyncCoordinator.triggerBackgroundSync(context)
                        }
                    }
                }
            }
        }
    }

    override fun onCleared() {
        detachRollLifecycleListeners?.invoke()
        detachRollLifecycleListeners = null
        welcomePopupAutoDismissJob?.cancel()
        networkMonitor.unregister()
        super.onCleared()
    }

    fun onAppResumedForRollSync() {
        isAppForegroundForRoll = true
        viewModelScope.launch {
            if (networkMonitor.isCurrentlyOnline()) {
                rollClient.syncDeltaIfLoggedInSilent()
            }
        }
    }

    fun onAppStoppedForRollSync() {
        isAppForegroundForRoll = false
    }

    fun openRollAuthModal(otpStep: Boolean = false) {
        _rollAuthError.value = null
        _rollAuthOtpPending.value = otpStep
        if (!otpStep) {
            _rollSandboxOtpHint.value = null
        }
        _showRollAuthModal.value = true
    }

    fun dismissRollAuthModal() {
        _showRollAuthModal.value = false
        _rollAuthError.value = null
    }

    fun dismissRollInsufficientModal() {
        _showRollInsufficientModal.value = false
        _rollInsufficientMessage.value = null
    }

    fun loginRollServer(email: String, password: String, cashierCode: String) {
        if (_rollAuthLoading.value) return
        viewModelScope.launch {
            _rollAuthLoading.value = true
            _rollAuthError.value = null
            val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Kasir KU Android" }
            val res = rollClient.login(
                email = email,
                password = password,
                cashierCode = cashierCode,
                deviceInfo = deviceLabel
            )
            _rollAuthLoading.value = false
            res.onSuccess { updated ->
                _showRollAuthModal.value = false
                _rollAuthOtpPending.value = false
                _rollSandboxOtpHint.value = null
                val storeLabel = updated.storeName?.takeIf { it.isNotBlank() } ?: updated.storeCode.orEmpty()
                emitMessage("Roll Server terhubung ($storeLabel).")
            }.onFailure { err ->
                _rollAuthError.value = err.message ?: "Login Roll Server gagal."
            }
        }
    }

    fun registerRollStore(storeName: String, whatsapp: String, email: String, password: String) {
        if (_rollAuthLoading.value) return
        viewModelScope.launch {
            _rollAuthLoading.value = true
            _rollAuthError.value = null
            val res = rollClient.registerStore(
                storeName = storeName,
                whatsapp = whatsapp,
                email = email,
                password = password
            )
            _rollAuthLoading.value = false
            res.onSuccess { reg ->
                _rollSandboxOtpHint.value = reg.sandboxOtpCode
                _rollAuthOtpPending.value = true
                emitMessage("Toko terdaftar! Cek OTP untuk bonus +35 Rol Utama.")
            }.onFailure { err ->
                _rollAuthError.value = err.message ?: "Registrasi toko Roll Server gagal."
            }
        }
    }

    fun verifyRollOtp(otpCode: String) {
        if (_rollAuthLoading.value) return
        viewModelScope.launch {
            _rollAuthLoading.value = true
            _rollAuthError.value = null
            val res = rollClient.verifyOtp(otpCode)
            _rollAuthLoading.value = false
            res.onSuccess { updated ->
                _showRollAuthModal.value = false
                _rollAuthOtpPending.value = false
                _rollSandboxOtpHint.value = null
                emitMessage("Verifikasi berhasil! Saldo Rol Utama: ${updated.rollBalance}, Cadangan: ${updated.reserveRollBalance}.")
            }.onFailure { err ->
                _rollAuthError.value = err.message ?: "Verifikasi OTP gagal."
            }
        }
    }

    fun syncRollBalance(force: Boolean = true, fromInsufficientDialog: Boolean = false) {
        if (_rollSyncLoading.value) return
        viewModelScope.launch {
            _rollSyncLoading.value = true
            val res = rollClient.syncDelta(force = force)
            _rollSyncLoading.value = false
            res.onSuccess { updated ->
                val remaining = updated.getEffectiveRemainingRolls()
                if (fromInsufficientDialog) {
                    if (remaining > 0) {
                        _showRollInsufficientModal.value = false
                        _rollInsufficientMessage.value = null
                        emitMessage(
                            if (updated.isUnlimitedValid()) "Paket Unlimited aktif! Silakan lanjutkan transaksi."
                            else "Saldo rol diperbarui: $remaining rol tersedia."
                        )
                    } else {
                        _rollInsufficientMessage.value = "Saldo rol masih habis. Silakan isi ulang rol di storefront."
                    }
                } else {
                    val balanceText = if (updated.isUnlimitedValid()) "UNLIMITED" else "$remaining rol tersedia"
                    emitMessage(
                        when {
                            updated.maintenanceMode -> "Server Maintenance · Antrean Lokal (${updated.outbox.size}) • $balanceText."
                            updated.isUnlimitedValid() -> "Saldo Rol: UNLIMITED AKTIF."
                            else -> "Saldo Rol tersinkron ($remaining tersedia)."
                        }
                    )
                }
            }.onFailure { err ->
                val rollErr = err as? RollError
                if (rollErr != null && (rollErr.httpStatus == 401 || rollErr.code == "NOT_AUTHENTICATED" || rollErr.code == "STORE_NOT_ACTIVE")) {
                    _showRollInsufficientModal.value = false
                    _rollAuthError.value = rollErr.message
                    _rollAuthOtpPending.value = false
                    _showRollAuthModal.value = true
                } else {
                    emitMessage(err.message ?: "Gagal menyinkronkan saldo Rol.")
                }
            }
        }
    }

    fun logoutRollServer() {
        viewModelScope.launch {
            rollClient.logout()
            _rollAuthOtpPending.value = false
            _rollSandboxOtpHint.value = null
            _rollAuthError.value = null
            emitMessage("Akun toko Roll Server keluar. Data kasir lokal tetap aman.")
        }
    }

    private fun resolveOrCreateDraftTrxId(): String {
        val existing = pendingDraftTrxId
        if (!existing.isNullOrBlank()) return existing
        val created = Formatters.generateId("TRX")
        pendingDraftTrxId = created
        return created
    }

    private suspend fun tryConsumeRollBeforeCompletion(
        trxId: String,
        note: String
    ): RollConsumeResult? {
        val res = rollClient.consumeRollForTransaction(
            referenceUuid = "kku-$trxId",
            note = note
        )
        res.onSuccess { consumeRes ->
            when (consumeRes) {
                is RollConsumeResult.Offline -> {
                    emitMessage("Mode offline: transaksi dicatat di antrean rol (${consumeRes.queuedCount}).")
                }
                is RollConsumeResult.Maintenance -> {
                    emitMessage("Server Maintenance · Antrean Lokal (${consumeRes.queuedCount}). Transaksi tetap diproses.")
                }
                is RollConsumeResult.Online -> Unit
            }
            return consumeRes
        }.onFailure { err ->
            _isBusy.value = false
            val rollErr = err as? RollError
            when {
                rollErr != null && (rollErr.code == "NOT_AUTHENTICATED" || rollErr.httpStatus == 401 || rollErr.code == "STORE_NOT_ACTIVE") -> {
                    _rollAuthError.value = rollErr.message
                    _rollAuthOtpPending.value = false
                    _showRollAuthModal.value = true
                }
                rollErr != null && (rollErr.code == "INSUFFICIENT_ROLLS" || rollErr.httpStatus == 402 ||
                    rollErr.code == "OFFLINE_ALLOWANCE_EXPIRED" || rollErr.code == "OFFLINE_LIMIT_REACHED") -> {
                    _rollInsufficientMessage.value = rollErr.message
                    _showRollInsufficientModal.value = true
                }
                else -> {
                    emitMessage(err.message ?: "Gagal memproses rol transaksi.")
                }
            }
        }
        return null
    }

    fun setDarkTheme(isDark: Boolean) {
        viewModelScope.launch {
            sessionPrefs.setDarkTheme(isDark)
        }
    }

    fun requestForgotCredentials(
        email: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val normEmail = EmailNormalizer.normalizeStrict(email)
        if (normEmail.isBlank()) {
            val msg = "Masukkan alamat email terdaftar yang valid."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (!networkMonitor.isCurrentlyOnline()) {
            val msg = "Kirim informasi akun membutuhkan koneksi internet aktif."
            emitMessage(msg)
            onError(msg)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mengirim nomor HP dan kata sandi akun ke email..."
            val res = repository.forgotCredentials(normEmail)
            _isBusy.value = false
            res.onSuccess { msg ->
                val info = msg.ifBlank {
                    "Nomor HP dan kata sandi akun telah dikirim ke $normEmail."
                }
                emitMessage(info)
                onSuccess(info)
            }.onFailure { err ->
                val msg = PrivateApiClient.extractReadableError(err)
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun emitMessage(msg: String) {
        val clean = msg.trim()
        if (clean.isBlank()) return
        // Hanya kirim ke inline screen collector (seperti LoginScreen), tidak memicu pop-up global.
        _events.tryEmit(clean)
    }

    private fun showWelcomeTopPopup(user: UserAccount) {
        welcomePopupAutoDismissJob?.cancel()
        val displayName = user.nama.trim().ifBlank {
            user.username.trim().ifBlank { user.role.ifBlank { "Pengguna" } }
        }
        val displayRole = user.role.ifBlank { "Kasir" }
        _welcomeTopPopup.value = "Selamat datang, $displayName ($displayRole)"
        welcomePopupAutoDismissJob = viewModelScope.launch {
            delay(4_500L)
            _welcomeTopPopup.value = null
        }
    }

    fun dismissWelcomeTopPopup() {
        welcomePopupAutoDismissJob?.cancel()
        _welcomeTopPopup.value = null
    }

    fun dismissAccountPurgedNotice() {
        _accountPurgedNotice.value = null
    }

    fun saveTransactionRetentionDays(days: Int) {
        val clamped = days.coerceIn(90, 180)
        viewModelScope.launch {
            sessionPrefs.saveTransactionRetentionDays(clamped)
            emitMessage("Retensi riwayat transaksi lokal disetel ke $clamped hari.")
        }
    }

    fun saveWebAppUrl(url: String) {
        viewModelScope.launch {
            if (!SessionPreferences.isValidPublicWebUrl(url)) {
                emitMessage("URL Web tidak valid atau memakai preview sementara. Masukkan URL hosting permanen (https://...).")
                return@launch
            }
            sessionPrefs.saveWebAppUrl(url)
            emitMessage("Link Versi Web tersimpan!")
        }
    }

    private fun logActivity(
        category: String,
        actionTitle: String,
        description: String,
        actor: UserAccount? = currentUser.value
    ) {
        val user = actor ?: return
        viewModelScope.launch {
            repository.recordActivityLog(
                ActivityLog(
                    id = Formatters.generateId("LOG"),
                    userId = user.id,
                    userName = user.nama,
                    userRole = user.role,
                    category = category,
                    actionTitle = actionTitle,
                    description = description,
                    tanggal = Formatters.todayDate(),
                    waktu = Formatters.currentTime(),
                    createdAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    // --- Private Hosting Connection & Bidirectional Sync ---

    fun verifyServerConnection(silent: Boolean = false) {
        viewModelScope.launch {
            val sess = sessionState.value
            val savedUrl = PrivateApiClient.normalizeBaseUrl(
                sessionPrefs.getApiBaseUrl().ifBlank { sess.apiBaseUrl }
            )
            val savedToken = sessionPrefs.getAuthToken()
            val clientKey = PrivateApiClient.sanitizeClientKey(sessionPrefs.getApiClientKey())
                .ifBlank { PrivateApiClient.sanitizeClientKey(BuildConfig.API_CLIENT_KEY) }

            _serverConnectionStatus.value = ServerConnectionStatus.Checking(savedUrl)
            val testResult = withContext(Dispatchers.IO) {
                runCatching { PrivateApiClient.testConnection(savedUrl, savedToken, clientKey) }
            }
            testResult.onSuccess {
                _serverConnectionStatus.value = ServerConnectionStatus.ValidConnected(
                    url = savedUrl,
                    checkedAt = Formatters.currentTime()
                )
                if (!silent) {
                    emitMessage("Valid: Server hosting $savedUrl terhubung dan siap digunakan!")
                }
            }.onFailure { err ->
                val readable = PrivateApiClient.extractReadableError(err)
                _serverConnectionStatus.value = ServerConnectionStatus.Disconnected(
                    url = savedUrl,
                    reason = readable,
                    hasSavedCredentials = savedToken.isNotBlank()
                )
                if (!silent) {
                    emitMessage("Koneksi server terputus: $readable")
                }
            }
        }
    }

    fun saveHostingServerSettings(
        baseUrl: String,
        clientKey: String,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.saveServerConnectionSettings(baseUrl, clientKey)
            val normalized = PrivateApiClient.normalizeBaseUrl(baseUrl)
            emitMessage("Pengaturan Server ($normalized) disimpan.")
            onDone()
        }
    }

    fun testServerConnectionInline(
        serverUrl: String,
        clientKey: String,
        onSuccess: (latencyMs: Long, normalizedUrl: String) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            val normalized = PrivateApiClient.normalizeBaseUrl(serverUrl)
            val cleanKey = PrivateApiClient.sanitizeClientKey(clientKey)
            repository.saveServerConnectionSettings(normalized, cleanKey)
            if (!networkMonitor.isCurrentlyOnline()) {
                val msg = SyncCoordinator.NETWORK_CHECK_INFO_MESSAGE
                _serverConnectionStatus.value = ServerConnectionStatus.Disconnected(
                    url = normalized,
                    reason = msg,
                    hasSavedCredentials = sessionPrefs.getAuthToken().isNotBlank()
                )
                onError(msg)
                return@launch
            }
            _serverConnectionStatus.value = ServerConnectionStatus.Checking(normalized)
            val res = repository.testHostingServerConnection(normalized, cleanKey)
            res.onSuccess { latency ->
                _serverConnectionStatus.value = ServerConnectionStatus.ValidConnected(
                    url = normalized,
                    checkedAt = Formatters.currentTime()
                )
                onSuccess(latency, normalized)
            }.onFailure { err ->
                val readable = PrivateApiClient.extractReadableError(err)
                _serverConnectionStatus.value = ServerConnectionStatus.Disconnected(
                    url = normalized,
                    reason = readable,
                    hasSavedCredentials = sessionPrefs.getAuthToken().isNotBlank()
                )
                onError(readable)
            }
        }
    }

    fun connectHostingServer(
        rawBaseUrl: String = PrivateApiClient.resolveDefaultBaseUrl(),
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menghubungkan ke server hosting..."
            val res = repository.connectPrivateHosting(
                rawBaseUrl = rawBaseUrl,
                connectionLabel = currentUser.value?.email.orEmpty().ifBlank { "owner@kasirku.app" }
            ) { step ->
                _busyMessage.value = step
            }
            _isBusy.value = false
            res.onSuccess { sess ->
                val resolvedUrl = sess.apiBaseUrl.ifBlank { PrivateApiClient.normalizeBaseUrl(rawBaseUrl) }
                SyncCoordinator.ensurePeriodicBackgroundSync(context)
                SyncCoordinator.ensureDailyKeepAlivePing(context)
                _serverConnectionStatus.value = ServerConnectionStatus.ValidConnected(
                    url = resolvedUrl,
                    checkedAt = Formatters.currentTime()
                )
                emitMessage("Berhasil terhubung ke server hosting ($resolvedUrl)!")
                onSuccess()
            }.onFailure { err ->
                val readable = PrivateApiClient.extractReadableError(err)
                _serverConnectionStatus.value = ServerConnectionStatus.Disconnected(
                    url = PrivateApiClient.normalizeBaseUrl(rawBaseUrl),
                    reason = readable,
                    hasSavedCredentials = sessionPrefs.getAuthToken().isNotBlank()
                )
                emitMessage("Gagal menghubungkan ke server hosting: $readable")
            }
        }
    }

    fun syncDatabase() {
        if (!sessionState.value.isCloudDatabase) {
            emitMessage("Login atau hubungkan ke server hosting terlebih dahulu.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyinkronkan data dengan server hosting..."
            SyncCoordinator.clearUnavailableOptionalTablesCache()
            val res = SyncCoordinator.runSyncInternal(context, forceFullReconcile = true)
            _isBusy.value = false
            res.onSuccess { synced ->
                val msg = if (synced > 0) {
                    "Sinkronisasi server berhasil ($synced perubahan diperbarui)."
                } else {
                    "Data sudah sinkron dengan server hosting."
                }
                emitMessage(msg)
            }.onFailure { err ->
                if (PrivateApiClient.isAccountPurgedError(err)) {
                    _accountPurgedNotice.value = PrivateApiClient.extractReadableError(err)
                }
                // Hilangkan notifikasi pop-up gagal sinkronisasi; status bar menampilkan info koneksi internet.
            }
        }
    }

    fun syncPendingOfflineData() {
        if (!sessionState.value.isCloudDatabase) {
            emitMessage("Login atau hubungkan ke server hosting terlebih dahulu.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mengunggah data offline ke server hosting..."
            SyncCoordinator.clearUnavailableOptionalTablesCache()
            val res = SyncCoordinator.runSyncInternal(context)
            _isBusy.value = false
            res.onSuccess { count ->
                if (count > 0) {
                    emitMessage("$count perubahan offline berhasil disinkronkan ke server hosting.")
                } else {
                    emitMessage("Semua data sudah sinkron dengan server hosting.")
                }
            }.onFailure { err ->
                if (PrivateApiClient.isAccountPurgedError(err)) {
                    _accountPurgedNotice.value = PrivateApiClient.extractReadableError(err)
                }
                // Hilangkan notifikasi pop-up gagal sinkronisasi; status bar menampilkan info koneksi internet.
            }
        }
    }

    suspend fun resolveStartupDestination(): StartupDestination =
        repository.resolveStartupDestination()

    fun selectOwnerRole(onReady: (needsProfile: Boolean) -> Unit = {}) {
        viewModelScope.launch {
            sessionPrefs.setSelectedUserRole("OWNER")
            onReady(!sessionPrefs.isProfileSetupCompleted())
        }
    }

    fun selectKaryawanRole(onReady: () -> Unit = {}) {
        viewModelScope.launch {
            sessionPrefs.setSelectedUserRole("KARYAWAN")
            onReady()
        }
    }

    fun resetRoleSelection(onReady: () -> Unit = {}) {
        viewModelScope.launch {
            sessionPrefs.setSelectedUserRole("")
            onReady()
        }
    }

    fun enterLocalLimitedDatabase(onReady: (StartupDestination) -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyiapkan Kasir KU..."
            clearCart()
            _lastCompletedTransaction.value = null
            val res = repository.startLocalLimitedDatabase()
            _isBusy.value = false
            res.onSuccess { destination ->
                verifyServerConnection(silent = true)
                onReady(destination)
            }.onFailure { err ->
                emitMessage("Gagal menyiapkan aplikasi: ${err.message}")
            }
        }
    }

    fun login(
        username: String,
        password: String,
        onVerificationRequired: (email: String) -> Unit = {},
        onSuccess: (UserAccount) -> Unit
    ) {
        viewModelScope.launch {
            val cleanUser = username.trim()
            if (cleanUser.isBlank() || password.isBlank()) {
                emitMessage("Username dan kata sandi wajib diisi.")
                return@launch
            }

            var matched: UserAccount? = null
            var explicitServerAuthError: String? = null
            var unverifiedEmail: String? = null

            if (networkMonitor.isCurrentlyOnline()) {
                _isBusy.value = true
                _busyMessage.value = "Memverifikasi akun di server hosting..."
                val serverRes = repository.loginOnServer(cleanUser, password)
                _isBusy.value = false
                serverRes.onSuccess { authRes ->
                    matched = authRes.user
                }.onFailure { err ->
                    val apiErr = err as? PrivateApiException
                    if (apiErr != null && apiErr.statusCode in listOf(400, 401, 403, 410, 422)) {
                        explicitServerAuthError = PrivateApiClient.extractReadableError(err)
                        if (PrivateApiClient.isVerificationRequiredError(err)) {
                            unverifiedEmail = PrivateApiClient.extractVerificationEmail(err)
                                .ifBlank { if ("@" in cleanUser) cleanUser else "" }
                        }
                    }
                }
            }

            if (explicitServerAuthError != null) {
                emitMessage(explicitServerAuthError)
                unverifiedEmail?.takeIf { it.isNotBlank() }?.let { onVerificationRequired(it) }
                return@launch
            }

            // Offline fallback against Room users cache
            if (matched == null) {
                var localUsers = users.value.ifEmpty {
                    withContext(Dispatchers.IO) {
                        db.kasirDao().getUsersOnce().map { it.toDomain() }
                    }
                }
                if (localUsers.isEmpty() && !sessionState.value.isCloudDatabase) {
                    repository.ensureActiveDatabaseSessionForAuth(seedDefaultOwnerIfEmpty = true)
                    localUsers = withContext(Dispatchers.IO) {
                        db.kasirDao().getUsersOnce().map { it.toDomain() }
                    }
                }
                val cleanPhone = PhoneNormalizer.normalize628(cleanUser)
                val normEmailInput = EmailNormalizer.normalizeStrict(cleanUser)
                matched = localUsers.firstOrNull { u ->
                    val matchesIdentifier = u.username.trim().equals(cleanUser, ignoreCase = true) ||
                        (u.email.isNotBlank() && (
                            u.email.trim().equals(cleanUser, ignoreCase = true) ||
                                (normEmailInput.isNotBlank() && EmailNormalizer.normalizeStrict(u.email) == normEmailInput)
                            )) ||
                        (cleanPhone.isNotBlank() && (
                            PhoneNormalizer.normalize628(u.noTelepon) == cleanPhone ||
                                PhoneNormalizer.normalize628(u.activeDevicePhone) == cleanPhone
                            ))
                    matchesIdentifier && u.password.isNotBlank() && u.password == password
                }
            }

            val authedUser = matched
            if (authedUser != null) {
                repository.ensureActiveDatabaseSessionForAuth(
                    defaultLabel = authedUser.nama.ifBlank { "Kasir KU" },
                    seedDefaultOwnerIfEmpty = false
                )
                sessionPrefs.setLoggedInUserId(authedUser.id, authedUser.role)
                sessionPrefs.setSelectedUserRole(if (authedUser.isOwner) "OWNER" else "KARYAWAN")
                if (!authedUser.isOwner) {
                    sessionPrefs.setProfileSetupCompleted(true)
                }
                logActivity(
                    category = "Login",
                    actionTitle = "Masuk Aplikasi",
                    description = "${authedUser.nama} (${authedUser.role}) login ke kasir",
                    actor = authedUser
                )
                if (sessionState.value.isCloudDatabase) {
                    SyncCoordinator.ensurePeriodicBackgroundSync(context)
                    SyncCoordinator.ensureDailyKeepAlivePing(context)
                    SyncCoordinator.triggerBackgroundSync(getApplication())
                }
                showWelcomeTopPopup(authedUser)
                onSuccess(authedUser)
            } else {
                emitMessage("Username, email, atau kata sandi tidak sesuai.")
            }
        }
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            clearCart()
            _lastCompletedTransaction.value = null
            _deviceAuthError.value = null
            dismissWelcomeTopPopup()
            repository.logoutDeviceSession()
            sessionPrefs.clearUserSession()
            onDone()
        }
    }

    fun disconnectDatabase(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memutuskan koneksi server cloud..."
            clearCart()
            _lastCompletedTransaction.value = null
            val res = repository.disconnectDatabase()
            if (res.isSuccess) {
                repository.startLocalLimitedDatabase()
            }
            _isBusy.value = false
            res.onSuccess {
                verifyServerConnection(silent = true)
                emitMessage("Koneksi server cloud diputuskan.")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal memutuskan koneksi server: ${err.message}")
            }
        }
    }

    // --- Cart & POS Operations ---

    fun effectiveDiscountedPrice(product: Product): Long {
        val discount = productDiscounts.value.firstOrNull { it.productId == product.id && it.active }
        return discount?.applyToPrice(product.hargaJual) ?: product.hargaJual
    }

    fun addToCart(product: Product) {
        if (!product.isUnlimitedStock && product.stok <= 0) {
            emitMessage("Stok ${product.namaProduk} habis!")
            return
        }
        val activeDiscount = productDiscounts.value.firstOrNull { it.productId == product.id && it.active }
        val diskonUnit = activeDiscount?.computeDiscountPerUnit(product.hargaJual) ?: 0L
        val finalUnitPrice = (product.hargaJual - diskonUnit).coerceAtLeast(0L)

        val current = _cart.value.toMutableList()
        val idx = current.indexOfFirst { it.productId == product.id }
        if (idx >= 0) {
            val item = current[idx]
            if (!product.isUnlimitedStock && item.qty >= product.stok) {
                emitMessage("Stok ${product.namaProduk} hanya tersisa ${product.stok}.")
                return
            }
            current[idx] = item.copy(
                qty = item.qty + 1,
                hargaJual = finalUnitPrice,
                hargaAsli = product.hargaJual,
                diskonPerUnit = diskonUnit
            )
        } else {
            current.add(
                CartItem(
                    productId = product.id,
                    kodeBarcode = product.kodeBarcode,
                    namaProduk = product.namaProduk,
                    hargaJual = finalUnitPrice,
                    qty = 1,
                    satuan = product.satuan,
                    fotoUrl = product.fotoUrl,
                    hargaAsli = product.hargaJual,
                    diskonPerUnit = diskonUnit
                )
            )
        }
        _cart.value = current
    }

    fun incrementCartItem(productId: String) {
        val product = products.value.firstOrNull { it.id == productId }
        val current = _cart.value.toMutableList()
        val idx = current.indexOfFirst { it.productId == productId }
        if (idx >= 0) {
            val item = current[idx]
            val isUnlimited = product?.isUnlimitedStock == true
            val maxStock = if (isUnlimited) Int.MAX_VALUE else (product?.stok ?: Int.MAX_VALUE)
            if (!isUnlimited && item.qty >= maxStock) {
                emitMessage("Stok maksimal tercapai ($maxStock).")
                return
            }
            current[idx] = item.copy(qty = item.qty + 1)
            _cart.value = current
        }
    }

    fun decrementCartItem(productId: String) {
        val current = _cart.value.toMutableList()
        val idx = current.indexOfFirst { it.productId == productId }
        if (idx >= 0) {
            val item = current[idx]
            if (item.qty <= 1) {
                current.removeAt(idx)
            } else {
                current[idx] = item.copy(qty = item.qty - 1)
            }
            _cart.value = current
        }
    }

    fun removeCartItem(productId: String) {
        _cart.value = _cart.value.filterNot { it.productId == productId }
    }

    fun addCustomProductToCart(
        name: String,
        price: Long,
        qty: Int = 1,
        unit: String = ""
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            emitMessage("Nama produk custom wajib diisi.")
            return
        }
        if (price < 0L) {
            emitMessage("Harga produk custom tidak boleh kurang dari Rp 0.")
            return
        }
        val safeQty = qty.coerceAtLeast(1)
        val safeUnit = unit.trim()
        val customId = Formatters.generateId("CUSTOM")
        val current = _cart.value.toMutableList()
        current.add(
            CartItem(
                productId = customId,
                kodeBarcode = "CUSTOM",
                namaProduk = cleanName,
                hargaJual = price,
                qty = safeQty,
                satuan = safeUnit,
                fotoUrl = "",
                hargaAsli = price,
                diskonPerUnit = 0L,
                catatanKhusus = "Produk Custom"
            )
        )
        _cart.value = current
        viewModelScope.launch {
            repository.recordCustomItemHistory(cleanName, safeUnit, price)
        }
        emitMessage("Produk custom '$cleanName' ditambahkan ke keranjang.")
    }

    fun updateCartItem(
        productId: String,
        name: String,
        price: Long,
        qty: Int,
        unit: String
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            emitMessage("Nama produk tidak boleh kosong.")
            return
        }
        if (qty <= 0) {
            removeCartItem(productId)
            return
        }
        if (price < 0L) {
            emitMessage("Harga produk tidak boleh negatif.")
            return
        }
        val cleanUnit = unit.trim()
        val current = _cart.value.toMutableList()
        val idx = current.indexOfFirst { it.productId == productId }
        if (idx >= 0) {
            val prev = current[idx]
            current[idx] = prev.copy(
                namaProduk = cleanName,
                hargaJual = price,
                hargaAsli = price,
                diskonPerUnit = 0L,
                qty = qty,
                satuan = cleanUnit
            )
            _cart.value = current
            emitMessage("Item '$cleanName' diperbarui.")
        }
    }

    fun clearCart() {
        pendingDraftTrxId = null
        _cart.value = emptyList()
    }

    fun scanBarcodeAddToCart(code: String): Product? {
        val trimmed = code.trim()
        val match = products.value.firstOrNull {
            it.kodeBarcode.equals(trimmed, ignoreCase = true) || it.id.equals(trimmed, ignoreCase = true)
        }
        if (match != null) {
            addToCart(match)
            emitMessage("Ditambahkan: ${match.namaProduk}")
        } else {
            emitMessage("Produk dengan kode '$trimmed' tidak ditemukan.")
        }
        return match
    }

    fun saveProductDiscount(
        product: Product,
        discountType: String,
        discountValue: Long,
        active: Boolean = true,
        onDone: () -> Unit = {}
    ) {
        if (discountValue <= 0L) {
            emitMessage("Nilai diskon harus lebih dari 0.")
            return
        }
        val safeVal = if (discountType == ProductDiscount.TYPE_PERCENT) {
            discountValue.coerceIn(1L, 100L)
        } else {
            discountValue.coerceIn(1L, product.hargaJual.coerceAtLeast(1L))
        }
        viewModelScope.launch {
            val discount = ProductDiscount(
                productId = product.id,
                productName = product.namaProduk,
                discountType = discountType,
                discountValue = safeVal,
                active = active,
                updatedAtMs = System.currentTimeMillis()
            )
            val res = repository.upsertProductDiscount(discount)
            res.onSuccess {
                logActivity(
                    category = "Diskon",
                    actionTitle = "Atur Diskon Produk",
                    description = "${product.namaProduk} (${if (discountType == ProductDiscount.TYPE_PERCENT) "$safeVal%" else Formatters.rupiah(safeVal)})"
                )
                emitMessage("Diskon '${product.namaProduk}' tersimpan!")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal menyimpan diskon: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun toggleProductDiscount(discount: ProductDiscount, active: Boolean) {
        viewModelScope.launch {
            repository.upsertProductDiscount(
                discount.copy(active = active, updatedAtMs = System.currentTimeMillis())
            ).onSuccess {
                emitMessage(if (active) "Diskon '${discount.productName}' diaktifkan." else "Diskon '${discount.productName}' dinonaktifkan.")
            }
        }
    }

    fun deleteProductDiscount(discount: ProductDiscount) {
        viewModelScope.launch {
            repository.deleteProductDiscount(discount.productId).onSuccess {
                logActivity("Diskon", "Hapus Diskon Produk", discount.productName)
                emitMessage("Diskon '${discount.productName}' dihapus.")
            }
        }
    }

    private fun normalizeAndValidateSplits(
        splitPayments: List<SplitPaymentPart>,
        total: Long
    ): Result<List<SplitPaymentPart>> {
        if (splitPayments.size < 2) {
            return Result.failure(IllegalArgumentException("Minimal 2 orang untuk bayar terpisah dalam 1 struk."))
        }
        val cleaned = splitPayments.mapIndexed { idx, part ->
            val method = if (part.method.equals("Non-Tunai", ignoreCase = true)) "Non-Tunai" else "Tunai"
            val computedAmount = if (part.items.isNotEmpty()) {
                part.items.sumOf { it.subtotal }
            } else {
                part.amount.coerceAtLeast(0L)
            }
            val paid = if (method == "Non-Tunai" && part.paid < computedAmount) computedAmount else part.paid
            SplitPaymentPart(
                payerName = part.payerName.trim().ifBlank { "Pemesan ${idx + 1}" },
                method = method,
                amount = computedAmount,
                paid = paid.coerceAtLeast(0L),
                change = (paid - computedAmount).coerceAtLeast(0L),
                note = part.note.trim(),
                items = part.items
            )
        }
        if (cleaned.any { it.amount <= 0L }) {
            return Result.failure(IllegalArgumentException("Setiap orang harus memiliki minimal 1 barang dengan nominal > Rp 0."))
        }
        val allocated = cleaned.sumOf { it.amount }
        if (allocated != total) {
            return Result.failure(
                IllegalArgumentException(
                    "Total pembagian barang (${Formatters.rupiah(allocated)}) harus sama dengan total keranjang (${Formatters.rupiah(total)})."
                )
            )
        }
        val underpaid = cleaned.firstOrNull { it.paid < it.amount }
        if (underpaid != null) {
            return Result.failure(
                IllegalArgumentException("Uang pembayaran ${underpaid.payerName} kurang dari tagihannya (${Formatters.rupiah(underpaid.amount)}).")
            )
        }
        return Result.success(cleaned)
    }

    fun checkoutRevampedSplitBill(
        input: SplitBillCalculationInput,
        customerName: String,
        customerPhone: String,
        customerNote: String = "",
        onSuccess: (TransactionRecord) -> Unit
    ) {
        if (_isBusy.value) return
        viewModelScope.launch {
            val liveStockMap = products.value.associate { it.id to it.stok }
            val calcResult = SplitBillCalculator.calculate(
                input = input.copy(productStockById = liveStockMap),
                validatePayment = true
            )
            if (calcResult.isFailure) {
                emitMessage(calcResult.exceptionOrNull()?.message ?: "Data bayar terpisah tidak valid.")
                return@launch
            }
            val calc = calcResult.getOrThrow()

            _isBusy.value = true
            _busyMessage.value = "Menyimpan transaksi bayar terpisah (1 struk)..."
            val (cashierName, cashierRole) = resolveActiveCashierNameAndRole()
            val metodeBayarLabel = if (calc.paymentMode == SplitPaymentMode.SINGLE) {
                input.singlePaymentMethod.ifBlank { "Tunai" }
            } else {
                val distinctMethods = calc.splitPaymentParts.map { it.method }.distinct()
                if (distinctMethods.size == 1) distinctMethods.first() else "Split (${calc.allocations.size} Org)"
            }
            val totalDiscount = (calc.productDiscountTotal + calc.orderDiscount).coerceAtLeast(0L)

            val matchedCustomer = customers.value.firstOrNull { c ->
                (customerPhone.isNotBlank() && c.noTelepon.equals(customerPhone.trim(), ignoreCase = true)) ||
                    (customerName.isNotBlank() && c.nama.equals(customerName.trim(), ignoreCase = true))
            }
            val lCfg = loyaltyConfig.value
            val tier = if (matchedCustomer != null) {
                LoyaltyCalculator.resolveMemberTier(matchedCustomer.totalBelanja, matchedCustomer.tierOverride, lCfg)
            } else MemberTier.REGULER
            val earnedPts = if (lCfg.enabled && (matchedCustomer != null || customerName.isNotBlank())) {
                LoyaltyCalculator.computeEarnedPoints(calc.grandTotal, tier, lCfg)
            } else 0

            val trxId = resolveOrCreateDraftTrxId()
            _busyMessage.value = "Memverifikasi Rol Transaksi..."
            if (tryConsumeRollBeforeCompletion(trxId, "Penjualan Split #${trxId.takeLast(8)}") == null) {
                return@launch
            }
            _busyMessage.value = "Menyimpan transaksi bayar terpisah (1 struk)..."
            val trx = TransactionRecord(
                idTransaksi = trxId,
                tanggal = Formatters.todayDate(),
                waktu = Formatters.currentTime(),
                kasir = cashierName,
                metodePesanan = "Bayar Terpisah (1 Struk)",
                metodeBayar = metodeBayarLabel,
                totalHarga = calc.grandTotal,
                bayar = calc.totalPaid,
                kembalian = calc.totalChange,
                status = "Selesai",
                customerId = matchedCustomer?.id,
                detailItemJson = TransactionRecord.encodeDetailJson(
                    items = calc.consolidatedCartItems,
                    customerName = customerName,
                    customerPhone = customerPhone,
                    splitPayments = calc.splitPaymentParts,
                    totalDiscountOverride = totalDiscount,
                    splitPaymentMode = calc.paymentMode.code,
                    splitOrderDiscount = calc.orderDiscount,
                    splitServiceFee = calc.serviceFee,
                    splitTaxAmount = calc.taxAmount,
                    splitTaxPercent = calc.taxPercent,
                    splitServiceLabel = storeSettings.value.serviceFeeName.ifBlank { "Biaya Layanan" },
                    splitTaxLabel = storeSettings.value.taxName.ifBlank { "Pajak" },
                    customerNote = customerNote,
                    memberTierName = if (matchedCustomer != null && lCfg.enabled) tier.label else "",
                    pointsEarned = earnedPts,
                    kasirRole = cashierRole
                )
            )
            val res = repository.saveTransaction(
                transaction = trx,
                deductStock = true,
                saveNewCustomer = false,
                pointsEarned = earnedPts
            )
            _isBusy.value = false
            res.onSuccess {
                clearCart()
                _lastCompletedTransaction.value = trx
                logActivity(
                    category = "Transaksi",
                    actionTitle = "Bayar Terpisah (1 Struk)",
                    description = "${calc.allocations.size} pemesan (${calc.paymentMode.label}) • Total ${Formatters.rupiah(trx.totalHarga)}"
                )
                onSuccess(trx)
            }.onFailure {
                emitMessage("Gagal menyimpan transaksi: ${PrivateApiClient.extractReadableError(it)}")
            }
        }
    }

    fun checkoutItemSplitOrder(
        customerName: String,
        customerPhone: String,
        splitParts: List<SplitPaymentPart>,
        onSuccess: (TransactionRecord) -> Unit
    ) {
        val items = _cart.value
        if (items.isEmpty()) {
            emitMessage("Keranjang masih kosong.")
            return
        }
        viewModelScope.launch {
            val total = items.sumOf { it.subtotal }
            // Verify every cart product quantity is 100% allocated across splitParts
            val cartQtyById = items.groupBy { it.productId }.mapValues { (_, list) -> list.sumOf { it.qty } }
            val allocatedQtyById = splitParts.flatMap { it.items }
                .groupBy { it.productId }
                .mapValues { (_, list) -> list.sumOf { it.qty } }
            val mismatch = cartQtyById.any { (pid, qty) -> (allocatedQtyById[pid] ?: 0) != qty } ||
                allocatedQtyById.keys.any { it !in cartQtyById }
            if (mismatch) {
                emitMessage("Semua barang di keranjang harus dibagi habis ke setiap pembeli.")
                return@launch
            }

            val validated = normalizeAndValidateSplits(splitParts, total)
            if (validated.isFailure) {
                emitMessage(validated.exceptionOrNull()?.message ?: "Data bayar terpisah tidak valid.")
                return@launch
            }
            val cleanSplits = validated.getOrThrow()

            _isBusy.value = true
            _busyMessage.value = "Menyimpan transaksi bayar terpisah..."
            val (cashierName, cashierRole) = resolveActiveCashierNameAndRole()
            val totalPaid = cleanSplits.sumOf { it.paid }
            val totalChange = cleanSplits.sumOf { it.change }

            val trxId = resolveOrCreateDraftTrxId()
            _busyMessage.value = "Memverifikasi Rol Transaksi..."
            if (tryConsumeRollBeforeCompletion(trxId, "Penjualan Split #${trxId.takeLast(8)}") == null) {
                return@launch
            }
            _busyMessage.value = "Menyimpan transaksi bayar terpisah..."
            val trx = TransactionRecord(
                idTransaksi = trxId,
                tanggal = Formatters.todayDate(),
                waktu = Formatters.currentTime(),
                kasir = cashierName,
                metodePesanan = "Bayar Terpisah (1 Struk)",
                metodeBayar = "Split (${cleanSplits.size} Org)",
                totalHarga = total,
                bayar = totalPaid,
                kembalian = totalChange,
                status = "Selesai",
                detailItemJson = TransactionRecord.encodeDetailJson(
                    items = items,
                    customerName = customerName,
                    customerPhone = customerPhone,
                    splitPayments = cleanSplits,
                    kasirRole = cashierRole
                )
            )
            val res = repository.saveTransaction(
                transaction = trx,
                deductStock = true,
                saveNewCustomer = false
            )
            _isBusy.value = false
            res.onSuccess {
                clearCart()
                _lastCompletedTransaction.value = trx
                logActivity(
                    category = "Transaksi",
                    actionTitle = "Bayar Terpisah (1 Struk)",
                    description = "${cleanSplits.size} orang • Total ${Formatters.rupiah(trx.totalHarga)}"
                )
                onSuccess(trx)
            }.onFailure {
                emitMessage("Gagal menyimpan transaksi: ${PrivateApiClient.extractReadableError(it)}")
            }
        }
    }

    private fun resolveActiveCashierNameAndRole(): Pair<String, String> {
        val activeUser = currentUser.value
        val sessionRole = sessionState.value.loggedInUserRole
        val isAdmin = activeUser?.isOwner == true ||
            sessionRole.equals("Admin", ignoreCase = true) ||
            sessionRole.equals("Owner", ignoreCase = true)
        val roleLabel = if (isAdmin) "Admin" else "Karyawan"
        val name = activeUser?.nama?.trim()?.takeIf { it.isNotBlank() }
            ?: activeUser?.username?.trim()?.takeIf { it.isNotBlank() }
            ?: roleLabel
        return name to roleLabel
    }

    fun checkoutOrder(
        mode: PaymentOrderMode,
        paymentMethod: String,
        paidAmount: Long,
        customerName: String,
        customerPhone: String = "",
        customerNote: String = "",
        saveNewCustomer: Boolean = false,
        mergeOrderIds: Set<String>,
        splitPayments: List<SplitPaymentPart> = emptyList(),
        specialPriceLabel: String = "",
        customCartItems: List<CartItem>? = null,
        specialSettlementStatus: String = "Selesai",
        voucherCode: String = "",
        useMemberTierDiscount: Boolean = true,
        pointsToRedeem: Int = 0,
        useCreditBalance: Boolean = false,
        dpAmount: Long = 0L,
        autoSettleFullDp: Boolean = false,
        onSuccess: (TransactionRecord) -> Unit
    ) {
        val items = (customCartItems ?: _cart.value)
        if (items.isEmpty() && mode != PaymentOrderMode.GABUNGKAN_PESANAN) {
            emitMessage("Keranjang masih kosong.")
            return
        }

        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan transaksi..."
            val (cashierName, cashierRole) = resolveActiveCashierNameAndRole()
            val lCfg = loyaltyConfig.value
            val cleanCustName = customerName.trim()
            val cleanCustPhone = customerPhone.trim()
            val matchedCustomer = customers.value.firstOrNull { c ->
                (cleanCustPhone.isNotBlank() && c.noTelepon.equals(cleanCustPhone, ignoreCase = true)) ||
                    (cleanCustName.isNotBlank() && c.nama.equals(cleanCustName, ignoreCase = true))
            }
            val memberTier = if (matchedCustomer != null) {
                LoyaltyCalculator.resolveMemberTier(matchedCustomer.totalBelanja, matchedCustomer.tierOverride, lCfg)
            } else {
                MemberTier.REGULER
            }

            if (mode == PaymentOrderMode.GABUNGKAN_PESANAN) {
                if (mergeOrderIds.isEmpty()) {
                    _isBusy.value = false
                    emitMessage("Pilih minimal 1 pesanan yang ingin digabungkan.")
                    return@launch
                }
                val selectedOrders = transactions.value.filter { it.idTransaksi in mergeOrderIds }
                val combinedMap = linkedMapOf<String, CartItem>()
                (selectedOrders.flatMap { it.parseItems() } + items).forEach { ci ->
                    val prev = combinedMap[ci.productId]
                    combinedMap[ci.productId] = if (prev == null) ci else prev.copy(qty = prev.qty + ci.qty)
                }
                val combinedItems = combinedMap.values.toList()
                val rawSubtotal = combinedItems.sumOf { it.subtotal }
                val adj = storeSettings.value.computeOrderAdjustments(rawSubtotal)
                val total = adj.grandTotal
                val labelCustomer = customerName.ifBlank {
                    selectedOrders.mapNotNull { it.parseCustomerName().takeIf(String::isNotBlank) }
                        .distinct().joinToString(" + ").ifBlank { "Pesanan Gabungan" }
                }
                val mergedId = Formatters.generateId("TRX")
                val mergedTrx = TransactionRecord(
                    idTransaksi = mergedId,
                    tanggal = Formatters.todayDate(),
                    waktu = Formatters.currentTime(),
                    kasir = cashierName,
                    metodePesanan = mode.label,
                    metodeBayar = "-",
                    totalHarga = total,
                    bayar = 0L,
                    kembalian = 0L,
                    status = "Pending",
                    detailItemJson = TransactionRecord.encodeDetailJson(
                        items = combinedItems,
                        customerName = labelCustomer,
                        customerPhone = customerPhone,
                        splitServiceFee = adj.serviceFee,
                        splitTaxAmount = adj.taxAmount,
                        splitTaxPercent = adj.taxPercent,
                        splitServiceLabel = adj.serviceLabel,
                        splitTaxLabel = adj.taxLabel,
                        customerNote = customerNote,
                        kasirRole = cashierRole
                    )
                )
                val updatedOld = selectedOrders.map { it.copy(status = "Digabung") }
                repository.updateTransactionsBatch(updatedOld)
                val res = repository.saveTransaction(
                    transaction = mergedTrx,
                    deductStock = items.isNotEmpty(),
                    saveNewCustomer = saveNewCustomer
                )
                _isBusy.value = false
                res.onSuccess {
                    clearCart()
                    _lastCompletedTransaction.value = mergedTrx
                    logActivity("Pesanan", "Gabung Pesanan", "Gabung ${selectedOrders.size} pesanan • Total ${Formatters.rupiah(total)}")
                    onSuccess(mergedTrx)
                }.onFailure { emitMessage("Gagal menyimpan: ${PrivateApiClient.extractReadableError(it)}") }
                return@launch
            }

            val rawSubtotal = items.sumOf { it.subtotal }
            val memberTierDiscount = if (
                mode != PaymentOrderMode.HARGA_KHUSUS &&
                lCfg.enabled &&
                matchedCustomer != null &&
                useMemberTierDiscount
            ) {
                LoyaltyCalculator.computeMemberTierDiscount(rawSubtotal, memberTier, lCfg)
            } else 0L
            val afterTier = (rawSubtotal - memberTierDiscount).coerceAtLeast(0L)

            val normalizedVoucherCode = voucherCode.trim().uppercase()
            var appliedVoucherCode = ""
            var voucherDiscount = 0L
            if (normalizedVoucherCode.isNotBlank() && mode != PaymentOrderMode.HARGA_KHUSUS) {
                val matchedVoucher = promoVouchers.value.firstOrNull {
                    it.normalizedCode == normalizedVoucherCode
                }
                if (matchedVoucher == null) {
                    _isBusy.value = false
                    emitMessage("Kode voucher '$normalizedVoucherCode' tidak ditemukan.")
                    return@launch
                }
                val vRes = LoyaltyCalculator.validateAndComputeVoucher(
                    voucher = matchedVoucher,
                    subtotal = afterTier,
                    customerTier = memberTier,
                    todayIso = Formatters.todayDate()
                )
                if (!vRes.valid) {
                    _isBusy.value = false
                    emitMessage(vRes.errorMessage)
                    return@launch
                }
                appliedVoucherCode = matchedVoucher.normalizedCode
                voucherDiscount = vRes.discountAmount
            }
            val afterVoucher = (afterTier - voucherDiscount).coerceAtLeast(0L)

            val (actualPointsRedeemed, pointsDiscount) = if (
                matchedCustomer != null && pointsToRedeem > 0 && mode != PaymentOrderMode.HARGA_KHUSUS
            ) {
                LoyaltyCalculator.computePointRedemption(
                    requestedPoints = pointsToRedeem,
                    availablePoints = matchedCustomer.loyaltyPoints,
                    maxDiscountableRp = afterVoucher,
                    config = lCfg
                )
            } else {
                0 to 0L
            }

            val netSubtotalAfterPromos = (afterVoucher - pointsDiscount).coerceAtLeast(0L)
            val adj = storeSettings.value.computeOrderAdjustments(netSubtotalAfterPromos)
            val creditUsed = if (
                useCreditBalance &&
                matchedCustomer != null &&
                matchedCustomer.creditBalance > 0L &&
                (mode == PaymentOrderMode.BAYAR_LANGSUNG ||
                    (mode == PaymentOrderMode.HARGA_KHUSUS && specialSettlementStatus.equals("Selesai", ignoreCase = true)))
            ) {
                minOf(matchedCustomer.creditBalance, adj.grandTotal)
            } else 0L

            val total = (adj.grandTotal - creditUsed).coerceAtLeast(0L)
            var cleanSplits: List<SplitPaymentPart> = emptyList()
            val (status, bayarVal, kembalianVal, methodVal) = when (mode) {
                PaymentOrderMode.BAYAR_LANGSUNG -> {
                    if (splitPayments.isNotEmpty()) {
                        val validated = normalizeAndValidateSplits(splitPayments, total)
                        if (validated.isFailure) {
                            _isBusy.value = false
                            emitMessage(validated.exceptionOrNull()?.message ?: "Data bayar terpisah tidak valid.")
                            return@launch
                        }
                        cleanSplits = validated.getOrThrow()
                        val totalPaid = cleanSplits.sumOf { it.paid }
                        val totalChange = cleanSplits.sumOf { it.change }
                        Quad("Selesai", totalPaid, totalChange, "Split (${cleanSplits.size} Org)")
                    } else {
                        val paid = if (paymentMethod == "Non-Tunai" && paidAmount < total) total else paidAmount
                        if (paid < total) {
                            _isBusy.value = false
                            emitMessage("Nominal pembayaran kurang dari total belanja.")
                            return@launch
                        }
                        Quad("Selesai", paid, (paid - total).coerceAtLeast(0L), if (total == 0L && creditUsed > 0L) "Saldo Kredit" else paymentMethod)
                    }
                }
                PaymentOrderMode.HARGA_KHUSUS -> {
                    when {
                        specialSettlementStatus.equals("Hutang", ignoreCase = true) -> Quad("Hutang", 0L, 0L, "-")
                        specialSettlementStatus.equals("Pending", ignoreCase = true) -> Quad("Pending", 0L, 0L, "-")
                        else -> {
                            val paid = if (paymentMethod == "Non-Tunai" && paidAmount < total) total else paidAmount
                            if (paid < total) {
                                _isBusy.value = false
                                emitMessage("Nominal pembayaran kurang dari total harga khusus.")
                                return@launch
                            }
                            Quad("Selesai", paid, (paid - total).coerceAtLeast(0L), paymentMethod)
                        }
                    }
                }
                PaymentOrderMode.HUTANG -> Quad("Hutang", 0L, 0L, "-")
                PaymentOrderMode.BUAT_PESANAN -> {
                    val cleanDp = dpAmount.coerceAtLeast(0L)
                    if (cleanDp >= total && autoSettleFullDp) {
                        val dpMethod = if (paymentMethod == "Non-Tunai") "Non-Tunai" else paymentMethod.ifBlank { "Tunai" }
                        Quad("Selesai", cleanDp, (cleanDp - total).coerceAtLeast(0L), dpMethod)
                    } else {
                        val cappedDp = cleanDp.coerceIn(0L, total)
                        val dpMethod = if (cappedDp > 0L) paymentMethod.ifBlank { "Tunai" } else "-"
                        Quad("Pending", cappedDp, 0L, dpMethod)
                    }
                }
                PaymentOrderMode.GABUNGKAN_PESANAN -> Quad("Pending", 0L, 0L, "-")
            }

            val pointsEarned = if (
                lCfg.enabled &&
                status == "Selesai" &&
                (matchedCustomer != null || (saveNewCustomer && (cleanCustName.isNotBlank() || cleanCustPhone.isNotBlank())))
            ) {
                LoyaltyCalculator.computeEarnedPoints(total, memberTier, lCfg)
            } else 0

            val metodeLabel = if (mode == PaymentOrderMode.HARGA_KHUSUS) {
                if (specialPriceLabel.isNotBlank()) "Harga Khusus (${specialPriceLabel.trim()})" else "Harga Khusus"
            } else {
                mode.label
            }
            val trxId = resolveOrCreateDraftTrxId()
            if (status == "Selesai") {
                _busyMessage.value = "Memverifikasi Rol Transaksi..."
                if (tryConsumeRollBeforeCompletion(trxId, "Penjualan #${trxId.takeLast(8)}") == null) {
                    return@launch
                }
                _busyMessage.value = "Menyimpan transaksi..."
            }
            val trx = TransactionRecord(
                idTransaksi = trxId,
                tanggal = Formatters.todayDate(),
                waktu = Formatters.currentTime(),
                kasir = cashierName,
                metodePesanan = metodeLabel,
                metodeBayar = methodVal,
                totalHarga = total,
                bayar = bayarVal,
                kembalian = kembalianVal,
                status = status,
                customerId = matchedCustomer?.id,
                detailItemJson = TransactionRecord.encodeDetailJson(
                    items = items,
                    customerName = customerName,
                    customerPhone = customerPhone,
                    splitPayments = cleanSplits,
                    specialPriceLabel = if (mode == PaymentOrderMode.HARGA_KHUSUS) {
                        specialPriceLabel.ifBlank { "Khusus" }
                    } else "",
                    splitServiceFee = adj.serviceFee,
                    splitTaxAmount = adj.taxAmount,
                    splitTaxPercent = adj.taxPercent,
                    splitServiceLabel = adj.serviceLabel,
                    splitTaxLabel = adj.taxLabel,
                    customerNote = customerNote,
                    voucherCode = appliedVoucherCode,
                    voucherDiscount = voucherDiscount,
                    memberTierName = if (matchedCustomer != null && lCfg.enabled) memberTier.label else "",
                    memberTierDiscount = memberTierDiscount,
                    pointsEarned = pointsEarned,
                    pointsRedeemed = actualPointsRedeemed,
                    pointsDiscount = pointsDiscount,
                    creditUsed = creditUsed,
                    kasirRole = cashierRole
                )
            )
            val res = repository.saveTransaction(
                transaction = trx,
                deductStock = true,
                saveNewCustomer = saveNewCustomer,
                appliedVoucherCode = appliedVoucherCode,
                pointsEarned = pointsEarned,
                pointsRedeemed = actualPointsRedeemed,
                creditUsed = creditUsed
            )
            _isBusy.value = false
            res.onSuccess {
                clearCart()
                _lastCompletedTransaction.value = trx
                val ptsNote = if (pointsEarned > 0) " • +$pointsEarned poin" else ""
                logActivity(
                    category = if (status == "Selesai") "Transaksi" else "Pesanan",
                    actionTitle = "$metodeLabel ($status)",
                    description = "ID ${trx.idTransaksi.takeLast(6)} • Total ${Formatters.rupiah(trx.totalHarga)}$ptsNote"
                )
                onSuccess(trx)
            }.onFailure {
                emitMessage("Gagal menyimpan transaksi: ${PrivateApiClient.extractReadableError(it)}")
            }
        }
    }

    fun updateTransactionOwnerOnly(
        updated: TransactionRecord,
        onDone: () -> Unit = {}
    ) {
        if (currentUser.value?.isOwner != true) {
            emitMessage("Hanya Owner yang dapat mengedit transaksi/pesanan.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memperbarui transaksi..."
            val res = repository.updateTransactionsBatch(listOf(updated))
            _isBusy.value = false
            res.onSuccess {
                emitMessage("Data transaksi '${updated.idTransaksi}' diperbarui!")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal memperbarui transaksi: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun deleteTransactionsOwnerOnly(
        transactionIds: Set<String>,
        onDone: () -> Unit = {}
    ) {
        deleteHistoryEntriesOwnerOnly(transactionIds = transactionIds, cashFlowIds = emptySet(), onDone = onDone)
    }

    fun updateCashFlowOwnerOnly(
        updated: CashFlowRecord,
        onDone: () -> Unit = {}
    ) {
        if (currentUser.value?.isOwner != true) {
            emitMessage("Hanya Owner yang dapat mengedit catatan kas.")
            return
        }
        if (updated.nominal <= 0L) {
            emitMessage("Nominal kas harus lebih dari Rp 0.")
            return
        }
        viewModelScope.launch {
            val res = repository.updateCashFlow(updated)
            res.onSuccess {
                emitMessage("Catatan kas '${updated.idKas}' diperbarui!")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal memperbarui catatan kas: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun deleteHistoryEntriesOwnerOnly(
        transactionIds: Set<String>,
        cashFlowIds: Set<String>,
        onDone: () -> Unit = {}
    ) {
        if (currentUser.value?.isOwner != true) {
            emitMessage("Hanya Owner yang dapat menghapus riwayat transaksi & kas.")
            return
        }
        val totalCount = transactionIds.size + cashFlowIds.size
        if (totalCount == 0) {
            emitMessage("Pilih minimal 1 item untuk dihapus.")
            return
        }
        viewModelScope.launch {
            val trxRes = if (transactionIds.isNotEmpty()) {
                repository.deleteTransactionsBatch(transactionIds)
            } else {
                Result.success(Unit)
            }
            val kasRes = if (cashFlowIds.isNotEmpty()) {
                repository.deleteCashFlowsBatch(cashFlowIds)
            } else {
                Result.success(Unit)
            }
            val firstFailure = trxRes.exceptionOrNull() ?: kasRes.exceptionOrNull()
            if (firstFailure == null) {
                emitMessage("$totalCount riwayat berhasil dihapus!")
                onDone()
            } else {
                emitMessage("Gagal menghapus riwayat: ${PrivateApiClient.extractReadableError(firstFailure)}")
            }
        }
    }

    fun updatePendingOrder(
        updated: TransactionRecord,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memperbarui pesanan..."
            val res = repository.updateTransactionsBatch(listOf(updated))
            _isBusy.value = false
            res.onSuccess {
                logActivity("Pesanan", "Ubah Pesanan", "${updated.idTransaksi.takeLast(6)} • Total ${Formatters.rupiah(updated.totalHarga)}")
                emitMessage("Data pesanan '${updated.idTransaksi}' diperbarui!")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal memperbarui pesanan: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun deletePendingOrders(
        transactionIds: Set<String>,
        onDone: () -> Unit = {}
    ) {
        if (transactionIds.isEmpty()) {
            emitMessage("Pilih minimal 1 pesanan untuk dihapus.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menghapus ${transactionIds.size} pesanan..."
            val res = repository.deleteTransactionsBatch(transactionIds)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Pesanan", "Hapus Pesanan", "Menghapus ${transactionIds.size} pesanan")
                emitMessage("${transactionIds.size} pesanan berhasil dihapus!")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal menghapus pesanan: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun settlePendingOrder(
        order: TransactionRecord,
        paymentMethod: String,
        paidAmount: Long,
        splitPayments: List<SplitPaymentPart> = emptyList(),
        onSuccess: (TransactionRecord) -> Unit
    ) {
        viewModelScope.launch {
            val total = order.totalHarga
            val priorDp = order.bayar.coerceIn(0L, total)
            val remainingDue = (total - priorDp).coerceAtLeast(0L)
            val splitMeta = order.parseSplitOrderMeta()
            val settled = if (splitPayments.isNotEmpty()) {
                val validated = normalizeAndValidateSplits(splitPayments, remainingDue)
                if (validated.isFailure) {
                    emitMessage(validated.exceptionOrNull()?.message ?: "Data bayar terpisah tidak valid.")
                    return@launch
                }
                val cleanSplits = validated.getOrThrow()
                val addPaid = cleanSplits.sumOf { it.paid }
                val totalChange = cleanSplits.sumOf { it.change }
                val totalPaid = priorDp + addPaid
                order.copy(
                    metodeBayar = "Split (${cleanSplits.size} Org)",
                    bayar = totalPaid,
                    kembalian = totalChange,
                    status = "Selesai",
                    detailItemJson = TransactionRecord.encodeDetailJson(
                        items = order.parseItems(),
                        customerName = order.parseCustomerName(),
                        customerPhone = order.parseCustomerPhone(),
                        splitPayments = cleanSplits,
                        specialPriceLabel = order.parseSpecialPriceLabel(),
                        splitPaymentMode = splitMeta.paymentMode,
                        splitOrderDiscount = splitMeta.orderDiscount,
                        splitServiceFee = splitMeta.serviceFee,
                        splitTaxAmount = splitMeta.taxAmount,
                        splitTaxPercent = splitMeta.taxPercent,
                        splitServiceLabel = splitMeta.serviceLabel,
                        splitTaxLabel = splitMeta.taxLabel,
                        customerNote = order.parseCustomerNote(),
                        voucherCode = order.parseVoucherCode(),
                        voucherDiscount = order.parseVoucherDiscount(),
                        memberTierName = order.parseMemberTierName(),
                        memberTierDiscount = order.parseMemberTierDiscount(),
                        pointsEarned = order.parsePointsEarned(),
                        pointsRedeemed = order.parsePointsRedeemed(),
                        pointsDiscount = order.parsePointsDiscount(),
                        creditUsed = order.parseCreditUsed(),
                        kasirRole = order.parseKasirRole().ifBlank { resolveActiveCashierNameAndRole().second }
                    )
                )
            } else {
                val addPay = if (paymentMethod == "Non-Tunai" && paidAmount < remainingDue) remainingDue else paidAmount
                if (addPay < remainingDue) {
                    emitMessage("Nominal pembayaran kurang dari sisa tagihan pesanan.")
                    return@launch
                }
                val totalPaid = priorDp + addPay
                order.copy(
                    metodeBayar = paymentMethod,
                    bayar = totalPaid,
                    kembalian = (totalPaid - total).coerceAtLeast(0L),
                    status = "Selesai"
                )
            }
            _isBusy.value = true
            _busyMessage.value = "Memverifikasi Rol Transaksi..."
            if (tryConsumeRollBeforeCompletion(order.idTransaksi, "Pelunasan #${order.idTransaksi.takeLast(8)}") == null) {
                return@launch
            }
            _busyMessage.value = "Menyelesaikan pembayaran pesanan..."
            val res = repository.updateTransactionsBatch(listOf(settled))
            _isBusy.value = false
            res.onSuccess {
                _lastCompletedTransaction.value = settled
                logActivity("Pesanan", "Pelunasan Pesanan", "${order.idTransaksi.takeLast(6)} • ${settled.metodeBayar} ${Formatters.rupiah(total)}")
                emitMessage("Pesanan ${order.idTransaksi} lunas!")
                onSuccess(settled)
            }.onFailure { emitMessage("Gagal melunasi pesanan: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun mergePendingOrdersOnly(orderIds: Set<String>) {
        if (orderIds.size < 2) {
            emitMessage("Pilih minimal 2 pesanan untuk digabungkan.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menggabungkan pesanan..."
            val selected = transactions.value.filter { it.idTransaksi in orderIds }
            val combinedMap = linkedMapOf<String, CartItem>()
            selected.flatMap { it.parseItems() }.forEach { ci ->
                val prev = combinedMap[ci.productId]
                combinedMap[ci.productId] = if (prev == null) ci else prev.copy(qty = prev.qty + ci.qty)
            }
            val items = combinedMap.values.toList()
            val total = items.sumOf { it.subtotal }
            val names = selected.mapNotNull { it.parseCustomerName().takeIf(String::isNotBlank) }
                .distinct().joinToString(" + ").ifBlank { "Gabungan Pesanan" }
            val (cashierName, cashierRole) = resolveActiveCashierNameAndRole()
            val merged = TransactionRecord(
                idTransaksi = Formatters.generateId("TRX"),
                tanggal = Formatters.todayDate(),
                waktu = Formatters.currentTime(),
                kasir = cashierName,
                metodePesanan = "Gabungkan Pesanan",
                metodeBayar = "-",
                totalHarga = total,
                bayar = 0L,
                kembalian = 0L,
                status = "Pending",
                detailItemJson = TransactionRecord.encodeDetailJson(
                    items = items,
                    customerName = names,
                    kasirRole = cashierRole
                )
            )
            val oldUpdated = selected.map { it.copy(status = "Digabung") }
            val res = repository.updateTransactionsBatch(oldUpdated + merged)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Pesanan", "Gabung Pesanan", "Menggabungkan ${selected.size} pesanan • Total ${Formatters.rupiah(total)}")
                emitMessage("${selected.size} pesanan berhasil digabungkan!")
            }
                .onFailure { emitMessage("Gagal menggabungkan pesanan: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    // --- Cash Flow & Reset Saldo ---

    fun addCashFlow(
        metode: String,
        nominal: Long,
        jenisTransaksi: String,
        tanggal: String,
        waktu: String,
        keterangan: String,
        onDone: () -> Unit
    ) {
        if (nominal <= 0L) {
            emitMessage("Nominal harus lebih dari Rp 0.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan arus kas..."
            val record = CashFlowRecord(
                idKas = Formatters.generateId("KAS"),
                tanggal = tanggal,
                waktu = waktu,
                jenisTransaksi = jenisTransaksi,
                metode = metode,
                nominal = nominal,
                keterangan = keterangan.ifBlank { "Kas $jenisTransaksi ($metode)" },
                inputOleh = currentUser.value?.nama?.ifBlank { currentUser.value?.username ?: "Pengguna" } ?: "Pengguna"
            )
            val res = repository.appendCashFlow(record)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Arus Kas", "Kas $jenisTransaksi", "$metode ${Formatters.rupiah(nominal)} • ${record.keterangan}")
                emitMessage("Catatan kas $jenisTransaksi berhasil disimpan!")
                onDone()
            }.onFailure { emitMessage("Gagal menyimpan kas: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun resetSaldoWithOwnerVerification(
        username: String,
        password: String,
        onSuccess: () -> Unit
    ) {
        val owner = users.value.firstOrNull { it.isOwner }
        if (owner == null || owner.username != username.trim() || owner.password != password) {
            emitMessage("Verifikasi gagal! Username atau kata sandi Owner salah.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mereset seluruh data transaksi & arus kas..."
            val res = repository.resetSaldo()
            _isBusy.value = false
            res.onSuccess {
                emitMessage("Saldo berhasil di-reset menjadi Rp 0.")
                onSuccess()
            }.onFailure { emitMessage("Gagal reset saldo: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    // --- Product CRUD & Excel Import ---

    fun saveProduct(
        existingId: String?,
        kodeBarcode: String,
        namaProduk: String,
        kategori: String,
        hargaBeli: Long,
        hargaJual: Long,
        stok: Int,
        satuan: String,
        fotoUrl: String,
        expiredDate: String = "",
        onDone: () -> Unit
    ) {
        if (namaProduk.isBlank()) {
            emitMessage("Nama produk wajib diisi.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan produk lokal..."
            val product = Product(
                id = existingId ?: Formatters.generateId("PRD"),
                kodeBarcode = kodeBarcode.ifBlank { Formatters.generateBarcodeNumber() },
                namaProduk = namaProduk.trim(),
                kategori = kategori.ifBlank { "Umum" }.trim(),
                hargaBeli = hargaBeli,
                hargaJual = hargaJual,
                stok = stok,
                satuan = satuan.ifBlank { "pcs" }.trim(),
                fotoUrl = fotoUrl.trim(),
                expiredDate = expiredDate.trim()
            )
            val res = repository.upsertProduct(product)
            _isBusy.value = false
            res.onSuccess {
                logActivity(
                    category = "Produk",
                    actionTitle = if (existingId == null) "Tambah Produk" else "Ubah Produk",
                    description = "${product.namaProduk} • Jual ${Formatters.rupiah(product.hargaJual)}"
                )
                emitMessage("Produk '${product.namaProduk}' tersimpan!")
                onDone()
            }.onFailure { emitMessage("Gagal menyimpan produk: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun saveProductsBatch(newProducts: List<Product>, onDone: () -> Unit) {
        if (newProducts.isEmpty()) {
            emitMessage("Pilih minimal 1 produk.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan ${newProducts.size} produk ke database..."
            val res = repository.insertProductsBatch(newProducts)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Produk", "Import / Batch Produk", "${newProducts.size} produk ditambahkan")
                emitMessage("${newProducts.size} produk berhasil ditambahkan!")
                onDone()
            }.onFailure { emitMessage("Gagal menyimpan produk: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun deleteProduct(product: Product) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menghapus produk..."
            val res = repository.deleteProduct(product.id)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Produk", "Hapus Produk", product.namaProduk)
                emitMessage("Produk '${product.namaProduk}' dihapus.")
            }
                .onFailure { emitMessage("Gagal menghapus produk: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun deleteProductsBatch(productIds: Set<String>, onDone: () -> Unit = {}) {
        if (productIds.isEmpty()) {
            emitMessage("Pilih minimal 1 produk untuk dihapus.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menghapus ${productIds.size} produk..."
            val res = repository.deleteProductsBatch(productIds)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Produk", "Hapus Banyak Produk", "${productIds.size} produk dihapus")
                emitMessage("${productIds.size} produk berhasil dihapus!")
                onDone()
            }.onFailure {
                emitMessage("Gagal menghapus produk: ${PrivateApiClient.extractReadableError(it)}")
            }
        }
    }

    fun importProductsFromExcelUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Membaca file Excel / CSV..."
            val parsed = ExcelManager.importProductsFromUri(context, uri)
            parsed.onSuccess { imported ->
                _busyMessage.value = "Menyimpan ${imported.size} produk ke database lokal..."
                val res = repository.insertProductsBatch(imported)
                _isBusy.value = false
                res.onSuccess {
                    logActivity("Produk", "Import Excel/CSV", "${imported.size} produk di-import")
                    emitMessage("${imported.size} produk berhasil di-import!")
                }
                    .onFailure { emitMessage("Gagal sinkron import: ${PrivateApiClient.extractReadableError(it)}") }
            }.onFailure { err ->
                _isBusy.value = false
                emitMessage("Gagal import file: ${err.message}")
            }
        }
    }

    fun importReportFromUri(reportType: ReportExcelType, uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Membaca file ${reportType.title}..."
            val activeProducts = products.value
            val staffName = currentUser.value?.nama?.ifBlank { currentUser.value?.username ?: "Pengguna" } ?: "Pengguna"

            val result: Result<String> = when (reportType) {
                ReportExcelType.TRANSAKSI_PENJUALAN -> {
                    ExcelManager.importTransactionsFromUri(context, uri).mapCatching { list ->
                        val count = repository.importTransactionsBatch(list).getOrThrow()
                        "$count transaksi penjualan berhasil di-impor!"
                    }
                }
                ReportExcelType.OMZET_PER_BULAN -> {
                    ExcelManager.importMonthlyOmzetFromUri(context, uri).mapCatching { list ->
                        val count = repository.importTransactionsBatch(list).getOrThrow()
                        "$count rekap omzet bulanan berhasil di-impor!"
                    }
                }
                ReportExcelType.PRODUK_TERJUAL -> {
                    ExcelManager.importSoldProductsFromUri(context, uri, activeProducts).mapCatching { trx ->
                        repository.importTransactionsBatch(listOf(trx)).getOrThrow()
                        val itemCount = trx.parseItems().size
                        "$itemCount data produk terjual berhasil di-impor!"
                    }
                }
                ReportExcelType.GUDANG -> {
                    ExcelManager.importProductsFromUri(context, uri).mapCatching { list ->
                        val (updated, inserted) = repository.importProductsAndWarehouseBatch(list, staffName).getOrThrow()
                        "Impor gudang sukses: $inserted produk baru, $updated produk diperbarui!"
                    }
                }
                ReportExcelType.RIWAYAT_STOK -> {
                    ExcelManager.importStockMovementsFromUri(context, uri, activeProducts).mapCatching { list ->
                        val count = repository.importStockMovementsBatch(list).getOrThrow()
                        "$count riwayat stok berhasil di-impor!"
                    }
                }
                ReportExcelType.MASA_BERLAKU -> {
                    ExcelManager.importProductExpiryFromUri(context, uri, activeProducts).mapCatching { list ->
                        val count = repository.importProductExpiryBatch(list).getOrThrow()
                        "$count tanggal kedaluwarsa produk berhasil di-impor!"
                    }
                }
                ReportExcelType.ARUS_KAS -> {
                    ExcelManager.importCashFlowsFromUri(context, uri).mapCatching { list ->
                        val count = repository.importCashFlowsBatch(list).getOrThrow()
                        "$count catatan arus kas berhasil di-impor!"
                    }
                }
                ReportExcelType.RIWAYAT_TUTUP_KASIR -> {
                    ExcelManager.importShiftClosingsFromUri(context, uri).mapCatching { list ->
                        val count = repository.importShiftClosingsBatch(list).getOrThrow()
                        "$count riwayat tutup kasir berhasil di-impor!"
                    }
                }
                ReportExcelType.LAPORAN_TOTAL -> {
                    ExcelManager.importFinancialTotalFromUri(context, uri).mapCatching { bundle ->
                        val (txCount, kasCount) = repository.importFinancialTotalBatch(bundle).getOrThrow()
                        "Impor Laporan Total sukses: $txCount penjualan & $kasCount arus kas!"
                    }
                }
            }

            _isBusy.value = false
            result.onSuccess { msg ->
                logActivity("Laporan", "Impor ${reportType.title}", msg)
                emitMessage(msg)
            }.onFailure { err ->
                emitMessage("Gagal impor ${reportType.title}: ${err.message ?: "Format tidak sesuai template"}")
            }
        }
    }

    fun uploadImage(uri: Uri, prefix: String, onUploaded: (String) -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mengunggah gambar..."
            val res = repository.uploadProductImage(uri, prefix)
            _isBusy.value = false
            res.onSuccess { url ->
                emitMessage("Foto berhasil diunggah!")
                onUploaded(url)
            }.onFailure { err ->
                emitMessage("Gagal unggah foto: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    // --- Gudang (Warehouse Management: Supplier, Masuk, Keluar, Stock Opname) ---

    fun saveSupplier(
        existingId: String?,
        nama: String,
        kontak: String,
        noTelepon: String,
        alamat: String,
        kategoriPasokan: String,
        catatan: String,
        onDone: () -> Unit = {}
    ) {
        if (nama.isBlank()) {
            emitMessage("Nama supplier wajib diisi.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan data supplier..."
            val supplier = Supplier(
                id = existingId ?: Formatters.generateId("SUP"),
                nama = nama.trim(),
                kontak = kontak.trim(),
                noTelepon = noTelepon.trim(),
                alamat = alamat.trim(),
                kategoriPasokan = kategoriPasokan.trim(),
                catatan = catatan.trim(),
                updatedAtMs = System.currentTimeMillis()
            )
            val res = repository.upsertSupplier(supplier)
            _isBusy.value = false
            res.onSuccess {
                emitMessage("Supplier '${supplier.nama}' tersimpan!")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal menyimpan supplier: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun deleteSupplier(supplier: Supplier) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menghapus supplier..."
            val res = repository.deleteSupplier(supplier.id)
            _isBusy.value = false
            res.onSuccess { emitMessage("Supplier '${supplier.nama}' dihapus.") }
                .onFailure { emitMessage("Gagal menghapus supplier: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun submitStockInbound(
        product: Product,
        qtyMasuk: Int,
        hargaBeliBaru: Long?,
        supplier: Supplier?,
        noReferensi: String,
        catatan: String,
        catatKasKeluar: Boolean,
        metodeKas: String = "Tunai",
        onDone: () -> Unit = {}
    ) {
        if (qtyMasuk <= 0) {
            emitMessage("Jumlah barang masuk harus lebih dari 0.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mencatat barang masuk gudang..."
            val res = repository.recordStockInbound(
                product = product,
                qtyMasuk = qtyMasuk,
                hargaBeliBaru = hargaBeliBaru,
                supplier = supplier,
                noReferensi = noReferensi,
                catatan = catatan,
                petugas = currentUser.value?.nama?.ifBlank { currentUser.value?.username ?: "Pengguna" } ?: "Pengguna",
                catatKasKeluar = catatKasKeluar,
                metodeKas = metodeKas
            )
            _isBusy.value = false
            res.onSuccess {
                logActivity("Gudang", "Stok Masuk", "${product.namaProduk} +$qtyMasuk ${product.satuan}")
                emitMessage("Stok '${product.namaProduk}' bertambah +$qtyMasuk ${product.satuan}!")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal mencatat barang masuk: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun submitStockOutbound(
        product: Product,
        qtyKeluar: Int,
        alasan: String,
        catatan: String,
        onDone: () -> Unit = {}
    ) {
        if (qtyKeluar <= 0) {
            emitMessage("Jumlah stok keluar harus lebih dari 0.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mencatat stok keluar gudang..."
            val res = repository.recordStockOutbound(
                product = product,
                qtyKeluar = qtyKeluar,
                alasan = alasan,
                catatan = catatan,
                petugas = currentUser.value?.nama?.ifBlank { currentUser.value?.username ?: "Pengguna" } ?: "Pengguna"
            )
            _isBusy.value = false
            res.onSuccess {
                logActivity("Gudang", "Stok Keluar", "${product.namaProduk} -$qtyKeluar ${product.satuan} ($alasan)")
                emitMessage("Stok '${product.namaProduk}' dikurangi $qtyKeluar ${product.satuan} ($alasan).")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal mencatat stok keluar: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun submitStockOpname(
        entries: List<OpnameDraftEntry>,
        catatanUmum: String,
        onDone: () -> Unit = {}
    ) {
        if (entries.isEmpty()) {
            emitMessage("Isi minimal 1 produk untuk Stock Opname.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan hasil Stock Opname..."
            val res = repository.applyStockOpname(
                entries = entries,
                catatanUmum = catatanUmum,
                petugas = currentUser.value?.nama?.ifBlank { currentUser.value?.username ?: "Pengguna" } ?: "Pengguna"
            )
            _isBusy.value = false
            res.onSuccess { adjusted ->
                logActivity("Gudang", "Stock Opname", "$adjusted SKU disesuaikan")
                emitMessage("Stock Opname tersimpan! $adjusted SKU disesuaikan.")
                onDone()
            }.onFailure { err ->
                emitMessage("Gagal menyimpan opname: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    // --- Customer CRUD (Offline-First + Private Hosting Sync) ---

    fun saveCustomer(
        existingId: String?,
        nama: String,
        noTelepon: String,
        alamat: String = "",
        catatan: String = "",
        totalHutang: Long = 0L,
        onDone: () -> Unit = {}
    ) {
        val cleanName = nama.trim()
        val cleanPhone = noTelepon.trim()
        if (cleanName.isBlank()) {
            emitMessage("Nama pelanggan wajib diisi.")
            return
        }
        val duplicate = customers.value.firstOrNull { c ->
            c.id != existingId && (
                c.nama.equals(cleanName, ignoreCase = true) ||
                    (cleanPhone.isNotBlank() && c.noTelepon.equals(cleanPhone, ignoreCase = true))
                )
        }
        if (duplicate != null) {
            emitMessage("Pelanggan '${duplicate.nama}' sudah terdaftar. Gunakan Edit untuk memperbarui.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan data pelanggan..."
            val existing = existingId?.let { id -> customers.value.firstOrNull { it.id == id } }
            val customer = Customer(
                id = existingId ?: Formatters.generateId("CST"),
                nama = cleanName,
                noTelepon = cleanPhone,
                alamat = alamat.trim(),
                catatan = catatan.trim(),
                totalTransaksi = existing?.totalTransaksi ?: 0,
                totalBelanja = existing?.totalBelanja ?: 0L,
                totalHutang = totalHutang
            )
            val res = repository.upsertCustomer(customer)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Pelanggan", if (existingId == null) "Tambah Pelanggan" else "Ubah Pelanggan", customer.nama)
                emitMessage("Pelanggan '${customer.nama}' tersimpan!")
                onDone()
            }.onFailure { emitMessage("Gagal menyimpan pelanggan: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun deleteCustomer(customer: Customer) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menghapus data pelanggan..."
            val res = repository.deleteCustomer(customer.id)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Pelanggan", "Hapus Pelanggan", customer.nama)
                emitMessage("Pelanggan '${customer.nama}' dihapus.")
            }
                .onFailure { emitMessage("Gagal menghapus pelanggan: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun deleteCustomersBatch(customerIds: Set<String>, onDone: () -> Unit = {}) {
        if (customerIds.isEmpty()) {
            emitMessage("Pilih minimal 1 pelanggan untuk dihapus.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menghapus ${customerIds.size} pelanggan..."
            val res = repository.deleteCustomersBatch(customerIds)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Pelanggan", "Hapus Pelanggan", "${customerIds.size} pelanggan dihapus")
                emitMessage("${customerIds.size} pelanggan berhasil dihapus!")
                onDone()
            }.onFailure { emitMessage("Gagal menghapus pelanggan: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    // --- Cashier CRUD ---

    fun saveCashier(
        existingId: String?,
        nama: String,
        username: String,
        password: String,
        confirmPassword: String = password,
        noTelepon: String = "",
        fotoUrl: String,
        email: String = "",
        onSavedWithToken: (String) -> Unit
    ) {
        val existingUser = if (existingId != null) users.value.firstOrNull { it.id == existingId } else null
        val isNewEmployee = existingId == null
        val cleanPass = password
        val cleanConfirm = confirmPassword

        if (nama.isBlank() || username.isBlank()) {
            emitMessage("Nama dan username wajib diisi.")
            return
        }
        if (isNewEmployee && cleanPass.isBlank()) {
            emitMessage("Kata sandi karyawan wajib diisi.")
            return
        }
        if ((isNewEmployee || cleanPass.isNotBlank() || cleanConfirm.isNotBlank()) && cleanPass != cleanConfirm) {
            emitMessage("Kata sandi dan konfirmasi kata sandi karyawan tidak sama.")
            return
        }
        val resolvedPassword = if (!isNewEmployee && cleanPass.isBlank() && cleanConfirm.isBlank()) {
            existingUser?.password.orEmpty()
        } else {
            cleanPass
        }
        if (resolvedPassword.isBlank()) {
            emitMessage("Kata sandi karyawan wajib diisi.")
            return
        }
        val cleanUsername = username.trim()
        val duplicateUsername = users.value.any {
            it.username.trim().equals(cleanUsername, ignoreCase = true) && it.id != existingId
        }
        if (duplicateUsername) {
            emitMessage("Username '$cleanUsername' sudah dipakai oleh akun lain. Silakan buat username lain.")
            return
        }

        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memverifikasi data karyawan..."
            try {
                val conflictMsg = repository.findEmployeeDuplicateConflict(
                    username = cleanUsername,
                    normalizedEmail = "",
                    normalizedPhone628 = "",
                    excludeUserId = existingId
                )
                if (conflictMsg != null) {
                    emitMessage(conflictMsg)
                    return@launch
                }
                _busyMessage.value = "Menyimpan data karyawan..."
                val generatedToken = existingUser?.tokenKasir?.takeIf { !it.isBlank() } ?: ("KASIR-" + (100000..999999).random())
                val user = UserAccount(
                    id = existingId ?: Formatters.generateId("USR"),
                    nama = nama.trim(),
                    username = cleanUsername,
                    password = resolvedPassword,
                    role = "Kasir",
                    email = "",
                    fotoUrl = fotoUrl,
                    noTelepon = "",
                    tokenKasir = generatedToken,
                    statusAkun = existingUser?.statusAkun?.ifBlank { "ACTIVE" } ?: "ACTIVE",
                    activeDevicePhone = "",
                    sessionToken = existingUser?.sessionToken.orEmpty()
                )
                val res = repository.upsertUser(user)
                res.onSuccess {
                    if (isNewEmployee) {
                        logActivity("Karyawan", "Tambah Karyawan", "${user.nama} (@${user.username}) ditambahkan")
                        emitMessage("Karyawan '${user.nama}' tersimpan! Token: $generatedToken")
                    } else {
                        emitMessage("Akun karyawan '${user.nama}' tersimpan!")
                    }
                    onSavedWithToken(generatedToken)
                }.onFailure { emitMessage("Gagal menyimpan karyawan: ${PrivateApiClient.extractReadableError(it)}") }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun loginByCashierToken(token: String, onSuccess: (UserAccount) -> Unit) {
        viewModelScope.launch {
            val clean = token.trim()
            if (clean.isBlank()) {
                emitMessage("Kode Token Kasir wajib diisi.")
                return@launch
            }
            var matched: UserAccount? = null
            var serverErr: Throwable? = null
            if (networkMonitor.isCurrentlyOnline()) {
                _isBusy.value = true
                _busyMessage.value = "Memverifikasi token kasir di server hosting..."
                val serverRes = withTimeoutOrNull(8_000L) {
                    repository.loginByCashierTokenOnServer(clean)
                }
                _isBusy.value = false
                if (serverRes != null && serverRes.isSuccess) {
                    matched = serverRes.getOrNull()?.user
                } else if (serverRes != null) {
                    serverErr = serverRes.exceptionOrNull()
                }
            }
            if (matched == null) {
                val localUsers = users.value.ifEmpty {
                    withContext(Dispatchers.IO) { db.kasirDao().getUsersOnce().map { it.toDomain() } }
                }
                matched = localUsers.firstOrNull {
                    it.tokenKasir.isNotBlank() && it.tokenKasir.equals(clean, ignoreCase = true)
                }
                if (matched == null && sessionState.value.isCloudDatabase && networkMonitor.isCurrentlyOnline()) {
                    _isBusy.value = true
                    _busyMessage.value = "Menyinkronkan daftar kasir..."
                    withTimeoutOrNull(5_000L) {
                        runCatching { repository.syncUsersOnly() }
                    }
                    val refreshedUsers = withContext(Dispatchers.IO) {
                        db.kasirDao().getUsersOnce().map { it.toDomain() }
                    }
                    matched = refreshedUsers.firstOrNull {
                        it.tokenKasir.isNotBlank() && it.tokenKasir.equals(clean, ignoreCase = true)
                    }
                    _isBusy.value = false
                }
            }
            if (matched != null) {
                repository.ensureActiveDatabaseSessionForAuth(
                    defaultLabel = matched.nama.ifBlank { "Kasir KU" },
                    seedDefaultOwnerIfEmpty = false
                )
                sessionPrefs.setLoggedInUserId(matched.id, matched.role)
                sessionPrefs.setSelectedUserRole("KARYAWAN")
                sessionPrefs.setProfileSetupCompleted(true)
                SyncCoordinator.onAppForeground(context, force = true)
                showWelcomeTopPopup(matched)
                onSuccess(matched)
            } else {
                val detail = serverErr?.let { PrivateApiClient.extractReadableError(it) }
                    ?.takeIf { it.isNotBlank() }
                    ?: "Kode Token Kasir tidak valid atau tidak ditemukan."
                emitMessage(detail)
            }
        }
    }

    fun loginByCashierCredentials(
        username: String,
        password: String,
        token: String,
        onSuccess: (UserAccount) -> Unit,
        cashierEmail: String = "",
        devicePhone: String = "",
        deviceLabel: String = "Perangkat Kasir"
    ) {
        viewModelScope.launch {
            _deviceAuthError.value = null
            val cleanUser = username.trim()
            val cleanToken = token.trim()
            val normEmail = if (cashierEmail.isNotBlank()) EmailNormalizer.normalizeStrict(cashierEmail) else ""
            val normPhone = if (devicePhone.isNotBlank()) PhoneNormalizer.normalize628(devicePhone) else ""

            if (cleanUser.isBlank() || password.isBlank() || cleanToken.isBlank()) {
                emitMessage("Username, kata sandi, dan token kasir dari admin wajib diisi.")
                return@launch
            }

            var matched: UserAccount? = null
            var explicitServerError: String? = null
            if (networkMonitor.isCurrentlyOnline()) {
                _isBusy.value = true
                _busyMessage.value = "Memverifikasi username, sandi & token kasir..."
                val serverRes = withTimeoutOrNull(10_000L) {
                    repository.loginByCashierCredentialsOnServer(
                        username = cleanUser,
                        password = password,
                        tokenKasir = cleanToken,
                        cashierEmail = normEmail,
                        devicePhone = normPhone,
                        deviceLabel = deviceLabel
                    )
                }
                _isBusy.value = false
                if (serverRes != null && serverRes.isSuccess) {
                    matched = serverRes.getOrNull()?.user
                } else if (serverRes != null) {
                    val err = serverRes.exceptionOrNull()
                    val apiErr = err as? PrivateApiException
                    if (apiErr != null && apiErr.statusCode in listOf(400, 401, 403, 409, 410, 422)) {
                        val readable = PrivateApiClient.extractReadableError(err)
                        explicitServerError = readable
                        if (apiErr.errorCode.isNotBlank() || apiErr.statusCode in listOf(403, 409)) {
                            _deviceAuthError.value = DeviceBindingErrorMapper.map(apiErr.errorCode, readable)
                        }
                    }
                }
            }
            if (explicitServerError != null) {
                emitMessage(explicitServerError)
                return@launch
            }
            if (matched == null) {
                val localUsers = users.value.ifEmpty {
                    withContext(Dispatchers.IO) { db.kasirDao().getUsersOnce().map { it.toDomain() } }
                }
                val candidate = localUsers.firstOrNull {
                    it.username.trim().equals(cleanUser, ignoreCase = true) &&
                        it.password == password &&
                        it.tokenKasir.isNotBlank() &&
                        it.tokenKasir.equals(cleanToken, ignoreCase = true)
                }
                if (candidate != null && !candidate.statusAkun.equals("ACTIVE", ignoreCase = true)) {
                    val friendly = DeviceBindingErrorMapper.map("ACCOUNT_BLOCKED", "Akun kasir Anda sedang diblokir oleh Admin.")
                    _deviceAuthError.value = friendly
                    emitMessage(friendly.message)
                    return@launch
                }
                matched = candidate
            }
            if (matched != null) {
                _deviceAuthError.value = null
                repository.ensureActiveDatabaseSessionForAuth(
                    defaultLabel = matched.nama.ifBlank { "Kasir KU" },
                    seedDefaultOwnerIfEmpty = false
                )
                sessionPrefs.setLoggedInUserId(matched.id, matched.role)
                sessionPrefs.setSelectedUserRole("KARYAWAN")
                sessionPrefs.setProfileSetupCompleted(true)
                if (sessionState.value.isCloudDatabase) {
                    SyncCoordinator.ensurePeriodicBackgroundSync(context)
                    SyncCoordinator.ensureDailyKeepAlivePing(context)
                    SyncCoordinator.onAppForeground(context, force = true)
                }
                showWelcomeTopPopup(matched)
                onSuccess(matched)
            } else {
                emitMessage("Username, kata sandi, atau token kasir tidak sesuai.")
            }
        }
    }

    fun requestPhoneChangeOtp(
        email: String,
        newPhone: String,
        reason: String = "Ganti nomor HP akun",
        deviceLabel: String = "Bebas Device",
        onOtpSent: (String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mengirim kode OTP ganti nomor HP ke email..."
            val res = repository.requestPhoneChangeOtp(
                email = email,
                newPhone = newPhone,
                reason = reason,
                deviceLabel = deviceLabel
            )
            _isBusy.value = false
            res.onSuccess { msg ->
                logActivity("Akun", "Kirim OTP Ganti No HP", "$email -> $newPhone")
                emitMessage(msg)
                onOtpSent(msg)
            }.onFailure { err ->
                val msg = PrivateApiClient.extractReadableError(err)
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun requestAccountResetOtp(
        email: String,
        onOtpSent: (String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val activeUser = currentUser.value
            if (activeUser != null && !activeUser.isOwner) {
                val err = "Hanya Owner / Admin toko yang dapat mereset akun."
                emitMessage(err)
                onError(err)
                return@launch
            }
            _isBusy.value = true
            _busyMessage.value = "Mengirim kode OTP reset akun ke email..."
            val res = repository.requestAccountResetOtp(email = email)
            _isBusy.value = false
            res.onSuccess { msg ->
                logActivity("Akun", "Kirim OTP Reset Akun", EmailNormalizer.normalizeStrict(email))
                emitMessage(msg)
                onOtpSent(msg)
            }.onFailure { err ->
                val msg = PrivateApiClient.extractReadableError(err)
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun verifyAccountResetOtpAndResetAccount(
        email: String,
        otpCode: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val activeUser = currentUser.value
            if (activeUser != null && !activeUser.isOwner) {
                val err = "Hanya Owner / Admin toko yang dapat mereset akun."
                emitMessage(err)
                onError(err)
                return@launch
            }
            _isBusy.value = true
            _busyMessage.value = "Memverifikasi OTP & menghapus seluruh data akun..."
            val res = repository.verifyAccountResetOtpAndPurge(
                email = email,
                otpCode = otpCode
            )
            _isBusy.value = false
            res.onSuccess { msg ->
                clearCart()
                _lastCompletedTransaction.value = null
                _deviceAuthError.value = null
                dismissWelcomeTopPopup()
                _accountPurgedNotice.value = msg.ifBlank {
                    "Akun, email, nomor HP, dan seluruh data toko berhasil direset. Silakan daftar akun baru."
                }
                onSuccess()
            }.onFailure { err ->
                val msg = PrivateApiClient.extractReadableError(err)
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun verifyPhoneChangeOtp(
        email: String,
        newPhone: String,
        otpCode: String,
        deviceLabel: String = "Bebas Device",
        onSuccess: (AuthApiResult) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memverifikasi OTP email & memperbarui nomor HP..."
            val res = repository.verifyPhoneChangeOtpAndApply(
                email = email,
                newPhone = newPhone,
                otpCode = otpCode,
                deviceLabel = deviceLabel,
                actor = "OTP:${EmailNormalizer.normalizeStrict(email)}"
            )
            _isBusy.value = false
            res.onSuccess { authRes ->
                _deviceAuthError.value = null
                val normNew628 = PhoneNormalizer.normalize628(newPhone)
                logActivity("Akun", "Ganti Nomor HP (OTP Email)", "${EmailNormalizer.normalizeStrict(email)} -> $normNew628")
                emitMessage(authRes.message.ifBlank { "Nomor HP berhasil diganti ke $normNew628." })
                onSuccess(authRes)
            }.onFailure { err ->
                val msg = PrivateApiClient.extractReadableError(err)
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun submitDeviceTransferRequest(
        cashierEmail: String,
        requestedDevicePhone: String,
        deviceLabel: String,
        reason: String,
        @Suppress("UNUSED_PARAMETER") sendOtp: Boolean = true,
        onDone: (String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        requestPhoneChangeOtp(
            email = cashierEmail,
            newPhone = requestedDevicePhone,
            reason = reason.ifBlank { "Ganti nomor HP via OTP email" },
            deviceLabel = deviceLabel.ifBlank { "Bebas Device" },
            onOtpSent = onDone,
            onError = onError
        )
    }

    fun confirmDeviceTransferOtp(
        cashierEmail: String,
        newDevicePhone: String,
        deviceLabel: String,
        otpCode: String,
        onDone: (String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        verifyPhoneChangeOtp(
            email = cashierEmail,
            newPhone = newDevicePhone,
            otpCode = otpCode,
            deviceLabel = deviceLabel.ifBlank { "Bebas Device" },
            onSuccess = { authRes ->
                onDone(authRes.message.ifBlank { "Nomor HP berhasil diganti ke ${PhoneNormalizer.normalize628(newDevicePhone)}." })
            },
            onError = onError
        )
    }

    fun refreshAdminDeviceOverview() {
        viewModelScope.launch {
            repository.refreshAdminDeviceOverview()
        }
    }

    fun adminUnbindCashierDevice(cashierEmail: String, devicePhone: String) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Melepas ikatan perangkat kasir..."
            val actor = currentUser.value?.username?.ifBlank { "Admin" } ?: "Admin"
            val res = repository.unbindCashierDevice(cashierEmail, devicePhone, actor)
            _isBusy.value = false
            res.onSuccess { msg ->
                logActivity("Perangkat", "Unbind Device", "Unbind $cashierEmail ($devicePhone)")
                emitMessage(msg)
            }.onFailure { err ->
                emitMessage("Gagal unbind perangkat: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun adminTransferCashierDevice(
        cashierEmail: String,
        newDevicePhone: String,
        newDeviceLabel: String,
        otpCode: String = "",
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memperbarui nomor HP kasir..."
            val actor = currentUser.value?.username?.ifBlank { "Admin" } ?: "Admin"
            val res = repository.transferCashierDevice(
                cashierEmail = cashierEmail,
                newDevicePhone = newDevicePhone,
                newDeviceLabel = newDeviceLabel,
                actor = actor,
                otpCode = otpCode
            )
            _isBusy.value = false
            res.onSuccess { msg ->
                logActivity("Perangkat", "Ganti No HP Kasir", "$cashierEmail -> $newDevicePhone")
                emitMessage(msg)
                onDone()
            }.onFailure { err ->
                val readable = PrivateApiClient.extractReadableError(err)
                emitMessage("Gagal mengganti nomor HP kasir: $readable")
                onError(readable)
            }
        }
    }

    fun adminSetCashierOrDeviceBlocked(
        cashierEmail: String = "",
        devicePhone: String = "",
        blocked: Boolean,
        userId: String = ""
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = if (blocked) "Memblokir akun karyawan..." else "Membuka blokir akun karyawan..."
            val actor = currentUser.value?.username?.ifBlank { "Admin" } ?: "Admin"
            val res = repository.setCashierOrDeviceBlocked(
                cashierEmail = cashierEmail,
                devicePhone = devicePhone,
                blocked = blocked,
                actor = actor,
                userId = userId
            )
            _isBusy.value = false
            res.onSuccess { msg ->
                logActivity("Karyawan", if (blocked) "Blokir Karyawan" else "Aktifkan Karyawan", userId.ifBlank { cashierEmail }.ifBlank { devicePhone })
                emitMessage(msg)
            }.onFailure { err ->
                emitMessage("Gagal memperbarui blokir: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun registerAndSendEmailOtp(
        email: String,
        storeName: String,
        phone: String,
        password: String,
        serverUrl: String? = null,
        clientKey: String? = null,
        onOtpSent: (email: String, infoMessage: String) -> Unit,
        onAutoVerified: (UserAccount) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        val cleanEmail = email.trim()
        val cleanStore = storeName.trim()
        val normPhone628 = PhoneNormalizer.normalize628(phone)
        val normPhone08 = PhoneNormalizer.normalize08OrNull(phone).orEmpty()
        if (cleanStore.isBlank()) {
            val msg = "Nama toko / usaha wajib diisi."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            val msg = "Masukkan format email yang valid."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (normPhone628.isBlank() || normPhone08.isBlank()) {
            val msg = "Nomor HP / WhatsApp wajib diisi dengan format valid (08... atau 628..., 10-14 digit)."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (password.length < 6) {
            val msg = "Kata sandi minimal 6 karakter."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (!networkMonitor.isCurrentlyOnline()) {
            val msg = "Registrasi akun baru membutuhkan koneksi internet aktif ke server hosting."
            emitMessage(msg)
            onError(msg)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mendaftarkan akun & mengirim kode OTP 6 digit ke email..."
            if (serverUrl != null || clientKey != null) {
                repository.saveServerConnectionSettings(
                    baseUrl = (serverUrl ?: apiBaseUrl.value).trim(),
                    clientKey = (clientKey ?: apiClientKey.value).trim()
                )
            }
            val res = repository.registerAccountOnServer(
                name = "",
                storeName = cleanStore,
                email = cleanEmail,
                phone = normPhone628,
                password = password,
                otpCode = ""
            )
            _isBusy.value = false
            res.onSuccess { authRes ->
                if (authRes.token.isNotBlank() && !authRes.requiresVerification) {
                    finalizeRegisteredAdminSession(
                        authRes = authRes,
                        cleanStore = cleanStore,
                        normPhone628 = normPhone628,
                        normPhone08 = normPhone08,
                        password = password,
                        onSuccess = onAutoVerified
                    )
                } else {
                    val info = authRes.message.ifBlank {
                        "Kode OTP 6 digit telah dikirim ke $cleanEmail (berlaku 10 menit). Periksa Kotak Masuk (Inbox) atau folder Spam."
                    }
                    emitMessage(info)
                    onOtpSent(cleanEmail, info)
                }
            }.onFailure { err ->
                val msg = "Gagal mendaftar / mengirim OTP: ${PrivateApiClient.extractReadableError(err)}"
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun verifyEmailRegistrationOtp(
        email: String,
        otpCode: String,
        storeName: String = "",
        phone: String = "",
        password: String = "",
        serverUrl: String? = null,
        clientKey: String? = null,
        onSuccess: (UserAccount) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        val cleanEmail = email.trim()
        val cleanOtp = otpCode.filter(Char::isDigit).take(6)
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            val msg = "Alamat email tidak valid."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (cleanOtp.length != 6) {
            val msg = "Masukkan 6 digit kode OTP yang dikirim ke email Anda."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (!networkMonitor.isCurrentlyOnline()) {
            val msg = "Verifikasi OTP membutuhkan koneksi internet aktif."
            emitMessage(msg)
            onError(msg)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memverifikasi kode OTP 6 digit..."
            if (serverUrl != null || clientKey != null) {
                repository.saveServerConnectionSettings(
                    baseUrl = (serverUrl ?: apiBaseUrl.value).trim(),
                    clientKey = (clientKey ?: apiClientKey.value).trim()
                )
            }
            val res = repository.verifyRegistrationOtpOnServer(cleanEmail, cleanOtp, password = password)
            _isBusy.value = false
            res.onSuccess { authRes ->
                val resolvedStore = storeName.trim().ifBlank {
                    authRes.storeSettings?.namaWarung?.ifBlank { authRes.user.nama } ?: authRes.user.nama
                }
                val rawPhone = phone.ifBlank { authRes.user.noTelepon }
                val norm628 = PhoneNormalizer.normalize628(rawPhone)
                val norm08 = PhoneNormalizer.normalize08OrNull(rawPhone).orEmpty()
                finalizeRegisteredAdminSession(
                    authRes = authRes,
                    cleanStore = resolvedStore,
                    normPhone628 = norm628,
                    normPhone08 = norm08,
                    password = password,
                    onSuccess = onSuccess
                )
            }.onFailure { err ->
                val msg = PrivateApiClient.extractReadableError(err)
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun resendEmailRegistrationOtp(
        email: String,
        phone: String = "",
        serverUrl: String? = null,
        clientKey: String? = null,
        onSent: (String) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            val msg = "Masukkan alamat email yang valid."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (!networkMonitor.isCurrentlyOnline()) {
            val msg = "Tidak ada koneksi internet aktif untuk mengirim ulang OTP."
            emitMessage(msg)
            onError(msg)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mengirim ulang kode OTP 6 digit ke email..."
            if (serverUrl != null || clientKey != null) {
                repository.saveServerConnectionSettings(
                    baseUrl = (serverUrl ?: apiBaseUrl.value).trim(),
                    clientKey = (clientKey ?: apiClientKey.value).trim()
                )
            }
            val res = repository.resendRegistrationOtp(cleanEmail, PhoneNormalizer.normalize628(phone))
            _isBusy.value = false
            res.onSuccess { msg ->
                val resolved = msg.ifBlank {
                    "Kode OTP 6 digit baru telah dikirim ke $cleanEmail. Periksa Kotak Masuk (Inbox) atau folder Spam."
                }
                emitMessage(resolved)
                onSent(resolved)
            }.onFailure { err ->
                val msg = "Gagal mengirim ulang OTP: ${PrivateApiClient.extractReadableError(err)}"
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    private suspend fun finalizeRegisteredAdminSession(
        authRes: com.example.data.remote.AuthApiResult,
        cleanStore: String,
        normPhone628: String,
        normPhone08: String,
        password: String,
        onSuccess: (UserAccount) -> Unit
    ) {
        val sanitizedOwnerNama = com.example.domain.model.sanitizeDefaultOwnerName(authRes.user.nama)
        val registeredUser = authRes.user.copy(
            nama = sanitizedOwnerNama,
            noTelepon = authRes.user.noTelepon.ifBlank { normPhone628 },
            password = password.ifBlank { authRes.user.password }
        )
        val updatedStore = (authRes.storeSettings ?: storeSettings.value).copy(
            namaWarung = cleanStore.ifBlank { (authRes.storeSettings ?: storeSettings.value).namaWarung },
            noTelepon = normPhone08.ifBlank { (authRes.storeSettings ?: storeSettings.value).noTelepon }
        )
        repository.saveStoreSettings(updatedStore)
        sessionPrefs.saveStoreProfileBackup(
            updatedStore.namaWarung,
            updatedStore.alamat,
            updatedStore.noTelepon,
            updatedStore.catatanStruk,
            updatedStore.logoUrl
        )
        sessionPrefs.saveOwnerProfileBackup(registeredUser.nama, registeredUser.fotoUrl)
        sessionPrefs.setLoggedInUserId(registeredUser.id, registeredUser.role)
        sessionPrefs.setSelectedUserRole("OWNER")
        sessionPrefs.setProfileSetupCompleted(true)
        SyncCoordinator.onAppForeground(context, force = true)
        showWelcomeTopPopup(registeredUser)
        onSuccess(registeredUser)
    }

    fun sendAdminRegistrationOtp(
        email: String,
        phone: String,
        serverUrl: String? = null,
        clientKey: String? = null,
        onCodeSent: () -> Unit,
        onError: (String) -> Unit = {}
    ) {
        val cleanEmail = email.trim()
        val normPhone628 = PhoneNormalizer.normalize628(phone)
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            val msg = "Masukkan email admin yang valid."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (normPhone628.isBlank() || PhoneNormalizer.normalize08OrNull(phone).isNullOrBlank()) {
            val msg = "Masukkan Nomor HP / WhatsApp yang valid (contoh: 08123456789 atau +62812...)."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (!networkMonitor.isCurrentlyOnline()) {
            val msg = "Tidak ada koneksi internet aktif. Sambungkan internet untuk mengirim OTP ke server."
            emitMessage(msg)
            onError(msg)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mengirim kode OTP verifikasi ke server..."
            if (serverUrl != null || clientKey != null) {
                repository.saveServerConnectionSettings(
                    baseUrl = (serverUrl ?: apiBaseUrl.value).trim(),
                    clientKey = (clientKey ?: apiClientKey.value).trim()
                )
            }
            val res = repository.sendRegistrationOtp(cleanEmail, normPhone628)
            _isBusy.value = false
            res.onSuccess { msg ->
                emitMessage(msg.ifBlank {
                    "Kode verifikasi OTP telah dikirim ke $cleanEmail & $normPhone628. Periksa Kotak Masuk (Inbox) atau folder Spam."
                })
                onCodeSent()
            }.onFailure { err ->
                val msg = "Gagal mengirim OTP: ${PrivateApiClient.extractReadableError(err)}"
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun registerAdmin(
        email: String,
        storeName: String,
        phone: String,
        password: String,
        otpCode: String,
        serverUrl: String? = null,
        clientKey: String? = null,
        onSuccess: (UserAccount) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        val cleanEmail = email.trim()
        val cleanStore = storeName.trim()
        val normPhone628 = PhoneNormalizer.normalize628(phone)
        val normPhone08 = PhoneNormalizer.normalize08OrNull(phone).orEmpty()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            val msg = "Masukkan format email yang valid."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (cleanStore.isBlank()) {
            val msg = "Nama toko / usaha wajib diisi."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (password.length < 6) {
            val msg = "Kata sandi minimal 6 karakter."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (otpCode.isBlank()) {
            val msg = "Kode verifikasi (OTP) wajib diisi."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (normPhone628.isBlank() || normPhone08.isBlank()) {
            val msg = "Nomor HP / WhatsApp wajib diisi dengan format valid (08... atau 628..., 10-14 digit)."
            emitMessage(msg)
            onError(msg)
            return
        }
        if (!networkMonitor.isCurrentlyOnline()) {
            val msg = "Registrasi akun baru membutuhkan koneksi internet aktif ke server hosting."
            emitMessage(msg)
            onError(msg)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mendaftarkan akun & menyinkronkan Nomor HP ke server..."
            if (serverUrl != null || clientKey != null) {
                repository.saveServerConnectionSettings(
                    baseUrl = (serverUrl ?: apiBaseUrl.value).trim(),
                    clientKey = (clientKey ?: apiClientKey.value).trim()
                )
            }
            val res = repository.registerAccountOnServer(
                name = "",
                storeName = cleanStore,
                email = cleanEmail,
                phone = normPhone628,
                password = password,
                otpCode = otpCode.trim()
            )
            _isBusy.value = false
            res.onSuccess { authRes ->
                finalizeRegisteredAdminSession(
                    authRes = authRes,
                    cleanStore = cleanStore,
                    normPhone628 = normPhone628,
                    normPhone08 = normPhone08,
                    password = password,
                    onSuccess = onSuccess
                )
            }.onFailure { err ->
                val msg = "Gagal mendaftarkan akun: ${PrivateApiClient.extractReadableError(err)}"
                emitMessage(msg)
                onError(msg)
            }
        }
    }

    fun resetCashierToken(userId: String, onTokenReset: (String) -> Unit) {
        viewModelScope.launch {
            val target = users.value.firstOrNull { it.id == userId } ?: return@launch
            val newToken = "KASIR-" + (100000..999999).random()
            val updated = target.copy(tokenKasir = newToken)
            repository.upsertUser(updated).onSuccess {
                emitMessage("Token kasir berhasil direset.")
                onTokenReset(newToken)
            }
        }
    }

    fun deleteCashier(user: UserAccount) {
        if (user.isOwner) return
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menghapus akun karyawan..."
            val res = repository.deleteUser(user.id)
            _isBusy.value = false
            res.onSuccess { emitMessage("Karyawan '${user.nama}' dihapus.") }
                .onFailure { emitMessage("Gagal menghapus karyawan: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    // --- Owner Profile, Password & Store/Printer Settings ---

    fun updateOwnerProfile(nama: String, fotoUrl: String, onDone: () -> Unit) {
        val owner = currentUser.value ?: return
        val cleanName = nama.trim()
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memperbarui profil Owner..."
            val res = repository.upsertUser(owner.copy(nama = cleanName, fotoUrl = fotoUrl))
            sessionPrefs.saveOwnerProfileBackup(cleanName, fotoUrl, clearIfBlank = true)
            _isBusy.value = false
            res.onSuccess {
                emitMessage("Profil Owner berhasil diperbarui!")
                onDone()
            }.onFailure { emitMessage("Gagal memperbarui profil: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun changeOwnerPassword(oldPass: String, newPass: String, onDone: () -> Unit) {
        val owner = currentUser.value ?: return
        if (newPass.length < 4) {
            emitMessage("Kata sandi baru minimal 4 karakter.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memverifikasi & mengubah kata sandi Owner..."
            val cachedPlain = owner.password.takeIf { it.isNotBlank() && !it.startsWith("$2") }
            val oldMatches = if (cachedPlain != null) {
                cachedPlain == oldPass
            } else if (networkMonitor.isCurrentlyOnline()) {
                val identifier = owner.email.ifBlank { owner.username }
                repository.loginOnServer(identifier, oldPass).isSuccess
            } else {
                false
            }
            if (!oldMatches) {
                _isBusy.value = false
                emitMessage("Kata sandi lama tidak sesuai.")
                return@launch
            }
            val res = repository.upsertUser(owner.copy(password = newPass))
            _isBusy.value = false
            res.onSuccess {
                emitMessage("Kata sandi berhasil diubah!")
                onDone()
            }.onFailure { emitMessage("Gagal mengubah kata sandi: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun saveStoreSettings(settings: StoreSettings, onDone: () -> Unit = {}) {
        saveStoreProfileSettings(
            namaWarung = settings.namaWarung,
            alamat = settings.alamat,
            noTelepon = settings.noTelepon,
            catatanStruk = settings.catatanStruk,
            logoUrl = settings.logoUrl,
            onDone = onDone
        )
    }

    fun saveStoreProfileSettings(
        namaWarung: String,
        alamat: String,
        noTelepon: String,
        catatanStruk: String,
        logoUrl: String? = null,
        onDone: () -> Unit = {}
    ) {
        val rawPhone = noTelepon.trim()
        val norm628 = if (rawPhone.isNotBlank()) PhoneNormalizer.normalize628(rawPhone) else ""
        val phone08 = if (rawPhone.isNotBlank()) PhoneNormalizer.normalize08OrNull(rawPhone).orEmpty() else ""
        if (rawPhone.isNotBlank() && (norm628.isBlank() || phone08.isBlank())) {
            emitMessage("Format nomor Telepon / WA toko tidak valid. Gunakan 08... atau 628... (10-14 digit).")
            return
        }
        viewModelScope.launch {
            val ownerAcc = currentUser.value?.takeIf { it.isOwner }
                ?: users.value.firstOrNull { it.isOwner }
            val activeOwnerId = ownerAcc?.id ?: "USR-OWNER"
            val oldBound = PhoneNormalizer.normalize628(ownerAcc?.activeDevicePhone.orEmpty())
                .ifBlank { PhoneNormalizer.normalize628(ownerAcc?.noTelepon.orEmpty()) }
                .ifBlank { PhoneNormalizer.normalize628(storeSettings.value.noTelepon) }
            if (oldBound.isNotBlank() && norm628 != oldBound) {
                emitMessage("Mengganti nomor HP terdaftar wajib verifikasi kode OTP dari email.")
                return@launch
            }
            if (norm628.isNotBlank() &&
                repository.isPhoneUsedByOtherAccount(
                    normalized628 = norm628,
                    excludeUserId = activeOwnerId,
                    excludeOwnerAccounts = true
                )
            ) {
                emitMessage("Nomor HP sudah terdaftar pada akun lain.")
                return@launch
            }
            _isBusy.value = true
            _busyMessage.value = "Menyimpan profil toko..."
            val res = repository.saveStoreProfileSettings(
                namaWarung = namaWarung,
                alamat = alamat,
                noTelepon = if (phone08.isNotBlank()) phone08 else rawPhone,
                catatanStruk = catatanStruk,
                logoUrl = logoUrl
            )
            if (res.isSuccess && norm628.isNotBlank()) {
                val ownerAcc = users.value.firstOrNull { it.id == activeOwnerId || it.isOwner }
                if (ownerAcc != null && PhoneNormalizer.normalize628(ownerAcc.noTelepon) != norm628) {
                    repository.upsertUser(ownerAcc.copy(noTelepon = norm628))
                }
            }
            _isBusy.value = false
            res.onSuccess {
                emitMessage("Profil toko berhasil disimpan!")
                onDone()
            }.onFailure { emitMessage("Gagal menyimpan profil toko: ${PrivateApiClient.extractReadableError(it)}") }
        }
    }

    fun savePrinterSettings(
        printerModul: String,
        printerTipe: String,
        kertasUkuran: String,
        tampilLogo: Boolean,
        tampilAlamat: Boolean,
        tampilTelp: Boolean,
        printerAddress: String,
        printerName: String,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan pengaturan printer..."
            val res = repository.savePrinterSettings(
                printerModul = printerModul,
                printerTipe = printerTipe,
                kertasUkuran = kertasUkuran,
                tampilLogo = tampilLogo,
                tampilAlamat = tampilAlamat,
                tampilTelp = tampilTelp,
                printerAddress = printerAddress,
                printerName = printerName
            )
            _isBusy.value = false
            res.onSuccess {
                emitMessage("Pengaturan printer berhasil disimpan!")
                onDone()
            }.onFailure {
                emitMessage("Gagal menyimpan pengaturan printer: ${PrivateApiClient.extractReadableError(it)}")
            }
        }
    }

    fun saveStoreLogoUrl(logoUrl: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan logo toko..."
            val res = repository.saveStoreLogoOnly(logoUrl = logoUrl, tampilLogo = true)
            _isBusy.value = false
            res.onSuccess {
                emitMessage("Logo toko berhasil diperbarui!")
                onDone()
            }.onFailure {
                emitMessage("Gagal menyimpan logo toko: ${PrivateApiClient.extractReadableError(it)}")
            }
        }
    }

    fun saveLayananSettings(
        serviceEnabled: Boolean,
        serviceName: String,
        serviceType: String,
        serviceValue: Long,
        taxEnabled: Boolean,
        taxName: String,
        taxPercent: Double,
        onDone: () -> Unit = {}
    ) {
        val current = storeSettings.value
        val updated = current.copy(
            serviceFeeEnabled = serviceEnabled,
            serviceFeeName = serviceName.trim().ifBlank { "Biaya Layanan" },
            serviceFeeType = if (serviceType.equals("PERCENT", ignoreCase = true)) "PERCENT" else "NOMINAL",
            serviceFeeValue = serviceValue.coerceAtLeast(0L),
            taxEnabled = taxEnabled,
            taxName = taxName.trim().ifBlank { "Pajak" },
            taxPercent = taxPercent.coerceIn(0.0, 100.0)
        )
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyimpan pengaturan layanan & pajak..."
            val res = repository.saveStoreSettings(updated)
            _isBusy.value = false
            res.onSuccess {
                logActivity("Layanan", "Pengaturan Layanan & Pajak", "Layanan=${updated.serviceFeeEnabled}, Pajak=${updated.taxEnabled} (${updated.taxPercent}%)")
                emitMessage("Pengaturan layanan & pajak tersimpan!")
                onDone()
            }.onFailure {
                emitMessage("Gagal menyimpan layanan: ${PrivateApiClient.extractReadableError(it)}")
            }
        }
    }

    fun saveQuickAccessMenus(menuIds: List<String>, onDone: () -> Unit = {}) {
        if (menuIds.isEmpty()) {
            emitMessage("Pilih minimal 1 menu akses cepat.")
            return
        }
        val normalized = DashboardQuickMenu.normalizeIds(menuIds)
        viewModelScope.launch {
            sessionPrefs.saveQuickAccessMenus(normalized)
            logActivity("Pengaturan", "Atur Akses Cepat", "${normalized.size} menu dipilih")
            emitMessage("Akses cepat dashboard (${normalized.size} menu) tersimpan!")
            onDone()
        }
    }

    fun pingServerNow() {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menguji ping ke server hosting..."
            val res = SyncCoordinator.pingServerNow(context)
            _isBusy.value = false
            res.onSuccess { msg -> emitMessage("Server Hosting OK: $msg") }
                .onFailure { err -> emitMessage("Ping server gagal: ${PrivateApiClient.extractReadableError(err)}") }
        }
    }

    fun saveScannerSettings(settings: ScannerSettings) {
        viewModelScope.launch {
            sessionPrefs.saveScannerSettings(settings)
            emitMessage("Pengaturan scanner tersimpan!")
        }
    }

    fun performTutupKasir(
        modalAwal: Long,
        kasFisik: Long,
        catatan: String = "",
        onDone: (ShiftClosingRecord) -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menghitung & menyimpan Tutup Kasir..."
            val today = Formatters.todayDate()
            val cashierName = currentUser.value?.nama ?: "Kasir"
            val todayPaid = transactions.value.filter {
                it.tanggal == today && (it.status.equals("Selesai", true) || it.status.equals("Lunas", true))
            }
            var salesCash = 0L
            var salesNonCash = 0L
            todayPaid.forEach { trx ->
                val splits = trx.parseSplitPayments()
                if (splits.isNotEmpty()) {
                    splits.forEach { sp ->
                        if (sp.method.equals("Tunai", true)) salesCash += sp.amount else salesNonCash += sp.amount
                    }
                } else if (trx.metodeBayar.equals("Tunai", true)) {
                    salesCash += trx.totalHarga
                } else {
                    salesNonCash += trx.totalHarga
                }
            }
            val todayCash = cashFlows.value.filter { it.tanggal == today }
            val cashInTunai = todayCash.filter {
                it.jenisTransaksi.equals("Masuk", true) && it.metode.equals("Tunai", true)
            }.sumOf { it.nominal }
            val cashOutTunai = todayCash.filter {
                it.jenisTransaksi.equals("Keluar", true) && it.metode.equals("Tunai", true)
            }.sumOf { it.nominal }

            val safeModal = modalAwal.coerceAtLeast(0L)
            val safeFisik = kasFisik.coerceAtLeast(0L)
            val kasSeharusnya = (safeModal + salesCash + cashInTunai - cashOutTunai).coerceAtLeast(0L)
            val selisih = safeFisik - kasSeharusnya

            val record = ShiftClosingRecord(
                id = Formatters.generateId("SHF"),
                tanggal = today,
                waktu = Formatters.currentTime(),
                kasir = cashierName,
                modalAwal = safeModal,
                penjualanTunai = salesCash,
                penjualanNonTunai = salesNonCash,
                kasMasukTunai = cashInTunai,
                kasKeluarTunai = cashOutTunai,
                kasSeharusnya = kasSeharusnya,
                kasFisik = safeFisik,
                selisih = selisih,
                totalTransaksi = todayPaid.size,
                catatan = catatan.trim(),
                createdAtMs = System.currentTimeMillis()
            )
            val res = repository.saveShiftClosing(record)
            _isBusy.value = false
            res.onSuccess {
                logActivity(
                    category = "Keuangan",
                    actionTitle = "Tutup Kasir",
                    description = "Fisik ${Formatters.rupiah(safeFisik)} • Sistem ${Formatters.rupiah(kasSeharusnya)} • Selisih ${Formatters.rupiah(selisih)}"
                )
                emitMessage("Laporan Tutup Kasir berhasil disimpan!")
                onDone(record)
            }.onFailure { err ->
                emitMessage("Gagal menyimpan tutup kasir: ${PrivateApiClient.extractReadableError(err)}")
            }
        }
    }

    fun completeOwnerAndStoreProfilePopup(
        ownerName: String,
        storeName: String,
        address: String,
        phone: String,
        receiptNote: String,
        onDone: () -> Unit = {}
    ) {
        val cleanOwner = ownerName.trim()
        val cleanStore = storeName.trim()
        val norm628 = PhoneNormalizer.normalize628(phone)
        val phone08 = PhoneNormalizer.normalize08OrNull(phone).orEmpty()
        if (cleanOwner.isBlank() || cleanStore.isBlank()) {
            emitMessage("Nama Owner dan Nama Warung / Toko wajib diisi.")
            return
        }
        if (norm628.isBlank() || phone08.isBlank()) {
            emitMessage("Nomor Telepon / WhatsApp wajib diisi dalam format 08... atau 628... (10-14 digit).")
            return
        }
        viewModelScope.launch {
            val activeOwnerId = currentUser.value?.takeIf { it.isOwner }?.id
                ?: users.value.firstOrNull { it.isOwner }?.id
                ?: "USR-OWNER"
            if (repository.isPhoneUsedByOtherAccount(
                    normalized628 = norm628,
                    excludeUserId = activeOwnerId,
                    excludeOwnerAccounts = true
                )
            ) {
                emitMessage("Nomor HP sudah terdaftar pada akun lain.")
                return@launch
            }
            _isBusy.value = true
            _busyMessage.value = "Menyimpan profil Owner & toko..."
            val ownerAccount = users.value.firstOrNull {
                it.id == "USR-OWNER" || it.isOwner
            } ?: UserAccount(
                id = "USR-OWNER",
                nama = cleanOwner,
                username = "owner",
                password = "owner123",
                role = "Owner",
                email = sessionState.value.connectionLabel
            )
            val updatedOwner = ownerAccount.copy(nama = cleanOwner, noTelepon = norm628)
            val ownerRes = repository.upsertUser(updatedOwner)
            if (ownerRes.isFailure) {
                _isBusy.value = false
                emitMessage(ownerRes.exceptionOrNull()?.message ?: "Gagal menyimpan profil Owner.")
                return@launch
            }
            sessionPrefs.saveOwnerProfileBackup(cleanOwner, updatedOwner.fotoUrl)

            val updatedStore = storeSettings.value.copy(
                namaWarung = cleanStore,
                alamat = address.trim(),
                noTelepon = phone08,
                catatanStruk = receiptNote.trim().ifBlank { storeSettings.value.catatanStruk }
            )
            val storeRes = repository.saveStoreSettings(updatedStore)
            sessionPrefs.saveStoreProfileBackup(
                updatedStore.namaWarung,
                updatedStore.alamat,
                updatedStore.noTelepon,
                updatedStore.catatanStruk,
                updatedStore.logoUrl
            )
            sessionPrefs.setProfileSetupCompleted(true)
            _isBusy.value = false
            storeRes.onSuccess {
                emitMessage("Profil toko tersimpan!")
                onDone()
            }.onFailure { err ->
                emitMessage("Profil tersimpan (${PrivateApiClient.extractReadableError(err)}).")
                onDone()
            }
        }
    }

    fun testPrint(settings: StoreSettings) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mengirim tes cetak ke printer..."
            val res = EscPosPrinterManager.testPrint(context, settings)
            _isBusy.value = false
            res.onSuccess { emitMessage(it) }
                .onFailure { emitMessage("Tes Print gagal: ${it.message}") }
        }
    }

    fun printTransactionReceipt(transaction: TransactionRecord) {
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mencetak struk..."
            val res = EscPosPrinterManager.printReceipt(context, transaction, storeSettings.value)
            _isBusy.value = false
            res.onSuccess { emitMessage(it) }
                .onFailure { emitMessage("Gagal cetak struk: ${it.message}") }
        }
    }

    fun printBarcodeLabels(
        products: List<Product>,
        isQrCode: Boolean,
        onDone: () -> Unit = {}
    ) {
        if (products.isEmpty()) {
            emitMessage("Pilih minimal 1 produk untuk dicetak labelnya.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Mencetak ${products.size} sticker label thermal..."
            val res = EscPosPrinterManager.printBarcodeLabels(context, products, isQrCode, storeSettings.value)
            _isBusy.value = false
            res.onSuccess {
                emitMessage(it)
                onDone()
            }.onFailure {
                emitMessage("Gagal cetak label thermal: ${it.message}")
            }
        }
    }

    fun sendReceiptViaWhatsApp(
        transaction: TransactionRecord,
        customerPhone: String,
        asImage: Boolean
    ) {
        val settings = storeSettings.value
        if (!asImage) {
            val res = WhatsAppManager.sendReceiptText(
                context,
                transaction,
                settings,
                customerPhone,
                settings.waPreferBusiness
            )
            res.onSuccess { emitMessage(it) }
                .onFailure { emitMessage("Gagal membuka WhatsApp: ${it.message}") }
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Menyiapkan gambar struk..."
            val intentRes = withContext(Dispatchers.IO) {
                runCatching {
                    WhatsAppManager.buildReceiptImageIntent(
                        context = context,
                        transaction = transaction,
                        settings = settings,
                        customerPhone = customerPhone,
                        preferBusiness = settings.waPreferBusiness
                    )
                }
            }
            _isBusy.value = false
            intentRes.onSuccess { intent ->
                runCatching {
                    context.startActivity(intent)
                    emitMessage("Mengirim gambar struk ke WhatsApp...")
                }.onFailure { err ->
                    emitMessage("Gagal membuka WhatsApp: ${err.message}")
                }
            }.onFailure { err ->
                emitMessage("Gagal membuat gambar struk: ${err.message}")
            }
        }
    }

    fun saveWhatsAppConfig(storeNumber: String, preferBusiness: Boolean) {
        viewModelScope.launch {
            sessionPrefs.saveWhatsAppConfig(storeNumber, preferBusiness)
            emitMessage("Pengaturan WhatsApp berhasil disimpan!")
        }
    }

    fun testWhatsAppConnection(phone: String, preferBusiness: Boolean) {
        val storeName = storeSettings.value.namaWarung.ifBlank { "Kasir KU" }
        val res = WhatsAppManager.openDirectWhatsAppChat(
            context = context,
            phone = phone,
            message = "Halo, ini adalah pesan tes koneksi WhatsApp dari aplikasi POS *$storeName* (Kasir KU).",
            preferBusiness = preferBusiness
        )
        res.onSuccess { emitMessage(it) }
            .onFailure { emitMessage("Tes WhatsApp gagal: ${it.message}") }
    }

    // --- Retur Penjualan & Penyesuaian Nota + Poin, Voucher & Member Loyalty ---

    fun saveLoyaltyConfig(config: LoyaltyConfig, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.saveLoyaltyConfig(config).onSuccess {
                logActivity(
                    category = "Loyalty",
                    actionTitle = "Simpan Aturan Loyalty",
                    description = "Rate Rp ${Formatters.number(config.earnStepRp)} = ${config.pointsPerStep} poin • 1 poin = Rp ${Formatters.number(config.redeemValuePerPointRp)}"
                )
                emitMessage("Pengaturan Poin & Tingkatan Member tersimpan!")
                onDone()
            }.onFailure {
                emitMessage("Gagal menyimpan pengaturan loyalty: ${it.message}")
            }
        }
    }

    fun savePromoVoucher(voucher: PromoVoucher, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.upsertPromoVoucher(voucher).onSuccess {
                logActivity(
                    category = "Promo",
                    actionTitle = "Simpan Voucher ${voucher.normalizedCode}",
                    description = "${voucher.name} (${voucher.discountType}: ${voucher.discountValue})"
                )
                emitMessage("Voucher '${voucher.normalizedCode}' berhasil disimpan!")
                onDone()
            }.onFailure {
                emitMessage(it.message ?: "Gagal menyimpan voucher.")
            }
        }
    }

    fun togglePromoVoucher(voucher: PromoVoucher) {
        viewModelScope.launch {
            val toggled = voucher.copy(active = !voucher.active, updatedAtMs = System.currentTimeMillis())
            repository.upsertPromoVoucher(toggled).onSuccess {
                emitMessage("Voucher ${toggled.normalizedCode} ${if (toggled.active) "diaktifkan" else "dinonaktifkan"}.")
            }.onFailure {
                emitMessage(it.message ?: "Gagal mengubah status voucher.")
            }
        }
    }

    fun deletePromoVoucher(voucher: PromoVoucher) {
        viewModelScope.launch {
            repository.deletePromoVoucher(voucher.id).onSuccess {
                logActivity("Promo", "Hapus Voucher", "Hapus voucher ${voucher.normalizedCode}")
                emitMessage("Voucher '${voucher.normalizedCode}' dihapus.")
            }.onFailure {
                emitMessage("Gagal menghapus voucher: ${it.message}")
            }
        }
    }

    fun adjustCustomerLoyalty(
        customerId: String,
        pointsDelta: Int,
        creditDelta: Long,
        tierOverride: String? = null,
        reason: String = "Penyesuaian manual",
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.adjustCustomerLoyalty(customerId, pointsDelta, creditDelta, tierOverride).onSuccess { updated ->
                logActivity(
                    category = "Loyalty",
                    actionTitle = "Penyesuaian Pelanggan",
                    description = "${updated.nama}: poin=${updated.loyaltyPoints}, saldo=${Formatters.rupiah(updated.creditBalance)} ($reason)"
                )
                emitMessage("Data loyalty '${updated.nama}' diperbarui!")
                onDone()
            }.onFailure {
                emitMessage(it.message ?: "Gagal memperbarui loyalty pelanggan.")
            }
        }
    }

    fun submitSalesReturn(
        transactionId: String,
        returnedItems: List<ReturnedLineItem>,
        resolutionMode: ReturnResolutionMode,
        paymentMethod: String,
        exchangeItems: List<CartItem> = emptyList(),
        exchangeDifferenceSettlement: String = "Tunai",
        alasan: String,
        catatan: String,
        onSuccess: (SalesReturnRecord) -> Unit
    ) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            _busyMessage.value = "Memproses retur & pemulihan stok gudang..."
            val petugas = currentUser.value?.nama ?: "Kasir"
            val res = repository.processSalesReturn(
                transactionId = transactionId,
                returnedItems = returnedItems,
                resolutionMode = resolutionMode,
                paymentMethod = paymentMethod,
                exchangeItems = exchangeItems,
                exchangeDifferenceSettlement = exchangeDifferenceSettlement,
                alasan = alasan,
                catatan = catatan,
                petugas = petugas
            )
            _isBusy.value = false
            res.onSuccess { record ->
                logActivity(
                    category = "Retur",
                    actionTitle = "Retur ${record.modeEnum().shortLabel}",
                    description = "${record.id} (${record.transactionId.takeLast(6)}) • Nilai ${Formatters.rupiah(record.totalReturnValue)} • Stok pulih ${record.stockRestoredCount} unit"
                )
                emitMessage("Retur ${record.id} berhasil diproses (${record.stockRestoredCount} unit stok dipulihkan)!")
                onSuccess(record)
            }.onFailure { err ->
                emitMessage(err.message ?: "Gagal memproses retur penjualan.")
            }
        }
    }

    companion object {
        fun computeSummary(
            transactions: List<TransactionRecord>,
            cashFlows: List<CashFlowRecord>
        ): FinancialSummary {
            val completed = transactions.filter {
                it.status.equals("Selesai", ignoreCase = true) || it.status.equals("Lunas", ignoreCase = true)
            }
            val pemasukanPenjualan = completed.sumOf { it.totalHarga }
            var tunaiPenjualan = 0L
            var nonTunaiPenjualan = 0L
            completed.forEach { trx ->
                val splits = trx.parseSplitPayments()
                if (splits.isNotEmpty()) {
                    splits.forEach { sp ->
                        if (sp.method.equals("Tunai", ignoreCase = true)) {
                            tunaiPenjualan += sp.amount
                        } else {
                            nonTunaiPenjualan += sp.amount
                        }
                    }
                } else if (trx.metodeBayar.equals("Tunai", ignoreCase = true)) {
                    tunaiPenjualan += trx.totalHarga
                } else {
                    nonTunaiPenjualan += trx.totalHarga
                }
            }

            val kasMasuk = cashFlows.filter { it.jenisTransaksi.equals("Masuk", ignoreCase = true) }
            val kasKeluar = cashFlows.filter { it.jenisTransaksi.equals("Keluar", ignoreCase = true) }

            val tunaiMasuk = kasMasuk.filter { it.metode.equals("Tunai", ignoreCase = true) }.sumOf { it.nominal }
            val nonTunaiMasuk = kasMasuk.filter { !it.metode.equals("Tunai", ignoreCase = true) }.sumOf { it.nominal }

            val tunaiKeluar = kasKeluar.filter { it.metode.equals("Tunai", ignoreCase = true) }.sumOf { it.nominal }
            val nonTunaiKeluar = kasKeluar.filter { !it.metode.equals("Tunai", ignoreCase = true) }.sumOf { it.nominal }

            val totalMasukLain = kasMasuk.sumOf { it.nominal }
            val totalKeluar = kasKeluar.sumOf { it.nominal }

            val saldoTunai = tunaiPenjualan + tunaiMasuk - tunaiKeluar
            val saldoNonTunai = nonTunaiPenjualan + nonTunaiMasuk - nonTunaiKeluar

            return FinancialSummary(
                totalSaldo = saldoTunai + saldoNonTunai,
                saldoTunai = saldoTunai,
                saldoNonTunai = saldoNonTunai,
                pemasukanPenjualan = pemasukanPenjualan,
                kasMasukLain = totalMasukLain,
                kasKeluar = totalKeluar,
                labaBersih = pemasukanPenjualan + totalMasukLain - totalKeluar,
                totalTransaksiSelesai = completed.size
            )
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
