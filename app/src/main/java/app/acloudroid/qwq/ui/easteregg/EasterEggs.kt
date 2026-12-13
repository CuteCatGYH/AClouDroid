package app.acloudroid.qwq.ui.easteregg

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageModel
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Process-scoped event bus for cross-recomposition Easter egg triggers (e.g. switching UI style
 * to Material 1 swaps the root theme composable and tears down local `remember` state).
 */
object EasterEggBus {
    private val _material1BannerNonce = MutableStateFlow(0L)
    val material1BannerNonce: StateFlow<Long> = _material1BannerNonce.asStateFlow()

    fun triggerMaterial1Banner() {
        _material1BannerNonce.value = System.nanoTime()
    }

    fun consumeMaterial1Banner() {
        _material1BannerNonce.value = 0L
    }
}

/**
 * Pure rolling-window tap streak detector used by all tap-triggered Easter eggs.
 * Resets cleanly when two taps are spaced further apart than [windowMs] so normal
 * single taps never accidentally accumulate over a session.
 */
class TapStreakTracker(
    private val windowMs: Long = 2_500L,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private var lastTapMs: Long = 0L
    var count: Int = 0
        private set

    fun recordTap(): Int {
        val now = clock()
        count = if (lastTapMs != 0L && (now - lastTapMs) <= windowMs) {
            count + 1
        } else {
            1
        }
        lastTapMs = now
        return count
    }

    fun reset() {
        count = 0
        lastTapMs = 0L
    }
}

/** Formats how many days ago [assetDateMs] occurred relative to [nowMs]. */
internal fun formatMemoryDaysAgo(assetDateMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (assetDateMs <= 0L) return ""
    val diffDays = ((nowMs - assetDateMs) / 86_400_000L).coerceAtLeast(0L)
    return when {
        diffDays == 0L -> "就在今天 ✨"
        diffDays == 1L -> "就在昨天 ✨"
        diffDays < 30L -> "距今 $diffDays 天"
        diffDays < 365L -> "距今 $diffDays 天（约 ${diffDays / 30} 个月前）"
        else -> {
            val years = diffDays / 365
            "距今 %,d 天（约 %d 年前）".format(Locale.getDefault(), diffDays, years)
        }
    }
}

// =================================================================================================
// Easter Egg #1: About Page App Icon — Accelerating Pinwheel Spin + Full-Screen Confetti Shower
// =================================================================================================

private data class ConfettiParticle(
    val xFrac: Float,
    val yStart: Float,
    val vx: Float,
    val vy: Float,
    val sizeDp: Float,
    val angle0: Float,
    val spinDegPerSec: Float,
    val isCloud: Boolean,
    val tint: Color
)

private val ABOUT_BURST_MESSAGES = listOf(
    "ฅ^•ﻌ•^ฅ 呼——把云朵吹成你喜欢的形状",
    "✨ AClouDroid · Made with ☁️ & ❤️",
    "We love you 3000",
    "想你的晚风吹到了云彩里",
    "风吹过云端，使你我相遇"
)

/**
 * Interactive About-page app icon where ONLY the 4-blade pinwheel tucked behind the translucent
 * frosted iCloud cloud spins around its own axle with accelerating angular momentum on each tap,
 * while the rounded-square Morandi Rose (or Monet) frame and frosted white cloud stay rock-still.
 * On every 7th rapid tap, bursts a full-screen pinwheel + cloud confetti shower.
 */
