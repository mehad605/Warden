package com.warden.app.feature.blocker.ui

import com.warden.app.data.models.Settings
import com.warden.app.data.models.WebsiteBlockProfile
import com.warden.app.data.models.WebsiteBlockerConfig
import com.warden.app.feature.websites.domain.DomainNormalizer

private fun WebsiteBlockerConfig.withUpdatedProfiles(updated: List<WebsiteBlockProfile>): WebsiteBlockerConfig {
    val builtin = updated.firstOrNull { it.isBuiltin }
    return copy(
        isEnabled = true,
        userBlockedDomains = builtin?.domains ?: userBlockedDomains,
        disabledBuiltinDomains = emptyList(),
        whitelistedDomains = emptyList(),
        profiles = updated.map { it.copy(isEnabled = true, disabledBuiltinDomains = emptyList()) },
    )
}

/** Creates a new permanently-active custom website-blocking profile with [profileId] and [name]. */
data class CreateWebsiteProfile(
    val profileId: String,
    val name: String,
) : BlockerAction() {
    override fun applyTo(
        current: Settings,
        nowMs: Long,
    ): Settings {
        val cleanName = name.trim().take(MAX_PROFILE_NAME_LENGTH)
        if (cleanName.isEmpty()) return current
        val existing = current.websiteBlockerConfig.effectiveProfiles()
        if (existing.any { it.id == profileId }) return current
        val newProfile =
            WebsiteBlockProfile(
                id = profileId,
                name = cleanName,
                isEnabled = true,
                isBuiltin = false,
            )
        return current.copy(
            websiteBlockerConfig = current.websiteBlockerConfig.withUpdatedProfiles(existing + newProfile),
        )
    }

    companion object {
        /** Maximum character length for a custom profile display name. */
        const val MAX_PROFILE_NAME_LENGTH: Int = 40
    }
}

/** Renames an existing custom website-blocking profile identified by [profileId]. */
data class RenameWebsiteProfile(
    val profileId: String,
    val newName: String,
) : BlockerAction() {
    override fun applyTo(
        current: Settings,
        nowMs: Long,
    ): Settings {
        val cleanName = newName.trim().take(CreateWebsiteProfile.MAX_PROFILE_NAME_LENGTH)
        if (cleanName.isEmpty()) return current
        val updated =
            current.websiteBlockerConfig.effectiveProfiles().map { profile ->
                if (profile.id == profileId && !profile.isBuiltin) profile.copy(name = cleanName) else profile
            }
        return current.copy(websiteBlockerConfig = current.websiteBlockerConfig.withUpdatedProfiles(updated))
    }
}

/** Permanently adds a normalized URL/domain [rawDomain] to the website profile [profileId]. */
data class AddDomainToProfile(
    val profileId: String,
    val rawDomain: String,
) : BlockerAction() {
    override fun applyTo(
        current: Settings,
        nowMs: Long,
    ): Settings {
        val domain = DomainNormalizer.normalizeHostOrNull(rawDomain) ?: return current
        val updated =
            current.websiteBlockerConfig.effectiveProfiles().map { profile ->
                if (profile.id != profileId) {
                    profile
                } else {
                    val nextDomains = if (domain in profile.domains) profile.domains else profile.domains + domain
                    profile.copy(isEnabled = true, domains = nextDomains, disabledBuiltinDomains = emptyList())
                }
            }
        return current.copy(websiteBlockerConfig = current.websiteBlockerConfig.withUpdatedProfiles(updated))
    }
}
