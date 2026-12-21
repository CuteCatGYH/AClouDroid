package app.acloudroid.qwq.feature.photos.ui

import app.acloudroid.qwq.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import app.acloudroid.qwq.di.rememberAppContainer
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageModel
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoGridItem(
    photo: PhotoAssetEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    imageLoader: ImageLoader? = null,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    /**
     * When true (during a programmatic year/month jump scroll animation), uncached thumbnails stay
     * on the Monet placeholder color instead of firing Coil/network/decode work for intermediate
     * months being scrolled past. Already-cached cells in RAM stay visible with zero flicker.
     */
    suppressImageLoad: Boolean = false,
    /**
     * Reports this cell's layout coordinates, so the viewer can open from exactly where the
     * thumbnail is and close back into it.
     */
    onBoundsChanged: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit = {}
) {
    val context = LocalContext.current
    val resolvedImageLoader = imageLoader ?: ICloudImageLoaderFactory.get(context, rememberAppContainer())
    val shouldRenderImage = !suppressImageLoad || androidx.compose.runtime.remember(photo.id, suppressImageLoad) {
        ICloudImageLoaderFactory.hasCachedThumb(photo.id)
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .padding(1.dp)
            // Use onPlaced instead of onGloballyPositioned: ThumbnailBoundsTracker stores the live
            // LayoutCoordinates reference, so onPlaced captures it once on layout without forcing a
            // full global coordinates traversal on every cell on every scroll frame.
            .onPlaced { coords ->
                onBoundsChanged(coords)
            }
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            )
            // Collapse inner image/badge semantics into one leaf node per grid cell so
            // getAllUncoveredSemanticsNodesToIntObjectMap doesn't traverse 80+ child nodes per scroll frame.
            .clearAndSetSemantics {
                contentDescription = photo.filename
                role = Role.Button
                onClick {
                    onClick()
                    true
                }
            }
    ) {
        if (shouldRenderImage) {
            val hasUrl = !photo.thumbUrl.isNullOrBlank() ||
                !photo.medUrl.isNullOrBlank() ||
                !photo.originalUrl.isNullOrBlank()
            // Key on stable identity + sessionGeneration rather than volatile urlFetchedAt/thumbUrl
            // strings: ICloudPhotoInterceptor reads fresh URLs straight from memoryUrlCache, so a
            // deferred DB flush must not rebuild and re-dispatch Coil requests for visible cells.
            val model = androidx.compose.runtime.remember(
                photo.id,
                photo.masterId,
                hasUrl,
                photo.sessionGeneration
            ) {
                ICloudImageModel.fromEntity(photo, ICloudImageModel.Quality.THUMB)
            }
            val imageRequest = androidx.compose.runtime.remember(model, context) {
                ImageRequest.Builder(context)
                    .data(model)
                    // Disable per-cell crossfade in the scrolling grid so fast flings don't animate
                    // 20-30 overlapping CrossfadeDrawables simultaneously on every frame.
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                imageLoader = resolvedImageLoader,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isSelected) {
                            Modifier
                                .padding(4.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                        } else {
                            Modifier
                        }
                    )
            )
        }

        if (selectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary
                        else Color.Black.copy(alpha = 0.42f)
                    )
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        // Video Duration Indicator
        if (photo.mediaType == "VIDEO" || photo.duration > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                androidx.compose.foundation.layout.Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.photo_cd_video),
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = formatDuration(photo.duration),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Live Photo Badge
        if (photo.mediaType == "LIVE_PHOTO" || (photo.mediaType != "VIDEO" && !photo.videoComplUrl.isNullOrBlank())) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "LIVE",
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Favorite Indicator
        if (photo.isFavorite) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = stringResource(R.string.photo_cd_favorite),
                tint = Color(0xFFFF5252),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .size(16.dp)
            )
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = ((durationMs + 500L) / 1000L).coerceAtLeast(1L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    val secStr = if (seconds < 10L) "0$seconds" else seconds.toString()
    return if (hours > 0L) {
        val minStr = if (minutes < 10L) "0$minutes" else minutes.toString()
        "$hours:$minStr:$secStr"
    } else {
        "$minutes:$secStr"
    }
}
