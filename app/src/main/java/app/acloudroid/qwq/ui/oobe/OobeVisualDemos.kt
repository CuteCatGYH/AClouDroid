package app.acloudroid.qwq.ui.oobe

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.R

/**
 * Color-block animated mini mockup for System File Picker (SAF / DocumentsProvider):
 * left sidebar highlights the iCloud root while right pane previews Drive & Photo blocks.
 */
@Composable
fun SafPickerDemoGraphic(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val infinite = rememberInfiniteTransition(label = "safDemo")
    val pulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "safPulse"
    )
    val tileGlow by infinite.animateFloat(
        initialValue = 0.65f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2_200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "safGlow"
    )

    val frameShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
    Row(
        modifier = Modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .height(108.dp)
            .clip(frameShape)
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), frameShape)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Simulated system file picker left sidebar with highlighted iCloud root
        Column(
            modifier = Modifier
                .width(92.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(11.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(0.75f)
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(scheme.outlineVariant.copy(alpha = 0.65f))
            )
            // Highlighted iCloud provider entry
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.primaryContainer)
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cloud,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "iCloud",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimaryContainer
                )
            }
            Box(
                Modifier
                    .fillMaxWidth(0.6f)
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(scheme.outlineVariant.copy(alpha = 0.45f))
            )
        }

        // Simulated right file grid showing iCloud Photo + Drive folders
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                DemoFileBlock(
                    icon = Icons.Rounded.Photo,
                    bg = scheme.primaryContainer.copy(alpha = 0.72f * tileGlow),
                    tint = scheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                DemoFileBlock(
                    icon = Icons.Rounded.Folder,
                    bg = scheme.tertiaryContainer.copy(alpha = 0.78f),
                    tint = scheme.onTertiaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                DemoFileBlock(
                    icon = Icons.Rounded.Description,
                    bg = scheme.secondaryContainer.copy(alpha = 0.65f),
                    tint = scheme.onSecondaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(scheme.surfaceContainerHighest.copy(alpha = 0.8f))
                )
            }
        }
    }
    }
}

@Composable
private fun DemoFileBlock(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    bg: androidx.compose.ui.graphics.Color,
    tint: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * Color-block animated mini mockup for System Share Sheet upload:
 * a shared card sends upward into a highlighted AClouDroid cloud target inside the bottom share sheet.
 */
@Composable
fun ShareSheetDemoGraphic(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val infinite = rememberInfiniteTransition(label = "shareDemo")
    val arrowLift by infinite.animateFloat(
        initialValue = 2f,
        targetValue = -3f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shareLift"
    )
    val targetScale by infinite.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shareTargetScale"
    )

    val frameShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
    Column(
        modifier = Modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .height(108.dp)
            .clip(frameShape)
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), frameShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top shared media bar + animated upload arrow
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(scheme.primaryContainer, scheme.tertiaryContainer)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .width(74.dp)
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(scheme.onSurface.copy(alpha = 0.22f))
                    )
                    Box(
                        Modifier
                            .width(48.dp)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(scheme.outlineVariant.copy(alpha = 0.65f))
                    )
                }
            }

            Box(
                modifier = Modifier
                    .graphicsLayer { translationY = arrowLift * density }
                    .clip(CircleShape)
                    .background(scheme.primaryContainer)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        // Bottom system share targets row (AClouDroid highlighted)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(scheme.outlineVariant.copy(alpha = 0.55f))
            )
            // Highlighted AClouDroid share icon
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .graphicsLayer {
                        scaleX = targetScale
                        scaleY = targetScale
                    }
                    .clip(CircleShape)
                    .background(scheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cloud,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(scheme.secondaryContainer.copy(alpha = 0.7f))
            )
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(scheme.outlineVariant.copy(alpha = 0.45f))
            )
        }
    }
    }
}

/**
 * Color-block animated mini mockup for Android 13+ System Photo Picker (CloudMediaProvider):
 * shows an iCloud cloud badge header above a photo grid with an animated selected check badge.
 */
