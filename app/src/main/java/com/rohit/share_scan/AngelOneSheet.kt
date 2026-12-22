package com.rohit.share_scan

import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rohit.share_scan.databinding.SheetAngelOneBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Menu → Angel One: the user's own SmartAPI keys (API key, client ID, PIN, TOTP key). "जोड़ें" logs in once with
 * them and saves them ([AngelVault]) only when Angel One says yes; "हटाएँ" deletes them. The fields are never
 * filled back in from the saved keys: only the client ID's last two characters are shown.
 */
class AngelOneSheet(
    private val activity: AppCompatActivity,
    private val onBack: () -> Unit,
) {
    private val ui = SheetAngelOneBinding.inflate(activity.layoutInflater).also { it.sheetTopBar.sheetTitle.setText(R.string.angel_title) }
    private var busy = false

    fun show(): BottomSheetDialog {
        ui.angelAdd.setOnClickListener { add() }
        ui.angelRemove.setOnClickListener { confirmRemove() }
        render(null)
        return activity.showSheet(ui.root, ui.sheetTopBar, onBack)
    }

    /** The saved state, or [message] in [tone] after an action. */
    private fun render(message: String?, tone: Int = R.color.text_primary) {
        val saved = AngelVault.isSaved(activity)
        ui.angelProgress.isVisible = busy
        listOf<View>(ui.angelAdd, ui.angelRemove, ui.angelApiKey, ui.angelClientCode, ui.angelPin, ui.angelTotpKey)
            .forEach { it.isEnabled = !busy }
        ui.angelRemove.isVisible = saved
        ui.angelStatus.text = message ?: if (saved) {
            activity.getString(R.string.angel_status_saved, AngelVault.clientTail(activity))
        } else {
            activity.getString(R.string.angel_status_empty)
        }
        ui.angelStatus.setTextColor(ContextCompat.getColor(activity, if (message == null && saved) R.color.bull else tone))
    }

    private fun add() {
        val typed = AngelCredentials(
            ui.angelApiKey.text?.toString().orEmpty(),
            ui.angelClientCode.text?.toString().orEmpty(),
            ui.angelPin.text?.toString().orEmpty(),
            ui.angelTotpKey.text?.toString().orEmpty(),
        ).trimmed()
        if (listOf(typed.apiKey, typed.clientCode, typed.pin, typed.totpKey).any { it.isEmpty() }) {
            render(activity.getString(R.string.angel_missing), R.color.warn)
            return
        }
        if (AngelTotp.decodeBase32(typed.totpKey) == null) {
            render(activity.getString(R.string.angel_bad_totp), R.color.warn)
            return
        }
        busy = true
        render(activity.getString(R.string.angel_testing))
        val app = activity.applicationContext
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { AngelLogin.login(typed) }.map { result ->
                    // Saved only once Angel One has said yes; the session is not kept from here, the tab logs in.
                    if (result is AngelLoginResult.Ok) AngelVault.save(app, typed)
                    result
                }
            }
            busy = false
            val outcome = result.getOrNull()
            when {
                outcome is AngelLoginResult.Ok -> {
                    listOf(ui.angelApiKey, ui.angelClientCode, ui.angelPin, ui.angelTotpKey).forEach { it.text = null }
                    render(activity.getString(R.string.angel_status_ok), R.color.bull)
                }
                outcome is AngelLoginResult.Refused && outcome.code == "TOTP" ->
                    render(activity.getString(R.string.angel_bad_totp), R.color.warn)
                outcome is AngelLoginResult.Refused ->
                    render(activity.getString(R.string.angel_refused, outcome.message), R.color.warn)
                else -> render(activity.getString(R.string.angel_network), R.color.warn)
            }
        }
    }

    private fun confirmRemove() {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.angel_remove_title)
            .setMessage(R.string.angel_remove_body)
            .setNegativeButton(R.string.angel_cancel, null)
            .setPositiveButton(R.string.angel_remove) { _, _ ->
                AngelVault.clear(activity)
                Toast.makeText(activity, R.string.angel_removed, Toast.LENGTH_SHORT).show()
                render(null)
            }
            .show()
    }
}
