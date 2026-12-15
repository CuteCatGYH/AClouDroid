package app.acloudroid.qwq.provider

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.provider.CloudMediaProvider
import android.provider.CloudMediaProviderContract
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import app.acloudroid.qwq.BuildConfig
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.photos.data.MediaStoreDownloader
import app.acloudroid.qwq.feature.photos.data.PhotoDatabase
import app.acloudroid.qwq.feature.photos.data.SmartAlbumType
import app.acloudroid.qwq.feature.photos.data.db.PickerAlbumRow
import app.acloudroid.qwq.feature.photos.data.db.PickerMemoryRow
import app.acloudroid.qwq.feature.photos.data.db.PickerPersonRow
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageModel
import app.acloudroid.qwq.util.AppleUrlPolicy
import app.acloudroid.qwq.util.SafeFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * System Cloud Media Provider implementation for Android 13+ (API 33).
 *
 * Exposes synced iCloud photos and videos to the Android Photo Picker (ACTION_PICK_IMAGES).
 * Correctly serves thumbnail previews (onOpenPreview) and full-size media (onOpenMedia).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class ICloudMediaProvider : CloudMediaProvider() {

    private val container by lazy {
        (context?.applicationContext as? IClouDroidApp)?.container
    }

    override fun onCreate(): Boolean {
        return true
    }

    private fun currentSyncGeneration(): Long {
        val sessionGeneration = (container?.sessionManager?.getSessionGeneration()?.toLong() ?: 0L)
            .coerceAtLeast(0L)
        val pickerRevision = (container?.appSettings?.getPickerCollectionRevision() ?: 0L)
            .coerceAtLeast(0L)
        return (sessionGeneration + 1L) * 1_000_000L + SCHEMA_VERSION * 10_000L + (pickerRevision % 10_000L)
    }

    private fun supportsCapabilitiesApi(): Boolean =
        Build.VERSION.SDK_INT >= 36 ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 16)

    private fun supportsAlbumsAsCategoryApi(): Boolean =
        Build.VERSION.SDK_INT >= 37 ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 19)

    @RequiresExtension(extension = Build.VERSION_CODES.R, version = 19)
    private object PickerAlbumsAsCategoryCompat {
        fun enable(builder: CloudMediaProviderContract.Capabilities.Builder) {
            builder.setAlbumsAsCategoryEnabled(true)
        }
    }

    @RequiresExtension(extension = Build.VERSION_CODES.R, version = 16)
    private object PickerCapabilitiesCompat {
        fun build(includeAlbumsAsCategory: Boolean): CloudMediaProviderContract.Capabilities {
            val builder = CloudMediaProviderContract.Capabilities.Builder()
                .setMediaCategoriesEnabled(true)
                .setSearchEnabled(true)
            if (includeAlbumsAsCategory) {
                try {
                    PickerAlbumsAsCategoryCompat.enable(builder)
                } catch (_: LinkageError) {
                    // Android 16 / R Ext < 19 marks setAlbumsAsCategoryEnabled as blocked hidden API;
                    // fall back cleanly to onQueryAlbums() without crashing the provider process.
                }
            }
            return builder.build()
        }
    }

    @RequiresExtension(extension = Build.VERSION_CODES.R, version = 16)
    override fun onGetCapabilities(): CloudMediaProviderContract.Capabilities {
        if (!supportsCapabilitiesApi()) {
            return super.onGetCapabilities()
        }
        return try {
            PickerCapabilitiesCompat.build(supportsAlbumsAsCategoryApi())
        } catch (_: LinkageError) {
            super.onGetCapabilities()
        }
    }

    override fun onGetMediaCollectionInfo(extras: Bundle): Bundle {
        val bundle = Bundle()
        val generation = currentSyncGeneration()

        bundle.putString(
            CloudMediaProviderContract.MediaCollectionInfo.MEDIA_COLLECTION_ID,
            COLLECTION_ID
        )
        bundle.putLong(
            CloudMediaProviderContract.MediaCollectionInfo.LAST_MEDIA_SYNC_GENERATION,
            generation
        )
        bundle.putString(
            CloudMediaProviderContract.MediaCollectionInfo.ACCOUNT_NAME,
            "iCloud"
        )
        return bundle
    }

    override fun onQueryMedia(extras: Bundle): Cursor {
        val albumId = extras.getString(CloudMediaProviderContract.EXTRA_ALBUM_ID)?.takeIf { it.isNotBlank() }
        val mimeFilter = PickerQueryHelper.parseMimeFilter(extras.getStringArray(Intent.EXTRA_MIME_TYPES))
        val target = albumId?.let { PickerQueryHelper.resolveSetTarget(it) }
        return buildMediaCursor(
            extras = extras,
            mimeFilter = mimeFilter,
            honorAlbumId = albumId != null,
            signal = null
        ) { db, limit, rawToken ->
            val keyset = PickerQueryHelper.parseKeysetToken(rawToken)
            val legacyOffset = if (albumId == null && mimeFilter.isUnfiltered && keyset == null) {
                rawToken?.toIntOrNull()
            } else {
                null
            }
            if (target != null) {
                queryTargetMediaPage(db, target, mimeFilter, limit, keyset)
            } else {
                val dao = db.photoDao()
                if (rawToken == null && dao.hasDuplicateMasterRows()) {
                    val purged = dao.deleteDuplicateMasterRows()
                    if (purged > 0) {
                        Log.i(TAG, "onQueryMedia swept $purged duplicate masterId rows")
                    }
                }
                when {
                    legacyOffset != null -> dao.getMediaPage(limit, legacyOffset)
                    else -> scanMatchingMediaPage(mimeFilter, limit, keyset) { batchLimit, after ->
                        if (after == null) {
                            dao.getPickerMediaFirst(mimeFilter.sqlFilter.sqlCode, 0, 0, batchLimit)
                        } else {
                            dao.getPickerMediaAfter(
                                mimeFilter.sqlFilter.sqlCode, 0, 0, after.first, after.second, batchLimit
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onQueryAlbums(extras: Bundle): Cursor {
        val columns = arrayOf(
            CloudMediaProviderContract.AlbumColumns.ID,
            CloudMediaProviderContract.AlbumColumns.DISPLAY_NAME,
            CloudMediaProviderContract.AlbumColumns.DATE_TAKEN_MILLIS,
            CloudMediaProviderContract.AlbumColumns.MEDIA_COVER_ID,
            CloudMediaProviderContract.AlbumColumns.MEDIA_COUNT
        )
        val cursor = MatrixCursor(columns)
        val db = container?.photoDatabase
        if (db == null) {
            cursor.extras = PickerQueryHelper.buildCursorExtras(COLLECTION_ID, incomingExtras = extras)
            return cursor
        }

        val mimeFilter = PickerQueryHelper.parseMimeFilter(extras.getStringArray(Intent.EXTRA_MIME_TYPES))
        val pageSize = extras.getInt(CloudMediaProviderContract.EXTRA_PAGE_SIZE, DEFAULT_PAGE_SIZE)
            .coerceIn(1, MAX_PAGE_SIZE)
        val offset = PickerQueryHelper.parseOffsetToken(
            extras.getString(CloudMediaProviderContract.EXTRA_PAGE_TOKEN)
        )

        var nextToken: String? = null
        val startMs = System.currentTimeMillis()
        runBlocking {
            try {
                val albums = loadAvailableAlbumsCached(db, mimeFilter)
                val slice = albums.drop(offset).take(pageSize)
                for (album in slice) {
                    cursor.addRow(
                        arrayOf<Any?>(
                            album.id,
                            album.displayName,
                            album.latestAssetDate,
                            album.coverAssetId,
                            album.mediaCount.toLong()
                        )
                    )
                }
                if (slice.size == pageSize && offset + slice.size < albums.size) {
                    nextToken = PickerQueryHelper.encodeOffsetToken(offset + slice.size)
                }
                Log.d(
                    TAG,
                    "onQueryAlbums offset=$offset total=${albums.size} returned=${slice.size} elapsed=${System.currentTimeMillis() - startMs}ms"
                )
            } catch (e: Exception) {
                Log.e(TAG, "onQueryAlbums error", e)
            }
        }
        cursor.extras = PickerQueryHelper.buildCursorExtras(
            collectionId = COLLECTION_ID,
            nextPageToken = nextToken,
            incomingExtras = extras,
            honorMimeTypes = true
        )
        return cursor
    }

    @RequiresExtension(extension = Build.VERSION_CODES.R, version = 16)
    override fun onQueryMediaCategories(
        parentCategoryId: String?,
        extras: Bundle,
        cancellationSignal: CancellationSignal?
    ): Cursor {
        cancellationSignal?.throwIfCanceled()
        val columns = arrayOf(
            CloudMediaProviderContract.MediaCategoryColumns.ID,
            CloudMediaProviderContract.MediaCategoryColumns.DISPLAY_NAME,
            CloudMediaProviderContract.MediaCategoryColumns.MEDIA_CATEGORY_TYPE,
            CloudMediaProviderContract.MediaCategoryColumns.MEDIA_COVER_ID1,
            CloudMediaProviderContract.MediaCategoryColumns.MEDIA_COVER_ID2,
            CloudMediaProviderContract.MediaCategoryColumns.MEDIA_COVER_ID3,
            CloudMediaProviderContract.MediaCategoryColumns.MEDIA_COVER_ID4
        )
        val cursor = MatrixCursor(columns)
        val db = container?.photoDatabase
        val ctx = context
        if (db == null || ctx == null || !parentCategoryId.isNullOrBlank()) {
            cursor.extras = PickerQueryHelper.buildCursorExtras(COLLECTION_ID, incomingExtras = extras)
            return cursor
        }

        val mimeFilter = PickerQueryHelper.parseMimeFilter(extras.getStringArray(Intent.EXTRA_MIME_TYPES))
        runBlocking {
            try {
                cancellationSignal?.throwIfCanceled()
                val startMs = System.currentTimeMillis()
                val albums = loadAvailableAlbumsCached(db, mimeFilter)
                if (albums.isNotEmpty()) {
                    val covers = albums.mapNotNull { it.coverAssetId }.distinct().take(4)
                    cursor.addRow(
                        arrayOf<Any?>(
                            PickerQueryHelper.CATEGORY_USER_ALBUMS,
                            ctx.getString(R.string.picker_category_icloud_albums),
                            CloudMediaProviderContract.MEDIA_CATEGORY_TYPE_USER_ALBUMS,
                            covers.getOrNull(0),
                            covers.getOrNull(1),
                            covers.getOrNull(2),
                            covers.getOrNull(3)
                        )
                    )
                }

                val people = loadPeopleCached(db)
                if (people.isNotEmpty() && mimeFilter.sqlFilter != PickerMediaFilter.VIDEOS) {
                    val covers = people.mapNotNull { it.coverAssetId }.distinct().take(4)
                    cursor.addRow(
                        arrayOf<Any?>(
                            PickerQueryHelper.CATEGORY_PEOPLE_AND_PETS,
                            ctx.getString(R.string.picker_category_people_and_pets),
                            CloudMediaProviderContract.MEDIA_CATEGORY_TYPE_PEOPLE_AND_PETS,
                            covers.getOrNull(0),
                            covers.getOrNull(1),
                            covers.getOrNull(2),
                            covers.getOrNull(3)
                        )
                    )
                }
                Log.d(
                    TAG,
                    "onQueryMediaCategories albums=${albums.size} people=${people.size} elapsed=${System.currentTimeMillis() - startMs}ms"
                )
            } catch (e: Exception) {
                if (e is android.os.OperationCanceledException) throw e
                Log.e(TAG, "onQueryMediaCategories error", e)
            }
        }
        cursor.extras = PickerQueryHelper.buildCursorExtras(
            collectionId = COLLECTION_ID,
            incomingExtras = extras,
            honorMimeTypes = true
        )
        return cursor
    }

    @RequiresExtension(extension = Build.VERSION_CODES.R, version = 16)
    override fun onQueryMediaSets(
        mediaCategoryId: String,
        extras: Bundle,
        cancellationSignal: CancellationSignal?
    ): Cursor {
        cancellationSignal?.throwIfCanceled()
        val columns = arrayOf(
            CloudMediaProviderContract.MediaSetColumns.ID,
            CloudMediaProviderContract.MediaSetColumns.DISPLAY_NAME,
            CloudMediaProviderContract.MediaSetColumns.MEDIA_COUNT,
            CloudMediaProviderContract.MediaSetColumns.MEDIA_COVER_ID
        )
        val cursor = MatrixCursor(columns)
        val db = container?.photoDatabase
        if (db == null) {
            cursor.extras = PickerQueryHelper.buildCursorExtras(COLLECTION_ID, incomingExtras = extras)
            return cursor
        }

        val mimeFilter = PickerQueryHelper.parseMimeFilter(extras.getStringArray(Intent.EXTRA_MIME_TYPES))
        val pageSize = extras.getInt(CloudMediaProviderContract.EXTRA_PAGE_SIZE, DEFAULT_PAGE_SIZE)
            .coerceIn(1, MAX_PAGE_SIZE)
        val offset = PickerQueryHelper.parseOffsetToken(
            extras.getString(CloudMediaProviderContract.EXTRA_PAGE_TOKEN)
        )

        var nextToken: String? = null
        runBlocking {
            try {
                cancellationSignal?.throwIfCanceled()
                when (mediaCategoryId) {
                    PickerQueryHelper.CATEGORY_USER_ALBUMS -> {
                        val albums = loadAvailableAlbumsCached(db, mimeFilter)
                        val slice = albums.drop(offset).take(pageSize)
                        for (album in slice) {
                            cursor.addRow(
                                arrayOf<Any?>(
                                    album.id,
                                    album.displayName,
                                    album.mediaCount.toLong(),
                                    album.coverAssetId
                                )
                            )
                        }
                        if (slice.size == pageSize && offset + slice.size < albums.size) {
                            nextToken = PickerQueryHelper.encodeOffsetToken(offset + slice.size)
                        }
                    }

                    PickerQueryHelper.CATEGORY_PEOPLE_AND_PETS -> {
                        val people = if (mimeFilter.sqlFilter == PickerMediaFilter.VIDEOS) {
                            emptyList()
                        } else {
                            loadPeopleCached(db)
                        }
                        val slice = people.drop(offset).take(pageSize)
                        for (person in slice) {
                            cursor.addRow(
                                arrayOf<Any?>(
                                    PickerQueryHelper.personSetId(person.id),
                                    personDisplayLabel(person),
                                    person.mediaCount.toLong(),
                                    person.coverAssetId
                                )
                            )
                        }
                        if (slice.size == pageSize && offset + slice.size < people.size) {
                            nextToken = PickerQueryHelper.encodeOffsetToken(offset + slice.size)
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is android.os.OperationCanceledException) throw e
                Log.e(TAG, "onQueryMediaSets($mediaCategoryId) error", e)
            }
        }
        cursor.extras = PickerQueryHelper.buildCursorExtras(
            collectionId = COLLECTION_ID,
            nextPageToken = nextToken,
            incomingExtras = extras,
            honorMimeTypes = true
        )
        return cursor
    }

    @RequiresExtension(extension = Build.VERSION_CODES.R, version = 16)
    override fun onQueryMediaInMediaSet(
        mediaSetId: String,
        extras: Bundle,
        cancellationSignal: CancellationSignal?
    ): Cursor {
        cancellationSignal?.throwIfCanceled()
        val mimeFilter = PickerQueryHelper.parseMimeFilter(extras.getStringArray(Intent.EXTRA_MIME_TYPES))
        val target = PickerQueryHelper.resolveSetTarget(mediaSetId)
        return buildMediaCursor(
            extras = extras,
            mimeFilter = mimeFilter,
            honorAlbumId = false,
            signal = cancellationSignal
        ) { db, limit, rawToken ->
            val keyset = PickerQueryHelper.parseKeysetToken(rawToken)
            queryTargetMediaPage(db, target, mimeFilter, limit, keyset)
        }
    }

    @RequiresExtension(extension = Build.VERSION_CODES.R, version = 16)
    override fun onQuerySearchSuggestions(
        prefixText: String,
        extras: Bundle,
        cancellationSignal: CancellationSignal?
    ): Cursor {
        cancellationSignal?.throwIfCanceled()
        val columns = arrayOf(
            CloudMediaProviderContract.SearchSuggestionColumns.MEDIA_SET_ID,
            CloudMediaProviderContract.SearchSuggestionColumns.DISPLAY_TEXT,
            CloudMediaProviderContract.SearchSuggestionColumns.TYPE,
            CloudMediaProviderContract.SearchSuggestionColumns.MEDIA_COVER_ID
        )
        val cursor = MatrixCursor(columns)
        val db = container?.photoDatabase
        if (db == null) {
            cursor.extras = PickerQueryHelper.buildCursorExtras(COLLECTION_ID, incomingExtras = extras)
            return cursor
        }

        val q = prefixText.trim()
        val mimeFilter = PickerQueryHelper.parseMimeFilter(extras.getStringArray(Intent.EXTRA_MIME_TYPES))
        val maxSuggestions = 12
        val startMs = System.currentTimeMillis()
        runBlocking {
            try {
                cancellationSignal?.throwIfCanceled()
                var added = 0
                val seenLabels = HashSet<String>()

                if (q.isNotEmpty()) {
                    val dateRange = PickerQueryHelper.parseDateRange(q)
                    if (dateRange != null) {
                        val cover = db.photoDao().getNewestAssetInDateRange(dateRange.startMs, dateRange.endMs)
                        if (cover != null && seenLabels.add("date:${dateRange.displayLabel.lowercase()}")) {
                            cursor.addRow(
                                arrayOf<Any?>(
                                    PickerQueryHelper.dateSetId(dateRange.startMs, dateRange.endMs),
                                    dateRange.displayLabel,
                                    CloudMediaProviderContract.SEARCH_SUGGESTION_DATE,
                                    cover.id
                                )
                            )
                            added++
                        }
                    }
                }

                val albums = loadAvailableAlbumsCached(db, mimeFilter)
                val matchingAlbums = if (q.isEmpty()) {
                    albums.take(4)
                } else {
                    albums.filter { it.displayName.contains(q, ignoreCase = true) }.take(5)
                }
                for (album in matchingAlbums) {
                    if (added >= maxSuggestions) break
                    if (!seenLabels.add("text:${album.displayName.trim().lowercase()}")) continue
                    cursor.addRow(
                        arrayOf<Any?>(
                            album.id,
                            album.displayName,
                            CloudMediaProviderContract.SEARCH_SUGGESTION_ALBUM,
                            album.coverAssetId
                        )
                    )
                    added++
                }

                if (added < maxSuggestions && mimeFilter.sqlFilter != PickerMediaFilter.VIDEOS) {
                    val people = loadPeopleCached(db)
                    val matchingPeople = if (q.isEmpty()) {
                        people.take(3)
                    } else {
                        people.filter { it.displayName.contains(q, ignoreCase = true) }.take(4)
                    }
                    for (person in matchingPeople) {
                        if (added >= maxSuggestions) break
                        val label = personDisplayLabel(person)
                        if (!seenLabels.add("face:${label.trim().lowercase()}")) continue
                        cursor.addRow(
                            arrayOf<Any?>(
                                PickerQueryHelper.personSetId(person.id),
                                label,
                                CloudMediaProviderContract.SEARCH_SUGGESTION_FACE,
                                person.coverAssetId
                            )
                        )
                        added++
                    }
                }

                if (added < maxSuggestions) {
                    val memLimit = (maxSuggestions - added).coerceAtLeast(1)
                    val memories = loadMemoriesCached(db)
                    val matchingMemories = if (q.isEmpty()) {
                        memories.take(memLimit)
                    } else {
                        memories.filter { it.displayName.contains(q, ignoreCase = true) }.take(memLimit)
                    }
                    for (mem in matchingMemories) {
                        if (added >= maxSuggestions) break
                        if (!seenLabels.add("text:${mem.displayName.trim().lowercase()}")) continue
                        cursor.addRow(
                            arrayOf<Any?>(
                                PickerQueryHelper.memorySetId(mem.id),
                                mem.displayName,
                                CloudMediaProviderContract.SEARCH_SUGGESTION_ALBUM,
                                mem.coverAssetId
                            )
                        )
                        added++
                    }
                }
                Log.d(
                    TAG,
                    "onQuerySearchSuggestions q='$q' count=$added elapsed=${System.currentTimeMillis() - startMs}ms"
                )
            } catch (e: Exception) {
                if (e is android.os.OperationCanceledException) throw e
                Log.e(TAG, "onQuerySearchSuggestions error", e)
            }
        }
        cursor.extras = PickerQueryHelper.buildCursorExtras(
            collectionId = COLLECTION_ID,
            incomingExtras = extras,
            honorMimeTypes = true
        )
        return cursor
    }

    @RequiresExtension(extension = Build.VERSION_CODES.R, version = 16)
    override fun onSearchMedia(
        suggestedMediaSetId: String,
        fallbackSearchText: String?,
        extras: Bundle,
        cancellationSignal: CancellationSignal?
    ): Cursor {
        cancellationSignal?.throwIfCanceled()
        if (suggestedMediaSetId.isNotBlank()) {
            val mimeFilter = PickerQueryHelper.parseMimeFilter(extras.getStringArray(Intent.EXTRA_MIME_TYPES))
            val target = PickerQueryHelper.resolveSetTarget(suggestedMediaSetId)
            return buildMediaCursor(
                extras = extras,
                mimeFilter = mimeFilter,
                honorAlbumId = false,
                signal = cancellationSignal
            ) { db, limit, rawToken ->
                queryTargetMediaPage(db, target, mimeFilter, limit, PickerQueryHelper.parseKeysetToken(rawToken))
            }
        }
        return onSearchMedia(fallbackSearchText.orEmpty(), extras, cancellationSignal)
    }

    @RequiresExtension(extension = Build.VERSION_CODES.R, version = 16)
    override fun onSearchMedia(
        searchText: String,
        extras: Bundle,
        cancellationSignal: CancellationSignal?
    ): Cursor {
        cancellationSignal?.throwIfCanceled()
        val mimeFilter = PickerQueryHelper.parseMimeFilter(extras.getStringArray(Intent.EXTRA_MIME_TYPES))
        return buildMediaCursor(
            extras = extras,
            mimeFilter = mimeFilter,
            honorAlbumId = false,
            signal = cancellationSignal
        ) { db, limit, rawToken ->
            val keyset = PickerQueryHelper.parseKeysetToken(rawToken)
            when (val parsed = PickerQueryHelper.parseSearchQuery(searchText)) {
                is ParsedPickerSearch.MediaSetShortcut -> {
                    queryTargetMediaPage(
                        db,
                        PickerQueryHelper.resolveSetTarget(parsed.mediaSetId),
                        mimeFilter,
                        limit,
                        keyset
                    )
                }

                is ParsedPickerSearch.DateQuery -> {
                    val dao = db.photoDao()
                    scanMatchingMediaPage(mimeFilter, limit, keyset) { batchLimit, after ->
                        if (after == null) {
                            dao.getPickerMediaInDateRangeFirst(
                                mimeFilter.sqlFilter.sqlCode,
                                parsed.range.startMs,
                                parsed.range.endMs,
                                batchLimit
                            )
                        } else {
                            dao.getPickerMediaInDateRangeAfter(
                                mimeFilter.sqlFilter.sqlCode,
                                parsed.range.startMs,
                                parsed.range.endMs,
                                after.first,
                                after.second,
                                batchLimit
                            )
                        }
                    }
                }

                is ParsedPickerSearch.TextQuery -> {
                    if (parsed.text.isEmpty()) {
                        ScanResult(emptyList(), null)
                    } else {
                        val dao = db.photoDao()
                        val baseResult = scanMatchingMediaPage(mimeFilter, limit, keyset) { batchLimit, after ->
                            if (after == null) {
                                dao.searchPickerMediaFirst(
                                    mimeFilter.sqlFilter.sqlCode,
                                    parsed.text,
                                    batchLimit
                                )
                            } else {
                                dao.searchPickerMediaAfter(
                                    mimeFilter.sqlFilter.sqlCode,
                                    parsed.text,
                                    after.first,
                                    after.second,
                                    batchLimit
                                )
                            }
                        }
                        val coordinator = container?.aiPhotoCoordinator
                        if (rawToken == null && coordinator != null && coordinator.isAiActiveAndReady()) {
                            val (ocrIds, semIds) = coordinator.searchForSystemPickerNonBlocking(
                                parsed.text,
                                mimeFilter.sqlFilter.sqlCode
                            )
                            val candidateIds = (ocrIds + semIds).distinct()
                            val existingIds = baseResult.rows.mapTo(HashSet()) { it.id }
                            val missingIds = candidateIds.filter { it !in existingIds }
                            if (missingIds.isNotEmpty()) {
                                val fetched = missingIds.chunked(250).flatMap { dao.getPhotosByIds(it) }
                                    .associateBy { it.id }
                                val extraRows = missingIds.mapNotNull { id ->
                                    fetched[id]?.takeIf { !it.isHidden && mimeFilter.matches(resolveMimeType(it)) }
                                }
                                if (extraRows.isNotEmpty()) {
                                    ScanResult(
                                        rows = (baseResult.rows + extraRows).take(limit),
                                        nextToken = baseResult.nextToken
                                    )
                                } else baseResult
                            } else baseResult
                        } else baseResult
                    }
                }
            }
        }
    }

    private data class ScanResult(
        val rows: List<PhotoAssetEntity>,
        val nextToken: String?
    )

    private fun buildMediaCursor(
        extras: Bundle?,
        mimeFilter: PickerMimeFilter,
        honorAlbumId: Boolean,
        signal: CancellationSignal?,
        loader: suspend (db: PhotoDatabase, pageSize: Int, rawToken: String?) -> Any
    ): Cursor {
        val cursor = MatrixCursor(MEDIA_COLUMNS)
        val generation = currentSyncGeneration()
        val pageSize = (extras?.getInt(CloudMediaProviderContract.EXTRA_PAGE_SIZE, DEFAULT_PAGE_SIZE)
            ?: DEFAULT_PAGE_SIZE).coerceIn(1, MAX_PAGE_SIZE)
        val rawToken = extras?.getString(CloudMediaProviderContract.EXTRA_PAGE_TOKEN)
        val db = container?.photoDatabase
        if (db == null) {
            cursor.extras = PickerQueryHelper.buildCursorExtras(COLLECTION_ID, incomingExtras = extras)
            return cursor
        }

        var nextToken: String? = null
        runBlocking {
            try {
                signal?.throwIfCanceled()
                val loaded = loader(db, pageSize, rawToken)
                val (page, explicitNextToken) = when (loaded) {
                    is ScanResult -> loaded.rows to loaded.nextToken
                    is List<*> -> {
                        @Suppress("UNCHECKED_CAST")
                        val list = loaded as List<PhotoAssetEntity>
                        val tail = list.lastOrNull()
                        val token = if (list.size == pageSize && tail != null) {
                            PickerQueryHelper.encodeKeysetToken(tail.assetDate, tail.id)
                        } else {
                            null
                        }
                        list to token
                    }
                    else -> emptyList<PhotoAssetEntity>() to null
                }
                nextToken = explicitNextToken

                val localIndex = getOrLoadLocalMediaIndex(forceRefresh = rawToken == null)
                val mediaDir = context?.cacheDir?.let { File(it, "cmp_media") }
                var localMatches = 0
                for (asset in page) {
                    val mimeType = resolveMimeType(asset)
                    val standardExt = standardMimeTypeExtensionFor(asset.mediaType, asset.videoComplUrl)
                    val localUri = localIndex?.findMatchingUriString(
                        isVideo = isVideoAsset(asset),
                        filename = asset.filename,
                        assetDateMs = asset.assetDate,
                        sizeBytes = asset.size
                    )
                    if (localUri != null) localMatches++
                    val cachedMotionBytes = if (mediaDir != null) {
                        File(mediaDir, "${asset.id}.motion.jpg")
                            .takeIf { it.isFile && it.length() > 0 }
                            ?.length() ?: 0L
                    } else {
                        0L
                    }
                    val reportedSizeBytes = reportedSizeBytesFor(
                        mediaType = asset.mediaType,
                        filename = asset.filename,
                        itemType = asset.itemType,
                        size = asset.size,
                        videoComplUrl = asset.videoComplUrl,
                        videoComplSize = asset.videoComplSize,
                        width = asset.width,
                        height = asset.height,
                        cachedMotionBytes = cachedMotionBytes
                    )
                    cursor.addRow(
                        arrayOf<Any?>(
                            asset.id,
                            asset.assetDate,
                            generation,
                            mimeType,
                            standardExt,
                            reportedSizeBytes,
                            asset.duration,
                            if (asset.width > 0) asset.width else 1080,
                            if (asset.height > 0) asset.height else 1920,
                            0,
                            localUri,
                            if (asset.isFavorite) 1 else 0
                        )
                    )
                }

                if (BuildConfig.DEBUG) {
                    val videos = page.count { it.mediaType.equals("VIDEO", ignoreCase = true) }
                    Log.d(
                        TAG,
                        "mediaCursor token=${rawToken ?: "first"} size=${page.size} gen=$generation " +
                            "videos=$videos localMatches=$localMatches"
                    )
                }
                scheduleUrlWarmUp(page.map { it.id } to page.map { it.masterId })
            } catch (e: Exception) {
                if (e is android.os.OperationCanceledException) throw e
                Log.e(TAG, "buildMediaCursor error", e)
            }
        }

        cursor.extras = PickerQueryHelper.buildCursorExtras(
            collectionId = COLLECTION_ID,
            nextPageToken = nextToken,
            incomingExtras = extras,
            honorAlbumId = honorAlbumId,
            honorMimeTypes = true
        )
        return cursor
    }

    private suspend fun scanMatchingMediaPage(
        mimeFilter: PickerMimeFilter,
        limit: Int,
        initialKeyset: Pair<Long, String>?,
        fetchBatch: suspend (batchLimit: Int, after: Pair<Long, String>?) -> List<PhotoAssetEntity>
    ): ScanResult {
        if (!mimeFilter.hasExactConstraints) {
            val batch = fetchBatch(limit, initialKeyset)
            val tail = batch.lastOrNull()
            val token = if (batch.size == limit && tail != null) {
                PickerQueryHelper.encodeKeysetToken(tail.assetDate, tail.id)
            } else {
                null
            }
            return ScanResult(batch, token)
        }

        val collected = ArrayList<PhotoAssetEntity>(limit.coerceAtMost(256))
        var cursor = initialKeyset
        var lastScanned: PhotoAssetEntity? = null
        var exhausted = false
        for (round in 0 until MAX_EXACT_MIME_SCAN_ROUNDS) {
            val raw = fetchBatch(limit, cursor)
            if (raw.isEmpty()) {
                exhausted = true
                break
            }
            for (asset in raw) {
                lastScanned = asset
                if (mimeFilter.matches(resolveMimeType(asset))) {
                    collected.add(asset)
                    if (collected.size == limit) break
                }
            }
            val tail = raw.last()
            cursor = tail.assetDate to tail.id
            if (collected.size == limit || raw.size < limit) {
                exhausted = raw.size < limit
                break
            }
        }
        val nextToken = if (!exhausted && lastScanned != null && collected.size == limit) {
            PickerQueryHelper.encodeKeysetToken(lastScanned.assetDate, lastScanned.id)
        } else {
            null
        }
        return ScanResult(collected, nextToken)
    }

    private suspend fun queryTargetMediaPage(
        db: PhotoDatabase,
        target: ResolvedSetTarget,
        mimeFilter: PickerMimeFilter,
        limit: Int,
        keyset: Pair<Long, String>?
    ): ScanResult {
        val photoDao = db.photoDao()
        val collDao = db.photoCollectionDao()
        val sqlFilter = mimeFilter.sqlFilter.sqlCode
        return scanMatchingMediaPage(mimeFilter, limit, keyset) { batchLimit, after ->
            when (target) {
                is ResolvedSetTarget.Favorite -> if (after == null) {
                    photoDao.getPickerMediaFirst(sqlFilter, onlyFavorite = 1, onlyLive = 0, limit = batchLimit)
                } else {
                    photoDao.getPickerMediaAfter(sqlFilter, 1, 0, after.first, after.second, batchLimit)
                }

                is ResolvedSetTarget.Video -> if (after == null) {
                    photoDao.getPickerMediaFirst(PickerMediaFilter.VIDEOS.sqlCode, 0, 0, batchLimit)
                } else {
                    photoDao.getPickerMediaAfter(
                        PickerMediaFilter.VIDEOS.sqlCode, 0, 0, after.first, after.second, batchLimit
                    )
                }

                is ResolvedSetTarget.Live -> if (after == null) {
                    photoDao.getPickerMediaFirst(sqlFilter, 0, onlyLive = 1, limit = batchLimit)
                } else {
                    photoDao.getPickerMediaAfter(sqlFilter, 0, 1, after.first, after.second, batchLimit)
                }

                is ResolvedSetTarget.AlbumOrSmart -> if (after == null) {
                    collDao.getPickerAlbumMediaFirst(target.albumId, sqlFilter, batchLimit)
                } else {
                    collDao.getPickerAlbumMediaAfter(target.albumId, sqlFilter, after.first, after.second, batchLimit)
                }

                is ResolvedSetTarget.Person -> if (after == null) {
                    collDao.getPickerPersonMediaFirst(target.personId, sqlFilter, batchLimit)
                } else {
                    collDao.getPickerPersonMediaAfter(target.personId, sqlFilter, after.first, after.second, batchLimit)
                }

                is ResolvedSetTarget.Memory -> if (after == null) {
                    collDao.getPickerMemoryMediaFirst(target.memoryId, sqlFilter, batchLimit)
                } else {
                    collDao.getPickerMemoryMediaAfter(target.memoryId, sqlFilter, after.first, after.second, batchLimit)
                }

                is ResolvedSetTarget.DateWindow -> if (after == null) {
                    photoDao.getPickerMediaInDateRangeFirst(sqlFilter, target.startMs, target.endMs, batchLimit)
                } else {
                    photoDao.getPickerMediaInDateRangeAfter(
                        sqlFilter, target.startMs, target.endMs, after.first, after.second, batchLimit
                    )
                }
            }
        }
    }

    private suspend fun loadAvailableAlbumsCached(
        db: PhotoDatabase,
        mimeFilter: PickerMimeFilter
    ): List<PickerAlbumRow> {
        val gen = currentSyncGeneration()
        val now = System.currentTimeMillis()
        val key = "${gen}:${mimeFilter.sqlFilter.sqlCode}:${mimeFilter.exactTypes.sorted().joinToString(",")}"
        val existing = cachedAlbumsByKey[key]
        if (existing != null && now - existing.first <= CATALOG_CACHE_TTL_MS) {
            return existing.second
        }
        return catalogCacheMutex.withLock {
            val lockedNow = System.currentTimeMillis()
            val retry = cachedAlbumsByKey[key]
            if (retry != null && lockedNow - retry.first <= CATALOG_CACHE_TTL_MS) {
                return@withLock retry.second
            }
            if (cachedCatalogGeneration != gen) {
                cachedAlbumsByKey.clear()
                cachedPeople = null
                cachedMemories = null
                cachedCatalogGeneration = gen
            }
            val computed = loadAvailableAlbums(db, mimeFilter)
            cachedAlbumsByKey[key] = lockedNow to computed
            computed
        }
    }

    private suspend fun loadPeopleCached(db: PhotoDatabase): List<PickerPersonRow> {
        val gen = currentSyncGeneration()
        val now = System.currentTimeMillis()
        val existing = cachedPeople
        if (existing != null && cachedCatalogGeneration == gen && now - existing.first <= CATALOG_CACHE_TTL_MS) {
            return existing.second
        }
        return catalogCacheMutex.withLock {
            val lockedNow = System.currentTimeMillis()
            val retry = cachedPeople
            if (retry != null && cachedCatalogGeneration == gen && lockedNow - retry.first <= CATALOG_CACHE_TTL_MS) {
                return@withLock retry.second
            }
            if (cachedCatalogGeneration != gen) {
                cachedAlbumsByKey.clear()
                cachedPeople = null
                cachedMemories = null
                cachedCatalogGeneration = gen
            }
            val computed = db.photoCollectionDao().getPickerPeople()
            cachedPeople = lockedNow to computed
            computed
        }
    }

    private suspend fun loadMemoriesCached(db: PhotoDatabase): List<PickerMemoryRow> {
        val gen = currentSyncGeneration()
        val now = System.currentTimeMillis()
        val existing = cachedMemories
        if (existing != null && cachedCatalogGeneration == gen && now - existing.first <= CATALOG_CACHE_TTL_MS) {
            return existing.second
        }
        return catalogCacheMutex.withLock {
            val lockedNow = System.currentTimeMillis()
            val retry = cachedMemories
            if (retry != null && cachedCatalogGeneration == gen && lockedNow - retry.first <= CATALOG_CACHE_TTL_MS) {
                return@withLock retry.second
            }
            if (cachedCatalogGeneration != gen) {
                cachedAlbumsByKey.clear()
                cachedPeople = null
                cachedMemories = null
                cachedCatalogGeneration = gen
            }
            val computed = db.photoCollectionDao().searchPickerMemories("", 64)
            cachedMemories = lockedNow to computed
            computed
        }
    }

    private suspend fun loadAvailableAlbums(
        db: PhotoDatabase,
        mimeFilter: PickerMimeFilter
    ): List<PickerAlbumRow> {
        val collDao = db.photoCollectionDao()
        val photoDao = db.photoDao()
        val sqlFilter = mimeFilter.sqlFilter.sqlCode

        val out = ArrayList<PickerAlbumRow>()
        out += collDao.getPickerUserAlbums(sqlFilter)

        if (mimeFilter.sqlFilter != PickerMediaFilter.VIDEOS) {
            val liveCount = photoDao.countLivePhotos()
            val liveCover = if (liveCount > 0) photoDao.getNewestLivePhoto() else null
            if (liveCount > 0 && liveCover != null && mimeFilter.matches(resolveMimeType(liveCover))) {
                out += PickerAlbumRow(
                    id = PickerQueryHelper.SET_LIVE,
                    displayName = smartAlbumTitle(PickerQueryHelper.SET_LIVE),
                    mediaCount = liveCount,
                    coverAssetId = liveCover.id,
                    latestAssetDate = liveCover.assetDate
                )
            }
        }

        for (smart in collDao.getPickerSyncedSmartAlbums(sqlFilter)) {
            out += smart.copy(displayName = smartAlbumTitle(smart.id))
        }

        return out.sortedWith(
            compareByDescending<PickerAlbumRow> { it.latestAssetDate }
                .thenBy { it.displayName }
        )
    }

    private fun smartAlbumTitle(virtualAlbumId: String): String {
        val ctx = context ?: return virtualAlbumId
        val type = SmartAlbumType.entries.firstOrNull { it.virtualAlbumId == virtualAlbumId }
            ?: return virtualAlbumId
        val resId = when (type) {
            SmartAlbumType.FAVORITE -> R.string.photos_smart_favorite
            SmartAlbumType.VIDEO -> R.string.photos_smart_video
            SmartAlbumType.LIVE -> R.string.photos_smart_live
            SmartAlbumType.DEPTH -> R.string.photos_smart_portrait
            SmartAlbumType.SCREENSHOT -> R.string.photos_smart_screenshot
            SmartAlbumType.SELFIE -> R.string.photos_smart_selfie
            SmartAlbumType.PANORAMA -> R.string.photos_smart_panorama
            SmartAlbumType.SLOMO -> R.string.photos_smart_slomo
            SmartAlbumType.TIMELAPSE -> R.string.photos_smart_timelapse
            SmartAlbumType.ANIMATED -> R.string.photos_smart_animated
            SmartAlbumType.HIDDEN -> R.string.photos_smart_hidden
        }
        return ctx.getString(resId)
    }

    private fun personDisplayLabel(person: PickerPersonRow): String {
        val ctx = context
        return if (person.detectionType >= 2 && ctx != null) {
            "${person.displayName} (${ctx.getString(R.string.photos_person_pet_badge)})"
        } else {
            person.displayName
        }
    }

    private fun getOrLoadLocalMediaIndex(forceRefresh: Boolean): LocalMediaStoreIndex? {
        val resolver = context?.contentResolver ?: return null
        val now = System.currentTimeMillis()
        val cached = cachedLocalIndex
        if (!forceRefresh && cached != null && now - cachedLocalIndexAt <= LOCAL_INDEX_TTL_MS) {
            return cached
        }
        val fresh = LocalMediaStoreIndex.load(resolver)
        cachedLocalIndex = fresh
        cachedLocalIndexAt = now
        return fresh
    }

    /**
     * Re-mints URLs for the page the picker just asked for, off the binder thread.
     *
     * ## Why per page and not once per process
     *
     * This used to be a one-shot per-process warm-up (`urlWarmUpStarted`), which was right when
     * the picker only ever read the first screen. A deep scroll back into early years takes
     * minutes and walks hundreds of
     * `onQueryMedia` pages, and a CDN signature lives only ~15–18 min — so by the time the user
     * reaches those pages the rows there are stale again. Each tile then pays a `/records/lookup`
     * re-mint inside its own `onOpenPreview`, which is precisely the 300 ms that pushes the
     * transfer past the wait budget and leaves a blank tile.
     *
     * Targeting only the ids in *this* page keeps the cost at one batched lookup per page instead
     * of one per tile, and never scans the whole library.
     *
     * @param idsAndMasters asset ids paired with the masters the page actually exposed.
     */
    private fun scheduleUrlWarmUp(idsAndMasters: Pair<List<String>, List<String>>) {
        val appContainer = container ?: return
        val (ids, masterIds) = idsAndMasters
        if (ids.isEmpty()) return
        previewDownloadPool.submit {
            try {
                runBlocking {
                    // Only the masters behind this page whose stored URL (on any of their assets)
                    // has aged out. `refreshUrlsForMasters` already dedupes, but filtering here
                    // keeps an in-window page from emitting a pointless lookup.
                    val staleIds = appContainer.photoDatabase.photoDao().getStaleUrlAssetIds(
                        System.currentTimeMillis() - PREVIEW_URL_MAX_AGE_MS,
                        ids.size
                    )
                    if (staleIds.isEmpty()) {
                        Log.d(TAG, "url warm-up: page of ${ids.size} already fresh")
                        return@runBlocking
                    }
                    // Keep only masters that belong to *this* page.
                    val staleMasters = staleIds.map { it.masterId }.toSet()
                    val pageMasters = ids.zip(masterIds)
                        .map { it.second }
                        .filter { it in staleMasters }
                        .distinct()
                    if (pageMasters.isEmpty()) {
                        Log.d(TAG, "url warm-up: page of ${ids.size} already fresh")
                        return@runBlocking
                    }
                    Log.d(TAG, "url warm-up: refreshing ${pageMasters.size} masters for this page")
                    appContainer.photoRepository.refreshUrlsForMasters(
                        pageMasters.take(WARM_UP_BATCH)
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "url warm-up failed", e)
            }
        }
    }

    private fun encodeKeysetToken(assetDate: Long, id: String): String =
        PickerQueryHelper.encodeKeysetToken(assetDate, id)

    private fun parseKeysetToken(token: String?): Pair<Long, String>? =
        PickerQueryHelper.parseKeysetToken(token)

    override fun onQueryDeletedMedia(extras: Bundle): Cursor {
        val columns = arrayOf(CloudMediaProviderContract.MediaColumns.ID)
        val cursor = MatrixCursor(columns)
        val bundle = Bundle().apply {
            putString(CloudMediaProviderContract.EXTRA_MEDIA_COLLECTION_ID, COLLECTION_ID)
        }
        cursor.extras = bundle
        return cursor
    }

    /**
     * Returns the preview bytes for [mediaId].
     *
     * ## Video rows must return video bytes, not a JPEG
     *
     * The contract says the preview “should be in the original `MIME_TYPE`”. For an image that is a
     * downscaled still. For a video it means the picker's `VideoDecoder` must be able to produce a
     * frame from what we hand over — and `VideoDecoder` wraps `MediaMetadataRetriever`, which needs
     * a real container. Handing it the server-transcoded JPEG failed every time with
     * `setDataSource failed: status = 0xFFFFFFEA` (measured 2540 times).
     *
     * So video rows are served the actual media file (the same bytes `onOpenMedia` delivers), and
     * [resolveMimeType] keeps reporting a video type. That keeps the item classified as a video —
     * duration badge, video filters, `MediaItem` type — while giving the decoder something it can
     * read. Only if the download is not available in time do we fall back to the JPEG thumbnail,
     * which at least paints something instead of an empty square.
     */
    /**
     * Returns either a grid thumbnail or full-resolution preview bytes for [mediaId].
     *
     * The system PhotoPicker routes **both** grid tiles and full-screen previews through
     * `onOpenPreview` (not `onOpenMedia`, which only runs when the user confirms selection):
     * - Grid tiles pass `EXTRA_MEDIASTORE_THUMB=true` (or `EXTRA_PREVIEW_THUMBNAIL=true` with a
     *   small box `size`) and are always served from the lightweight `thumbUrl` JPEG cache for both
     *   photos and videos so scrolling never triggers video downloads.
     * - Full-screen previews pass `EXTRA_MEDIASTORE_THUMB=false` (or omit thumbnail flags / ask
     *   for display-sized bounds) and fetch full media via [getOrDownloadMediaFile], giving photos
     *   high-resolution bytes and ExoPlayer a real playable video container without any size cap.
     */
    override fun onOpenPreview(
        mediaId: String,
        size: Point,
        extras: Bundle?,
        signal: CancellationSignal?
    ): AssetFileDescriptor {
        val startedAt = System.currentTimeMillis()
        val thumbRequested = extras?.getBoolean(
            CloudMediaProviderContract.EXTRA_PREVIEW_THUMBNAIL, false
        ) ?: false
        val mediaStoreThumb = if (extras?.containsKey(EXTRA_MEDIASTORE_THUMB) == true) {
            extras.getBoolean(EXTRA_MEDIASTORE_THUMB, false)
        } else {
            null
        }
        val isGridThumbnail = isGridThumbnailRequest(size.x, size.y, thumbRequested, mediaStoreThumb)

        logPreviewExtras(mediaId, extras, size)

        val isVideo = isVideoAsset(mediaId)

        var previewFile: File? = if (isGridThumbnail) {
            try {
                getOrProvidePreviewFile(mediaId, signal)
            } catch (e: Exception) {
                Log.w(TAG, "openPreview EXCEPTION media=$mediaId", e)
                null
            }
        } else {
            val fullFile = try {
                getOrDownloadMediaFile(
                    mediaId = mediaId,
                    signal = if (isVideo) signal else null
                )
            } catch (e: Exception) {
                Log.w(TAG, "openPreview full-media failed media=$mediaId", e)
                null
            }
            // Only photos may fall back to the still thumbnail; returning a JPEG to ExoPlayer on
            // full-screen video preview triggers UnrecognizedInputFormatException and endless retries.
            if (fullFile == null && !isVideo) {
                try {
                    getOrProvidePreviewFile(mediaId, signal)
                } catch (e: Exception) {
                    Log.w(TAG, "openPreview still fallback EXCEPTION media=$mediaId", e)
                    null
                }
            } else {
                fullFile
            }
        }

        if (previewFile == null) {
            Log.w(
                TAG,
                "openPreview MISS media=$mediaId size=${size.x}x${size.y} gridThumb=$isGridThumbnail " +
                    "video=$isVideo thumbExtra=$thumbRequested canceled=${signal?.isCanceled} " +
                    "elapsed=${System.currentTimeMillis() - startedAt}ms"
            )
            throw FileNotFoundException("Preview not found for $mediaId")
        }

        val length = previewFile.length()
        Log.d(
            TAG,
            "openPreview OK media=$mediaId size=${size.x}x${size.y} gridThumb=$isGridThumbnail " +
                "bytes=$length video=$isVideo file=${previewFile.name} " +
                "elapsed=${System.currentTimeMillis() - startedAt}ms"
        )
        val pfd = ParcelFileDescriptor.open(previewFile, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, length)
    }

    override fun onOpenMedia(
        mediaId: String,
        extras: Bundle?,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        Log.d(TAG, "onOpenMedia ENTER media=$mediaId extras=$extras canceled=${signal?.isCanceled}")
        val mediaFile = getOrDownloadMediaFile(mediaId, signal)
            ?: throw FileNotFoundException("Media not found for $mediaId")

        Log.d(TAG, "onOpenMedia OK media=$mediaId file=${mediaFile.name} size=${mediaFile.length()}")
        return ParcelFileDescriptor.open(mediaFile, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /**
     * Returns a locally readable thumbnail for [mediaId], or null when it cannot be produced fast
     * enough for this binder call.
     *
     * ## Measured behaviour that shaped this method
     *
     * - The picker asks for a preview **once** per scroll position. It does retry, but only after
     *   the row has been off-screen, so a single miss is a permanently blank tile for that pass.
     * - `Glide` cancels its fetch after roughly 250–400 ms, and the process-wide write of the
     *   downloaded bytes can land *after* the miss was reported. So "kick off a download in the
     *   background and let it retry" does not work: the retry may not come.
     * - A cold thumbnail costs a `/records/lookup` re-mint (~250–400 ms) plus a CDN round trip
     *   (~200–400 ms), which overshoots that window on its own.
     *
     * ## Strategy
     *
     * 1. Coil disk cache (the app's own grid) — pure local read, sub-millisecond.
     * 2. Previously downloaded preview — pure local read.
     * 3. A download that is already running — wait for it, bounded by [PREVIEW_WAIT_MS].
     * 4. Otherwise start one and wait, again bounded. Waiting beats returning early because the
     *    retry may never arrive; the bound keeps a pathological case from wedging the binder.
     *
     * URLs are pre-warmed for the whole page by [scheduleUrlWarmUp], so by the time the picker
     * asks for a tile the re-mint has usually already happened and only the CDN transfer remains.
     *
     * ## Why every hit is validated with [isPlausiblePreview]
     *
     * A cached file is only trusted if it actually *is* an image. `cvws` can answer a dead
     * signature with a `200` carrying a short error document, and that lands on disk as a
     * non-empty file — which the old `length() > 0` check accepted forever. One such file turned
     * into a permanently blank tile, because every subsequent request short-circuited on the
     * stale bytes instead of downloading again. Bad bytes are now deleted and re-fetched once.
     */
    private fun getOrProvidePreviewFile(mediaId: String, signal: CancellationSignal?): File? {
        val previewDir = File(context?.cacheDir, "cmp_previews").apply { mkdirs() }
        val targetFile = SafeFileName.resolveChildSafely(previewDir, "$mediaId.thumb", fallback = "thumb")

        // 1. Fast path: the app already cached this exact thumbnail via Coil.
        if (copyFromCoilDiskCache(mediaId, targetFile) && isPlausiblePreview(targetFile)) {
            Log.d(TAG, "preview from COIL media=$mediaId bytes=${targetFile.length()}")
            return targetFile
        }

        // 2. Already downloaded for a previous picker pass.
        if (targetFile.exists() && targetFile.length() > 0) {
            if (isPlausiblePreview(targetFile)) {
                Log.d(TAG, "preview from LOCAL media=$mediaId bytes=${targetFile.length()}")
                return targetFile
            }
            // Not an image: a truncated transfer or a CDN error body saved as `200`. Delete it
            // so the download path below re-fetches, instead of serving it forever.
            Log.w(
                TAG,
                "preview cached file is not an image media=$mediaId " +
                    "bytes=${targetFile.length()} head=${headHex(targetFile)} — discarding"
            )
            targetFile.delete()
        }

        val appContainer = container ?: return null

        // 3. Join an in-flight download for this asset instead of starting a second one.
        val existing = inFlightDownloads[mediaId]
        if (existing != null) {
            return awaitPreview(existing, targetFile, mediaId)
        }

        // 4. Start the download and wait for it, bounded.
        val task = previewDownloadPool.submit {
            try {
                val lock = previewLocks.getOrPut(mediaId) { ReentrantLock() }
                lock.withLock {
                    if (targetFile.exists() && isPlausiblePreview(targetFile)) return@withLock
                    targetFile.delete()
                    val thumbUrl = resolveThumbUrl(appContainer, mediaId) ?: return@withLock
                    Log.d(
                        TAG,
                        "preview DOWNLOAD media=$mediaId host=${hostOf(thumbUrl)}"
                    )
                    if (!downloadToFile(thumbUrl, targetFile, requireImage = true)) {
                        Log.w(TAG, "preview DOWNLOAD produced no usable image media=$mediaId")
                    }
                }
            } finally {
                inFlightDownloads.remove(mediaId)
            }
        }
        inFlightDownloads[mediaId] = task
        return awaitPreview(task, targetFile, mediaId)
    }

    /**
     * Waits for [task], then reports whatever landed on disk.
     *
     * ## Two-stage wait
     *
     * Measured on device: the picker asks for a grid thumbnail **exactly once**. If this method
     * gives up, the tile stays blank for the rest of the pass. A single tile whose transfer needed
     * 1.21 s (just over the old 1.2 s cap) was therefore permanently blank, while the very same
     * asset opened fine from the preview button 3 s later — the bytes were already on disk.
     *
     * So the fast tier ([PREVIEW_WAIT_MS]) keeps the common case snappy, and the slow tier
     * ([PREVIEW_SLOW_WAIT_MS]) only runs for stragglers. The extra wait is invisible to the user:
     * the alternative for that tile is a blank square, not a faster one.
     */
    private fun awaitPreview(task: Future<*>, targetFile: File, mediaId: String): File? {
        return try {
            task.get(PREVIEW_WAIT_MS, TimeUnit.MILLISECONDS)
            readIfPresent(targetFile, mediaId)
        } catch (e: TimeoutException) {
            // Slow tier: let the straggler finish rather than handing back a permanently blank tile.
            try {
                task.get(PREVIEW_SLOW_WAIT_MS - PREVIEW_WAIT_MS, TimeUnit.MILLISECONDS)
                readIfPresent(targetFile, mediaId)
            } catch (e2: TimeoutException) {
                // Still running. The file may have been renamed a frame ago, so check once more:
                // the download thread renames `.tmp` -> target as its very last action.
                Log.d(TAG, "preview AWAIT slow-timeout media=$mediaId")
                readIfPresent(targetFile, mediaId)
            } catch (e2: Exception) {
                Log.w(TAG, "preview AWAIT slow-tier failed media=$mediaId", e2)
                readIfPresent(targetFile, mediaId)
            }
        } catch (e: Exception) {
            Log.w(TAG, "preview AWAIT failed media=$mediaId", e)
            readIfPresent(targetFile, mediaId)
        }
    }

    /**
     * Returns [targetFile] when it holds a plausible image, otherwise logs and returns null.
     *
     * Gated on [isPlausiblePreview] rather than `length() > 0`: a cached non-image would
     * otherwise be handed to Glide for the rest of the session.
     */
    private fun readIfPresent(targetFile: File, mediaId: String): File? {
        if (targetFile.exists() && isPlausiblePreview(targetFile)) return targetFile
        if (targetFile.exists()) {
            Log.w(
                TAG,
                "preview AWAIT miss media=$mediaId (cached bytes are not an image, " +
                    "${targetFile.length()}B head=${headHex(targetFile)})"
            )
            targetFile.delete()
        } else {
            Log.w(TAG, "preview AWAIT miss media=$mediaId (no file on disk)")
        }
        return null
    }

    /**
     * Cheap "is this actually the image we claim it is" check for a cached preview.
     *
     * Only the container magic is inspected — no decode, no dimensions. That is deliberate: this
     * runs on the binder path, and a full `BitmapFactory` decode of every cold tile would cost more
     * than the download it guards. A magic-byte check already catches the failure modes that
     * actually occur here:
     *
     *  - a truncated transfer (too short to hold any header at all),
     *  - a CDN error document (`<html>`, an XML error, a JSON body) saved under a `200`.
     *
     * Recognised containers are exactly what [resolveMimeType] promises the picker: JPEG, PNG,
     * WebP and GIF. HEIC is accepted too because `Original`-quality bytes may legitimately be
     * HEIC even though thumbnails are transcoded to JPEG.
     */
    private fun isPlausiblePreview(file: File): Boolean {
        if (!file.exists()) return false
        if (file.length() < MIN_PREVIEW_BYTES) return false
        val head = try {
            file.inputStream().use { input ->
                val buf = ByteArray(12)
                val read = input.read(buf)
                if (read < 12) return false
                buf
            }
        } catch (e: Exception) {
            Log.w(TAG, "isPlausiblePreview read failed ${file.name}", e)
            return false
        }
        return isKnownImageMagic(head)
    }

    /** Hex dump of the first bytes of [file], for diagnosing rejected cache entries. */
    private fun headHex(file: File): String {
        return try {
            file.inputStream().use { input ->
                val buf = ByteArray(8)
                val read = input.read(buf)
                if (read <= 0) return "empty"
                buf.copyOf(read).joinToString("") { "%02x".format(it) }
            }
        } catch (e: Exception) {
            "unreadable"
        }
    }

    /**
     * Resolves a download URL for [mediaId], re-minting it when the stored one has aged out.
     *
     * ## Why videos must never fall back past `thumbUrl`
     *
     * `onOpenPreview` must return an **image**, and [resolveMimeType] tells the picker every tile is
     * `image/jpeg`. For a photo the fallback chain `thumbUrl ?: medUrl ?: originalUrl` is safe: all
     * three are images of the same subject at different sizes. For a **video** only `thumbUrl` is
     * an image — `medUrl` and `originalUrl` are the `mp4`/`mov` bytes themselves.
     *
     * Falling back there hands Glide a video container labelled `image/jpeg`, and that tile stays
     * blank. Measured on device, `thumbUrl` is occasionally absent from a `/records/lookup`
     * response, and the damage is concentrated in early years because that is where the video
     * density is (48–336 videos per 1000 assets). Returning null instead makes it a logged miss
     * that a later request can recover, rather than a plausible-looking file that can never decode.
     */
    private fun resolveThumbUrl(appContainer: app.acloudroid.qwq.di.AppContainer, mediaId: String): String? {
        return runBlocking {
            withContext(Dispatchers.IO) {
                val asset = appContainer.photoDatabase.photoDao().getPhotoById(mediaId)
                if (asset == null) {
                    Log.w(TAG, "resolveThumbUrl: no DB row media=$mediaId")
                    return@withContext null
                }
                val isVideo = asset.mediaType.equals("VIDEO", ignoreCase = true) ||
                    asset.mediaType.equals("LIVE_PHOTO", ignoreCase = true)

                fun pick(u: String?, v: String?, o: String?): String? =
                    if (isVideo) u else (u ?: v ?: o)

                var thumbUrl = pick(asset.thumbUrl, asset.medUrl, asset.originalUrl)
                val ageMs = System.currentTimeMillis() - asset.urlFetchedAt

                // A missing thumbUrl is a *hard* failure for a video, so force a re-mint rather
                // than accepting the dedup window's cached answer.
                val needRefresh = thumbUrl.isNullOrBlank() || ageMs > PREVIEW_URL_MAX_AGE_MS
                if (needRefresh) {
                    val forceVideoThumb = isVideo && thumbUrl.isNullOrBlank()
                    val refreshRes = if (forceVideoThumb) {
                        appContainer.photoRepository.refreshUrlsForMaster(
                            asset.masterId,
                            force = true
                        )
                    } else {
                        // Coalesce burst refreshes into a single `/records/lookup` when scrolling.
                        appContainer.photoRepository.requestUrlRefresh(asset.masterId)
                    }
                    if (refreshRes.isSuccess) {
                        val fresh = refreshRes.getOrNull()
                        thumbUrl = pick(fresh?.thumbUrl, fresh?.medUrl, fresh?.originalUrl)
                    } else {
                        Log.w(
                            TAG,
                            "resolveThumbUrl refresh failed media=$mediaId: " +
                                "${refreshRes.exceptionOrNull()?.message}"
                        )
                    }
                }

                if (thumbUrl.isNullOrBlank() && isVideo) {
                    // Deliberately loud: this is the one case where the picker gets a blank tile
                    // while `onOpenMedia` would still work, so the log is the only way to tell it
                    // apart from a genuine decode failure downstream.
                    Log.w(
                        TAG,
                        "resolveThumbUrl: video has no thumbUrl (medUrl/originalUrl are video " +
                            "bytes, refusing to serve them as an image) media=$mediaId"
                    )
                }
                thumbUrl?.takeIf { it.isNotBlank() }
            }
        }
    }

    /**
     * Dumps the extras the picker sent with `onOpenPreview`.
     *
     * Kept as the first item on ISS-035's follow-up list: `EXTRA_PREVIEW_THUMBNAIL` tells us
     * whether the picker is asking for a grid thumbnail or a full preview, and the value of
     * `EXTRA_PREVIEW_MEDIA_SIZE_LIMIT` bounds what it expects back. Both are invisible today,
     * which makes "why is this one tile different" impossible to answer from the log.
     *
     * DEBUG-only, and values are truncated: extras can carry an unbounded caller-supplied blob.
     */
    private fun logPreviewExtras(mediaId: String, extras: Bundle?, size: Point) {
        if (!BuildConfig.DEBUG) return
        val dump = extras?.keySet()?.joinToString(", ") { key ->
            val value = try {
                @Suppress("DEPRECATION")
                val raw = extras.get(key)
                raw?.toString()?.take(48)
            } catch (e: Exception) {
                "<unreadable>"
            }
            "$key=$value"
        } ?: "none"
        Log.d(
            TAG,
            "openPreview extras media=$mediaId size=${size.x}x${size.y} {${dump}}"
        )
    }

    /** Host only — never the signed query string (AGENTS §8.2). */
    private fun hostOf(url: String?): String {
        if (url.isNullOrBlank()) return "none"
        return try {
            URL(url).host
        } catch (e: Exception) {
            "invalid"
        }
    }

    /**
     * Copies the app's Coil disk-cache entry for this thumbnail into [targetFile].
     *
     * The key must match `ICloudPhotoKeyer` exactly, otherwise this silently misses. The snapshot
     * is copied out before being closed: Coil keeps a lock on an entry while a snapshot is open,
     * and handing the picker the snapshot's own path would let an eviction delete the file mid-read.
     */
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    private fun copyFromCoilDiskCache(mediaId: String, targetFile: File): Boolean {
        return try {
            val appContainer = container ?: return false
            val ctx = context ?: return false
            val loader = ICloudImageLoaderFactory.get(ctx, appContainer)
            val diskCache = loader.diskCache ?: return false

            val candidateKeys = listOf(
                COIL_THUMB_KEY.format(mediaId),
                COIL_MED_KEY.format(mediaId),
                COIL_ORIGINAL_KEY.format(mediaId)
            )

            var snapshot: coil.disk.DiskCache.Snapshot? = null
            for (key in candidateKeys) {
                snapshot = diskCache.openSnapshot(key)
                if (snapshot != null) break
            }
            if (snapshot == null) return false

            val tempFile = SafeFileName.resolveChildSafely(
                targetFile.parentFile ?: return false,
                "${targetFile.name}.${UUID.randomUUID()}.copy",
                fallback = "copy.tmp"
            )
            try {
                snapshot.data.toFile().copyTo(tempFile, overwrite = true)
            } finally {
                snapshot.close()
            }
            if (tempFile.exists() && tempFile.length() > 0) {
                val moved = tempFile.renameTo(targetFile) || (targetFile.exists() && targetFile.length() > 0)
                if (!moved && tempFile.exists()) tempFile.delete()
                moved
            } else {
                tempFile.delete()
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Coil disk cache lookup failed for $mediaId", e)
            false
        }
    }

    /** Keeps `cmp_media` under [MEDIA_CACHE_MAX_BYTES] by deleting the oldest files first, never evicting [protectFile]. */
    private fun trimMediaCache(dir: File, protectFile: File? = null) {
        val files = dir.listFiles { f -> f.isFile && !f.name.endsWith(".tmp") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MEDIA_CACHE_MAX_BYTES) return
        val protectPath = protectFile?.absolutePath
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= MEDIA_CACHE_MAX_BYTES) break
            if (protectPath != null && f.absolutePath == protectPath) continue
            total -= f.length()
            f.delete()
        }
    }

    private fun getOrDownloadMediaFile(
        mediaId: String,
        signal: CancellationSignal?
    ): File? = runBlocking {
        withContext(Dispatchers.IO) {
            val mediaLock = mediaMutexes.computeIfAbsent(mediaId) { Mutex() }
            mediaLock.withLock {
                if (signal?.isCanceled == true) {
                    Log.d(TAG, "getOrDownloadMediaFile CANCELED before start mediaId=$mediaId")
                    return@withContext null
                }

                Log.d(TAG, "getOrDownloadMediaFile START mediaId=$mediaId")
                val ctx = context
                val mediaDir = File(ctx?.cacheDir, "cmp_media").apply { mkdirs() }
                val appContainer = container ?: run {
                    Log.w(TAG, "getOrDownloadMediaFile NO AppContainer mediaId=$mediaId")
                    return@withContext null
                }
                val db = appContainer.photoDatabase
                val asset = db.photoDao().getPhotoById(mediaId) ?: run {
                    Log.w(TAG, "getOrDownloadMediaFile NO DB ROW mediaId=$mediaId")
                    return@withContext null
                }

                val isVideo = isVideoAsset(asset)
                val isLivePhoto = !isVideo && (
                    asset.mediaType.equals("LIVE_PHOTO", ignoreCase = true) ||
                        !asset.videoComplUrl.isNullOrBlank()
                    )

                // Live Photos use a separate `.motion.jpg` cache suffix so pre-existing static
                // `.full` cache files are never mistaken for converted Motion Photos.
                val motionFile = SafeFileName.resolveChildSafely(mediaDir, "$mediaId.motion.jpg", fallback = "motion.jpg")
                if (isLivePhoto && motionFile.exists() && motionFile.length() > 0) {
                    motionFile.setLastModified(System.currentTimeMillis())
                    Log.d(
                        TAG,
                        "getOrDownloadMediaFile CACHED MOTION mediaId=$mediaId " +
                            "file=${motionFile.name} bytes=${motionFile.length()}"
                    )
                    return@withContext motionFile
                }

                if (isLivePhoto && ctx != null) {
                    val packedRes = MediaStoreDownloader.downloadMotionPhotoToFile(
                        context = ctx,
                        photo = asset,
                        repository = appContainer.photoRepository,
                        destFile = motionFile,
                        isCanceled = { signal?.isCanceled == true }
                    )
                    if (packedRes.isSuccess) {
                        motionFile.setLastModified(System.currentTimeMillis())
                        trimMediaCache(mediaDir, protectFile = motionFile)
                        Log.d(
                            TAG,
                            "getOrDownloadMediaFile MOTION OK mediaId=$mediaId " +
                                "bytes=${motionFile.length()}"
                        )
                        return@withContext motionFile
                    }
                    Log.w(
                        TAG,
                        "getOrDownloadMediaFile MOTION failed mediaId=$mediaId, falling back to still: " +
                            "${packedRes.exceptionOrNull()?.message}"
                    )
                    if (signal?.isCanceled == true) return@withContext null
                }

                val targetFile = SafeFileName.resolveChildSafely(mediaDir, "$mediaId.full", fallback = "media.full")
                if (targetFile.exists() && targetFile.length() > 0) {
                    targetFile.setLastModified(System.currentTimeMillis())
                    Log.d(TAG, "getOrDownloadMediaFile CACHED mediaId=$mediaId file=${targetFile.name} bytes=${targetFile.length()}")
                    return@withContext targetFile
                }

                // Re-read in case downloadMotionPhotoToFile refreshed URLs above.
                val currentAsset = db.photoDao().getPhotoById(mediaId) ?: asset
                var mediaUrl = currentAsset.originalUrl ?: currentAsset.medUrl ?: currentAsset.thumbUrl
                val ageMs = System.currentTimeMillis() - currentAsset.urlFetchedAt
                var refreshed = false
                if (mediaUrl.isNullOrBlank() || ageMs > PREVIEW_URL_MAX_AGE_MS) {
                    refreshed = true
                    Log.d(TAG, "getOrDownloadMediaFile REFRESHING URL mediaId=$mediaId ageMs=$ageMs masterId=${currentAsset.masterId}")
                    val refreshRes = appContainer.photoRepository.refreshUrlsForMaster(currentAsset.masterId)
                    if (refreshRes.isSuccess) {
                        val fresh = refreshRes.getOrNull()
                        mediaUrl = fresh?.originalUrl ?: fresh?.medUrl ?: fresh?.thumbUrl
                        Log.d(TAG, "getOrDownloadMediaFile REFRESH OK mediaId=$mediaId urlHost=${hostOf(mediaUrl)}")
                    } else {
                        Log.w(TAG, "getOrDownloadMediaFile REFRESH FAILED mediaId=$mediaId err=${refreshRes.exceptionOrNull()?.message}")
                    }
                }

                if (mediaUrl.isNullOrBlank()) {
                    Log.w(TAG, "getOrDownloadMediaFile NO MEDIA URL mediaId=$mediaId")
                    return@withContext null
                }

                Log.d(TAG, "getOrDownloadMediaFile DOWNLOADING mediaId=$mediaId host=${hostOf(mediaUrl)}")
                var ok = downloadToFile(mediaUrl, targetFile, signal = signal)
                if (!ok && signal?.isCanceled != true && !refreshed) {
                    val refreshRes = appContainer.photoRepository.refreshUrlsForMaster(
                        asset.masterId,
                        force = true
                    )
                    if (refreshRes.isSuccess) {
                        val fresh = refreshRes.getOrNull()
                        val retryUrl = fresh?.originalUrl ?: fresh?.medUrl ?: fresh?.thumbUrl
                        if (!retryUrl.isNullOrBlank()) {
                            Log.d(TAG, "getOrDownloadMediaFile RETRY mediaId=$mediaId host=${hostOf(retryUrl)}")
                            ok = downloadToFile(retryUrl, targetFile, signal = signal)
                        }
                    }
                }
                if (!ok) {
                    Log.w(TAG, "openMedia download failed media=$mediaId canceled=${signal?.isCanceled}")
                    null
                } else {
                    targetFile.setLastModified(System.currentTimeMillis())
                    trimMediaCache(mediaDir, protectFile = targetFile)
                    Log.d(TAG, "getOrDownloadMediaFile DOWNLOAD OK mediaId=$mediaId bytes=${targetFile.length()}")
                    targetFile
                }
            }
        }
    }

    /**
     * Streams [urlStr] into [destination] atomically via a sibling `.tmp` file.
     *
     * ## Why the cancellation signal is deliberately IGNORED here
     *
     * Measured behaviour on device: the picker recycles rows aggressively and fires
     * `CancellationSignal` after a few hundred milliseconds, while a cold thumbnail needs a
     * `/records/lookup` re-mint (~300ms) plus a CDN round trip (~300ms). Honouring the signal meant
     * deleting the partial download and returning null — 52 of 445 previews came back blank, and
     * the very next request for the same asset (now with a fresh URL) succeeded in 226ms.
     *
     * Abandoned work only wastes bandwidth, and mirroring it into the cache is exactly what makes
     * the second attempt instant. So a cancelled request simply keeps going to completion in the
     * background; the caller returns whatever is already on disk.
     *
     * ## Why the payload is validated before being promoted
     *
     * A `200` does not guarantee image bytes: a CDN can answer a dead signature with a short HTML
     * or XML error document under success status. Promoting that to [destination] would create a
     * non-empty "thumbnail" that `length() > 0` accepts forever. Checking the magic on the temp
     * file costs twelve bytes of IO and keeps such a response out of the cache entirely.
     *
     * @param requireImage when true (previews), non-image payloads are treated as a failure. Full
     *   size media passes false, because those bytes may legitimately be `mp4`/`mov`.
     * @return true when [destination] holds a complete file after this call.
     */
    private fun downloadToFile(
        urlStr: String,
        destination: File,
        requireImage: Boolean = false,
        signal: CancellationSignal? = null
    ): Boolean {
        val parentDir = destination.parentFile ?: return false
        val tempFile = SafeFileName.resolveChildSafely(
            parentDir,
            "${destination.name}.${UUID.randomUUID()}.tmp",
            fallback = "media.tmp"
        )
        var conn: HttpURLConnection? = null
        return try {
            if (signal?.isCanceled == true) return false
            conn = AppleUrlPolicy.openValidatedConnection(
                initialUrl = urlStr,
                connectTimeoutMs = 15000,
                readTimeoutMs = 30000,
                userAgent = "Mozilla/5.0"
            )

            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "download HTTP $code host=${hostOf(urlStr)} dest=${destination.name}")
                return false
            }

            var canceled = false
            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(8192)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        if (signal?.isCanceled == true) {
                            canceled = true
                            break
                        }
                        output.write(buffer, 0, read)
                    }
                    if (!canceled) {
                        output.flush()
                    }
                }
            }
            if (canceled) {
                Log.d(TAG, "download canceled dest=${destination.name}")
                tempFile.delete()
                return false
            }

            if (requireImage && !isPlausiblePreview(tempFile)) {
                Log.w(
                    TAG,
                    "download returned non-image host=${hostOf(urlStr)} " +
                        "dest=${destination.name} bytes=${tempFile.length()} " +
                        "head=${headHex(tempFile)}"
                )
                tempFile.delete()
                return false
            }

            if (tempFile.exists() && tempFile.length() > 0) {
                tempFile.renameTo(destination)
            }
            destination.exists() && destination.length() > 0
        } catch (e: Exception) {
            Log.e(TAG, "download failed host=${hostOf(urlStr)}", e)
            tempFile.delete()
            false
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * MIME type reported to the picker.
     *
     * ## The constraint this has to satisfy
     *
     * Per the CloudMediaProvider contract, a row's `MIME_TYPE` does double duty: the picker uses it
     * to (a) classify the item as photo vs video and (b) pick the decoder for the tile. For a photo
     * both point the same way, for a video they pull apart:
     *
     *  - reporting `video/mp4` classifies the item correctly, but sends the tile through Glide's
     *    `VideoDecoder`, which parses the preview bytes with `MediaMetadataRetriever`. Handing it the
     *    server-transcoded JPEG meant `setDataSource failed: status = 0xFFFFFFEA` (measured 2540
     *    times) and a blank tile.
     *  - reporting `image/jpeg` makes the tile decode, but the item then presents as a **photo**: no
     *    duration badge, no video classification, and callers receive it as an image.
     *
     * Neither is acceptable, so the split is made where the contract puts it. `MIME_TYPE` describes
     * what the media actually *is* (`video/mp4`), and [onOpenPreview] is made to honour the other
     * half of the contract — “the thumbnail should be in the original MIME_TYPE” — by returning an
     * actual (trimmed) video file for video rows instead of a JPEG. `VideoDecoder` then has real
     * video bytes to grab a frame from and succeeds.
     *
     * ## `.heic`
     *
     * A `.heic` asset's `thumbUrl` is a server-transcoded JPEG, so reporting `image/heic` would send
     * `BitmapDecoder` looking for a HEIF header in JPEG bytes — the same class of mistake. `.heic` is
     * therefore reported as `image/jpeg`. Unlike video this costs nothing, because the item is a
     * photo either way and the original HEIC reaches the caller through `onOpenMedia`.
     */
    private fun resolveMimeType(asset: PhotoAssetEntity): String =
        mimeTypeFor(asset.filename, asset.mediaType)

    /** True when the picker will route this row's tile through Glide's `VideoDecoder`. */
    private fun isVideoAsset(asset: PhotoAssetEntity): Boolean =
        asset.mediaType.equals("VIDEO", ignoreCase = true)

    /**
     * [isVideoAsset] for a raw `mediaId`, as `onOpenPreview` receives it.
     *
     * One indexed lookup on the primary key. Cheap next to the download this decision gates, and
     * the alternative — threading the asset through — would not survive the binder boundary.
     */
    private fun isVideoAsset(mediaId: String): Boolean = try {
        val appContainer = container ?: return false
        val asset = runBlocking {
            withContext(Dispatchers.IO) {
                appContainer.photoDatabase.photoDao().getPhotoById(mediaId)
            }
        }
        asset != null && isVideoAsset(asset)
    } catch (e: Exception) {
        Log.w(TAG, "isVideoAsset lookup failed media=$mediaId", e)
        false
    }

    /**
     * True when [head] starts with a container magic we are willing to hand to the picker.
     *
     * Kept as a pure function over twelve bytes so it is trivially unit-testable off-device.
     * Accepts JPEG, PNG, WebP, GIF and the ISO-BMFF (`ftyp`) boxes that carry HEIC/HEIF, which is
     * the set [resolveMimeType] promises plus the HEIC case that can still reach us via
     * `Original`-quality bytes.
     */
    private fun isKnownImageMagic(head: ByteArray): Boolean {
        fun u(i: Int) = head[i].toInt() and 0xFF

        // JPEG: FF D8 FF
        if (u(0) == 0xFF && u(1) == 0xD8 && u(2) == 0xFF) return true
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (u(0) == 0x89 && u(1) == 0x50 && u(2) == 0x4E && u(3) == 0x47) return true
        // GIF: "GIF8"
        if (u(0) == 0x47 && u(1) == 0x49 && u(2) == 0x46 && u(3) == 0x38) return true
        // WebP: "RIFF" .... "WEBP"
        if (u(0) == 0x52 && u(1) == 0x49 && u(2) == 0x46 && u(3) == 0x46 &&
            u(8) == 0x57 && u(9) == 0x45 && u(10) == 0x42 && u(11) == 0x50
        ) return true
        // HEIC/HEIF: size(4) + "ftyp"
        if (u(4) == 0x66 && u(5) == 0x74 && u(6) == 0x79 && u(7) == 0x70) return true
        return false
    }

    companion object {
        private const val TAG = "ICloudMediaProvider"
        private const val COLLECTION_ID = "icloud_photos_collection"

        /**
         * Bump whenever the values `onQueryMedia` puts in its columns change.
         *
         * The picker stores synced rows keyed by `LAST_MEDIA_SYNC_GENERATION` and skips a re-query
         * when it has not moved. Multiplying it by this constant makes any metadata fix propagate
         * to already-installed devices instead of only to fresh installs.
         *
         * History:
         *  1 — videos reported with a video MIME type, which sent thumbnails to Glide VideoDecoder
         *  2 — videos reported as `image/jpeg` so the still thumbnail decodes as an image, at the
         *      cost of the item presenting as a photo
         *  3 — `.heic` reported as `image/jpeg`; page cursor changed from OFFSET to a keyset token
         *  4 — BACK to a real video MIME, with `onOpenPreview` now serving the video container so
         *      `VideoDecoder` can extract a frame. Fixes the type regression from 2 while keeping
         *      the tile decodable.
         *  5 — Live Photos report `STANDARD_MIME_TYPE_EXTENSION_MOTION_PHOTO` (3) so the picker
         *      shows the Motion Photo badge and serves converted Motion Photo bytes on selection.
         *  6 — Populate `MEDIA_STORE_URI` for backed-up/downloaded items present on-device so the
         *      picker deduplicates local + cloud rows, and ensure `currentSyncGeneration` is non-zero
         *      even when `sessionGeneration == 0`.
         *  7 — Report packed Motion Photo `SIZE_BYTES` (JPEG still + XMP + companion video) for
         *      Live Photos and clamp `SIZE_BYTES >= 1` so MediaProvider FUSE `createSparseFile`
         *      never truncates streamed `.motion.jpg` payloads or hits `CHECK(size_bytes > 0)`.
         *  8 — Expose `IS_FAVORITE`, `onQueryAlbums` / `EXTRA_ALBUM_ID`, and R Ext 16+
         *      `Capabilities`, `MediaCategories` (Albums + People & Pets), and `Search`.
         */
        private const val SCHEMA_VERSION = 8L
        private const val MAX_EXACT_MIME_SCAN_ROUNDS = 6

        private val MEDIA_COLUMNS = arrayOf(
            CloudMediaProviderContract.MediaColumns.ID,
            CloudMediaProviderContract.MediaColumns.DATE_TAKEN_MILLIS,
            CloudMediaProviderContract.MediaColumns.SYNC_GENERATION,
            CloudMediaProviderContract.MediaColumns.MIME_TYPE,
            CloudMediaProviderContract.MediaColumns.STANDARD_MIME_TYPE_EXTENSION,
            CloudMediaProviderContract.MediaColumns.SIZE_BYTES,
            CloudMediaProviderContract.MediaColumns.DURATION_MILLIS,
            CloudMediaProviderContract.MediaColumns.WIDTH,
            CloudMediaProviderContract.MediaColumns.HEIGHT,
            CloudMediaProviderContract.MediaColumns.ORIENTATION,
            CloudMediaProviderContract.MediaColumns.MEDIA_STORE_URI,
            CloudMediaProviderContract.MediaColumns.IS_FAVORITE
        )

        /**
         * Notifies the Android System Photo Picker / MediaProvider when this app is active
         * as the current CloudMediaProvider and cloud collections/favorites changed.
         */
        fun notifyCloudMediaChanged(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val appContext = context.applicationContext
            val authority = "${BuildConfig.APPLICATION_ID}.cloudmedia"
            runCatching {
                if (MediaStore.isCurrentCloudMediaProviderAuthority(appContext.contentResolver, authority)) {
                    MediaStore.notifyCloudMediaChangedEvent(appContext.contentResolver, authority, COLLECTION_ID)
                }
            }.onFailure { err ->
                Log.w(TAG, "notifyCloudMediaChanged ignored: ${err.message}")
            }
        }

        private const val LOCAL_INDEX_TTL_MS = 10_000L
        @Volatile
        private var cachedLocalIndex: LocalMediaStoreIndex? = null
        @Volatile
        private var cachedLocalIndexAt: Long = 0L

        private const val CATALOG_CACHE_TTL_MS = 30_000L
        private val catalogCacheMutex = Mutex()
        @Volatile
        private var cachedCatalogGeneration: Long = -1L
        private val cachedAlbumsByKey = ConcurrentHashMap<String, Pair<Long, List<PickerAlbumRow>>>()
        @Volatile
        private var cachedPeople: Pair<Long, List<PickerPersonRow>>? = null
        @Volatile
        private var cachedMemories: Pair<Long, List<PickerMemoryRow>>? = null

        /**
         * Smallest file we will accept as a cached thumbnail.
         *
         * A real 100–200 px JPEG thumbnail is several kilobytes, so this only has to be large
         * enough to reject a truncated header and a short CDN error body — deliberately far below
         * any legitimate image so a valid but unusually small thumbnail is never discarded.
         */
        private const val MIN_PREVIEW_BYTES = 512L

        /**
         * Shared with `ICloudPhotoInterceptor.URL_MAX_AGE_MS` in spirit: a CDN signature lives
         * ~15–18 min, so re-mint anything older than 12 min before handing it to the picker.
         */
        private const val PREVIEW_URL_MAX_AGE_MS = 12 * 60 * 1000L

        /**
         * How long `onOpenPreview` may block on a download.
         *
         * Glide gives up somewhere around 250–400 ms, but it does **not** reliably retry, so
         * returning early is worse than blocking: the tile stays blank for the whole pass. Waiting
         * up to 1.2 s covers a warm CDN transfer (200–400 ms) and most cold ones; anything slower
         * gives up and lets the background thread finish for the next pass.
         */
        private const val PREVIEW_WAIT_MS = 1200L

        /**
         * Total budget for a straggling thumbnail (including [PREVIEW_WAIT_MS]).
         *
         * The picker requests each grid tile once, so giving up early means a permanently blank
         * square, not a retried one. Measured worst case on device was ~1.2 s for a cold tile on a
         * slow CDN node, so this leaves headroom without letting a hung connection block the binder
         * for an unpleasant amount of time.
         */
        private const val PREVIEW_SLOW_WAIT_MS = 4000L

        /**
         * How many in-flight transfers a page of previews may run at once.
         *
         * The picker asks for a full screen at a time; running all of them in parallel starves the
         * CDN connection pool and the process' own image pipeline. Six keeps the pipeline fed.
         */
        private const val PREVIEW_POOL_SIZE = 6

        /** Upper bound for `cmp_media`; oldest files are evicted beyond this. */
        private const val MEDIA_CACHE_MAX_BYTES = 300L * 1024 * 1024

        /** Picker extra indicating MediaStore-sized grid thumbnails vs fullscreen preview. */
        private const val EXTRA_MEDIASTORE_THUMB = "android.provider.extra.MEDIASTORE_THUMB"

        /** Max bounding edge (px) for grid thumbnails when `EXTRA_MEDIASTORE_THUMB` is absent. */
        private const val THUMB_MAX_EDGE_PX = 768

        /** Per-media mutexes serializing full-resolution / video downloads (shared with `onOpenMedia`). */
        private val mediaMutexes = ConcurrentHashMap<String, Mutex>()

        /**
         * Classifies an `onOpenPreview` call as a grid thumbnail (`true`) or a full-screen
         * preview (`false`).
         *
         * - When `EXTRA_MEDIASTORE_THUMB` is present (`com.google.android.photopicker`), it is
         *   authoritative (`true` for 478x478 grid tiles, `false` for 2256x1818 photo previews and
         *   2256x2256 ExoPlayer video previews).
         * - When it is absent (legacy AOSP pickers), only `EXTRA_PREVIEW_THUMBNAIL=true` paired
         *   with thumbnail-scale bounds (or unspecified bounds) counts as a grid thumbnail.
         */
        internal fun isGridThumbnailRequest(
            width: Int,
            height: Int,
            previewThumbnail: Boolean,
            mediaStoreThumb: Boolean?
        ): Boolean {
            if (mediaStoreThumb != null) return mediaStoreThumb
            if (!previewThumbnail) return false
            val maxEdge = maxOf(width, height)
            return maxEdge <= 0 || maxEdge <= THUMB_MAX_EDGE_PX
        }

        /**
         * Must stay byte-identical to `ICloudPhotoKeyer.key()`:
         * `"icloud_${recordName}_${quality.lowercase()}"`.
         */
        private const val COIL_THUMB_KEY = "icloud_%s_thumb"
        private const val COIL_MED_KEY = "icloud_%s_med"
        private const val COIL_ORIGINAL_KEY = "icloud_%s_original"

        /**
         * Per-media download locks.
         *
         * The picker issues the same preview dozens of times while scrolling (Glide retries on
         * recycle), and without coalescing each one would start its own CDN download of the same
         * file. Entries are never removed: the set is bounded by the number of photos the user
         * actually scrolled past, and each value is a few dozen bytes.
         */
        private val previewLocks = ConcurrentHashMap<String, ReentrantLock>()

        /**
         * Bounded pool that owns the actual transfers.
         *
         * Deliberately small: the picker asks for a full screen of tiles at once, and letting ~50
         * downloads run in parallel starves the binder threads and the CDN connection pool. Six
         * matches the "number of thumbnails a fast fling can legitimately consume" window.
         */
        private val previewDownloadPool: ExecutorService =
            Executors.newFixedThreadPool(PREVIEW_POOL_SIZE)

        /** Downloads queued but not yet finished, so the same asset is never fetched twice. */
        private val inFlightDownloads = ConcurrentHashMap<String, Future<*>>()

        /**
         * How many masters [scheduleUrlWarmUp] re-mints in one batch.
         *
         * Each batch costs one `/records/lookup`, and this runs once per exposed page, so the
         * bound is what keeps a deep scroll from turning into a lookup storm. It is set to the
         * default page size — a page is exactly the set of tiles the picker is about to ask for,
         * so there is nothing to gain from warming more than one page ahead.
         */
        private const val WARM_UP_BATCH = 120


        /**
         * Fallback page size when the picker does not send `EXTRA_PAGE_SIZE`.
         *
         * Matches AOSP's own default; the picker normally sends one explicitly.
         */
        private const val DEFAULT_PAGE_SIZE = 1000

        /** Upper bound so a malformed extras bundle cannot ask for the entire library at once. */
        private const val MAX_PAGE_SIZE = 2000

        /**
         * MIME type for a picker row: what the media **is**, not what [onOpenPreview] returns.
         *
         * Pure over `(filename, mediaType)` so it can be unit-tested off-device — see
         * `MediaMimeTypeTest`. The reasoning lives on [ICloudMediaProvider.resolveMimeType]; this
         * only encodes the table.
         *
         * Videos keep a video MIME because the picker derives the item's very *type* from this
         * column: reporting `image/jpeg` for a video made it show up as a photo (no duration
         * badge, no video classification). `onOpenPreview` compensates by serving a real video
         * container for those rows, so `VideoDecoder` has bytes it can read.
         *
         * `.heic` is reported as `image/jpeg` because its `thumbUrl` is a server-transcoded JPEG.
         * That costs nothing: the item is a photo either way, and the original HEIC reaches the
         * caller through `onOpenMedia`.
         */
        /**
         * Returns the `STANDARD_MIME_TYPE_EXTENSION` column value for a picker row so Live Photos
         * display the Motion Photo badge and are treated as Motion Photos on preview & selection.
         */
        internal fun standardMimeTypeExtensionFor(
            mediaType: String,
            videoComplUrl: String? = null
        ): Int {
            if (mediaType.equals("VIDEO", ignoreCase = true)) {
                return CloudMediaProviderContract.MediaColumns.STANDARD_MIME_TYPE_EXTENSION_NONE
            }
            val isLivePhoto = mediaType.equals("LIVE_PHOTO", ignoreCase = true) ||
                !videoComplUrl.isNullOrBlank()
            return if (isLivePhoto) {
                CloudMediaProviderContract.MediaColumns.STANDARD_MIME_TYPE_EXTENSION_MOTION_PHOTO
            } else {
                CloudMediaProviderContract.MediaColumns.STANDARD_MIME_TYPE_EXTENSION_NONE
            }
        }

        /**
         * Byte size reported in `MediaColumns.SIZE_BYTES` for a picker row.
         *
         * MediaProvider creates a sparse FUSE file sized to `picker.db.size_bytes` via
         * `SyntheticPathUtils.createSparseFile`, which hard-caps reads through
         * `/storage/emulated/0/.transforms/synthetic/picker/...` even when `onOpenMedia` returns
         * a larger file descriptor.
         *
         * For `LIVE_PHOTO`, `onOpenMedia` packs the still image (decoding `.heic` to JPEG Q95) +
         * XMP metadata + companion `.mov` into a single `.motion.jpg`, which is 2.6x–6.5x larger
         * than `asset.size`. Reporting raw `asset.size` caused FUSE to truncate the JPEG mid-scan,
         * rendering the bottom ~45% pure black.
         *
         * Also clamps to `>= 1` because MediaProvider's SQLite schema enforces
         * `CHECK(size_bytes > 0)`.
         */
        internal fun reportedSizeBytesFor(
            mediaType: String,
            filename: String,
            itemType: String = "",
            size: Long,
            videoComplUrl: String? = null,
            videoComplSize: Long = 0L,
            width: Int = 0,
            height: Int = 0,
            cachedMotionBytes: Long = 0L
        ): Long {
            if (mediaType.equals("VIDEO", ignoreCase = true)) {
                return size.coerceAtLeast(1L)
            }
            val isLivePhoto = mediaType.equals("LIVE_PHOTO", ignoreCase = true) ||
                !videoComplUrl.isNullOrBlank()
            if (!isLivePhoto) {
                return size.coerceAtLeast(1L)
            }
            if (cachedMotionBytes > 0L) {
                return cachedMotionBytes
            }

            val lowerName = filename.lowercase()
            val lowerItemType = itemType.lowercase()
            val isJpegSource = lowerName.endsWith(".jpg") ||
                lowerName.endsWith(".jpeg") ||
                lowerItemType.contains("jpeg")

            val stillUpperBound = if (isJpegSource && size > 0L) {
                size
            } else {
                val pixels = if (width > 0 && height > 0) width.toLong() * height.toLong() else 0L
                maxOf(size * 4L, (pixels * 3L) / 4L, 2L * 1024L * 1024L)
            }

            val videoUpperBound = if (videoComplSize > 0L) {
                videoComplSize
            } else {
                maxOf(size * 5L, 20L * 1024L * 1024L)
            }

            val xmpAndExifOverhead = 8192L
            return (stillUpperBound + videoUpperBound + xmpAndExifOverhead).coerceAtLeast(1L)
        }

        internal fun mimeTypeFor(filename: String, mediaType: String): String {
            val name = filename.lowercase()
            val isVideo = mediaType.equals("VIDEO", ignoreCase = true)
            return when {
                isVideo -> when {
                    name.endsWith(".mov") -> "video/quicktime"
                    name.endsWith(".m4v") -> "video/x-m4v"
                    else -> "video/mp4"
                }
                // Live Photos are delivered as stills; the motion part never reaches the picker.
                name.endsWith(".png") -> "image/png"
                name.endsWith(".webp") -> "image/webp"
                name.endsWith(".gif") -> "image/gif"
                else -> "image/jpeg"
            }
        }
    }
}
