package app.acloudroid.qwq.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor as MaterialLocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold as MaterialScaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar as MaterialTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar as MiuixSmallTopAppBar
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Style-agnostic scroll connection holder for top app bars and overscroll behavior.
 *
 * - Under [UiStyle.MIUIX]: attaches HyperOS overscroll bounce + end haptic without an unattached
 *   collapsing-bar nestedScroll connection (MIUIX uses compact pinned `AppSmallTopBar`).
 * - Under [UiStyle.ONE_UI]: attaches the One UI Viewing/Interaction collapsing header scroll state.
 * - Under [UiStyle.MATERIAL]: keeps a lightweight no-op pass-through.
 */
@Stable
class AppTopBarScrollBehavior internal constructor(
    internal val isMiuix: Boolean = false,
    internal val oneUi: OneUICollapsingHeaderState? = null
) {
    fun attachScrollModifier(modifier: Modifier = Modifier): Modifier {
        if (isMiuix) {
            return modifier
                .scrollEndHaptic()
                .overScrollVertical()
        }
        val oneUiState = oneUi
        if (oneUiState != null) {
            return modifier.nestedScroll(oneUiState.nestedScrollConnection)
        }
        return modifier
    }
}

@Composable
fun rememberAppTopBarScrollBehavior(): AppTopBarScrollBehavior {
    return when (LocalUiStyle.current) {
        UiStyle.MIUIX -> AppTopBarScrollBehavior(isMiuix = true)
        UiStyle.ONE_UI, UiStyle.MATERIAL -> AppTopBarScrollBehavior(oneUi = rememberOneUICollapsingHeaderState())
        UiStyle.MATERIAL1 -> AppTopBarScrollBehavior()
    }
}

@Composable
fun AppScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    containerColor: Color? = null,
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    content: @Composable (PaddingValues) -> Unit
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            MiuixScaffold(
                modifier = modifier,
                topBar = topBar,
                bottomBar = bottomBar,
                floatingActionButton = floatingActionButton,
                containerColor = containerColor ?: MiuixTheme.colorScheme.surface,
                contentWindowInsets = contentWindowInsets,
                content = content
            )
        }

        UiStyle.MATERIAL, UiStyle.ONE_UI, UiStyle.MATERIAL1 -> {
            MaterialScaffold(
                modifier = modifier,
                topBar = topBar,
                bottomBar = bottomBar,
                floatingActionButton = floatingActionButton,
                containerColor = containerColor ?: MaterialTheme.colorScheme.background,
                contentWindowInsets = contentWindowInsets,
                content = content
            )
        }
    }
}

/**
 * Returns whether the active theme style uses a large collapsing header.
 * [UiStyle.ONE_UI] uses Samsung's Viewing/Interaction Area; [UiStyle.MATERIAL] uses Android 16
 * Expressive collapsing large top bar (left-aligned headline collapsing into a 64dp toolbar).
 */
internal fun usesCollapsingLargeTitle(style: UiStyle): Boolean =
    style == UiStyle.ONE_UI || style == UiStyle.MATERIAL

/**
 * Top bar slot that renders One UI's collapsible Viewing/Interaction Area under [UiStyle.ONE_UI],
 * Material 3's collapsing large top bar under [UiStyle.MATERIAL], and delegates to compact pinned
 * [AppSmallTopBar] under [UiStyle.MIUIX] and [UiStyle.MATERIAL1].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppLargeTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    titleBadge: (@Composable () -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    scrollBehavior: AppTopBarScrollBehavior? = null,
    expandedHeightOverride: androidx.compose.ui.unit.Dp? = null,
    expandedContainerColor: Color? = null,
    backdrop: AppBackdropHolder? = LocalPageBackdrop.current
) {
    when (LocalUiStyle.current) {
        UiStyle.ONE_UI -> {
            OneUILargeTopBar(
                title = title,
                subtitle = subtitle,
                titleBadge = titleBadge,
                onTitleClick = onTitleClick,
                modifier = modifier,
                navigationIcon = navigationIcon,
                actions = actions,
                bottomContent = bottomContent,
                scrollState = scrollBehavior?.oneUi,
                expandedHeightOverride = expandedHeightOverride,
                backdrop = backdrop
            )
        }
        UiStyle.MATERIAL -> {
            Material3LargeTopBar(
                title = title,
                subtitle = subtitle,
                titleBadge = titleBadge,
                onTitleClick = onTitleClick,
                modifier = modifier,
                navigationIcon = navigationIcon,
                actions = actions,
                bottomContent = bottomContent,
                scrollState = scrollBehavior?.oneUi,
                expandedHeightOverride = expandedHeightOverride,
                expandedContainerColor = expandedContainerColor
            )
        }
        UiStyle.MIUIX, UiStyle.MATERIAL1 -> {
            AppSmallTopBar(
                title = title,
                subtitle = subtitle,
                titleBadge = titleBadge,
                onTitleClick = onTitleClick,
                modifier = modifier,
                navigationIcon = navigationIcon,
                actions = actions,
                bottomContent = bottomContent,
                backdrop = backdrop
            )
        }
    }
}

/**
 * Android 16 / Material 3 Expressive collapsing large top app bar (matches Pixel / Surface Pro 9
 * System Settings): pinned 64dp navigation/actions row above a left-aligned 32sp headline that
 * collapses smoothly into the inline toolbar title while crossfading the container color.
 */
