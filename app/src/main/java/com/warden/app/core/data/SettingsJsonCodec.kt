package com.warden.app.core.data

import com.warden.app.data.models.BlockedEntry
import com.warden.app.data.models.KeywordBlocker
import com.warden.app.data.models.MatchMode
import com.warden.app.data.models.Settings
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Reflection-free JSON encoder/decoder for [Settings] backed by platform `org.json`.
 *
 * Automatically migrates legacy flat `blockedKeywords` into `MatchMode.EXACT` [BlockedEntry]
 * items and safely ignores deprecated AI fields from older backups.
 */
object SettingsJsonCodec {
    private const val KEY_BLOCKER_CONFIG = "keywordBlockerConfig"
    private const val KEY_WEBSITE_CONFIG = "websiteBlockerConfig"
    private const val KEY_IS_ACTIVE = "isActive"
    private const val KEY_BLOCKED_KEYWORDS = "blockedKeywords"
    private const val KEY_BLOCKED_ENTRIES = "blockedEntries"
    private const val KEY_WHITELISTED_KEYWORDS = "whitelistedKeywords"
    private const val KEY_IGNORED_APPS = "ignoredApps"
    private const val KEY_TERM = "term"
    private const val KEY_MODE = "mode"
    private const val KEY_ADDED_AT = "addedAt"
    private const val KEY_PASSWORD_HASH = "passwordHash"
    private const val KEY_GRACE_SECONDS = "ignoreGracePeriodSeconds"
    private const val KEY_ANTI_UNINSTALL = "antiUninstallEnabled"
    private const val KEY_ADMIN_REQUESTED_AT = "deviceAdminActivationRequestedAt"

    /** Serializes [settings] to a UTF-8 JSON string. */
    fun encode(settings: Settings): String =
        JSONObject()
            .apply {
                put(KEY_BLOCKER_CONFIG, encodeBlockerConfig(settings.keywordBlockerConfig))
                put(KEY_WEBSITE_CONFIG, WebsiteConfigJsonCodec.encode(settings.websiteBlockerConfig))
                if (settings.passwordHash != null) put(KEY_PASSWORD_HASH, settings.passwordHash)
                put(KEY_GRACE_SECONDS, settings.ignoreGracePeriodSeconds)
                put(KEY_ANTI_UNINSTALL, settings.antiUninstallEnabled)
                put(KEY_ADMIN_REQUESTED_AT, settings.deviceAdminActivationRequestedAt)
            }.toString()

    private fun encodeBlockerConfig(config: KeywordBlocker): JSONObject {
        val entries = config.effectiveBlockedEntries()
        val entriesJson =
            JSONArray().apply {
                entries.forEach { entry ->
                    put(
                        JSONObject().apply {
                            put(KEY_TERM, entry.term)
                            put(KEY_MODE, entry.mode.wireValue)
                            put(KEY_ADDED_AT, entry.addedAt)
                        },
                    )
                }
            }
        return JSONObject().apply {
            put(KEY_IS_ACTIVE, config.isActive)
            put(KEY_BLOCKED_KEYWORDS, JSONArray(entries.map { it.term }))
            put(KEY_BLOCKED_ENTRIES, entriesJson)
            put(KEY_WHITELISTED_KEYWORDS, JSONArray(config.whitelistedKeywords))
            put(KEY_IGNORED_APPS, JSONArray(config.ignoredApps))
        }
    }

    /**
     * Parses [rawJson] into [Settings], returning `null` if [rawJson] is not a valid JSON object.
     * Missing or deprecated legacy fields fall back safely to [Settings] defaults.
     */
    fun decodeOrNull(rawJson: String): Settings? {
        if (rawJson.isBlank()) return null
        val root =
            try {
                JSONObject(rawJson)
            } catch (_: JSONException) {
                return null
            }
        val config = decodeKeywordBlocker(root.optJSONObject(KEY_BLOCKER_CONFIG))
        val websiteConfig = WebsiteConfigJsonCodec.decode(root.optJSONObject(KEY_WEBSITE_CONFIG))
        return Settings(
            keywordBlockerConfig = config,
            websiteBlockerConfig = websiteConfig,
            passwordHash = root.optNullableString(KEY_PASSWORD_HASH),
            ignoreGracePeriodSeconds = root.optInt(KEY_GRACE_SECONDS, 2),
            antiUninstallEnabled = root.optBoolean(KEY_ANTI_UNINSTALL, false),
            deviceAdminActivationRequestedAt = root.optLong(KEY_ADMIN_REQUESTED_AT, 0L),
        )
    }

