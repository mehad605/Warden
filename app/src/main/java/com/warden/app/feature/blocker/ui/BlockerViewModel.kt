package com.warden.app.feature.blocker.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.warden.app.core.data.SettingsRepository
import com.warden.app.core.platform.Clock
import com.warden.app.data.models.Settings
import com.warden.app.feature.security.domain.PasswordPolicy
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Offline dashboard ViewModel exposing reactive [Settings] state and explicit domain actions.
 */
class BlockerViewModel(
    private val settingsRepository: SettingsRepository,
    private val clock: Clock,
) : ViewModel() {
    /** Single reactive state stream for the dashboard UI. */
    val settings: StateFlow<Settings> = settingsRepository.settings

    /** Dispatches a self-reducing [action] to [SettingsRepository]. */
    fun dispatch(action: BlockerAction) {
        viewModelScope.launch {
            val nowMs = clock.currentTimeMillis()
            settingsRepository.update { current -> action.applyTo(current, nowMs) }
        }
    }

    /** Verifies [candidate] against the stored SHA-256 password hash. */
    fun verifyPassword(candidate: String): Boolean = PasswordPolicy.verify(candidate, settings.value.passwordHash)

    /** Serializes current settings for backup export. */
    suspend fun exportSettingsJson(includePassword: Boolean): String = settingsRepository.exportJson(includePassword)

    /** Imports backup [json] using merge-only semantics. */
    suspend fun importSettingsJson(json: String): Boolean = settingsRepository.importJson(json)

    /** Factory constructing [BlockerViewModel] with explicit dependencies from `AppContainer`. */
    class Factory(
        private val settingsRepository: SettingsRepository,
        private val clock: Clock,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(BlockerViewModel::class.java)) {
                "Unsupported ViewModel class: ${modelClass.name}"
            }
            return BlockerViewModel(settingsRepository, clock) as T
        }
    }
}
