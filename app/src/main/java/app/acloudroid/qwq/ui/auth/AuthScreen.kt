package app.acloudroid.qwq.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppSegmentedTabs
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.OneUITokens
import app.acloudroid.qwq.ui.theme.UiStyle

private val WideBreakpoint = 680.dp

@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    onRequestEnterDemoMode: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val loginMode by viewModel.loginMode.collectAsStateWithLifecycle()
    val directAuthState by viewModel.directAuthState.collectAsStateWithLifecycle()
    val manualDiagnostic by viewModel.manualDiagnosticDialog.collectAsStateWithLifecycle()

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        when (val state = uiState) {
            // P2-013: never render NotLoggedInContent (and thus ICloudWebView) while the
            // persisted session is still being read.
            is AuthUiState.Checking -> {
                CheckingContent()
            }

            is AuthUiState.NotLoggedIn -> {
                NotLoggedInContent(
                    isChinaMainland = state.isChinaMainland,
                    showSessionExpiredAlert = state.showSessionExpiredAlert,
                    loginMode = loginMode,
                    directAuthState = directAuthState,
                    manualDiagnostic = manualDiagnostic,
                    cookieProbe = viewModel.cookieProbe,
                    onLoginModeSelected = { viewModel.setLoginMode(it) },
                    onRegionSelected = { viewModel.setRegion(it) },
                    onCookiesExtracted = { viewModel.onCookiesExtracted(it) },
                    onCookieDiagnostic = { viewModel.onCookieDiagnostic(it) },
                    onForceExtract = { viewModel.forceExtractCookies() },
                    onReloadWeb = { viewModel.reloadWebLogin() },
                    onDismissDiagnostic = { viewModel.dismissManualDiagnosticDialog() },
                    onSubmitDirectLogin = { id, pw -> viewModel.submitDirectLogin(id, pw) },
                    onSubmitDirectCode = { code -> viewModel.submitDirectCode(code) },
                    onRequestSms = { phoneId -> viewModel.requestSmsCode(phoneId) },
                    onSelectSmsPhone = { phoneId -> viewModel.selectSmsPhone(phoneId) },
                    onSwitchToSms = { viewModel.switchTwoFactorToSms() },
                    onResendDeviceCode = { viewModel.resendDeviceCode() },
                    onSwitchToDevice = { viewModel.switchTwoFactorToDevice() },
                    onBackToCredentials = { viewModel.backToCredentials() },
                    onRequestEnterDemoMode = onRequestEnterDemoMode
                )
            }

            is AuthUiState.Authenticating -> {
                AuthenticatingContent(message = state.message)
            }

            is AuthUiState.LoggedIn -> {
                LoggedInContent(
                    state = state,
                    onLogout = { viewModel.logout() }
                )
            }

            is AuthUiState.Error -> {
                ErrorContent(
                    errorMessage = state.errorMessage,
                    onRetry = { viewModel.setRegion(state.isChinaMainland, showExpiredAlert = true) }
                )
            }
        }
    }
}

@Composable
private fun CheckingContent() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        AppCircularProgressIndicator()
    }
}

