package app.acloudroid.qwq.feature.storage.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.photos.data.db.PhotoVideoCounts
import app.acloudroid.qwq.feature.storage.data.FamilyMemberUsage
import app.acloudroid.qwq.feature.storage.data.StorageApiFormatters
import app.acloudroid.qwq.feature.storage.data.StorageMediaCategory
import app.acloudroid.qwq.feature.storage.data.StorageUsageSnapshot
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.OneUILoadingIndicator
import app.acloudroid.qwq.ui.theme.LocalMaterial1Colors
import app.acloudroid.qwq.ui.theme.Material1Tokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.pow

internal data class StorageBarSegment(
    val key: String,
    val label: String,
    val color: Color,
    val bytes: Long
)

// =================================================================================================
// 1. MATERIAL 3 STYLE — Pixel / Android 14-16 Storage (Reference Image 1)
//    Huge bold used number + thick monochrome pill bar + rounded upgrade card + per-item thin bars
// =================================================================================================

@Composable
internal fun Material3StorageContent(
    snapshot: StorageUsageSnapshot,
    backupDeviceCount: Int?,
    photoVideoCounts: PhotoVideoCounts?,
    memberAvatars: Map<String, ImageBitmap>,
    eligibleDevices: List<String>?,
    eligibleDevicesLoaded: Boolean,
    isLoadingUpgrade: Boolean,
    isSendingNotification: Boolean,
    showInlineTitle: Boolean = false,
    onClickUpgrade: () -> Unit,
    onContinueOnDevice: () -> Unit
) {
    val m3Easing = remember { CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f) }
    val fillAnimState = remember { Animatable(0f) }
    LaunchedEffect(snapshot) {
        fillAnimState.snapTo(0f)
        fillAnimState.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 950, easing = m3Easing)
        )
    }
    val fillAnim = fillAnimState.value
    val animatedUsedBytes = (snapshot.usedBytes.toDouble() * fillAnim).toLong()
    val (usedNum, usedUnit) = remember(animatedUsedBytes, snapshot.usedBytes, fillAnim > 0.995f) {
        StorageApiFormatters.splitAppleStorageSize(
            if (fillAnim > 0.995f) snapshot.usedBytes else animatedUsedBytes
        )
    }
    val tierBadge = remember(snapshot.totalBytes) {
        StorageApiFormatters.formatStorageTierBadge(snapshot.totalBytes)
    }
    val usedFraction = if (snapshot.totalBytes > 0L) {
        (snapshot.usedBytes.toDouble() / snapshot.totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val visibleCategories = rememberVisibleCategories(snapshot)
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // Follow Material 3 Expressive (Android 16/17) Monet color tokens
    val monetBarColor = if (snapshot.quotaStatus.overQuota) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val monetTrackColor = MaterialTheme.colorScheme.secondaryContainer
    val cardColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Large left-aligned M3 page headline (hidden when Material3LargeTopBar owns title)
        if (showInlineTitle) {
            Text(
                text = stringResource(R.string.storage_screen_title),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        // Hero numeric row: "已使用 1.2 TB" left + "共 2 TB" right + M3E 36dp thick split progress bar
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.storage_m3_used_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Text(
                        text = usedNum,
                        fontSize = 48.sp,
                        lineHeight = 52.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = usedUnit,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.storage_m3_total_fmt, tierBadge),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            // Android 16/17 M3E thick 36dp expressive split bar with gap + trailing stop dot
            M3eExpressiveHeroProgressBar(
                progress = (usedFraction * fillAnim).coerceIn(0f, 1f),
                activeColor = monetBarColor,
                trackColor = monetTrackColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
            )
        }

        // Quota warning banner
        StorageQuotaWarningBanner(snapshot = snapshot, cornerRadius = 20.dp)

        // M3E full-pill tonal CTA banner (matching Android 17 Settings "释放空间" capsule)
        if (!snapshot.quotaStatus.haveMaxQuotaTier) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .clickable(enabled = !isLoadingUpgrade, onClick = onClickUpgrade)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh
                                else MaterialTheme.colorScheme.surfaceContainerLowest
                            )
                    ) {
                        if (isLoadingUpgrade) {
                            AppCircularProgressIndicator(size = 18.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Cloud,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(R.string.storage_upgrade_plan_button),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = stringResource(R.string.storage_upgrade_card_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.80f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f)
                    )
                }
            }
        }

        // Personal breakdown as Android 17 M3E segmented white cards (24dp outer / 4dp inner, 2dp gap)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.storage_section_used_by_you),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = StorageApiFormatters.formatAppleStorageSize(snapshot.personalUsedBytes),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                visibleCategories.forEachIndexed { idx, cat ->
                    val ratio = if (snapshot.totalBytes > 0L) {
                        (cat.usageInBytes.toDouble() / snapshot.totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val subtitle = localizedMediaSubtitle(cat.mediaKey, backupDeviceCount, photoVideoCounts)
                    Surface(
                        shape = m3eSegmentedCardShape(idx, visibleCategories.size),
                        color = cardColor,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
                        ) {
                            Icon(
                                imageVector = iconForMediaKey(cat.mediaKey),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = localizedMediaTitle(cat),
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (subtitle.isNotBlank()) {
                                            Text(
                                                text = subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = StorageApiFormatters.formatAppleStorageSize(cat.usageInBytes),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                M3eExpressiveThinBar(
                                    progress = (ratio * fillAnim).coerceIn(0f, 1f),
                                    activeColor = monetBarColor,
                                    trackColor = monetTrackColor,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Family breakdown as M3E segmented white cards with member avatars + thin split bars
        val family = snapshot.familyStorage
        if (family != null && family.members.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.storage_section_used_by_family),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = StorageApiFormatters.formatAppleStorageSize(family.usageInBytes),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    family.members.forEachIndexed { idx, member ->
                        val ratio = if (snapshot.totalBytes > 0L) {
                            (member.usageInBytes.toDouble() / snapshot.totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        Surface(
                            shape = m3eSegmentedCardShape(idx, family.members.size),
                            color = cardColor,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)
                            ) {
                                FamilyAvatar(member = member, bitmap = memberAvatars[member.dsid], size = 34.dp)
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = member.displayName(),
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = StorageApiFormatters.formatAppleStorageSize(member.usageInBytes),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    M3eExpressiveThinBar(
                                        progress = (ratio * fillAnim).coerceIn(0f, 1f),
                                        activeColor = monetBarColor,
                                        trackColor = monetTrackColor,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Continue on Device M3E white surface card
        ContinueOnDeviceCard(
            eligibleDevices = eligibleDevices,
            eligibleDevicesLoaded = eligibleDevicesLoaded,
            isSending = isSendingNotification,
            onContinueOnDevice = onContinueOnDevice,
            cornerRadius = 24.dp,
            containerColorOverride = cardColor
        )
    }
}

private fun m3eSegmentedCardShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 24.dp
    val inner = 4.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

/**
 * Android 16/17 M3E thick expressive hero progress bar: rounded outer ends (`12dp`), crisp inner
 * split corners (`4dp`), `4dp` gap between filled and track segments, and trailing stop dot.
 */
@Composable
private fun M3eExpressiveHeroProgressBar(
    progress: Float,
    activeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val p = progress.coerceIn(0f, 1f)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (p > 0.005f && p < 0.992f) 4.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (p > 0.005f) {
            val activeShape = if (p >= 0.992f) {
                RoundedCornerShape(12.dp)
            } else {
                RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 4.dp, bottomEnd = 4.dp)
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(p.coerceAtLeast(0.025f))
                    .clip(activeShape)
                    .background(activeColor)
            )
        }
        if (p < 0.992f) {
            val trackShape = if (p <= 0.005f) {
                RoundedCornerShape(12.dp)
            } else {
                RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp)
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight((1f - p).coerceAtLeast(0.025f))
                    .clip(trackShape)
                    .background(trackColor),
                contentAlignment = Alignment.CenterEnd
            ) {
                // Signature M3E LinearProgressIndicator trailing stop dot
                Box(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(activeColor)
                )
            }
        }
    }
}

/**
 * Android 16/17 M3E thin `4dp` per-item progress bar with subtle split gap between filled & track.
 */
@Composable
private fun M3eExpressiveThinBar(
    progress: Float,
    activeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val p = progress.coerceIn(0f, 1f)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (p > 0.005f && p < 0.99f) 3.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (p > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(p.coerceAtLeast(0.015f))
                    .clip(CircleShape)
                    .background(activeColor)
            )
        }
        if (p < 0.99f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight((1f - p).coerceAtLeast(0.015f))
                    .clip(CircleShape)
                    .background(trackColor)
            )
        }
    }
}

// =================================================================================================
// 2. ONE UI STYLE — Samsung One UI Storage (Reference Image 2 + Checking Animation Video)
//    Phase 1: "正在检查…" + glowing scanning beam across 22dp pill bar + 4-dot OneUILoadingIndicator
//    Phase 2: Color-dot legend fades in
//    Phase 3: Multi-color pill bar sweeps smoothly left-to-right
//    Phase 4: "正在检查…" crossfades into "801.3 GB 可用" + "1.2 TB / 2 TB"
// =================================================================================================

@Composable
internal fun OneUiStorageCheckingPlaceholder(
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.storage_oneui_checking),
            fontSize = 34.sp,
            lineHeight = 40.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        OneUiScanningPillBar(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
        )

        Box(
            modifier = Modifier.padding(start = 6.dp, top = 4.dp)
        ) {
            OneUILoadingIndicator(size = 24.dp)
        }
    }
}

@Composable
private fun OneUiScanningPillBar(
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerLow
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val cursorColor = Color(0xFF2B8CFF)
    val infiniteTransition = rememberInfiniteTransition(label = "oneUiStorageScan")
    // Symmetric EaseInOut so left and right edge deceleration/dwell times are mathematically identical
    val symmetricEasing = remember { CubicBezierEasing(0.42f, 0.0f, 0.58f, 1.0f) }
    val scanPos by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = symmetricEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "oneUiScanCursorPos"
    )

    Canvas(
        modifier = modifier
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, borderColor, CircleShape)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 8f || h <= 2f) return@Canvas
        // Sharp solid 4dp vertical blue block gliding edge-to-edge inside the pill (matches One UI Smart Manager video)
        val blockW = 4.dp.toPx()
        val inset = 2.dp.toPx()
        val travel = (w - blockW - inset * 2f).coerceAtLeast(0f)
        val blockX = inset + travel * scanPos
        drawRect(
            color = cursorColor,
            topLeft = Offset(blockX, 0f),
            size = Size(blockW, h)
        )
    }
}

