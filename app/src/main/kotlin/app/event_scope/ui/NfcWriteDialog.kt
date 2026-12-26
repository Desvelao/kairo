package app.event_scope.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.event_scope.R

private enum class NfcState { WAITING, DONE, FAILED, NO_NFC, OFF }

private tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

/** Writes [uri] to the next NFC tag the phone touches (reader mode: no permission prompt, no other app steals the tag). */
@Composable
fun NfcWriteDialog(uri: String, onDismiss: () -> Unit) {
    val activity = LocalContext.current.activity()
    val adapter = remember { activity?.let { NfcAdapter.getDefaultAdapter(it) } }
    var state by remember { mutableStateOf(if (adapter == null) NfcState.NO_NFC else if (!adapter.isEnabled) NfcState.OFF else NfcState.WAITING) }

    DisposableEffect(adapter) {
        if (activity != null && adapter != null && adapter.isEnabled) {
            adapter.enableReaderMode(
                activity, { tag -> val ok = write(tag, uri); activity.runOnUiThread { state = if (ok) NfcState.DONE else NfcState.FAILED } },
                NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null,
            )
        }
        onDispose { if (activity != null) adapter?.disableReaderMode(activity) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nfc_title)) },
        text = {
            Text(
                stringResource(
                    when (state) {
                        NfcState.WAITING -> R.string.nfc_waiting; NfcState.DONE -> R.string.nfc_done; NfcState.FAILED -> R.string.nfc_failed
                        NfcState.NO_NFC -> R.string.nfc_none; NfcState.OFF -> R.string.nfc_off
                    },
                ),
            )
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(if (state == NfcState.DONE) R.string.ok else R.string.cancel)) } },
    )
}

/** Writes one URI record, formatting an empty tag if needed. Returns whether it worked. */
private fun write(tag: Tag, uri: String): Boolean = try {
    val message = NdefMessage(arrayOf(NdefRecord.createUri(uri)))
    val ndef = Ndef.get(tag)
    if (ndef != null) {
        ndef.connect()
        val ok = ndef.isWritable && ndef.maxSize >= message.byteArrayLength
        if (ok) ndef.writeNdefMessage(message)
        ndef.close()
        ok
    } else {
        val formatable = NdefFormatable.get(tag)
        if (formatable == null) false else { formatable.connect(); formatable.format(message); formatable.close(); true }
    }
} catch (e: Exception) { false }
