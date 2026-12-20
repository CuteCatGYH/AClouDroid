package app.acloudroid.qwq.feature.photos.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.photos.data.MonthBucketing
import app.acloudroid.qwq.feature.photos.data.ScanProgress
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppLinearProgressIndicator
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Scanning indicator for the gallery (P2-016).
 */
@Composable
fun ScanProgressBar(
    progress: ScanProgress,
    modifier: Modifier = Modifier
) {
    val style = LocalUiStyle.current
    val isMiuix = style == UiStyle.MIUIX || style == UiStyle.ONE_UI
    AnimatedVisibility(
        visible = progress.isScanning || progress.isCachingCovers || progress.isIndexingLocations,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val bannerContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isMiuix) 14.dp else 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val indeterminate = progress.isCachingCovers || progress.isIndexingLocations || progress.estimatedTotal <= 0
                    if (indeterminate) {
                        if (isMiuix) {
                            AppCircularProgressIndicator(size = 14.dp)
                        } else {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    Text(
                        text = when {
                            progress.isCachingCovers -> stringResource(R.string.scan_progress_caching)
                            progress.isIndexingLocations -> stringResource(R.string.scan_progress_indexing_locations)
                            else -> progressText(progress)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isMiuix) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                    )
                }

                val fraction = progress.fraction
                if (fraction != null && !progress.isCachingCovers && !progress.isIndexingLocations) {
                    if (isMiuix) {
                        AppLinearProgressIndicator(
                            progress = fraction,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        if (isMiuix) {
            AppGroupedCard(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                bannerContent()
            }
        } else {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                bannerContent()
            }
        }
    }
}

@Composable
private fun progressText(progress: ScanProgress): String {
    val context = LocalContext.current
    val position = if (progress.estimatedTotal > 0) {
        stringResource(R.string.scan_progress_items, formatCount(progress.scanned), formatCount(progress.estimatedTotal))
    } else {
        stringResource(R.string.scan_progress_scanned, formatCount(progress.scanned))
    }
    val month = if (progress.currentYearMonth > 0) {
        " · ${MonthBucketing.labelOf(context, progress.currentYearMonth)}"
    } else {
        ""
    }
    return position + month
}

private fun formatCount(value: Int): String = "%,d".format(value)