@Composable
internal fun OneUiStorageContent(
    snapshot: StorageUsageSnapshot,
    isRefreshing: Boolean,
    backupDeviceCount: Int?,
    photoVideoCounts: PhotoVideoCounts?,
    memberAvatars: Map<String, ImageBitmap>,
    eligibleDevices: List<String>?,
    eligibleDevicesLoaded: Boolean,
    isLoadingUpgrade: Boolean,
    isSendingNotification: Boolean,
    onClickUpgrade: () -> Unit,
    onContinueOnDevice: () -> Unit
) {
    val legendAlpha = remember { Animatable(0f) }
    val barSweep = remember { Animatable(0f) }
    var showFinalHeadline by remember { mutableStateOf(false) }

    // 4-phase One UI choreographed reveal whenever fresh data finishes loading
    LaunchedEffect(snapshot, isRefreshing) {
        if (isRefreshing) {
            showFinalHeadline = false
            barSweep.snapTo(0f)
        } else {
            showFinalHeadline = false
            legendAlpha.snapTo(0f)
            barSweep.snapTo(0f)
            // Phase 2: Legend fades in smoothly
            launch {
                legendAlpha.animateTo(1f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
            }
            // Phase 3: Multi-color pill bar sweeps smoothly left-to-right
            delay(140)
            barSweep.animateTo(1f, tween(durationMillis = 680, easing = FastOutSlowInEasing))
            // Phase 4: "正在检查…" crossfades to "801.3 GB 可用" + "1.2 TB / 2 TB"
            showFinalHeadline = true
        }
    }

    val (freeNum, freeUnit) = remember(snapshot.availableBytes) {
        StorageApiFormatters.splitAppleStorageSize(snapshot.availableBytes)
    }
    val usedText = remember(snapshot.usedBytes) {
        StorageApiFormatters.formatAppleStorageSize(snapshot.usedBytes)
    }
    val tierBadge = remember(snapshot.totalBytes) {
        StorageApiFormatters.formatStorageTierBadge(snapshot.totalBytes)
    }
    val segments = buildStorageSegments(snapshot)
    val visibleCategories = rememberVisibleCategories(snapshot)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Hero row: crossfades from "正在检查…" -> "801.3 GB 可用" + "1.2 TB / 2 TB"
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            AnimatedContent(
                targetState = showFinalHeadline && !isRefreshing,
                transitionSpec = {
                    fadeIn(tween(260, easing = LinearEasing)) togetherWith fadeOut(tween(180))
                },
                label = "oneUiHeadlineReveal"
            ) { revealed ->
                if (!revealed) {
                    Text(
                        text = stringResource(R.string.storage_oneui_checking),
                        fontSize = 34.sp,
                        lineHeight = 42.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = freeNum,
                                fontSize = 38.sp,
                                lineHeight = 42.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "$freeUnit ${stringResource(R.string.storage_oneui_available_label)}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 5.dp)
                            )
                        }
                        Text(
                            text = "$usedText / $tierBadge",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 5.dp)
                        )
                    }
                }
            }

            // Thick 22dp pill bar: scanning beam while refreshing, sweeping multi-color fill once ready
            if (isRefreshing) {
                OneUiScanningPillBar(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                )
            } else {
                MultiColorHorizontalBar(
                    totalBytes = snapshot.totalBytes,
                    segments = segments,
                    fillProgress = barSweep.value,
                    height = 22.dp,
                    isRoundedPill = true,
                    segmentGapDp = 0.dp
                )
            }

            // While refreshing show 4-dot OneUILoadingIndicator; otherwise fade in compact dot legend
            if (isRefreshing) {
                Box(modifier = Modifier.padding(start = 6.dp, top = 4.dp)) {
                    OneUILoadingIndicator(size = 24.dp)
                }
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(legendAlpha.value)
                        .padding(top = 6.dp, start = 4.dp, end = 4.dp)
                ) {
                    for (cat in visibleCategories) {
                        val dotColor = resolveOneUiOrAppleColor(cat.mediaKey, cat.displayColorHex)
                        val subtitle = localizedMediaSubtitle(cat.mediaKey, backupDeviceCount, photoVideoCounts)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = localizedMediaTitle(cat),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = StorageApiFormatters.formatAppleStorageSize(cat.usageInBytes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        StorageQuotaWarningBanner(snapshot = snapshot, cornerRadius = 26.dp)

        // Upgrade iCloud+ Plan One UI card
        if (!snapshot.quotaStatus.haveMaxQuotaTier) {
            AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isLoadingUpgrade, onClick = onClickUpgrade)
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = stringResource(R.string.storage_upgrade_plan_button),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.storage_upgrade_card_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isLoadingUpgrade) {
                        AppCircularProgressIndicator(size = 18.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Family Usage in a One UI 26dp grouped card
        val family = snapshot.familyStorage
        if (family != null && family.members.isNotEmpty()) {
            val famColor = resolveCategoryColor("family", family.displayColorHex)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.storage_section_used_by_family),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = StorageApiFormatters.formatAppleStorageSize(family.usageInBytes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                    FamilyMembersListContent(
                        members = family.members,
                        memberAvatars = memberAvatars,
                        dotColor = famColor
                    )
                }
            }
        }

        // Continue on Device One UI card
        ContinueOnDeviceCard(
            eligibleDevices = eligibleDevices,
            eligibleDevicesLoaded = eligibleDevicesLoaded,
            isSending = isSendingNotification,
            onContinueOnDevice = onContinueOnDevice,
            cornerRadius = 26.dp
        )
    }
}

