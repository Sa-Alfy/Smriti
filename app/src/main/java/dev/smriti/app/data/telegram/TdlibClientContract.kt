package dev.smriti.app.data.telegram

/**
 * Minimal contract for the Phase 1 M2 TDLib client layer.
 *
 * No TDLib native library is linked yet; [NoOpTelegramClient] satisfies this
 * contract during scaffold/CI verification with zero network or login activity.
 */
internal interface TdlibClientContract {
    val authState: TdlibAuthState

    fun start(config: TdlibConfig)
    fun submitPhoneNumber(phoneNumberE164: String)
    fun submitCode(smsCode: String)
    fun submitPassword(twoFactorPassword: String)
    fun stop()
}

/**
 * Helper for strictly honoring Telegram `FLOOD_WAIT_X` server backoff directives.
 */
internal object FloodWaitPolicy {
    /**
     * Computes the earliest UTC epoch millisecond when the queue may dispatch again.
     * Enforces non-negative wait and jitter values (no busy-retry).
     */
    fun nextRetryAtMillis(
        nowMillis: Long,
        retryAfterSeconds: Long,
        jitterMillis: Long = 0L
    ): Long {
        val safeWaitMillis = retryAfterSeconds.coerceAtLeast(0L) * 1000L
        val safeJitterMillis = jitterMillis.coerceAtLeast(0L)
        return nowMillis + safeWaitMillis + safeJitterMillis
    }
}
