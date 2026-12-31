package app.acloudroid.qwq.ui.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField

@Composable
fun DirectLoginForm(
    state: DirectAuthUiState,
    onSubmitCredentials: (appleId: String, password: String) -> Unit,
    onSubmitCode: (code: String) -> Unit,
    onRequestSms: (phoneId: Int) -> Unit,
    onSelectSmsPhone: (phoneId: Int) -> Unit,
    onSwitchToSms: () -> Unit,
    onResendDeviceCode: () -> Unit,
    onSwitchToDevice: () -> Unit,
    onBackToCredentials: () -> Unit,
    onSwitchToWebLogin: () -> Unit,
    onRequestEnterDemoMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var appleId by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }

    // Clear password from UI state as soon as Apple moves us into 2FA.
    LaunchedEffect(state.phase) {
        if (state.phase is DirectAuthPhase.TwoFactor) {
            password = ""
            passwordVisible = false
        } else {
            code = ""
        }
    }

    AppGroupedCard(
        modifier = modifier,
        insideMargin = PaddingValues(20.dp)
    ) {
        AnimatedContent(
            targetState = state.phase,
            transitionSpec = {
                if (targetState is DirectAuthPhase.TwoFactor) {
                    (slideInHorizontally { it / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { -it / 4 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith
                        (slideOutHorizontally { it / 4 } + fadeOut())
                }
            },
            label = "DirectAuthPhaseTransition"
        ) { phase ->
            when (phase) {
                is DirectAuthPhase.Credentials -> {
                    CredentialsStep(
                        appleId = appleId,
                        onAppleIdChange = { appleId = it },
                        password = password,
                        onPasswordChange = { password = it },
                        passwordVisible = passwordVisible,
                        onTogglePasswordVisible = { passwordVisible = !passwordVisible },
                        isSubmitting = state.isSubmitting,
                        errorMessage = state.errorMessage,
                        suggestWebFallback = state.suggestWebFallback,
                        onSubmit = { onSubmitCredentials(appleId, password) },
                        onSwitchToWebLogin = onSwitchToWebLogin,
                        onRequestEnterDemoMode = onRequestEnterDemoMode
                    )
                }

                is DirectAuthPhase.TwoFactor -> {
                    TwoFactorStep(
                        phase = phase,
                        code = code,
                        onCodeChange = { v -> code = v.filter { it.isDigit() }.take(6) },
                        isSubmitting = state.isSubmitting,
                        resendCooldownSec = state.resendCooldownSec,
                        statusNotice = state.statusNotice,
                        errorMessage = state.errorMessage,
                        suggestWebFallback = state.suggestWebFallback,
                        onSubmitCode = { onSubmitCode(code) },
                        onRequestSms = onRequestSms,
                        onSelectSmsPhone = onSelectSmsPhone,
                        onSwitchToSms = onSwitchToSms,
                        onResendDeviceCode = onResendDeviceCode,
                        onSwitchToDevice = onSwitchToDevice,
                        onBack = onBackToCredentials,
                        onSwitchToWebLogin = onSwitchToWebLogin
                    )
                }
            }
        }
    }
}

@Composable
private fun CredentialsStep(
    appleId: String,
    onAppleIdChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    passwordVisible: Boolean,
    onTogglePasswordVisible: () -> Unit,
    isSubmitting: Boolean,
    errorMessage: String?,
    suggestWebFallback: Boolean,
    onSubmit: () -> Unit,
    onSwitchToWebLogin: () -> Unit,
    onRequestEnterDemoMode: (() -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    val canSubmit = !isSubmitting && appleId.isNotBlank() && password.isNotEmpty()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.auth_direct_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        AppTextField(
            value = appleId,
            onValueChange = onAppleIdChange,
            label = stringResource(R.string.auth_field_apple_id),
            placeholder = stringResource(R.string.auth_field_apple_id_placeholder),
            enabled = !isSubmitting,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next
            ),
            keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Down) }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentType = ContentType.Username + ContentType.EmailAddress
                }
        )

        AppTextField(
            value = password,
            onValueChange = onPasswordChange,
            label = stringResource(R.string.auth_field_password),
            enabled = !isSubmitting,
            singleLine = true,
            visualTransformation = if (passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.clearFocus()
                    if (canSubmit) onSubmit()
                }
            ),
            trailingIcon = {
                val pwdLabel = stringResource(
                    if (passwordVisible) R.string.auth_hide_password else R.string.auth_show_password
                )
                AppIconButton(
                    onClick = onTogglePasswordVisible,
                    enabled = !isSubmitting,
                    tooltip = pwdLabel
                ) {
                    Icon(
                        imageVector = if (passwordVisible) {
                            Icons.Rounded.VisibilityOff
                        } else {
                            Icons.Rounded.Visibility
                        },
                        contentDescription = pwdLabel
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentType = ContentType.Password
                }
        )

        // Concise single-line indicator for automatic keep-signed-in & trust-browser behavior.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.auth_auto_trust_badge),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Text(
            text = stringResource(R.string.auth_third_party_disclaimer),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            modifier = Modifier.padding(horizontal = 2.dp)
        )

        AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
            DirectAuthErrorBanner(
                message = errorMessage.orEmpty(),
                suggestWebFallback = suggestWebFallback,
                onSwitchToWebLogin = onSwitchToWebLogin
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        AppPrimaryButton(
            onClick = {
                focusManager.clearFocus()
                onSubmit()
            },
            enabled = canSubmit,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            if (isSubmitting) {
                AppCircularProgressIndicator(size = 18.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.auth_signing_in))
            } else {
                Text(stringResource(R.string.auth_action_sign_in))
            }
        }

        if (onRequestEnterDemoMode != null && !isSubmitting) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                AppTextActionButton(
                    text = stringResource(R.string.demo_entry_login_action),
                    onClick = onRequestEnterDemoMode
                )
            }
        }
    }
}

