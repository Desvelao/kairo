package app.event_scope

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.data.IngestionService
import app.event_scope.core.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.security.MessageDigest
import javax.inject.Inject

sealed interface IngestUi {
    data object Working : IngestUi
    /** A calling app asks for access for the first time (or its signing certificate changed). */
    data class Approve(val packageName: String, val label: String, val certChanged: Boolean) : IngestUi
    /** A link asks to log something that is not a one-tap type: show it and ask. */
    data class Confirm(val typeName: String, val request: IngestRequest) : IngestUi
    data class Done(val title: String, val recordId: String?, val inbox: Boolean, val canUndo: Boolean, val kind: Kind = Kind.LOGGED) : IngestUi {
        enum class Kind { LOGGED, STARTED, STOPPED }
    }
    data class Failed(val code: String, val detail: String?) : IngestUi
}

/** Everything the result needs to hand back to an app that started the activity for a result. */
data class IngestResult(val status: String, val recordId: String?, val error: String?)

@HiltViewModel
class IngestViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val service: IngestionService,
    private val ingest: IngestRepository,
    private val definitions: DefinitionRepository,
    private val records: RecordRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow<IngestUi>(IngestUi.Working)
    val ui: StateFlow<IngestUi> = _ui.asStateFlow()
    private val _result = MutableStateFlow<IngestResult?>(null)
    val result: StateFlow<IngestResult?> = _result.asStateFlow()

    private var request: IngestRequest? = null
    private var callerPackage: String? = null
    private var callerCert: String? = null
    private var started = false

    /** [callingPackage] is only known when the sender used startActivityForResult. */
    fun start(intent: Intent, callingPackage: String?) {
        if (started) return
        started = true
        viewModelScope.launch {
            val (params, action, source) = try { parse(intent) } catch (e: IngestParams.Invalid) { fail(e.code, e.detail); return@launch }
            val req = try { IngestParams.toRequest(params, resolveAction(action, params["type"]), source) } catch (e: IngestParams.Invalid) { fail(e.code, e.detail); return@launch }
            request = req
            if (source == SourceKind.INTENT_API) {
                val pkg = callingPackage ?: run { fail("needs_result", null); return@launch }
                callerPackage = pkg
                callerCert = certHash(pkg)
                val known = ingest.caller(pkg)
                if (known == null || !known.active || known.signingCertHash != callerCert) {
                    _ui.value = IngestUi.Approve(pkg, label(pkg), certChanged = known != null && known.signingCertHash != callerCert)
                    return@launch
                }
            } else if (source == SourceKind.DEEP_LINK) {
                // a link from anywhere may log only one-tap types without asking; anything else is shown first
                val def = definitions.getDefinitionByKey(req.definitionKey) ?: definitions.getDefinition(req.definitionKey)
                if (def != null && !def.quickLog) { _ui.value = IngestUi.Confirm(def.name, req); return@launch }
            }
            run(req)
        }
    }

    fun approve(trust: Boolean) {
        val pkg = callerPackage ?: return
        viewModelScope.launch {
            ingest.approve(pkg, callerCert.orEmpty())
            if (trust) ingest.setTrusted(SourceKind.INTENT_API, true)
            request?.let { run(it) }
        }
    }

    fun deny() { _result.value = IngestResult("denied", null, "denied"); fail("denied", null) }

    fun confirm() { request?.let { r -> viewModelScope.launch { run(r) } } }

    fun cancel() { _result.value = IngestResult("cancelled", null, null) }

    fun undo(id: String) { viewModelScope.launch { records.delete(id) } }

    private suspend fun run(req: IngestRequest) {
        _ui.value = IngestUi.Working
        when (val o = service.ingest(req)) {
            is IngestOutcome.Saved -> {
                _result.value = IngestResult(if (o.inbox) "inbox" else if (o.updated) "updated" else "saved", o.recordId, null)
                _ui.value = IngestUi.Done(o.definitionName, o.recordId, o.inbox, canUndo = !o.updated, kind = if (o.timerStarted) IngestUi.Done.Kind.STARTED else IngestUi.Done.Kind.LOGGED)
            }
            is IngestOutcome.Stopped -> {
                _result.value = IngestResult("stopped", o.recordId, null)
                _ui.value = IngestUi.Done(o.definitionName, o.recordId, false, canUndo = false, kind = IngestUi.Done.Kind.STOPPED)
            }
            is IngestOutcome.Rejected -> fail(o.code, o.detail)
            is IngestOutcome.Skipped -> { _result.value = IngestResult("skipped", null, o.code); _ui.value = IngestUi.Failed(o.code, null) }
        }
    }

    private fun fail(code: String, detail: String?) {
        if (_result.value == null) _result.value = IngestResult("rejected", null, listOfNotNull(code, detail).joinToString(": "))
        _ui.value = IngestUi.Failed(code, detail)
    }

    private data class Parsed(val params: Map<String, String>, val action: String, val source: SourceKind)

    private fun parse(intent: Intent): Parsed {
        val a = intent.action.orEmpty()
        if (a.startsWith(context.packageName + ".action.")) {
            val extras = intent.extras ?: Bundle()
            val params = HashMap<String, String>()
            for (key in extras.keySet()) {
                val v = extras.get(key)
                params[key] = when (v) { is Array<*> -> v.joinToString(","); is Collection<*> -> v.joinToString(","); else -> v?.toString().orEmpty() }
            }
            return Parsed(params, a.substringAfterLast('.').lowercase(), SourceKind.INTENT_API)
        }
        val uri: Uri = intent.data ?: throw IngestParams.Invalid("bad_link")
        val params = uri.queryParameterNames.associateWith { uri.getQueryParameter(it).orEmpty() }
        val source = when {
            intent.getStringExtra(EXTRA_SOURCE) == "shortcut" -> SourceKind.SHORTCUT
            a == NfcAdapter.ACTION_NDEF_DISCOVERED || intent.hasExtra(NfcAdapter.EXTRA_TAG) -> SourceKind.NFC
            else -> SourceKind.DEEP_LINK
        }
        return Parsed(params, uri.host.orEmpty().lowercase(), source)
    }

    /** `toggle` (used by NFC tags and shortcuts) stops a running timer of the type, otherwise starts one (or logs a point event). */
    private suspend fun resolveAction(name: String, type: String?): IngestAction = when (name) {
        "log" -> IngestAction.LOG
        "start" -> IngestAction.START
        "stop" -> IngestAction.STOP
        "toggle" -> {
            val def = type?.let { definitions.getDefinitionByKey(it) ?: definitions.getDefinition(it) }
            when {
                def == null -> IngestAction.LOG
                def.mode == EventMode.POINT -> IngestAction.LOG
                records.runningOf(def.meta.id).isNotEmpty() -> IngestAction.STOP
                else -> IngestAction.START
            }
        }
        else -> throw IngestParams.Invalid("bad_action", name)
    }

    private fun label(pkg: String) = runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

    /** SHA-256 of the caller's signing certificate: a different one means a different app, even with the same package name. */
    @Suppress("DEPRECATION")
    private fun certHash(pkg: String): String {
        val bytes = if (Build.VERSION.SDK_INT >= 28) {
            val info = context.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            (info?.apkContentsSigners ?: emptyArray()).firstOrNull()?.toByteArray()
        } else context.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
        return bytes?.let { MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { b -> "%02x".format(b) } }.orEmpty()
    }

    companion object { const val EXTRA_SOURCE = "source" }
}