@Composable
fun Material3LargeTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    titleBadge: (@Composable () -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    scrollState: OneUICollapsingHeaderState? = null,
    expandedHeightOverride: Dp? = null,
    expandedContainerColor: Color? = null
) {
    val density = LocalDensity.current
    val collapsedHeight = 64.dp
    val expandedHeight = expandedHeightOverride ?: if (subtitle.isNotEmpty()) 148.dp else 132.dp
    val maxCollapsePx = with(density) { (expandedHeight - collapsedHeight).toPx().coerceAtLeast(0f) }

    LaunchedEffect(scrollState, maxCollapsePx) {
        if (scrollState != null) {
            scrollState.heightOffsetLimit = -maxCollapsePx
            scrollState.heightOffset = scrollState.heightOffset.coerceIn(-maxCollapsePx, 0f)
        }
    }

    val fraction = scrollState?.collapsedFraction ?: 1f
    val currentHeight = if (scrollState != null) {
        expandedHeight + with(density) { scrollState.heightOffset.toDp() }
    } else {
        collapsedHeight
    }
    val expandedBg = expandedContainerColor ?: MaterialTheme.colorScheme.background
    val collapsedBg = if (expandedContainerColor != null) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val containerColor = lerpColor(
        expandedBg,
        collapsedBg,
        fraction.coerceIn(0f, 1f)
    )
    val fg = MaterialTheme.colorScheme.onSurface

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor)
            .statusBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(currentHeight)
        ) {
            // Top pinned 64dp toolbar row (navigation button, collapsed inline title, actions)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(collapsedHeight)
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompositionLocalProvider(MaterialLocalContentColor provides fg) {
                    navigationIcon()
                }
                val collapsedTitleAlpha = if (scrollState == null) {
                    1f
                } else {
                    ((fraction - 0.55f) / 0.45f).coerceIn(0f, 1f)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .graphicsLayer { alpha = collapsedTitleAlpha }
                        .then(
                            if (onTitleClick != null) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onTitleClick
                                )
                            } else {
                                Modifier
                            }
                        )
                ) {
                    Text(
                        text = title,
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    titleBadge?.invoke()
                }
                CompositionLocalProvider(MaterialLocalContentColor provides fg) {
                    actions()
                }
            }

            // Expanded left-aligned Material 3 Expressive headline
            if (scrollState != null && fraction < 0.95f) {
                val expandedAlpha = (1f - fraction * 1.9f).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .padding(start = 20.dp, end = 20.dp, bottom = 14.dp)
                        .graphicsLayer {
                            alpha = expandedAlpha
                            translationY = -fraction * 14.dp.toPx()
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = if (onTitleClick != null) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onTitleClick
                            )
                        } else {
                            Modifier
                        }
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineLarge,
                            fontSize = 32.sp,
                            lineHeight = 38.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        titleBadge?.invoke()
                    }
                    if (subtitle.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        bottomContent()
    }
}