@Composable
private fun NotLoggedInContent(
    isChinaMainland: Boolean,
    showSessionExpiredAlert: Boolean,
    loginMode: AuthLoginMode,
    directAuthState: DirectAuthUiState,
    manualDiagnostic: CookieValidationResult?,
    cookieProbe: CookieProbe,
    onLoginModeSelected: (AuthLoginMode) -> Unit,
    onRegionSelected: (Boolean) -> Unit,
    onCookiesExtracted: (CookieValidationResult) -> Unit,
    onCookieDiagnostic: (CookieValidationResult) -> Unit,
    onForceExtract: () -> Unit,
    onReloadWeb: () -> Unit,
    onDismissDiagnostic: () -> Unit,
    onSubmitDirectLogin: (String, String) -> Unit,
    onSubmitDirectCode: (String) -> Unit,
    onRequestSms: (Int) -> Unit,
    onSelectSmsPhone: (Int) -> Unit,
    onSwitchToSms: () -> Unit,
    onResendDeviceCode: () -> Unit,
    onSwitchToDevice: () -> Unit,
    onBackToCredentials: () -> Unit,
    onRequestEnterDemoMode: () -> Unit = {}
) {
    var showExpiredDialog by rememberSaveable(showSessionExpiredAlert) {
        mutableStateOf(showSessionExpiredAlert)
    }

    if (showExpiredDialog) {
        AppAlertDialog(
            onDismissRequest = { showExpiredDialog = false },
            title = stringResource(R.string.auth_session_expired_title),
            summary = stringResource(R.string.auth_session_expired_summary),
            confirmText = stringResource(R.string.action_confirm),
            onConfirm = { showExpiredDialog = false }
        )
    }

    if (manualDiagnostic != null) {
        CookieDiagnosticDialog(
            result = manualDiagnostic,
            onRetryExtract = onForceExtract,
            onDismiss = onDismissDiagnostic
        )
    }

    val modeTabs = listOf(
        stringResource(R.string.auth_mode_direct),
        stringResource(R.string.auth_mode_web)
    )
    val regionTabs = listOf(
        stringResource(R.string.auth_region_cn),
        stringResource(R.string.auth_region_global)
    )
    val uiStyle = LocalUiStyle.current
    val webCornerRadius = when (uiStyle) {
        UiStyle.ONE_UI -> OneUITokens.CardCornerRadius
        UiStyle.MIUIX -> 20.dp
        UiStyle.MATERIAL -> 16.dp
        UiStyle.MATERIAL1 -> 2.dp
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= WideBreakpoint

        if (isWide) {
            // Wide / Tablet / Foldable: Two-pane layout.
            // Left rail holds brand + mode/region controls (+ WebView actions);
            // Right pane gives 100% vertical space to the login form or full-height WebView.
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                Column(
                    modifier = Modifier
                        .width(316.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    AuthBrandHeader()

                    AppSegmentedTabs(
                        tabs = modeTabs,
                        selectedIndex = if (loginMode == AuthLoginMode.INPUT) 0 else 1,
                        onSelect = { idx ->
                            onLoginModeSelected(if (idx == 0) AuthLoginMode.INPUT else AuthLoginMode.WEB)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    AppSegmentedTabs(
                        tabs = regionTabs,
                        selectedIndex = if (isChinaMainland) 0 else 1,
                        onSelect = { idx -> onRegionSelected(idx == 0) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    AppSecondaryButton(
                        onClick = onRequestEnterDemoMode,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Explore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.demo_entry_action))
                    }

                    if (loginMode == AuthLoginMode.WEB) {
                        Spacer(modifier = Modifier.weight(1f, fill = false))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AppPrimaryButton(
                                onClick = onForceExtract,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.auth_action_extract_cookie))
                            }

                            AppSecondaryButton(
                                onClick = onReloadWeb,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.auth_action_reload_page))
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    when (loginMode) {
                        AuthLoginMode.INPUT -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 24.dp, vertical = 20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                DirectLoginForm(
                                    state = directAuthState,
                                    onSubmitCredentials = onSubmitDirectLogin,
                                    onSubmitCode = onSubmitDirectCode,
                                    onRequestSms = onRequestSms,
                                    onSelectSmsPhone = onSelectSmsPhone,
                                    onSwitchToSms = onSwitchToSms,
                                    onResendDeviceCode = onResendDeviceCode,
                                    onSwitchToDevice = onSwitchToDevice,
                                    onBackToCredentials = onBackToCredentials,
                                    onSwitchToWebLogin = { onLoginModeSelected(AuthLoginMode.WEB) },
                                    onRequestEnterDemoMode = onRequestEnterDemoMode,
                                    modifier = Modifier
                                        .widthIn(max = 440.dp)
                                        .fillMaxWidth()
                                )
                            }
                        }

                        AuthLoginMode.WEB -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 12.dp, end = 16.dp, bottom = 12.dp)
                                    .clip(RoundedCornerShape(webCornerRadius))
                                    .border(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                        shape = RoundedCornerShape(webCornerRadius)
                                    )
                            ) {
                                ICloudWebView(
                                    isChinaMainland = isChinaMainland,
                                    onCookiesExtracted = onCookiesExtracted,
                                    onCookieDiagnostic = onCookieDiagnostic,
                                    probe = cookieProbe
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Compact / Phone portrait: Minimal top bar + compact switchers + full remaining height.
            AppScaffold(
                topBar = {
                    AppSmallTopBar(
                        title = "AClouDroid",
                        actions = {
                            if (loginMode == AuthLoginMode.WEB) {
                                AppTextActionButton(
                                    text = stringResource(R.string.auth_action_extract_cookie),
                                    onClick = onForceExtract
                                )
                                AppIconButton(
                                    onClick = onReloadWeb,
                                    tooltip = stringResource(R.string.auth_action_reload_page)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = stringResource(R.string.auth_action_reload_page)
                                    )
                                }
                            } else {
                                AppTextActionButton(
                                    text = stringResource(R.string.demo_entry_short),
                                    onClick = onRequestEnterDemoMode
                                )
                            }
                        }
                    )
                },
                modifier = Modifier.fillMaxSize()
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .imePadding()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppSegmentedTabs(
                            tabs = modeTabs,
                            selectedIndex = if (loginMode == AuthLoginMode.INPUT) 0 else 1,
                            onSelect = { idx ->
                                onLoginModeSelected(if (idx == 0) AuthLoginMode.INPUT else AuthLoginMode.WEB)
                            },
                            height = 38.dp,
                            compact = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        AppSegmentedTabs(
                            tabs = regionTabs,
                            selectedIndex = if (isChinaMainland) 0 else 1,
                            onSelect = { idx -> onRegionSelected(idx == 0) },
                            height = 38.dp,
                            compact = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        when (loginMode) {
                            AuthLoginMode.INPUT -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    DirectLoginForm(
                                        state = directAuthState,
                                        onSubmitCredentials = onSubmitDirectLogin,
                                        onSubmitCode = onSubmitDirectCode,
                                        onRequestSms = onRequestSms,
                                        onSelectSmsPhone = onSelectSmsPhone,
                                        onSwitchToSms = onSwitchToSms,
                                        onResendDeviceCode = onResendDeviceCode,
                                        onSwitchToDevice = onSwitchToDevice,
                                        onBackToCredentials = onBackToCredentials,
                                        onSwitchToWebLogin = { onLoginModeSelected(AuthLoginMode.WEB) },
                                        onRequestEnterDemoMode = onRequestEnterDemoMode,
                                        modifier = Modifier
                                            .widthIn(max = 480.dp)
                                            .fillMaxWidth()
                                    )
                                }
                            }

                            AuthLoginMode.WEB -> {
                                ICloudWebView(
                                    isChinaMainland = isChinaMainland,
                                    onCookiesExtracted = onCookiesExtracted,
                                    onCookieDiagnostic = onCookieDiagnostic,
                                    probe = cookieProbe
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthBrandHeader() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Cloud,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(24.dp)
            )
        }
        Text(
            text = "AClouDroid",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun CookieDiagnosticDialog(
    result: CookieValidationResult,
    onRetryExtract: () -> Unit,
    onDismiss: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.auth_diag_title),
        confirmText = stringResource(R.string.auth_diag_retry_extract),
        onConfirm = onRetryExtract,
        dismissText = stringResource(R.string.action_close),
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.auth_diag_captured_count, result.cookieNames.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            CookieStatusRow(
                name = COOKIE_AUTH_TOKEN,
                present = result.hasAuthToken,
                length = result.valueLength(COOKIE_AUTH_TOKEN)
            )
            CookieStatusRow(
                name = COOKIE_PCS_CLOUDKIT,
                present = result.hasPcsCloudKit,
                length = result.valueLength(COOKIE_PCS_CLOUDKIT)
            )
            CookieStatusRow(
                name = COOKIE_HSA_TRUST,
                present = result.hasHsaTrust,
                length = result.valueLength(COOKIE_HSA_TRUST)
            )

            Spacer(modifier = Modifier.height(4.dp))

            val guidance = when {
                !result.hasAuthToken || !result.hasPcsCloudKit ->
                    stringResource(R.string.auth_diag_guide_incomplete)
                !result.hasHsaTrust ->
                    stringResource(R.string.auth_diag_guide_trust)
                else ->
                    stringResource(R.string.auth_diag_guide_retry)
            }
            Text(
                text = guidance,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CookieStatusRow(name: String, present: Boolean, length: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 2.dp)
    ) {
        Icon(
            imageVector = if (present) Icons.Rounded.CheckCircle else Icons.Rounded.Close,
            contentDescription = null,
            tint = if (present) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (present) {
                "$name (len=$length)"
            } else {
                stringResource(R.string.auth_diag_item_missing, name)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AuthenticatingContent(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AppCircularProgressIndicator(size = 32.dp)
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun LoggedInContent(
    state: AuthUiState.LoggedIn,
    onLogout: () -> Unit
) {
    var showLogoutConfirm by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AppGroupedCard(insideMargin = PaddingValues(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = Color(0xFF4CAF50)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.auth_ready_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                InfoRow(
                    label = stringResource(R.string.auth_info_region),
                    value = stringResource(
                        if (state.isChinaMainland) R.string.auth_region_cn else R.string.auth_region_global
                    )
                )
                InfoRow(label = stringResource(R.string.auth_info_dsid), value = state.dsid)
                InfoRow(label = stringResource(R.string.auth_info_ck_url), value = state.ckDatabaseUrl)
                InfoRow(
                    label = stringResource(R.string.auth_info_trust),
                    value = stringResource(
                        if (state.hasHsaTrust) R.string.auth_trust_captured else R.string.auth_trust_missing
                    )
                )
            }

            AppSecondaryButton(
                onClick = { showLogoutConfirm = true },
                isDestructive = true,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.auth_action_logout))
            }
        }
    }

    AppAlertDialog(
        show = showLogoutConfirm,
        onDismissRequest = { showLogoutConfirm = false },
        title = stringResource(R.string.account_info_sign_out_confirm_title),
        summary = stringResource(R.string.account_info_sign_out_confirm_message),
        confirmText = stringResource(R.string.account_info_sign_out_confirm_action),
        onConfirm = {
            showLogoutConfirm = false
            onLogout()
        },
        dismissText = stringResource(R.string.action_cancel),
        isDestructive = true,
        useFilledConfirmInMaterial = true
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ErrorContent(
    errorMessage: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.auth_error_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            AppPrimaryButton(onClick = onRetry) {
                Text(stringResource(R.string.auth_action_reload_login))
            }
        }
    }
}
