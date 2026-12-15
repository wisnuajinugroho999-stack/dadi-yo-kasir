package com.example.sync

/**
 * Kode Spesial Stabilisasi Sinkronisasi Jaringan Lemah:
 * - Mengukur latensi aktual tiap respons server hosting dan secara adaptif mengecilkan ukuran batch (120 -> 35 baris)
 *   agar payload tetap ringan dan tidak timeout saat sinyal internet lemah/lambat.
 * - Menerapkan retry otomatis dengan jittered exponential backoff hanya untuk error jaringan/server sementara.
 */
object WeakNetworkSyncStabilizer {
    const val DEFAULT_BATCH_SIZE = 120
    const val WEAK_NETWORK_BATCH_SIZE = 35
    const val DEFAULT_PAGE_SIZE = 200
    const val WEAK_NETWORK_PAGE_SIZE = 80
    const val HIGH_LATENCY_THRESHOLD_MS = 3_000L
    const val MAX_RETRY_ATTEMPTS = 3
    const val MAX_RETRYABLE_RATE_LIMIT_SEC = 15L

    @Volatile
    var lastObservedLatencyMs: Long = 0L
        private set

    @Volatile
    var weakNetworkDetected: Boolean = false
        private set

    fun recordLatency(latencyMs: Long, succeeded: Boolean) {
        lastObservedLatencyMs = latencyMs.coerceAtLeast(0L)
        weakNetworkDetected = !succeeded || lastObservedLatencyMs >= HIGH_LATENCY_THRESHOLD_MS
    }

    fun resetHealth() {
        lastObservedLatencyMs = 0L
        weakNetworkDetected = false
    }

    fun recommendedBatchSize(): Int =
        if (weakNetworkDetected) WEAK_NETWORK_BATCH_SIZE else DEFAULT_BATCH_SIZE

    fun recommendedPageSize(): Int =
        if (weakNetworkDetected) WEAK_NETWORK_PAGE_SIZE else DEFAULT_PAGE_SIZE

    fun shouldRetryTransientException(err: Throwable): Boolean {
        if (err is com.example.data.remote.PrivateApiException) {
            if (err.statusCode == 429) {
                return err.retryAfterSeconds <= MAX_RETRYABLE_RATE_LIMIT_SEC
            }
            return err.statusCode in setOf(408, 502, 503, 504)
        }
        return err is java.net.SocketTimeoutException ||
            err is java.net.ConnectException ||
            err is java.net.UnknownHostException ||
            err is java.net.SocketException ||
            err is java.io.InterruptedIOException ||
            err is java.io.IOException ||
            err.cause is java.io.IOException
    }

    fun computeBackoffDelayMs(
        attemptIndex: Int,
        jitterMs: Long = kotlin.random.Random.nextLong(120L, 450L)
    ): Long {
        val base = when (attemptIndex.coerceAtLeast(0)) {
            0 -> 1_200L
            1 -> 2_500L
            else -> 5_000L
        }
        return base + jitterMs.coerceAtLeast(0L)
    }

    suspend fun <T> executeWithWeakNetworkRetry(
        maxAttempts: Int = MAX_RETRY_ATTEMPTS,
        block: suspend (attemptIndex: Int) -> T
    ): T {
        val safeAttempts = maxAttempts.coerceAtLeast(1)
        var lastError: Throwable? = null
        for (attempt in 0 until safeAttempts) {
            val startMs = System.currentTimeMillis()
            try {
                val result = block(attempt)
                recordLatency(System.currentTimeMillis() - startMs, succeeded = true)
                return result
            } catch (err: Throwable) {
                recordLatency(System.currentTimeMillis() - startMs, succeeded = false)
                lastError = err
                val canRetry = attempt < (safeAttempts - 1) && shouldRetryTransientException(err)
                if (!canRetry) {
                    throw err
                }
                val retryAfterMs = (err as? com.example.data.remote.PrivateApiException)
                    ?.takeIf { it.statusCode == 429 && it.retryAfterSeconds > 0L }
                    ?.let { (it.retryAfterSeconds.coerceAtMost(MAX_RETRYABLE_RATE_LIMIT_SEC) * 1000L) + 150L }
                kotlinx.coroutines.delay(retryAfterMs ?: computeBackoffDelayMs(attempt))
            }
        }
        throw (lastError ?: java.io.IOException("Koneksi tidak stabil saat sinkronisasi."))
    }
}