// =================================================================================================
// 3. MIUIX / HYPEROS STYLE — Xiaomi HyperOS 3D Vertical Glass Cylinder (Reference Image 4)
//    Summary line + 2-column (3D stacked translucent cylinder left + dot/bold-size legend right)
//    + soft pill upgrade button + Miuix grouped cards below
// =================================================================================================

@Composable
internal fun MiuixStorageContent(
    snapshot: StorageUsageSnapshot,
    backupDeviceCount: Int?,
    photoVideoCounts: PhotoVideoCounts?,
    memberAvatars: Map<String, ImageBitmap>,
    eligibleDevices: List<String>?,
    eligibleDevicesLoaded: Boolean,
    isLoadingUpgrade: Boolean,
    isSendingNotification: Boolean,
    onClickUpgrade: () -> Unit,
    onContinueOnDevice: () -> Unit
) {
    // Authentic Xiaomi HyperOS StorageColumnView animation (DecelerateInterpolator(1.5f) ~ 1 - (1-t)^3, 700ms)
    val dropAnim = remember { Animatable(0f) }
    val growAnim = remember { Animatable(0f) }
    val miuiDecelEasing = remember { Easing { t -> 1f - (1f - t).pow(3f) } }
    LaunchedEffect(snapshot) {
        dropAnim.snapTo(0f)
        growAnim.snapTo(0f)
        launch {
            dropAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 700, easing = miuiDecelEasing)
            )
        }
        delay(60)
        growAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 700, easing = miuiDecelEasing)
        )
    }
    val usedText = remember(snapshot.usedBytes) {
        StorageApiFormatters.formatAppleStorageSize(snapshot.usedBytes)
    }
    val freeText = remember(snapshot.availableBytes) {
        StorageApiFormatters.formatAppleStorageSize(snapshot.availableBytes)
    }
    val tierBadge = remember(snapshot.totalBytes) {
        StorageApiFormatters.formatStorageTierBadge(snapshot.totalBytes)
    }
    val visibleCategories = rememberVisibleCategories(snapshot)
    val segments = buildStorageSegments(snapshot)
    val family = snapshot.familyStorage
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Top single-line summary matching Figure 4: "已使用 1.2 TB | 剩余 801.3 GB | 共 2 TB"
        Text(
            text = stringResource(R.string.storage_miuix_summary_fmt, usedText, freeText, tierBadge),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp)
        )

        // Two-column HyperOS 3D Vertical Glass Cylinder (left) + Compact Category Legend (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(0.44f)
                    .height(336.dp)
            ) {
                HyperOs3DCylinder(
                    totalBytes = snapshot.totalBytes,
                    segments = segments,
                    dropProgress = dropAnim.value,
                    growProgress = growAnim.value,
                    isDark = isDark,
                    modifier = Modifier
                        .width(98.dp)
                        .fillMaxHeight()
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(0.56f)
            ) {
                val countFactor = growAnim.value
                for (cat in visibleCategories) {
                    val color = resolveCategoryColor(cat.mediaKey, cat.displayColorHex)
                    val subtitle = localizedMediaSubtitle(cat.mediaKey, backupDeviceCount, photoVideoCounts)
                    val shownBytes = if (countFactor > 0.995f) cat.usageInBytes else (cat.usageInBytes * countFactor).toLong()
                    MiuixLegendItem(
                        color = color,
                        label = localizedMediaTitle(cat),
                        sizeText = StorageApiFormatters.formatAppleStorageSize(shownBytes),
                        subtitle = subtitle
                    )
                }
                if (family != null && family.usageInBytes > 0L) {
                    val shownFamBytes = if (countFactor > 0.995f) family.usageInBytes else (family.usageInBytes * countFactor).toLong()
                    MiuixLegendItem(
                        color = resolveCategoryColor("family", family.displayColorHex),
                        label = stringResource(R.string.storage_section_used_by_family),
                        sizeText = StorageApiFormatters.formatAppleStorageSize(shownFamBytes),
                        subtitle = ""
                    )
                }
            }
        }

        StorageQuotaWarningBanner(snapshot = snapshot, cornerRadius = 16.dp)

        // Full-width soft button below cylinder (matching Figure 4's "立即清理")
        if (!snapshot.quotaStatus.haveMaxQuotaTier) {
            AppSecondaryButton(
                onClick = onClickUpgrade,
                enabled = !isLoadingUpgrade,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                if (isLoadingUpgrade) {
                    AppCircularProgressIndicator(size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = stringResource(R.string.storage_upgrade_plan_button),
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Family members breakdown card
        if (family != null && family.members.isNotEmpty()) {
            val famColor = resolveCategoryColor("family", family.displayColorHex)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.storage_section_used_by_family),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = StorageApiFormatters.formatAppleStorageSize(family.usageInBytes),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                    FamilyMembersListContent(
                        members = family.members,
                        memberAvatars = memberAvatars,
                        dotColor = famColor
                    )
                }
            }
        }

        // Continue on Device card
        ContinueOnDeviceCard(
            eligibleDevices = eligibleDevices,
            eligibleDevicesLoaded = eligibleDevicesLoaded,
            isSending = isSendingNotification,
            onContinueOnDevice = onContinueOnDevice,
            cornerRadius = 16.dp
        )
    }
}

