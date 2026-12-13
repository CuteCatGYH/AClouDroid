package app.acloudroid.qwq.provider

import android.content.ContentResolver
import android.content.Intent
import android.os.Bundle
import android.provider.CloudMediaProviderContract
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class PickerMediaFilter(val sqlCode: String) {
    ALL("ALL"),
    IMAGES("IMAGES"),
    VIDEOS("VIDEOS")
}

internal data class PickerMimeFilter(
    val sqlFilter: PickerMediaFilter,
    val allowAnyImage: Boolean,
    val allowAnyVideo: Boolean,
    val exactTypes: Set<String>
) {
    val isUnfiltered: Boolean
        get() = sqlFilter == PickerMediaFilter.ALL && exactTypes.isEmpty()

    val hasExactConstraints: Boolean
        get() = exactTypes.isNotEmpty()

    fun matches(mimeType: String): Boolean {
        if (isUnfiltered) return true
        val lower = mimeType.lowercase(Locale.ROOT)
        if (allowAnyImage && lower.startsWith("image/")) return true
        if (allowAnyVideo && lower.startsWith("video/")) return true
        return lower in exactTypes
    }

    companion object {
        val ALLOW_ALL = PickerMimeFilter(
            sqlFilter = PickerMediaFilter.ALL,
            allowAnyImage = true,
            allowAnyVideo = true,
            exactTypes = emptySet()
        )
    }
}

data class PickerDateRange(
    val startMs: Long,
    val endMs: Long,
    val displayLabel: String
)

internal sealed interface ParsedPickerSearch {
    data class MediaSetShortcut(val mediaSetId: String) : ParsedPickerSearch
    data class DateQuery(val range: PickerDateRange) : ParsedPickerSearch
    data class TextQuery(val text: String) : ParsedPickerSearch
}

internal sealed interface ResolvedSetTarget {
    data object Favorite : ResolvedSetTarget
    data object Video : ResolvedSetTarget
    data object Live : ResolvedSetTarget
    data class AlbumOrSmart(val albumId: String) : ResolvedSetTarget
    data class Person(val personId: String) : ResolvedSetTarget
    data class Memory(val memoryId: String) : ResolvedSetTarget
    data class DateWindow(val startMs: Long, val endMs: Long) : ResolvedSetTarget
}

/**
 * Pure query-parsing, routing, MIME filtering, and cursor-token utilities for [ICloudMediaProvider].
 * Extracted cleanly so system photo picker behavior can be unit-tested on JVM without Robolectric.
 */
internal object PickerQueryHelper {

    const val CATEGORY_USER_ALBUMS = "cat_icloud_albums"
    const val CATEGORY_PEOPLE_AND_PETS = "cat_icloud_people"

    const val SET_FAVORITE = "__SMART_FAVORITE__"
    const val SET_VIDEO = "__SMART_VIDEO__"
    const val SET_LIVE = "__SMART_LIVE__"
    const val PERSON_PREFIX = "person:"
    const val MEMORY_PREFIX = "memory:"
    const val DATE_PREFIX = "date:"

    private val YEAR_REGEX = Regex("""^(19\d{2}|20\d{2})年?$""")
    private val YEAR_MONTH_REGEX = Regex("""^(19\d{2}|20\d{2})\s*[-/.年]\s*(0?[1-9]|1[0-2])\s*月?$""")
    private val YEAR_MONTH_DAY_REGEX =
        Regex("""^(19\d{2}|20\d{2})\s*[-/.年]\s*(0?[1-9]|1[0-2])\s*[-/.月]\s*(0?[1-9]|[12]\d|3[01])\s*日?$""")

