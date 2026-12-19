package dev.smriti.app.data.telegram

/**
 * Safe placeholder implementation for M2 prep.
 *
 * Performs no network calls, reads no credentials, and never attempts login.
 * Will be replaced by the real `org.drinkless.tdlib` adapter once `libtdjni.so`
 * is integrated locally for M2.
 */
internal class NoOpTelegramClient : TdlibClientContract {
    override var authState: TdlibAuthState = TdlibAuthState.Uninitialized
        private set

    override fun start(config: TdlibConfig) {
        authState = if (config.hasCredentials()) {
            TdlibAuthState.WaitTdlibParameters
        } else {
            TdlibAuthState.Error(
                code = ERROR_MISSING_CREDENTIALS,
                message = "TDLib credentials not configured in local.properties"
            )
        }
    }

    override fun submitPhoneNumber(phoneNumberE164: String) {
        // No-op until TDLib native bindings are wired in M2.
    }

    override fun submitCode(smsCode: String) {
        // No-op until TDLib native bindings are wired in M2.
    }

    override fun submitPassword(twoFactorPassword: String) {
        // No-op until TDLib native bindings are wired in M2.
    }

    override fun stop() {
        authState = TdlibAuthState.Closed
    }

    companion object {
        const val ERROR_MISSING_CREDENTIALS = -1
    }
}
