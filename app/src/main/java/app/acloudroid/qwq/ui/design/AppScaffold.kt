package app.acloudroid.qwq.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior as MiuixTopBarScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTopAppBar as MiuixSmallTopAppBar
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Style-agnostic scroll connection holder for collapsing top app bars.
 *
 * - Under [UiStyle.MIUIX]: backs onto [MiuixScrollBehavior] and attaches overscroll bounce + haptic.
 * - Under [UiStyle.ONE_UI] (Phase 4): will back onto the One UI 30% collapsing header scroll state.
 * - Under [UiStyle.MATERIAL]: keeps a lightweight no-op pass-through.
 */
@Stable
class AppTopBarScrollBehavior internal constructor(
    internal val miuix: MiuixTopBarScrollBehavior? = null,
    internal val oneUi: OneUICollapsingHeaderState? = null
) {
    fun attachScrollModifier(modifier: Modifier = Modifier): Modifier {
        val miuixBehavior = miuix
        if (miuixBehavior != null) {
            return modifier
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(miuixBehavior.nestedScrollConnection)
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
        UiStyle.MIUIX -> AppTopBarScrollBehavior(miuix = MiuixScrollBehavior())
        UiStyle.ONE_UI -> AppTopBarScrollBehavior(oneUi = rememberOneUICollapsingHeaderState())
        UiStyle.MATERIAL -> AppTopBarScrollBehavior()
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

        UiStyle.MATERIAL, UiStyle.ONE_UI -> {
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
 * Large collapsible top bar (HyperOS collapsing large title under Miuix; standard Material TopAppBar
 * under Material 3; One UI viewing/interaction split header in Phase 4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppLargeTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    scrollBehavior: AppTopBarScrollBehavior? = null,
    backdrop: AppBackdropHolder? = LocalPageBackdrop.current
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val blurActive = backdrop?.isActive == true
            MiuixTopAppBar(
                title = title,
                largeTitle = title,
                subtitle = subtitle,
                color = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface,
                modifier = modifier.then(
                    if (blurActive) Modifier.appProgressiveTopBarBlur(backdrop) else Modifier
                ),
                navigationIcon = {
                    CompositionLocalProvider(
                        MaterialLocalContentColor provides MiuixTheme.colorScheme.onSurface
                    ) {
                        navigationIcon()
                    }
                },
                actions = {
                    CompositionLocalProvider(
                        MaterialLocalContentColor provides MiuixTheme.colorScheme.onSurface
                    ) {
                        actions()
                    }
                },
                scrollBehavior = scrollBehavior?.miuix
            )
        }

        UiStyle.ONE_UI -> {
            OneUILargeTopBar(
                title = title,
                subtitle = subtitle,
                modifier = modifier,
                navigationIcon = navigationIcon,
                actions = actions,
                bottomContent = bottomContent,
                scrollState = scrollBehavior?.oneUi,
                backdrop = backdrop
            )
        }

        UiStyle.MATERIAL -> {
            MaterialTopAppBar(
                title = {
                    Column {
                        Text(
                            text = title,
                            fontWeight = FontWeight.Bold,
                            style = if (subtitle.isNotEmpty()) {
                                MaterialTheme.typography.headlineMedium
                            } else {
                                MaterialTheme.typography.titleLarge
                            }
                        )
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                modifier = modifier,
                navigationIcon = navigationIcon,
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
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
            if (centerTitle) {
                MiuixSmallTopAppBar(
                    title = title,
                    subtitle = subtitle,
                    modifier = modifier.then(
                        if (blurActive) Modifier.appProgressiveTopBarBlur(backdrop) else Modifier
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
                                Modifier.appProgressiveTopBarBlur(backdrop)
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
                            Text(
                                text = title,
                                style = MiuixTheme.textStyles.title2,
                                fontWeight = FontWeight.Bold,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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

        UiStyle.MATERIAL -> {
            Column(modifier = modifier) {
                MaterialTopAppBar(
                    title = {
                        Column {
                            Text(
                                text = title,
                                fontWeight = FontWeight.Bold,
                                style = if (subtitle.isNotEmpty()) {
                                    MaterialTheme.typography.headlineSmall
                                } else {
                                    MaterialTheme.typography.titleLarge
                                }
                            )
                            if (subtitle.isNotEmpty()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = (titleContentColor ?: MaterialTheme.colorScheme.onSurfaceVariant)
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
    UiStyle.MATERIAL -> 16.dp
}

@Composable
fun Modifier.appScreenPadding(): Modifier = padding(horizontal = appScreenHorizontalPadding())