    private val KEYWORD_TO_SET_ID: Map<String, String> = mapOf(
        "收藏" to SET_FAVORITE,
        "已收藏" to SET_FAVORITE,
        "个人收藏" to SET_FAVORITE,
        "favorite" to SET_FAVORITE,
        "favorites" to SET_FAVORITE,
        "视频" to SET_VIDEO,
        "影片" to SET_VIDEO,
        "video" to SET_VIDEO,
        "videos" to SET_VIDEO,
        "实况" to SET_LIVE,
        "实况照片" to SET_LIVE,
        "原况照片" to SET_LIVE,
        "live" to SET_LIVE,
        "live photo" to SET_LIVE,
        "live photos" to SET_LIVE,
        "人像" to "__SMART_DEPTH__",
        "portrait" to "__SMART_DEPTH__",
        "portraits" to "__SMART_DEPTH__",
        "depth" to "__SMART_DEPTH__",
        "截屏" to "__SMART_SCREENSHOT__",
        "截图" to "__SMART_SCREENSHOT__",
        "screenshot" to "__SMART_SCREENSHOT__",
        "screenshots" to "__SMART_SCREENSHOT__",
        "全景" to "__SMART_PANORAMA__",
        "全景照片" to "__SMART_PANORAMA__",
        "panorama" to "__SMART_PANORAMA__",
        "panoramas" to "__SMART_PANORAMA__",
        "慢动作" to "__SMART_SLOMO__",
        "慢動作" to "__SMART_SLOMO__",
        "slomo" to "__SMART_SLOMO__",
        "slo-mo" to "__SMART_SLOMO__",
        "延时" to "__SMART_TIMELAPSE__",
        "延时摄影" to "__SMART_TIMELAPSE__",
        "縮時攝影" to "__SMART_TIMELAPSE__",
        "timelapse" to "__SMART_TIMELAPSE__",
        "time-lapse" to "__SMART_TIMELAPSE__"
    )

    fun personSetId(personId: String): String = "$PERSON_PREFIX$personId"

    fun memorySetId(memoryId: String): String = "$MEMORY_PREFIX$memoryId"

    fun dateSetId(startMs: Long, endMs: Long): String = "$DATE_PREFIX$startMs:$endMs"

    fun resolveSetTarget(id: String): ResolvedSetTarget = when {
        id == SET_FAVORITE -> ResolvedSetTarget.Favorite
        id == SET_VIDEO -> ResolvedSetTarget.Video
        id == SET_LIVE -> ResolvedSetTarget.Live
        id.startsWith(PERSON_PREFIX) -> ResolvedSetTarget.Person(id.removePrefix(PERSON_PREFIX))
        id.startsWith(MEMORY_PREFIX) -> ResolvedSetTarget.Memory(id.removePrefix(MEMORY_PREFIX))
        id.startsWith(DATE_PREFIX) -> {
            val parts = id.removePrefix(DATE_PREFIX).split(':')
            val s = parts.getOrNull(0)?.toLongOrNull() ?: 0L
            val e = parts.getOrNull(1)?.toLongOrNull() ?: 0L
            ResolvedSetTarget.DateWindow(s, e)
        }
        else -> ResolvedSetTarget.AlbumOrSmart(id)
    }

    fun parseMimeFilter(rawTypes: Array<String>?): PickerMimeFilter {
        if (rawTypes == null || rawTypes.isEmpty()) return PickerMimeFilter.ALLOW_ALL
        val normalized = rawTypes.mapNotNull { it.trim().lowercase(Locale.ROOT).takeIf { s -> s.isNotEmpty() } }
        if (normalized.isEmpty() || normalized.any { it == "*/*" }) return PickerMimeFilter.ALLOW_ALL

        var anyImage = false
        var anyVideo = false
        val exact = linkedSetOf<String>()
        var sawImageSubtype = false
        var sawVideoSubtype = false

        for (mime in normalized) {
            when {
                mime == "image/*" -> anyImage = true
                mime == "video/*" -> anyVideo = true
                mime.startsWith("image/") -> {
                    sawImageSubtype = true
                    exact += mime
                }
                mime.startsWith("video/") -> {
                    sawVideoSubtype = true
                    exact += mime
                }
                else -> exact += mime
            }
        }

        val wantsImage = anyImage || sawImageSubtype
        val wantsVideo = anyVideo || sawVideoSubtype
        val sqlFilter = when {
            wantsImage && !wantsVideo -> PickerMediaFilter.IMAGES
            wantsVideo && !wantsImage -> PickerMediaFilter.VIDEOS
            else -> PickerMediaFilter.ALL
        }
        val filteredExact = exact.filterNot {
            (anyImage && it.startsWith("image/")) || (anyVideo && it.startsWith("video/"))
        }.toSet()
        return PickerMimeFilter(
            sqlFilter = sqlFilter,
            allowAnyImage = anyImage,
            allowAnyVideo = anyVideo,
            exactTypes = filteredExact
        )
    }

