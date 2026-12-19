package dev.smriti.app.data.telegram

/**
 * Authorization state machine matching Phase 1 M2 (`docs/PHASE1.md`).
 *
 * QR-code login is intentionally omitted per the identity-split rule:
 * the expendable uploader account authenticates via SMS code only.
 */
internal sealed interface TdlibAuthState {
    data object Uninitialized : TdlibAuthState
    data object WaitTdlibParameters : TdlibAuthState
    data object WaitPhoneNumber : TdlibAuthState
    data object WaitCode : TdlibAuthState
    data object WaitPassword : TdlibAuthState
    data object Ready : TdlibAuthState
    data object LoggingOut : TdlibAuthState
    data object Closing : TdlibAuthState
    data object Closed : TdlibAuthState
    data class Error(val code: Int, val message: String) : TdlibAuthState
}
