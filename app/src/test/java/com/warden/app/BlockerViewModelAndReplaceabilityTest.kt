package com.warden.app

import com.warden.app.core.data.SettingsJsonCodec
import com.warden.app.core.data.SettingsRepository
import com.warden.app.core.platform.Clock
import com.warden.app.data.models.Settings
import com.warden.app.feature.blocker.ui.AddDomainToProfile
import com.warden.app.feature.blocker.ui.BlockerAction
import com.warden.app.feature.blocker.ui.BlockerViewModel
import com.warden.app.feature.blocker.ui.CreateWebsiteProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies [BlockerViewModel] actions and replaceability behind [SettingsRepository] with a
 * zero-disk in-memory backend.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class BlockerViewModelAndReplaceabilityTest {
    private class InMemorySettingsRepository(
        initial: Settings = Settings(),
    ) : SettingsRepository {
        private val state = MutableStateFlow(initial)
        override val settings: StateFlow<Settings> = state.asStateFlow()

        override suspend fun update(transform: (Settings) -> Settings): Settings {
            val next = transform(state.value)
            state.value = next
            return next
        }

        override suspend fun exportJson(includePassword: Boolean): String {
            val payload = SettingsJsonCodec.prepareForExport(state.value, includePassword)
            return SettingsJsonCodec.encode(payload)
        }

        override suspend fun importJson(json: String): Boolean {
            val parsed = SettingsJsonCodec.decodeOrNull(json) ?: return false
            state.value = SettingsJsonCodec.mergeImported(state.value, parsed)
            return true
        }
    }

    private class MutableClock(
        var nowMs: Long = 1_000_000L,
    ) : Clock {
        override fun currentTimeMillis(): Long = nowMs

        override fun uptimeMillis(): Long = nowMs
    }

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var clock: MutableClock
    private lateinit var repository: InMemorySettingsRepository
    private lateinit var viewModel: BlockerViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        clock = MutableClock()
        repository = InMemorySettingsRepository()
        viewModel = BlockerViewModel(repository, clock)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun c3_c4_c5_c8_managesToggleKeywordsWhitelistAndGracePeriod() =
        runTest(testDispatcher) {
            viewModel.dispatch(BlockerAction.SetBlockerActive(true))
            viewModel.dispatch(BlockerAction.AddBlockedKeyword("  Shorts "))
            viewModel.dispatch(BlockerAction.AddBlockedKeyword("shorts"))
            viewModel.dispatch(BlockerAction.AddWhitelistedKeyword("Basketball Shorts"))
            viewModel.dispatch(BlockerAction.SetGracePeriodSeconds(4))
            advanceUntilIdle()

            val state = viewModel.settings.value
            assertTrue(state.keywordBlockerConfig.isActive)
            assertEquals(listOf("shorts"), state.keywordBlockerConfig.blockedKeywords)
            assertEquals(listOf("basketball shorts"), state.keywordBlockerConfig.whitelistedKeywords)
            assertEquals(4, state.ignoreGracePeriodSeconds)

            viewModel.dispatch(BlockerAction.RemoveBlockedKeyword("SHORTS"))
            viewModel.dispatch(BlockerAction.RemoveWhitelistedKeyword("basketball shorts"))
            advanceUntilIdle()

            assertTrue(
                viewModel.settings.value.keywordBlockerConfig.blockedKeywords
                    .isEmpty(),
            )
            assertTrue(
                viewModel.settings.value.keywordBlockerConfig.whitelistedKeywords
                    .isEmpty(),
            )
        }

    @Test
    fun c9_c10_managesPasswordHashAndAntiUninstallTimestamps() =
        runTest(testDispatcher) {
            assertTrue("No password set should allow verify", viewModel.verifyPassword("anything"))

            viewModel.dispatch(BlockerAction.SetPassword("secret1"))
            viewModel.dispatch(BlockerAction.RecordAdminActivationRequest)
            viewModel.dispatch(BlockerAction.SetAntiUninstallEnabled(true))
            advanceUntilIdle()

            assertTrue(viewModel.verifyPassword("secret1"))
            assertFalse(viewModel.verifyPassword("wrong1"))
            assertEquals(clock.nowMs, viewModel.settings.value.deviceAdminActivationRequestedAt)
            assertTrue(viewModel.settings.value.antiUninstallEnabled)

            viewModel.dispatch(BlockerAction.SetPassword(null))
            advanceUntilIdle()
            assertNull(viewModel.settings.value.passwordHash)
        }

    @Test
    fun c15_managesPermanentWebsiteProfilesAndOfflineBackupExportImport() =
        runTest(testDispatcher) {
            viewModel.dispatch(BlockerAction.SetPassword("secret1"))
            viewModel.dispatch(CreateWebsiteProfile("custom_news", "News"))
            viewModel.dispatch(AddDomainToProfile("custom_news", "https://www.example.com/feed"))
            advanceUntilIdle()

            val profiles =
                viewModel.settings.value.websiteBlockerConfig
                    .effectiveProfiles()
            assertEquals(2, profiles.size)
            assertTrue(profiles.all { it.isEnabled })
            assertEquals(listOf("example.com"), profiles[1].domains)

            val exported = viewModel.exportSettingsJson(includePassword = false)
            assertFalse(exported.contains("passwordHash"))
            assertTrue(viewModel.importSettingsJson(exported))
        }
}
