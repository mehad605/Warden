package com.warden.app.core.data

import com.warden.app.data.models.WebsiteBlockProfile
import com.warden.app.data.models.WebsiteBlockerConfig
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reflection-free JSON serializer, decoder, and merge-safe backup combiner for
 * permanent, always-on [WebsiteBlockerConfig] and its [WebsiteBlockProfile] list.
 */
internal object WebsiteConfigJsonCodec {
    private const val KEY_ENABLED = "isEnabled"
    private const val KEY_USER_DOMAINS = "userBlockedDomains"
    private const val KEY_PROFILES = "profiles"
    private const val KEY_PROFILE_ID = "id"
    private const val KEY_PROFILE_NAME = "name"
    private const val KEY_PROFILE_BUILTIN = "isBuiltin"
    private const val KEY_PROFILE_DOMAINS = "domains"

    /** Encodes [website] and its profile list into a backward-compatible JSON object. */
    internal fun encode(website: WebsiteBlockerConfig): JSONObject {
        val builtin = website.profiles.firstOrNull { it.isBuiltin }
        val userDomains = builtin?.domains ?: website.userBlockedDomains
        return JSONObject().apply {
            put(KEY_ENABLED, true)
            put(KEY_USER_DOMAINS, JSONArray(userDomains))
            if (website.profiles.isNotEmpty()) {
                put(KEY_PROFILES, encodeProfiles(website.profiles))
            }
        }
    }

    /** Decodes a persisted website blocker JSON object, enforcing permanent always-on blocking. */
    internal fun decode(obj: JSONObject?): WebsiteBlockerConfig {
        if (obj == null) return WebsiteBlockerConfig()
        val parsedProfiles = decodeProfiles(obj.optJSONArray(KEY_PROFILES))
        return WebsiteBlockerConfig(
            isEnabled = true,
            userBlockedDomains = obj.optJSONArray(KEY_USER_DOMAINS).toStringList().distinct(),
            disabledBuiltinDomains = emptyList(),
            whitelistedDomains = emptyList(),
            profiles = parsedProfiles,
        )
    }

    /** Merges [imported] into [current] using union-only semantics so websites can never be weakened. */
    internal fun mergeImported(
        current: WebsiteBlockerConfig,
        imported: WebsiteBlockerConfig,
    ): WebsiteBlockerConfig {
        val mergedProfiles = mergeProfiles(current.effectiveProfiles(), imported.effectiveProfiles())
        val builtin = mergedProfiles.firstOrNull { it.isBuiltin }
        return WebsiteBlockerConfig(
            isEnabled = true,
            userBlockedDomains = builtin?.domains ?: (current.userBlockedDomains + imported.userBlockedDomains).distinct(),
            disabledBuiltinDomains = emptyList(),
            whitelistedDomains = emptyList(),
            profiles = mergedProfiles,
        )
    }

    private fun encodeProfiles(profiles: List<WebsiteBlockProfile>): JSONArray =
        JSONArray().apply {
            profiles.forEach { profile ->
                put(
                    JSONObject().apply {
                        put(KEY_PROFILE_ID, profile.id)
                        put(KEY_PROFILE_NAME, profile.name)
                        put(KEY_ENABLED, true)
                        put(KEY_PROFILE_BUILTIN, profile.isBuiltin)
                        put(KEY_PROFILE_DOMAINS, JSONArray(profile.domains))
                    },
                )
            }
        }

    private fun decodeProfiles(arr: JSONArray?): List<WebsiteBlockProfile> {
        if (arr == null) return emptyList()
        val seen = LinkedHashMap<String, WebsiteBlockProfile>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString(KEY_PROFILE_ID, "").trim()
            val name = item.optString(KEY_PROFILE_NAME, "").trim()
            if (id.isNotEmpty() && name.isNotEmpty()) {
                seen[id] =
                    WebsiteBlockProfile(
                        id = id,
                        name = name,
                        isEnabled = true,
                        isBuiltin = item.optBoolean(KEY_PROFILE_BUILTIN, id == WebsiteBlockProfile.BUILTIN_ADULT_ID),
                        domains = item.optJSONArray(KEY_PROFILE_DOMAINS).toStringList().distinct(),
                        disabledBuiltinDomains = emptyList(),
                    )
            }
        }
        return seen.values.toList()
    }

    private fun mergeProfiles(
        current: List<WebsiteBlockProfile>,
        incoming: List<WebsiteBlockProfile>,
    ): List<WebsiteBlockProfile> {
        val byId = LinkedHashMap<String, WebsiteBlockProfile>()
        current.forEach { byId[it.id] = it.copy(isEnabled = true, disabledBuiltinDomains = emptyList()) }
        incoming.forEach { imp ->
            val cur = byId[imp.id]
            byId[imp.id] =
                if (cur == null) {
                    imp.copy(isEnabled = true, disabledBuiltinDomains = emptyList())
                } else {
                    cur.copy(
                        isEnabled = true,
                        domains = (cur.domains + imp.domains).distinct(),
                        disabledBuiltinDomains = emptyList(),
                    )
                }
        }
        return byId.values.toList()
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList(length()) {
            for (i in 0 until length()) {
                if (!isNull(i)) add(optString(i))
            }
        }
    }
}