@Composable
private fun MiuixLegendItem(
    color: Color,
    label: String,
    sizeText: String,
    subtitle: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = sizeText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Custom Canvas 3D vertical translucent glass cylinder inspired by Xiaomi HyperOS Storage:
 * renders an empty frosted glass shell with curved elliptical caps and fills colored 3D layers
 * from the bottom up with specular cylindrical shading and top elliptical cross-sections.
 */
@Composable
private fun HyperOs3DCylinder(
    totalBytes: Long,
    segments: List<StorageBarSegment>,
    dropProgress: Float,
    growProgress: Float,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 4f || h <= 20f) return@Canvas

        // Steeper top-down camera angle matching Xiaomi Pad 5 HyperOS Settings (`StorageColumnView` 334x1396, ~0.255 cap ratio)
        val capHeight = (w * 0.255f).coerceIn(18f, 34f)
        val shadowLift = 4.dp.toPx()
        val bodyTop = capHeight * 0.5f
        val bodyBottom = h - capHeight * 0.5f - shadowLift
        val usableHeight = (bodyBottom - bodyTop).coerceAtLeast(1f)

        // 0. Soft elliptical ambient ground shadow underneath the cylinder base
        drawOval(
            brush = Brush.radialGradient(
                0.0f to Color.Black.copy(alpha = if (isDark) 0.24f else 0.08f),
                0.75f to Color.Black.copy(alpha = if (isDark) 0.12f else 0.03f),
                1.0f to Color.Transparent,
                center = Offset(w * 0.5f, bodyBottom + shadowLift * 0.65f),
                radius = w * 0.56f
            ),
            topLeft = Offset(-w * 0.05f, bodyBottom - capHeight * 0.35f + shadowLift),
            size = Size(w * 1.10f, capHeight * 1.05f)
        )

        // 1. Empty frosted porcelain glass shell (bright clean core, subtle satin edges)
        val shellLeft = if (isDark) Color(0xFF2A2E38) else Color(0xFFEFF2F7)
        val shellMid = if (isDark) Color(0xFF3D4352) else Color(0xFFFFFFFF)
        val shellRight = if (isDark) Color(0xFF242832) else Color(0xFFE8ECF2)
        val shellBrush = Brush.horizontalGradient(
            0.0f to shellLeft,
            0.28f to shellMid,
            0.55f to shellMid,
            1.0f to shellRight
        )
        drawOval(
            brush = shellBrush,
            topLeft = Offset(0f, bodyBottom - capHeight * 0.5f),
            size = Size(w, capHeight)
        )
        drawRect(
            brush = shellBrush,
            topLeft = Offset(0f, bodyTop),
            size = Size(w, usableHeight)
        )

        // 2. Staggered 3D colored discs with Xiaomi DecelerateInterpolator(1.5f) expansion
        if (totalBytes > 0L && segments.isNotEmpty()) {
            val ordered = segments.filter { it.bytes > 0L }.sortedByDescending { it.bytes }
            val totalD = totalBytes.toDouble()
            val discBaseH = 6.dp.toPx()
            val minSliceH = 4.5.dp.toPx()
            val layerCount = ordered.size.coerceAtLeast(1)

            val sliceHeights = ordered.mapIndexed { idx, seg ->
                val frac = (seg.bytes.toDouble() / totalD).toFloat().coerceIn(0f, 1f)
                val targetH = (frac * usableHeight).coerceAtLeast(minSliceH)
                // Gentle bottom-to-top stagger (~45ms equivalent across the animation window)
                val delayFrac = (idx * 0.06f).coerceAtMost(0.32f)
                val localGrow = ((growProgress - delayFrac) / (1f - delayFrac)).coerceIn(0f, 1f)
                val easedGrow = 1f - (1f - localGrow).pow(3f)
                androidx.compose.ui.util.lerp(discBaseH, targetH, easedGrow)
            }
            val rawSum = sliceHeights.sum()
            val scale = if (rawSum > usableHeight && rawSum > 0f) usableHeight / rawSum else 1f
            val baseSeparation = (1f - dropProgress) * (18.dp.toPx() / layerCount.coerceAtMost(3).coerceAtLeast(1))

            var currentBottom = bodyBottom
            ordered.forEachIndexed { idx, seg ->
                val segH = sliceHeights[idx] * scale
                if (segH > 0.5f) {
                    val delayFrac = (idx * 0.05f).coerceAtMost(0.28f)
                    val localDrop = ((dropProgress - delayFrac) / (1f - delayFrac)).coerceIn(0f, 1f)
                    val separationGap = if (idx == 0) 0f else (1f - localDrop) * 14.dp.toPx() + baseSeparation * 0.15f
                    val sliceBottom = (currentBottom - separationGap).coerceAtLeast(bodyTop + segH)
                    val segTop = (sliceBottom - segH).coerceAtLeast(bodyTop)

                    // Soft satin HyperOS shading (avoid harsh dark outlines)
                    val sideLeft = lerpColor(seg.color, Color.Black, 0.06f)
                    val sideSpec = lerpColor(seg.color, Color.White, 0.18f)
                    val sideRight = lerpColor(seg.color, Color.Black, 0.10f)
                    val segBrush = Brush.horizontalGradient(
                        0.0f to sideLeft,
                        0.26f to sideSpec,
                        0.68f to seg.color,
                        1.0f to sideRight
                    )
                    drawOval(
                        brush = segBrush,
                        topLeft = Offset(0f, sliceBottom - capHeight * 0.5f),
                        size = Size(w, capHeight)
                    )
                    drawRect(
                        brush = segBrush,
                        topLeft = Offset(0f, segTop),
                        size = Size(w, (sliceBottom - segTop).coerceAtLeast(0f))
                    )
                    // Brighter, cleaner top elliptical cross-section showing steeper viewing angle
                    val capTopColor = lerpColor(seg.color, Color.White, 0.16f)
                    val capBottomColor = lerpColor(seg.color, Color.White, 0.04f)
                    drawOval(
                        brush = Brush.verticalGradient(
                            0.0f to capTopColor,
                            1.0f to capBottomColor,
                            startY = segTop - capHeight * 0.5f,
                            endY = segTop + capHeight * 0.5f
                        ),
                        topLeft = Offset(0f, segTop - capHeight * 0.5f),
                        size = Size(w, capHeight)
                    )
                    currentBottom = segTop
                }
            }
        }

        // 3. Crisp frosted porcelain top ellipse cap (borderless, clean highlight)
        val topCapStart = if (isDark) Color.White.copy(alpha = 0.09f) else Color(0xFFFBFDFE)
        val topCapMid = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFFFFFFFF)
        val topCapEnd = if (isDark) Color.White.copy(alpha = 0.05f) else Color(0xFFEEF1F6)
        drawOval(
            brush = Brush.verticalGradient(
                0.0f to topCapStart,
                0.45f to topCapMid,
                1.0f to topCapEnd,
                startY = 0f,
                endY = capHeight
            ),
            topLeft = Offset(0f, 0f),
            size = Size(w, capHeight)
        )
    }
}