@Composable
fun PhotoPickerDemoGraphic(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val infinite = rememberInfiniteTransition(label = "pickerDemo")
    val checkScale by infinite.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pickerCheckScale"
    )

    val frameShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
    Column(
        modifier = Modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .height(108.dp)
            .clip(frameShape)
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), frameShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Picker top pill strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(scheme.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cloud,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "iCloud",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onPrimaryContainer
                        )
                    }
                }
                Box(
                    Modifier
                        .width(42.dp)
                        .height(20.dp)
                        .clip(CircleShape)
                        .background(scheme.surfaceContainerHigh)
                )
            }
            Box(
                Modifier
                    .width(34.dp)
                    .height(18.dp)
                    .clip(CircleShape)
                    .background(scheme.primary.copy(alpha = 0.85f))
            )
        }

        // 4 color-block photo tiles with an animated selected check badge
        val tileColors = listOf(
            scheme.primaryContainer,
            scheme.tertiaryContainer,
            scheme.secondaryContainer,
            scheme.surfaceContainerHighest
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tileColors.forEachIndexed { idx, tint ->
                val selected = idx == 0 || idx == 2
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tint.copy(alpha = if (selected) 0.95f else 0.72f))
                        .then(
                            if (selected) {
                                Modifier.border(
                                    1.5.dp,
                                    scheme.primary,
                                    RoundedCornerShape(10.dp)
                                )
                            } else {
                                Modifier
                            }
                        )
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(16.dp)
                                .graphicsLayer {
                                    if (idx == 0) {
                                        scaleX = checkScale
                                        scaleY = checkScale
                                    }
                                }
                                .clip(CircleShape)
                                .background(scheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = scheme.onPrimary,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * Color-block animated mini mockup for Home Screen Reminders Widget:
 * shows a stylized reminders widget card alongside mini launcher icon blocks.
 */
@Composable
fun HomeWidgetDemoGraphic(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val infinite = rememberInfiniteTransition(label = "widgetDemo")
    val checkPulse by infinite.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "widgetCheckPulse"
    )

    val frameShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .height(104.dp)
                .clip(frameShape)
                .background(scheme.surfaceContainerLow)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), frameShape)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Reminders Home Screen widget card
            Column(
                modifier = Modifier
                    .weight(1.45f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.surfaceContainerHigh)
                    .border(1.dp, scheme.primary.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = stringResource(R.string.nav_reminders),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(scheme.primaryContainer)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "2",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onPrimaryContainer
                        )
                    }
                }

                // Task row 1 (animated check)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .graphicsLayer {
                                scaleX = checkPulse
                                scaleY = checkPulse
                            }
                            .clip(CircleShape)
                            .background(scheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(9.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.80f)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(scheme.onSurface.copy(alpha = 0.28f))
                    )
                }

                // Task row 2 (pending)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .border(1.5.dp, scheme.outline, CircleShape)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(scheme.outlineVariant.copy(alpha = 0.7f))
                    )
                }
            }

            // Right: 2x2 launcher app icon placeholders
            Column(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val iconTints = listOf(
                    scheme.secondaryContainer to scheme.tertiaryContainer,
                    scheme.surfaceContainerHighest to scheme.primaryContainer.copy(alpha = 0.65f)
                )
                iconTints.forEach { (leftTint, rightTint) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(9.dp))
                                .background(leftTint)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(9.dp))
                                .background(rightTint)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Color-block visual guide showing where Settings lives:
 * top-right Avatar on the Photos screen -> Account sheet -> Settings button.
 */
@Composable
fun SettingsEntryDemoGraphic(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val infinite = rememberInfiniteTransition(label = "settingsEntryDemo")
    val highlightScale by infinite.animateFloat(
        initialValue = 0.93f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "avatarHighlight"
    )

    val frameShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
    Row(
        modifier = Modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .height(94.dp)
            .clip(frameShape)
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), frameShape)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Left: mini Photos header highlighting top-right avatar
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.nav_photos),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            scaleX = highlightScale
                            scaleY = highlightScale
                        }
                        .clip(CircleShape)
                        .background(scheme.primary)
                        .border(2.dp, scheme.primaryContainer, CircleShape)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(scheme.outlineVariant.copy(alpha = 0.45f))
                    )
                }
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
            contentDescription = null,
            tint = scheme.primary,
            modifier = Modifier.size(16.dp)
        )

        // Right: mini Account sheet highlighting Settings pill
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(scheme.primaryContainer)
                )
                Box(
                    Modifier
                        .width(46.dp)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(scheme.onSurface.copy(alpha = 0.22f))
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = highlightScale
                        scaleY = highlightScale
                    }
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.primaryContainer)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimaryContainer
                )
            }
        }
    }
    }
}