/**
 * Compact pinned top bar for dense screens (e.g. Photos gallery, Drive folder browser, WebView modals).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSmallTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    titleBadge: (@Composable () -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    containerColor: Color? = null,
    titleContentColor: Color? = null,
    centerTitle: Boolean = false,
    backdrop: AppBackdropHolder? = LocalPageBackdrop.current
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val blurActive = backdrop?.isActive == true && containerColor == null
            val bg = containerColor ?: MiuixTheme.colorScheme.surface
            val fg = titleContentColor ?: MiuixTheme.colorScheme.onSurface
            val blurScrimBrush = androidx.compose.ui.graphics.Brush.verticalGradient(
                0.0f to bg.copy(alpha = 0.88f),
                0.82f to bg.copy(alpha = 0.76f),
                1.0f to Color.Transparent
            )
            if (centerTitle) {
                MiuixSmallTopAppBar(
                    title = title,
                    subtitle = subtitle,
                    modifier = modifier.then(
                        if (blurActive) {
                            Modifier
                                .appProgressiveTopBarBlur(backdrop)
                                .background(blurScrimBrush)
                        } else {
                            Modifier
                        }
                    ),
                    color = if (blurActive) Color.Transparent else bg,
                    titleColor = fg,
                    navigationIcon = {
                        CompositionLocalProvider(MaterialLocalContentColor provides fg) {
                            navigationIcon()
                        }
                    },
                    actions = {
                        CompositionLocalProvider(MaterialLocalContentColor provides fg) {
                            actions()
                        }
                    },
                    bottomContent = bottomContent
                )
            } else {
                Column(
                    modifier = modifier
                        .fillMaxWidth()
                        .then(
                            if (blurActive) {
                                Modifier
                                    .appProgressiveTopBarBlur(backdrop)
                                    .background(blurScrimBrush)
                            } else {
                                Modifier.background(bg)
                            }
                        )
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CompositionLocalProvider(MaterialLocalContentColor provides fg) {
                            navigationIcon()
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = if (onTitleClick != null) {
                                    Modifier.clickable(
                                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                        indication = null,
                                        onClick = onTitleClick
                                    )
                                } else {
                                    Modifier
                                }
                            ) {
                                Text(
                                    text = title,
                                    style = MiuixTheme.textStyles.title2,
                                    fontWeight = FontWeight.Bold,
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                titleBadge?.invoke()
                            }
                            if (subtitle.isNotEmpty()) {
                                Text(
                                    text = subtitle,
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CompositionLocalProvider(MaterialLocalContentColor provides fg) {
                                actions()
                            }
                        }
                    }
                    bottomContent()
                }
            }
        }

        UiStyle.ONE_UI -> {
            OneUISmallTopBar(
                title = title,
                subtitle = subtitle,
                titleBadge = titleBadge,
                onTitleClick = onTitleClick,
                modifier = modifier,
                navigationIcon = navigationIcon,
                actions = actions,
                bottomContent = bottomContent,
                containerColor = containerColor,
                titleContentColor = titleContentColor,
                centerTitle = centerTitle,
                backdrop = backdrop
            )
        }

        UiStyle.MATERIAL1 -> {
            Material1SmallTopBar(
                title = title,
                subtitle = subtitle,
                titleBadge = titleBadge,
                onTitleClick = onTitleClick,
                modifier = modifier,
                navigationIcon = navigationIcon,
                actions = actions,
                bottomContent = bottomContent,
                containerColor = containerColor,
                titleContentColor = titleContentColor,
                centerTitle = centerTitle
            )
        }

        UiStyle.MATERIAL -> {
            Column(modifier = modifier) {
                MaterialTopAppBar(
                    title = {
                        Column {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = if (onTitleClick != null) {
                                    Modifier.clickable(
                                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                        indication = null,
                                        onClick = onTitleClick
                                    )
                                } else {
                                    Modifier
                                }
                            ) {
                                Text(
                                    text = title,
                                    fontWeight = FontWeight.Bold,
                                    style = if (subtitle.isNotEmpty()) {
                                        MaterialTheme.typography.headlineMedium
                                    } else {
                                        MaterialTheme.typography.titleLarge
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                titleBadge?.invoke()
                            }
                            if (subtitle.isNotEmpty()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = (titleContentColor ?: MaterialTheme.colorScheme.onSurfaceVariant),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    navigationIcon = navigationIcon,
                    actions = actions,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = containerColor ?: MaterialTheme.colorScheme.surface,
                        titleContentColor = titleContentColor ?: MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = titleContentColor ?: MaterialTheme.colorScheme.onSurface
                    )
                )
                bottomContent()
            }
        }
    }
}

/**
 * Horizontal padding recommended for primary screen lists under each UI style.
 */
@Composable
fun appScreenHorizontalPadding() = when (LocalUiStyle.current) {
    UiStyle.MIUIX -> 12.dp
    UiStyle.ONE_UI -> {
        val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
        if (widthDp >= 600) app.acloudroid.qwq.ui.theme.OneUITokens.ScreenPaddingWide
        else app.acloudroid.qwq.ui.theme.OneUITokens.ScreenPaddingCompact
    }
    UiStyle.MATERIAL, UiStyle.MATERIAL1 -> 16.dp
}

@Composable
fun Modifier.appScreenPadding(): Modifier = padding(horizontal = appScreenHorizontalPadding())
