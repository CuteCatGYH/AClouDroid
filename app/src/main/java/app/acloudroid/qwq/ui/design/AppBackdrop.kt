package app.acloudroid.qwq.ui.design

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.highlight.BloomStroke
import top.yukonga.miuix.kmp.blur.highlight.Highlight
import top.yukonga.miuix.kmp.blur.highlight.LightPosition
import top.yukonga.miuix.kmp.blur.highlight.rememberTiltLight
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Runtime configuration for Miuix advanced materials (real-time backdrop blur, floating frosted
 * nav bar, and optional gyroscope tilt-reactive glass rim highlights).
 */
@Immutable
data class AppMaterialConfig(
    val blurEnabled: Boolean = false,
    val floatingNavBar: Boolean = true,
    val tiltHighlight: Boolean = false
) {
    /**
     * Evaluates whether hardware-accelerated `miuix-blur` effects may run on the given API level.
     * Accepting [sdkInt] as a parameter keeps this guard unit-testable on the local JVM.
     */
    fun isBlurActive(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        blurEnabled && sdkInt >= Build.VERSION_CODES.TIRAMISU

    val isBlurActiveNow: Boolean
        get() = isBlurActive()

    /**
     * Floating frosted capsule bottom bar is gated by the master advanced-materials toggle so
     * turning off advanced materials (or running on Android 10–12) always falls back to a clean
     * docked bottom navigation bar.
     */
    fun isFloatingNavBarActive(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        isBlurActive(sdkInt) && floatingNavBar

    val isFloatingNavBarActiveNow: Boolean
        get() = isFloatingNavBarActive()
}

val LocalAppMaterialConfig = staticCompositionLocalOf { AppMaterialConfig() }

/**
 * True when an ancestor [top.yukonga.miuix.kmp.basic.Scaffold] provides a root `MiuixPopupHost`
 * inside the current Activity window, allowing `OverlayDialog` / `OverlayBottomSheet` /
 * `OverlayListPopup` to sample [LocalRootBackdrop] in the exact same coordinate space.
 */
val LocalHasRootMiuixScaffold = staticCompositionLocalOf { false }

/**
 * Style-agnostic, API-level-safe handle around a Miuix [LayerBackdrop].
 *
 * The backing field is typed as `Any?` so ART on Android 10–12 (API 29–32) never resolves
 * `top.yukonga.miuix.kmp.blur.*` classes when verifying call sites.
 */
@Stable
class AppBackdropHolder internal constructor(
    internal val rawBackdrop: Any?,
    val isActive: Boolean
) {
    companion object {
        val Inactive = AppBackdropHolder(rawBackdrop = null, isActive = false)
    }
}

/** Root-level backdrop wrapping the authenticated app shell (for dialogs, sheets, popups, bottom bar). */
val LocalRootBackdrop = compositionLocalOf<AppBackdropHolder?> { null }

/** Page-level backdrop wrapping the current screen's scrollable body (for top bars, FABs, month bar). */
val LocalPageBackdrop = compositionLocalOf<AppBackdropHolder?> { null }

enum class GlassHighlightTier {
    SMALL,
    MIDDLE,
    BIG
}

internal fun supportsAdvancedMaterials(style: UiStyle): Boolean =
    style == UiStyle.MIUIX || style == UiStyle.ONE_UI

/**
 * Remembers an [AppBackdropHolder] that allocates a real `LayerBackdrop` ONLY when:
 *  - the active UI style supports advanced materials ([UiStyle.MIUIX] or [UiStyle.ONE_UI]),
 *  - [AppMaterialConfig.isBlurActiveNow] is true (user enabled + Android 13+), and
 *  - [active] is true (e.g. paused while full-screen PhotoViewer is open).
 */
@Composable
fun rememberAppBackdrop(active: Boolean = true): AppBackdropHolder {
    val style = LocalUiStyle.current
    val config = LocalAppMaterialConfig.current
    if (!supportsAdvancedMaterials(style) || !active || !config.isBlurActiveNow) {
        return AppBackdropHolder.Inactive
    }
    return MiuixBlurApi33.rememberBackdrop()
}

/**
 * Marks a container as the source layer recorded into [backdrop] for downstream blurred overlays.
 * No-op when [backdrop] is null or inactive.
 */
fun Modifier.appBackdropSource(backdrop: AppBackdropHolder?): Modifier {
    if (backdrop == null || !backdrop.isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return this
    }
    return MiuixBlurApi33.sourceModifier(this, backdrop)
}

/**
 * Applies progressive top-edge frosted blur (strongest at status bar / title, seamlessly
 * fading to pixel-sharp content at the bottom edge with no hard seam).
 */
fun Modifier.appProgressiveTopBarBlur(
    backdrop: AppBackdropHolder?,
    blurRadius: Float = 26f
): Modifier {
    if (backdrop == null || !backdrop.isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return this
    }
    return composed {
        if (!supportsAdvancedMaterials(LocalUiStyle.current) || !LocalAppMaterialConfig.current.isBlurActiveNow) {
            Modifier
        } else {
            MiuixBlurApi33.progressiveTopBarModifier(backdrop, blurRadius)
        }
    }
}

/**
 * Applies uniform real-time frosted blur for docked full-width bars (e.g. docked bottom bar).
 */
fun Modifier.appDockedBarBlur(
    backdrop: AppBackdropHolder?,
    blurRadius: Float = 28f
): Modifier {
    if (backdrop == null || !backdrop.isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return this
    }
    return composed {
        if (!supportsAdvancedMaterials(LocalUiStyle.current) || !LocalAppMaterialConfig.current.isBlurActiveNow) {
            Modifier
        } else {
            MiuixBlurApi33.dockedBarModifier(backdrop, blurRadius)
        }
    }
}

/**
 * Applies frosted glass + specular edge highlight for floating pills (FloatingNavigationBar,
 * One UI 8.5 floating nav capsule, MonthIndexBar capsule & steppers, glass FABs).
 */
fun Modifier.appGlassPill(
    backdrop: AppBackdropHolder?,
    shape: Shape = RoundedCornerShape(24.dp),
    tier: GlassHighlightTier = GlassHighlightTier.MIDDLE,
    blurRadius: Float = 24f,
    tintColor: Color? = null,
    tintAlphaLight: Float = 0.68f,
    tintAlphaDark: Float = 0.58f
): Modifier {
    if (backdrop == null || !backdrop.isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return this
    }
    return composed {
        val config = LocalAppMaterialConfig.current
        if (!supportsAdvancedMaterials(LocalUiStyle.current) || !config.isBlurActiveNow) {
            Modifier
        } else {
            MiuixBlurApi33.glassPillModifier(
                holder = backdrop,
                shape = shape,
                tier = tier,
                blurRadius = blurRadius,
                tintColor = tintColor,
                tintAlphaLight = tintAlphaLight,
                tintAlphaDark = tintAlphaDark,
                tiltEnabled = config.tiltHighlight
            )
        }
    }
}

/**
 * Applies high-legibility frosted glass + large bloom edge stroke for overlays (dialogs, bottom
 * sheets, popup menus) rendered inside the root window.
 */
fun Modifier.appGlassOverlay(
    backdrop: AppBackdropHolder?,
    shape: Shape,
    blurRadius: Float = 32f
): Modifier {
    if (backdrop == null || !backdrop.isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return this
    }
    return composed {
        val config = LocalAppMaterialConfig.current
        if (!supportsAdvancedMaterials(LocalUiStyle.current) || !config.isBlurActiveNow) {
            Modifier
        } else {
            MiuixBlurApi33.glassOverlayModifier(
                holder = backdrop,
                shape = shape,
                blurRadius = blurRadius,
                tiltEnabled = config.tiltHighlight
            )
        }
    }
}

/**
 * Isolated API 33+ bridge referencing `top.yukonga.miuix.kmp.blur.*`.
 * Keeping all `miuix-blur` symbols in this object ensures class verification never touches
 * `RuntimeShader`-backed APIs on Android 10–12 devices.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object MiuixBlurApi33 {

    @Composable
    private fun themeCanvasColor(): Color =
        if (LocalUiStyle.current == UiStyle.MIUIX) {
            MiuixTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surface
        }

    @Composable
    private fun themeSurfaceContainerColor(): Color =
        if (LocalUiStyle.current == UiStyle.MIUIX) {
            MiuixTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }

    @Composable
    fun rememberBackdrop(): AppBackdropHolder {
        // Fill the offscreen GraphicsLayer with the opaque theme canvas before recording children;
        // otherwise empty regions (transparent black rgba(0,0,0,0)) darken translucent glass pills.
        val canvasColor = themeCanvasColor()
        val layerBackdrop = rememberLayerBackdrop {
            drawRect(canvasColor)
            drawContent()
        }
        return remember(layerBackdrop) {
            AppBackdropHolder(rawBackdrop = layerBackdrop, isActive = true)
        }
    }

    fun sourceModifier(modifier: Modifier, holder: AppBackdropHolder): Modifier {
        val layerBackdrop = holder.rawBackdrop as? LayerBackdrop ?: return modifier
        return modifier.layerBackdrop(layerBackdrop)
    }

    @Composable
    fun progressiveTopBarModifier(holder: AppBackdropHolder, blurRadius: Float): Modifier {
        val layerBackdrop = holder.rawBackdrop as? LayerBackdrop ?: return Modifier
        val surface = themeCanvasColor()
        val isDark = surface.luminance() < 0.5f
        val tint = surface.copy(alpha = if (isDark) 0.66f else 0.72f)
        val colors = BlurDefaults.blurColors(
            blendColors = remember(tint) {
                listOf(BlendColorEntry(tint, BlurBlendMode.SrcOver))
            },
            saturation = if (isDark) 1.2f else 1.15f
        )
        return Modifier.progressiveTextureBlur(
            backdrop = layerBackdrop,
            shape = RectangleShape,
            blurRadius = blurRadius,
            gradient = ProgressiveBlur.Top,
            colors = colors
        )
    }

    @Composable
    fun dockedBarModifier(holder: AppBackdropHolder, blurRadius: Float): Modifier {
        val layerBackdrop = holder.rawBackdrop as? LayerBackdrop ?: return Modifier
        val surface = themeCanvasColor()
        val isDark = surface.luminance() < 0.5f
        val tint = surface.copy(alpha = if (isDark) 0.70f else 0.76f)
        val colors = BlurDefaults.blurColors(
            blendColors = remember(tint) {
                listOf(BlendColorEntry(tint, BlurBlendMode.SrcOver))
            },
            saturation = if (isDark) 1.2f else 1.15f
        )
        return Modifier.textureBlur(
            backdrop = layerBackdrop,
            shape = RectangleShape,
            blurRadius = blurRadius,
            noiseCoefficient = BlurDefaults.NoiseCoefficient,
            colors = colors
        )
    }

    @Composable
    fun glassPillModifier(
        holder: AppBackdropHolder,
        shape: Shape,
        tier: GlassHighlightTier,
        blurRadius: Float,
        tintColor: Color?,
        tintAlphaLight: Float,
        tintAlphaDark: Float,
        tiltEnabled: Boolean
    ): Modifier {
        val layerBackdrop = holder.rawBackdrop as? LayerBackdrop ?: return Modifier
        val isDark = themeCanvasColor().luminance() < 0.5f
        val baseColor = tintColor ?: themeSurfaceContainerColor()
        val tint = baseColor.copy(alpha = if (isDark) tintAlphaDark else tintAlphaLight)
        val colors = BlurDefaults.blurColors(
            blendColors = remember(tint) {
                listOf(BlendColorEntry(tint, BlurBlendMode.SrcOver))
            },
            saturation = if (isDark) 1.25f else 1.20f
        )
        val highlight = resolveHighlight(tier = tier, isDark = isDark, tiltEnabled = tiltEnabled)
        return Modifier.textureBlur(
            backdrop = layerBackdrop,
            shape = shape,
            blurRadius = blurRadius,
            noiseCoefficient = BlurDefaults.NoiseCoefficient,
            colors = colors,
            highlight = highlight
        )
    }

    @Composable
    fun glassOverlayModifier(
        holder: AppBackdropHolder,
        shape: Shape,
        blurRadius: Float,
        tiltEnabled: Boolean
    ): Modifier {
        val layerBackdrop = holder.rawBackdrop as? LayerBackdrop ?: return Modifier
        val isDark = themeCanvasColor().luminance() < 0.5f
        val base = themeSurfaceContainerColor()
        val tint = base.copy(alpha = if (isDark) 0.76f else 0.82f)
        val colors = BlurDefaults.blurColors(
            blendColors = remember(tint) {
                listOf(BlendColorEntry(tint, BlurBlendMode.SrcOver))
            },
            saturation = if (isDark) 1.18f else 1.12f
        )
        val highlight = resolveHighlight(
            tier = GlassHighlightTier.BIG,
            isDark = isDark,
            tiltEnabled = tiltEnabled
        )
        return Modifier.textureBlur(
            backdrop = layerBackdrop,
            shape = shape,
            blurRadius = blurRadius,
            noiseCoefficient = BlurDefaults.NoiseCoefficient,
            colors = colors,
            highlight = highlight
        )
    }

    @Composable
    private fun resolveHighlight(
        tier: GlassHighlightTier,
        isDark: Boolean,
        tiltEnabled: Boolean
    ): Highlight {
        if (!tiltEnabled) {
            return when (tier) {
                GlassHighlightTier.SMALL -> if (isDark) Highlight.GlassStrokeSmallDark else Highlight.GlassStrokeSmallLight
                GlassHighlightTier.MIDDLE -> if (isDark) Highlight.GlassStrokeMiddleDark else Highlight.GlassStrokeMiddleLight
                GlassHighlightTier.BIG -> if (isDark) Highlight.GlassStrokeBigDark else Highlight.GlassStrokeBigLight
            }
        }
        val primaryIntensity = when (tier) {
            GlassHighlightTier.SMALL -> 0.6f
            GlassHighlightTier.MIDDLE -> if (isDark) 0.5f else 0.42f
            GlassHighlightTier.BIG -> if (isDark) 0.42f else 0.34f
        }
        val secondaryIntensity = when (tier) {
            GlassHighlightTier.SMALL -> if (isDark) 0.28f else 0.35f
            GlassHighlightTier.MIDDLE -> 0.25f
            GlassHighlightTier.BIG -> 0.22f
        }
        val innerRadius = when (tier) {
            GlassHighlightTier.SMALL -> if (isDark) 2.3.dp else 2.6.dp
            GlassHighlightTier.MIDDLE -> if (isDark) 2.0.dp else 2.8.dp
            GlassHighlightTier.BIG -> if (isDark) 1.7.dp else 3.4.dp
        }
        val primaryLight = rememberTiltLight(
            basePosition = LightPosition(0.5f, 0.48f, -0.5f),
            intensity = primaryIntensity,
            sensitivity = 0.22f
        )
        val secondaryLight = rememberTiltLight(
            basePosition = LightPosition(0.5f, 0.82f, -0.5f),
            intensity = secondaryIntensity,
            sensitivity = 0.16f
        )
        val strokeAlpha = if (isDark) 0.07f else 0.06f
        return remember(primaryLight, secondaryLight, innerRadius, strokeAlpha) {
            Highlight(
                style = BloomStroke(
                    color = Color.White.copy(alpha = strokeAlpha),
                    innerBlurRadius = innerRadius,
                    primaryLight = primaryLight,
                    secondaryLight = secondaryLight,
                    dualPeak = true
                )
            )
        }
    }
}
