package com.warden.app.feature.backup.ui

import android.content.Context
import android.net.Uri
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.TextViewCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.warden.app.R
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Coordinates settings backup export/import dialogs and executes [android.content.ContentResolver]
 * file I/O off the main thread.
 */
class BackupDialogController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onError: (Exception) -> Unit = {},
) {
    /**
     * Prompts the user to include/exclude the password hash when set, then invokes [onConfirmExport].
     */
    fun requestExport(
        hasPassword: Boolean,
        onConfirmExport: (includePassword: Boolean) -> Unit,
    ) {
        if (!hasPassword) {
            onConfirmExport(false)
            return
        }
        showExportOptionsDialog(onConfirmExport)
    }

    /** Writes [json] to [uri] on [ioDispatcher] and shows a completion toast on the main thread. */
    fun writeExportedJson(
        uri: Uri,
        json: String,
    ) {
        scope.launch {
            val succeeded =
                withContext(ioDispatcher) {
                    try {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(json.toByteArray(Charsets.UTF_8))
                        } ?: return@withContext false
                        true
                    } catch (e: IOException) {
                        onError(e)
                        false
                    } catch (e: SecurityException) {
                        onError(e)
                        false
                    }
                }
            val msgRes = if (succeeded) R.string.state_exported else R.string.failed_to_export_data
            Toast.makeText(context, msgRes, Toast.LENGTH_SHORT).show()
        }
    }

    /** Reads UTF-8 JSON from [uri] on [ioDispatcher] and passes it to [onImport]. */
    fun readImportJson(
        uri: Uri,
        onImport: suspend (String) -> Boolean,
    ) {
        scope.launch {
            val rawJson = withContext(ioDispatcher) { readTextSafely(uri) }
            val succeeded = rawJson != null && onImport(rawJson)
            val msgRes = if (succeeded) R.string.state_imported else R.string.failed_to_import
            Toast.makeText(context, msgRes, Toast.LENGTH_SHORT).show()
        }
    }

    private fun readTextSafely(uri: Uri): String? =
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        } catch (e: IOException) {
            onError(e)
            null
        } catch (e: SecurityException) {
            onError(e)
            null
        }

    private fun showExportOptionsDialog(onConfirmExport: (Boolean) -> Unit) {
        val switchPassword =
            MaterialSwitch(context).apply {
                text = context.getString(R.string.export_password_hash)
                isChecked = true
            }
        val container =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(DIALOG_PADDING_H, DIALOG_PADDING_V, DIALOG_PADDING_H, DIALOG_PADDING_V)
                addView(
                    TextView(context).apply {
                        text = context.getString(R.string.export_options_info)
                        setPadding(0, 0, 0, INFO_BOTTOM_PADDING)
                        TextViewCompat.setTextAppearance(
                            this,
                            com.google.android.material.R.style.TextAppearance_Material3_BodyMedium,
                        )
                    },
                )
                addView(switchPassword)
            }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.export_options_title)
            .setView(container)
            .setPositiveButton(R.string.export_action) { dialog, _ ->
                onConfirmExport(switchPassword.isChecked)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel) { dialog, _ -> dialog.dismiss() }
            .show()
    }

    companion object {
        private const val DIALOG_PADDING_H = 48
        private const val DIALOG_PADDING_V = 24
        private const val INFO_BOTTOM_PADDING = 32
    }
}