@Composable
fun AboutIconEasterEggHost(
    useDynamicIconBg: Boolean = false,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val streak = remember { TapStreakTracker(windowMs = 2_600L) }
    var tapCount by remember { mutableIntStateOf(0) }
    var burstCount by remember { mutableIntStateOf(0) }
    var burstNonce by remember { mutableLongStateOf(0L) }
    var burstMessage by remember { mutableStateOf(ABOUT_BURST_MESSAGES.first()) }
    var hintText by remember { mutableStateOf<String?>(null) }

    // Physics-driven pinwheel spin: every tap immediately adds angular velocity so rapid
    // spam-tapping accelerates the pinwheel continuously instead of cancelling animations.
    var pinwheelAngle by remember { mutableStateOf(-24f) }
    var angularVelocity by remember { mutableStateOf(0f) }
    var spinActive by remember { mutableStateOf(false) }
    val scaleAnim = remember { Animatable(1f) }
    var scalePulse by remember { mutableIntStateOf(0) }

    val iconBgColor = if (useDynamicIconBg) {
        colorResource(id = R.color.ic_launcher_background_monet)
    } else {
        colorResource(id = R.color.ic_launcher_background_rose)
    }

    LaunchedEffect(scalePulse) {
        if (scalePulse == 0) return@LaunchedEffect
        scaleAnim.snapTo(0.93f)
        scaleAnim.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.45f, stiffness = 560f)
        )
    }

    LaunchedEffect(spinActive) {
        if (!spinActive) return@LaunchedEffect
        var lastNanos = 0L
        while (angularVelocity > 1.5f) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    pinwheelAngle = (pinwheelAngle + angularVelocity * dt) % 360f
                    // Realistic pinwheel bearing friction: coasts smoothly to a stop
                    angularVelocity *= kotlin.math.exp(-2.1f * dt)
                }
                lastNanos = frameNanos
            }
        }
        angularVelocity = 0f
        spinActive = false
    }

    LaunchedEffect(tapCount) {
        if (tapCount == 0) return@LaunchedEffect
        delay(2_800L)
        hintText = null
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .graphicsLayer {
                    scaleX = scaleAnim.value
                    scaleY = scaleAnim.value
                }
                .clip(RoundedCornerShape(20.dp))
                .background(iconBgColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    val c = streak.recordTap()
                    tapCount = c
                    scalePulse += 1
                    val impulse = if (c >= 7) 1_100f else 260f + c * 65f
                    angularVelocity = (angularVelocity + impulse).coerceAtMost(2_200f)
                    spinActive = true
                    if (c >= 7) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val msg = ABOUT_BURST_MESSAGES[burstCount % ABOUT_BURST_MESSAGES.size]
                        burstCount += 1
                        burstMessage = msg
                        burstNonce = System.nanoTime()
                        hintText = msg
                        streak.reset()
                    } else {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (c >= 3) {
                            hintText = "风车加速中… 再点 ${7 - c} 下"
                        }
                    }
                }
        ) {
            // Layer 1 (behind the frosted cloud): 4-blade Google Photos pinwheel rotating around its own axle!
            Canvas(modifier = Modifier.fillMaxSize()) {
                val axle = Offset(size.width * 0.61f, size.height * 0.44f)
                val bladeRadius = size.minDimension * 0.275f
                rotate(degrees = pinwheelAngle, pivot = axle) {
                    drawMiniPinwheel(center = axle, radius = bladeRadius, alpha = 1f)
                }
            }

            // Layer 2 (in front, static): translucent frosted white iCloud cloud so the spinning
            // colored blades sweep and glow softly right behind the glass cloud!
            Image(
                painter = painterResource(id = R.drawable.ic_about_cloud_front),
                contentDescription = "App Icon",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = hintText != null,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.85f),
            exit = fadeOut(tween(240)) + scaleOut(targetScale = 0.9f)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.padding(top = 8.dp)
            ) {
                Text(
                    text = hintText.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }

    if (burstNonce != 0L) {
        PinwheelCloudConfettiOverlay(
            burstKey = burstNonce,
            message = burstMessage,
            onFinished = { burstNonce = 0L }
        )
    }
}

