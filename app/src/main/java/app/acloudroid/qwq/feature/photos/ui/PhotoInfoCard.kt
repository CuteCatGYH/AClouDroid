package app.acloudroid.qwq.feature.photos.ui

import app.acloudroid.qwq.R
import androidx.compose.ui.res.stringResource

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.location.Address
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import android.util.Log
import android.util.LruCache
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.photos.data.PhotoExif
import app.acloudroid.qwq.feature.photos.data.PhotoExifParser
import app.acloudroid.qwq.feature.photos.data.PhotoRepository
import app.acloudroid.qwq.feature.photos.data.db.PersonWithStats
import app.acloudroid.qwq.feature.photos.data.db.PhotoAiFlags
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoDetectedFaceSummaryRow
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.feature.photos.ui.map.GeoCoordinateTransform
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.Material1Tokens
import app.acloudroid.qwq.ui.theme.OneUITokens
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Metadata card for the info panel.
 *
 * ## Layout
 *
 * A rounded sheet rather than a Material `ModalBottomSheet`, for two reasons: `ModalBottomSheet`
 * is a `Dialog` under the hood (so the viewer could not share composition with the grid), and a
 * plain surface can be offset-animated by its parent without stealing the back gesture.
 *
 * The information is laid out the way a native gallery does it: a big date/time header, then rows
 * of `icon + primary value + muted secondary detail`, grouped by concern (camera / exposure /
 * location / file).
 *
 * ## Missing data is expected, not exceptional
 *
 * Measured on a real library (docs/REFERENCE.md §2A): only about a third of records carry a
 * `{GPS}` block, and imports or screenshots may have no metadata at all. So the card **renders
 * whatever exists** and omits the rest:
 *
 *  - a row whose every field is absent is not rendered at all (no "Unknown" placeholders);
 *  - a group with no surviving rows disappears entirely (no empty "位置" section);
 *  - when there is no metadata at all, the file section still renders, so the card is never blank.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoInfoCard(
    photo: PhotoAssetEntity,
    repository: PhotoRepository,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    allPeople: List<PersonWithStats> = emptyList(),
    onOpenPerson: ((String) -> Unit)? = null,
    onRejectPerson: ((personId: String, assetId: String, personName: String) -> Unit)? = null,
    onReassignPerson: ((assetId: String, oldPersonId: String?, targetPersonId: String) -> Unit)? = null,
    onOpenLocation: ((latitude: Double, longitude: Double) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val faceSummaries by remember(photo.id) { repository.observeAiFaceSummaries(photo.id) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val ocrEntity by remember(photo.id) { repository.observeOcrText(photo.id) }
        .collectAsStateWithLifecycle(initialValue = null)
    var selectedFaceForAction by remember { mutableStateOf<PhotoDetectedFaceSummaryRow?>(null) }
    var reassignTargetForFace by remember { mutableStateOf<PhotoDetectedFaceSummaryRow?>(null) }
    var showOcrSelectSheet by remember { mutableStateOf(false) }
    var ocrRefining by remember(photo.id) { mutableStateOf(false) }

    // Re-run OCR on the high-resolution image whenever the user opens details for a photo.
    // Skip videos so opening details on a video never fetches full video streams or stalls playback.
    LaunchedEffect(photo.id) {
        if (photo.mediaType.equals("VIDEO", ignoreCase = true)) return@LaunchedEffect
        val coordinator = (context.applicationContext as? IClouDroidApp)?.container?.aiPhotoCoordinator
            ?: return@LaunchedEffect
        val appSettings = (context.applicationContext as? IClouDroidApp)?.container?.appSettings
            ?: return@LaunchedEffect
        if (!appSettings.edgeAiEnabled.value || !appSettings.edgeAiOcrEnabled.value) return@LaunchedEffect
        if (!coordinator.modelManager.state.value.hasOcr) return@LaunchedEffect
        ocrRefining = true
        try {
            coordinator.reRunHighResOcrForAsset(photo)
        } finally {
            ocrRefining = false
        }
    }

    // Ceiling for the card, so a photo with a very long metadata list scrolls instead of taking
    // over the screen. Short cards stay short.
    val maxCardHeight = LocalConfiguration.current.screenHeightDp.dp * 0.7f

    // Drag-to-dismiss for the card itself: a downward drag on the header closes it, mirroring the
    // viewer's own pull-down gesture. The sheet had no way out other than the small X before.
    var dragDown by remember { mutableFloatStateOf(0f) }

    // `photo.exifJson` is already the cache: null = never fetched, "" = fetched/found nothing.
    var exifJson by remember(photo.id) { mutableStateOf(photo.exifJson) }
    var loading by remember(photo.id) { mutableStateOf(false) }
    var error by remember(photo.id) { mutableStateOf<String?>(null) }

    // Reset the drag offset whenever a different photo is shown, so the card never opens already
    // translated off-screen.
    LaunchedEffect(photo.id) {
        dragDown = 0f
    }

    LaunchedEffect(photo.id) {
        if (exifJson != null) return@LaunchedEffect
        loading = true
        error = null
        val result = repository.fetchMetadata(photo.masterId)
        result.onSuccess { exifJson = it }
            .onFailure { error = it.message ?: context.getString(R.string.photo_info_err_fetch) }
        loading = false
    }

    val exif = remember(exifJson) { PhotoExifParser.parse(exifJson) }
    val uiStyle = LocalUiStyle.current
    val isOneUi = uiStyle == UiStyle.ONE_UI
    val isMiuix = uiStyle == UiStyle.MIUIX
    val isMaterial1 = uiStyle == UiStyle.MATERIAL1

    val sheetShape = when (uiStyle) {
        UiStyle.ONE_UI -> RoundedCornerShape(
            topStart = OneUITokens.DialogCornerRadius,
            topEnd = OneUITokens.DialogCornerRadius
        )
        UiStyle.MIUIX -> RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        UiStyle.MATERIAL1 -> RoundedCornerShape(Material1Tokens.SheetCornerRadius)
        UiStyle.MATERIAL -> RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    }
    val sheetColor = when (uiStyle) {
        UiStyle.ONE_UI -> MaterialTheme.colorScheme.background
        UiStyle.MIUIX -> MiuixTheme.colorScheme.surface
        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surface
        UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val sheetContentColor = if (isMiuix) MiuixTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface
    val mutedColor = if (isMiuix) MiuixTheme.colorScheme.onSurfaceVariantSummary else MaterialTheme.colorScheme.onSurfaceVariant
    val dividerColor = when (uiStyle) {
        UiStyle.MIUIX -> MiuixTheme.colorScheme.dividerLine
        UiStyle.ONE_UI -> MaterialTheme.colorScheme.outlineVariant
        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.outlineVariant
        UiStyle.MATERIAL -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    }
    val dividerThickness = when (uiStyle) {
        UiStyle.ONE_UI -> OneUITokens.DividerThickness
        UiStyle.MATERIAL1 -> Material1Tokens.DividerThickness
        else -> 0.5.dp
    }
    val horizontalInset = when (uiStyle) {
        UiStyle.ONE_UI -> 16.dp
        UiStyle.MIUIX -> 12.dp
        else -> 16.dp
    }

    // Height follows the content: an opaque card hugging its rows, not a full-screen sheet.
    Surface(
        shape = sheetShape,
        color = sheetColor,
        contentColor = sheetContentColor,
        tonalElevation = if (uiStyle == UiStyle.MATERIAL) 2.dp else 0.dp,
        shadowElevation = if (isMaterial1) 16.dp else 8.dp,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = maxCardHeight)
            .graphicsLayer { translationY = dragDown }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            // Top drag handle pill (omitted in classic Material Design 1)
            if (!isMaterial1) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            var local = 0f
                            detectVerticalDragGestures(
                                onDragStart = { local = 0f },
                                onDragEnd = {
                                    if (local > CARD_DISMISS_PX) onDismiss() else dragDown = 0f
                                },
                                onDragCancel = { dragDown = 0f }
                            ) { _, amount ->
                                local = (local + amount).coerceAtLeast(0f)
                                dragDown = local
                            }
                        }
                        .padding(top = 10.dp, bottom = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(if (isOneUi) 36.dp else if (isMiuix) 38.dp else 32.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(mutedColor.copy(alpha = 0.34f))
                    )
                }
            }

            // ---- Header: date + time, then close ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        var local = 0f
                        detectVerticalDragGestures(
                            onDragStart = { local = 0f },
                            onDragEnd = {
                                if (local > CARD_DISMISS_PX) onDismiss() else dragDown = 0f
                            },
                            onDragCancel = { dragDown = 0f }
                        ) { _, amount ->
                            local = (local + amount).coerceAtLeast(0f)
                            dragDown = local
                        }
                    }
                    .padding(
                        start = 20.dp,
                        end = 8.dp,
                        top = if (isMaterial1) 16.dp else 8.dp,
                        bottom = 12.dp
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = infoDate(photo.assetDate),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = sheetContentColor
                    )
                    Text(
                        text = infoTime(photo.assetDate),
                        style = if (isOneUi || isMiuix) {
                            MaterialTheme.typography.bodyMedium
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        fontWeight = if (isOneUi || isMiuix) FontWeight.Medium else FontWeight.SemiBold,
                        color = if (isOneUi || isMiuix) mutedColor else sheetContentColor
                    )
                }
                AppIconButton(
                    onClick = onDismiss,
                    tooltip = stringResource(R.string.action_close)
                ) {
                    Icon(
                        imageVector = AppIcons.close(),
                        contentDescription = stringResource(R.string.action_close),
                        tint = mutedColor
                    )
                }
            }

            if (isMaterial1) {
                HorizontalDivider(thickness = dividerThickness, color = dividerColor)
                Spacer(modifier = Modifier.height(8.dp))
            }

            val metadataBlock: @Composable () -> Unit = {
                when {
                    loading -> LoadingSkeleton()
                    error != null -> ErrorRow(
                        message = error!!,
                        onRetry = {
                            scope.launch {
                                loading = true
                                error = null
                                repository.fetchMetadata(photo.masterId, force = true)
                                    .onSuccess { exifJson = it }
                                    .onFailure { error = it.message }
                                loading = false
                            }
                        }
                    )
                    else -> MetadataBody(
                        photo = photo,
                        exif = exif,
                        context = context,
                        onOpenLocation = onOpenLocation?.let { openLoc ->
                            { lat, lon ->
                                onDismiss()
                                openLoc(lat, lon)
                            }
                        }
                    )
                }
            }

            if (isMaterial1) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                ) {
                    metadataBlock()
                }
            } else {
                AppGroupedCard(
                    modifier = Modifier.padding(horizontal = horizontalInset),
                    containerColor = when (uiStyle) {
                        UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainer
                        UiStyle.MIUIX -> null
                        UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainer
                        UiStyle.MATERIAL1 -> null
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        metadataBlock()
                    }
                }
            }

            if (faceSummaries.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                if (isMaterial1) {
                    HorizontalDivider(thickness = dividerThickness, color = dividerColor)
                    Spacer(Modifier.height(10.dp))
                }
                val chipShape = when (uiStyle) {
                    UiStyle.MATERIAL1 -> RoundedCornerShape(Material1Tokens.ButtonCornerRadius)
                    UiStyle.MIUIX -> RoundedCornerShape(10.dp)
                    else -> CircleShape
                }
                val chipBg = when (uiStyle) {
                    UiStyle.MIUIX -> MiuixTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val chipFg = when (uiStyle) {
                    UiStyle.MIUIX -> MiuixTheme.colorScheme.onSecondaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }
                val peopleContent: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.photos_info_people_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isMaterial1) MaterialTheme.colorScheme.primary else mutedColor
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val loader = ICloudImageLoaderFactory.peek()
                            for (face in faceSummaries) {
                                val label = face.personDisplayName?.takeIf { it.isNotBlank() }
                                    ?: if (face.subjectKind == PhotoAiFlags.SUBJECT_PET) {
                                        stringResource(R.string.photos_person_pet_badge)
                                    } else {
                                        "?"
                                    }
                                Surface(
                                    shape = chipShape,
                                    color = chipBg,
                                    contentColor = chipFg,
                                    modifier = Modifier.clickable { selectedFaceForAction = face }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val avatarFile = face.avatarPath?.takeIf { it.isNotBlank() }
                                        if (avatarFile != null && loader != null) {
                                            AsyncImage(
                                                model = java.io.File(avatarFile),
                                                imageLoader = loader,
                                                contentDescription = label,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                        } else if (face.subjectKind == PhotoAiFlags.SUBJECT_PET) {
                                            Icon(
                                                imageVector = Icons.Default.Pets,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                        }
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (isMaterial1) {
                    Box(modifier = Modifier.padding(horizontal = 6.dp)) {
                        peopleContent()
                    }
                } else {
                    AppGroupedCard(
                        modifier = Modifier.padding(horizontal = horizontalInset),
                        containerColor = when (uiStyle) {
                            UiStyle.ONE_UI, UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainer
                            else -> null
                        }
                    ) {
                        peopleContent()
                    }
                }
            }

            val recognized = ocrEntity?.recognizedText?.trim().orEmpty()
            if (recognized.isNotEmpty() || ocrRefining) {
                Spacer(Modifier.height(12.dp))
                if (isMaterial1) {
                    HorizontalDivider(thickness = dividerThickness, color = dividerColor)
                    Spacer(Modifier.height(6.dp))
                }
                val ocrRow: @Composable () -> Unit = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (recognized.isNotEmpty()) {
                                    Modifier.clickable { showOcrSelectSheet = true }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.TextFields,
                            contentDescription = null,
                            tint = mutedColor,
                            modifier = Modifier.padding(top = 2.dp).size(20.dp)
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.photos_info_ocr_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isMaterial1) MaterialTheme.colorScheme.primary else mutedColor
                                )
                                if (ocrRefining) {
                                    AppCircularProgressIndicator(size = 12.dp)
                                }
                            }
                            if (recognized.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = recognized.take(240),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sheetContentColor
                                )
                            }
                        }
                    }
                }
                if (isMaterial1) {
                    Box(modifier = Modifier.padding(horizontal = 6.dp)) {
                        ocrRow()
                    }
                } else {
                    AppGroupedCard(
                        modifier = Modifier.padding(horizontal = horizontalInset),
                        containerColor = when (uiStyle) {
                            UiStyle.ONE_UI, UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainer
                            else -> null
                        }
                    ) {
                        ocrRow()
                    }
                }
            }
        }
    }

    if (showOcrSelectSheet && ocrEntity?.recognizedText?.isNotBlank() == true) {
        OcrWordSelectSheet(
            text = ocrEntity?.recognizedText?.trim().orEmpty(),
            isRefining = ocrRefining,
            onDismiss = { showOcrSelectSheet = false }
        )
    }

    selectedFaceForAction?.let { face ->
        val personId = face.assignedPersonId
        val label = face.personDisplayName?.takeIf { it.isNotBlank() } ?: "?"
        AppAlertDialog(
            onDismissRequest = { selectedFaceForAction = null },
            title = label,
            dismissText = stringResource(R.string.action_cancel)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (!personId.isNullOrBlank() && onOpenPerson != null) {
                    AppTextActionButton(
                        text = stringResource(R.string.photos_info_view_person, label),
                        onClick = {
                            selectedFaceForAction = null
                            onDismiss()
                            onOpenPerson(personId)
                        }
                    )
                }
                if (!personId.isNullOrBlank() && onRejectPerson != null) {
                    AppTextActionButton(
                        text = stringResource(R.string.photos_person_action_not_this, label),
                        onClick = {
                            selectedFaceForAction = null
                            onRejectPerson(personId, photo.id, label)
                        }
                    )
                }
                if (!personId.isNullOrBlank()) {
                    val isAlreadyManualRef = face.manualOverride == PhotoAiFlags.MANUAL_REFERENCE
                    AppTextActionButton(
                        text = stringResource(
                            if (isAlreadyManualRef) R.string.photos_person_action_remove_reference
                            else R.string.photos_person_action_set_reference
                        ),
                        onClick = {
                            selectedFaceForAction = null
                            val coordinator = (context.applicationContext as? IClouDroidApp)?.container?.aiPhotoCoordinator
                            if (coordinator != null) {
                                scope.launch {
                                    if (isAlreadyManualRef) {
                                        coordinator.clusterer.removeReferenceFace(personId, face.faceId).onSuccess {
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.photos_person_ref_removed_toast),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    } else {
                                        coordinator.clusterer.addReferenceFace(personId, face.faceId).onSuccess {
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.photos_person_ref_added_toast, 1),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            }
                        }
                    )
                }
                if (onReassignPerson != null && allPeople.isNotEmpty()) {
                    AppTextActionButton(
                        text = stringResource(R.string.photos_person_action_reassign),
                        onClick = {
                            selectedFaceForAction = null
                            reassignTargetForFace = face
                        }
                    )
                }
            }
        }
    }

    reassignTargetForFace?.let { face ->
        val loader = ICloudImageLoaderFactory.peek()
        if (loader != null) {
            PersonTargetPickerSheet(
                show = true,
                title = stringResource(R.string.photos_person_reassign_title),
                candidates = allPeople.filter { it.person.id != face.assignedPersonId },
                unnamedPeople = allPeople.filter { it.person.verifiedType == 0 },
                imageLoader = loader,
                onDismiss = { reassignTargetForFace = null },
                onSelect = { targetId ->
                    reassignTargetForFace = null
                    onReassignPerson?.invoke(photo.id, face.assignedPersonId, targetId)
                }
            )
        }
    }
}

