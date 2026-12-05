package com.warden.app.data.models

/**
 * Single immutable source of truth for all persisted offline Warden application settings.
 *
 * Serialized to `filesDir/datastore/settings.json` by `SettingsJsonCodec` while safely ignoring
 * any deprecated legacy keys from earlier versions on upgrade.
 */
data class Settings(
    val keywordBlockerConfig: KeywordBlocker = KeywordBlocker(),
    val websiteBlockerConfig: WebsiteBlockerConfig = WebsiteBlockerConfig(),
    val passwordHash: String? = null,
    val ignoreGracePeriodSeconds: Int = 2,
    val antiUninstallEnabled: Boolean = false,
    val deviceAdminActivationRequestedAt: Long = 0L,
)
