package app.acloudroid.qwq.ui.auth

import app.acloudroid.qwq.R
import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppBottomSheet
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AccountInfoDialog(
    state: AuthUiState.LoggedIn,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onLogout: () -> Unit
) {
    val style = LocalUiStyle.current
    val isMiuix = style == UiStyle.MIUIX
    val isOneUi = style == UiStyle.ONE_UI
    val useSheetTitle = isMiuix || isOneUi
    var showLogoutConfirm by remember { mutableStateOf(false) }
    val sheetTitle = if (state.isDemoMode) {
        stringResource(R.string.demo_account_title)
    } else {
        stringResource(R.string.account_info_title)
    }
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = if (useSheetTitle) sheetTitle else null,
        skipPartiallyExpanded = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = when {
                        isMiuix -> 4.dp
                        isOneUi -> 24.dp
                        else -> 24.dp
                    },
                    vertical = when {
                        isMiuix -> 8.dp
                        isOneUi -> 12.dp
                        else -> 24.dp
                    }
                )
        ) {
            if (!useSheetTitle) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (state.isDemoMode) Icons.Rounded.Explore else Icons.Default.CheckCircle,
                        contentDescription = sheetTitle,
                        tint = if (state.isDemoMode) MaterialTheme.colorScheme.primary else Color(0xFF4CAF50)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = sheetTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            AppGroupedCard(
                // Inside Window/Overlay/OneUI BottomSheet (which is surfaceContainer), use
                // `surface` so the info container has crisp contrast instead of blending in.
                containerColor = when {
                    isMiuix -> MiuixTheme.colorScheme.surface
                    isOneUi -> MaterialTheme.colorScheme.surface
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (state.isDemoMode) {
                        InfoItem(
                            label = stringResource(R.string.demo_account_mode_label),
                            value = stringResource(R.string.demo_account_mode_value)
                        )
                        InfoItem(
                            label = stringResource(R.string.demo_account_data_label),
                            value = stringResource(R.string.demo_account_data_value)
                        )
                    } else {
                        InfoItem(label = stringResource(R.string.account_info_node_label), value = if (state.isChinaMainland) stringResource(R.string.account_info_node_cn) else stringResource(R.string.account_info_node_intl))
                        InfoItem(label = stringResource(R.string.account_info_dsid_label), value = state.dsid)
                        InfoItem(label = stringResource(R.string.account_info_ck_label), value = state.ckDatabaseUrl)
                        InfoItem(
                            label = stringResource(R.string.account_info_2fa_label),
                            value = if (state.hasHsaTrust) stringResource(R.string.account_info_2fa_yes) else stringResource(R.string.account_info_2fa_no)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Settings is reached from here rather than from a fourth tab: it belongs to "this
            // account's app", not to one of the browsable sections.
            AppSecondaryButton(
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = AppIcons.settings(),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_settings))
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (state.isDemoMode) {
                AppPrimaryButton(
                    onClick = onLogout,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.demo_action_sign_in_icloud),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                AppSecondaryButton(
                    onClick = { showLogoutConfirm = true },
                    isDestructive = true,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.account_info_sign_out_desc),
                        fontWeight = if (useSheetTitle) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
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
private fun InfoItem(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}
