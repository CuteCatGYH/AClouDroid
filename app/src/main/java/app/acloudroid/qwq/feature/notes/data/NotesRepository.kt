package app.acloudroid.qwq.feature.notes.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.getup.icloudcore.Icloudcore
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.lock.DataMutationLock
import app.acloudroid.qwq.data.session.SessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class NotesSyncSummary(
    val syncedZones: Int,
    val totalRecords: Int,
    val notesUpdated: Int,
)

class NotesRepository(
    private val appContext: Context,
    private val db: NotesDatabase,
    private val mediaCache: NotesMediaCache,
    private val sessionManager: SessionManager,
    private val dataMutationLock: DataMutationLock,
) {
    private val dao = db.notesDao()
    private val isWiping = AtomicBoolean(false)
    private val lastSyncCompletedMs = AtomicLong(0L)
    private val inFlightRefreshes = ConcurrentHashMap<String, CompletableDeferred<Result<Unit>>>()

    // -------------------------------------------------------------------------
    // Reactive Room Flows
    // -------------------------------------------------------------------------

    fun observeActiveFolders(): Flow<List<NoteFolderEntity>> = dao.observeActiveFolders()

    fun observeAllActiveNotes(query: String): Flow<List<NoteEntity>> =
        dao.observeAllActiveNotes(query.trim())

    fun observeNotesInFolder(folderId: String, query: String): Flow<List<NoteEntity>> =
        dao.observeNotesInFolder(folderId, query.trim())

    fun observeTrashedNotes(query: String): Flow<List<NoteEntity>> =
        dao.observeTrashedNotes(query.trim())

    fun observeActiveNotesCount(): Flow<Int> = dao.observeActiveNotesCount()

    fun observeSharedNotes(query: String): Flow<List<NoteEntity>> =
        dao.observeSharedNotes(query.trim())

    fun observeSharedNotesCount(): Flow<Int> = dao.observeSharedNotesCount()

    fun observeTrashedNotesCount(): Flow<Int> = dao.observeTrashedNotesCount()

    fun observeFolderNoteCounts(): Flow<Map<String, Int>> =
        dao.observeFolderNoteCounts().map { rows ->
            rows.associate { it.folderId to it.noteCount }
        }

    fun observeNoteById(recordName: String): Flow<NoteEntity?> = dao.observeNoteById(recordName)

    fun observeAttachmentsForNote(noteId: String): Flow<List<NoteAttachmentEntity>> =
        dao.observeAttachmentsForNote(noteId)

    fun observeMediaForNote(noteId: String): Flow<List<NoteMediaEntity>> =
        dao.observeMediaForNote(noteId)

    fun observeInlineAttachmentsForNote(noteId: String): Flow<List<NoteInlineAttachmentEntity>> =
        dao.observeInlineAttachmentsForNote(noteId)

    // -------------------------------------------------------------------------
    // Logout / Wipe Lifecycle
    // -------------------------------------------------------------------------

    private val _wipeGeneration = MutableStateFlow(0L)
    val wipeGeneration: StateFlow<Long> = _wipeGeneration.asStateFlow()

    fun beginWipe() {
        isWiping.set(true)
        inFlightRefreshes.clear()
        lastSyncCompletedMs.set(0L)
        _wipeGeneration.value += 1L
    }

    fun endWipe() {
        isWiping.set(false)
    }

    suspend fun wipeAllData(): Boolean = withContext(Dispatchers.IO) {
        try {
            dataMutationLock.withLock {
                db.clearAllTables()
                mediaCache.clearAll()
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "wipeAllData failed", e)
            false
        }
    }

    // -------------------------------------------------------------------------
    // Session Guarantee
    // -------------------------------------------------------------------------

    suspend fun ensureGoSession(force: Boolean = false): Result<Unit> =
        withContext(Dispatchers.IO) {
            sessionManager.sessionMutex.withLock {
                if (isWiping.get()) {
                    return@withLock Result.failure(IllegalStateException("Logout wipe in progress"))
                }
                try {
                    if (!force) {
                        val summaryJson = runCatching {
                            JSONObject(Icloudcore.getSessionStateSummary())
                        }.getOrNull()
                        val hasActiveSession = summaryJson != null &&
                            summaryJson.optBoolean("hasAuthToken", false) &&
                            summaryJson.optString("ckDatabaseURL", "").isNotBlank()
                        if (hasActiveSession) {
                            return@withLock Result.success(Unit)
                        }
                    }

                    Log.i(TAG, "Initializing Go session for Notes (force=$force)...")
                    var cookieStr = sessionManager.getCookieString()
                    if (cookieStr.isNullOrBlank()) {
                        cookieStr = sessionManager.trySyncFreshCookiesFromWeb()
                    }
                    if (cookieStr.isNullOrBlank()) {
                        return@withLock Result.failure(
                            Exception(appContext.getString(R.string.auth_err_missing_cookie))
                        )
                    }

                    var jsonResult = Icloudcore.initSession(cookieStr, sessionManager.isChinaMainland())
                    var json = JSONObject(jsonResult)
                    if (!json.optBoolean("success", false)) {
                        val freshWebCookie = sessionManager.trySyncFreshCookiesFromWeb()
                        if (!freshWebCookie.isNullOrBlank() && freshWebCookie != cookieStr) {
                            jsonResult = Icloudcore.initSession(freshWebCookie, sessionManager.isChinaMainland())
                            json = JSONObject(jsonResult)
                        }
                    }

                    if (!json.optBoolean("success", false)) {
                        val code = json.optString("errorCode", "")
                        val rawErr = json.optString("errorMessage", "")
                        val errMsg = if (code == "AUTH_EXPIRED" || rawErr.contains("401")) {
                            val deadToken = sessionManager.extractAuthTokenValue(cookieStr)
                            sessionManager.invalidateToken(deadToken)
                            appContext.getString(R.string.auth_err_expired)
                        } else {
                            rawErr.ifBlank { appContext.getString(R.string.auth_err_session_init_failed) }
                        }
                        return@withLock Result.failure(Exception(errMsg))
                    }

                    val dsid = json.optString("dsid", "")
                    val ckUrl = json.optString("ckDatabaseUrl", "")
                    if (dsid.isNotBlank() && ckUrl.isNotBlank()) {
                        sessionManager.updateRouteInfo(dsid, ckUrl)
                    }
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "ensureGoSession error", e)
                    Result.failure(e)
                }
            }
        }

    // -------------------------------------------------------------------------
    // Incremental Sync (Private + Shared)
    // -------------------------------------------------------------------------

    suspend fun syncIncrementalIfStale(
        minIntervalMs: Long = SYNC_THROTTLE_MS,
        forceFull: Boolean = false,
    ): Result<NotesSyncSummary> {
        val last = lastSyncCompletedMs.get()
        val now = System.currentTimeMillis()
        if (!forceFull && minIntervalMs > 0 && last > 0L && (now - last) < minIntervalMs) {
            return Result.success(NotesSyncSummary(syncedZones = 0, totalRecords = 0, notesUpdated = 0))
        }
        return syncIncremental(forceFull = forceFull)
    }

    suspend fun syncIncremental(forceFull: Boolean = false): Result<NotesSyncSummary> =
        withContext(Dispatchers.IO) {
            if (isWiping.get()) {
                return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
            }
            if (sessionManager.isDemoMode) {
                lastSyncCompletedMs.set(System.currentTimeMillis())
                return@withContext Result.success(NotesSyncSummary(syncedZones = 1, totalRecords = 0, notesUpdated = 0))
            }
            ensureGoSession().getOrElse { return@withContext Result.failure(it) }

            try {
                var totalZones = 0
                var totalRecords = 0
                var totalNotesUpdated = 0

                val privateZonesRaw = withAuthRetry { Icloudcore.listNotesZones("private") }
                val privateZonesParsed = NotesJsonParser.parseZonesList(privateZonesRaw)
                val privateZoneInfo = privateZonesParsed.getOrNull()
                val privateReady = privateZoneInfo?.first ?: true
                val extraPrivateZones = privateZoneInfo?.second
                    ?.filter { it.zoneName != DEFAULT_ZONE_NAME && it.zoneName != "_defaultZone" && it.zoneName != "Metadata" }
                    .orEmpty()

                // 1. Sync private Notes zone when initialized on this account, followed by any custom private zones.
                if (privateReady) {
                    val privateStats = syncSingleZone(
                        scope = "private",
                        zoneName = DEFAULT_ZONE_NAME,
                        ownerRecordName = "",
                        forceFull = forceFull,
                    ).getOrElse { return@withContext Result.failure(it) }
                    totalZones += 1
                    totalRecords += privateStats.first
                    totalNotesUpdated += privateStats.second
                } else {
                    Log.i(TAG, "Private Notes zone is not initialized on this account yet; skipping default zone sync")
                }

                for (pz in extraPrivateZones) {
                    if (isWiping.get()) break
                    syncSingleZone(
                        scope = "private",
                        zoneName = pz.zoneName,
                        ownerRecordName = pz.ownerRecordName,
                        forceFull = forceFull,
                    ).onSuccess { stats ->
                        totalZones += 1
                        totalRecords += stats.first
                        totalNotesUpdated += stats.second
                    }.onFailure { err ->
                        Log.w(TAG, "Custom private zone ${pz.zoneName} sync failed: ${err.message}")
                    }
                }

                // 2. Discover and sync any shared Notes zones (non-fatal if none).
                val sharedZonesResult = withAuthRetry {
                    Icloudcore.listNotesZones("shared")
                }
                val sharedParsed = NotesJsonParser.parseZonesList(sharedZonesResult)
                sharedParsed.onSuccess { (_, sharedZones) ->
                    for (z in sharedZones) {
                        if (isWiping.get()) break
                        syncSingleZone(
                            scope = "shared",
                            zoneName = z.zoneName,
                            ownerRecordName = z.ownerRecordName,
                            forceFull = forceFull,
                        ).onSuccess { stats ->
                            totalZones += 1
                            totalRecords += stats.first
                            totalNotesUpdated += stats.second
                        }.onFailure { err ->
                            Log.w(TAG, "Shared zone ${z.zoneName} (${z.ownerRecordName}) sync failed: ${err.message}")
                        }
                    }
                }.onFailure { err ->
                    Log.w(TAG, "listNotesZones(shared) failed: ${err.message}")
                }

                // Backfill structured tableJson for pre-migration com.apple.notes.table attachments if needed.
                runCatching { backfillMissingTableJson() }

                lastSyncCompletedMs.set(System.currentTimeMillis())
                Result.success(
                    NotesSyncSummary(
                        syncedZones = totalZones,
                        totalRecords = totalRecords,
                        notesUpdated = totalNotesUpdated,
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "syncIncremental failed", e)
                Result.failure(e)
            }
        }

    private suspend fun syncSingleZone(
        scope: String,
        zoneName: String,
        ownerRecordName: String,
        forceFull: Boolean,
    ): Result<Pair<Int, Int>> {
        val zoneKey = NoteSyncStateEntity.key(scope, zoneName, ownerRecordName)
        var syncToken = if (forceFull) "" else (dao.getSyncState(zoneKey)?.syncToken ?: "")
        var totalRecords = 0
        var totalNotes = 0

        for (page in 0 until MAX_SYNC_PAGES) {
            if (isWiping.get()) {
                return Result.failure(IllegalStateException("Logout wipe in progress"))
            }
            val rawJson = withAuthRetry {
                Icloudcore.fetchNotesChanges(scope, zoneName, ownerRecordName, syncToken, SYNC_PAGE_LIMIT.toLong())
            }
            val batch = NotesJsonParser.parseChangesBatch(rawJson)
            if (!batch.success) {
                if (isZoneNotFoundError(batch.errorCode, batch.errorMessage)) {
                    if (scope == "shared") {
                        Log.i(TAG, "Shared notes zone no longer exists ($zoneKey); skipping")
                        return Result.success(totalRecords to totalNotes)
                    }
                    if (zoneName == DEFAULT_ZONE_NAME) {
                        val recheck = runCatching {
                            withAuthRetry { Icloudcore.listNotesZones("private") }
                        }.getOrNull()?.let { NotesJsonParser.parseZonesList(it).getOrNull() }
                        if (recheck != null && !recheck.first) {
                            Log.i(TAG, "Private Notes zone does not exist on this account; skipping sync")
                            return Result.success(0 to 0)
                        }
                    }
                }
                return Result.failure(
                    NotesApiException(
                        batch.errorCode,
                        batch.httpStatus,
                        batch.errorMessage.ifBlank { "Notes sync error" },
                    )
                )
            }

            if (isWiping.get()) {
                return Result.failure(IllegalStateException("Logout wipe in progress"))
            }

            dataMutationLock.withLock {
                if (isWiping.get()) return@withLock
                val nextState = if (batch.syncToken.isNotBlank()) {
                    NoteSyncStateEntity(
                        zoneKey = zoneKey,
                        scope = scope,
                        zoneName = zoneName,
                        ownerRecordName = ownerRecordName,
                        syncToken = batch.syncToken,
                        lastSyncAt = System.currentTimeMillis(),
                    )
                } else {
                    null
                }
                dao.applyChangesBatch(batch, nextState)
            }

            totalRecords += batch.rawCount
            totalNotes += batch.notes.size

            if (batch.syncToken.isNotBlank()) {
                syncToken = batch.syncToken
            }
            val shareIds = (
                batch.folders.mapNotNull { f -> f.shareRecordName.takeIf { it.isNotBlank() && f.shareOwnerName.isBlank() } } +
                    batch.notes.mapNotNull { n -> n.shareRecordName.takeIf { it.isNotBlank() && n.shareOwnerName.isBlank() } }
                ).distinct()
            if (shareIds.isNotEmpty() && !isWiping.get()) {
                runCatching {
                    refreshRecordsUrls(
                        scope = scope,
                        zoneName = zoneName,
                        ownerRecordName = ownerRecordName,
                        recordNames = shareIds,
                    )
                }
            }
            if (!batch.moreComing) {
                break
            }
        }
        return Result.success(totalRecords to totalNotes)
    }

    // -------------------------------------------------------------------------
    // 12-Minute cvws URL Refresh + Media Download
    // -------------------------------------------------------------------------

    suspend fun refreshRecordsUrls(
        scope: String,
        zoneName: String,
        ownerRecordName: String,
        recordNames: List<String>,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanNames = recordNames.filter { it.isNotBlank() }.distinct()
        if (cleanNames.isEmpty()) return@withContext Result.success(Unit)
        if (isWiping.get()) return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))

        val coalesceKey = "$scope::$zoneName::$ownerRecordName::${cleanNames.sorted().joinToString(",")}"
        val freshDeferred = CompletableDeferred<Result<Unit>>()
        val existing = inFlightRefreshes.putIfAbsent(coalesceKey, freshDeferred)
        if (existing != null) {
            return@withContext existing.await()
        }

        val outcome = try {
            ensureGoSession().getOrElse { throw it }
            val namesJson = JSONArray(cleanNames).toString()
            val raw = withAuthRetry {
                Icloudcore.lookupNotesRecords(scope, zoneName, ownerRecordName, namesJson)
            }
            val batch = NotesJsonParser.parseChangesBatch(raw)
            if (!batch.success) {
                throw NotesApiException(batch.errorCode, batch.httpStatus, batch.errorMessage)
            }
            if (!isWiping.get()) {
                dataMutationLock.withLock {
                    if (!isWiping.get()) {
                        dao.applyChangesBatch(batch, syncState = null)
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            inFlightRefreshes.remove(coalesceKey, freshDeferred)
            freshDeferred.cancel(e)
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

        inFlightRefreshes.remove(coalesceKey, freshDeferred)
        freshDeferred.complete(outcome)
        outcome
    }

    /**
     * Backfills structured `tableJson` for `com.apple.notes.table` rows synced prior to schema/parser
     * support by fetching fresh full Attachment records via CloudKit `records/lookup`.
     */
    suspend fun backfillMissingTableJson(noteId: String? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (isWiping.get()) {
                return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
            }
            val missing = if (noteId.isNullOrBlank()) {
                dao.getTableAttachmentsMissingJson()
            } else {
                dao.getTableAttachmentsMissingJsonForNote(noteId)
            }
            if (missing.isEmpty()) {
                return@withContext Result.success(Unit)
            }
            var firstErr: Throwable? = null
            val grouped = missing.groupBy { Triple(it.scope, it.zoneName, it.ownerRecordName) }
            for ((zoneKey, items) in grouped) {
                val (scope, zoneName, ownerRecordName) = zoneKey
                items.chunked(80).forEach { chunk ->
                    val res = refreshRecordsUrls(
                        scope = scope,
                        zoneName = zoneName,
                        ownerRecordName = ownerRecordName,
                        recordNames = chunk.map { it.recordName },
                    )
                    if (res.isFailure && firstErr == null) {
                        firstErr = res.exceptionOrNull()
                    }
                }
            }
            val err = firstErr
            if (err != null) Result.failure(err) else Result.success(Unit)
        }

    /**
     * Resolves a fresh local cached [File] for an Attachment's primary [NoteMediaEntity]
     * (images or voice memos), refreshing its signed `cvws` URL if older than 12 minutes.
     */
    suspend fun downloadMediaToCache(
        media: NoteMediaEntity,
        extensionHint: String = "",
    ): Result<File> = withContext(Dispatchers.IO) {
        val ext = inferExtension(media.filename, extensionHint)
        val cacheFile = mediaCache.fileForKey("media:${media.recordName}", ext)
        if (cacheFile.exists() && cacheFile.length() > 0L &&
            (media.assetSize <= 0L || cacheFile.length() == media.assetSize)
        ) {
            return@withContext Result.success(cacheFile)
        }

        var currentMedia = media
        val now = System.currentTimeMillis()
        if (currentMedia.assetUrl.isBlank() || now - currentMedia.urlUpdatedAt > URL_MAX_AGE_MS) {
            refreshRecordsUrls(
                scope = currentMedia.scope,
                zoneName = currentMedia.zoneName,
                ownerRecordName = currentMedia.ownerRecordName,
                recordNames = listOf(currentMedia.recordName),
            )
            currentMedia = dao.getMediaById(currentMedia.recordName) ?: currentMedia
        }

        if (currentMedia.assetUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Missing download URL for media ${currentMedia.recordName}"))
        }

        val firstAttempt = performGoDownload(currentMedia.assetUrl, cacheFile, currentMedia.assetSize)
        if (firstAttempt.isSuccess) return@withContext firstAttempt

        // URL may have just expired on CDN; refresh once and retry.
        refreshRecordsUrls(
            scope = currentMedia.scope,
            zoneName = currentMedia.zoneName,
            ownerRecordName = currentMedia.ownerRecordName,
            recordNames = listOf(currentMedia.recordName),
        ).getOrElse { return@withContext firstAttempt }

        val refreshed = dao.getMediaById(currentMedia.recordName) ?: return@withContext firstAttempt
        if (refreshed.assetUrl.isBlank()) return@withContext firstAttempt
        performGoDownload(refreshed.assetUrl, cacheFile, refreshed.assetSize)
    }

    /**
     * Resolves a local cached [File] for an Attachment preview image (PaperKit `PreviewImages` or `FallbackImage`)
     * or `Note.firstAttachmentThumbUrl`.
     */
    suspend fun downloadAttachmentPreviewToCache(
        attachment: NoteAttachmentEntity,
        darkMode: Boolean,
    ): Result<File> = withContext(Dispatchers.IO) {
        val picked = pickPreviewImage(attachment, darkMode)
            ?: return@withContext Result.failure(IllegalStateException("No preview URL for ${attachment.recordName}"))
        val cacheKey = "preview:${attachment.recordName}:${picked.appearance}:${picked.checksum.ifBlank { "default" }}"
        val cacheFile = mediaCache.fileForKey(cacheKey, "png")
        if (cacheFile.exists() && cacheFile.length() > 0L &&
            (picked.size <= 0L || cacheFile.length() == picked.size)
        ) {
            return@withContext Result.success(cacheFile)
        }

        var urlToFetch = picked.url
        var sizeToExpect = picked.size
        val now = System.currentTimeMillis()
        if (urlToFetch.isBlank() || now - attachment.urlUpdatedAt > URL_MAX_AGE_MS) {
            refreshRecordsUrls(
                scope = attachment.scope,
                zoneName = attachment.zoneName,
                ownerRecordName = attachment.ownerRecordName,
                recordNames = listOf(attachment.recordName),
            )
            val updated = dao.getAttachmentById(attachment.recordName)
            val refreshedPick = if (updated != null) pickPreviewImage(updated, darkMode) else null
            if (refreshedPick != null) {
                urlToFetch = refreshedPick.url
                sizeToExpect = refreshedPick.size
            }
        }
        if (urlToFetch.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Preview URL blank for ${attachment.recordName}"))
        }

        val firstAttempt = performGoDownload(urlToFetch, cacheFile, sizeToExpect)
        if (firstAttempt.isSuccess) return@withContext firstAttempt

        refreshRecordsUrls(
            scope = attachment.scope,
            zoneName = attachment.zoneName,
            ownerRecordName = attachment.ownerRecordName,
            recordNames = listOf(attachment.recordName),
        ).getOrElse { return@withContext firstAttempt }

        val updated = dao.getAttachmentById(attachment.recordName) ?: return@withContext firstAttempt
        val refreshedPick = pickPreviewImage(updated, darkMode) ?: return@withContext firstAttempt
        performGoDownload(refreshedPick.url, cacheFile, refreshedPick.size)
    }

    suspend fun downloadNoteThumbToCache(note: NoteEntity): Result<File> =
        withContext(Dispatchers.IO) {
            val cacheFile = mediaCache.fileForKey("thumb:${note.recordName}", "jpg")
            if (cacheFile.exists() && cacheFile.length() > 0L &&
                (note.firstAttachmentThumbSize <= 0L || cacheFile.length() == note.firstAttachmentThumbSize)
            ) {
                return@withContext Result.success(cacheFile)
            }

            var currentNote = note
            val now = System.currentTimeMillis()
            if (currentNote.firstAttachmentThumbUrl.isBlank() || now - currentNote.thumbUpdatedAt > URL_MAX_AGE_MS) {
                refreshRecordsUrls(
                    scope = currentNote.scope,
                    zoneName = currentNote.zoneName,
                    ownerRecordName = currentNote.ownerRecordName,
                    recordNames = listOf(currentNote.recordName),
                )
                currentNote = dao.getNoteById(currentNote.recordName) ?: currentNote
            }
            if (currentNote.firstAttachmentThumbUrl.isBlank()) {
                return@withContext Result.failure(IllegalStateException("No thumbnail URL"))
            }

            val firstAttempt = performGoDownload(
                currentNote.firstAttachmentThumbUrl,
                cacheFile,
                currentNote.firstAttachmentThumbSize,
            )
            if (firstAttempt.isSuccess) return@withContext firstAttempt

            refreshRecordsUrls(
                scope = currentNote.scope,
                zoneName = currentNote.zoneName,
                ownerRecordName = currentNote.ownerRecordName,
                recordNames = listOf(currentNote.recordName),
            ).getOrElse { return@withContext firstAttempt }

            val refreshed = dao.getNoteById(currentNote.recordName) ?: return@withContext firstAttempt
            if (refreshed.firstAttachmentThumbUrl.isBlank()) return@withContext firstAttempt
            performGoDownload(refreshed.firstAttachmentThumbUrl, cacheFile, refreshed.firstAttachmentThumbSize)
        }

    fun getShareableUri(file: File): Uri =
        FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)

    private fun pickPreviewImage(attachment: NoteAttachmentEntity, darkMode: Boolean): NotePreviewImageModel? {
        val list = NotesJsonParser.parsePreviewImagesJson(attachment.previewImagesJson)
        if (list.isNotEmpty()) {
            val wantedAppearance = if (darkMode) {
                NotePreviewImageModel.APPEARANCE_DARK
            } else {
                NotePreviewImageModel.APPEARANCE_LIGHT
            }
            return list.firstOrNull { it.appearance == wantedAppearance } ?: list.first()
        }
        if (attachment.fallbackImageUrl.isNotBlank()) {
            return NotePreviewImageModel(
                url = attachment.fallbackImageUrl,
                size = 0L,
                appearance = NotePreviewImageModel.APPEARANCE_LIGHT,
            )
        }
        return null
    }

    private fun performGoDownload(url: String, destFile: File, @Suppress("UNUSED_PARAMETER") expectedSize: Long): Result<File> {
        val tmpFile = mediaCache.tempFileFor(destFile)
        return try {
            val downloadId = "notes-${UUID.randomUUID()}"
            val resolvedUrl = url.replace("\${f}", Uri.encode(destFile.name))
            val raw = Icloudcore.downloadToFileWithID(resolvedUrl, tmpFile.absolutePath, 0L, downloadId)
            val json = JSONObject(raw)
            if (!json.optBoolean("success", false)) {
                tmpFile.delete()
                val errCode = json.optString("errorCode", "")
                val httpStatus = json.optInt("httpStatus", 0)
                val errMsg = json.optString("errorMessage", "Download failed")
                Log.w(TAG, "Go download failed ($errCode/$httpStatus): $errMsg")
                return Result.failure(NotesApiException(errCode, httpStatus, errMsg))
            }
            if (!tmpFile.exists() || tmpFile.length() == 0L) {
                tmpFile.delete()
                return Result.failure(IllegalStateException("Downloaded file is empty"))
            }
            if (destFile.exists()) destFile.delete()
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
                tmpFile.delete()
            }
            mediaCache.trimIfNeeded(protectedFile = destFile)
            Result.success(destFile)
        } catch (e: CancellationException) {
            tmpFile.delete()
            throw e
        } catch (e: Exception) {
            tmpFile.delete()
            Log.w(TAG, "Go download exception", e)
            Result.failure(e)
        }
    }

    private suspend inline fun withAuthRetry(crossinline call: () -> String): String {
        val first = call()
        val json = runCatching { JSONObject(first) }.getOrNull() ?: return first
        if (json.optBoolean("success", false)) return first
        val errorCode = json.optString("errorCode", "")
        if (errorCode == "AUTH_EXPIRED" || errorCode == "ZONE_EXPIRED") {
            val reauth = ensureGoSession(force = true)
            if (reauth.isSuccess) {
                return call()
            }
        }
        return first
    }

    private fun inferExtension(filename: String, hint: String): String {
        val fromName = filename.substringAfterLast('.', "").lowercase()
        if (fromName.isNotBlank() && fromName.length <= 6) return fromName
        return when {
            hint.contains("m4a") || hint.contains("mpeg-4-audio") -> "m4a"
            hint.contains("heic") -> "heic"
            hint.contains("jpeg") || hint.contains("jpg") -> "jpg"
            hint.contains("png") -> "png"
            hint.contains("pdf") -> "pdf"
            else -> "bin"
        }
    }

    // -------------------------------------------------------------------------
    // N2 Write / CRDT Edit / Upload Operations
    // -------------------------------------------------------------------------

    suspend fun getNoteById(recordName: String): NoteEntity? = withContext(Dispatchers.IO) {
        dao.getNoteById(recordName)
    }

    suspend fun getOrCreateClientReplicaUuid(): String = withContext(Dispatchers.IO) {
        val existing = dao.getSyncState(NoteSyncStateEntity.CLIENT_REPLICA_KEY)?.clientReplicaUuid.orEmpty()
        if (existing.matches(HEX_32_REGEX)) {
            return@withContext existing.lowercase()
        }
        val created = UUID.randomUUID().toString().replace("-", "").lowercase()
        dataMutationLock.withLock {
            val recheck = dao.getSyncState(NoteSyncStateEntity.CLIENT_REPLICA_KEY)?.clientReplicaUuid.orEmpty()
            if (recheck.matches(HEX_32_REGEX)) {
                return@withLock
            }
            dao.insertSyncState(
                NoteSyncStateEntity(
                    zoneKey = NoteSyncStateEntity.CLIENT_REPLICA_KEY,
                    scope = "meta",
                    zoneName = "meta",
                    clientReplicaUuid = created,
                    lastSyncAt = System.currentTimeMillis(),
                )
            )
        }
        created
    }

    suspend fun createNote(
        folderId: String = NoteFolderEntity.DEFAULT_FOLDER_ID,
        initialDocument: NoteDocumentModel = NoteDocumentModel(
            plainText = "",
            paragraphs = listOf(NoteParagraphModel(styleType = NoteParagraphStyles.TITLE)),
        ),
    ): Result<NoteEntity> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        if (sessionManager.isDemoMode) {
            val targetFolderId = folderId.ifBlank { NoteFolderEntity.DEFAULT_FOLDER_ID }
            val nowMs = System.currentTimeMillis()
            val (title, snippet) = NotesRichDocumentSerializer.deriveTitleAndSnippet(initialDocument)
            val demoNote = NoteEntity(
                recordName = "demo_note_$nowMs",
                title = title,
                snippet = snippet,
                plainText = NotesRichDocumentSerializer.buildPlainText(initialDocument),
                documentJson = NotesRichDocumentSerializer.toJsonString(initialDocument),
                folderId = targetFolderId,
                creationTime = nowMs,
                modTime = nowMs,
                hasNoteBody = true,
            )
            dataMutationLock.withLock { dao.insertNote(demoNote) }
            return@withContext Result.success(demoNote)
        }
        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        val targetFolderId = folderId.ifBlank { NoteFolderEntity.DEFAULT_FOLDER_ID }
        val targetFolder = dao.getFolderById(targetFolderId)
        if (targetFolder != null && targetFolder.sharePermission.equals("READ_ONLY", ignoreCase = true)) {
            return@withContext Result.failure(IllegalStateException(appContext.getString(R.string.notes_shared_readonly_banner)))
        }
        val scope = targetFolder?.scope?.ifBlank { "private" } ?: "private"
        val zoneName = targetFolder?.zoneName?.ifBlank { DEFAULT_ZONE_NAME } ?: DEFAULT_ZONE_NAME
        val ownerRecordName = targetFolder?.ownerRecordName.orEmpty()
        val replicaHex = getOrCreateClientReplicaUuid()
        val nowMs = System.currentTimeMillis()
        val recordName = UUID.randomUUID().toString().uppercase()
        val (title, snippet) = NotesRichDocumentSerializer.deriveTitleAndSnippet(initialDocument)

        val inputJson = JSONObject().apply {
            put("recordName", recordName)
            put("changeTag", "")
            put("isCreate", true)
            put("title", title)
            put("snippet", snippet)
            put("folderId", targetFolderId)
            put("deletedFlag", false)
            put("creationTimeMs", nowMs)
            put("modTimeMs", nowMs)
            put("foldersModTimeMs", nowMs)
            put("existingRawBase64", "")
            put("replicaUuidHex", replicaHex)
            put("document", NotesRichDocumentSerializer.toJsonObject(initialDocument))
        }

        val raw = withAuthRetry {
            Icloudcore.saveNote(scope, zoneName, ownerRecordName, inputJson.toString())
        }
        val parsed = NotesJsonParser.parseNoteWriteResult(raw).map { serverNote ->
            val withFolder = if (serverNote.folderId.isBlank()) {
                serverNote.copy(folderId = targetFolderId)
            } else {
                serverNote
            }
            dataMutationLock.withLock {
                if (!isWiping.get()) {
                    dao.upsertServerNote(withFolder)
                }
            }
            dao.getNoteById(withFolder.recordName) ?: withFolder
        }
        parsed
    }

    suspend fun saveNoteDocument(
        noteId: String,
        document: NoteDocumentModel,
    ): Result<NoteEntity> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        if (sessionManager.isDemoMode) {
            val current = dao.getNoteById(noteId)
                ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
            val (title, snippet) = NotesRichDocumentSerializer.deriveTitleAndSnippet(document)
            val updated = current.copy(
                title = title,
                snippet = snippet,
                plainText = NotesRichDocumentSerializer.buildPlainText(document),
                documentJson = NotesRichDocumentSerializer.toJsonString(document),
                modTime = System.currentTimeMillis().coerceAtLeast(current.modTime + 1L),
                hasNoteBody = true,
            )
            dataMutationLock.withLock { dao.insertNote(updated) }
            return@withContext Result.success(updated)
        }
        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        var current = dao.getNoteById(noteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
        ensureNoteEditable(current).getOrElse { return@withContext Result.failure(it) }

        val replicaHex = getOrCreateClientReplicaUuid()
        val (title, snippet) = NotesRichDocumentSerializer.deriveTitleAndSnippet(document)
        val docJsonObj = NotesRichDocumentSerializer.toJsonObject(document)

        var lastError: Throwable? = null
        for (attempt in 0..1) {
            val nowMs = System.currentTimeMillis().coerceAtLeast(current.modTime + 1L)
            val inputJson = JSONObject().apply {
                put("recordName", current.recordName)
                put("changeTag", current.changeTag)
                put("isCreate", false)
                put("title", title)
                put("snippet", snippet)
                put("folderId", current.folderId.ifBlank { NoteFolderEntity.DEFAULT_FOLDER_ID })
                put("deletedFlag", current.deletedFlag)
                put("creationTimeMs", current.creationTime)
                put("modTimeMs", nowMs)
                put("foldersModTimeMs", current.foldersModTime)
                put("minSupportedNotesVersion", current.minSupportedNotesVersion)
                put("existingRawBase64", current.textDataRawBase64)
                put("replicaUuidHex", replicaHex)
                put("document", docJsonObj)
            }
            val raw = withAuthRetry {
                Icloudcore.saveNote(current.scope, current.zoneName, current.ownerRecordName, inputJson.toString())
            }
            val res = NotesJsonParser.parseNoteWriteResult(raw)
            if (res.isSuccess) {
                val saved = res.getOrThrow()
                dataMutationLock.withLock {
                    if (!isWiping.get()) {
                        dao.upsertServerNote(saved)
                    }
                }
                return@withContext Result.success(dao.getNoteById(saved.recordName) ?: saved)
            }
            val err = res.exceptionOrNull()
            lastError = err
            if (attempt == 0 && (err as? NotesApiException)?.errorCode == ERR_CONFLICT) {
                refreshRecordsUrls(current.scope, current.zoneName, current.ownerRecordName, listOf(current.recordName))
                current = dao.getNoteById(noteId) ?: break
                continue
            }
            break
        }
        Result.failure(lastError ?: IllegalStateException("Failed to save note"))
    }

    suspend fun toggleChecklistItem(
        noteId: String,
        paragraphIndex: Int,
        done: Boolean,
    ): Result<NoteEntity> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        var current = dao.getNoteById(noteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
        ensureNoteEditable(current).getOrElse { return@withContext Result.failure(it) }

        val snapshotBefore = current
        val parsedDoc = NotesJsonParser.parseDocumentJson(current.documentJson, current.plainText)
        if (paragraphIndex !in parsedDoc.paragraphs.indices) {
            return@withContext Result.failure(IndexOutOfBoundsException("Paragraph index $paragraphIndex out of range"))
        }
        val updatedParagraphs = parsedDoc.paragraphs.toMutableList().apply {
            val target = this[paragraphIndex]
            this[paragraphIndex] = target.copy(
                styleType = NoteParagraphStyles.CHECKLIST,
                todoDone = done,
            )
        }
        val optimisticDoc = parsedDoc.copy(paragraphs = updatedParagraphs)
        val optimisticDocJson = NotesRichDocumentSerializer.toJsonString(optimisticDoc)
        val optimisticNow = System.currentTimeMillis().coerceAtLeast(current.modTime + 1L)
        dataMutationLock.withLock {
            if (!isWiping.get()) {
                dao.insertNote(
                    current.copy(
                        documentJson = optimisticDocJson,
                        modTime = optimisticNow,
                        localDirty = true,
                    )
                )
            }
        }

        ensureGoSession().getOrElse { err ->
            dataMutationLock.withLock {
                if (!isWiping.get()) dao.insertNote(snapshotBefore)
            }
            return@withContext Result.failure(err)
        }

        val replicaHex = getOrCreateClientReplicaUuid()
        var lastError: Throwable? = null
        for (attempt in 0..1) {
            val modMs = System.currentTimeMillis().coerceAtLeast(current.modTime + 1L)
            val inputJson = JSONObject().apply {
                put("recordName", current.recordName)
                put("changeTag", current.changeTag)
                put("existingRawBase64", current.textDataRawBase64)
                put("replicaUuidHex", replicaHex)
                put("paragraphIndex", paragraphIndex)
                put("done", done)
                put("modTimeMs", modMs)
            }
            val raw = withAuthRetry {
                Icloudcore.toggleNoteChecklist(
                    current.scope,
                    current.zoneName,
                    current.ownerRecordName,
                    inputJson.toString(),
                )
            }
            val res = NotesJsonParser.parseNoteWriteResult(raw)
            if (res.isSuccess) {
                val saved = res.getOrThrow()
                dataMutationLock.withLock {
                    if (!isWiping.get()) {
                        dao.upsertServerNote(saved)
                    }
                }
                return@withContext Result.success(dao.getNoteById(saved.recordName) ?: saved)
            }
            val err = res.exceptionOrNull()
            lastError = err
            if (attempt == 0 && (err as? NotesApiException)?.errorCode == ERR_CONFLICT) {
                refreshRecordsUrls(current.scope, current.zoneName, current.ownerRecordName, listOf(current.recordName))
                current = dao.getNoteById(noteId) ?: break
                continue
            }
            break
        }
        dataMutationLock.withLock {
            if (!isWiping.get()) dao.insertNote(snapshotBefore)
        }
        Result.failure(lastError ?: IllegalStateException("Checklist update failed"))
    }

    suspend fun togglePinNote(noteId: String, isPinned: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        var current = dao.getNoteById(noteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
        var currentUser = dao.getAnyFolderOwnerUserRecordName()?.takeIf { it.isNotBlank() }
            ?: dao.getAnyNoteOwnerUserRecordName()?.takeIf { it.isNotBlank() }
            ?: ""
        var ownerUser = resolveOwnerUserRecordName(current)
        if ((ownerUser.isBlank() || currentUser.isBlank()) && current.userSpecificRecordName.isBlank()) {
            refreshRecordsUrls(
                scope = current.scope,
                zoneName = current.zoneName,
                ownerRecordName = current.ownerRecordName,
                recordNames = listOf(NoteFolderEntity.DEFAULT_FOLDER_ID, current.recordName),
            )
            current = dao.getNoteById(noteId) ?: current
            ownerUser = resolveOwnerUserRecordName(current)
            if (currentUser.isBlank()) {
                currentUser = dao.getAnyFolderOwnerUserRecordName()?.takeIf { it.isNotBlank() }
                    ?: dao.getAnyNoteOwnerUserRecordName()?.takeIf { it.isNotBlank() }
                    ?: ""
            }
        }

        var lastError: Throwable? = null
        for (attempt in 0..1) {
            val inputJson = JSONObject().apply {
                put("targetNoteId", current.recordName)
                put("userSpecificRecordName", current.userSpecificRecordName)
                put("userSpecificChangeTag", current.userSpecificChangeTag)
                put("ownerUserRecordName", ownerUser)
                put("currentUserRecordName", currentUser)
                put("isPinned", isPinned)
                put("folderId", current.folderId.ifBlank { NoteFolderEntity.DEFAULT_FOLDER_ID })
            }
            val raw = withAuthRetry {
                Icloudcore.toggleNotePin(current.scope, current.zoneName, current.ownerRecordName, inputJson.toString())
            }
            val res = NotesJsonParser.parsePinWriteResult(raw)
            if (res.isSuccess) {
                val patch = res.getOrThrow()
                dataMutationLock.withLock {
                    if (!isWiping.get()) {
                        dao.updateNotePinState(
                            noteId = noteId,
                            isPinned = patch.isPinned,
                            userSpecificRecordName = patch.recordName,
                            userSpecificChangeTag = patch.changeTag,
                        )
                    }
                }
                return@withContext Result.success(Unit)
            }
            val err = res.exceptionOrNull()
            lastError = err
            if (attempt == 0 && (err as? NotesApiException)?.errorCode == ERR_CONFLICT) {
                val resolvedCurrentUser = currentUser.ifBlank { ownerUser }
                val userSpecName = current.userSpecificRecordName.ifBlank {
                    if (resolvedCurrentUser.isNotBlank()) {
                        val zName = current.zoneName.ifBlank { DEFAULT_ZONE_NAME }
                        if (current.scope == "shared") {
                            "Note_UserSpecific::$resolvedCurrentUser/Shared::$zName::${current.ownerRecordName}::${current.recordName}"
                        } else {
                            "Note_UserSpecific::$resolvedCurrentUser/Private::$zName::$resolvedCurrentUser::${current.recordName}"
                        }
                    } else {
                        ""
                    }
                }
                if (userSpecName.isNotBlank()) {
                    refreshRecordsUrls("private", DEFAULT_ZONE_NAME, "", listOf(userSpecName))
                    current = dao.getNoteById(noteId) ?: break
                    ownerUser = resolveOwnerUserRecordName(current)
                    continue
                }
            }
            break
        }
        Result.failure(lastError ?: IllegalStateException("Pin toggle failed"))
    }

    suspend fun moveNoteToFolder(noteId: String, targetFolderId: String): Result<NoteEntity> =
        moveOrTrashNoteInternal(
            noteId = noteId,
            targetFolderId = targetFolderId.ifBlank { NoteFolderEntity.DEFAULT_FOLDER_ID },
            deletedFlag = false,
        )

    suspend fun trashNote(noteId: String): Result<NoteEntity> =
        moveOrTrashNoteInternal(
            noteId = noteId,
            targetFolderId = NoteFolderEntity.TRASH_FOLDER_ID,
            deletedFlag = true,
        )

    suspend fun restoreNote(
        noteId: String,
        targetFolderId: String = NoteFolderEntity.DEFAULT_FOLDER_ID,
    ): Result<NoteEntity> = moveOrTrashNoteInternal(
        noteId = noteId,
        targetFolderId = targetFolderId.ifBlank { NoteFolderEntity.DEFAULT_FOLDER_ID },
        deletedFlag = false,
    )

    private suspend fun moveOrTrashNoteInternal(
        noteId: String,
        targetFolderId: String,
        deletedFlag: Boolean,
    ): Result<NoteEntity> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        var current = dao.getNoteById(noteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
        if (deletedFlag && current.scope == "shared") {
            return@withContext Result.failure(IllegalStateException("Shared note cannot be moved to Trash by participant"))
        }
        if (!deletedFlag) {
            val targetFolder = dao.getFolderById(targetFolderId)
            val crossZone = if (targetFolder != null) {
                targetFolder.scope != current.scope ||
                    targetFolder.zoneName != current.zoneName ||
                    targetFolder.ownerRecordName != current.ownerRecordName
            } else {
                current.scope == "shared"
            }
            if (crossZone) {
                return@withContext Result.failure(IllegalStateException("Notes cannot be moved across different iCloud zones"))
            }
        }
        var lastError: Throwable? = null
        for (attempt in 0..1) {
            val nowMs = System.currentTimeMillis().coerceAtLeast(current.modTime + 1L)
            val inputJson = JSONObject().apply {
                put("recordName", current.recordName)
                put("changeTag", current.changeTag)
                put("targetFolderId", targetFolderId)
                put("deletedFlag", deletedFlag)
                put("modTimeMs", nowMs)
                put("foldersModTimeMs", nowMs)
            }
            val raw = withAuthRetry {
                Icloudcore.moveOrTrashNote(
                    current.scope,
                    current.zoneName,
                    current.ownerRecordName,
                    inputJson.toString(),
                )
            }
            val res = NotesJsonParser.parseNoteWriteResult(raw)
            if (res.isSuccess) {
                val serverNote = res.getOrThrow().copy(
                    folderId = targetFolderId,
                    deletedFlag = deletedFlag,
                    isTrashed = deletedFlag || targetFolderId == NoteFolderEntity.TRASH_FOLDER_ID,
                )
                dataMutationLock.withLock {
                    if (!isWiping.get()) {
                        dao.upsertServerNote(serverNote)
                    }
                }
                return@withContext Result.success(dao.getNoteById(serverNote.recordName) ?: serverNote)
            }
            val err = res.exceptionOrNull()
            lastError = err
            if (attempt == 0 && (err as? NotesApiException)?.errorCode == ERR_CONFLICT) {
                refreshRecordsUrls(current.scope, current.zoneName, current.ownerRecordName, listOf(current.recordName))
                current = dao.getNoteById(noteId) ?: break
                continue
            }
            break
        }
        Result.failure(lastError ?: IllegalStateException("Move or trash failed"))
    }

    suspend fun permanentDeleteNote(noteId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        val note = dao.getNoteById(noteId) ?: return@withContext Result.success(Unit)
        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        val attachments = dao.getAttachmentsForNote(noteId)
        val inlines = dao.getInlineAttachmentsForNote(noteId)
        val recordsArr = JSONArray()
        for (inline in inlines) {
            recordsArr.put(
                JSONObject().apply {
                    put("recordName", inline.recordName)
                    put("recordType", "InlineAttachment")
                    put("changeTag", inline.changeTag)
                }
            )
        }
        val mediaIds = mutableListOf<String>()
        for (att in attachments) {
            recordsArr.put(
                JSONObject().apply {
                    put("recordName", att.recordName)
                    put("recordType", "Attachment")
                    put("changeTag", att.changeTag)
                }
            )
            if (att.mediaId.isNotBlank()) {
                mediaIds.add(att.mediaId)
                val media = dao.getMediaById(att.mediaId)
                if (media != null) {
                    recordsArr.put(
                        JSONObject().apply {
                            put("recordName", media.recordName)
                            put("recordType", "Media")
                            put("changeTag", media.changeTag)
                        }
                    )
                }
            }
        }
        recordsArr.put(
            JSONObject().apply {
                put("recordName", note.recordName)
                put("recordType", if (note.isLocked) "PasswordProtectedNote" else "Note")
                put("changeTag", note.changeTag)
            }
        )

        var raw = withAuthRetry {
            Icloudcore.deleteNotesRecords(note.scope, note.zoneName, note.ownerRecordName, recordsArr.toString())
        }
        var parsed = NotesJsonParser.parseSimpleBaseResult(raw)
        if ((parsed.exceptionOrNull() as? NotesApiException)?.errorCode == ERR_CONFLICT) {
            // Retry with forceDelete (empty changeTag) in case another client touched metadata.
            val forced = JSONArray()
            for (i in 0 until recordsArr.length()) {
                val obj = recordsArr.getJSONObject(i)
                forced.put(
                    JSONObject().apply {
                        put("recordName", obj.getString("recordName"))
                        put("recordType", obj.getString("recordType"))
                        put("changeTag", "")
                    }
                )
            }
            raw = withAuthRetry {
                Icloudcore.deleteNotesRecords(note.scope, note.zoneName, note.ownerRecordName, forced.toString())
            }
            parsed = NotesJsonParser.parseSimpleBaseResult(raw)
        }

        parsed.onSuccess {
            dataMutationLock.withLock {
                if (!isWiping.get()) {
                    dao.deleteNotesAndRelatedLocally(listOf(noteId))
                    mediaIds.forEach { dao.deleteMediaById(it) }
                }
            }
        }
    }

    suspend fun createFolder(title: String, parentFolderId: String = ""): Result<NoteFolderEntity> =
        withContext(Dispatchers.IO) {
            if (isWiping.get()) {
                return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
            }
            val cleanTitle = title.trim().take(100)
            if (cleanTitle.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Folder title cannot be empty"))
            }
            ensureGoSession().getOrElse { return@withContext Result.failure(it) }

            val inputJson = JSONObject().apply {
                put("recordName", UUID.randomUUID().toString().uppercase())
                put("changeTag", "")
                put("operation", "create")
                put("title", cleanTitle)
                put("parentFolderId", parentFolderId)
                put("deletedFlag", false)
                put("sortOrder", 0L)
            }
            val raw = withAuthRetry {
                Icloudcore.upsertNoteFolder("private", DEFAULT_ZONE_NAME, "", inputJson.toString())
            }
            NotesJsonParser.parseFolderWriteResult(raw).mapCatching { (folder, _) ->
                val created = folder ?: throw NotesApiException("", 0, "Missing folder in create response")
                dataMutationLock.withLock {
                    if (!isWiping.get()) {
                        dao.insertFolder(created)
                    }
                }
                created
            }
        }

    suspend fun renameFolder(folderId: String, newTitle: String): Result<NoteFolderEntity> =
        withContext(Dispatchers.IO) {
            if (isWiping.get()) {
                return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
            }
            if (folderId == NoteFolderEntity.DEFAULT_FOLDER_ID || folderId == NoteFolderEntity.TRASH_FOLDER_ID) {
                return@withContext Result.failure(IllegalArgumentException("System folder cannot be renamed"))
            }
            val cleanTitle = newTitle.trim().take(100)
            if (cleanTitle.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Folder title cannot be empty"))
            }
            ensureGoSession().getOrElse { return@withContext Result.failure(it) }

            var folder = dao.getFolderById(folderId)
                ?: return@withContext Result.failure(IllegalArgumentException("Folder not found: $folderId"))
            if (folder.scope == "shared") {
                return@withContext Result.failure(IllegalStateException(appContext.getString(R.string.notes_shared_folder_manage_unsupported)))
            }
            var lastError: Throwable? = null
            for (attempt in 0..1) {
                val inputJson = JSONObject().apply {
                    put("recordName", folder.recordName)
                    put("changeTag", folder.changeTag)
                    put("operation", "update")
                    put("title", cleanTitle)
                    put("parentFolderId", folder.parentFolderId)
                    put("deletedFlag", folder.deletedFlag)
                    put("sortOrder", folder.sortOrder)
                }
                val raw = withAuthRetry {
                    Icloudcore.upsertNoteFolder(folder.scope, folder.zoneName, folder.ownerRecordName, inputJson.toString())
                }
                val res = NotesJsonParser.parseFolderWriteResult(raw)
                if (res.isSuccess) {
                    val updated = res.getOrThrow().first ?: folder.copy(title = cleanTitle)
                    dataMutationLock.withLock {
                        if (!isWiping.get()) {
                            dao.insertFolder(updated)
                        }
                    }
                    return@withContext Result.success(updated)
                }
                val err = res.exceptionOrNull()
                lastError = err
                if (attempt == 0 && (err as? NotesApiException)?.errorCode == ERR_CONFLICT) {
                    refreshRecordsUrls(folder.scope, folder.zoneName, folder.ownerRecordName, listOf(folder.recordName))
                    folder = dao.getFolderById(folderId) ?: break
                    continue
                }
                break
            }
            Result.failure(lastError ?: IllegalStateException("Rename folder failed"))
        }

    suspend fun deleteFolder(folderId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        if (folderId == NoteFolderEntity.DEFAULT_FOLDER_ID || folderId == NoteFolderEntity.TRASH_FOLDER_ID) {
            return@withContext Result.failure(IllegalArgumentException("System folder cannot be deleted"))
        }
        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        val folder = dao.getFolderById(folderId) ?: return@withContext Result.success(Unit)
        if (folder.scope == "shared") {
            return@withContext Result.failure(IllegalStateException(appContext.getString(R.string.notes_shared_folder_manage_unsupported)))
        }
        // Reassign active notes inside the deleted folder to the default Notes folder so none get orphaned.
        val notesInFolder = dao.getActiveNotesInFolder(folderId)
        for (note in notesInFolder) {
            moveNoteToFolder(note.recordName, NoteFolderEntity.DEFAULT_FOLDER_ID)
                .getOrElse { return@withContext Result.failure(it) }
        }

        suspend fun forceDeleteFolderRecord(target: NoteFolderEntity): Result<Unit> {
            val inputJson = JSONObject().apply {
                put("recordName", target.recordName)
                put("changeTag", target.changeTag)
                put("operation", "forceDelete")
            }
            val raw = withAuthRetry {
                Icloudcore.upsertNoteFolder(target.scope, target.zoneName, target.ownerRecordName, inputJson.toString())
            }
            return NotesJsonParser.parseFolderWriteResult(raw).map { }
        }

        var result = forceDeleteFolderRecord(folder)
        val errMsg = result.exceptionOrNull()?.message.orEmpty()
        if (errMsg.contains("VALIDATING_REFERENCE_ERROR", ignoreCase = true)) {
            // CloudKit reference index can lag briefly after moving notes out or race with Apple Notes sync.
            delay(800)
            syncIncremental().getOrNull()
            val remaining = dao.getActiveNotesInFolder(folderId)
            for (note in remaining) {
                moveNoteToFolder(note.recordName, NoteFolderEntity.DEFAULT_FOLDER_ID)
                    .getOrElse { return@withContext Result.failure(it) }
            }
            result = forceDeleteFolderRecord(dao.getFolderById(folderId) ?: folder)
        }

        result.map {
            dataMutationLock.withLock {
                if (!isWiping.get()) {
                    dao.removeFolderLocally(folderId)
                }
            }
        }
    }

    suspend fun attachUriToNote(
        noteId: String,
        uri: Uri,
        baseDocument: NoteDocumentModel? = null,
    ): Result<Pair<NoteAttachmentEntity, NoteEntity>> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        if (!app.acloudroid.qwq.util.ExternalUriValidator.isSafeExternalShareUri(appContext, uri)) {
            return@withContext Result.failure(SecurityException("Rejected unsafe attachment URI"))
        }
        val note = dao.getNoteById(noteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
        ensureNoteEditable(note).getOrElse { return@withContext Result.failure(it) }

        if (sessionManager.isDemoMode) {
            val (displayName, mimeType) = resolveUriDisplayNameAndMime(uri)
            val ext = inferExtensionFromMimeOrName(mimeType, displayName)
            val uti = mimeToUti(mimeType, ext)
            val now = System.currentTimeMillis()
            val attId = "demo_att_$now"
            val mediaId = "demo_media_$now"
            val cacheTarget = mediaCache.fileForKey("media:$mediaId", ext)
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                cacheTarget.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(IllegalStateException("Cannot open selected URI"))
            var width = 0.0
            var height = 0.0
            if (mimeType.startsWith("image/", ignoreCase = true) || uti.startsWith("public.jpeg") ||
                uti.startsWith("public.png") || uti.startsWith("public.heic")
            ) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(cacheTarget.absolutePath, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    width = opts.outWidth.toDouble()
                    height = opts.outHeight.toDouble()
                }
            }
            val size = cacheTarget.length().coerceAtLeast(1L)
            val media = NoteMediaEntity(
                recordName = mediaId,
                filename = displayName,
                assetUrl = "",
                assetSize = size,
            )
            val attachment = NoteAttachmentEntity(
                recordName = attId,
                noteId = noteId,
                mediaId = mediaId,
                uti = uti,
                title = displayName,
                width = width,
                height = height,
                fileSize = size,
            )
            dataMutationLock.withLock {
                if (!isWiping.get()) {
                    dao.upsertAttachmentAndMedia(attachment, media)
                }
            }
            val currentDoc = baseDocument ?: NotesJsonParser.parseDocumentJson(note.documentJson, note.plainText)
            val attachmentParagraph = NoteParagraphModel(
                styleType = NoteParagraphStyles.BODY,
                spans = listOf(
                    NoteSpanModel(
                        text = "\uFFFC",
                        attachmentId = attachment.recordName,
                        attachmentUti = attachment.uti,
                    )
                ),
            )
            val updatedDoc = currentDoc.copy(paragraphs = currentDoc.paragraphs + attachmentParagraph)
            val savedNote = saveNoteDocument(noteId, updatedDoc)
                .getOrElse { return@withContext Result.failure(it) }
            return@withContext Result.success(attachment to savedNote)
        }

        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        val (displayName, mimeType) = resolveUriDisplayNameAndMime(uri)
        val ext = inferExtensionFromMimeOrName(mimeType, displayName)
        val uti = mimeToUti(mimeType, ext)
        val uploadDir = File(appContext.cacheDir, NotesMediaCache.DIR_NAME).apply { mkdirs() }
        val tempFile = File(uploadDir, "upload_${UUID.randomUUID()}.$ext")
        try {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext Result.failure(IllegalStateException("Cannot open selected URI"))

            var width = 0.0
            var height = 0.0
            if (mimeType.startsWith("image/", ignoreCase = true) || uti.startsWith("public.jpeg") ||
                uti.startsWith("public.png") || uti.startsWith("public.heic")
            ) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tempFile.absolutePath, opts)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    width = opts.outWidth.toDouble()
                    height = opts.outHeight.toDouble()
                }
            }

            val raw = withAuthRetry {
                Icloudcore.uploadNoteAttachment(
                    note.scope,
                    note.zoneName,
                    note.ownerRecordName,
                    note.recordName,
                    tempFile.absolutePath,
                    displayName,
                    uti,
                    width,
                    height,
                )
            }
            val (media, attachment) = NotesJsonParser.parseUploadAttachmentResult(raw)
                .getOrElse { return@withContext Result.failure(it) }

            // Seed local cache immediately so offline/instant preview displays without waiting for CDN.
            val cachedExt = inferExtension(media.filename, ext)
            val cacheTarget = mediaCache.fileForKey("media:${media.recordName}", cachedExt)
            runCatching {
                tempFile.copyTo(cacheTarget, overwrite = true)
                mediaCache.trimIfNeeded(cacheTarget)
            }

            dataMutationLock.withLock {
                if (!isWiping.get()) {
                    dao.upsertAttachmentAndMedia(attachment, media)
                }
            }

            val currentDoc = baseDocument ?: NotesJsonParser.parseDocumentJson(note.documentJson, note.plainText)
            val attachmentParagraph = NoteParagraphModel(
                styleType = NoteParagraphStyles.BODY,
                spans = listOf(
                    NoteSpanModel(
                        text = "\uFFFC",
                        attachmentId = attachment.recordName,
                        attachmentUti = attachment.uti,
                    )
                ),
            )
            val updatedDoc = currentDoc.copy(paragraphs = currentDoc.paragraphs + attachmentParagraph)
            val savedNote = saveNoteDocument(noteId, updatedDoc)
                .getOrElse { return@withContext Result.failure(it) }
            Result.success(attachment to savedNote)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "attachUriToNote failed", e)
            Result.failure(e)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    suspend fun addHashtagToNote(
        noteId: String,
        rawTag: String,
    ): Result<NoteInlineAttachmentEntity> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        val cleanTag = rawTag.trim().trimStart('#').replace(Regex("\\s+"), "")
        if (cleanTag.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Tag cannot be empty"))
        }
        val note = dao.getNoteById(noteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
        ensureNoteEditable(note).getOrElse { return@withContext Result.failure(it) }
        if (sessionManager.isDemoMode) {
            val inline = NoteInlineAttachmentEntity(
                recordName = "demo_inline_${System.currentTimeMillis()}",
                noteId = noteId,
                uti = "com.apple.notes.inlinetextattachment.hashtag",
                altText = "#$cleanTag",
                tokenContentIdentifier = cleanTag.lowercase(),
            )
            dataMutationLock.withLock {
                if (!isWiping.get()) {
                    dao.upsertInlineAndRefreshSearch(inline)
                }
            }
            return@withContext Result.success(inline)
        }
        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        val raw = withAuthRetry {
            Icloudcore.createNoteInlineHashtag(
                note.scope,
                note.zoneName,
                note.ownerRecordName,
                note.recordName,
                "#$cleanTag",
            )
        }
        NotesJsonParser.parseInlineWriteResult(raw).map { inline ->
            dataMutationLock.withLock {
                if (!isWiping.get()) {
                    dao.upsertInlineAndRefreshSearch(inline)
                }
            }
            inline
        }
    }

    suspend fun getUnlockedEditableNotes(excludeNoteId: String = ""): List<NoteEntity> =
        withContext(Dispatchers.IO) {
            val readOnlyFolderIds = dao.getReadOnlySharedFolderIds().toHashSet()
            dao.getUnlockedEditableNotes(excludeNoteId)
                .filterNot { it.folderId in readOnlyFolderIds }
        }

    suspend fun getAttachmentsForNote(noteId: String): List<NoteAttachmentEntity> =
        withContext(Dispatchers.IO) {
            dao.getAttachmentsForNote(noteId)
        }

    /**
     * N3-3: Attempts local decryption of a `PasswordProtectedNote` strictly in memory.
     * Never writes decrypted plaintext back into Room `icloud_notes.db`.
     */
    suspend fun unlockLockedNoteWithPassword(
        noteId: String,
        password: String,
    ): Result<NoteDocumentModel> = withContext(Dispatchers.IO) {
        val note = dao.getNoteById(noteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Note not found"))
        if (!note.isLocked) {
            return@withContext Result.success(NotesJsonParser.parseDocumentJson(note.documentJson, note.plainText))
        }
        val inputJson = JSONObject().apply {
            put("password", password)
            put("lockedNotesMode", note.lockedNotesMode)
            put("cryptoSaltB64", note.cryptoSaltB64)
            put("cryptoIvB64", note.cryptoIvB64)
            put("cryptoTagB64", note.cryptoTagB64)
            put("cryptoWrappedKeyB64", note.cryptoWrappedKeyB64)
            put("cryptoIterations", note.cryptoIterations)
            put("lockedTextDataB64", note.lockedTextDataB64)
        }
        val raw = Icloudcore.unlockProtectedNoteWithPassword(inputJson.toString())
        NotesJsonParser.parseUnlockResult(raw)
    }

    /**
     * N3-1: Creates a new `com.apple.notes.table` Attachment or updates an existing table's cells/dimensions.
     */
    suspend fun saveTableAttachment(
        noteId: String,
        attachmentId: String?,
        table: NoteTableModel,
        baseDocument: NoteDocumentModel? = null,
        insertAfterParagraphIndex: Int? = null,
    ): Result<Pair<NoteAttachmentEntity, NoteEntity?>> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        val note = dao.getNoteById(noteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
        ensureNoteEditable(note).getOrElse { return@withContext Result.failure(it) }
        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        val replicaHex = getOrCreateClientReplicaUuid()
        var existingAtt = attachmentId?.takeIf { it.isNotBlank() }?.let { dao.getAttachmentById(it) }
        val isCreate = existingAtt == null

        var lastError: Throwable? = null
        var savedAtt: NoteAttachmentEntity? = null
        for (attempt in 0..1) {
            val modMs = System.currentTimeMillis().coerceAtLeast(note.modTime + 1L)
            val inputJson = JSONObject().apply {
                put("recordName", existingAtt?.recordName ?: (attachmentId.orEmpty()))
                put("changeTag", existingAtt?.changeTag ?: "")
                put("isCreate", isCreate)
                put("noteId", noteId)
                put("replicaUuidHex", replicaHex)
                put("existingRawBase64", existingAtt?.mergeableDataRawBase64 ?: "")
                put("modTimeMs", modMs)
                put("table", NotesRichDocumentSerializer.tableToJsonObject(table))
            }
            val raw = withAuthRetry {
                Icloudcore.saveNoteTableAttachment(note.scope, note.zoneName, note.ownerRecordName, inputJson.toString())
            }
            val res = NotesJsonParser.parseAttachmentWriteResult(raw)
            if (res.isSuccess) {
                savedAtt = res.getOrThrow().copy(
                    ownerRecordName = note.ownerRecordName,
                    tableJson = NotesRichDocumentSerializer.tableToJsonObject(table).toString(),
                )
                break
            }
            val err = res.exceptionOrNull()
            lastError = err
            if (attempt == 0 && !isCreate && existingAtt != null && (err as? NotesApiException)?.errorCode == ERR_CONFLICT) {
                refreshRecordsUrls(note.scope, note.zoneName, note.ownerRecordName, listOf(existingAtt.recordName))
                existingAtt = dao.getAttachmentById(existingAtt.recordName)
                continue
            }
            break
        }

        val finalAtt = savedAtt ?: return@withContext Result.failure(lastError ?: IllegalStateException("Save table failed"))
        dataMutationLock.withLock {
            if (!isWiping.get()) {
                dao.upsertAttachmentsAndRefreshSearch(listOf(noteId), listOf(finalAtt))
            }
        }

        if (!isCreate) {
            // Ensure parent Note modTime bumps when a child table attachment changes so Apple syncs.
            val currentDoc = baseDocument ?: NotesJsonParser.parseDocumentJson(note.documentJson, note.plainText)
            val savedNote = saveNoteDocument(noteId, currentDoc).getOrNull()
            return@withContext Result.success(finalAtt to savedNote)
        }

        val currentDoc = baseDocument ?: NotesJsonParser.parseDocumentJson(note.documentJson, note.plainText)
        val tablePara = NoteParagraphModel(
            styleType = NoteParagraphStyles.BODY,
            spans = listOf(
                NoteSpanModel(
                    text = "\uFFFC",
                    attachmentId = finalAtt.recordName,
                    attachmentUti = "com.apple.notes.table",
                )
            ),
        )
        val updatedParagraphs = currentDoc.paragraphs.toMutableList()
        val insertIdx = if (insertAfterParagraphIndex != null) {
            (insertAfterParagraphIndex + 1).coerceIn(0, updatedParagraphs.size)
        } else {
            updatedParagraphs.size
        }
        updatedParagraphs.add(insertIdx, tablePara)
        if (insertIdx == updatedParagraphs.lastIndex) {
            updatedParagraphs.add(NoteParagraphModel(styleType = NoteParagraphStyles.BODY))
        }
        val updatedDoc = currentDoc.copy(paragraphs = updatedParagraphs)
        val savedNote = saveNoteDocument(noteId, updatedDoc)
            .getOrElse { return@withContext Result.failure(it) }
        Result.success(finalAtt to savedNote)
    }

    /**
     * N3-2: Moves or copies selected paragraphs (text, checklists, hashtags, tables, audio, images, files, PaperKit)
     * from [sourceNoteId] to [targetNoteId]. Writes target note & attachments before removing from source (if [move]).
     */
    suspend fun transferBlocksToNote(
        sourceNoteId: String,
        targetNoteId: String,
        paragraphIndices: List<Int>,
        move: Boolean,
        baseSourceDocument: NoteDocumentModel? = null,
    ): Result<Pair<NoteEntity, NoteEntity?>> = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext Result.failure(IllegalStateException("Logout wipe in progress"))
        }
        if (sourceNoteId == targetNoteId) {
            return@withContext Result.failure(IllegalArgumentException("Source and target note must differ"))
        }
        val sourceNote = dao.getNoteById(sourceNoteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Source note not found"))
        val targetNote = dao.getNoteById(targetNoteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Target note not found"))
        if (sourceNote.isLocked || sourceNote.isTrashed) {
            return@withContext Result.failure(IllegalStateException("Cannot transfer blocks from locked or trashed notes"))
        }
        ensureNoteEditable(targetNote).getOrElse { return@withContext Result.failure(it) }
        if (move) {
            ensureNoteEditable(sourceNote).getOrElse { return@withContext Result.failure(it) }
        }
        ensureGoSession().getOrElse { return@withContext Result.failure(it) }

        val sameZone = sourceNote.scope == targetNote.scope &&
            sourceNote.zoneName == targetNote.zoneName &&
            sourceNote.ownerRecordName == targetNote.ownerRecordName

        val sourceDoc = baseSourceDocument ?: NotesJsonParser.parseDocumentJson(sourceNote.documentJson, sourceNote.plainText)
        val cleanIndices = paragraphIndices.filter { it in sourceDoc.paragraphs.indices }.distinct().sorted()
        if (cleanIndices.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No valid blocks selected"))
        }

        val sourceAtts = dao.getAttachmentsForNote(sourceNoteId).associateBy { it.recordName }
        val allSourceAtts = dao.getAttachmentsForNote(sourceNoteId)
        val sourceInlines = dao.getInlineAttachmentsForNote(sourceNoteId).associateBy { it.recordName }
        val transferredParagraphs = mutableListOf<NoteParagraphModel>()

        for (idx in cleanIndices) {
            val origPara = sourceDoc.paragraphs[idx]
            val newSpans = mutableListOf<NoteSpanModel>()
            for (span in origPara.spans) {
                if (span.attachmentId.isBlank()) {
                    newSpans.add(span)
                    continue
                }
                val inline = sourceInlines[span.attachmentId]
                if (inline != null) {
                    val createdInline = addHashtagToNote(
                        noteId = targetNoteId,
                        rawTag = inline.tokenContentIdentifier.ifBlank { inline.altText },
                    ).getOrElse { return@withContext Result.failure(it) }
                    newSpans.add(
                        span.copy(
                            attachmentId = createdInline.recordName,
                            attachmentUti = createdInline.uti,
                        )
                    )
                    continue
                }
                val att = sourceAtts[span.attachmentId]
                if (att == null) {
                    newSpans.add(span)
                    continue
                }
                val utiLower = att.uti.lowercase()
                if (move && sameZone) {
                    val itemsToMove = buildList {
                        add(att)
                        allSourceAtts.filter { it.parentAttachmentId == att.recordName }.forEach { add(it) }
                    }
                    val moveJson = JSONObject().apply {
                        put("targetNoteId", targetNoteId)
                        put("modTimeMs", System.currentTimeMillis())
                        put(
                            "items",
                            JSONArray().apply {
                                itemsToMove.forEach { item ->
                                    put(
                                        JSONObject().apply {
                                            put("recordName", item.recordName)
                                            put("changeTag", item.changeTag)
                                        }
                                    )
                                }
                            },
                        )
                    }
                    val moveRaw = withAuthRetry {
                        Icloudcore.moveNoteAttachments(targetNote.scope, targetNote.zoneName, targetNote.ownerRecordName, moveJson.toString())
                    }
                    val movedAtts = NotesJsonParser.parseMoveAttachmentsResult(moveRaw)
                        .getOrElse { return@withContext Result.failure(it) }
                    dataMutationLock.withLock {
                        if (!isWiping.get()) {
                            val localUpdated = movedAtts.ifEmpty {
                                itemsToMove.map { it.copy(noteId = targetNoteId) }
                            }
                            dao.upsertAttachmentsAndRefreshSearch(listOf(sourceNoteId, targetNoteId), localUpdated)
                        }
                    }
                    newSpans.add(span)
                } else {
                    // Copy attachment cleanly to an independent target record so deleting source never deletes target Media.
                    when {
                        utiLower == "com.apple.notes.table" -> {
                            val tbl = NotesJsonParser.parseTableJson(att.tableJson)
                                ?: NoteTableModel.empty(1, 1)
                            val copyAtt = saveTableAttachmentInternalOnly(targetNote, tbl)
                                .getOrElse { return@withContext Result.failure(it) }
                            newSpans.add(
                                span.copy(
                                    text = "\uFFFC",
                                    attachmentId = copyAtt.recordName,
                                    attachmentUti = "com.apple.notes.table",
                                )
                            )
                        }
                        utiLower == "com.apple.paper" || utiLower.contains("drawing") -> {
                            val previewFile = downloadAttachmentPreviewToCache(att, darkMode = false)
                                .getOrElse { return@withContext Result.failure(it) }
                            val (newMedia, newAtt) = uploadLocalFileAsAttachmentOnly(
                                targetNote = targetNote,
                                file = previewFile,
                                filename = "drawing_${System.currentTimeMillis()}.png",
                                uti = "public.png",
                                width = att.width,
                                height = att.height,
                            ).getOrElse { return@withContext Result.failure(it) }
                            dataMutationLock.withLock {
                                if (!isWiping.get()) {
                                    dao.upsertAttachmentAndMedia(newAtt, newMedia)
                                }
                            }
                            newSpans.add(
                                span.copy(
                                    text = "\uFFFC",
                                    attachmentId = newAtt.recordName,
                                    attachmentUti = newAtt.uti,
                                )
                            )
                        }
                        else -> {
                            val childWithMedia = allSourceAtts.firstOrNull {
                                it.parentAttachmentId == att.recordName && it.mediaId.isNotBlank()
                            }
                            val mediaId = att.mediaId.ifBlank { childWithMedia?.mediaId.orEmpty() }
                            val media = mediaId.takeIf { it.isNotBlank() }?.let { dao.getMediaById(it) }
                                ?: return@withContext Result.failure(IllegalStateException("Attachment ${att.recordName} has no downloadable media"))
                            val cachedFile = downloadMediaToCache(media, att.uti)
                                .getOrElse { return@withContext Result.failure(it) }
                            val targetUti = att.uti.ifBlank { childWithMedia?.uti.orEmpty() }.ifBlank { "public.data" }
                            val (newMedia, newAtt) = uploadLocalFileAsAttachmentOnly(
                                targetNote = targetNote,
                                file = cachedFile,
                                filename = media.filename.ifBlank { att.title.ifBlank { "attachment" } },
                                uti = targetUti,
                                width = att.width,
                                height = att.height,
                            ).getOrElse { return@withContext Result.failure(it) }
                            dataMutationLock.withLock {
                                if (!isWiping.get()) {
                                    dao.upsertAttachmentAndMedia(newAtt, newMedia)
                                }
                            }
                            newSpans.add(
                                span.copy(
                                    text = "\uFFFC",
                                    attachmentId = newAtt.recordName,
                                    attachmentUti = newAtt.uti,
                                )
                            )
                        }
                    }
                }
            }
            transferredParagraphs.add(origPara.copy(spans = newSpans))
        }

        // 1. Append transferred blocks onto targetNote and save first (crash-safe order).
        val targetDoc = NotesJsonParser.parseDocumentJson(targetNote.documentJson, targetNote.plainText)
        val updatedTargetDoc = targetDoc.copy(paragraphs = targetDoc.paragraphs + transferredParagraphs)
        val savedTarget = saveNoteDocument(targetNoteId, updatedTargetDoc)
            .getOrElse { return@withContext Result.failure(it) }

        if (!move) {
            return@withContext Result.success(savedTarget to null)
        }

        // 2. Remove moved paragraphs from sourceNote and save.
        val remaining = sourceDoc.paragraphs.filterIndexed { i, _ -> i !in cleanIndices }
        val updatedSourceDoc = sourceDoc.copy(
            paragraphs = if (remaining.isNotEmpty()) {
                remaining
            } else {
                listOf(NoteParagraphModel(styleType = NoteParagraphStyles.TITLE))
            },
        )
        val savedSource = saveNoteDocument(sourceNoteId, updatedSourceDoc)
            .getOrElse { return@withContext Result.failure(it) }
        Result.success(savedTarget to savedSource)
    }

    private suspend fun saveTableAttachmentInternalOnly(
        targetNote: NoteEntity,
        table: NoteTableModel,
    ): Result<NoteAttachmentEntity> {
        val replicaHex = getOrCreateClientReplicaUuid()
        val inputJson = JSONObject().apply {
            put("recordName", "")
            put("changeTag", "")
            put("isCreate", true)
            put("noteId", targetNote.recordName)
            put("replicaUuidHex", replicaHex)
            put("existingRawBase64", "")
            put("modTimeMs", System.currentTimeMillis())
            put("table", NotesRichDocumentSerializer.tableToJsonObject(table))
        }
        val raw = withAuthRetry {
            Icloudcore.saveNoteTableAttachment(targetNote.scope, targetNote.zoneName, targetNote.ownerRecordName, inputJson.toString())
        }
        return NotesJsonParser.parseAttachmentWriteResult(raw).map { att ->
            val enriched = att.copy(
                ownerRecordName = targetNote.ownerRecordName,
                tableJson = NotesRichDocumentSerializer.tableToJsonObject(table).toString(),
            )
            dataMutationLock.withLock {
                if (!isWiping.get()) {
                    dao.upsertAttachmentsAndRefreshSearch(listOf(targetNote.recordName), listOf(enriched))
                }
            }
            enriched
        }
    }

    private suspend fun uploadLocalFileAsAttachmentOnly(
        targetNote: NoteEntity,
        file: File,
        filename: String,
        uti: String,
        width: Double,
        height: Double,
    ): Result<Pair<NoteMediaEntity, NoteAttachmentEntity>> {
        val raw = withAuthRetry {
            Icloudcore.uploadNoteAttachment(
                targetNote.scope,
                targetNote.zoneName,
                targetNote.ownerRecordName,
                targetNote.recordName,
                file.absolutePath,
                filename,
                uti,
                width,
                height,
            )
        }
        return NotesJsonParser.parseUploadAttachmentResult(raw).map { (m, a) ->
            m.copy(ownerRecordName = targetNote.ownerRecordName) to
                a.copy(ownerRecordName = targetNote.ownerRecordName)
        }
    }

    /**
     * N3-4: Creates a new Note populated with shared text + optional URIs from Android `ACTION_SEND`.
     */
    suspend fun createNoteFromSharedContent(
        folderId: String = NoteFolderEntity.DEFAULT_FOLDER_ID,
        title: String,
        bodyText: String,
        uris: List<Uri>,
    ): Result<NoteEntity> = withContext(Dispatchers.IO) {
        val paras = buildList {
            val cleanTitle = title.trim().ifBlank { bodyText.lineSequence().firstOrNull()?.trim().orEmpty().take(60) }
            add(
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.TITLE,
                    spans = if (cleanTitle.isBlank()) emptyList() else listOf(NoteSpanModel(text = cleanTitle)),
                )
            )
            val bodyLines = if (title.trim().isBlank() && bodyText.lineSequence().count() > 1) {
                bodyText.lineSequence().drop(1).joinToString("\n")
            } else if (title.trim().isBlank()) {
                ""
            } else {
                bodyText
            }
            if (bodyLines.isNotBlank()) {
                bodyLines.split('\n').forEach { line ->
                    add(
                        NoteParagraphModel(
                            styleType = NoteParagraphStyles.BODY,
                            spans = if (line.isEmpty()) emptyList() else listOf(NoteSpanModel(text = line)),
                        )
                    )
                }
            }
        }
        var note = createNote(folderId, NoteDocumentModel(paragraphs = paras))
            .getOrElse { return@withContext Result.failure(it) }
        for (uri in uris) {
            val res = attachUriToNote(note.recordName, uri)
            if (res.isSuccess) {
                note = res.getOrThrow().second
            }
        }
        Result.success(note)
    }

    /**
     * N3-4: Appends shared text and/or URIs to the end of an existing unlocked Note.
     */
    suspend fun appendSharedContentToNote(
        noteId: String,
        text: String,
        uris: List<Uri>,
    ): Result<NoteEntity> = withContext(Dispatchers.IO) {
        var note = dao.getNoteById(noteId)
            ?: return@withContext Result.failure(IllegalArgumentException("Note not found"))
        if (note.isLocked || note.isTrashed) {
            return@withContext Result.failure(IllegalStateException("Target note is locked or trashed"))
        }
        if (text.isNotBlank()) {
            val currentDoc = NotesJsonParser.parseDocumentJson(note.documentJson, note.plainText)
            val newParas = text.split('\n').map { line ->
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    spans = if (line.isEmpty()) emptyList() else listOf(NoteSpanModel(text = line)),
                )
            }
            note = saveNoteDocument(noteId, currentDoc.copy(paragraphs = currentDoc.paragraphs + newParas))
                .getOrElse { return@withContext Result.failure(it) }
        }
        for (uri in uris) {
            val res = attachUriToNote(note.recordName, uri)
            if (res.isSuccess) {
                note = res.getOrThrow().second
            }
        }
        Result.success(note)
    }

    private suspend fun ensureNoteEditable(note: NoteEntity): Result<Unit> {
        if (note.isLocked || note.isTrashed) {
            return Result.failure(IllegalStateException("Cannot edit locked or trashed notes"))
        }
        val parentFolder = note.folderId
            .takeIf { it.isNotBlank() && !(note.scope == "shared" && it == NoteFolderEntity.DEFAULT_FOLDER_ID) }
            ?.let { dao.getFolderById(it) }
        if (note.isReadOnlyShared(parentFolder)) {
            return Result.failure(IllegalStateException(appContext.getString(R.string.notes_shared_readonly_banner)))
        }
        return Result.success(Unit)
    }

    private suspend fun resolveOwnerUserRecordName(note: NoteEntity?): String {
        if (note != null && note.ownerUserRecordName.isNotBlank()) return note.ownerUserRecordName
        dao.getAnyFolderOwnerUserRecordName()?.takeIf { it.isNotBlank() }?.let { return it }
        dao.getAnyNoteOwnerUserRecordName()?.takeIf { it.isNotBlank() }?.let { return it }
        return ""
    }

    private fun resolveUriDisplayNameAndMime(uri: Uri): Pair<String, String> {
        var displayName = ""
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        displayName = cursor.getString(idx).orEmpty()
                    }
                }
            }
        val mime = appContext.contentResolver.getType(uri).orEmpty()
        if (displayName.isBlank()) {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty()
            displayName = if (ext.isNotBlank()) "attachment_${System.currentTimeMillis()}.$ext" else "attachment_${System.currentTimeMillis()}"
        }
        return displayName to mime
    }

    private fun inferExtensionFromMimeOrName(mime: String, filename: String): String {
        val fromName = app.acloudroid.qwq.util.ExternalUriValidator.sanitizeExtension(
            filename.substringAfterLast('.', "")
        )
        if (fromName.isNotBlank() && fromName.length <= 8) return fromName
        val fromMime = app.acloudroid.qwq.util.ExternalUriValidator.sanitizeExtension(
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        )
        return fromMime.ifBlank { "bin" }
    }

    private fun mimeToUti(mime: String, ext: String): String {
        val lowerMime = mime.lowercase()
        val lowerExt = ext.lowercase()
        return when {
            lowerMime == "image/jpeg" || lowerExt == "jpg" || lowerExt == "jpeg" -> "public.jpeg"
            lowerMime == "image/png" || lowerExt == "png" -> "public.png"
            lowerMime == "image/heic" || lowerMime == "image/heif" || lowerExt == "heic" || lowerExt == "heif" -> "public.heic"
            lowerMime == "image/gif" || lowerExt == "gif" -> "com.compuserve.gif"
            lowerMime == "image/webp" || lowerExt == "webp" -> "org.webmproject.webp"
            lowerMime == "application/pdf" || lowerExt == "pdf" -> "com.adobe.pdf"
            lowerMime.startsWith("audio/mp4") || lowerExt == "m4a" -> "com.apple.m4a-audio"
            lowerMime.startsWith("text/plain") || lowerExt == "txt" -> "public.plain-text"
            else -> "public.data"
        }
    }

    companion object {
        private const val TAG = "NotesRepository"
        private const val DEFAULT_ZONE_NAME = "Notes"
        private const val SYNC_PAGE_LIMIT = 100
        private const val MAX_SYNC_PAGES = 50
        private const val ERR_CONFLICT = "CONFLICT"
        private val HEX_32_REGEX = Regex("^[0-9a-fA-F]{32}$")
        const val URL_MAX_AGE_MS = 12L * 60L * 1000L
        const val SYNC_THROTTLE_MS = 5L * 60L * 1000L

        internal fun isZoneNotFoundError(errorCode: String, errorMessage: String): Boolean {
            return errorCode.equals("ZONE_MISSING", ignoreCase = true) ||
                errorCode.equals("ZONE_NOT_FOUND", ignoreCase = true) ||
                errorMessage.contains("ZONE_NOT_FOUND", ignoreCase = true)
        }
    }
}
