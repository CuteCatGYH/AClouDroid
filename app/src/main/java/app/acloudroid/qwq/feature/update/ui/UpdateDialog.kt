package app.acloudroid.qwq.feature.update.ui

import app.acloudroid.qwq.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.feature.update.data.ReleaseInfo
import app.acloudroid.qwq.ui.component.MarkdownText
import app.acloudroid.qwq.ui.design.AppAlertDialog

/**
 * Dialog displaying update notes and action button to open GitHub release page in browser.
 */
@Composable
fun UpdateDialog(
    releaseInfo: ReleaseInfo,
    onDismiss: () -> Unit,
    onConfirmUpdate: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.update_dialog_title, releaseInfo.tagName),
        confirmText = stringResource(R.string.update_dialog_btn_confirm),
        useFilledConfirmInMaterial = true,
        onConfirm = {
            onConfirmUpdate()
            onDismiss()
        },
        dismissText = stringResource(R.string.update_dialog_btn_dismiss)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState())
        ) {
            if (releaseInfo.publishedAt.isNotBlank()) {
                Text(
                    text = stringResource(R.string.update_dialog_published_at, releaseInfo.publishedAt.take(10)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            Text(
                text = stringResource(R.string.update_dialog_release_notes),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (releaseInfo.releaseNotes.isNotBlank()) {
                MarkdownText(
                    markdown = releaseInfo.releaseNotes,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = stringResource(R.string.update_dialog_no_notes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
