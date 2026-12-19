package dev.smriti.app.data.telegram

import java.io.File

/**
 * Runtime configuration for initializing TDLib in app-private storage.
 *
 * Credentials MUST come from local untracked `local.properties` via `BuildConfig`
 * and are never hardcoded, committed, or logged.
 */
internal data class TdlibConfig(
    val apiId: Int,
    val apiHash: String,
    val databaseDirectory: File,
    val filesDirectory: File,
    val deviceModel: String = "Android",
    val systemLanguageCode: String = "en",
    val applicationVersion: String = "0.1.0-spike",
    val useMessageDatabase: Boolean = true,
    val useSecretChats: Boolean = false
) {
    /** Returns true only when non-placeholder local Telegram API credentials are present. */
    fun hasCredentials(): Boolean = apiId > 0 && apiHash.isNotBlank()

    override fun toString(): String =
        "TdlibConfig(hasCredentials=${hasCredentials()}, db=${databaseDirectory.name}, files=${filesDirectory.name})"

    companion object {
        const val ROOT_DIR_NAME = "tdlib"
        const val DB_DIR_NAME = "db"
        const val FILES_DIR_NAME = "files"

        /**
         * Builds a config rooted under app-private [appFilesDir] (`Context.filesDir`),
         * which is excluded from cloud/ADB backups when `android:allowBackup="false"`.
         */
        fun fromAppFilesDir(
            appFilesDir: File,
            apiId: Int,
            apiHash: String,
            applicationVersion: String
        ): TdlibConfig {
            val root = File(appFilesDir, ROOT_DIR_NAME)
            return TdlibConfig(
                apiId = apiId,
                apiHash = apiHash,
                databaseDirectory = File(root, DB_DIR_NAME),
                filesDirectory = File(root, FILES_DIR_NAME),
                applicationVersion = applicationVersion
            )
        }
    }
}