    fun parseDateRange(rawQuery: String, zoneId: ZoneId = ZoneId.systemDefault()): PickerDateRange? {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return null

        YEAR_MONTH_DAY_REGEX.matchEntire(trimmed)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val d = m.groupValues[3].toIntOrNull() ?: return null
            val date = runCatching { LocalDate.of(y, mo, d) }.getOrNull() ?: return null
            val startMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val endMs = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            return PickerDateRange(
                startMs = startMs,
                endMs = endMs,
                displayLabel = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
            )
        }

        YEAR_MONTH_REGEX.matchEntire(trimmed)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val mo = m.groupValues[2].toIntOrNull() ?: return null
            val start = runCatching { LocalDate.of(y, mo, 1) }.getOrNull() ?: return null
            val startMs = start.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val endMs = start.plusMonths(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            return PickerDateRange(
                startMs = startMs,
                endMs = endMs,
                displayLabel = String.format(Locale.ROOT, "%04d-%02d", y, mo)
            )
        }

        YEAR_REGEX.matchEntire(trimmed)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val start = LocalDate.of(y, 1, 1)
            val startMs = start.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val endMs = start.plusYears(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            return PickerDateRange(
                startMs = startMs,
                endMs = endMs,
                displayLabel = y.toString()
            )
        }

        return null
    }

    fun parseSearchQuery(rawQuery: String, zoneId: ZoneId = ZoneId.systemDefault()): ParsedPickerSearch {
        val trimmed = rawQuery.trim()
        val keyMatch = KEYWORD_TO_SET_ID[trimmed.lowercase(Locale.ROOT)]
        if (keyMatch != null) {
            return ParsedPickerSearch.MediaSetShortcut(keyMatch)
        }
        val dateRange = parseDateRange(trimmed, zoneId)
        if (dateRange != null) {
            return ParsedPickerSearch.DateQuery(dateRange)
        }
        return ParsedPickerSearch.TextQuery(trimmed)
    }

    fun encodeKeysetToken(assetDate: Long, id: String): String = "$assetDate:$id"

    fun parseKeysetToken(token: String?): Pair<Long, String>? {
        if (token.isNullOrBlank()) return null
        val sep = token.indexOf(':')
        if (sep <= 0 || sep == token.length - 1) return null
        val date = token.substring(0, sep).toLongOrNull() ?: return null
        val id = token.substring(sep + 1)
        return date to id
    }

    fun encodeOffsetToken(offset: Int): String = "offset:$offset"

    fun parseOffsetToken(token: String?): Int {
        if (token.isNullOrBlank()) return 0
        val value = if (token.startsWith("offset:")) token.removePrefix("offset:") else token
        return (value.toIntOrNull() ?: 0).coerceAtLeast(0)
    }

    fun buildCursorExtras(
        collectionId: String,
        nextPageToken: String? = null,
        incomingExtras: Bundle? = null,
        honorAlbumId: Boolean = false,
        honorMimeTypes: Boolean = false,
        honorSortOrder: Boolean = false
    ): Bundle = Bundle().apply {
        putString(CloudMediaProviderContract.EXTRA_MEDIA_COLLECTION_ID, collectionId)
        if (!nextPageToken.isNullOrBlank()) {
            putString(CloudMediaProviderContract.EXTRA_PAGE_TOKEN, nextPageToken)
        }
        if (incomingExtras != null) {
            val honored = buildList {
                if (incomingExtras.containsKey(CloudMediaProviderContract.EXTRA_PAGE_SIZE)) {
                    add(CloudMediaProviderContract.EXTRA_PAGE_SIZE)
                }
                if (incomingExtras.containsKey(CloudMediaProviderContract.EXTRA_PAGE_TOKEN)) {
                    add(CloudMediaProviderContract.EXTRA_PAGE_TOKEN)
                }
                if (honorAlbumId && incomingExtras.containsKey(CloudMediaProviderContract.EXTRA_ALBUM_ID)) {
                    add(CloudMediaProviderContract.EXTRA_ALBUM_ID)
                }
                if (honorMimeTypes && incomingExtras.containsKey(Intent.EXTRA_MIME_TYPES)) {
                    add(Intent.EXTRA_MIME_TYPES)
                }
                if (honorSortOrder && incomingExtras.containsKey(CloudMediaProviderContract.EXTRA_SORT_ORDER)) {
                    add(CloudMediaProviderContract.EXTRA_SORT_ORDER)
                }
            }
            if (honored.isNotEmpty()) {
                putStringArray(ContentResolver.EXTRA_HONORED_ARGS, honored.toTypedArray())
            }
        }
    }
}