/**
 * Renders the sections that have content.
 *
 * Each helper returns `null` when there is nothing to show, and the section is skipped. That is the
 * whole mechanism behind "render what exists" — there is no branch that produces a placeholder row.
 */
@Composable
private fun MetadataBody(
    photo: PhotoAssetEntity,
    exif: PhotoExif?,
    context: Context,
    onOpenLocation: ((Double, Double) -> Unit)? = null
) {
    // ---- Camera ----
    val cameraPrimary = listOfNotNull(exif?.cameraMake, exif?.cameraModel)
        .joinToString(" ")
        .trim()
        .ifBlank { null }
    if (cameraPrimary != null || exif?.lensModel != null) {
        InfoRow(
            icon = Icons.Default.CameraAlt,
            primary = cameraPrimary ?: exif?.lensModel.orEmpty(),
            // Lens is secondary detail — shown under the body when both exist, alone otherwise.
            secondary = if (cameraPrimary != null) exif?.lensModel else null
        )
    }

    // ---- Exposure: joined into one row, as a gallery does ("1/739s · f/1.85 · 2.2mm") ----
    val exposureParts = buildList {
        PhotoInfoFormat.shutter(exif?.exposureTime)?.let { add(it) }
        PhotoInfoFormat.aperture(exif?.fNumber)?.let { add(it) }
        PhotoInfoFormat.focalLength(exif?.focalLength, exif?.focalLength35)?.let { add(it) }
    }
    val exposureSecondary = listOfNotNull(
        PhotoInfoFormat.iso(exif?.iso),
        PhotoInfoFormat.exposureBias(exif?.exposureBias)?.takeIf { it != "0 EV" }
    ).joinToString(" · ").ifBlank { null }

    if (exposureParts.isNotEmpty() || exposureSecondary != null) {
        InfoRow(
            icon = Icons.Default.Tune,
            primary = exposureParts.joinToString(" · ").ifBlank { exposureSecondary.orEmpty() },
            secondary = if (exposureParts.isNotEmpty()) exposureSecondary else null
        )
    }

    // ---- Location: resolves street-level address via system Geocoder (like Glimpse),
    // falling back immediately to our offline region name & coordinates ----
    val gpsLat = exif?.gps?.latitude ?: photo.latitude
    val gpsLon = exif?.gps?.longitude ?: photo.longitude
    if (gpsLat != null && gpsLon != null) {
        var detailedAddress by remember(gpsLat, gpsLon) {
            mutableStateOf(peekCachedSystemAddress(gpsLat, gpsLon))
        }
        LaunchedEffect(gpsLat, gpsLon) {
            if (detailedAddress == null) {
                detailedAddress = withTimeoutOrNull(3500L) {
                    resolveSystemAddress(context, gpsLat, gpsLon)
                }
            }
        }
        val placeLabel = detailedAddress ?: photo.locationName?.takeIf { it.isNotBlank() }
        val coordsText = PhotoInfoFormat.coordinates(gpsLat, gpsLon)
        val extraDetail = listOfNotNull(
            if (placeLabel != null) coordsText else null,
            PhotoInfoFormat.altitude(exif?.gps?.altitude),
            PhotoInfoFormat.direction(exif?.gps?.imgDirection)
        ).joinToString(" · ").ifBlank { null }
        LocationRow(
            primary = placeLabel ?: coordsText,
            detail = extraDetail,
            onOpenExternalMap = {
                // China mainland map/navigation apps (AMap/Didi/etc.) interpret geo: URI coords as GCJ-02.
                // Overseas & Taiwan coordinates remain standard WGS-84.
                val (navLat, navLon) = GeoCoordinateTransform.wgs84ToGcj02(gpsLat, gpsLon)
                val uri = Uri.parse(String.format(Locale.US, "geo:?q=%.8f,%.8f", navLat, navLon))
                val mapIntent = Intent(Intent.ACTION_VIEW, uri)
                try {
                    context.startActivity(
                        Intent.createChooser(
                            mapIntent,
                            context.getString(R.string.photo_info_open_map_chooser)
                        )
                    )
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.photo_info_no_map_app),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onOpenInAppMap = onOpenLocation?.let { open -> { open(gpsLat, gpsLon) } },
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(
                    ClipData.newPlainText(
                        context.getString(R.string.photo_info_coords_label),
                        "$gpsLat, $gpsLon"
                    )
                )
                Toast.makeText(context, context.getString(R.string.photo_info_coords_copied), Toast.LENGTH_SHORT).show()
            }
        )
    }

    // ---- File: always rendered, so the card is never empty ----
    val dimensions = if (photo.width > 0 && photo.height > 0) {
        "${photo.width} × ${photo.height}"
    } else {
        null
    }
    // UTI first, colour model as the fallback label, then dimensions. Any of them may be absent.
    val formatBits = listOfNotNull(
        photo.itemType.ifBlank { exif?.colorModel.orEmpty() }.ifBlank { null },
        dimensions
    ).joinToString(" · ").ifBlank { null }

    val sizeText = if (photo.size > 0) Formatter.formatFileSize(context, photo.size) else null

    InfoRow(
        icon = Icons.Default.Photo,
        primary = photo.filename,
        secondary = formatBits,
        trailing = sizeText
    )

    // Explain a short card rather than leaving the user wondering whether it failed to load.
    //
    // The test is "is there anything a camera would have written?", NOT `hasMetadata`. A screenshot
    // carries a plist with only a `{PNG}` block: `hasMetadata` is true, yet there is no camera, no
    // exposure and no location, so the card renders the file row alone. Verified on device with
    // IMG_2122.PNG (166-byte payload, hasMetadata=true, zero camera fields).
    if (!hasCameraInfo(exif)) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.photo_info_no_metadata),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 40.dp, end = 16.dp, top = 4.dp)
        )
    }
}