@Composable
private fun PinwheelCloudConfettiOverlay(
    burstKey: Long,
    message: String,
    onFinished: () -> Unit
) {
    val particles = remember(burstKey) {
        val rng = Random(burstKey)
        val palette = listOf(
            Color(0xFFFF5252),
            Color(0xFFFFC107),
            Color(0xFF34C759),
            Color(0xFF38BDF8),
            Color(0xFFC3A4A0)
        )
        List(38) { idx ->
            val angle = rng.nextFloat() * 2f * PI.toFloat()
            val speed = 220f + rng.nextFloat() * 520f
            ConfettiParticle(
                xFrac = 0.5f + (rng.nextFloat() - 0.5f) * 0.24f,
                yStart = 0.30f + (rng.nextFloat() - 0.5f) * 0.12f,
                vx = cos(angle) * speed * 0.95f,
                vy = -320f - rng.nextFloat() * 540f + sin(angle) * 140f,
                sizeDp = if (idx % 3 == 0) 18f + rng.nextFloat() * 12f else 13f + rng.nextFloat() * 11f,
                angle0 = rng.nextFloat() * 360f,
                spinDegPerSec = (if (rng.nextBoolean()) 1f else -1f) * (160f + rng.nextFloat() * 360f),
                isCloud = idx % 3 == 0,
                tint = palette[idx % palette.size]
            )
        }
    }

    var elapsedSec by remember(burstKey) { mutableStateOf(0f) }
    val totalDurationSec = 2.7f

    LaunchedEffect(burstKey) {
        var startNanos = 0L
        while (true) {
            val sec = withFrameNanos { frameNanos ->
                if (startNanos == 0L) startNanos = frameNanos
                (frameNanos - startNanos) / 1_000_000_000f
            }
            elapsedSec = sec
            if (sec >= totalDurationSec) {
                onFinished()
                break
            }
        }
    }

    Dialog(
        onDismissRequest = onFinished,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onFinished
                )
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val t = elapsedSec
                val gravity = 980f
                val fadeAlpha = when {
                    t < 0.15f -> (t / 0.15f).coerceIn(0f, 1f)
                    t > totalDurationSec - 0.65f -> ((totalDurationSec - t) / 0.65f).coerceIn(0f, 1f)
                    else -> 1f
                }

                particles.forEach { p ->
                    val px = size.width * p.xFrac + p.vx * t
                    val py = size.height * p.yStart + p.vy * t + 0.5f * gravity * t * t
                    val rad = p.sizeDp.dp.toPx()
                    if (py > size.height + rad * 2f) return@forEach
                    val deg = p.angle0 + p.spinDegPerSec * t

                    rotate(degrees = deg, pivot = Offset(px, py)) {
                        if (p.isCloud) {
                            drawMiniCloud(center = Offset(px, py), radius = rad, alpha = fadeAlpha * 0.94f)
                        } else {
                            drawMiniPinwheel(center = Offset(px, py), radius = rad, alpha = fadeAlpha)
                        }
                    }
                }
            }

            // Celebratory floating pill at bottom
            Surface(
                shape = CircleShape,
                color = Color(0xE6221E20),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 56.dp)
            ) {
                Text(
                    text = message,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }
    }
}

private fun DrawScope.drawMiniPinwheel(center: Offset, radius: Float, alpha: Float) {
    val bladeColors = listOf(
        Color(0xFFFF5252).copy(alpha = alpha),
        Color(0xFFFFC107).copy(alpha = alpha),
        Color(0xFF34C759).copy(alpha = alpha),
        Color(0xFF38BDF8).copy(alpha = alpha)
    )
    val r = radius * 0.55f
    bladeColors.forEachIndexed { idx, color ->
        rotate(degrees = idx * 90f, pivot = center) {
            drawArc(
                color = color,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(center.x, center.y - r),
                size = Size(r * 2f, r * 2f)
            )
        }
    }
}

private fun DrawScope.drawMiniCloud(center: Offset, radius: Float, alpha: Float) {
    val cloudColor = Color.White.copy(alpha = alpha)
    val r = radius * 0.48f
    drawCircle(cloudColor, radius = r * 0.78f, center = Offset(center.x - r * 0.85f, center.y + r * 0.22f))
    drawCircle(cloudColor, radius = r * 1.05f, center = Offset(center.x - r * 0.1f, center.y - r * 0.18f))
    drawCircle(cloudColor, radius = r * 0.72f, center = Offset(center.x + r * 0.82f, center.y + r * 0.26f))
    drawRoundRect(
        color = cloudColor,
        topLeft = Offset(center.x - r * 0.95f, center.y + r * 0.18f),
        size = Size(r * 1.85f, r * 0.82f)
    )
}

// =================================================================================================
// Easter Egg #3: Photos Random Memory Blind Box Dialog
// =================================================================================================

