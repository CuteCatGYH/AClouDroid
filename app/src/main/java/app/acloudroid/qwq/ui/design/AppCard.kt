package app.acloudroid.qwq.ui.design

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card as MaterialCard
import androidx.compose.material3.CardDefaults as MaterialCardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.OneUITokens
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle as MiuixSmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AppSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            // HyperOS Settings uses clean compact SmallTitle section headers without verbose
            // secondary descriptions underneath.
            MiuixSmallTitle(
                text = title,
                modifier = modifier.padding(top = 12.dp, bottom = 4.dp),
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        UiStyle.ONE_UI -> {
            val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
            val subheaderColor = if (isDark) OneUITokens.DarkSubheader else OneUITokens.LightSubheader
            Column(modifier = modifier) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = subheaderColor,
                    modifier = Modifier.padding(
                        start = 18.dp,
                        end = 18.dp,
                        top = 16.dp,
                        bottom = if (description.isNullOrBlank()) 8.dp else 4.dp
                    )
                )
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp)
                    )
                }
            }
        }

        UiStyle.MATERIAL1 -> {
            Column(modifier = modifier) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp)
                )
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                    )
                }
            }
        }

        UiStyle.MATERIAL -> {
            Column(modifier = modifier) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 4.dp)
                )
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AppGroupedCard(
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    insideMargin: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val colors = if (containerColor != null) {
                MiuixCardDefaults.defaultColors(color = containerColor)
            } else {
                MiuixCardDefaults.defaultColors()
            }
            if (onClick != null) {
                MiuixCard(
                    modifier = modifier.fillMaxWidth(),
                    colors = colors,
                    insideMargin = insideMargin,
                    onClick = onClick,
                    content = content
                )
            } else {
                MiuixCard(
                    modifier = modifier.fillMaxWidth(),
                    colors = colors,
                    insideMargin = insideMargin,
                    content = content
                )
            }
        }

        UiStyle.ONE_UI -> {
            val resolvedBg = containerColor ?: MaterialTheme.colorScheme.surfaceContainer
            val cardShape = RoundedCornerShape(OneUITokens.CardCornerRadius)
            val cardColors = MaterialCardDefaults.cardColors(containerColor = resolvedBg)
            val cardElevation = MaterialCardDefaults.cardElevation(defaultElevation = 0.dp)
            if (onClick != null) {
                MaterialCard(
                    onClick = onClick,
                    modifier = modifier.fillMaxWidth(),
                    shape = cardShape,
                    colors = cardColors,
                    elevation = cardElevation
                ) {
                    Column(modifier = Modifier.padding(insideMargin), content = content)
                }
            } else {
                MaterialCard(
                    modifier = modifier.fillMaxWidth(),
                    shape = cardShape,
                    colors = cardColors,
                    elevation = cardElevation
                ) {
                    Column(modifier = Modifier.padding(insideMargin), content = content)
                }
            }
        }

        UiStyle.MATERIAL1 -> {
            val basePaper = MaterialTheme.colorScheme.surfaceContainer
            val resolvedBg = if (containerColor != null && containerColor.alpha < 1f) {
                androidx.compose.ui.graphics.Color(
                    red = containerColor.red * containerColor.alpha + basePaper.red * (1f - containerColor.alpha),
                    green = containerColor.green * containerColor.alpha + basePaper.green * (1f - containerColor.alpha),
                    blue = containerColor.blue * containerColor.alpha + basePaper.blue * (1f - containerColor.alpha),
                    alpha = 1f
                )
            } else {
                containerColor ?: basePaper
            }
            val isDark = app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current.isDark
            MaterialCard(
                modifier = modifier
                    .fillMaxWidth()
                    .material1CardShadow(
                        cornerRadius = app.acloudroid.qwq.ui.theme.Material1Tokens.CardCornerRadius,
                        isDark = isDark
                    )
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
                shape = RoundedCornerShape(app.acloudroid.qwq.ui.theme.Material1Tokens.CardCornerRadius),
                colors = MaterialCardDefaults.cardColors(containerColor = resolvedBg),
                border = androidx.compose.foundation.BorderStroke(
                    0.5.dp,
                    if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
                ),
                elevation = MaterialCardDefaults.cardElevation(
                    defaultElevation = app.acloudroid.qwq.ui.theme.Material1Tokens.CardElevation
                )
            ) {
                Column(modifier = Modifier.padding(insideMargin), content = content)
            }
        }

        UiStyle.MATERIAL -> {
            val resolvedBg = containerColor
                ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            MaterialCard(
                modifier = modifier
                    .fillMaxWidth()
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
                shape = RoundedCornerShape(16.dp),
                colors = MaterialCardDefaults.cardColors(containerColor = resolvedBg)
            ) {
                Column(modifier = Modifier.padding(insideMargin), content = content)
            }
        }
    }
}

@Composable
fun AppGroupDivider(modifier: Modifier = Modifier) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            // Native HyperOS / Miuix preference cards separate rows via clean vertical rhythm
            // without horizontal divider lines.
        }

        UiStyle.ONE_UI -> {
            val onePx = (1f / LocalDensity.current.density).dp
            HorizontalDivider(
                modifier = modifier.padding(horizontal = OneUITokens.DividerInset),
                thickness = onePx,
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }

        UiStyle.MATERIAL1 -> {
            HorizontalDivider(
                modifier = modifier,
                thickness = app.acloudroid.qwq.ui.theme.Material1Tokens.DividerThickness,
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }

        UiStyle.MATERIAL -> {
            HorizontalDivider(
                modifier = modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
        }
    }
}
