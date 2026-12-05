package com.warden.app.feature.blocker.ui

import android.content.Context
import android.content.Intent
import com.warden.app.core.di.AppContainer
import com.warden.app.databinding.FragmentKeywordBlockerBinding
import com.warden.app.feature.backup.ui.BackupDialogController
import com.warden.app.feature.security.ui.AntiUninstallUiController
import com.warden.app.feature.security.ui.PasswordDialogController
import kotlinx.coroutines.CoroutineScope

/**
 * Bundles the view-scoped binders and dialog controllers used by [KeywordBlockerFragment]
 * so the fragment stays lean and focused on lifecycle wiring.
 */
internal class DashboardControllers(
    val keywordsBinder: KeywordsSectionBinder,
    val websitesBinder: WebsiteSectionBinder,
    val securityBinder: SecurityAndBackupSectionBinder,
    val passwordDialogs: PasswordDialogController,
    val antiUninstallController: AntiUninstallUiController,
    val backupController: BackupDialogController,
) {
    /** Host callbacks supplied by [KeywordBlockerFragment]. */
    data class HostCallbacks(
        val isUpdatingUi: () -> Boolean,
        val isViewAlive: () -> Boolean,
        val syncAntiUninstallSwitch: (Boolean) -> Unit,
        val startActivity: (Intent) -> Unit,
        val onExportClicked: () -> Unit,
        val onImportClicked: () -> Unit,
    )

    /** Binds all section listeners in one call. */
    fun bindAllListeners() {
        keywordsBinder.bindListeners()
        websitesBinder.bindListeners()
        securityBinder.bindListeners()
    }

    companion object {
        /** Instantiates all view-scoped dashboard binders and controllers. */
        fun create(
            context: Context,
            scope: CoroutineScope,
            binding: FragmentKeywordBlockerBinding,
            container: AppContainer,
            viewModel: BlockerViewModel,
            host: HostCallbacks,
        ): DashboardControllers {
            val pwdDialogs = createPasswordDialogs(context, viewModel)
            val antiUninstall = createAntiUninstallController(context, container, pwdDialogs, viewModel, host)
            val backup = BackupDialogController(context, scope, onError = container.crashLogger::logNonFatalError)
            return DashboardControllers(
                keywordsBinder =
                    KeywordsSectionBinder(
                        context = context,
                        binding = binding,
                        hasPassword = { viewModel.settings.value.passwordHash != null },
                        passwordDialogs = pwdDialogs,
                        dispatch = viewModel::dispatch,
                    ),
                websitesBinder =
                    WebsiteSectionBinder(
                        context = context,
                        binding = binding,
                        scope = scope,
                        repository = container.pornDomainRepository,
                        isViewAlive = host.isViewAlive,
                        dispatch = viewModel::dispatch,
                    ),
                securityBinder =
                    SecurityAndBackupSectionBinder(
                        context = context,
                        binding = binding,
                        hasPassword = { viewModel.settings.value.passwordHash != null },
                        passwordDialogs = pwdDialogs,
                        antiUninstallController = antiUninstall,
                        isUpdatingUi = host.isUpdatingUi,
                        onRecordAdminActivation = { viewModel.dispatch(BlockerAction.RecordAdminActivationRequest) },
                        onExportClicked = host.onExportClicked,
                        onImportClicked = host.onImportClicked,
                    ),
                passwordDialogs = pwdDialogs,
                antiUninstallController = antiUninstall,
                backupController = backup,
            )
        }

        private fun createPasswordDialogs(
            context: Context,
            viewModel: BlockerViewModel,
        ): PasswordDialogController =
            PasswordDialogController(
                context = context,
                verifyPassword = viewModel::verifyPassword,
                onSetPassword = { viewModel.dispatch(BlockerAction.SetPassword(it)) },
                onRemovePassword = { viewModel.dispatch(BlockerAction.SetPassword(null)) },
            )

        private fun createAntiUninstallController(
            context: Context,
            container: AppContainer,
            pwdDialogs: PasswordDialogController,
            viewModel: BlockerViewModel,
            host: HostCallbacks,
        ): AntiUninstallUiController =
            AntiUninstallUiController(
                context = context,
                deviceAdminController = container.deviceAdminController,
                passwordDialogs = pwdDialogs,
                onRequestAdminActivation = host.startActivity,
                onSetEnabled = { viewModel.dispatch(BlockerAction.SetAntiUninstallEnabled(it)) },
                onSyncSwitchVisual = host.syncAntiUninstallSwitch,
            )
    }
}
