package app.acloudroid.qwq.feature.storage.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.photos.data.db.PhotoVideoCounts
import app.acloudroid.qwq.feature.storage.data.StorageUpgradeScreen
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppPullToRefreshBox
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.Material1Tokens
import app.acloudroid.qwq.ui.theme.UiStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface StorageNotificationDialog {
    data class Sent(val devices: List<String>) : StorageNotificationDialog
    data object Failed : StorageNotificationDialog
}

/**
 * Embeddable iCloud Storage Management pane hosted inside `SettingsScreen`'s detail pane so it:
 * - Opens in the **right 62% split pane** on foldables and tablets (`!isCompact`)
 * - Slides in with native predictive back on compact phones (`isCompact`)
 * - Uses One UI's native collapsing large-title `scrollModifier` cleanly without pull-to-refresh conflict
 */
@Composable
fun StorageManagementPane(
    refreshNonce: Long,
    topPad: Dp,
    bottomPad: Dp,
    scrollModifier: Modifier,
    isCompact: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val container = remember(context) {
        (context.applicationContext as IClouDroidApp).container
    }
    val storageRepo = container.storageRepository
    val uiStyle = LocalUiStyle.current

    val cachedSnapshot by storageRepo.cachedSnapshot.collectAsStateWithLifecycle()
    var snapshot by remember { mutableStateOf(cachedSnapshot) }
    var isInitialLoading by remember { mutableStateOf(cachedSnapshot == null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var backupDeviceCount by remember { mutableStateOf<Int?>(null) }
    var photoVideoCounts by remember { mutableStateOf<PhotoVideoCounts?>(null) }
    var eligibleDevices by remember { mutableStateOf<List<String>?>(null) }
    var eligibleDevicesLoaded by remember { mutableStateOf(false) }

    val memberAvatars = remember { mutableStateMapOf<String, ImageBitmap>() }

    // Upgrade dialog states
    var isLoadingUpgrade by remember { mutableStateOf(false) }
    var upgradeScreen by remember { mutableStateOf<StorageUpgradeScreen?>(null) }
    var selectedBuyParams by remember { mutableStateOf("") }
    var upgradeLoadError by remember { mutableStateOf(false) }

    // Continue on device states
    var isSendingNotification by remember { mutableStateOf(false) }
    var notificationDialog by remember { mutableStateOf<StorageNotificationDialog?>(null) }

    suspend fun loadAll(forceSpinner: Boolean) {
        if (forceSpinner) {
            isRefreshing = true
            storageRepo.clearMissingAvatars()
        }
        errorMessage = null
        coroutineScope {
            val usageJob = launch {
                val usageResult = storageRepo.fetchStorageUsage()
                usageResult.onSuccess { fresh ->
                    snapshot = fresh
                    errorMessage = null
                }.onFailure { err ->
                    if (snapshot == null) {
                        errorMessage = err.message ?: "Failed to load"
                    }
                }
                isInitialLoading = false
            }
            val devicesJob = launch {
                storageRepo.fetchBackupDeviceCount()?.let { backupDeviceCount = it }
            }
            val countsJob = launch {
                val cloudCounts = storageRepo.fetchCloudLibraryPhotoVideoCounts()
                if (cloudCounts != null) {
                    photoVideoCounts = PhotoVideoCounts(
                        photoCount = cloudCounts.first,
                        videoCount = cloudCounts.second
                    )
                } else {
                    val localCounts = runCatching {
                        withContext(Dispatchers.IO) {
                            container.photoDatabase.photoDao().getPhotoVideoCounts()
                        }
                    }.getOrNull()
                    if (localCounts != null && photoVideoCounts == null) {
                        photoVideoCounts = localCounts
                    }
                }
            }
            val codJob = launch {
                eligibleDevices = storageRepo.fetchContinueOnDeviceEligibleDevices()
                eligibleDevicesLoaded = true
            }
            usageJob.join()
            devicesJob.join()
            countsJob.join()
            codJob.join()
        }
        isInitialLoading = false
        isRefreshing = false
    }

    LaunchedEffect(refreshNonce) {
        loadAll(forceSpinner = refreshNonce > 0L)
    }

    // Load family member avatars via iCloud Contacts (email/name match) with setup fallback.
    val familyMembers = snapshot?.familyStorage?.members.orEmpty()
    LaunchedEffect(familyMembers, refreshNonce) {
        for (member in familyMembers) {
            val key = member.dsid.ifBlank { member.appleId }
            if (key.isBlank() || memberAvatars.containsKey(member.dsid)) continue
            launch {
                val bytes = storageRepo.fetchFamilyMemberAvatar(member) ?: return@launch
                val bmp = withContext(Dispatchers.Default) {
                    runCatching {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }.getOrNull()
                }
                if (bmp != null) {
                    memberAvatars[member.dsid] = bmp
                }
            }
        }
    }

    val onClickUpgrade: () -> Unit = {
        if (!isLoadingUpgrade) {
            isLoadingUpgrade = true
            scope.launch {
                val res = storageRepo.fetchUpgradeScreen()
                isLoadingUpgrade = false
                res.onSuccess { screen ->
                    upgradeScreen = screen
                    selectedBuyParams = screen.options.firstOrNull { it.selected }?.buyParams
                        ?: screen.options.firstOrNull()?.buyParams.orEmpty()
                }.onFailure {
                    upgradeLoadError = true
                }
            }
        }
    }

    val onContinueOnDevice: () -> Unit = {
        if (!isSendingNotification) {
            isSendingNotification = true
            scope.launch {
                val res = storageRepo.sendManageStorageToDevice()
                isSendingNotification = false
                notificationDialog = if (res.isSuccess) {
                    StorageNotificationDialog.Sent(eligibleDevices.orEmpty())
                } else {
                    StorageNotificationDialog.Failed
                }
            }
        }
    }

    val current = snapshot
    val horizontalPad = when (uiStyle) {
        UiStyle.MIUIX -> 16.dp
        UiStyle.ONE_UI -> 18.dp
        UiStyle.MATERIAL1 -> 16.dp
        UiStyle.MATERIAL -> 20.dp
    }
    val scrollState = rememberScrollState()

    when {
        isInitialLoading && current == null -> {
            if (uiStyle == UiStyle.ONE_UI) {
                Box(
                    modifier = modifier
                        .then(scrollModifier)
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(
                            top = topPad + 8.dp,
                            bottom = bottomPad + 28.dp,
                            start = horizontalPad,
                            end = horizontalPad
                        ),
                    contentAlignment = Alignment.TopCenter
                ) {
                    OneUiStorageCheckingPlaceholder(
                        modifier = Modifier.widthIn(max = 680.dp)
                    )
                }
            } else {
                Box(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(top = topPad, bottom = bottomPad),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppCircularProgressIndicator()
                        Text(
                            text = stringResource(R.string.storage_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        current == null -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(top = topPad, bottom = bottomPad, start = 24.dp, end = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Cloud,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = stringResource(R.string.storage_load_failed),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AppPrimaryButton(
                        onClick = {
                            isInitialLoading = true
                            scope.launch { loadAll(forceSpinner = false) }
                        }
                    ) {
                        Text(stringResource(R.string.storage_action_retry))
                    }
                }
            }
        }

        else -> {
            // AppPullToRefreshBox wraps outside scrollModifier so downward drag first expands
            // the collapsing large header (One UI / Material 3) and ONLY pulls to refresh once
            // the header is already fully expanded (eliminates gesture conflict).
            AppPullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = {
                    if (!isRefreshing) {
                        scope.launch { loadAll(forceSpinner = true) }
                    }
                },
                indicatorTopOffset = topPad,
                modifier = modifier.fillMaxSize()
            ) {
                Box(
                    modifier = scrollModifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(
                            top = topPad + 8.dp,
                            bottom = bottomPad + 32.dp,
                            start = horizontalPad,
                            end = horizontalPad
                        ),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = if (uiStyle == UiStyle.MATERIAL) 880.dp else 680.dp)
                    ) {
                        when (uiStyle) {
                            UiStyle.MATERIAL -> Material3StorageContent(
                                snapshot = current,
                                backupDeviceCount = backupDeviceCount,
                                photoVideoCounts = photoVideoCounts,
                                memberAvatars = memberAvatars,
                                eligibleDevices = eligibleDevices,
                                eligibleDevicesLoaded = eligibleDevicesLoaded,
                                isLoadingUpgrade = isLoadingUpgrade,
                                isSendingNotification = isSendingNotification,
                                showInlineTitle = false,
                                onClickUpgrade = onClickUpgrade,
                                onContinueOnDevice = onContinueOnDevice
                            )
                            UiStyle.ONE_UI -> OneUiStorageContent(
                                snapshot = current,
                                isRefreshing = isRefreshing,
                                backupDeviceCount = backupDeviceCount,
                                photoVideoCounts = photoVideoCounts,
                                memberAvatars = memberAvatars,
                                eligibleDevices = eligibleDevices,
                                eligibleDevicesLoaded = eligibleDevicesLoaded,
                                isLoadingUpgrade = isLoadingUpgrade,
                                isSendingNotification = isSendingNotification,
                                onClickUpgrade = onClickUpgrade,
                                onContinueOnDevice = onContinueOnDevice
                            )
                            UiStyle.MIUIX -> MiuixStorageContent(
                                snapshot = current,
                                backupDeviceCount = backupDeviceCount,
                                photoVideoCounts = photoVideoCounts,
                                memberAvatars = memberAvatars,
                                eligibleDevices = eligibleDevices,
                                eligibleDevicesLoaded = eligibleDevicesLoaded,
                                isLoadingUpgrade = isLoadingUpgrade,
                                isSendingNotification = isSendingNotification,
                                onClickUpgrade = onClickUpgrade,
                                onContinueOnDevice = onContinueOnDevice
                            )
                            UiStyle.MATERIAL1 -> Material1StorageContent(
                                snapshot = current,
                                backupDeviceCount = backupDeviceCount,
                                photoVideoCounts = photoVideoCounts,
                                memberAvatars = memberAvatars,
                                eligibleDevices = eligibleDevices,
                                eligibleDevicesLoaded = eligibleDevicesLoaded,
                                isLoadingUpgrade = isLoadingUpgrade,
                                isSendingNotification = isSendingNotification,
                                onClickUpgrade = onClickUpgrade,
                                onContinueOnDevice = onContinueOnDevice
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- Upgrade iCloud+ Plan Dialog ----
    val activeUpgrade = upgradeScreen
    if (activeUpgrade != null) {
        val selectedOption = activeUpgrade.options.firstOrNull { it.buyParams == selectedBuyParams }
            ?: activeUpgrade.options.firstOrNull()
        val optionCorner = if (uiStyle == UiStyle.MATERIAL1) Material1Tokens.CardCornerRadius else 14.dp
        AppAlertDialog(
            show = true,
            onDismissRequest = {
                if (!isSendingNotification) upgradeScreen = null
            },
            title = stringResource(R.string.storage_upgrade_dialog_title),
            confirmText = if (isSendingNotification) {
                stringResource(R.string.storage_cod_sending)
            } else {
                stringResource(R.string.storage_upgrade_confirm)
            },
            confirmEnabled = !isSendingNotification && selectedOption != null && selectedOption.buyParams.isNotBlank(),
            onConfirm = {
                val opt = selectedOption ?: return@AppAlertDialog
                if (!isSendingNotification) {
                    isSendingNotification = true
                    scope.launch {
                        val res = storageRepo.sendUpgradePlanToDevice(opt.buyParams)
                        isSendingNotification = false
                        upgradeScreen = null
                        notificationDialog = if (res.isSuccess) {
                            StorageNotificationDialog.Sent(eligibleDevices.orEmpty())
                        } else {
                            StorageNotificationDialog.Failed
                        }
                    }
                }
            },
            dismissText = stringResource(R.string.action_cancel),
            onDismiss = {
                if (!isSendingNotification) upgradeScreen = null
            },
            useFilledConfirmInMaterial = true
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Surface(
                    shape = RoundedCornerShape(optionCorner),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.storage_upgrade_third_party_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
                if (activeUpgrade.message.isNotBlank()) {
                    Text(
                        text = activeUpgrade.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                for (opt in activeUpgrade.options) {
                    val isSelected = opt.buyParams == selectedOption?.buyParams
                    val borderColor = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                    val containerColor = if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                    Surface(
                        shape = RoundedCornerShape(optionCorner),
                        color = containerColor,
                        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(optionCorner))
                            .clickable(enabled = !isSendingNotification) {
                                selectedBuyParams = opt.buyParams
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = if (isSelected) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.RadioButtonUnchecked
                                },
                                contentDescription = null,
                                tint = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = opt.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (opt.details.isNotBlank()) {
                                    Text(
                                        text = opt.details,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (opt.subtitle.isNotBlank()) {
                                Text(
                                    text = opt.subtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
                val footerText = selectedOption?.footer.orEmpty()
                if (footerText.isNotBlank()) {
                    Text(
                        text = footerText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // ---- Upgrade Load Error Dialog ----
    if (upgradeLoadError) {
        AppAlertDialog(
            show = true,
            onDismissRequest = { upgradeLoadError = false },
            title = stringResource(R.string.storage_upgrade_unavailable_title),
            summary = stringResource(R.string.storage_upgrade_unavailable_desc),
            confirmText = stringResource(R.string.storage_action_ok),
            onConfirm = { upgradeLoadError = false }
        )
    }

    // ---- Notification Sent / Failed Dialog ----
    when (val dlg = notificationDialog) {
        is StorageNotificationDialog.Sent -> {
            val line1 = formatDeviceNotificationLine(dlg.devices)
            val line2 = stringResource(R.string.storage_cod_sent_requirement)
            val fullSummary = if (line1.isNotBlank()) "$line1\n\n$line2" else line2
            AppAlertDialog(
                show = true,
                onDismissRequest = { notificationDialog = null },
                title = stringResource(R.string.storage_cod_sent_title),
                summary = fullSummary,
                confirmText = stringResource(R.string.storage_action_ok),
                onConfirm = { notificationDialog = null },
                useFilledConfirmInMaterial = true
            )
        }
        StorageNotificationDialog.Failed -> {
            AppAlertDialog(
                show = true,
                onDismissRequest = { notificationDialog = null },
                title = stringResource(R.string.storage_cod_failed_title),
                summary = stringResource(R.string.storage_cod_failed_desc),
                confirmText = stringResource(R.string.storage_action_ok),
                onConfirm = { notificationDialog = null }
            )
        }
        null -> Unit
    }
}

@Composable
private fun formatDeviceNotificationLine(devices: List<String>): String = when (devices.size) {
    0 -> ""
    1 -> stringResource(R.string.storage_cod_sent_devices_one, devices[0])
    2 -> stringResource(R.string.storage_cod_sent_devices_two, devices[0], devices[1])
    3 -> stringResource(R.string.storage_cod_sent_devices_three, devices[0], devices[1], devices[2])
    else -> stringResource(
        R.string.storage_cod_sent_devices_more,
        devices[0],
        devices[1],
        devices[2],
        devices.size - 3
    )
}
