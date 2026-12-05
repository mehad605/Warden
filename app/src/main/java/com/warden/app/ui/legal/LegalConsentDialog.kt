package com.warden.app.ui.legal

import android.content.Context
import android.content.DialogInterface
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.warden.app.R
import com.warden.app.databinding.DialogLegalConsentBinding

/**
 * Presents Warden's mandatory Terms of Use, Privacy Policy, Risks & Side-Effects notice, and
 * complete disclaimer of developer liability before app access is allowed, as well as a read-only
 * viewer reachable anytime from the dashboard.
 */
object LegalConsentDialog {
    /**
     * Shows the non-cancelable consent gate. The agree button remains disabled until the user
     * explicitly checks the acceptance checkbox.
     */
    fun showMandatoryGate(
        context: Context,
        onAccepted: () -> Unit,
        onDeclined: () -> Unit,
    ): AlertDialog {
        val binding = DialogLegalConsentBinding.inflate(LayoutInflater.from(context))
        val dialog =
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.disclaimer_title)
                .setView(binding.root)
                .setPositiveButton(R.string.disclaimer_agree) { _, _ -> onAccepted() }
                .setNegativeButton(R.string.disclaimer_exit) { _, _ -> onDeclined() }
                .setCancelable(false)
                .create()

        dialog.setOnShowListener {
            val agreeButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            agreeButton.isEnabled = binding.cbAcceptLegal.isChecked
            binding.cbAcceptLegal.setOnCheckedChangeListener { _, isChecked ->
                agreeButton.isEnabled = isChecked
            }
        }
        dialog.show()
        return dialog
    }

    /** Shows the full Privacy Policy, Risks notice, and Terms of Use in read-only mode. */
    fun showReadOnly(context: Context): AlertDialog {
        val binding = DialogLegalConsentBinding.inflate(LayoutInflater.from(context))
        binding.cbAcceptLegal.visibility = View.GONE
        return MaterialAlertDialogBuilder(context)
            .setTitle(R.string.legal_viewer_title)
            .setView(binding.root)
            .setPositiveButton(R.string.close_action, null)
            .show()
    }
}
