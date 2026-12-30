package app.acloudroid.qwq.ui.auth

import android.app.Application
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.feature.photos.work.PeriodicScanScheduler
import app.acloudroid.qwq.feature.photos.work.ScanNotificationHelper
import app.acloudroid.qwq.feature.photos.work.ScanScheduler
import com.getup.icloudcore.Icloudcore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

sealed interface AuthUiState {
    /**
     * Cold-start placeholder while the persisted session is being read (P2-013).
     *
     * This state exists purely to keep [AuthScreen] - and therefore [ICloudWebView] - out of the
     * composition during restoration. Rendering `NotLoggedIn` first would build a WebView (tens of
     * MB of native chromium plus a renderer process) only to tear it down a moment later, which cost
     * ~1.5s of blocked main thread on a real device.
     */
    data object Checking : AuthUiState
    data class NotLoggedIn(
        val isChinaMainland: Boolean = true,
        val showSessionExpiredAlert: Boolean = false
    ) : AuthUiState
    data class Authenticating(val message: String) : AuthUiState
    data class LoggedIn(
        val dsid: String,
        val ckDatabaseUrl: String,
        val isChinaMainland: Boolean,
        val hasHsaTrust: Boolean,
        val isDemoMode: Boolean = false
    ) : AuthUiState
    data class Error(val errorMessage: String, val isChinaMainland: Boolean) : AuthUiState
}

class AuthViewModel(application: Application) : AndroidViewModel(application) {

    // Share AppContainer's instance. A second SessionManager used to be constructed here; the two
    // EncryptedSharedPreferences wrappers did not see each other's writes within the same process,
    // so right after a WebView login the rest of the app (PhotosViewModel auto-scan,
    // PhotoBackupWorker, avatar fetcher) still read "not logged in" and skipped sync/backup until
    // a cold restart.
    private val sessionManager = (application as IClouDroidApp).container.sessionManager

    private val _uiState = MutableStateFlow<AuthUiState>(AuthUiState.Checking)
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    /** Latest non-fatal cookie probe (kept for telemetry/debugging; no longer shown permanently). */
    private val _cookieDiagnostic = MutableStateFlow<CookieValidationResult?>(null)
    val cookieDiagnostic: StateFlow<CookieValidationResult?> = _cookieDiagnostic.asStateFlow()

    /**
     * Populated only when the user manually taps "Extract Cookie" in WebView mode and required
     * cookies/tokens are still missing, opening the on-demand diagnostic dialog.
     */
    private val _manualDiagnosticDialog = MutableStateFlow<CookieValidationResult?>(null)
    val manualDiagnosticDialog: StateFlow<CookieValidationResult?> = _manualDiagnosticDialog.asStateFlow()

    /** Active login mode (pure-input vs WebView). Defaults to INPUT so WebView is lazy-created. */
    private val _loginMode = MutableStateFlow(AuthLoginMode.INPUT)
    val loginMode: StateFlow<AuthLoginMode> = _loginMode.asStateFlow()

    /** Direct (non-WebView) login state machine. */
    private val _directAuthState = MutableStateFlow(DirectAuthUiState())
    val directAuthState: StateFlow<DirectAuthUiState> = _directAuthState.asStateFlow()

    private var cooldownJob: Job? = null

    /** Bound by [ICloudWebView]; lets the UI force an extraction or reload. */
    private val _cookieProbe = CookieProbe()
    val cookieProbe: CookieProbe get() = _cookieProbe

    /**
     * Set for the duration of a [logout] teardown (P2-018).
     *
     * Tearing down the session means deleting the very cookies [ICloudWebView] is watching for.
     * The WebView does not know a logout is in progress: `onPageStarted` fires while the login
     * page reloads, and at that instant `CookieManager` still holds the *old* 19-cookie set
     * (deletion is async). The probe therefore validates successfully and calls
     * [onCookiesExtracted], which would re-persist the credentials and call `initSession` again —
     * resurrecting the session we are in the middle of destroying.
     *
     * Observed on a real logout (fire-and-forget ordering):
     * ```
     * 38.725 W/PhotosViewModel: checkZoneReady failed: 正在退出登录…   <- guard held
     * 38.857 I/ICloudAuth: Three-element cookie validation PASSED     <- guard bypassed
     * 38.859 I/ICloudAuth: Calling Go InitSession
     * 39.028 I/ICloudAuth: Logout complete
     * ```
     * After that run `shared_prefs` still contained 7 keys — the session had been written back.
     *
     * Deliberately a plain @Volatile boolean, not derived from [AuthUiState]: the UI state alone
     * cannot express "cleaning up" without inventing a visible state, and the existing
     * `is Authenticating || is LoggedIn` short-circuit in [onCookiesExtracted] is exactly the kind
     * of async state check that loses races here (see docs/PITFALLS.md §7).
     */
    @Volatile
    private var isLoggingOut: Boolean = false

    init {
        // Run session restoration in background coroutine to avoid cold-start jank (skipping frames)
        viewModelScope.launch {
            checkExistingSession()
        }
    }

