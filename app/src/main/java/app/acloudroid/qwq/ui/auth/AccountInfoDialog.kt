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
import androidx.compose.material.icons.filled.Settings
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
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = if (useSheetTitle) stringResource(R.string.account_info_title) else null,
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
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = stringResource(R.string.account_info_logged_in),
                        tint = Color(0xFF4CAF50)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.account_info_title),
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
                    InfoItem(label = stringResource(R.string.account_info_node_label), value = if (state.isChinaMainland) stringResource(R.string.account_info_node_cn) else stringResource(R.string.account_info_node_intl))
                    InfoItem(label = stringResource(R.string.account_info_dsid_label), value = state.dsid)
                    InfoItem(label = stringResource(R.string.account_info_ck_label), value = state.ckDatabaseUrl)
                    InfoItem(
                        label = stringResource(R.string.account_info_2fa_label),
                        value = if (state.hasHsaTrust) stringResource(R.string.account_info_2fa_yes) else stringResource(R.string.account_info_2fa_no)
                    )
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