    /** Prepares an export snapshot, always clearing device-local anti-uninstall state. */
    fun prepareForExport(
        current: Settings,
        includePassword: Boolean,
    ): Settings =
        current.copy(
            passwordHash = if (includePassword) current.passwordHash else null,
            antiUninstallEnabled = false,
            deviceAdminActivationRequestedAt = 0L,
        )

    /**
     * Merges [imported] into [current] using merge-only semantics for blocker state and lists
     * so importing a backup cannot weaken existing protection.
     */
    fun mergeImported(
        current: Settings,
        imported: Settings,
    ): Settings {
        val curCfg = current.keywordBlockerConfig
        val impCfg = imported.keywordBlockerConfig
        val mergedEntries = mergeEntries(curCfg.effectiveBlockedEntries(), impCfg.effectiveBlockedEntries())
        val mergedConfig =
            curCfg.copy(
                isActive = curCfg.isActive || impCfg.isActive,
                blockedKeywords = mergedEntries.map { it.term },
                blockedEntries = mergedEntries,
                whitelistedKeywords = (curCfg.whitelistedKeywords + impCfg.whitelistedKeywords).distinct(),
                ignoredApps = (curCfg.ignoredApps + impCfg.ignoredApps).distinct(),
            )
        val mergedWebsite = WebsiteConfigJsonCodec.mergeImported(current.websiteBlockerConfig, imported.websiteBlockerConfig)
        return imported.copy(keywordBlockerConfig = mergedConfig, websiteBlockerConfig = mergedWebsite)
    }

    private fun decodeKeywordBlocker(blockerObj: JSONObject?): KeywordBlocker {
        val legacyTerms = blockerObj?.optJSONArray(KEY_BLOCKED_KEYWORDS).toStringList()
        val parsedEntries = blockerObj?.optJSONArray(KEY_BLOCKED_ENTRIES).toBlockedEntries()
        val entries =
            if (parsedEntries != null) {
                parsedEntries
            } else {
                legacyTerms.distinct().map { BlockedEntry(term = it, mode = MatchMode.EXACT, addedAt = 0L) }
            }
        return KeywordBlocker(
            isActive = blockerObj?.optBoolean(KEY_IS_ACTIVE, false) ?: false,
            blockedKeywords = entries.map { it.term },
            whitelistedKeywords = blockerObj?.optJSONArray(KEY_WHITELISTED_KEYWORDS).toStringList(),
            ignoredApps = blockerObj?.optJSONArray(KEY_IGNORED_APPS).toStringList(),
            blockedEntries = entries,
        )
    }

    private fun mergeEntries(
        current: List<BlockedEntry>,
        incoming: List<BlockedEntry>,
    ): List<BlockedEntry> {
        val byTerm = LinkedHashMap<String, BlockedEntry>()
        current.forEach { byTerm[it.term] = it }
        incoming.forEach { entry ->
            val existing = byTerm[entry.term]
            byTerm[entry.term] =
                if (existing == null) {
                    entry
                } else {
                    val isContains = existing.mode == MatchMode.CONTAINS || entry.mode == MatchMode.CONTAINS
                    val mode = if (isContains) MatchMode.CONTAINS else MatchMode.EXACT
                    existing.copy(mode = mode, addedAt = maxOf(existing.addedAt, entry.addedAt))
                }
        }
        return byTerm.values.toList()
    }

    private fun JSONArray?.toBlockedEntries(): List<BlockedEntry>? {
        if (this == null) return null
        val seen = LinkedHashMap<String, BlockedEntry>()
        for (i in 0 until length()) {
            val item = optJSONObject(i)
            val term = item?.optString(KEY_TERM, "")?.trim().orEmpty()
            if (item != null && term.isNotEmpty()) {
                val mode = MatchMode.fromWire(item.optString(KEY_MODE, MatchMode.EXACT.wireValue))
                val addedAt = item.optLong(KEY_ADDED_AT, 0L)
                seen[term] = BlockedEntry(term = term, mode = mode, addedAt = addedAt)
            }
        }
        return seen.values.toList()
    }

    private fun JSONObject.optNullableString(key: String): String? = if (!has(key) || isNull(key)) null else optString(key)

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList(length()) {
            for (i in 0 until length()) {
                if (!isNull(i)) add(optString(i))
            }
        }
    }
}