    /**
     * Restores the persisted session on cold start (P2-013).
     *
     * Everything that touches EncryptedSharedPreferences, the cookie string or the diagnostics
     * logger runs off the main thread. `_uiState` starts as [AuthUiState.Checking] and only ever
     * settles into [AuthUiState.NotLoggedIn] once we actually know there is no session - so the
     * login WebView is never built speculatively.
     */
    suspend fun checkExistingSession() {
        // One hop to IO: reads the five prefs values AND runs the cookie probe, instead of five
        // separate withContext(IO) round-trips that each re-acquire the keystore-backed store.
        val snapshot = withContext(Dispatchers.IO) {
            val loggedIn = sessionManager.isLoggedIn()
            if (!loggedIn && sessionManager.hasDemoData()) {
                // Process was killed while in Demo Mode before exitDemoMode() ran; clean up
                // leftover demo rows & temp files cleanly before entering NotLoggedIn.
                wipeLocalDemoDatabasesAndCaches()
                sessionManager.setHasDemoData(false)
                sessionManager.setDemoMode(false)
            }
            val cookieStr = if (loggedIn) {
                sessionManager.getCookieString() ?: ""
            } else {
                ""
            }
            SessionSnapshot(
                isLoggedIn = cookieStr.isNotBlank(),
                cookieStr = cookieStr,
                isChina = sessionManager.isChinaMainland(),
                dsid = (sessionManager.getDsid() ?: "").also {
                    if (it.isNotBlank()) sessionManager.setDataOwnerDsidIfBlank(it)
                },
                ckUrl = sessionManager.getCkDatabaseUrl() ?: "",
                // Parsing + logging a 2.8KB cookie string is pure CPU/IO work; keep it off main.
                validation = if (cookieStr.isNotBlank()) {
                    CookieValidationResult.validate(cookieStr).also {
                        it.logToLogcat("restored-from-storage")
                    }
                } else null
            )
        }

        if (!snapshot.isLoggedIn) {
            _uiState.value = AuthUiState.NotLoggedIn(snapshot.isChina)
            return
        }

        val validation = snapshot.validation
            ?: CookieValidationResult.validate(snapshot.cookieStr)

        if (snapshot.dsid.isNotBlank() && snapshot.ckUrl.isNotBlank()) {
            // Fast path: route info is cached, so we can go straight to LoggedIn. This path must
            // never emit NotLoggedIn, otherwise AuthScreen would flash and build a WebView.
            _uiState.value = AuthUiState.LoggedIn(
                dsid = snapshot.dsid,
                ckDatabaseUrl = snapshot.ckUrl,
                isChinaMainland = snapshot.isChina,
                hasHsaTrust = validation.hasHsaTrust
            )
        } else {
            // Route info missing - needs a Go round-trip. initGoSession sets Authenticating first.
            initGoSession(snapshot.cookieStr, snapshot.isChina, validation.hasHsaTrust)
        }
    }

    /** Immutable holder for one IO round-trip worth of session state. */
    private data class SessionSnapshot(
        val isLoggedIn: Boolean,
        val cookieStr: String,
        val isChina: Boolean,
        val dsid: String,
        val ckUrl: String,
        val validation: CookieValidationResult?
    )

    fun setLoginMode(mode: AuthLoginMode) {
        if (_loginMode.value == mode) return
        _loginMode.value = mode
        _manualDiagnosticDialog.value = null
    }

    fun dismissManualDiagnosticDialog() {
        _manualDiagnosticDialog.value = null
    }

    fun reloadWebLogin() {
        _manualDiagnosticDialog.value = null
        _cookieProbe.reload()
    }

    fun setRegion(isChinaMainland: Boolean, showExpiredAlert: Boolean = false) {
        sessionManager.setChinaMainland(isChinaMainland)
        _cookieDiagnostic.value = null
        _manualDiagnosticDialog.value = null
        val currentState = _uiState.value
        if (currentState is AuthUiState.NotLoggedIn) {
            _uiState.value = AuthUiState.NotLoggedIn(
                isChinaMainland = isChinaMainland,
                showSessionExpiredAlert = showExpiredAlert || currentState.showSessionExpiredAlert
            )
        } else if (currentState is AuthUiState.Error) {
            viewModelScope.launch {
                clearWebViewCookies()
                sessionManager.clearSession(preserveDataOwner = true)
                _uiState.value = AuthUiState.NotLoggedIn(
                    isChinaMainland = isChinaMainland,
                    showSessionExpiredAlert = true
                )
            }
        }
    }