/**
 * True when the record carries at least one field only a camera would produce.
 *
 * File properties (dimensions, colour model) deliberately do not count — every asset has those,
 * including screenshots.
 */
private fun hasCameraInfo(exif: PhotoExif?): Boolean {
    if (exif == null) return false
    return !exif.cameraMake.isNullOrBlank() ||
        !exif.cameraModel.isNullOrBlank() ||
        !exif.lensModel.isNullOrBlank() ||
        exif.fNumber != null ||
        exif.exposureTime != null ||
        exif.iso != null ||
        exif.focalLength != null ||
        exif.gps != null
}

/** One `icon + primary/secondary` row. */
@Composable
private fun InfoRow(
    icon: ImageVector,
    primary: String,
    secondary: String? = null,
    trailing: String? = null
) {
    val isMiuix = LocalUiStyle.current == UiStyle.MIUIX
    val primaryColor = if (isMiuix) MiuixTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface
    val mutedColor = if (isMiuix) MiuixTheme.colorScheme.onSurfaceVariantSummary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp, horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = mutedColor,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = primary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = primaryColor
            )
            if (!secondary.isNullOrBlank()) {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor
                )
            }
        }
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodySmall,
                color = mutedColor
            )
        }
    }
}

/**
 * Location row:
 *  - Tap opens system map/navigation app chooser (`geo:?q=lat,lon` with GCJ-02 in China mainland).
 *  - Long press copies raw coordinates to clipboard with haptic feedback.
 *  - Trailing map button jumps directly to the in-app Photo Map at this location, with both
 *    a style-adapted [AppActionTooltip] on long-press and a subtle onboarding floating tooltip.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocationRow(
    primary: String,
    detail: String?,
    onOpenExternalMap: () -> Unit,
    onOpenInAppMap: (() -> Unit)?,
    onCopy: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val uiStyle = LocalUiStyle.current
    val isMiuix = uiStyle == UiStyle.MIUIX
    val primaryColor = if (isMiuix) MiuixTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface
    val mutedColor = if (isMiuix) MiuixTheme.colorScheme.onSurfaceVariantSummary else MaterialTheme.colorScheme.onSurfaceVariant
    val mapBtnShape = when (uiStyle) {
        UiStyle.MATERIAL1 -> RoundedCornerShape(Material1Tokens.ButtonCornerRadius)
        UiStyle.MIUIX -> RoundedCornerShape(10.dp)
        else -> CircleShape
    }
    val mapBtnBg = when (uiStyle) {
        UiStyle.MIUIX -> MiuixTheme.colorScheme.secondaryContainer
        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val mapBtnFg = when (uiStyle) {
        UiStyle.MIUIX -> MiuixTheme.colorScheme.onSecondaryContainer
        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    var showOnboardingTooltip by remember { mutableStateOf(false) }

    LaunchedEffect(onOpenInAppMap != null) {
        if (onOpenInAppMap == null) return@LaunchedEffect
        val prefs = context.getSharedPreferences(PHOTO_INFO_HINTS_PREFS, Context.MODE_PRIVATE)
        val dismissed = prefs.getBoolean(KEY_MAP_TOOLTIP_DISMISSED, false)
        val shownCount = prefs.getInt(KEY_MAP_TOOLTIP_SHOWN_COUNT, 0)
        if (!dismissed && shownCount < 3) {
            delay(220L)
            showOnboardingTooltip = true
            prefs.edit().putInt(KEY_MAP_TOOLTIP_SHOWN_COUNT, shownCount + 1).apply()
        }
    }

    fun markTooltipSeenAndOpenMap() {
        showOnboardingTooltip = false
        context.getSharedPreferences(PHOTO_INFO_HINTS_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MAP_TOOLTIP_DISMISSED, true)
            .apply()
        onOpenInAppMap?.invoke()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onOpenExternalMap,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onCopy()
                }
            )
            .padding(vertical = 10.dp, horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.LocationOn,
            contentDescription = null,
            tint = mutedColor,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = primary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = primaryColor
            )
            Text(
                text = detail?.let { stringResource(R.string.photo_info_coords_copy_hint_1, it) }
                    ?: stringResource(R.string.photo_info_coords_copy_hint_2),
                style = MaterialTheme.typography.bodySmall,
                color = mutedColor
            )
        }
        if (onOpenInAppMap != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(contentAlignment = Alignment.Center) {
                AppActionTooltip(
                    label = stringResource(R.string.photo_info_open_in_app_map_tooltip),
                    preferAbove = true
                ) {
                    Surface(
                        shape = mapBtnShape,
                        color = mapBtnBg,
                        shadowElevation = if (uiStyle == UiStyle.MATERIAL1) 2.dp else 0.dp,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(mapBtnShape)
                            .clickable { markTooltipSeenAndOpenMap() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Map,
                                contentDescription = stringResource(R.string.photo_info_open_in_app_map_tooltip),
                                tint = mapBtnFg,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                if (showOnboardingTooltip) {
                    val tooltipOffsetY = -with(density) { 42.dp.roundToPx() }
                    val (bubbleColor, bubbleTextColor, bubbleShape) = when (uiStyle) {
                        UiStyle.MIUIX -> {
                            val mc = MiuixTheme.colorScheme
                            val dark = mc.surface.luminance() < 0.5f
                            Triple(
                                if (dark) mc.surfaceContainerHighest else mc.onSurface.copy(alpha = 0.90f),
                                if (dark) mc.onSurface else mc.surface,
                                RoundedCornerShape(10.dp)
                            )
                        }
                        UiStyle.ONE_UI -> {
                            val cs = MaterialTheme.colorScheme
                            val dark = cs.surface.luminance() < 0.5f
                            Triple(
                                if (dark) cs.surfaceContainerHighest else cs.onSurface.copy(alpha = 0.90f),
                                if (dark) cs.onSurface else cs.surface,
                                RoundedCornerShape(14.dp)
                            )
                        }
                        UiStyle.MATERIAL1 -> Triple(
                            MaterialTheme.colorScheme.inverseSurface,
                            MaterialTheme.colorScheme.inverseOnSurface,
                            RoundedCornerShape(Material1Tokens.PopupCornerRadius)
                        )
                        UiStyle.MATERIAL -> Triple(
                            MaterialTheme.colorScheme.inverseSurface,
                            MaterialTheme.colorScheme.inverseOnSurface,
                            RoundedCornerShape(10.dp)
                        )
                    }
                    Popup(
                        alignment = Alignment.TopEnd,
                        offset = IntOffset(0, tooltipOffsetY),
                        properties = PopupProperties(focusable = false)
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showOnboardingTooltip,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Column(
                                horizontalAlignment = Alignment.End,
                                modifier = Modifier.clickable { markTooltipSeenAndOpenMap() }
                            ) {
                                Surface(
                                    shape = bubbleShape,
                                    color = bubbleColor,
                                    shadowElevation = 6.dp
                                ) {
                                    Text(
                                        text = stringResource(R.string.photo_info_open_in_app_map_tooltip),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = bubbleTextColor,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                                Canvas(
                                    modifier = Modifier
                                        .padding(end = 13.dp)
                                        .width(10.dp)
                                        .height(6.dp)
                                ) {
                                    val path = Path().apply {
                                        moveTo(0f, 0f)
                                        lineTo(size.width, 0f)
                                        lineTo(size.width * 0.5f, size.height)
                                        close()
                                    }
                                    drawPath(path = path, color = bubbleColor)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val PHOTO_INFO_HINTS_PREFS = "photo_info_hints"
private const val KEY_MAP_TOOLTIP_DISMISSED = "map_jump_tooltip_dismissed"
private const val KEY_MAP_TOOLTIP_SHOWN_COUNT = "map_jump_tooltip_shown_count"

private val systemAddressCache = LruCache<String, String>(200)

private fun systemAddressCacheKey(lat: Double, lon: Double): String =
    String.format(Locale.US, "%.5f,%.5f", lat, lon)

private fun peekCachedSystemAddress(lat: Double, lon: Double): String? =
    systemAddressCache.get(systemAddressCacheKey(lat, lon))

/**
 * Resolves a street/building-level address on-demand via Android's built-in [Geocoder]
 * (matching LineageOS Glimpse), backed by the device's system geocoding provider.
 */
