package com.warden.app.feature.blocker.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.warden.app.R
import com.warden.app.core.di.AppContainer
import com.warden.app.core.di.AppContainerProvider
import com.warden.app.data.models.Settings
import com.warden.app.databinding.FragmentKeywordBlockerBinding
import com.warden.app.feature.onboarding.ui.OnboardingSpotlightController
import com.warden.app.services.WardenService
import com.warden.app.ui.legal.LegalConsentDialog
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Single unified offline Sentinel dashboard fragment wiring [FragmentKeywordBlockerBinding],
 * [BlockerViewModel], [DashboardControllers], and [OnboardingSpotlightController].
 */
class KeywordBlockerFragment : Fragment() {
    @Suppress("ktlint:standard:backing-property-naming")
    private var _binding: FragmentKeywordBlockerBinding? = null
    private val binding get() = requireNotNull(_binding)

    private val container: AppContainer by lazy { (requireContext().applicationContext as AppContainerProvider).container }
    private val viewModel: BlockerViewModel by activityViewModels {
        BlockerViewModel.Factory(container.settingsRepository, container.clock)
    }

    private var isUpdatingUi = false
    private var pendingExportJson: String? = null
    private var controllers: DashboardControllers? = null
    private var navigationBinder: SentinelNavigationBinder? = null
    private var spotlightController: OnboardingSpotlightController? = null

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val json = pendingExportJson
            pendingExportJson = null
            if (uri != null && json != null) {
                controllers?.backupController?.writeExportedJson(uri, json)
            } else if (uri != null) {
                Toast.makeText(requireContext(), R.string.failed_to_export_data, Toast.LENGTH_SHORT).show()
            }
        }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { controllers?.backupController?.readImportJson(it, viewModel::importSettingsJson) }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentKeywordBlockerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        controllers =
            DashboardControllers.create(
                context = requireContext(),
                scope = viewLifecycleOwner.lifecycleScope,
                binding = binding,
                container = container,
                viewModel = viewModel,
                host = createHostCallbacks(),
            )
        navigationBinder =
            SentinelNavigationBinder(
                context = requireContext(),
                binding = binding,
                onToggleShieldOrb = ::toggleShieldFromOrb,
                onOpenGuide = ::showOnboardingGuide,
                onOpenLegalTerms = { LegalConsentDialog.showReadOnly(requireContext()) },
            )
        bindCoreListeners()
        observeSettings()
        if (savedInstanceState == null && arguments?.getBoolean(ARG_SHOW_ONBOARDING, false) == true) {
            showOnboardingGuide()
        }
    }

    override fun onResume() {
        super.onResume()
        val enabled = container.accessibilityChecker.isServiceEnabled(WardenService::class.java)
        navigationBinder?.renderAccessibilityStatus(enabled)
        controllers?.antiUninstallController?.syncWithSystemState(viewModel.settings.value.antiUninstallEnabled)
    }

    override fun onDestroyView() {
        spotlightController?.dismiss()
        spotlightController = null
        controllers = null
        navigationBinder = null
        _binding = null
        super.onDestroyView()
    }

    private fun createHostCallbacks(): DashboardControllers.HostCallbacks =
        DashboardControllers.HostCallbacks(
            isUpdatingUi = { isUpdatingUi },
            isViewAlive = { _binding != null },
            syncAntiUninstallSwitch = { checked ->
                runWithoutListenerFeedback { binding.tabVault.switchAntiUninstall.isChecked = checked }
            },
            startActivity = { startActivity(it) },
            onExportClicked = ::triggerExport,
            onImportClicked = { importLauncher.launch(IMPORT_MIME_TYPES) },
        )

    private fun bindCoreListeners() {
        controllers?.bindAllListeners()
        navigationBinder?.bindListeners()
        binding.tabShield.btnEnableAccessibility.setOnClickListener {
            container.accessibilityChecker.openAccessibilitySettings(requireContext(), WardenService::class.java)
        }
        binding.tabShield.switchEnableBlocker.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            handleBlockerToggle(isChecked)
        }
        binding.tabRules.sliderGracePeriod.addOnChangeListener { _, value, fromUser ->
            if (fromUser) viewModel.dispatch(BlockerAction.SetGracePeriodSeconds(value.toInt()))
        }
    }

    private fun toggleShieldFromOrb() = handleBlockerToggle(!viewModel.settings.value.keywordBlockerConfig.isActive)

    private fun handleBlockerToggle(desiredActive: Boolean) {
        if (desiredActive) {
            viewModel.dispatch(BlockerAction.SetBlockerActive(true))
            return
        }
        if (viewModel.settings.value.passwordHash != null) {
            runWithoutListenerFeedback { binding.tabShield.switchEnableBlocker.isChecked = true }
            controllers?.passwordDialogs?.showVerifyDialog(
                title = getString(R.string.password_prompt_title),
                message = getString(R.string.password_required_to_pause),
            ) {
                viewModel.dispatch(BlockerAction.SetBlockerActive(false))
            }
        } else {
            viewModel.dispatch(BlockerAction.SetBlockerActive(false))
        }
    }

    private fun showOnboardingGuide() {
        spotlightController?.dismiss()
        spotlightController =
            OnboardingSpotlightController(
                context = requireContext(),
                layoutInflater = layoutInflater,
                rootContainer = binding.spotlightOverlayHost,
                scrollContainer = binding.scrollContent,
                steps = SentinelSpotlightSteps.build(binding),
                isAccessibilityEnabled = { container.accessibilityChecker.isServiceEnabled(WardenService::class.java) },
                onOpenAccessibilitySettings = {
                    container.accessibilityChecker.openAccessibilitySettings(requireContext(), WardenService::class.java)
                },
            ).also { it.show() }
    }

    private fun observeSettings() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.settings.collectLatest(::renderSettings) }
        }
    }

    private fun renderSettings(settings: Settings) {
        val config = settings.keywordBlockerConfig
        runWithoutListenerFeedback {
            if (binding.tabShield.switchEnableBlocker.isChecked != config.isActive) {
                binding.tabShield.switchEnableBlocker.isChecked = config.isActive
            }
            binding.tabRules.sliderGracePeriod.value = settings.ignoreGracePeriodSeconds.toFloat()
            binding.tabRules.tvGraceValue.text =
                if (settings.ignoreGracePeriodSeconds == 0) {
                    getString(R.string.grace_period_off)
                } else {
                    getString(R.string.grace_period_seconds_fmt, settings.ignoreGracePeriodSeconds)
                }
            binding.tabVault.switchAntiUninstall.isChecked = settings.antiUninstallEnabled
        }
        navigationBinder?.renderSummary(settings)
        controllers?.keywordsBinder?.render(config.effectiveBlockedEntries(), config.whitelistedKeywords)
        controllers?.websitesBinder?.render(settings.websiteBlockerConfig)
        controllers?.securityBinder?.render(settings)
    }

    private fun triggerExport() {
        val snapshot = viewModel.settings.value
        controllers?.backupController?.requestExport(hasPassword = snapshot.passwordHash != null) { includePassword ->
            viewLifecycleOwner.lifecycleScope.launch {
                pendingExportJson = viewModel.exportSettingsJson(includePassword)
                exportLauncher.launch(DEFAULT_EXPORT_FILE)
            }
        }
    }

    private inline fun runWithoutListenerFeedback(block: () -> Unit) {
        isUpdatingUi = true
        try {
            block()
        } finally {
            isUpdatingUi = false
        }
    }

    companion object {
        const val FRAGMENT_ID = "keyword_blocker"
        private const val ARG_SHOW_ONBOARDING = "show_onboarding"
        private const val DEFAULT_EXPORT_FILE = "Warden.json"
        private val IMPORT_MIME_TYPES = arrayOf("application/json", "application/octet-stream", "*/*")

        /** Creates a [KeywordBlockerFragment], optionally launching the onboarding guide once. */
        fun newInstance(showOnboarding: Boolean = false): KeywordBlockerFragment =
            KeywordBlockerFragment().apply {
                arguments = bundleOf(ARG_SHOW_ONBOARDING to showOnboarding)
            }
    }
}