@Composable
fun RandomMemoryDialog(
    photo: PhotoAssetEntity,
    imageLoader: ImageLoader,
    isRolling: Boolean,
    onRollAnother: () -> Unit,
    onOpenPhoto: (PhotoAssetEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val dateText = remember(photo.assetDate) {
        if (photo.assetDate > 0L) {
            SimpleDateFormat("yyyy年M月d日", Locale.getDefault()).format(Date(photo.assetDate))
        } else {
            "某一天"
        }
    }
    val daysAgoText = remember(photo.assetDate) { formatMemoryDaysAgo(photo.assetDate) }
    val imageModel = remember(photo.id, photo.medUrl, photo.thumbUrl, photo.urlFetchedAt) {
        val useMed = !photo.medUrl.isNullOrBlank()
        ImageRequest.Builder(context)
            .data(
                ICloudImageModel(
                    recordName = photo.id,
                    masterId = photo.masterId,
                    url = if (useMed) photo.medUrl else photo.thumbUrl,
                    fetchedAt = photo.urlFetchedAt,
                    sessionGeneration = photo.sessionGeneration,
                    quality = if (useMed) ICloudImageModel.Quality.MEDIUM else ICloudImageModel.Quality.THUMB
                )
            )
            .crossfade(true)
            .build()
    }

    // Guard against accidental instant-dismiss when a user's trailing 6th/7th rapid tap
    // lands outside the dialog card right after it pops up.
    val openedAtMs = remember { System.currentTimeMillis() }
    val safeOutsideDismiss = {
        if (System.currentTimeMillis() - openedAtMs >= 750L) {
            onDismiss()
        }
    }

    AppAlertDialog(
        onDismissRequest = safeOutsideDismiss,
        title = "🎲 随机回忆盲盒",
        confirmText = "查看大图",
        onConfirm = {
            onDismiss()
            onOpenPhoto(photo)
        },
        dismissText = "关闭",
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = imageModel,
                    imageLoader = imageLoader,
                    contentDescription = photo.filename,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (photo.mediaType == "VIDEO" || photo.mediaType == "LIVE_PHOTO") {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.56f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = if (photo.mediaType == "VIDEO") "视频" else "LIVE",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Text(
                text = "还记得 $dateText 这一天吗？",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            if (daysAgoText.isNotBlank()) {
                Text(
                    text = daysAgoText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            AppSecondaryButton(
                onClick = onRollAnother,
                enabled = !isRolling,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isRolling) "正在穿梭时光…" else "再抽一张 🎲")
            }
        }
    }
}

// =================================================================================================
// Easter Egg #4: Empty-State 5-Tap Playful Quips (Reminders & Notes)
// =================================================================================================

val REMINDERS_EMPTY_QUIPS: List<String> = listOf(
    "今天竟然一件待办都没有，去摸鱼吧 🐟",
    "真的没有啦，别戳了！",
    "再戳我就要给你加一条「早点睡觉」了 😴",
    "ฅ^•ﻌ•^ฅ 云端小猫已替你签收今日份清闲"
)

val REMINDERS_FOOTER_QUIPS: List<String> = listOf(
    "每一条勾选完成，都离早点摸鱼更近一步 🐟",
    "加油！做完这些今天就奖励自己喝杯奶茶 🧋",
    "别光戳底部啦，快去把上面的待办打个勾 ✅",
    "ฅ^•ﻌ•^ฅ 云端小猫正在监督你按时完成任务"
)

val NOTES_EMPTY_QUIPS: List<String> = listOf(
    "左边那么多备忘录，随便翻一张牌子吧 ✨",
    "这里空空如也，像刚整理完的桌面一样干净 🍃",
    "听说连点 3 下空白处的人都很会找彩蛋 👀",
    "ฅ^•ﻌ•^ฅ 喵～今天也要好好记录生活"
)

val NOTES_FOOTER_QUIPS: List<String> = listOf(
    "写下的每一条备忘，都是寄给未来的时光信 ✨",
    "已经到底啦，再往下翻就要碰到云底了 ☁️",
    "听说连点 3 下列表底部的人都很会找彩蛋 👀",
    "ฅ^•ﻌ•^ฅ 喵～云端小猫已妥善保管你的灵感"
)

@Composable
fun EasterEggEmptyText(
    defaultText: String,
    quips: List<String>,
    style: TextStyle,
    color: Color,
    initialTaps: Int = 3,
    nextTaps: Int = 2,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val streak = remember { TapStreakTracker(windowMs = 2_500L) }
    var quipIndex by remember { mutableIntStateOf(-1) }
    var bounceTrigger by remember { mutableIntStateOf(0) }
    val scale by animateFloatAsState(
        targetValue = if (bounceTrigger % 2 == 1) 1.07f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 500f),
        label = "emptyQuipScale"
    )
    LaunchedEffect(bounceTrigger) {
        if (bounceTrigger % 2 == 1) {
            delay(130L)
            bounceTrigger += 1
        }
    }

    val displayText = if (quipIndex in quips.indices) quips[quipIndex] else defaultText

    Text(
        text = displayText,
        style = style,
        color = color,
        textAlign = TextAlign.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                val c = streak.recordTap()
                val threshold = if (quipIndex < 0) initialTaps else nextTaps
                if (c >= threshold) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    quipIndex = if (quipIndex + 1 >= quips.size) -1 else quipIndex + 1
                    bounceTrigger += 1
                    streak.reset()
                }
            }
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

// =================================================================================================
// Easter Egg #5a: Android 5.0 Lollipop Retro Banner (Material 1 switch / rapid style tap)
// =================================================================================================

@Composable
fun Material1LollipopBanner(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(220)),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(240)),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(2.dp),
            color = Color(0xFF3F51B5),
            shadowElevation = 8.dp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF4081))
                )
                Text(
                    text = "🍭 欢迎回到 2014 · Android 5.0 Lollipop!",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

// =================================================================================================
// Easter Egg #5b: Cute Cloud-with-Android-Antennae Badge (5-tap on ThemeLivePreviewCard)
// =================================================================================================

@Composable
fun AndroidCloudMascotBadge(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "androidCloudWiggle")
    val wiggle by infinite.animateFloat(
        initialValue = -7f,
        targetValue = 7f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "antennaWiggle"
    )

    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = 420f)) + fadeIn(tween(180)),
        exit = scaleOut(tween(160)) + fadeOut(tween(160)),
        modifier = modifier
    ) {
        Surface(
            shape = CircleShape,
            color = Color(0xE81C2228),
            shadowElevation = 4.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { rotationZ = wiggle }
                ) {
                    val w = size.width
                    val h = size.height
                    val androidGreen = Color(0xFF3DDC84)
                    // Two Android antennae sprouting from the cloud
                    drawLine(
                        color = androidGreen,
                        start = Offset(w * 0.36f, h * 0.36f),
                        end = Offset(w * 0.22f, h * 0.10f),
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = androidGreen,
                        start = Offset(w * 0.64f, h * 0.36f),
                        end = Offset(w * 0.78f, h * 0.10f),
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    // Plump white cloud body
                    drawCircle(Color.White, radius = w * 0.20f, center = Offset(w * 0.28f, h * 0.64f))
                    drawCircle(Color.White, radius = w * 0.26f, center = Offset(w * 0.50f, h * 0.52f))
                    drawCircle(Color.White, radius = w * 0.19f, center = Offset(w * 0.73f, h * 0.65f))
                    val base = Path().apply {
                        moveTo(w * 0.26f, h * 0.64f)
                        lineTo(w * 0.74f, h * 0.64f)
                        lineTo(w * 0.74f, h * 0.84f)
                        lineTo(w * 0.26f, h * 0.84f)
                        close()
                    }
                    drawPath(base, Color.White)
                    // Two cute dark eyes
                    drawCircle(Color(0xFF1C2228), radius = w * 0.055f, center = Offset(w * 0.42f, h * 0.64f))
                    drawCircle(Color(0xFF1C2228), radius = w * 0.055f, center = Offset(w * 0.58f, h * 0.64f))
                }
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "AClouDroid!",
                    color = Color(0xFF3DDC84),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// =================================================================================================
// Easter Egg #6: About Page Footer ("AClouDroid • CuteCatGYH") — 3-Tap Rotating Toast
// =================================================================================================

val ABOUT_FOOTER_TOAST_MESSAGES: List<String> = listOf(
    "🐱：meow～",
    "🍥",
    "🍭",
    "🥰",
    "🏳️‍⚧️",
    "🐖🐈🦌🐀"
)

@Composable
fun AboutFooterEasterEgg(
    text: String = "AClouDroid • CuteCatGYH",
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptic = LocalHapticFeedback.current
    val streak = remember { TapStreakTracker(windowMs = 2_500L) }
    var toastIndex by remember { mutableIntStateOf(0) }
    var activeToast by remember { mutableStateOf<android.widget.Toast?>(null) }
    var bounceTrigger by remember { mutableIntStateOf(0) }
    val scale by animateFloatAsState(
        targetValue = if (bounceTrigger % 2 == 1) 1.08f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 520f),
        label = "aboutFooterBounce"
    )
    LaunchedEffect(bounceTrigger) {
        if (bounceTrigger % 2 == 1) {
            delay(130L)
            bounceTrigger += 1
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                val c = streak.recordTap()
                if (c >= 3) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val msg = ABOUT_FOOTER_TOAST_MESSAGES[toastIndex % ABOUT_FOOTER_TOAST_MESSAGES.size]
                    toastIndex += 1
                    activeToast?.cancel()
                    activeToast = android.widget.Toast.makeText(
                        context,
                        msg,
                        android.widget.Toast.LENGTH_SHORT
                    ).also { it.show() }
                    bounceTrigger += 1
                    streak.reset()
                } else {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.outline
        )
    }
}