    /** Starts direct (non-WebView) SRP login via Go core. */
    fun submitDirectLogin(appleId: String, password: String) {
        if (isLoggingOut) return
        if (_uiState.value is AuthUiState.Authenticating || _uiState.value is AuthUiState.LoggedIn) return
        if (_directAuthState.value.isSubmitting) return

        val trimmedId = appleId.trim()
        if (trimmedId.isBlank() || password.isEmpty()) {
            _directAuthState.update {
                it.copy(
                    errorMessage = getApplication<Application>().getString(R.string.auth_err_empty_credentials),
                    errorCode = DirectAuthParser.ERR_INVALID_CREDENTIALS,
                    suggestWebFallback = false
                )
            }
            return
        }

        val isChina = sessionManager.isChinaMainland()
        _directAuthState.update {
            it.copy(
                isSubmitting = true,
                errorMessage = null,
                errorCode = null,
                suggestWebFallback = false,
                statusNotice = null
            )
        }

        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching { Icloudcore.webAuthBegin(trimmedId, password, isChina) }
                    .getOrElse { e ->
                        JSONObject().apply {
                            put("success", false)
                            put("errorCode", "UNKNOWN")
                            put("errorMessage", e.message ?: "Unknown error")
                        }.toString()
                    }
            }
            handleDirectAuthOutcome(trimmedId, DirectAuthParser.parse(raw), autoSendSmsIfSmsOnly = true)
        }
    }

    /** Submits a 6-digit 2FA verification code (trusted device or SMS). */
    fun submitDirectCode(code: String) {
        if (isLoggingOut) return
        val state = _directAuthState.value
        val phase = state.phase as? DirectAuthPhase.TwoFactor ?: return
        if (state.isSubmitting) return

        val cleanCode = code.filter { it.isDigit() }.take(6)
        if (cleanCode.length != 6) {
            _directAuthState.update {
                it.copy(
                    errorMessage = getApplication<Application>().getString(R.string.auth_err_code_length),
                    errorCode = DirectAuthParser.ERR_INVALID_CODE,
                    suggestWebFallback = false
                )
            }
            return
        }

        _directAuthState.update {
            it.copy(
                isSubmitting = true,
                errorMessage = null,
                errorCode = null,
                suggestWebFallback = false,
                statusNotice = null
            )
        }

        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    Icloudcore.webAuthVerifyCode(
                        cleanCode,
                        phase.useSms,
                        phase.selectedPhoneId.toLong()
                    )
                }.getOrElse { e ->
                    JSONObject().apply {
                        put("success", false)
                        put("errorCode", "UNKNOWN")
                        put("errorMessage", e.message ?: "Unknown error")
                    }.toString()
                }
            }
            handleDirectAuthOutcome(phase.appleId, DirectAuthParser.parse(raw), autoSendSmsIfSmsOnly = false)
        }
    }

    /** Switches 2FA mode to SMS and requests a text message to [phoneId]. */
    fun requestSmsCode(phoneId: Int) {
        val state = _directAuthState.value
        val phase = state.phase as? DirectAuthPhase.TwoFactor ?: return
        if (state.isSubmitting) return

        val targetPhoneId = phoneId.takeIf { it > 0 }
            ?: phase.phones.firstOrNull()?.id
            ?: return

        _directAuthState.update {
            it.copy(
                isSubmitting = true,
                errorMessage = null,
                errorCode = null,
                suggestWebFallback = false,
                statusNotice = null
            )
        }

        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching { Icloudcore.webAuthRequestSMS(targetPhoneId.toLong()) }
                    .getOrElse { e ->
                        JSONObject().apply {
                            put("success", false)
                            put("errorCode", "UNKNOWN")
                            put("errorMessage", e.message ?: "Unknown error")
                        }.toString()
                    }
            }
            when (val outcome = DirectAuthParser.parse(raw)) {
                is DirectAuthOutcome.NeedCode -> {
                    val phoneLabel = phase.phones.firstOrNull { it.id == targetPhoneId }?.displayNumber.orEmpty()
                    _directAuthState.update {
                        it.copy(
                            phase = phase.copy(
                                useSms = true,
                                selectedPhoneId = targetPhoneId,
                                sentSmsPhoneId = targetPhoneId
                            ),
                            isSubmitting = false,
                            errorMessage = null,
                            errorCode = null,
                            statusNotice = getApplication<Application>().getString(R.string.auth_sms_sent_notice, phoneLabel)
                        )
                    }
                    startResendCooldown()
                }
                is DirectAuthOutcome.Failed -> {
                    applyDirectAuthFailure(outcome)
                }
                is DirectAuthOutcome.Done -> {
                    completeDirectAuth(outcome)
                }
            }
        }
    }

    /** Resends the 6-digit push notification to trusted Apple devices. */
    fun resendDeviceCode() {
        val state = _directAuthState.value
        val phase = state.phase as? DirectAuthPhase.TwoFactor ?: return
        if (state.isSubmitting || state.resendCooldownSec > 0) return

        _directAuthState.update {
            it.copy(
                isSubmitting = true,
                errorMessage = null,
                errorCode = null,
                suggestWebFallback = false,
                statusNotice = null
            )
        }

        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching { Icloudcore.webAuthResendDeviceCode() }
                    .getOrElse { e ->
                        JSONObject().apply {
                            put("success", false)
                            put("errorCode", "UNKNOWN")
                            put("errorMessage", e.message ?: "Unknown error")
                        }.toString()
                    }
            }
            when (val outcome = DirectAuthParser.parse(raw)) {
                is DirectAuthOutcome.NeedCode -> {
                    val updatedPhones = outcome.phones.ifEmpty { phase.phones }
                    _directAuthState.update {
                        it.copy(
                            phase = phase.copy(
                                useSms = false,
                                phones = updatedPhones,
                                selectedPhoneId = phase.selectedPhoneId.takeIf { id -> id > 0 }
                                    ?: updatedPhones.firstOrNull()?.id ?: 0
                            ),
                            isSubmitting = false,
                            errorMessage = null,
                            errorCode = null,
                            statusNotice = getApplication<Application>().getString(R.string.auth_device_code_resent_notice)
                        )
                    }
                    startResendCooldown()
                }
                is DirectAuthOutcome.Failed -> applyDirectAuthFailure(outcome)
                is DirectAuthOutcome.Done -> completeDirectAuth(outcome)
            }
        }
    }

    fun selectSmsPhone(phoneId: Int) {
        _directAuthState.update { state ->
            val phase = state.phase as? DirectAuthPhase.TwoFactor ?: return@update state
            state.copy(
                phase = phase.copy(selectedPhoneId = phoneId),
                errorMessage = null
            )
        }
    }

    /**
     * Switches 2FA UI to SMS mode. If the account has only 1 trusted phone, sends SMS immediately;
     * if multiple phones exist, lets the user pick the target phone first before sending so we
     * never trigger Apple's SMS cooldown on the wrong number.
     */
    fun switchTwoFactorToSms() {
        val state = _directAuthState.value
        val phase = state.phase as? DirectAuthPhase.TwoFactor ?: return
        if (state.isSubmitting || phase.phones.isEmpty()) return

        if (phase.phones.size == 1) {
            requestSmsCode(phase.phones.first().id)
        } else {
            _directAuthState.update {
                it.copy(
                    phase = phase.copy(
                        useSms = true,
                        selectedPhoneId = phase.selectedPhoneId.takeIf { id -> id > 0 }
                            ?: phase.phones.first().id
                    ),
                    errorMessage = null,
                    statusNotice = null
                )
            }
        }
    }

    fun switchTwoFactorToDevice() {
        _directAuthState.update { state ->
            val phase = state.phase as? DirectAuthPhase.TwoFactor ?: return@update state
            if (phase.smsOnly) return@update state
            state.copy(
                phase = phase.copy(useSms = false),
                errorMessage = null,
                statusNotice = null
            )
        }
    }

    fun backToCredentials() {
        cooldownJob?.cancel()
        _directAuthState.value = DirectAuthUiState()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { Icloudcore.webAuthCancel() }
        }
    }

    private suspend fun handleDirectAuthOutcome(
        appleId: String,
        outcome: DirectAuthOutcome,
        autoSendSmsIfSmsOnly: Boolean
    ) {
        when (outcome) {
            is DirectAuthOutcome.Done -> completeDirectAuth(outcome)
            is DirectAuthOutcome.NeedCode -> {
                val defaultPhoneId = outcome.phones.firstOrNull()?.id ?: 0
                val useSms = outcome.smsOnly
                _directAuthState.value = DirectAuthUiState(
                    phase = DirectAuthPhase.TwoFactor(
                        appleId = appleId,
                        phones = outcome.phones,
                        useSms = useSms,
                        selectedPhoneId = defaultPhoneId,
                        smsOnly = outcome.smsOnly
                    ),
                    isSubmitting = false
                )
                if (autoSendSmsIfSmsOnly && useSms && outcome.phones.size == 1 && defaultPhoneId > 0) {
                    requestSmsCode(defaultPhoneId)
                }
            }
            is DirectAuthOutcome.Failed -> applyDirectAuthFailure(outcome)
        }
    }

    private suspend fun completeDirectAuth(done: DirectAuthOutcome.Done) {
        if (isLoggingOut) return
        cooldownJob?.cancel()
        Log.i(
            AUTH_LOG_TAG,
            "Direct Web SRP login succeeded (region=${if (done.isChinaMainland) "cn" else "global"}, hsa=${done.hasHsaTrust})"
        )
        if (handleReloginAccountMismatchIfNeeded(done.dsid, done.cookieString, done.isChinaMainland)) {
            return
        }
        withContext(Dispatchers.IO) {
            sessionManager.saveSession(
                cookieStr = done.cookieString,
                isChinaMainland = done.isChinaMainland,
                dsid = done.dsid.ifBlank { null },
                ckDatabaseUrl = done.ckDatabaseUrl.ifBlank { null }
            )
            sessionManager.bumpSessionGeneration()
        }
        syncCookiesToWebView(done.cookieString, done.isChinaMainland)
        // Native login never opens the iCloud landing page WebView, so fetch the total library
        // photo count (CloudKit HyperionIndexCountLookup) and account avatar natively in parallel.
        val appContext = getApplication<Application>()
        SilentAvatarExtractor.extractIfDue(appContext, sessionManager, force = true)
        viewModelScope.launch(Dispatchers.IO) {
            val cloudTotal = runCatching {
                app.acloudroid.qwq.feature.photos.data.ICloudLibraryMetaFetcher
                    .fetchLibraryPhotoCount(sessionManager)
            }.getOrNull()
            if (cloudTotal != null && cloudTotal > 0) {
                Log.i(AUTH_LOG_TAG, "Native CloudKit photo count after direct login: $cloudTotal")
                recordPhotoCounts(PhotoCounts(photos = cloudTotal, videos = 0))
            }
        }
        _directAuthState.value = DirectAuthUiState()
        _manualDiagnosticDialog.value = null
        _uiState.value = AuthUiState.LoggedIn(
            dsid = done.dsid.ifBlank { "未知 DSID" },
            ckDatabaseUrl = done.ckDatabaseUrl,
            isChinaMainland = done.isChinaMainland,
            hasHsaTrust = done.hasHsaTrust
        )
    }

    private fun applyDirectAuthFailure(failed: DirectAuthOutcome.Failed) {
        val localized = formatDirectAuthError(failed.errorCode, failed.errorMessage)
        val suggestWeb = failed.errorCode == DirectAuthParser.ERR_WEB_AUTH_REQUIRED
        _directAuthState.update { prev ->
            val nextPhase = if (failed.stillNeedsCode && prev.phase is DirectAuthPhase.TwoFactor) {
                prev.phase
            } else if (failed.errorCode == DirectAuthParser.ERR_AUTH_EXPIRED) {
                DirectAuthPhase.Credentials
            } else {
                prev.phase
            }
            prev.copy(
                phase = nextPhase,
                isSubmitting = false,
                errorMessage = localized,
                errorCode = failed.errorCode,
                suggestWebFallback = suggestWeb,
                statusNotice = null
            )
        }
    }

    private fun formatDirectAuthError(errorCode: String, rawMessage: String): String {
        val app = getApplication<Application>()
        return when (errorCode) {
            DirectAuthParser.ERR_INVALID_CREDENTIALS -> app.getString(R.string.auth_err_invalid_credentials)
            DirectAuthParser.ERR_INVALID_CODE -> app.getString(R.string.auth_err_invalid_code)
            DirectAuthParser.ERR_WEB_AUTH_REQUIRED -> app.getString(R.string.auth_err_web_auth_required)
            DirectAuthParser.ERR_ACCOUNT_LOCKED -> app.getString(R.string.auth_err_account_locked)
            DirectAuthParser.ERR_RATE_LIMITED -> app.getString(R.string.auth_err_rate_limited)
            DirectAuthParser.ERR_TIMEOUT -> app.getString(R.string.auth_err_timeout)
            DirectAuthParser.ERR_NETWORK -> app.getString(R.string.auth_err_network)
            DirectAuthParser.ERR_AUTH_EXPIRED -> app.getString(R.string.auth_err_expired)
            else -> rawMessage.ifBlank { app.getString(R.string.auth_err_login_init_failed) }
        }
    }

    private fun startResendCooldown(seconds: Int = 30) {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            for (remaining in seconds downTo 1) {
                _directAuthState.update { it.copy(resendCooldownSec = remaining) }
                delay(1000L)
            }
            _directAuthState.update { it.copy(resendCooldownSec = 0) }
        }
    }

    /**
     * Copies Go-obtained Web cookies into Android's [CookieManager] so background avatar
     * extraction and any in-app WebView features work seamlessly without a second login.
     */
    private suspend fun syncCookiesToWebView(cookieStr: String, isChinaMainland: Boolean) =
        withContext(Dispatchers.Main) {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                val targetUrl = if (isChinaMainland) "https://www.icloud.com.cn" else "https://www.icloud.com"
                val domain = if (isChinaMainland) ".icloud.com.cn" else ".icloud.com"
                cookieStr.split(';')
                    .asSequence()
                    .map { it.trim() }
                    .filter { it.contains('=') }
                    .forEach { pair ->
                        val k = pair.substringBefore('=').trim()
                        val v = pair.substringAfter('=').trim()
                        if (k.isNotEmpty() && !k.startsWith("$")) {
                            cm.setCookie(targetUrl, "$k=$v; Domain=$domain; Path=/; Secure")
                        }
                    }
                cm.flush()
                Log.i(AUTH_LOG_TAG, "Synced direct-login cookies into WebView CookieManager ($domain)")
            }.onFailure { e ->
                Log.w(AUTH_LOG_TAG, "Skipped WebView cookie sync: ${e.message}")
            }
        }

    fun onCookiesExtracted(result: CookieValidationResult) {
        // P2-018: a logout teardown is in progress. The WebView probe can still see the old
        // cookie set during this window (deletion is async), and accepting it here would
        // re-persist the credentials and rebuild the session we are destroying.
        if (isLoggingOut) {
            Log.d(AUTH_LOG_TAG, "onCookiesExtracted ignored - logout teardown in progress")
            return
        }
        if (_uiState.value is AuthUiState.Authenticating || _uiState.value is AuthUiState.LoggedIn) {
            return
        }

        // Always rely on the explicitly stored preference as the single source of truth
        val isChina = sessionManager.isChinaMainland()

        Log.i(AUTH_LOG_TAG, "Persisting cookie set (region=${if (isChina) "cn" else "global"})")
        sessionManager.saveSession(
            cookieStr = result.cookieString,
            isChinaMainland = isChina
        )

        initGoSession(result.cookieString, isChina, result.hasHsaTrust)
    }

    /** Receives every incomplete probe so the UI can explain what is still missing. */
    fun onCookieDiagnostic(result: CookieValidationResult) {
        _cookieDiagnostic.value = result
    }

    /**
     * Manual fallback: pull cookies straight out of the live WebView and run the same
     * three-element validation. Used when auto-detection is blocked by an unknown redirect.
     */
    fun forceExtractCookies() {
        // P2-018: same guard as [onCookiesExtracted] — never capture credentials mid-teardown.
        if (isLoggingOut) {
            Log.d(AUTH_LOG_TAG, "forceExtractCookies ignored - logout teardown in progress")
            return
        }
        if (_uiState.value is AuthUiState.Authenticating || _uiState.value is AuthUiState.LoggedIn) {
            return
        }
        val probeResult = _cookieProbe.extract()
        Log.i(AUTH_LOG_TAG, "forceExtractCookies invoked, result=${probeResult?.missingKeys}")
        if (probeResult == null) {
            _cookieDiagnostic.value = null
            _manualDiagnosticDialog.value = CookieValidationResult.validate(null)
            return
        }
        if (probeResult.isValid) {
            _manualDiagnosticDialog.value = null
            // Grab the library size off the landing page before the WebView goes away (P2-016).
            //
            // The scan walks CloudKit's cursor, which never reports a total, so this is the only
            // source for a progress denominator. It is fire-and-forget and degrades silently: if
            // Apple changes the page copy, or the read races the WebView teardown, nothing at all
            // happens and the progress bar simply stays indeterminate.
            _cookieProbe.readCounts { counts ->
                if (counts == null) {
                    Log.d(AUTH_LOG_TAG, "Photo count scrape unavailable - progress stays indeterminate")
                } else {
                    Log.i(AUTH_LOG_TAG, "Photo count scrape: photos=${counts.photos} videos=${counts.videos}")
                    recordPhotoCounts(counts)
                }
            }
            onCookiesExtracted(probeResult)
        } else {
            _cookieDiagnostic.value = probeResult
            _manualDiagnosticDialog.value = probeResult
        }
    }

    /**
     * Persists the scraped library size so [app.acloudroid.qwq.feature.photos.data.MonthScanEngine]
     * can use it as the progress denominator.
     *
     * Deliberately tolerant of an uninitialised container: this callback can land while the WebView
     * is being torn down, and a failed count must never surface to the user.
     */
    private fun recordPhotoCounts(counts: PhotoCounts) {
        val container = runCatching {
            (getApplication<Application>() as IClouDroidApp).container
        }.getOrNull() ?: return

        viewModelScope.launch {
            runCatching {
                container.monthScanEngine.setEstimatedTotal(counts.total)
            }.onFailure {
                Log.d(AUTH_LOG_TAG, "Failed to record photo count: ${it.message}")
            }
        }
    }

    private fun initGoSession(cookieStr: String, isChinaMainland: Boolean, hasHsaTrust: Boolean) {
        _uiState.value = AuthUiState.Authenticating(
            getApplication<Application>().getString(R.string.auth_authenticating_routes)
        )
        Log.i(AUTH_LOG_TAG, "Calling Go InitSession (isChinaMainland=$isChinaMainland, hasHsaTrust=$hasHsaTrust)")

        viewModelScope.launch {
            try {
                val jsonResult = withContext(Dispatchers.IO) {
                    Icloudcore.initSession(cookieStr, isChinaMainland)
                }
                val json = JSONObject(jsonResult)
                val success = json.optBoolean("success", false)
                val errCode = json.optString("errorCode", "")
                val httpStatus = json.optInt("httpStatus", 0)
                Log.i(
                    AUTH_LOG_TAG,
                    "Go InitSession completed: success=$success, isChina=$isChinaMainland, errorCode=$errCode, httpStatus=$httpStatus"
                )

                if (success) {
                    val realDsid = json.optString("dsid", "").trim()
                    if (handleReloginAccountMismatchIfNeeded(realDsid, cookieStr, isChinaMainland)) {
                        return@launch
                    }
                    val dsid = realDsid.ifBlank { "未知 DSID" }
                    val ckUrl = json.optString("ckDatabaseUrl", "未获取到 CloudKit 节点")

                    sessionManager.updateRouteInfo(dsid, ckUrl)

                    // Check if Go core refreshed cookies silently
                    val updatedCookies = withContext(Dispatchers.IO) {
                        if (Icloudcore.hasCookieUpdates()) {
                            Icloudcore.getCurrentCookieString()
                        } else null
                    }
                    if (!updatedCookies.isNullOrBlank()) {
                        Log.i(AUTH_LOG_TAG, "Go core returned updated cookies, persisting...")
                        sessionManager.saveSession(
                            cookieStr = updatedCookies,
                            isChinaMainland = isChinaMainland,
                            dsid = dsid,
                            ckDatabaseUrl = ckUrl
                        )
                    }

                    _uiState.value = AuthUiState.LoggedIn(
                        dsid = dsid,
                        ckDatabaseUrl = ckUrl,
                        isChinaMainland = isChinaMainland,
                        hasHsaTrust = hasHsaTrust
                    )
                } else {
                    val rawErr = json.optString("errorMessage", "")
                    Log.w(AUTH_LOG_TAG, "Go InitSession reported failure: $rawErr")
                    if (rawErr.contains("AUTH_EXPIRED") || rawErr.contains("401") || rawErr.contains("421")) {
                        Log.w(AUTH_LOG_TAG, "Auth expired during InitSession. Clearing dead cookies and returning to NotLoggedIn so user can authenticate...")
                        val deadToken = sessionManager.extractAuthTokenValue(cookieStr)
                        sessionManager.invalidateToken(deadToken)
                        clearWebViewCookies()
                        sessionManager.clearSession(preserveDataOwner = true)
                        _uiState.value = AuthUiState.NotLoggedIn(
                            isChinaMainland = isChinaMainland,
                            showSessionExpiredAlert = true
                        )
                    } else {
                        val errMsg = rawErr.ifBlank {
                            getApplication<Application>().getString(app.acloudroid.qwq.R.string.auth_err_login_init_failed)
                        }
                        _uiState.value = AuthUiState.Error(errMsg, isChinaMainland)
                    }
                }
            } catch (e: Exception) {
                Log.e(AUTH_LOG_TAG, "Go InitSession threw", e)
                _uiState.value = AuthUiState.Error("系统异常: ${e.message}", isChinaMainland)
            }
        }
    }

    /**
     * Signs out and tears down **all** account-scoped local state (P2-018).
     *
     * Previously this only cleared the credential vault, the WebView cookies and WebStorage. The
     * Room photo cache and the Coil image cache survived, and both are keyed by CloudKit
     * `recordName` — identifiers that belong to a specific Apple ID. After switching account or
     * region the next session would therefore show the previous account's photos and then fail
     * every URL refresh against records it cannot see.
     *
     * Teardown order is deliberate and must not be reshuffled:
     *
     *  1. **Block the entry points** (`beginWipe`) — any in-flight `RemoteMediator` APPEND or Coil
     *     interceptor refresh is now refused, so nothing can write to the DB while we clear it.
     *     Doing this *after* clearing would let a page land on top of the empty tables and
     *     re-introduce the old rows.
     *  2. **Data layer** (Room) — the source of truth for the grid.
     *  3. **Image layer** (Coil) — bytes that were signed for the dead session.
     *  4. **Session layer** (cookies / vault) — last, so nothing above fails mid-way on a missing
     *     cookie and leaves a half-cleared state behind.
     *
     * The UI flips to [AuthUiState.NotLoggedIn] immediately so the grid disappears at once; the
     * cleanup itself continues in the background and is idempotent if it fails part-way (the user
     * can simply log out again).
     */
    /**
     * Resets the session cookies/tokens and launches the login screen again,
     * while preserving all local databases and file caches.
     */
    fun hasPreservedRealAccountData(): Boolean = sessionManager.hasPreservedRealAccountData()

    /**
     * Enters offline Demo Mode with author-captured sample photos, Live Photo, video, Drive docs,
     * Notes, Reminders, and Storage Overview without writing any iCloud login credentials.
     */
    fun enterDemoMode() {
        if (isLoggingOut) return
        val currentState = _uiState.value
        if (currentState is AuthUiState.Authenticating) return
        if (currentState is AuthUiState.LoggedIn && currentState.isDemoMode) return

        cooldownJob?.cancel()
        val application = getApplication<Application>()
        val container = (application as IClouDroidApp).container
        val currentRegion = sessionManager.isChinaMainland()
        _cookieDiagnostic.value = null
        _manualDiagnosticDialog.value = null
        _directAuthState.value = DirectAuthUiState()
        _uiState.value = AuthUiState.Authenticating(
            application.getString(R.string.demo_mode_preparing)
        )

        viewModelScope.launch {
            try {
                // Always start Demo Mode from a clean slate (also handles preserved relogin cache
                // after the user confirms in the entry dialog).
                val hadPrevData = sessionManager.hasPreservedRealAccountData() || sessionManager.hasDemoData()
                if (hadPrevData) {
                    wipeLocalDemoDatabasesAndCaches()
                    sessionManager.clearSession(context = application, preserveDataOwner = false)
                }
                sessionManager.setHasDemoData(true)
                sessionManager.setDemoMode(true)
                app.acloudroid.qwq.data.demo.DemoModeSeeder.seedAll(application, container)
                _uiState.value = AuthUiState.LoggedIn(
                    dsid = "DEMO",
                    ckDatabaseUrl = "offline://demo",
                    isChinaMainland = currentRegion,
                    hasHsaTrust = true,
                    isDemoMode = true
                )
                Log.i(AUTH_LOG_TAG, "Entered offline Demo Mode cleanly")
            } catch (e: Exception) {
                Log.e(AUTH_LOG_TAG, "Failed to enter Demo Mode", e)
                sessionManager.setDemoMode(false)
                runCatching { wipeLocalDemoDatabasesAndCaches() }
                sessionManager.setHasDemoData(false)
                _uiState.value = AuthUiState.NotLoggedIn(isChinaMainland = currentRegion)
            }
        }
    }

    /**
     * Exits offline Demo Mode, completely wipes all seeded demo rows and temporary media files,
     * resets ViewModels, and returns to the normal iCloud sign-in screen.
     */
    fun exitDemoMode() {
        if (!sessionManager.isDemoMode && !sessionManager.hasDemoData()) {
            _uiState.value = AuthUiState.NotLoggedIn(isChinaMainland = sessionManager.isChinaMainland())
            return
        }
        isLoggingOut = true
        cooldownJob?.cancel()
        val currentRegion = sessionManager.isChinaMainland()
        _cookieDiagnostic.value = null
        _manualDiagnosticDialog.value = null
        _directAuthState.value = DirectAuthUiState()
        sessionManager.setDemoMode(false)
        _uiState.value = AuthUiState.NotLoggedIn(isChinaMainland = currentRegion)

        viewModelScope.launch {
            try {
                wipeLocalDemoDatabasesAndCaches()
                sessionManager.setHasDemoData(false)
                Log.i(AUTH_LOG_TAG, "Exited offline Demo Mode and wiped demo sandbox")
            } catch (e: Exception) {
                Log.e(AUTH_LOG_TAG, "Exit Demo Mode teardown failed", e)
            } finally {
                delay(200L)
                isLoggingOut = false
            }
        }
    }

    private suspend fun wipeLocalDemoDatabasesAndCaches() {
        val application = getApplication<Application>()
        val container = (application as IClouDroidApp).container
        val repository = container.photoRepository
        repository.beginWipe()
        container.driveRepository.beginWipe()
        container.notesRepository.beginWipe()
        container.remindersRepository.beginWipe()
        try {
            container.monthScanEngine.resetProgress()
            repository.wipeAllData()
            container.driveRepository.wipeAllData()
            container.notesRepository.wipeAllData()
            container.remindersRepository.wipeAllData()
            withContext(Dispatchers.IO) {
                app.acloudroid.qwq.data.demo.DemoMediaExtractor.clearDemoFiles(application)
            }
            ICloudImageLoaderFactory.clearCaches(context = application, container = container)
            container.storageRepository.clearCache()
        } finally {
            repository.endWipe()
            container.driveRepository.endWipe()
            container.notesRepository.endWipe()
            container.remindersRepository.endWipe()
        }
    }

    fun relogin() {
        if (sessionManager.isDemoMode) {
            exitDemoMode()
            return
        }
        isLoggingOut = true
        cooldownJob?.cancel()

        val currentRegion = sessionManager.isChinaMainland()
        _cookieDiagnostic.value = null
        _manualDiagnosticDialog.value = null
        _directAuthState.value = DirectAuthUiState()

        _uiState.value = AuthUiState.NotLoggedIn(isChinaMainland = currentRegion)

        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { runCatching { Icloudcore.webAuthCancel() } }
                clearWebViewCookies()
                sessionManager.clearSession(preserveDataOwner = true)
                Log.i(
                    AUTH_LOG_TAG,
                    "Relogin session reset complete (region=${if (currentRegion) "cn" else "global"})"
                )
            } catch (e: Exception) {
                Log.e(AUTH_LOG_TAG, "Relogin reset failed", e)
            } finally {
                delay(COOKIE_CAPTURE_GRACE_MS)
                isLoggingOut = false
            }
        }
    }

    fun logout() {
        if (sessionManager.isDemoMode) {
            exitDemoMode()
            return
        }
        // Nothing may capture or persist credentials from here on: the WebView reloads the login
        // page while `removeAllCookies` is still in flight, which otherwise re-arms the session.
        isLoggingOut = true
        cooldownJob?.cancel()

        val currentRegion = sessionManager.isChinaMainland()
        val oldCookieStr = sessionManager.getCookieString().orEmpty()
        _cookieDiagnostic.value = null
        _manualDiagnosticDialog.value = null
        _directAuthState.value = DirectAuthUiState()

        // The VM state flips before the async teardown: LoggedIn → NotLoggedIn disposes AppShell
        // and the photo grid, so the user never sees the wiped-but-still-composed list.
        _uiState.value = AuthUiState.NotLoggedIn(isChinaMainland = currentRegion)

        viewModelScope.launch {
            val application = getApplication<Application>()
            val container = (application as IClouDroidApp).container
            val repository = container.photoRepository

            // 0. Stop all background workers & notifications first (P2-016).
            runCatching {
                ScanScheduler.cancel(application)
                PeriodicScanScheduler.cancel(application)
                ScanNotificationHelper.cancel(application)
                app.acloudroid.qwq.feature.photos.work.PhotoBackupWorker.cancelBackup(application)
                app.acloudroid.qwq.feature.photos.work.BackupAlarmScheduler.cancel(application)
                app.acloudroid.qwq.feature.photos.work.BackupNotificationHelper.cancel(application)
                app.acloudroid.qwq.feature.photos.work.BatchDownloadNotificationHelper.cancel(application)
                app.acloudroid.qwq.feature.drive.work.DriveUploadWorker.cancel(application)
                app.acloudroid.qwq.feature.reminders.work.RemindersSyncScheduler.cancel(application)
                app.acloudroid.qwq.feature.calendar.work.CalendarSyncScheduler.cancel(application)
            }.onFailure { Log.w(AUTH_LOG_TAG, "Failed to cancel background workers: ${it.message}") }

            // 1. Block new network work and stop the paging pipeline.
            repository.beginWipe()
            container.driveRepository.beginWipe()
            container.notesRepository.beginWipe()
            container.remindersRepository.beginWipe()
            container.calendarSyncRepository.beginWipe()
            container.contactsSyncRepository.beginWipe()

            try {
                // 1.5 Server-side logout (POST /setup/ws/1/logout?trustBrowsers=false&allBrowsers=false)
                // to revoke the web session & browser trust token on Apple's server and clear Go's
                // in-process currentSession. Best-effort: offline failures never block local wipe.
                val serverLogoutRes = withContext(Dispatchers.IO) {
                    runCatching { Icloudcore.logoutSession(oldCookieStr, currentRegion) }
                        .getOrElse { e -> "err=${e.message}" }
                }
                Log.i(AUTH_LOG_TAG, "Server-side logout result: $serverLogoutRes")

                // 2. Room & feature caches: full wipe across every module.
                container.monthScanEngine.resetProgress()
                runCatching { container.aiPhotoCoordinator.wipeAllIndexDataOnly() }
                val dbCleared = repository.wipeAllData()
                if (!dbCleared) {
                    Log.w(AUTH_LOG_TAG, "Photo database wipe failed, continuing teardown")
                }

                val driveCleared = container.driveRepository.wipeAllData()
                if (!driveCleared) {
                    Log.w(AUTH_LOG_TAG, "Drive database wipe failed, continuing teardown")
                }

                val notesCleared = container.notesRepository.wipeAllData()
                if (!notesCleared) {
                    Log.w(AUTH_LOG_TAG, "Notes database wipe failed, continuing teardown")
                }

                val remindersCleared = container.remindersRepository.wipeAllData()
                if (!remindersCleared) {
                    Log.w(AUTH_LOG_TAG, "Reminders database wipe failed, continuing teardown")
                }

                val calendarCleared = container.calendarSyncRepository.wipeAllData()
                if (!calendarCleared) {
                    Log.w(AUTH_LOG_TAG, "Calendar system account wipe failed, continuing teardown")
                }

                val contactsCleared = container.contactsSyncRepository.wipeAllData()
                if (!contactsCleared) {
                    Log.w(AUTH_LOG_TAG, "Contacts system account wipe failed, continuing teardown")
                }

                // Clear CloudMediaProvider & share upload disk caches.
                withContext(Dispatchers.IO) {
                    runCatching {
                        java.io.File(application.cacheDir, "cmp_previews").deleteRecursively()
                        java.io.File(application.cacheDir, "share_uploads").deleteRecursively()
                    }
                }

                // 3. Coil: memory + disk thumbnails keyed by foreign recordNames.
                val cachesCleared = ICloudImageLoaderFactory.clearCaches(
                    context = application,
                    container = container
                )
                if (!cachesCleared) {
                    Log.w(AUTH_LOG_TAG, "Coil cache clear failed, continuing teardown")
                }

                // Clear account-scoped backup bucket selections and cached storage snapshot so a
                // subsequent account never inherits the previous account's state.
                container.appSettings.clearEnabledBackupBuckets()
                container.storageRepository.clearCache()

                // 4. Session layer: WebView cookies, WebStorage, credential vault & avatar cache.
                clearWebViewCookies()
                sessionManager.clearSession(context = application, preserveDataOwner = false)

                Log.i(
                    AUTH_LOG_TAG,
                    "Logout complete (region=${if (currentRegion) "cn" else "global"}) " +
                        "db=$dbCleared drive=$driveCleared coil=$cachesCleared"
                )
            } catch (e: Exception) {
                // Teardown must never crash the app; a partial wipe is recoverable by logging out
                // again, whereas a crash here would strand the UI in a broken state.
                Log.e(AUTH_LOG_TAG, "Logout teardown failed", e)
            } finally {
                // Always release the guards, otherwise the next login could never sync.
                repository.endWipe()
                container.driveRepository.endWipe()
                container.notesRepository.endWipe()
                container.remindersRepository.endWipe()
                container.calendarSyncRepository.endWipe()
                container.contactsSyncRepository.endWipe()

                // Keep the credential guard up until the login page has finished reloading, so
                // the probe never reads a half-deleted cookie set. `removeAllCookies` completing
                // does not mean the page has settled; one extra frame at minimum is needed.
                delay(COOKIE_CAPTURE_GRACE_MS)
                isLoggingOut = false
                Log.d(AUTH_LOG_TAG, "Credential capture re-enabled")
            }
        }
    }

    /**
     * Guards "Re-login" against accidentally signing into a *different* Apple Account while the
     * previous account's local DBs, caches, and upload queue are still preserved on disk.
     *
     * When a mismatch is detected, immediately revokes and clears the new session while keeping
     * [SessionManager.getDataOwnerDsid] intact, and surfaces an explicit error prompt.
     */
    private suspend fun handleReloginAccountMismatchIfNeeded(
        newDsid: String,
        newCookieStr: String,
        isChinaMainland: Boolean
    ): Boolean {
        val ownerDsid = sessionManager.getDataOwnerDsid()
        if (!SessionManager.isReloginAccountMismatch(ownerDsid, newDsid)) {
            return false
        }
        Log.w(
            AUTH_LOG_TAG,
            "Blocked account switch during relogin (ownerDsid=$ownerDsid, newDsid=$newDsid)"
        )
        isLoggingOut = true
        try {
            withContext(Dispatchers.IO) {
                runCatching { Icloudcore.logoutSession(newCookieStr, isChinaMainland) }
            }
            clearWebViewCookies()
            sessionManager.clearSession(preserveDataOwner = true)
            val mismatchMsg = getApplication<Application>()
                .getString(R.string.auth_err_relogin_account_mismatch)
            _directAuthState.value = DirectAuthUiState(errorMessage = mismatchMsg)
            _manualDiagnosticDialog.value = null
            _cookieDiagnostic.value = null
            _uiState.value = AuthUiState.Error(
                errorMessage = mismatchMsg,
                isChinaMainland = isChinaMainland
            )
        } finally {
            delay(COOKIE_CAPTURE_GRACE_MS)
            isLoggingOut = false
        }
        return true
    }

    /**
     * Removes every WebView cookie and waits for the removal to actually complete.
     *
     * `removeAllCookies(null)` is asynchronous and passing `null` only discards the completion
     * callback — it does **not** make the call synchronous. The old implementation followed it
     * with `flush()` immediately, which could persist the *pre-deletion* cookie jar and leave the
     * credentials intact across a process restart.
     *
     * Bridging the callback into a suspend point fixes that, and it also has to run on the main
     * thread: the callback is only guaranteed to be delivered on the thread that owns the
     * WebView's looper.
     */
    private suspend fun clearWebViewCookies() = withContext(Dispatchers.Main) {
        try {
            val cookieManager = CookieManager.getInstance()
            suspendCancellableCoroutine<Unit> { cont ->
                cookieManager.removeAllCookies {
                    if (cont.isActive) cont.resume(Unit) { _, _, _ -> }
                }
            }
            cookieManager.flush()
            WebStorage.getInstance().deleteAllData()
            Log.i(AUTH_LOG_TAG, "WebView cookies and WebStorage cleared")
        } catch (e: Exception) {
            // WebView may never have been initialised (e.g. a fresh install that restored a
            // session without ever building the login page). Nothing to clear in that case.
            Log.w(AUTH_LOG_TAG, "WebView cookie clear skipped: ${e.message}")
        }
    }

    companion object {
        /**
         * How long [isLoggingOut] stays armed after the teardown finishes (P2-018).
         *
         * `removeAllCookies`'s callback fires when deletion is accepted, but the login page the
         * WebView reloaded into is still settling and will emit further `onPageStarted` /
         * `onPageFinished` events. Those fire the cookie probe, and a probe that lands in the
         * gap between "old cookies deleted" and "page fully reloaded" can still surface a
         * partially-populated set. A short grace window keeps the guard up across it.
         *
         * 800ms was chosen empirically: the observed login-page reload completes its probes
         * within ~1s of the logout tap, and the cost of being late is only that a genuinely
         * fast manual re-login waits an extra fraction of a second.
         */
        private const val COOKIE_CAPTURE_GRACE_MS = 800L
    }
}