// =================================================================================================
// 4. MATERIAL 1 STYLE — Classic Android 5–7 Holo/Material Storage (Reference Images 3 & 5)
//    Teal/accent big number + STRICT 0dp SHARP rectangular multi-color bar + 14dp square swatches
//    + flat hairline-divided classic rows
// =================================================================================================

@Composable
internal fun Material1StorageContent(
    snapshot: StorageUsageSnapshot,
    backupDeviceCount: Int?,
    photoVideoCounts: PhotoVideoCounts?,
    memberAvatars: Map<String, ImageBitmap>,
    eligibleDevices: List<String>?,
    eligibleDevicesLoaded: Boolean,
    isLoadingUpgrade: Boolean,
    isSendingNotification: Boolean,
    onClickUpgrade: () -> Unit,
    onContinueOnDevice: () -> Unit
) {
    val fillAnim = rememberAnimatedFillProgress(snapshot)
    val m1 = LocalMaterial1Colors.current
    val accent = MaterialTheme.colorScheme.secondary
    val (usedNum, usedUnit) = remember(snapshot.usedBytes) {
        StorageApiFormatters.splitAppleStorageSize(snapshot.usedBytes)
    }
    val tierBadge = remember(snapshot.totalBytes) {
        StorageApiFormatters.formatStorageTierBadge(snapshot.totalBytes)
    }
    val freeText = remember(snapshot.availableBytes) {
        StorageApiFormatters.formatAppleStorageSize(snapshot.availableBytes)
    }
    val visibleCategories = rememberVisibleCategories(snapshot)
    val segments = buildStorageSegments(snapshot)
    val dividerColor = if (m1.isDark) Material1Tokens.DarkDivider else Material1Tokens.LightDivider
    val trackColor = if (m1.isDark) Color(0xFF616161) else Color(0xFFBDBDBD)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Classic Android 5-7 teal section label + big teal hero number (Figure 3)
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            Text(
                text = stringResource(R.string.storage_screen_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = accent
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = usedNum,
                    fontSize = 42.sp,
                    lineHeight = 46.sp,
                    fontWeight = FontWeight.Normal,
                    color = accent
                )
                Text(
                    text = usedUnit,
                    style = MaterialTheme.typography.headlineSmall,
                    color = accent,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Text(
                text = "${stringResource(R.string.storage_m3_total_fmt, tierBadge)} · ${
                    stringResource(R.string.storage_free_used_summary, freeText, StorageApiFormatters.formatAppleStorageSize(snapshot.usedBytes))
                }",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // STRICT 0dp sharp rectangular multi-color bar (Figure 5 in authentic Material 1 sharp corners)
        MultiColorHorizontalBar(
            totalBytes = snapshot.totalBytes,
            segments = segments,
            fillProgress = fillAnim,
            height = 22.dp,
            isRoundedPill = false,
            segmentGapDp = 0.dp,
            trackColorOverride = trackColor
        )

        // Sharp 14dp square-swatch legend list (Figure 5)
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            for (cat in visibleCategories) {
                val color = resolveCategoryColor(cat.mediaKey, cat.displayColorHex)
                val subtitle = localizedMediaSubtitle(cat.mediaKey, backupDeviceCount, photoVideoCounts)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(color, RectangleShape)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = localizedMediaTitle(cat),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = StorageApiFormatters.formatAppleStorageSize(cat.usageInBytes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val family = snapshot.familyStorage
            if (family != null && family.usageInBytes > 0L) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(resolveCategoryColor("family", family.displayColorHex), RectangleShape)
                    )
                    Text(
                        text = stringResource(R.string.storage_section_used_by_family),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = StorageApiFormatters.formatAppleStorageSize(family.usageInBytes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            // Available swatch row (matching Figure 5's bottom "可用" legend row)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(trackColor, RectangleShape)
                )
                Text(
                    text = stringResource(R.string.storage_cat_available),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = freeText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        StorageQuotaWarningBanner(snapshot = snapshot, cornerRadius = 2.dp)

        // Family members flat hairline-separated list (Figure 3/5 flat list aesthetic)
        val family = snapshot.familyStorage
        if (family != null && family.members.isNotEmpty()) {
            HorizontalDivider(color = dividerColor)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.storage_section_used_by_family),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = accent,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                for (member in family.members) {
                    val ratio = if (snapshot.totalBytes > 0L) {
                        (member.usageInBytes.toDouble() / snapshot.totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        FamilyAvatar(member = member, bitmap = memberAvatars[member.dsid], size = 34.dp)
                        Column(
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = member.displayName(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = StorageApiFormatters.formatAppleStorageSize(member.usageInBytes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            // Sharp 0dp 3dp bar (matching Figure 3's thin flat bar)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .background(trackColor.copy(alpha = 0.5f), RectangleShape)
                            ) {
                                val w = (ratio * fillAnim).coerceIn(0f, 1f)
                                if (w > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(w.coerceAtLeast(0.015f))
                                            .background(accent, RectangleShape)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = dividerColor)

        // Classic 2dp paper cards for Upgrade & Continue on Device
        if (!snapshot.quotaStatus.haveMaxQuotaTier) {
            AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isLoadingUpgrade, onClick = onClickUpgrade)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = stringResource(R.string.storage_upgrade_plan_button),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = accent
                    )
                    if (isLoadingUpgrade) {
                        AppCircularProgressIndicator(size = 18.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = accent
                        )
                    }
                }
            }
        }

        ContinueOnDeviceCard(
            eligibleDevices = eligibleDevices,
            eligibleDevicesLoaded = eligibleDevicesLoaded,
            isSending = isSendingNotification,
            onContinueOnDevice = onContinueOnDevice,
            cornerRadius = 2.dp
        )
    }
}

// =================================================================================================
// Shared Helpers across all 4 styles
// =================================================================================================

@Composable
private fun rememberAnimatedFillProgress(key: Any?): Float {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(key) {
        anim.snapTo(0f)
        anim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
        )
    }
    return anim.value
}

@Composable
private fun rememberVisibleCategories(snapshot: StorageUsageSnapshot): List<StorageMediaCategory> =
    remember(snapshot.mediaCategories) {
        val nonZero = snapshot.mediaCategories.filter { it.usageInBytes > 0L }
        nonZero.ifEmpty { snapshot.mediaCategories }
    }

@Composable
private fun buildStorageSegments(snapshot: StorageUsageSnapshot): List<StorageBarSegment> {
    val familyLabel = stringResource(R.string.storage_section_used_by_family)
    val categories = rememberVisibleCategories(snapshot)
    val out = mutableListOf<StorageBarSegment>()
    for (cat in categories) {
        if (cat.usageInBytes > 0L) {
            out += StorageBarSegment(
                key = cat.mediaKey,
                label = localizedMediaTitle(cat),
                color = resolveCategoryColor(cat.mediaKey, cat.displayColorHex),
                bytes = cat.usageInBytes
            )
        }
    }
    val fam = snapshot.familyStorage
    if (fam != null && fam.usageInBytes > 0L) {
        out += StorageBarSegment(
            key = "family",
            label = familyLabel,
            color = resolveCategoryColor("family", fam.displayColorHex),
            bytes = fam.usageInBytes
        )
    }
    return out
}

@Composable
private fun MultiColorHorizontalBar(
    totalBytes: Long,
    segments: List<StorageBarSegment>,
    fillProgress: Float,
    height: Dp,
    isRoundedPill: Boolean,
    segmentGapDp: Dp,
    trackColorOverride: Color? = null
) {
    val trackColor = trackColorOverride ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
    val shape = if (isRoundedPill) CircleShape else RectangleShape
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(trackColor)
    ) {
        if (totalBytes > 0L && segments.isNotEmpty()) {
            val totalD = totalBytes.toDouble()
            val fractions = segments.map { seg ->
                ((seg.bytes.toDouble() / totalD).toFloat() * fillProgress).coerceIn(0f, 1f)
            }
            val usedSum = fractions.sum().coerceAtMost(1f)
            val remaining = (1f - usedSum).coerceAtLeast(0f)
            Row(modifier = Modifier.fillMaxSize()) {
                segments.forEachIndexed { idx, seg ->
                    val raw = fractions[idx]
                    if (raw > 0f) {
                        val visual = raw.coerceAtLeast(if (fillProgress > 0.05f) 0.008f else 0f)
                        if (visual > 0f) {
                            Box(
                                modifier = Modifier
                                    .weight(visual)
                                    .fillMaxHeight()
                                    .background(seg.color)
                            )
                            if (segmentGapDp > 0.dp && idx < segments.lastIndex) {
                                Spacer(
                                    modifier = Modifier
                                        .width(segmentGapDp)
                                        .fillMaxHeight()
                                        .background(trackColor)
                                )
                            }
                        }
                    }
                }
                if (remaining > 0.001f) {
                    Spacer(
                        modifier = Modifier
                            .weight(remaining)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageQuotaWarningBanner(
    snapshot: StorageUsageSnapshot,
    cornerRadius: Dp
) {
    if (!snapshot.quotaStatus.overQuota && !snapshot.quotaStatus.almostFull) return
    val warnColor = if (snapshot.quotaStatus.overQuota) {
        MaterialTheme.colorScheme.error
    } else {
        Color(0xFFE68A00)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerRadius))
            .background(warnColor.copy(alpha = 0.13f))
            .padding(horizontal = 14.dp, vertical = 11.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.WarningAmber,
            contentDescription = null,
            tint = warnColor,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(
                if (snapshot.quotaStatus.overQuota) R.string.storage_warning_full else R.string.storage_warning_almost_full
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun FamilyMembersListContent(
    members: List<FamilyMemberUsage>,
    memberAvatars: Map<String, ImageBitmap>,
    dotColor: Color
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        members.forEachIndexed { index, member ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 64.dp, end = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                FamilyAvatar(member = member, bitmap = memberAvatars[member.dsid], size = 36.dp)
                Text(
                    text = member.displayName(),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = StorageApiFormatters.formatAppleStorageSize(member.usageInBytes),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun FamilyAvatar(
    member: FamilyMemberUsage,
    bitmap: ImageBitmap?,
    size: Dp
) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = member.displayName(),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), CircleShape)
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Text(
                text = member.initials(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ContinueOnDeviceCard(
    eligibleDevices: List<String>?,
    eligibleDevicesLoaded: Boolean,
    isSending: Boolean,
    onContinueOnDevice: () -> Unit,
    cornerRadius: Dp,
    containerColorOverride: Color? = null
) {
    val showButton = !eligibleDevicesLoaded || eligibleDevices == null || eligibleDevices.isNotEmpty()
    AppGroupedCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = containerColorOverride
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.storage_cod_card_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (showButton) {
                Text(
                    text = stringResource(R.string.storage_cod_card_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(cornerRadius.coerceAtMost(12.dp)))
                        .clickable(enabled = !isSending, onClick = onContinueOnDevice)
                        .padding(vertical = 6.dp, horizontal = 2.dp)
                ) {
                    if (isSending) {
                        AppCircularProgressIndicator(size = 18.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Devices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = stringResource(
                            if (isSending) R.string.storage_cod_sending else R.string.storage_cod_button
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.storage_cod_no_device_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun localizedMediaTitle(category: StorageMediaCategory): String = when (category.mediaKey) {
    "backup" -> stringResource(R.string.storage_cat_backup)
    "photos" -> stringResource(R.string.storage_cat_photos)
    "docs", "iclouddrive" -> stringResource(R.string.storage_cat_docs)
    "messages" -> stringResource(R.string.storage_cat_messages)
    "mail" -> stringResource(R.string.storage_cat_mail)
    else -> category.displayLabel.ifBlank { category.mediaKey }
}

@Composable
internal fun localizedMediaSubtitle(
    mediaKey: String,
    backupDeviceCount: Int?,
    photoVideoCounts: PhotoVideoCounts?
): String = when (mediaKey) {
    "backup" -> {
        if (backupDeviceCount != null && backupDeviceCount > 0) {
            stringResource(R.string.storage_cat_backup_devices, backupDeviceCount)
        } else {
            ""
        }
    }
    "photos" -> {
        val counts = photoVideoCounts
        if (counts != null && (counts.photoCount > 0 || counts.videoCount > 0)) {
            val nf = NumberFormat.getIntegerInstance(Locale.getDefault())
            when {
                counts.photoCount > 0 && counts.videoCount > 0 -> stringResource(
                    R.string.storage_cat_photos_and_videos,
                    nf.format(counts.photoCount),
                    nf.format(counts.videoCount)
                )
                counts.photoCount > 0 -> stringResource(
                    R.string.storage_cat_photos_only,
                    nf.format(counts.photoCount)
                )
                else -> stringResource(
                    R.string.storage_cat_videos_only,
                    nf.format(counts.videoCount)
                )
            }
        } else {
            ""
        }
    }
    "docs", "iclouddrive" -> stringResource(R.string.storage_cat_docs_sub)
    "messages" -> stringResource(R.string.storage_cat_messages_sub)
    "mail" -> stringResource(R.string.storage_cat_mail_sub)
    else -> ""
}

internal fun iconForMediaKey(mediaKey: String): ImageVector = when (mediaKey) {
    "backup" -> Icons.Outlined.Backup
    "photos" -> Icons.Outlined.PhotoLibrary
    "docs", "iclouddrive" -> Icons.Outlined.Folder
    "messages" -> Icons.Outlined.ChatBubbleOutline
    "mail" -> Icons.Outlined.MailOutline
    else -> Icons.Outlined.Cloud
}

internal fun resolveCategoryColor(mediaKey: String, rawHex: String?): Color {
    val parsed = StorageApiFormatters.parseHexColorOrNull(rawHex)
    if (parsed != null) return Color(parsed)
    return when (mediaKey) {
        "backup" -> Color(0xFF6E6CE8)
        "photos" -> Color(0xFFF5B700)
        "docs", "iclouddrive" -> Color(0xFFFF8A00)
        "messages" -> Color(0xFF34C759)
        "mail" -> Color(0xFF0A84FF)
        "family" -> Color(0xFF2AC7B8)
        else -> Color(0xFF8E8E93)
    }
}

private fun resolveOneUiOrAppleColor(mediaKey: String, rawHex: String?): Color =
    resolveCategoryColor(mediaKey, rawHex)