private suspend fun resolveSystemAddress(context: Context, lat: Double, lon: Double): String? {
    val key = systemAddressCacheKey(lat, lon)
    systemAddressCache.get(key)?.let { return it }
    if (!Geocoder.isPresent()) return null

    val geocoder = Geocoder(context, Locale.getDefault())
    val address: Address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        suspendCancellableCoroutine { cont ->
            try {
                geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses.firstOrNull())
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resume(null)
                    }
                })
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }
    } else {
        withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull()
        }
    } ?: return null

    val line0 = address.getAddressLine(0)?.trim()?.takeIf { it.isNotBlank() }
    val formatted = line0 ?: listOfNotNull(
        address.adminArea,
        address.locality,
        address.subLocality,
        address.thoroughfare,
        address.subThoroughfare ?: address.featureName
    ).distinct().joinToString("").trim().takeIf { it.isNotBlank() }

    if (formatted != null) {
        systemAddressCache.put(key, formatted)
    }
    return formatted
}

/** Placeholder while metadata is in flight — bars, not a spinner, so the card does not jump. */
@Composable
private fun LoadingSkeleton() {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        repeat(3) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                        RoundedCornerShape(8.dp)
                    )
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(size = 16.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.photo_info_loading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ErrorRow(message: String, onRetry: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        TextButton(onClick = onRetry) { Text(stringResource(R.string.photo_info_retry)) }
    }
}

/**
 * Downward travel (px) on the card header before release dismisses it.
 *
 * Small on purpose: the card is a peek panel, so getting rid of it should feel immediate. It only
 * exists to reject the single stray pixel of movement in a tap.
 */
private const val CARD_DISMISS_PX = 120f

@Composable
private fun infoDate(timestamp: Long): String {
    if (timestamp <= 0) return stringResource(R.string.photo_info_unknown_date)
    return SimpleDateFormat(stringResource(R.string.photo_info_date_format_zh), Locale.getDefault()).format(Date(timestamp))
}

private fun infoTime(timestamp: Long): String {
    if (timestamp <= 0) return ""
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestamp))
}