/**
 * Color-block animated mini mockup for Android System Calendar bidirectional sync:
 * shows a unified `iCloud` account pill header above colorful schedule bars with a live sync badge.
 */
@Composable
fun CalendarSyncDemoGraphic(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val infinite = rememberInfiniteTransition(label = "calSyncDemo")
    val syncPulse by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "calSyncPulse"
    )

    val frameShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .height(112.dp)
                .clip(frameShape)
                .background(scheme.surfaceContainerLow)
                .border(
                    width = if (enabled) 1.5.dp else 1.dp,
                    color = if (enabled) scheme.primary.copy(alpha = 0.7f) else scheme.outlineVariant.copy(alpha = 0.45f),
                    shape = frameShape
                )
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(scheme.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "iCloud",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onPrimaryContainer
                    )
                }

                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            if (enabled) {
                                scaleX = syncPulse
                                scaleY = syncPulse
                            }
                        }
                        .clip(CircleShape)
                        .background(if (enabled) scheme.primary else scheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (enabled) Icons.Rounded.Sync else Icons.Rounded.Cloud,
                        contentDescription = null,
                        tint = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            // Two colorful schedule event strips
            val events = listOf(
                Triple(scheme.primary, scheme.primaryContainer, 0.85f),
                Triple(scheme.tertiary, scheme.tertiaryContainer, 0.68f)
            )
            events.forEach { (accent, fill, widthFrac) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(fill.copy(alpha = if (enabled) 0.92f else 0.55f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(widthFrac)
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.55f))
                    )
                }
            }
        }
    }
}

/**
 * Color-block animated mini mockup for Android System Contacts bidirectional sync:
 * shows a unified `iCloud` contacts header with colorful avatar cards and live sync badge.
 */
@Composable
fun ContactsSyncDemoGraphic(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val infinite = rememberInfiniteTransition(label = "contactsSyncDemo")
    val syncPulse by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1_600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "contactsSyncPulse"
    )

    val frameShape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .height(112.dp)
                .clip(frameShape)
                .background(scheme.surfaceContainerLow)
                .border(
                    width = if (enabled) 1.5.dp else 1.dp,
                    color = if (enabled) scheme.primary.copy(alpha = 0.7f) else scheme.outlineVariant.copy(alpha = 0.45f),
                    shape = frameShape
                )
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(scheme.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "iCloud",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onPrimaryContainer
                    )
                }

                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            if (enabled) {
                                scaleX = syncPulse
                                scaleY = syncPulse
                            }
                        }
                        .clip(CircleShape)
                        .background(if (enabled) scheme.primary else scheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (enabled) Icons.Rounded.Sync else Icons.Rounded.Cloud,
                        contentDescription = null,
                        tint = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            // Two stylized contact cards with colorful avatar circles
            val contacts = listOf(
                Triple(scheme.primaryContainer, scheme.primary, 0.72f),
                Triple(scheme.secondaryContainer, scheme.secondary, 0.56f)
            )
            contacts.forEach { (avatarBg, accent, lineFrac) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(scheme.surfaceContainerHigh.copy(alpha = if (enabled) 0.95f else 0.65f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(avatarBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(lineFrac)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(scheme.onSurface.copy(alpha = if (enabled) 0.30f else 0.18f))
                        )
                        Box(
                            Modifier
                                .fillMaxWidth(lineFrac * 0.65f)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(scheme.outlineVariant.copy(alpha = 0.65f))
                        )
                    }
                }
            }
        }
    }
}