@Composable
private fun TwoFactorStep(
    phase: DirectAuthPhase.TwoFactor,
    code: String,
    onCodeChange: (String) -> Unit,
    isSubmitting: Boolean,
    resendCooldownSec: Int,
    statusNotice: String?,
    errorMessage: String?,
    suggestWebFallback: Boolean,
    onSubmitCode: () -> Unit,
    onRequestSms: (Int) -> Unit,
    onSelectSmsPhone: (Int) -> Unit,
    onSwitchToSms: () -> Unit,
    onResendDeviceCode: () -> Unit,
    onSwitchToDevice: () -> Unit,
    onBack: () -> Unit,
    onSwitchToWebLogin: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val selectedPhone = phase.phones.firstOrNull { it.id == phase.selectedPhoneId }
        ?: phase.phones.firstOrNull()
    val smsNeedsSend = phase.useSms && phase.sentSmsPhoneId != (selectedPhone?.id ?: phase.selectedPhoneId)
    val canVerify = !isSubmitting && !smsNeedsSend && code.length == 6

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            AppIconButton(
                onClick = onBack,
                enabled = !isSubmitting
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.auth_2fa_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = phase.appleId,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            text = when {
                phase.useSms && smsNeedsSend -> stringResource(R.string.auth_2fa_hint_select_sms)
                phase.useSms && selectedPhone != null ->
                    stringResource(R.string.auth_2fa_hint_sms, selectedPhone.displayNumber)
                else -> stringResource(R.string.auth_2fa_hint_device)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (phase.useSms && phase.phones.size > 1) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
                    .padding(vertical = 4.dp)
            ) {
                phase.phones.forEach { phone ->
                    val selected = phone.id == phase.selectedPhoneId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isSubmitting) {
                                onSelectSmsPhone(phone.id)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (selected) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.RadioButtonUnchecked
                            },
                            contentDescription = null,
                            tint = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = phone.displayNumber,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        if (!smsNeedsSend) {
            AppTextField(
                value = code,
                onValueChange = onCodeChange,
                label = stringResource(R.string.auth_2fa_code_label),
                placeholder = "000000",
                enabled = !isSubmitting,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (canVerify) onSubmitCode()
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentType = ContentType.SmsOtpCode
                    }
            )
        }

        if (!statusNotice.isNullOrBlank() && !smsNeedsSend) {
            Text(
                text = statusNotice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
            DirectAuthErrorBanner(
                message = errorMessage.orEmpty(),
                suggestWebFallback = suggestWebFallback,
                onSwitchToWebLogin = onSwitchToWebLogin
            )
        }

        if (smsNeedsSend) {
            val targetId = selectedPhone?.id ?: 0
            val sendLabel = if (resendCooldownSec > 0) {
                stringResource(R.string.auth_action_send_sms_countdown, resendCooldownSec)
            } else {
                stringResource(R.string.auth_action_send_sms)
            }
            AppPrimaryButton(
                onClick = {
                    focusManager.clearFocus()
                    if (targetId > 0) onRequestSms(targetId)
                },
                enabled = !isSubmitting && targetId > 0 && resendCooldownSec == 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                if (isSubmitting) {
                    AppCircularProgressIndicator(size = 18.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.auth_sending_sms))
                } else {
                    Text(sendLabel)
                }
            }

            if (!phase.smsOnly) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    AppTextActionButton(
                        text = stringResource(R.string.auth_action_use_device),
                        enabled = !isSubmitting,
                        onClick = onSwitchToDevice
                    )
                }
            }
        } else {
            AppPrimaryButton(
                onClick = {
                    focusManager.clearFocus()
                    onSubmitCode()
                },
                enabled = canVerify,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                if (isSubmitting) {
                    AppCircularProgressIndicator(size = 18.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.auth_verifying))
                } else {
                    Text(stringResource(R.string.auth_action_verify))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val resendLabel = if (resendCooldownSec > 0) {
                    stringResource(R.string.auth_action_resend_countdown, resendCooldownSec)
                } else {
                    stringResource(R.string.auth_action_resend)
                }
                AppTextActionButton(
                    text = resendLabel,
                    enabled = !isSubmitting && resendCooldownSec == 0,
                    onClick = {
                        if (phase.useSms) {
                            val targetId = selectedPhone?.id ?: 0
                            if (targetId > 0) onRequestSms(targetId)
                        } else {
                            onResendDeviceCode()
                        }
                    }
                )

                if (!phase.useSms && phase.phones.isNotEmpty()) {
                    AppTextActionButton(
                        text = stringResource(R.string.auth_action_use_sms),
                        enabled = !isSubmitting,
                        onClick = onSwitchToSms
                    )
                } else if (phase.useSms && !phase.smsOnly) {
                    AppTextActionButton(
                        text = stringResource(R.string.auth_action_use_device),
                        enabled = !isSubmitting,
                        onClick = onSwitchToDevice
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectAuthErrorBanner(
    message: String,
    suggestWebFallback: Boolean,
    onSwitchToWebLogin: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
        if (suggestWebFallback) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                AppSecondaryButton(onClick = onSwitchToWebLogin) {
                    Text(stringResource(R.string.auth_switch_to_web_login))
                }
            }
        }
    }
}
