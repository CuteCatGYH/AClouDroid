package app.acloudroid.qwq.ui.settings

import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.settings.AiModelMirror
import app.acloudroid.qwq.data.settings.AiVisionTier
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.photos.ai.model.AiModelCatalog
import app.acloudroid.qwq.feature.photos.ai.model.AiModelPackId
import app.acloudroid.qwq.feature.photos.ai.model.AiPackStatus
import app.acloudroid.qwq.feature.photos.ai.work.AiIndexScheduler
import app.acloudroid.qwq.feature.photos.ai.work.AiPhotoCoordinator
import app.acloudroid.qwq.feature.photos.data.db.AiIndexStatsRow
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppBottomSheet
import app.acloudroid.qwq.ui.design.AppGroupDivider
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppLinearProgressIndicator
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppSwitchPreference
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField
import kotlinx.coroutines.launch

@Composable
fun AiModelManagerSheet(
    coordinator: AiPhotoCoordinator,
    settings: AppSettings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modelState by coordinator.modelManager.state.collectAsStateWithLifecycle()
    val indexProgress by coordinator.indexingProgress.collectAsStateWithLifecycle()
    val stats by coordinator.observeAiStats().collectAsStateWithLifecycle(
        initialValue = AiIndexStatsRow(0, 0, 0, 0)
    )
    val mirror by settings.edgeAiModelMirror.collectAsStateWithLifecycle()
    val customUrl by settings.edgeAiCustomMirrorUrl.collectAsStateWithLifecycle()
    val edgeAiEnabled by settings.edgeAiEnabled.collectAsStateWithLifecycle()
    val privacyAccepted by settings.edgeAiPrivacyNoticeAccepted.collectAsStateWithLifecycle()
    val visionTier by settings.edgeAiVisionTier.collectAsStateWithLifecycle()
    val flagshipPetEnabled by settings.edgeAiFlagshipPetEnabled.collectAsStateWithLifecycle()
    val skipScreenshots by settings.edgeAiSkipScreenshots.collectAsStateWithLifecycle()
    val facePetEnabled by settings.edgeAiFacePetEnabled.collectAsStateWithLifecycle()
    val ocrEnabled by settings.edgeAiOcrEnabled.collectAsStateWithLifecycle()
    val semanticEnabled by settings.edgeAiSemanticEnabled.collectAsStateWithLifecycle()

    var pendingEnableAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun ensureEnabledThen(action: () -> Unit) {
        if (edgeAiEnabled || privacyAccepted) {
            if (!edgeAiEnabled) settings.setEdgeAiEnabled(true)
            action()
        } else {
            pendingEnableAction = action
        }
    }

    var customUrlDraft by remember(customUrl) { mutableStateOf(customUrl) }

    LaunchedEffect(Unit) {
        coordinator.modelManager.refreshSnapshot()
    }

    val zipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = coordinator.modelManager.importLocalZip(uri)
                val msg = if (res.isSuccess) {
                    context.getString(R.string.ai_models_zip_success, res.getOrDefault(0))
                } else {
                    res.exceptionOrNull()?.message ?: context.getString(R.string.ai_models_zip_failed)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.ai_models_sheet_title)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Mirror selector, accuracy tier & screenshot filter card
            AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    DropdownRow(
                        title = stringResource(R.string.ai_models_mirror_label),
                        subtitle = mirror.baseUrl.ifBlank { customUrl.ifBlank { AiModelMirror.HF_MIRROR.baseUrl } },
                        current = stringResource(mirror.labelRes),
                        options = AiModelMirror.entries.map { it to stringResource(it.labelRes) },
                        onSelect = { settings.setEdgeAiModelMirror(it) },
                        selectedValue = mirror
                    )
                    if (mirror == AiModelMirror.CUSTOM) {
                        AppGroupDivider()
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            AppTextField(
                                value = customUrlDraft,
                                onValueChange = {
                                    customUrlDraft = it
                                    settings.setEdgeAiCustomMirrorUrl(it)
                                },
                                label = stringResource(R.string.ai_models_custom_url_hint),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    AppGroupDivider()
                    DropdownRow(
                        title = stringResource(R.string.ai_models_tier_label),
                        current = stringResource(visionTier.labelRes),
                        options = AiVisionTier.entries.map { it to stringResource(it.labelRes) },
                        onSelect = { selected -> settings.setEdgeAiVisionTier(selected) },
                        selectedValue = visionTier
                    )
                    AppGroupDivider()
                    AppSwitchPreference(
                        title = stringResource(R.string.settings_item_edge_ai_skip_screenshots),
                        summary = stringResource(R.string.settings_item_edge_ai_skip_screenshots_desc),
                        checked = skipScreenshots,
                        onCheckedChange = { settings.setEdgeAiSkipScreenshots(it) }
                    )
                }
            }

            // Pack cards (only show the currently selected vision tier pack + optional DINOv2 / OCR / Semantic)
            val activeVisionPack = AiModelCatalog.visionPackForTier(visionTier)
            AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val (visionTitleRes, visionDescRes) = visionPackStrings(activeVisionPack)
                    PackRow(
                        title = stringResource(visionTitleRes),
                        desc = stringResource(visionDescRes),
                        status = modelState.packs[activeVisionPack],
                        featureChecked = facePetEnabled,
                        onFeatureToggle = { settings.setEdgeAiFacePetEnabled(it) },
                        onDownload = {
                            ensureEnabledThen {
                                coordinator.modelManager.startDownloadPack(activeVisionPack)
                            }
                        },
                        onCancel = { coordinator.modelManager.cancelDownload(activeVisionPack) },
                        onDelete = { scope.launch { coordinator.modelManager.deletePack(activeVisionPack) } }
                    )
                    AppGroupDivider()
                    PackRow(
                        title = stringResource(R.string.ai_pack_flagship_pet_title),
                        desc = stringResource(R.string.ai_pack_flagship_pet_desc),
                        status = modelState.packs[AiModelPackId.VISION_FLAGSHIP_PET],
                        featureChecked = flagshipPetEnabled,
                        onFeatureToggle = {
                            settings.setEdgeAiFlagshipPetEnabled(it)
                            coordinator.modelManager.scheduleIndexingIfAllEnabledReady()
                        },
                        onDownload = {
                            ensureEnabledThen {
                                if (!flagshipPetEnabled) settings.setEdgeAiFlagshipPetEnabled(true)
                                coordinator.modelManager.startDownloadPack(AiModelPackId.VISION_FLAGSHIP_PET)
                            }
                        },
                        onCancel = { coordinator.modelManager.cancelDownload(AiModelPackId.VISION_FLAGSHIP_PET) },
                        onDelete = { scope.launch { coordinator.modelManager.deletePack(AiModelPackId.VISION_FLAGSHIP_PET) } }
                    )
                    AppGroupDivider()
                    PackRow(
                        title = stringResource(R.string.ai_pack_ocr_title),
                        desc = stringResource(R.string.ai_pack_ocr_desc),
                        status = modelState.packs[AiModelPackId.OCR_CH_EN],
                        featureChecked = ocrEnabled,
                        onFeatureToggle = {
                            settings.setEdgeAiOcrEnabled(it)
                            coordinator.modelManager.scheduleIndexingIfAllEnabledReady()
                        },
                        onDownload = {
                            ensureEnabledThen {
                                coordinator.modelManager.startDownloadPack(AiModelPackId.OCR_CH_EN)
                            }
                        },
                        onCancel = { coordinator.modelManager.cancelDownload(AiModelPackId.OCR_CH_EN) },
                        onDelete = { scope.launch { coordinator.modelManager.deletePack(AiModelPackId.OCR_CH_EN) } }
                    )
                    AppGroupDivider()
                    PackRow(
                        title = stringResource(R.string.ai_pack_semantic_title),
                        desc = stringResource(R.string.ai_pack_semantic_desc),
                        status = modelState.packs[AiModelPackId.SEMANTIC_SIGLIP2],
                        featureChecked = semanticEnabled,
                        onFeatureToggle = {
                            settings.setEdgeAiSemanticEnabled(it)
                            coordinator.modelManager.scheduleIndexingIfAllEnabledReady()
                        },
                        onDownload = {
                            ensureEnabledThen {
                                coordinator.modelManager.startDownloadPack(AiModelPackId.SEMANTIC_SIGLIP2)
                            }
                        },
                        onCancel = { coordinator.modelManager.cancelDownload(AiModelPackId.SEMANTIC_SIGLIP2) },
                        onDelete = { scope.launch { coordinator.modelManager.deletePack(AiModelPackId.SEMANTIC_SIGLIP2) } }
                    )
                }
            }

            // Indexing status + bulk actions
            AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val statusLine = when {
                        indexProgress.isRunning -> indexProgress.formatRunningText(context)
                        indexProgress.pausedThermal -> stringResource(
                            R.string.settings_item_edge_ai_index_paused_thermal,
                            maxOf(stats.facePetCount, stats.semanticCount),
                            stats.visibleTotal
                        )
                        else -> stringResource(
                            R.string.settings_item_edge_ai_index_desc,
                            maxOf(stats.facePetCount, stats.semanticCount),
                            stats.visibleTotal
                        )
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (indexProgress.isRunning) {
                        val barProgress = when {
                            indexProgress.stage == app.acloudroid.qwq.feature.photos.ai.work.AiIndexingStage.SEEDING_CLOUD_PEOPLE &&
                                indexProgress.stageTotal > 0 ->
                                (indexProgress.stageDone.toFloat() / indexProgress.stageTotal).coerceIn(0f, 1f)
                            indexProgress.cumulativeTotal > 0 ->
                                (indexProgress.cumulativeDone.toFloat() / indexProgress.cumulativeTotal).coerceIn(0f, 1f)
                            else -> null
                        }
                        if (barProgress != null) {
                            AppLinearProgressIndicator(progress = barProgress)
                        }
                    }
                    val allEnabledModelsReady = modelState.areAllEnabledReady(
                        visionTier = visionTier,
                        facePetEnabled = facePetEnabled,
                        flagshipPetEnabled = flagshipPetEnabled,
                        ocrEnabled = ocrEnabled,
                        semanticEnabled = semanticEnabled
                    )
                    val hasAnyEnabledFeature = facePetEnabled || ocrEnabled || semanticEnabled
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppPrimaryButton(
                            onClick = {
                                ensureEnabledThen {
                                    coordinator.modelManager.startDownloadAllMissing()
                                }
                            },
                            enabled = !modelState.isAnyDownloading && hasAnyEnabledFeature && !allEnabledModelsReady,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.ai_models_action_download_all))
                        }
                        AppSecondaryButton(
                            onClick = { zipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.ai_models_action_import_zip))
                        }
                    }
                    val activeVisionReady = modelState.isTierReady(visionTier)
                    val useDino = flagshipPetEnabled && modelState.hasFlagshipPetReid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppSecondaryButton(
                            onClick = {
                                ensureEnabledThen {
                                    AiIndexScheduler.scheduleIncremental(context, settings, immediateUserTriggered = true)
                                    Toast.makeText(context, context.getString(R.string.ai_index_started_toast), Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = allEnabledModelsReady &&
                                !modelState.isAnyDownloading &&
                                !indexProgress.isRunning,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.ai_models_action_run_now))
                        }
                        AppSecondaryButton(
                            onClick = {
                                scope.launch {
                                    coordinator.syncAndPurgeScreenshotsIfEnabled()
                                    coordinator.clusterer.rebuildAllClusters(
                                        enableFace = activeVisionReady,
                                        enablePet = activeVisionReady && (useDino || modelState.hasSemantic),
                                        tier = visionTier,
                                        useDinoV2 = useDino
                                    )
                                    Toast.makeText(context, context.getString(R.string.ai_rebuild_started_toast), Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = activeVisionReady,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.ai_models_action_rebuild_people))
                        }
                    }
                    AppTextActionButton(
                        text = stringResource(R.string.ai_models_action_wipe_index),
                        onClick = {
                            scope.launch {
                                coordinator.wipeAllIndexDataOnly()
                                Toast.makeText(context, context.getString(R.string.ai_wipe_done_toast), Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }
        }
    }

    pendingEnableAction?.let { action ->
        EdgeAiPrivacyNoticeDialog(
            onConfirm = {
                pendingEnableAction = null
                settings.setEdgeAiPrivacyNoticeAccepted(true)
                settings.setEdgeAiEnabled(true)
                action()
            },
            onDismiss = { pendingEnableAction = null }
        )
    }
}

@Composable
internal fun EdgeAiPrivacyNoticeDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.ai_privacy_dialog_title),
        confirmText = stringResource(R.string.ai_privacy_dialog_confirm),
        dismissText = stringResource(R.string.action_cancel),
        onConfirm = onConfirm,
        useFilledConfirmInMaterial = true
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.ai_privacy_dialog_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 2.dp).size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.ai_privacy_dialog_accuracy_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun PackRow(
    title: String,
    desc: String,
    status: AiPackStatus?,
    featureChecked: Boolean,
    onFeatureToggle: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val ready = status?.isReady == true
    val downloading = status?.isDownloading == true
    val totalStr = status?.let { Formatter.formatShortFileSize(context, it.totalBytes) } ?: ""
    val doneStr = status?.let { Formatter.formatShortFileSize(context, it.downloadedBytes) } ?: ""

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        AppSwitchPreference(
            title = title,
            summary = desc,
            checked = featureChecked,
            onCheckedChange = onFeatureToggle
        )
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val label = when {
                    downloading -> "$doneStr / $totalStr"
                    ready -> stringResource(R.string.ai_models_status_ready, totalStr)
                    else -> stringResource(R.string.ai_models_status_not_downloaded, totalStr)
                }
                Text(
                    text = status?.errorMessage ?: label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (status?.errorMessage != null) {
                        MaterialTheme.colorScheme.error
                    } else if (ready) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                when {
                    downloading -> AppTextActionButton(
                        text = stringResource(R.string.ai_models_action_cancel),
                        onClick = onCancel
                    )
                    ready -> AppTextActionButton(
                        text = stringResource(R.string.ai_models_action_delete),
                        onClick = onDelete
                    )
                    else -> AppTextActionButton(
                        text = stringResource(R.string.ai_models_action_download),
                        onClick = onDownload
                    )
                }
            }
            if (downloading && status != null && status.totalBytes > 0L) {
                Spacer(Modifier.height(6.dp))
                AppLinearProgressIndicator(
                    progress = (status.downloadedBytes.toFloat() / status.totalBytes).coerceIn(0f, 1f)
                )
            }
        }
    }
}

private fun visionPackStrings(packId: AiModelPackId): Pair<Int, Int> = when (packId) {
    AiModelPackId.VISION_FACE_PET -> R.string.ai_pack_face_pet_title to R.string.ai_pack_face_pet_desc
    AiModelPackId.VISION_BALANCED -> R.string.ai_pack_balanced_title to R.string.ai_pack_balanced_desc
    AiModelPackId.VISION_FLAGSHIP_FACE -> R.string.ai_pack_flagship_face_title to R.string.ai_pack_flagship_face_desc
    else -> R.string.ai_pack_face_pet_title to R.string.ai_pack_face_pet_desc
}
