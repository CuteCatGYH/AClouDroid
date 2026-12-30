package app.acloudroid.qwq.feature.drive.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import app.acloudroid.qwq.BuildConfig
import app.acloudroid.qwq.data.lock.DataMutationLock
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.feature.drive.data.db.DriveItemEntity
import app.acloudroid.qwq.feature.drive.data.db.DriveUploadEntity
import app.acloudroid.qwq.feature.drive.data.db.DriveUploadStatus
import app.acloudroid.qwq.feature.drive.work.DriveUploadWorker
import app.acloudroid.qwq.feature.photos.data.NativeUploadRepository
import com.getup.icloudcore.Icloudcore
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * The only place allowed to talk to the Go core for Drive (AGENTS §10: the UI layer must never
 * call `Icloudcore.*` directly).
 *
 * ## Session handling
 *
 * This reuses the same Go session that Photos primes. It does **not** duplicate the session
 * rebuild logic: [ensureGoSession] here is a thin, Drive-specific version of the Photos guard,
 * and the two converge on the same `Icloudcore.initSession` call and the same encrypted cookie
 * store. What it deliberately does *not* do is bump the session generation — that counter exists
 * to invalidate cached photo CDN URLs (AGENTS §5.3), and Drive has no equivalent cache yet.
 *
 * ## Concurrency
 *
 * Every write to `drive_items` goes through [DataMutationLock], the app-wide lock shared with
 * photos. Two feature-local locks would each look correct in isolation and still let a Drive
 * sync and a photo reconcile interleave against the same account.
 */
class DriveRepository(
    private val database: DriveDatabase,
    private val sessionManager: SessionManager,
    private val dataMutationLock: DataMutationLock,
    private val appContext: Context,
    private val nativeUploadRepository: NativeUploadRepository? = null
) {

    private val dao = database.driveItemDao()

    /** Publishes downloaded bytes into MediaStore. Stateless, so one instance is enough. */
    private val downloader = DriveDownloader(appContext)

    /** Manages temporary sandbox preview cache (`cache/drive_preview/`). */
    val previewCache = DrivePreviewCache(appContext)

    /** Serialises session rebuilds across all features so N concurrent API calls do not each call /validate. */
    private val sessionMutex get() = sessionManager.sessionMutex

    @Volatile
    private var isWiping = false

    private val _wipeGeneration = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val wipeGeneration: kotlinx.coroutines.flow.StateFlow<Long> = _wipeGeneration

    // ----------------------------------------------------------------------------------------
    // Reads
    // ----------------------------------------------------------------------------------------

    /**
     * Live children of a container.
     *
     * Read-only: this must never wait behind [DataMutationLock], or a gallery-style scroll would
     * block on a background sync.
     */
    fun observeChildren(parentDrivewsid: String): Flow<List<DriveItemEntity>> =
        dao.observeChildren(parentDrivewsid)

    fun observeItem(drivewsid: String): Flow<DriveItemEntity?> = dao.observeById(drivewsid)

    suspend fun getItem(drivewsid: String): DriveItemEntity? = withContext(Dispatchers.IO) {
        dao.getById(drivewsid)
    }

    /** True when nothing has been listed yet, so the UI can show a first-run state. */
    suspend fun isEmpty(): Boolean = withContext(Dispatchers.IO) { dao.count() == 0 }

    // ----------------------------------------------------------------------------------------
    // Refresh
    // ----------------------------------------------------------------------------------------

    /**
     * Lists one folder from the server and caches its children.
     *
     * Returns the number of children cached. A folder that genuinely has none returns
     * `Result.success(0)` — that is *not* a failure, and the UI distinguishes it by showing an
     * empty state rather than an error.
     *
     * On an auth error the session is rebuilt once and the call retried, matching the pattern
     * every Photos entry point uses (AGENTS §7.1: only AUTH_EXPIRED justifies a rebuild;
     * TIMEOUT / RATE_LIMITED must simply fail through so the caller can back off).
     */
    suspend fun refreshFolder(drivewsid: String): Result<Int> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it) }
        val target = drivewsid.ifBlank { DriveItemEntity.ROOT_DRIVEWSID }
        if (sessionManager.isDemoMode) {
            val count = dao.getChildren(target).size
            return@withContext Result.success(count)
        }

        var sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(
                sessionCheck.exceptionOrNull() ?: Exception("会话建立失败")
            )
        }

        try {
            var jsonStr = Icloudcore.retrieveItemDetailsInFolders(target)

            if (isAuthError(jsonStr)) {
                Log.w(TAG, "refreshFolder got auth error, forcing session rebuild…")
                sessionCheck = ensureGoSession(force = true)
                if (sessionCheck.isFailure) {
                    return@withContext Result.failure(
                        sessionCheck.exceptionOrNull() ?: Exception("会话重建失败")
                    )
                }
                jsonStr = Icloudcore.retrieveItemDetailsInFolders(target)
            }

            val json = JSONObject(jsonStr)
            if (!json.optBoolean("success", false)) {
                val msg = json.optString("errorMessage", "目录读取失败")
                Log.w(TAG, "refreshFolder failed drivewsid=$target: $msg")
                return@withContext Result.failure(Exception(msg))
            }

            // null means "not a successful payload" (already handled above); an empty list is a
            // real answer and must reach replaceChildren() so childrenFetched gets stamped.
            val children = DriveItemMapper.parseFolderList(target, json)
                ?: return@withContext Result.success(0)

            dataMutationLock.withLock {
                // Make sure the container itself is known locally before its children point at it,
                // otherwise a first-run listing of a deep link would leave orphan child rows.
                dao.insertRootIfMissing(DriveItemMapper.rootEntity())
                dao.replaceChildren(target, children)
            }

            if (BuildConfig.DEBUG) {
                Log.d(TAG, "refreshFolder $target -> ${children.size} children")
            }
            Result.success(children.size)
        } catch (e: CancellationException) {
            // Navigating to another folder cancels the in-flight listing. That is normal control
            // flow, not a failure — logging it as an error produced a wall of scary-looking
            // stack traces for something the user did on purpose.
            Log.d(TAG, "refreshFolder cancelled drivewsid=$target")
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "refreshFolder error drivewsid=$target", e)
            Result.failure(e)
        }
    }

    /**
     * Makes sure the synthetic root row exists.
     *
     * Called on first composition so `observeChildren(ROOT)` emits something even before the
     * network round trip finishes — otherwise the screen shows a spinner where it could show an
     * empty container that is obviously still loading.
     */
    suspend fun ensureRoot() = withContext(Dispatchers.IO) {
        val root = DriveItemMapper.rootEntity()
        dao.insertRootIfMissing(root)
        dao.updateRootName(DriveItemEntity.ROOT_DRIVEWSID, root.name)
    }

    // ----------------------------------------------------------------------------------------
    // D3 — incremental sync walk
    // ----------------------------------------------------------------------------------------

    /**
     * Re-lists only the containers whose `etag` moved, and removes rows that vanished.
     *
     * ## Why a walk and not a cursor
     *
     * Drive has no `changes` endpoint (REFERENCE.md §5.6–5.7), so there is no token to resume
     * from. Instead this visits every cached container in parent-first order and asks the cheap
     * single-node endpoint for its current `etag`. Containers whose tag is unchanged cost one
     * small request and no database writes; the rest get a full re-list.
     *
     * ## Concurrency
     *
     * Held under [DataMutationLock] for the whole walk, not per-container. A partial walk that
     * released the lock between containers could interleave with a foreground [refreshFolder],
     * and the two would then each delete rows the other just wrote.
     *
     * ## Abort semantics
     *
     * Every early exit sets [SyncReport.walkCompleted] to false and fills `abortReason`. The
     * caller must treat an incomplete walk as "nothing conclusive happened" — in particular it
     * must not run any cleanup based on what the walk saw, because containers it never reached
     * would look deleted.
     *
     * @param maxContainers caps one pass so a huge tree cannot monopolise the lock. The walk
     *   resumes on the next call; it is not a correctness limit, only a fairness one.
     */
    suspend fun syncIncremental(
        maxContainers: Int = DEFAULT_SYNC_CONTAINER_BUDGET
    ): Result<DriveDeltaPlanner.SyncReport> = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) {
            return@withContext Result.success(DriveDeltaPlanner.SyncReport())
        }
        syncIncrementalLocked(maxContainers)
    }

    /**
     * Like [syncIncremental], but skips the walk when one already ran recently.
     *
     * ## Why this exists
     *
     * `DriveViewModel.init` calls the walk unconditionally, so **every** visit to the Drive tab
     * re-probes the whole cached tree — up to [DEFAULT_SYNC_CONTAINER_BUDGET] containers, one
     * request each. On a real account that is minutes of traffic behind an indeterminate progress
     * strip that gives no hint of what it is doing or how long it will take.
     *
     * The walk does have its own staleness escape hatch
     * ([DriveDeltaPlanner.DEFAULT_MAX_AGE_MS], 6 h), but that is per-container and only decides
     * whether to *re-list*; the cheap `etag` probe is still issued for all of them or the walk
     * could never discover a change in the first place. So the throttle has to sit here, above
     * the walk.
     *
     * @param minIntervalMs how long a previous pass stays authoritative. Five minutes matches
     *   the window used elsewhere in the app for "this data is probably still good" (see
     *   `PhotoRepository.REFRESH_DEDUP_WINDOW_MS`) and is far longer than the time it takes a user
     *   to tab away and back. Pass `0` to force a walk — that is what the header's sync button and
     *   pull-to-refresh should use.
     */
    suspend fun syncIncrementalIfStale(
        minIntervalMs: Long = SYNC_THROTTLE_MS,
        maxContainers: Int = DEFAULT_SYNC_CONTAINER_BUDGET
    ): Result<DriveDeltaPlanner.SyncReport> = withContext(Dispatchers.IO) {
        if (sessionManager.isDemoMode) {
            return@withContext Result.success(DriveDeltaPlanner.SyncReport())
        }
        // Always log the decision. "Nothing in logcat" is indistinguishable from "the walk
        // never started", and that ambiguity is exactly what makes a throttle look like a bug.
        Log.d(
            TAG,
            "syncIncrementalIfStale entered (lastCompleted=$lastSyncCompletedAt, " +
                "window=${minIntervalMs}ms)"
        )

        if (minIntervalMs > 0) {
            val since = System.currentTimeMillis() - lastSyncCompletedAt
            if (lastSyncCompletedAt > 0L && since in 0 until minIntervalMs) {
                Log.i(
                    TAG,
                    "syncIncremental skipped: last pass finished ${since / 1000}s ago " +
                        "(window ${minIntervalMs / 1000}s)"
                )
                return@withContext Result.failure(
                    SyncThrottledException(minIntervalMs - since)
                )
            }
        }

        Log.d(TAG, "syncIncremental starting a walk")
        val result = syncIncrementalLocked(maxContainers)
        // Start the throttle window whenever the pass completed OR only stopped due to the
        // per-pass container budget. Without the budget clause, an account with more containers
        // than the budget never started the throttle and re-walked on every single tab visit.
        val report = result.getOrNull()
        if (report != null && (report.walkCompleted || report.abortReason == BUDGET_ABORT_REASON)) {
            lastSyncCompletedAt = System.currentTimeMillis()
            Log.d(TAG, "syncIncremental finished (completed=${report.walkCompleted}); throttle window starts now")
        }
        result
    }

    /**
     * Signals that a sync was skipped because a recent pass is still authoritative.
     *
     * A dedicated type rather than a bare `Exception` so the ViewModel can tell "nothing to do"
     * apart from "the walk failed" — the former must not surface an error to the user.
     */
    class SyncThrottledException(val remainingMs: Long) :
        Exception("Sync skipped: last pass is still fresh (${remainingMs / 1000}s remaining)")

    /** When the last *completed* walk finished, or 0 if none has. Guards [syncIncrementalIfStale]. */
    @Volatile
    private var lastSyncCompletedAt: Long = 0L

    private suspend fun syncIncrementalLocked(
        maxContainers: Int
    ): Result<DriveDeltaPlanner.SyncReport> {
        wipeBlocked()?.let { return Result.failure(it) }

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        val candidates = try {
            dao.containersForSync().map {
                DriveDeltaPlanner.Candidate(
                    drivewsid = it.drivewsid,
                    parentDrivewsid = it.parentDrivewsid,
                    name = it.name,
                    cachedEtag = it.etag,
                    childrenFetched = it.childrenFetched,
                    lastSyncedAt = it.lastSyncedAt
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "syncIncremental: failed to read candidates", e)
            return Result.failure(e)
        }

        if (candidates.isEmpty()) {
            return Result.success(DriveDeltaPlanner.SyncReport(walkCompleted = true))
        }

        val ordered = DriveDeltaPlanner.orderParentsFirst(candidates)
        val cap = maxContainers.coerceAtLeast(1)
        val budget = if (ordered.size <= cap) {
            ordered
        } else {
            // Prioritize unfetched and least-recently-synced containers while keeping parent-first order
            val prioritySet = ordered
                .sortedWith(compareBy<DriveDeltaPlanner.Candidate> { it.childrenFetched }.thenBy { it.lastSyncedAt })
                .take(cap)
                .mapTo(HashSet()) { it.drivewsid }
            ordered.filter { it.drivewsid in prioritySet }
        }
        val budgetTruncated = budget.size < ordered.size

        var listed = 0
        var skipped = 0
        var removedRows = 0
        var considered = 0
        var abortedReason: String? = null
        val now = System.currentTimeMillis()
        val deadlineMs = now + SYNC_PASS_TIMEOUT_MS

        // Probe in batches of 40 containers per HTTP POST (turns 220 sequential calls / 3 min
        // into ~6 calls / ~2 seconds).
        for (chunk in budget.chunked(PROBE_BATCH_SIZE)) {
            if (isWiping) {
                abortedReason = "正在退出登录，同步已中断"
                break
            }
            if (System.currentTimeMillis() >= deadlineMs) {
                Log.w(TAG, "syncIncremental reached ${SYNC_PASS_TIMEOUT_MS / 1000}s pass timeout after $considered/${budget.size}")
                abortedReason = "同步耗时较长，下次继续"
                break
            }

            val batchResult = batchProbeContainers(chunk)
            if (batchResult is BatchProbeResult.AuthExpired) {
                abortedReason = "认证失效"
                break
            }
            val probeMap = (batchResult as? BatchProbeResult.Success)?.itemsById

            for (candidate in chunk) {
                if (isWiping) {
                    abortedReason = "正在退出登录，同步已中断"
                    break
                }
                if (System.currentTimeMillis() >= deadlineMs) {
                    abortedReason = "同步耗时较长，下次继续"
                    break
                }
                considered++

                val outcome = if (probeMap != null) {
                    syncOneWithProbe(candidate, probeMap[candidate.drivewsid], now)
                } else {
                    syncOne(candidate, now)
                }

                when (outcome) {
                    is SyncOne.Listed -> {
                        listed++
                        removedRows += outcome.removed
                    }
                    SyncOne.Skipped -> skipped++
                    is SyncOne.Failed -> {
                        Log.w(TAG, "syncIncremental: ${candidate.drivewsid} failed: ${outcome.reason}")
                    }
                    SyncOne.Aborted -> {
                        abortedReason = "认证失效"
                        break
                    }
                }
            }
            if (abortedReason != null) break
        }

        val finalAbort = abortedReason ?: if (budgetTruncated) BUDGET_ABORT_REASON else null
        val report = DriveDeltaPlanner.SyncReport(
            containersConsidered = considered,
            listed = listed,
            skipped = skipped,
            removedRows = removedRows,
            walkCompleted = finalAbort == null,
            abortReason = finalAbort
        )
        if (BuildConfig.DEBUG) {
            Log.d(
                TAG,
                "syncIncremental: considered=${report.containersConsidered} listed=$listed " +
                    "skipped=$skipped removed=$removedRows completed=${report.walkCompleted} " +
                    "elapsed=${System.currentTimeMillis() - now}ms"
            )
        }
        return Result.success(report)
    }

    private sealed interface BatchProbeResult {
        data class Success(val itemsById: Map<String, DriveItemEntity>) : BatchProbeResult
        data object AuthExpired : BatchProbeResult
        data object Fallback : BatchProbeResult
    }

    /**
     * Probes up to [PROBE_BATCH_SIZE] containers in a single `POST {drivewsURL}/retrieveItemDetails`
     * request. Falls back cleanly to per-item Go probing if the batch request fails.
     */
    private fun batchProbeContainers(
        chunk: List<DriveDeltaPlanner.Candidate>
    ): BatchProbeResult {
        if (chunk.isEmpty()) return BatchProbeResult.Success(emptyMap())
        val summaryJson = runCatching { JSONObject(Icloudcore.getSessionStateSummary()) }.getOrNull()
        val drivewsUrl = summaryJson?.optString("drivewsURL", "").orEmpty().trimEnd('/')
        if (drivewsUrl.isBlank()) return BatchProbeResult.Fallback

        val cookie = runCatching { Icloudcore.getCurrentCookieString() }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: sessionManager.getCookieString().orEmpty()
        if (cookie.isBlank()) return BatchProbeResult.Fallback

        val isChina = sessionManager.isChinaMainland()
        val origin = if (isChina) "https://www.icloud.com.cn" else "https://www.icloud.com"
        val itemsArr = JSONArray()
        for (c in chunk) {
            itemsArr.put(
                JSONObject()
                    .put("drivewsid", c.drivewsid)
                    .put("partialData", false)
                    .put("includeHierarchy", false)
            )
        }
        val payload = JSONObject().put("items", itemsArr).toString()

        return runCatching {
            val conn = (java.net.URL("$drivewsUrl/retrieveItemDetails").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 12_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Origin", origin)
                setRequestProperty("Referer", "$origin/")
                setRequestProperty("Cookie", cookie)
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
                )
            }
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code in AUTH_STATUS_CODES) return@runCatching BatchProbeResult.AuthExpired
                if (code != 200) {
                    Log.w(TAG, "batchProbeContainers HTTP $code for chunk(${chunk.size}), falling back")
                    return@runCatching BatchProbeResult.Fallback
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
                val arr = when {
                    body.startsWith("{") -> JSONObject(body).optJSONArray("items")
                    body.startsWith("[") -> JSONArray(body)
                    else -> null
                } ?: return@runCatching BatchProbeResult.Fallback

                val map = HashMap<String, DriveItemEntity>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val parsed = DriveItemMapper.parseItem(obj, obj.optString("parentId")) ?: continue
                    map[parsed.drivewsid] = parsed
                }
                BatchProbeResult.Success(map)
            } finally {
                conn.disconnect()
            }
        }.onFailure { e ->
            Log.w(TAG, "batchProbeContainers error (${e.message}), falling back")
        }.getOrDefault(BatchProbeResult.Fallback)
    }

    private sealed interface SyncOne {
        /** The container was re-listed; [removed] rows were deleted as a result. */
        data class Listed(val removed: Int) : SyncOne

        /** `etag` unchanged and recently verified — no network listing, no writes. */
        data object Skipped : SyncOne

        /** This container could not be synced; the walk continues with the next one. */
        data class Failed(val reason: String) : SyncOne

        /** Auth is gone; the walk must stop and the caller should retry later. */
        data object Aborted : SyncOne
    }

    /**
     * Probes one container and lists it only if the planner says so (fallback path when batch
     * probing is unavailable).
     */
    private suspend fun syncOne(
        candidate: DriveDeltaPlanner.Candidate,
        now: Long
    ): SyncOne {
        val probeRaw = Icloudcore.retrieveItemDetails(candidate.drivewsid)
        if (isAuthError(probeRaw)) return SyncOne.Aborted
        val probe = runCatching { DriveItemMapper.parseSingleItem(JSONObject(probeRaw)) }.getOrNull()
        return syncOneWithProbe(candidate, probe, now)
    }

    private suspend fun syncOneWithProbe(
        candidate: DriveDeltaPlanner.Candidate,
        probe: DriveItemEntity?,
        now: Long
    ): SyncOne {
        val freshEtag = probe?.etag
        val action = DriveDeltaPlanner.decide(candidate, freshEtag, now)

        return when (action) {
            DriveDeltaPlanner.Action.SKIP -> {
                val ageMs = now - candidate.lastSyncedAt
                val needsStamp = ageMs > 60L * 60L * 1000L || ageMs < 0L ||
                    (freshEtag != null && freshEtag != candidate.cachedEtag)
                if (needsStamp) {
                    dataMutationLock.withLock {
                        dao.updateProbeResult(
                            drivewsid = candidate.drivewsid,
                            etag = freshEtag,
                            childCount = probe?.directChildrenCount ?: 0,
                            now = now
                        )
                    }
                }
                SyncOne.Skipped
            }

            DriveDeltaPlanner.Action.LIST_UNKNOWN,
            DriveDeltaPlanner.Action.LIST_CHANGED,
            DriveDeltaPlanner.Action.LIST_STALE -> listAndReconcile(candidate, freshEtag, now)
        }
    }

    /**
     * Full re-list of one container, then deletes whatever is no longer there.
     *
     * Also persists [freshEtag] (from the probe) onto the container row so rows like the synthetic
     * `FOLDER::com.apple.CloudDocs::root` obtain their real etag instead of re-listing forever.
     */
    private suspend fun listAndReconcile(
        candidate: DriveDeltaPlanner.Candidate,
        freshEtag: String?,
        now: Long
    ): SyncOne {
        val jsonStr = Icloudcore.retrieveItemDetailsInFolders(candidate.drivewsid)
        if (isAuthError(jsonStr)) return SyncOne.Aborted

        val json = try {
            JSONObject(jsonStr)
        } catch (e: Exception) {
            return SyncOne.Failed("解析失败: ${e.message}")
        }

        if (!json.optBoolean("success", false)) {
            return SyncOne.Failed(json.optString("errorMessage", "目录读取失败"))
        }

        val children = DriveItemMapper.parseFolderList(candidate.drivewsid, json)
            ?: return SyncOne.Failed("响应不是有效的目录列表")

        return dataMutationLock.withLock {
            val freshIds = children.mapTo(HashSet()) { it.drivewsid }
            val localIds = dao.childIdsOf(candidate.drivewsid)
            val removedIds = DriveDeltaPlanner.removedChildren(localIds, freshIds)

            dao.replaceChildrenRaw(candidate.drivewsid, children)
            dao.markChildrenFetchedWithMeta(candidate.drivewsid, freshEtag, children.size, now)

            if (removedIds.isNotEmpty()) {
                val subtree = collectSubtree(removedIds)
                dao.deleteByIdsChunked(subtree)
                Log.d(TAG, "syncIncremental: purged ${subtree.size} rows under ${candidate.drivewsid}")
            }

            SyncOne.Listed(removed = removedIds.size)
        }
    }

    /**
     * Expands a list of ids to include everything beneath them.
     *
     * Breadth-first with a visited set: a malformed parent pointer could otherwise make this
     * loop forever, and the cost of the guard is negligible next to the query.
     */
    private suspend fun collectSubtree(rootIds: List<String>): List<String> {
        val all = LinkedHashSet<String>()
        var frontier = rootIds
        while (frontier.isNotEmpty()) {
            val next = ArrayList<String>()
            for (id in frontier) {
                if (!all.add(id)) continue
                next.addAll(dao.childIdsOf(id))
            }
            frontier = next
        }
        return all.toList()
    }

    // ----------------------------------------------------------------------------------------
    // Session guard (Drive-specific)
    // ----------------------------------------------------------------------------------------

    /**
     * Ensures the Go core has a session with a Drive endpoint.
     *
     * Deliberately checks `drivewsURL`, not `ckDatabaseURL`: an account can have Photos but not
     * Drive (Apple lets you disable iCloud Drive per-account), and in that case the session is
     * "ready" for photos and useless here. Reporting that as a clear error beats minting
     * requests to an empty host.
     *
     * NOTE: does **not** call `bumpSessionGeneration()`. That counter exists to invalidate cached
     * photo CDN signatures (AGENTS §5.3) and bumping it from a Drive code path would mark the
     * entire photo library stale — the exact P2-008 refresh storm.
     */
    suspend fun ensureGoSession(force: Boolean = false): Result<Unit> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                try {
                    if (!force) {
                        val summaryJson = runCatching {
                            JSONObject(Icloudcore.getSessionStateSummary())
                        }.getOrNull()

                        // `docws` must be checked too, not just `drivews`.
                        //
                        // Uploads and downloads resolve their endpoint from
                        // `webservices.docws`, so a session with drivews but no docws passed this
                        // guard and then failed inside the Go call with
                        // `AUTH_EXPIRED: docws endpoint is not set`. That is a terminal error with
                        // no retry, so a queued file was marked FAILED instead of waiting for the
                        // session to finish initialising — observed right after a cold start.
                        val hasActiveSession = summaryJson != null &&
                            summaryJson.optBoolean("hasAuthToken", false) &&
                            summaryJson.optString("drivewsURL", "").isNotBlank() &&
                            summaryJson.optString("docwsURL", "").isNotBlank()

                        if (hasActiveSession) return@withContext Result.success(Unit)
                    }

                    Log.i(TAG, "Rebuilding Go core session for Drive (force=$force)…")
                    var cookieStr = sessionManager.getCookieString()
                    if (cookieStr.isNullOrBlank()) {
                        cookieStr = sessionManager.trySyncFreshCookiesFromWeb()
                    }
                    if (cookieStr.isNullOrBlank()) {
                        return@withContext Result.failure(
                            Exception(appContext.getString(app.acloudroid.qwq.R.string.auth_err_missing_cookie))
                        )
                    }

                    var jsonResult = Icloudcore.initSession(cookieStr, sessionManager.isChinaMainland())
                    var json = JSONObject(jsonResult)

                    if (!json.optBoolean("success", false)) {
                        // Self-healing fallback: probe Android's CookieManager for fresh cookies
                        val freshWebCookie = sessionManager.trySyncFreshCookiesFromWeb()
                        if (!freshWebCookie.isNullOrBlank() && freshWebCookie != cookieStr) {
                            Log.i(TAG, "Retrying Drive Go session init with fresh cookies auto-synced from CookieManager...")
                            jsonResult = Icloudcore.initSession(freshWebCookie, sessionManager.isChinaMainland())
                            json = JSONObject(jsonResult)
                        }
                    }

                    if (!json.optBoolean("success", false)) {
                        val rawErr = json.optString("errorMessage", "")
                        val errMsg = if (rawErr.contains("AUTH_EXPIRED") || rawErr.contains("401")) {
                            val deadToken = sessionManager.extractAuthTokenValue(cookieStr)
                            sessionManager.invalidateToken(deadToken)
                            appContext.getString(app.acloudroid.qwq.R.string.auth_err_expired)
                        } else {
                            rawErr.ifBlank { appContext.getString(app.acloudroid.qwq.R.string.auth_err_session_init_failed) }
                        }
                        return@withContext Result.failure(Exception(errMsg))
                    }

                    if (json.optString("drivewsUrl", "").isBlank()) {
                        Log.w(TAG, "Session has no drivewsUrl — iCloud Drive may be disabled")
                        return@withContext Result.failure(
                            Exception("该 Apple ID 未启用 iCloud Drive")
                        )
                    }

                    // Route info is shared with photos; keep it fresh so the next feature
                    // (and the next cold start) sees the current dsid.
                    val dsid = json.optString("dsid", "")
                    val ckUrl = json.optString("ckDatabaseUrl", "")
                    if (dsid.isNotBlank() && ckUrl.isNotBlank()) {
                        sessionManager.updateRouteInfo(dsid, ckUrl)
                    }

                    Result.success(Unit)
                } catch (e: Exception) {
                    Log.e(TAG, "ensureGoSession error", e)
                    Result.failure(e)
                }
            }
        }

    /**
     * Whether a response is an authentication failure.
     *
     * Reads the structured `errorCode` Go emits (P2-015) instead of regex-matching the raw JSON.
     * Substring matching was the cause of two production incidents where a base64 cursor
     * containing "401" triggered an unnecessary session rebuild (AGENTS §7.1).
     */
    private fun isAuthError(jsonStr: String): Boolean = runCatching {
        val json = JSONObject(jsonStr)
        if (json.optBoolean("success", true)) return@runCatching false
        val code = json.optString("errorCode", "")
        code == "AUTH_EXPIRED" || json.optInt("httpStatus", 0) in AUTH_STATUS_CODES
    }.getOrDefault(false)

    // ----------------------------------------------------------------------------------------
    // Logout guard
    // ----------------------------------------------------------------------------------------

    fun beginWipe() {
        isWiping = true
        Log.i(TAG, "Session teardown started — blocking all drive network entry points")
    }

    fun endWipe() {
        isWiping = false
        Log.i(TAG, "Session teardown finished — drive network entry points re-enabled")
    }

    internal fun isWipeInProgress(): Boolean = isWiping

    private fun wipeBlocked(): Exception? =
        if (isWiping) Exception("正在退出登录，已暂停 iCloud Drive 同步") else null

    val uploadQueue = DriveUploadQueue(database.driveUploadDao())
    private val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())

    /**
     * Deletes cached copies in `cacheDir/drive_uploads` that no live queue row references.
     *
     * Uploads stage the whole file here before streaming (AGENTS §3 forbids passing bytes through
     * JNI), so a rejected or crashed upload can leave a full-size copy behind — the failure path
     * used to skip cleanup entirely and 5.3 GB accumulated from four failed attempts.
     *
     * A sweep at startup is the only way to reclaim copies orphaned by a process death, where no
     * `finally` block ever runs. Live rows are protected by path, and QUEUED/UPLOADING rows are
     * still going to be streamed, so they are kept.
     */
    /** IDs of tasks whose source content:// stream is actively being copied into local cache. */
    private val activePreparingIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /** IDs explicitly cancelled by the user so an in-flight upload never commits or records a ghost row. */
    private val cancelledUploadIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    suspend fun sweepOrphanedUploadCache() = withContext(Dispatchers.IO) {
        runCatching {
            val preparingRows = database.driveUploadDao().getByStatus(DriveUploadStatus.PREPARING)
            for (row in preparingRows) {
                if (row.id !in activePreparingIds) {
                    uploadQueue.markFailed(row.id, "文件读取中断，请重新选择上传")
                }
            }

            val dir = File(appContext.cacheDir, "drive_uploads")
            if (!dir.isDirectory) return@runCatching

            val livePaths = (
                database.driveUploadDao().getPendingUploads() +
                    database.driveUploadDao().getByStatus(DriveUploadStatus.PREPARING)
                ).map { it.localPath }.toSet()

            var removed = 0
            var freed = 0L
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.absolutePath !in livePaths) {
                    val len = file.length()
                    if (file.delete()) {
                        removed++
                        freed += len
                    }
                }
            }
            if (removed > 0) {
                Log.i(TAG, "sweepOrphanedUploadCache: removed $removed file(s), freed ${formatSize(freed)}")
            }
        }.onFailure { Log.w(TAG, "sweepOrphanedUploadCache failed: ${it.message}") }
    }

    /**
     * Drops every cached Drive row.
     *
     * Must run during logout for the same reason photos do (AGENTS §5.5): `drive_items` is keyed
     * by CloudKit-side ids that belong to one specific account. Keeping them across a re-login
     * leaves a tree whose entries the new account cannot fetch, which reads as "folders are there
     * but empty".
     */
    suspend fun wipeAllData(): Boolean = withContext(Dispatchers.IO) {
        try {
            dao.clearAll()
            database.driveUploadDao().deleteAll()
            downloadQueue.clearAll()
            lastSyncCompletedAt = 0L
            listOf("drive_downloads", "drive_preview", "drive_uploads", "drive_thumbs", "drive_icons").forEach { dirName ->
                File(appContext.cacheDir, dirName).deleteRecursively()
            }
            _wipeGeneration.value += 1L
            true
        } catch (e: Exception) {
            Log.e(TAG, "wipeAllData failed", e)
            false
        }
    }

    // ----------------------------------------------------------------------------------------
    // D5 — upload
    // ----------------------------------------------------------------------------------------

    /**
     * What [enqueueUpload] did, so the caller can report it without re-querying the queue.
     */
    sealed interface EnqueueOutcome {
        /** A brand-new row at the original name. */
        data class Queued(val id: Long, val filename: String) : EnqueueOutcome

        /** The file is already waiting or in flight; nothing new was added. */
        data class Deduped(val id: Long, val filename: String) : EnqueueOutcome

        /** An earlier FAILED row for the same file was put back in the queue. */
        data class Revived(val id: Long, val filename: String) : EnqueueOutcome

        /** An earlier copy already went up, so this one is queued under a `(n)` name. */
        data class Renamed(val id: Long, val filename: String, val original: String) : EnqueueOutcome
    }

    suspend fun enqueueUpload(
        uri: Uri,
        targetFolderDrivewsId: String,
        targetFolderPath: String,
        onOutcome: ((EnqueueOutcome) -> Unit)? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it) }

        try {
            var filename = "upload_file"
            var filesize = 0L
            var mimeType = "application/octet-stream"

            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { filename = it }
                    }
                    if (sizeIdx >= 0) {
                        filesize = cursor.getLong(sizeIdx)
                    }
                }
            }

            appContext.contentResolver.getType(uri)?.let { mimeType = it }

            val folderId = targetFolderDrivewsId.ifBlank { DriveItemEntity.ROOT_DRIVEWSID }

            if (sessionManager.isDemoMode) {
                val finalName = if (runCatching { nameExistsInFolder(filename, folderId) }.getOrDefault(false)) {
                    resolveUploadName(filename, folderId)
                } else {
                    filename
                }
                val dotIdx = finalName.lastIndexOf('.')
                val ext = if (dotIdx > 0 && dotIdx < finalName.length - 1) finalName.substring(dotIdx + 1) else ""
                val baseName = if (dotIdx > 0) finalName.substring(0, dotIdx) else finalName
                val docId = "demo_upload_${System.currentTimeMillis()}"
                val drivewsid = "FILE::${DriveItemEntity.CLOUD_DOCS_ZONE}::$docId"
                val previewFile = DrivePreviewCache(appContext).getPreviewFile(drivewsid, ext, finalName)
                val inputStream = appContext.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure(Exception("无法读取选择的文件"))
                inputStream.use { input ->
                    previewFile.outputStream().use { output -> input.copyTo(output) }
                }
                val actualSize = previewFile.length().coerceAtLeast(filesize)
                val nowIso = java.time.Instant.now().toString()
                val entity = DriveItemEntity(
                    drivewsid = drivewsid,
                    docwsid = docId,
                    parentDrivewsid = folderId,
                    name = baseName.ifBlank { finalName },
                    type = DriveItemEntity.TYPE_FILE,
                    zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                    size = actualSize,
                    dateModified = nowIso,
                    dateChanged = nowIso,
                    dateCreated = nowIso,
                    etag = "demo-local",
                    extension = ext.ifBlank { null },
                    directChildrenCount = 0,
                    itemId = "CKH_$docId",
                    iconUrl = null,
                    childrenFetched = true,
                    lastSyncedAt = System.currentTimeMillis(),
                )
                dataMutationLock.withLock { dao.upsert(entity) }
                onOutcome?.invoke(EnqueueOutcome.Queued(0L, finalName))
                return@withContext Result.success(0L)
            }

            // ---------------------------------------------------------------------------------
            // Duplicate handling, BEFORE copying the file.
            //
            // The copy can be gigabytes, so the decision has to happen while the source is still
            // a `content://` handle. Three cases, all keyed on `(filename, filesize)`:
            //
            //   QUEUED / UPLOADING -> skip. Observed on device as the same PNG queued twice in
            //                         one second (#34 and #35) with a successful upload of that
            //                         exact file already in the table twice before it.
            //   FAILED             -> revive that row. A second selection of a file that failed
            //                         means "try again", not "upload another copy"; creating a
            //                         new row leaves the old failure orphaned in the banner.
            //   SUCCESS            -> rename and enqueue. The user genuinely wants another copy
            //                         (maybe after editing), but CloudDocs rejects a same-named
            //                         file in the same folder with 409 UNIQUE_FIELD_FAILURE.
            // ---------------------------------------------------------------------------------
            val duplicate = runCatching { uploadQueue.findDuplicate(filename, filesize) }.getOrNull()
            when (duplicate?.status) {
                DriveUploadStatus.PREPARING, DriveUploadStatus.QUEUED, DriveUploadStatus.UPLOADING -> {
                    Log.i(
                        TAG,
                        "enqueueUpload deduped: #${duplicate.id} already ${duplicate.status} " +
                            "for $filename"
                    )
                    onOutcome?.invoke(EnqueueOutcome.Deduped(duplicate.id, filename))
                    if (duplicate.status != DriveUploadStatus.PREPARING) {
                        DriveUploadWorker.enqueue(appContext)
                    }
                    return@withContext Result.success(duplicate.id)
                }

                DriveUploadStatus.FAILED -> {
                    if (File(duplicate.localPath).exists()) {
                        uploadQueue.retryUpload(duplicate.id)
                        Log.i(TAG, "enqueueUpload revived failed #${duplicate.id} for $filename")
                        onOutcome?.invoke(EnqueueOutcome.Revived(duplicate.id, filename))
                        DriveUploadWorker.enqueue(appContext)
                        return@withContext Result.success(duplicate.id)
                    }
                    // Cached copy was missing (e.g. failed mid-read); remove stale row and re-read.
                    uploadQueue.delete(duplicate.id)
                }

                else -> Unit // no match, or a SUCCESS we will upload again under a new name
            }

            val needsRename = (duplicate != null && duplicate.status == DriveUploadStatus.SUCCESS) ||
                runCatching { nameExistsInFolder(filename, folderId) }.getOrDefault(false)
            val finalName = if (needsRename) resolveUploadName(filename, folderId) else filename

            val uploadDir = File(appContext.cacheDir, "drive_uploads")
            if (!uploadDir.exists()) {
                uploadDir.mkdirs()
            }

            val localFile = File(uploadDir, "upload_${System.currentTimeMillis()}_$filename")

            // Insert a PREPARING row immediately so large (>1 GiB) picks show up in the upload
            // list right away instead of appearing unresponsive while copying to cache.
            val uploadEntity = DriveUploadEntity(
                localPath = localFile.absolutePath,
                targetFolderDrivewsId = folderId,
                targetFolderPath = targetFolderPath.ifBlank { "/" },
                filename = finalName,
                filesize = filesize,
                mimeType = mimeType,
                status = DriveUploadStatus.PREPARING,
                speedText = "正在读取文件..."
            )

            val id = uploadQueue.enqueue(uploadEntity)
            activePreparingIds.add(id)
            var copyCancelled = false
            try {
                val inputStream = appContext.contentResolver.openInputStream(uri)
                if (inputStream == null) {
                    uploadQueue.markFailed(id, "无法读取选择的文件")
                    return@withContext Result.failure(Exception("无法读取选择的文件"))
                }
                inputStream.use { input ->
                    localFile.outputStream().use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var copied = 0L
                        var lastReportMs = System.currentTimeMillis()
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 250L) {
                                lastReportMs = now
                                if (database.driveUploadDao().getById(id) == null) {
                                    copyCancelled = true
                                    break
                                }
                                val label = if (filesize > 0L) {
                                    val pct = ((copied * 100) / filesize).toInt().coerceIn(0, 100)
                                    "正在读取文件 $pct%"
                                } else {
                                    "正在读取文件 ${formatSize(copied)}"
                                }
                                uploadQueue.updateProgressAndSpeed(id, copied, label)
                            }
                        }
                    }
                }
                if (copyCancelled) {
                    runCatching { localFile.delete() }
                    Log.i(TAG, "Cancelled preparing upload #$id for $finalName")
                    return@withContext Result.failure(CancellationException("用户取消了读取"))
                }
                val finalSize = if (filesize > 0L) filesize else localFile.length()
                val transitioned = uploadQueue.markReadyToQueue(id, localFile.absolutePath, finalSize)
                if (!transitioned) {
                    runCatching { localFile.delete() }
                    return@withContext Result.failure(CancellationException("上传任务已取消"))
                }
            } catch (e: CancellationException) {
                runCatching { localFile.delete() }
                if (!copyCancelled) {
                    runCatching { uploadQueue.markFailed(id, "文件读取已取消") }
                }
                throw e
            } catch (e: Exception) {
                runCatching { localFile.delete() }
                runCatching { uploadQueue.markFailed(id, "读取文件失败：${e.message ?: "未知错误"}") }
                throw e
            } finally {
                activePreparingIds.remove(id)
            }

            Log.i(TAG, "Enqueued upload #$id for $finalName into $targetFolderPath")
            onOutcome?.invoke(
                if (finalName != filename) EnqueueOutcome.Renamed(id, finalName, filename)
                else EnqueueOutcome.Queued(id, finalName)
            )
            // Do NOT drain from here.
            //
            // `DriveUploadWorker` is the single drain engine (AGENTS §6.7.9 ①). This used to also
            // call `triggerUploadProcessor()`, and since both loops share `uploadDrainMutex` they
            // did not race — they took turns. The mutex only prevents CONCURRENT execution, not
            // REPEATED execution: engine A drained #13, released the lock, and engine B immediately
            // re-scanned the queue and uploaded the same file again. Observed on device as
            // `Upload finished (active 4 -> 3)` and `Processor executing upload #13` in the same
            // millisecond.
            //
            // Enqueue only writes the row. WorkManager survives a process kill, which the
            // in-process coroutine does not, so the worker is also the safer of the two.
            DriveUploadWorker.enqueue(appContext)

            // WorkManager's KEEP can silently drop us when the unique name is held by a work that
            // JobScheduler has pushed far into the future (observed: TIME=+39m). The ViewModel's
            // 800 ms check is too early to see that, so a later, stricter recheck backs it up.
            scheduleStuckRecheck()

            Result.success(id)
        } catch (e: Exception) {
            Log.e(TAG, "enqueueUpload failed", e)
            Result.failure(e)
        }
    }

    // ----------------------------------------------------------------------------------------
    // Upload naming
    // ----------------------------------------------------------------------------------------

    /** True when [name] is already taken in [folderId] on the server, per the local index. */
    private suspend fun nameExistsInFolder(name: String, folderId: String): Boolean {
        val children = runCatching { database.driveItemDao().getChildren(folderId) }.getOrNull()
            ?: return false
        return children.any { it.name.equals(name, ignoreCase = true) }
    }

    /**
     * `report.pdf` -> `report (2).pdf`, `report (3).pdf`, … until nothing collides.
     *
     * Starts at **2**, not 1: the caller only gets here because a first copy already exists (or
     * is being uploaded), so `(1)` would be a lie.
     *
     * Collisions are checked against both the server-side listing and this app's own pending
     * queue. Checking only one of them is guaranteed to produce a 409 — the server does not know
     * about rows that have not been uploaded yet, and the queue does not know about files other
     * Apple devices put there.
     *
     * Extension splitting reuses [DriveDownloader.splitExtension] so downloads and uploads agree
     * on edge cases (`.hidden` has no extension; `report.tar.gz` becomes `report.tar (2).gz`).
     * After [DriveDownloader.MAX_DUPLICATE_SUFFIX] collisions it falls back to a timestamp rather
     * than looping forever.
     */
    private suspend fun resolveUploadName(original: String, folderId: String): String {
        val (stem, suffix) = DriveDownloader.splitExtension(original)

        val taken = buildSet {
            runCatching { uploadQueue.namesInFolder(folderId) }.getOrNull()?.let { addAll(it) }
            runCatching { database.driveItemDao().getChildren(folderId) }
                .getOrNull()?.forEach { add(it.name) }
        }

        for (n in 2..DriveDownloader.MAX_DUPLICATE_SUFFIX) {
            val candidate = if (suffix.isEmpty()) "$stem ($n)" else "$stem ($n).$suffix"
            if (candidate !in taken) return candidate
        }

        val stamp = System.currentTimeMillis()
        return if (suffix.isEmpty()) "$stem ($stamp)" else "$stem ($stamp).$suffix"
    }

    /** Guards [scheduleStuckRecheck] so a burst of enqueues schedules only one recheck. */
    private val stuckRecheckInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Schedules a delayed recheck for the one failure mode `ExistingWorkPolicy.KEEP` cannot
     * recover from on its own.
     *
     * `KEEP` treats an `ENQUEUED` work as "already handled", which is right for a job about to
     * run and wrong for one JobScheduler has deferred — measured on device as
     * `TIME=+39m21s419ms`, during which every enqueue was silently discarded and the banner sat at
     * "排队中" with no worker ever starting. `pruneStaleWork()` fixes this, but only at process
     * start, so a long-lived process never gets a second chance.
     *
     * Runs on the repository's own scope so it survives the caller (the upload picker callback
     * returns immediately) and is bounded to one in flight at a time.
     */
    private fun scheduleStuckRecheck() {
        if (!stuckRecheckInFlight.compareAndSet(false, true)) return

        scope.launch {
            try {
                delay(STUCK_RECHECK_DELAY_MS)
                if (!uploadQueue.hasPendingWork()) return@launch
                if (DriveUploadWorker.isOutOfWindow(appContext)) {
                    Log.w(TAG, "Upload work is scheduled far out; forcing a drain pass")
                    DriveUploadWorker.forceEnqueue(appContext)
                }
            } catch (e: Exception) {
                Log.w(TAG, "stuck recheck failed: ${e.message}")
            } finally {
                stuckRecheckInFlight.set(false)
            }
        }
    }

    /**
     * Serialises the whole drain loop.
     *
     * ## There is exactly one drain engine now
     *
     * [DriveUploadWorker] is the only caller of [drainUploadQueue]. This used to be shared with an
     * in-process `triggerUploadProcessor()` started from `enqueueUpload`, and the mutex below was
     * installed to stop the two from clashing. It did prevent *concurrent* execution, but not
     * *repeated* execution: after engine A released the lock, engine B re-scanned the queue and
     * uploaded the same rows again.
     *
     * The mutex is kept because WorkManager may still start a second worker instance (a retry
     * racing a fresh enqueue); it now simply serialises worker passes.
     */
    private val uploadDrainMutex = kotlinx.coroutines.sync.Mutex()

    data class DriveDrainSummary(
        val succeeded: Int,
        val failed: Int,
        val haltedByQuota: Boolean,
        val hasRetryableFailure: Boolean
    )

    internal class DriveUploadException(
        val errorCode: String,
        val isRetryable: Boolean,
        message: String
    ) : Exception(message)

    /**
     * Drain entry point for [app.acloudroid.qwq.feature.drive.work.DriveUploadWorker].
     *
     * Returns summary counts plus whether the pass halted on `QUOTA_EXCEEDED` or saw retryable errors.
     */
    suspend fun drainUploadQueue(): DriveDrainSummary = withContext(Dispatchers.IO) {
        var succeeded = 0
        var failed = 0
        var haltedByQuota = false
        var hasRetryableFailure = false
        uploadDrainMutex.withLock {
            uploadQueue.resetUploadingToQueued()
            while (true) {
                if (isWiping || haltedByQuota) break
                val pending = uploadQueue.getNextPending() ?: break
                if (isWiping || haltedByQuota) break
                Log.i(TAG, "Worker executing upload #${pending.id}: ${pending.filename}")
                val res = executeUpload(pending.id)
                if (res.isSuccess) {
                    succeeded++
                } else {
                    failed++
                    val ex = res.exceptionOrNull() as? DriveUploadException
                    if (ex?.errorCode == "QUOTA_EXCEEDED") {
                        haltedByQuota = true
                        Log.w(TAG, "Stopping Drive upload queue pass due to QUOTA_EXCEEDED")
                    } else if (ex?.isRetryable != false) {
                        hasRetryableFailure = true
                    }
                }
            }
        }
        DriveDrainSummary(
            succeeded = succeeded,
            failed = failed,
            haltedByQuota = haltedByQuota,
            hasRetryableFailure = hasRetryableFailure
        )
    }

    suspend fun cancelUpload(uploadId: Long): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            cancelledUploadIds.add(uploadId)
            val upload = database.driveUploadDao().getById(uploadId)
            if (upload != null) {
                // Signal Go FIRST so an active blocking UploadDriveItemByPath aborts its HTTP/MMCS
                // transfer and never calls /update/documents. Deleting the file alone does not stop
                // Go from reading an already-open file descriptor on Linux/Android.
                runCatching { Icloudcore.cancelDriveUpload(upload.localPath) }
                runCatching { Icloudcore.clearDriveUploadProgress(upload.localPath) }
                uploadQueue.delete(uploadId)
                runCatching { File(upload.localPath).delete() }
                Log.i(TAG, "Cancelled upload #$uploadId for ${upload.filename}")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "cancelUpload failed for #$uploadId", e)
            Result.failure(e)
        }
    }

    suspend fun retryUpload(uploadId: Long): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val upload = database.driveUploadDao().getById(uploadId)
            if (upload != null) {
                uploadQueue.retryUpload(uploadId)
                Log.i(TAG, "Retrying upload #$uploadId for ${upload.filename}")
                DriveUploadWorker.enqueue(appContext)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "retryUpload failed for #$uploadId", e)
            Result.failure(e)
        }
    }

    suspend fun executeUpload(uploadId: Long): Result<String> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it) }

        val upload = database.driveUploadDao().getById(uploadId)
            ?: return@withContext Result.failure(Exception("上传任务 #$uploadId 不存在"))

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            val err = sessionCheck.exceptionOrNull() ?: Exception("会话建立失败")
            uploadQueue.markFailed(uploadId, err.message ?: "会话建立失败")
            return@withContext Result.failure(err)
        }

        val wipeErr = wipeBlocked()
        if (wipeErr != null) {
            return@withContext Result.failure(wipeErr)
        }

        // Large files (> 1 GiB) on 云上贵州 go through native MMCS V1 inside Go, which needs
        // persisted "大文件上传" credentials installed in Go memory before the upload starts.
        if (upload.filesize > NativeUploadRepository.WEB_SINGLE_FILE_LIMIT_BYTES) {
            nativeUploadRepository?.ensureRestored()
        }

        uploadQueue.markUploading(uploadId)

        // Session start, kept only for the completion message.
        val transferStartMs = System.currentTimeMillis()

        // --- Sliding-window speed tracking ------------------------------------------------
        //
        // The previous formula was `bytes / (now - phaseStartMs)` — a *cumulative average* since
        // the phase began. That is monotonically decreasing by construction, so a healthy transfer
        // looked like it was slowing down, and it is completely blind to a stall (a frozen counter
        // still yields a large "average").
        //
        // Observed on device: `1.6 MB/s (100%)` followed 30 s later by `652 KB/s (100%)` for the
        // same file — the same cumulative average, falling.
        //
        // The window below reports the rate over the last ~2 s, which is what a user expects from
        // a speed readout and which drops to `0 B/s` when bytes genuinely stop moving.
        var lastPhase = ""
        var winStartMs = System.currentTimeMillis()
        var winStartRead = 0L
        var lastRead = 0L
        var lastNonZeroBps = 0L
        var lastProgressMoveMs = System.currentTimeMillis()

        val pollJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                kotlinx.coroutines.delay(250)
                val pObj: JSONObject = runCatching {
                    JSONObject(Icloudcore.getDriveUploadProgress(upload.localPath))
                }.getOrNull() ?: continue

                val read = pObj.optLong("bytesUploaded", 0L)
                // Go reports the authoritative total for the phase. Trust it over the `filesize`
                // captured at enqueue time: that value can be 0 when the picker's cursor had no
                // SIZE column, in which case the poller divided by a stale fallback and pinned the
                // bar at 100%.
                val reportedTotal = pObj.optLong("totalBytes", 0L)
                val total = if (reportedTotal > 0L) reportedTotal else upload.filesize
                val phase = pObj.optString("phase", "UPLOAD")
                val currentChunk = pObj.optInt("currentChunk", 0)
                val totalChunks = pObj.optInt("totalChunks", 0)
                val now = System.currentTimeMillis()

                if (phase != lastPhase) {
                    lastPhase = phase
                    winStartMs = now
                    winStartRead = read
                    lastRead = read
                    lastNonZeroBps = 0L
                    lastProgressMoveMs = now
                }

                if (phase == "HASH" || phase == "COMMIT") {
                    val pct = if (total > 0) ((read * 100) / total).toInt().coerceIn(0, 100) else 0
                    val speedText = if (phase == "HASH") "校验中 $pct%" else "正在写入云盘..."
                    uploadQueue.updateProgressAndSpeed(uploadId, read, speedText)
                    continue
                }

                if (read < lastRead) {
                    // A retried upload restarted from byte 0; reset speed window cleanly.
                    winStartMs = now
                    winStartRead = read
                    lastNonZeroBps = 0L
                    lastProgressMoveMs = now
                } else if (read > lastRead) {
                    lastProgressMoveMs = now
                }

                // Sample speed BEFORE rolling the window so the rollover tick does not collapse
                // `(read - winStartRead)` to 0 and flash a bogus zero/preparing state.
                val winMs = now - winStartMs
                val rawBps = if (winMs >= 250L) {
                    ((read - winStartRead) * 1000L / winMs).coerceAtLeast(0L)
                } else {
                    lastNonZeroBps
                }
                if (rawBps > 0L) {
                    lastNonZeroBps = rawBps
                }
                if (winMs >= SPEED_WINDOW_MS) {
                    winStartMs = now
                    winStartRead = read
                }
                lastRead = read

                // Bridge short gaps between MMCS chunk PUTs (~1 s for putComplete + next chunk
                // encryption) with the recent rate instead of flickering to 0 B/s or "准备中...".
                val displayBps = when {
                    rawBps > 0L -> rawBps
                    lastNonZeroBps > 0L && now - lastProgressMoveMs < CHUNK_GAP_HOLD_MS -> lastNonZeroBps
                    else -> 0L
                }
                val pct = if (total > 0) ((read * 100) / total).toInt().coerceIn(0, 100) else 0
                val chunkPart = if (totalChunks > 0 && currentChunk > 0) " 分片 $currentChunk/$totalChunks" else ""
                val speedPart = when {
                    displayBps > 0L -> formatSpeed(displayBps)
                    read > 0L || lastNonZeroBps > 0L -> "0 B/s"
                    else -> ""
                }

                // Once every byte is in, stop quoting a rate. A 0-length delta window makes any
                // computed speed meaningless, and "652 KB/s (100%)" was being read by the user as
                // "still transferring" while the commit round trip ran.
                val speedText = when {
                    total > 0 && read >= total -> "正在写入云盘..."
                    speedPart.isNotEmpty() -> "上传中… $speedPart$chunkPart ($pct%)"
                    chunkPart.isNotEmpty() -> "上传中…$chunkPart ($pct%)"
                    else -> "上传中… ($pct%)"
                }

                uploadQueue.updateProgressAndSpeed(uploadId, read, speedText)
            }
        }

        try {
            if (uploadId in cancelledUploadIds || database.driveUploadDao().getById(uploadId) == null) {
                pollJob.cancelAndJoin()
                cancelledUploadIds.remove(uploadId)
                runCatching { File(upload.localPath).delete() }
                Log.i(TAG, "Upload #$uploadId cancelled before JNI start")
                return@withContext Result.failure(Exception("上传已取消"))
            }

            var jsonResult = Icloudcore.uploadDriveItemByPath(
                upload.localPath,
                upload.filename,
                upload.mimeType,
                upload.targetFolderPath
            )

            var obj = JSONObject(jsonResult)
            if (!obj.optBoolean("success", false) && isAuthError(jsonResult) &&
                uploadId !in cancelledUploadIds
            ) {
                Log.w(TAG, "executeUpload got auth error, forcing session rebuild…")
                val rebuildCheck = ensureGoSession(force = true)
                if (rebuildCheck.isSuccess && uploadId !in cancelledUploadIds) {
                    jsonResult = Icloudcore.uploadDriveItemByPath(
                        upload.localPath,
                        upload.filename,
                        upload.mimeType,
                        upload.targetFolderPath
                    )
                    obj = JSONObject(jsonResult)
                }
            }

            // Stop the progress poller BEFORE writing terminal queue state or refreshing the
            // folder. Otherwise Go's deferred clearDriveUploadProgress makes the next 250 ms
            // tick read {bytesUploaded: 0, phase: "HASH"} and overwrite the SUCCESS row with
            // "校验中 0%" while refreshFolder() is in flight.
            pollJob.cancelAndJoin()

            val wasCancelled = cancelledUploadIds.remove(uploadId) ||
                obj.optString("errorCode", "") == "CANCELLED" ||
                database.driveUploadDao().getById(uploadId) == null
            if (wasCancelled) {
                runCatching { File(upload.localPath).delete() }
                Log.i(TAG, "Upload #$uploadId cancelled cleanly; skipping commit/UI upsert")
                return@withContext Result.failure(Exception("上传已取消"))
            }

            val uploadElapsedSec = ((System.currentTimeMillis() - transferStartMs) / 1000.0).coerceAtLeast(0.001)
            val speedText = formatSpeed((upload.filesize / uploadElapsedSec).toLong())

            if (obj.optBoolean("success", false)) {
                val docId = obj.optString("documentId", "")
                val drivewsid = obj.optString("drivewsId", "").ifBlank {
                    if (docId.isNotBlank()) "FILE::$docId" else "FILE::${upload.targetFolderDrivewsId}::$uploadId"
                }

                // Upsert the newly uploaded file locally so it shows immediately
                // even if server-side index refresh has a slight delay
                val now = System.currentTimeMillis()
                val newEntity = DriveItemEntity(
                    drivewsid = drivewsid,
                    docwsid = docId,
                    parentDrivewsid = upload.targetFolderDrivewsId,
                    name = upload.filename,
                    type = DriveItemEntity.TYPE_FILE,
                    zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                    size = upload.filesize,
                    dateModified = null,
                    dateChanged = null,
                    dateCreated = null,
                    etag = null,
                    extension = upload.filename.substringAfterLast('.', "").takeIf { it.isNotBlank() },
                    directChildrenCount = 0,
                    itemId = docId,
                    iconUrl = null,
                    childrenFetched = false,
                    lastSyncedAt = now
                )
                dataMutationLock.withLock {
                    dao.upsert(newEntity)
                }

                uploadQueue.updateProgressAndSpeed(uploadId, upload.filesize, speedText)
                uploadQueue.markSuccess(uploadId, docId)
                Log.i(TAG, "Upload #$uploadId succeeded for ${upload.filename}, documentId=$docId, speed=$speedText")

                // Clean up cached upload copy
                runCatching { File(upload.localPath).delete() }

                // Trigger folder refresh to update current directory listing
                refreshFolder(upload.targetFolderDrivewsId)

                Result.success(docId)
            } else {
                val rawErrMsg = obj.optString("errorMessage", "文件上传失败")
                val errCode = obj.optString("errorCode", "?")

                // Always log the server's verbatim message before rewriting it.
                //
                // The friendly-text branch below replaces the payload with a Chinese string,
                // which is exactly how the real cause of a large-file rejection became
                // undiagnosable: the log said "文件过大 … 服务端拒绝了本次上传" with no
                // indication of WHICH endpoint refused or with what code.
                Log.w(TAG, "Upload #$uploadId failed raw: status=${obj.optInt("httpStatus", 0)} " +
                    "code=$errCode size=${upload.filesize} msg=$rawErrMsg")

                val displayErr = when {
                    // CloudDocs rejects a second file with the same name in the same folder
                    // with 409 UNIQUE_FIELD_FAILURE.
                    rawErrMsg.contains("UNIQUE_FIELD_FAILURE") -> "同名文件已存在：${upload.filename}"

                    errCode == "NATIVE_AUTH_EXPIRED" ->
                        "“大文件上传”登录已过期，请在 设置 → 高级功能 → 大文件上传 中重新登录后重试"

                    errCode == "QUOTA_EXCEEDED" ->
                        rawErrMsg.ifBlank { "iCloud 储存空间已满，请清理空间或升级 iCloud+" }

                    // 413 is a REGION limit, not an app limit (ISS-057).
                    rawErrMsg.contains("413") || rawErrMsg.contains("Too Large") ->
                        "文件过大 (${formatSize(upload.filesize)})。" +
                            "当前账号（云上贵州区）无法通过网页通道上传超过 1 GB 的文件，请确认已在 设置 → 高级功能 → 大文件上传 中登录。"

                    else -> rawErrMsg
                }
                uploadQueue.markFailed(uploadId, displayErr)
                        Log.w(TAG, "Upload #$uploadId failed for ${upload.filename}: $displayErr")

                        // Keep the cached copy while the failed task remains in the queue so the user
                        // can click Retry. When the user dismisses/cancels the item, `cancelUpload`
                        // deletes the file. `sweepOrphanedUploadCache` prunes old orphans on startup.
                        val isRetryable = errCode !in setOf(
                            "QUOTA_EXCEEDED",
                            "NATIVE_AUTH_EXPIRED",
                            "REGION_UPLOAD_LIMIT",
                            "NATIVE_ACCOUNT_MISMATCH"
                        ) && !rawErrMsg.contains("UNIQUE_FIELD_FAILURE")
                        Result.failure(DriveUploadException(errCode, isRetryable, displayErr))
                    }
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    // WorkManager cancels the worker when the OS reclaims it or when the unique work
                    // is replaced. The Go call is a blocking JNI call, so it does NOT stop when the
                    // coroutine is cancelled — it keeps streaming until it returns or the socket
                    // dies, and we lose the result.
                    //
                    // Leaving the row in UPLOADING is the failure mode that caused #21 to be
                    // uploaded twice: the next drain pass called resetUploadingToQueued(), saw it as
                    // an orphaned in-flight row, and restarted it from byte 0. Park it back to QUEUED
                    // explicitly so that the restart decision is at least recorded and visible.
                    Log.w(TAG, "executeUpload #$uploadId cancelled mid-flight; returning it to QUEUED")
                    runCatching { uploadQueue.markQueued(uploadId) }
                    throw ce
                } finally {
                    pollJob.cancel()

                    // Drop the Go-side progress entry. `uploadDriveItemFromFile` clears it from a
                    // `defer`, but that only runs when the JNI call actually returns: a process kill
                    // or a coroutine cancelled while the blocking call is in flight leaves the entry
                    // behind. `GetDriveUploadProgress`'s basename fallback would then hand that
                    // abandoned counter to the NEXT upload, and the banner showed a stalled
                    // percentage for a file that had not moved a byte.
                    runCatching { Icloudcore.clearDriveUploadProgress(upload.localPath) }
                }
    }

    // ----------------------------------------------------------------------------------------
    // D6 — Directory operations (Create, Rename, Move, Delete/Trash)
    // ----------------------------------------------------------------------------------------

    /**
     * Creates a new folder under [parentDrivewsId] with the given [folderName].
     */
    suspend fun createFolder(parentDrivewsId: String, folderName: String): Result<DriveItemEntity> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it) }
        if (sessionManager.isDemoMode) {
            val id = "demo_folder_${System.currentTimeMillis()}"
            val entity = DriveItemEntity(
                drivewsid = "FOLDER::com.apple.CloudDocs::$id",
                docwsid = id,
                parentDrivewsid = parentDrivewsId.ifBlank { DriveItemEntity.ROOT_DRIVEWSID },
                name = folderName.trim().ifBlank { "New Folder" },
                type = DriveItemEntity.TYPE_FOLDER,
                zone = DriveItemEntity.CLOUD_DOCS_ZONE,
                size = 0L,
                dateModified = "2026-12-30T08:00:00Z",
                dateChanged = "2026-12-30T08:00:00Z",
                dateCreated = "2026-12-30T08:00:00Z",
                etag = "demo-local",
                extension = null,
                directChildrenCount = 0,
                itemId = "CKH_$id",
                iconUrl = null,
                childrenFetched = true,
                lastSyncedAt = System.currentTimeMillis(),
            )
            dataMutationLock.withLock { dao.upsert(entity) }
            return@withContext Result.success(entity)
        }

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        val jsonStr = Icloudcore.createDriveFolder(parentDrivewsId, folderName)
        val obj = JSONObject(jsonStr)
        if (!obj.optBoolean("success", false)) {
            val errMsg = obj.optString("errorMessage", "新建文件夹失败")
            return@withContext Result.failure(Exception(errMsg))
        }

        val itemsArr = obj.optJSONArray("items")
        if (itemsArr == null || itemsArr.length() == 0) {
            return@withContext Result.failure(Exception("服务端未返回新文件夹信息"))
        }

        val firstObj = itemsArr.getJSONObject(0)
        val entity = DriveItemMapper.parseItem(firstObj, parentDrivewsId)
            ?: return@withContext Result.failure(Exception("解析新文件夹属性失败"))

        dataMutationLock.withLock {
            dao.upsert(entity)
        }

        refreshFolder(parentDrivewsId)
        Result.success(entity)
    }

    /**
     * Renames a file or folder identified by [drivewsid] to [newName].
     */
    suspend fun renameItem(drivewsid: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it) }

        val item = dao.getById(drivewsid) ?: return@withContext Result.failure(Exception("找不到指定的项目"))
        if (sessionManager.isDemoMode) {
            dataMutationLock.withLock { dao.updateNameAndEtag(drivewsid, newName, item.etag) }
            return@withContext Result.success(Unit)
        }

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        var jsonStr = Icloudcore.renameDriveItem(drivewsid, item.etag.orEmpty(), newName)
        var obj = JSONObject(jsonStr)

        if (!obj.optBoolean("success", false) && isAuthError(obj.optString("errorCode", ""))) {
            Log.w(TAG, "renameItem got auth error, forcing session rebuild…")
            ensureGoSession(force = true)
            jsonStr = Icloudcore.renameDriveItem(drivewsid, item.etag.orEmpty(), newName)
            obj = JSONObject(jsonStr)
        }

        if (!obj.optBoolean("success", false)) {
            val errMsg = obj.optString("errorMessage", "重命名失败")
            return@withContext Result.failure(Exception(errMsg))
        }

        val itemsArr = obj.optJSONArray("items")
        val newEtag = if (itemsArr != null && itemsArr.length() > 0) {
            itemsArr.getJSONObject(0).optString("etag", item.etag)
        } else item.etag

        dataMutationLock.withLock {
            dao.updateNameAndEtag(drivewsid, newName, newEtag)
        }
        refreshFolder(item.parentDrivewsid)

        Result.success(Unit)
    }

    /**
     * Moves a set of [items] into the folder [targetDrivewsId].
     */
    suspend fun moveItems(items: List<DriveItemEntity>, targetDrivewsId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext Result.success(Unit)
        wipeBlocked()?.let { return@withContext Result.failure(it) }

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        val reqArr = JSONArray()
        items.forEach { item ->
            val o = JSONObject()
            o.put("drivewsid", item.drivewsid)
            o.put("etag", item.etag.orEmpty())
            reqArr.put(o)
        }

        var jsonStr = Icloudcore.moveDriveItems(targetDrivewsId, reqArr.toString())
        var obj = JSONObject(jsonStr)

        if (!obj.optBoolean("success", false) && isAuthError(obj.optString("errorCode", ""))) {
            Log.w(TAG, "moveItems got auth error, forcing session rebuild…")
            ensureGoSession(force = true)
            jsonStr = Icloudcore.moveDriveItems(targetDrivewsId, reqArr.toString())
            obj = JSONObject(jsonStr)
        }

        if (!obj.optBoolean("success", false)) {
            val errMsg = obj.optString("errorMessage", "移动失败")
            return@withContext Result.failure(Exception(errMsg))
        }

        val sourceParents = items.map { it.parentDrivewsid }.distinct()
        dataMutationLock.withLock {
            items.forEach { item ->
                dao.updateParentAndEtag(item.drivewsid, targetDrivewsId, item.etag)
            }
        }

        sourceParents.forEach { refreshFolder(it) }
        refreshFolder(targetDrivewsId)

        Result.success(Unit)
    }

    /**
     * Moves a set of [items] to Trash.
     */
    suspend fun deleteItems(items: List<DriveItemEntity>): Result<Unit> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext Result.success(Unit)
        wipeBlocked()?.let { return@withContext Result.failure(it) }
        if (sessionManager.isDemoMode) {
            dataMutationLock.withLock {
                dao.deleteByIds(items.map { it.drivewsid })
            }
            return@withContext Result.success(Unit)
        }

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        val reqArr = JSONArray()
        items.forEach { item ->
            val o = JSONObject()
            o.put("drivewsid", item.drivewsid)
            o.put("etag", item.etag.orEmpty())
            reqArr.put(o)
        }

        var jsonStr = Icloudcore.moveDriveItemsToTrash(reqArr.toString())
        var obj = JSONObject(jsonStr)

        if (!obj.optBoolean("success", false) && isAuthError(obj.optString("errorCode", ""))) {
            Log.w(TAG, "deleteItems got auth error, forcing session rebuild…")
            ensureGoSession(force = true)
            jsonStr = Icloudcore.moveDriveItemsToTrash(reqArr.toString())
            obj = JSONObject(jsonStr)
        }

        if (!obj.optBoolean("success", false)) {
            val errMsg = obj.optString("errorMessage", "移入最近删除失败")
            return@withContext Result.failure(Exception(errMsg))
        }

        val ids = items.map { it.drivewsid }
        val sourceParents = items.map { it.parentDrivewsid }.distinct()

        dataMutationLock.withLock {
            dao.deleteByIdsChunked(ids)
        }
        sourceParents.forEach { refreshFolder(it) }

        Result.success(Unit)
    }

    /** Result item for instant local Drive search, carrying its resolved parent folder path. */
    data class DriveSearchHit(
        val item: DriveItemEntity,
        val folderPath: String
    )

    /**
     * Searches cached Drive items in Room by display name or extension and attaches each hit's
     * human-readable parent path (e.g. `/Documents/Contracts`).
     */
    suspend fun searchLocalItems(query: String, limit: Int = 200): List<DriveSearchHit> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val escaped = trimmed
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        val matches = dao.searchItems(escapedQuery = escaped, limit = limit)
        if (matches.isEmpty()) return@withContext emptyList()

        val containerMap = dao.getAllContainers().associateBy { it.drivewsid }
        matches.map { item ->
            DriveSearchHit(
                item = item,
                folderPath = buildParentPath(item.parentDrivewsid, containerMap)
            )
        }
    }

    /** Resolves the full ancestor chain from Drive root down to [targetFolder] (inclusive). */
    suspend fun resolveTrailToFolder(targetFolder: DriveItemEntity, rootName: String): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val containerMap = dao.getAllContainers().associateBy { it.drivewsid }
            val chain = mutableListOf<Pair<String, String>>()
            val visited = mutableSetOf<String>()
            var curr: DriveItemEntity? = targetFolder
            while (curr != null && curr.drivewsid != DriveItemEntity.ROOT_DRIVEWSID && visited.add(curr.drivewsid)) {
                chain.add(0, curr.drivewsid to curr.name)
                curr = containerMap[curr.parentDrivewsid]
            }
            chain.add(0, DriveItemEntity.ROOT_DRIVEWSID to rootName)
            chain
        }

    private fun buildParentPath(parentId: String, containerMap: Map<String, DriveItemEntity>): String {
        if (parentId.isBlank() || parentId == DriveItemEntity.ROOT_DRIVEWSID) return "/"
        val segments = mutableListOf<String>()
        val visited = mutableSetOf<String>()
        var curr: String? = parentId
        while (curr != null && curr != DriveItemEntity.ROOT_DRIVEWSID && visited.add(curr)) {
            val node = containerMap[curr] ?: break
            segments.add(0, node.name)
            curr = node.parentDrivewsid
        }
        return if (segments.isEmpty()) "/" else "/" + segments.joinToString("/")
    }

    /**
     * Lists items in iCloud Drive Recently Deleted (`TRASH_ROOT`) or a subfolder inside Trash.
     *
     * Intentionally bypasses Room `drive_items` so trashed nodes never leak into normal directory
     * browsing, incremental sync, or the move target picker.
     */
    suspend fun listTrashFolder(
        drivewsid: String = DriveItemEntity.TRASH_ROOT_DRIVEWSID
    ): Result<List<DriveTrashItem>> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it) }
        if (sessionManager.isDemoMode) return@withContext Result.success(emptyList())

        val target = drivewsid.ifBlank { DriveItemEntity.TRASH_ROOT_DRIVEWSID }
        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        try {
            var jsonStr = Icloudcore.retrieveItemDetailsInFolders(target)
            if (isAuthError(jsonStr)) {
                Log.w(TAG, "listTrashFolder got auth error, forcing session rebuild…")
                val rebuild = ensureGoSession(force = true)
                if (rebuild.isFailure) {
                    return@withContext Result.failure(rebuild.exceptionOrNull() ?: Exception("会话重建失败"))
                }
                jsonStr = Icloudcore.retrieveItemDetailsInFolders(target)
            }

            val obj = JSONObject(jsonStr)
            if (!obj.optBoolean("success", false)) {
                val errMsg = obj.optString("errorMessage", "最近删除读取失败")
                Log.w(TAG, "listTrashFolder failed drivewsid=$target: $errMsg")
                return@withContext Result.failure(Exception(errMsg))
            }

            val items = DriveItemMapper.parseTrashList(target, obj)
                ?: return@withContext Result.failure(Exception("最近删除解析失败"))

            val sorted = items.sortedWith(
                compareBy<DriveTrashItem> { if (it.isContainer) 0 else 1 }
                    .thenBy { it.dateExpiration ?: "\uFFFF" }
                    .thenBy { it.displayName.lowercase() }
            )
            Result.success(sorted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "listTrashFolder unexpected error", e)
            Result.failure(e)
        }
    }

    /**
     * Restores [items] from Recently Deleted back to their original Drive locations
     * (`POST {drivews}/putBackItemsFromTrash`) and refreshes affected parent folders in Room.
     */
    suspend fun recoverFromTrash(items: List<DriveTrashItem>): Result<List<String>> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext Result.success(emptyList())
        wipeBlocked()?.let { return@withContext Result.failure(it) }

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        try {
            val reqArr = JSONArray()
            items.forEach { item ->
                val o = JSONObject()
                o.put("drivewsid", item.drivewsid)
                o.put("etag", item.etag.orEmpty())
                reqArr.put(o)
            }

            var jsonStr = Icloudcore.putBackDriveItemsFromTrash(reqArr.toString())
            var obj = JSONObject(jsonStr)
            if (!obj.optBoolean("success", false) && isAuthError(obj.optString("errorCode", ""))) {
                Log.w(TAG, "recoverFromTrash got auth error, forcing session rebuild…")
                val rebuild = ensureGoSession(force = true)
                if (rebuild.isFailure) {
                    return@withContext Result.failure(rebuild.exceptionOrNull() ?: Exception("会话重建失败"))
                }
                jsonStr = Icloudcore.putBackDriveItemsFromTrash(reqArr.toString())
                obj = JSONObject(jsonStr)
            }

            if (!obj.optBoolean("success", false)) {
                val errMsg = obj.optString("errorMessage", "恢复失败")
                return@withContext Result.failure(Exception(errMsg))
            }

            val restoredParents = linkedSetOf<String>()
            val respItems = obj.optJSONArray("items")
            if (respItems != null) {
                for (i in 0 until respItems.length()) {
                    val parentId = respItems.optJSONObject(i)?.optString("parentId")
                        ?.takeIf { it.isNotBlank() && it != DriveItemEntity.TRASH_ROOT_DRIVEWSID }
                    if (parentId != null) restoredParents.add(parentId)
                }
            }
            if (restoredParents.isEmpty()) {
                restoredParents.add(DriveItemEntity.ROOT_DRIVEWSID)
            }
            // Refresh any parent folder that is already cached in Room so the restored item appears right away.
            restoredParents.forEach { parentId ->
                if (parentId == DriveItemEntity.ROOT_DRIVEWSID || dao.getById(parentId) != null) {
                    refreshFolder(parentId)
                }
            }
            Result.success(restoredParents.toList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "recoverFromTrash unexpected error", e)
            Result.failure(e)
        }
    }

    /**
     * Permanently deletes [items] from Recently Deleted (`POST {drivews}/deleteItems`).
     * This action cannot be undone.
     */
    suspend fun permanentlyDeleteFromTrash(items: List<DriveTrashItem>): Result<Unit> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext Result.success(Unit)
        wipeBlocked()?.let { return@withContext Result.failure(it) }

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        try {
            val reqArr = JSONArray()
            items.forEach { item ->
                val o = JSONObject()
                o.put("drivewsid", item.drivewsid)
                o.put("etag", item.etag.orEmpty())
                o.put("clientId", item.drivewsid)
                reqArr.put(o)
            }

            var jsonStr = Icloudcore.deleteDriveItems(reqArr.toString())
            var obj = JSONObject(jsonStr)
            if (!obj.optBoolean("success", false) && isAuthError(obj.optString("errorCode", ""))) {
                Log.w(TAG, "permanentlyDeleteFromTrash got auth error, forcing session rebuild…")
                val rebuild = ensureGoSession(force = true)
                if (rebuild.isFailure) {
                    return@withContext Result.failure(rebuild.exceptionOrNull() ?: Exception("会话重建失败"))
                }
                jsonStr = Icloudcore.deleteDriveItems(reqArr.toString())
                obj = JSONObject(jsonStr)
            }

            if (!obj.optBoolean("success", false)) {
                val errMsg = obj.optString("errorMessage", "永久删除失败")
                return@withContext Result.failure(Exception(errMsg))
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "permanentlyDeleteFromTrash unexpected error", e)
            Result.failure(e)
        }
    }

    /**
     * Returns all cached containers for the move target picker.
     */
    suspend fun getAllContainers(): List<DriveItemEntity> = withContext(Dispatchers.IO) {
        dao.getAllContainers()
    }

    // ----------------------------------------------------------------------------------------
    // D4 — download
    // ----------------------------------------------------------------------------------------

    /**
     * Downloads one file into the shared Downloads collection.
     *
     * ## Why this does not take [DataMutationLock]
     *
     * That lock exists to serialise writes to `drive_items` (AGENTS §12). A download writes no
     * database rows at all — it only reads one row and streams bytes to storage. Taking the lock
     * would make every download queue behind the incremental sync walk, which can run for
     * minutes over a large tree, and it would **block the very sync that is holding the lock
     * from finishing** if the download were slow. The lock protects a resource this path does not
     * touch.
     *
     * ## Why the URL is always re-minted
     *
     * The signed URL from `download/by_id` is short-lived. Caching it would look like an
     * optimisation and then fail for the user who starts a download, backgrounds the app, and
     * resumes ten minutes later. Minting costs one small request; a stale URL costs a failed
     * multi-megabyte download.
     */
    private val downloadQueue = DriveDownloadQueue()
    val downloadQueueTasks: StateFlow<Map<String, DriveDownloadTaskState>> = downloadQueue.tasks

    /** Enqueues a file for background download via [DriveDownloadQueue]. */
    suspend fun enqueueDownload(drivewsid: String) {
        if (isWiping) return
        val item = dao.getById(drivewsid) ?: return
        if (item.type != DriveItemEntity.TYPE_FILE) return
        downloadQueue.enqueue(item) { taskItem, onProgress ->
            downloadFile(taskItem.drivewsid, onProgress)
        }
    }

    /** Cancels an active or queued download task. */
    suspend fun cancelDownload(drivewsid: String) {
        downloadQueue.cancel(drivewsid)
    }

    /**
     * Checks if a file has already been downloaded to the local Downloads directory.
     *
     * Returns the [DriveDownloadOutcome] with uri if found, allowing instant local opening.
     */
    suspend fun checkDownloadedFile(item: DriveItemEntity): DriveDownloadOutcome? = withContext(Dispatchers.IO) {
        if (item.type != DriveItemEntity.TYPE_FILE) return@withContext null
        val fileName = DriveDownloader.sanitizeFileName(item.name, item.extension)
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/AClouDroid"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
            val selectionArgs = arrayOf(fileName, "$relativePath/")
            val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE)

            try {
                appContext.contentResolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        val sizeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                        val id = cursor.getLong(idIndex)
                        val size = if (sizeIndex >= 0) cursor.getLong(sizeIndex) else 0L
                        val contentUri = ContentUris.withAppendedId(collection, id)
                        return@withContext DriveDownloadOutcome(
                            uri = contentUri,
                            displayLocation = "下载/AClouDroid",
                            bytes = size
                        )
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "checkDownloadedFile query failed: ${e.message}")
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "AClouDroid")
            val file = File(dir, fileName)
            if (file.exists() && file.length() > 0) {
                return@withContext DriveDownloadOutcome(
                    uri = Uri.fromFile(file),
                    displayLocation = "下载/AClouDroid",
                    bytes = file.length()
                )
            }
        }
        null
    }

    private val thumbnailUrlCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val thumbnailMissCache = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val thumbnailInFlight = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<String?>>()
    private val thumbnailSemaphore = kotlinx.coroutines.sync.Semaphore(4)
    private val iWorkShortGuidCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Fetches the iCloud `shortGUID` for an iWork document (Pages / Numbers / Keynote) via
     * `POST {drivewsURL}/retrieveItemDetails` so [DriveIWorkWebDialog] can jump straight into
     * `https://www.icloud.com[.cn]/<suite>/<shortGUID>#<title>` instead of the suite list page.
     */
    suspend fun resolveIWorkShortGuid(drivewsid: String): String? = withContext(Dispatchers.IO) {
        if (drivewsid.isBlank()) return@withContext null
        iWorkShortGuidCache[drivewsid]?.let { return@withContext it }

        ensureGoSession().onFailure { return@withContext null }

        val summaryJson = runCatching { JSONObject(Icloudcore.getSessionStateSummary()) }.getOrNull()
        val drivewsUrl = summaryJson?.optString("drivewsURL", "").orEmpty().trimEnd('/')
        if (drivewsUrl.isBlank()) return@withContext null

        val cookie = runCatching { Icloudcore.getCurrentCookieString() }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: sessionManager.getCookieString().orEmpty()
        if (cookie.isBlank()) return@withContext null

        val isChina = sessionManager.isChinaMainland()
        val origin = if (isChina) "https://www.icloud.com.cn" else "https://www.icloud.com"
        val endpoint = "$drivewsUrl/retrieveItemDetails"

        val payload = JSONObject().put(
            "items",
            JSONArray().put(
                JSONObject()
                    .put("drivewsid", drivewsid)
                    .put("partialData", false)
                    .put("includeHierarchy", false)
            )
        ).toString()

        runCatching {
            val conn = (java.net.URL(endpoint).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 8_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Origin", origin)
                setRequestProperty("Referer", "$origin/")
                setRequestProperty("Cookie", cookie)
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                )
            }
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode != 200) {
                    Log.w(TAG, "resolveIWorkShortGuid HTTP ${conn.responseCode} for $drivewsid")
                    return@runCatching null
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
                val itemObj = when {
                    body.startsWith("{") -> JSONObject(body).optJSONArray("items")?.optJSONObject(0)
                    body.startsWith("[") -> JSONArray(body).optJSONObject(0)
                    else -> null
                }
                val guid = itemObj?.optString("shortGUID")?.takeIf { it.isNotBlank() }
                if (guid != null) {
                    iWorkShortGuidCache[drivewsid] = guid
                }
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "resolveIWorkShortGuid $drivewsid -> ${guid ?: "<none>"}")
                }
                guid
            } finally {
                conn.disconnect()
            }
        }.onFailure { e ->
            Log.w(TAG, "resolveIWorkShortGuid failed for $drivewsid: ${e.message}")
        }.getOrNull()
    }

    /**
     * Bridge for D7: mints signed thumbnail URL for file preview, caching in memory.
     *
     * Concurrency-capped via [thumbnailSemaphore] and deduplicated via [thumbnailInFlight] so
     * rapid grid scrolling never triggers a storm of redundant `retrieveDownloadURL` requests.
     * For videos, never falls back to raw `fullUrl` (Coil cannot decode remote `.mp4` streams).
     */
    suspend fun fetchThumbnailUrl(
        drivewsid: String,
        filesize: Long = 0L,
        isVideo: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        thumbnailUrlCache[drivewsid]?.let { return@withContext Result.success(it) }
        val missedAt = thumbnailMissCache[drivewsid]
        if (missedAt != null && System.currentTimeMillis() - missedAt < THUMBNAIL_MISS_TTL_MS) {
            return@withContext Result.failure(Exception("缩略图暂不可用"))
        }

        val existingDeferred = thumbnailInFlight[drivewsid]
        if (existingDeferred != null) {
            val url = existingDeferred.await()
            return@withContext if (!url.isNullOrBlank()) Result.success(url) else Result.failure(Exception("缺少缩略图地址"))
        }

        val deferred = kotlinx.coroutines.CompletableDeferred<String?>()
        val prev = thumbnailInFlight.putIfAbsent(drivewsid, deferred)
        if (prev != null) {
            val url = prev.await()
            return@withContext if (!url.isNullOrBlank()) Result.success(url) else Result.failure(Exception("缺少缩略图地址"))
        }

        try {
            val res = thumbnailSemaphore.withPermit {
                thumbnailUrlCache[drivewsid]?.let { return@withPermit Result.success(it) }
                ensureGoSession().onFailure { return@withPermit Result.failure(it) }
                runCatching {
                    val jsonStr = Icloudcore.retrieveDownloadURL(drivewsid)
                    val obj = JSONObject(jsonStr)
                    val success = obj.optBoolean("success", false)
                    val tokenObj = obj.optJSONObject("token")
                    val thumbUrl = tokenObj?.optString("thumbnailUrl").orEmpty()
                    val fullUrl = tokenObj?.optString("url").orEmpty()
                    if (BuildConfig.DEBUG) {
                        Log.d(
                            TAG,
                            "retrieveDownloadURL for $drivewsid -> success=$success, " +
                                "hasThumb=${thumbUrl.isNotBlank()}, hasUrl=${fullUrl.isNotBlank()}, " +
                                "isVideo=$isVideo, errorCode=${obj.optString("errorCode", "")}"
                        )
                    }
                    if (!success) {
                        throw Exception(obj.optString("errorMessage", "获取缩略图地址失败"))
                    }
                    val selectedUrl = when {
                        thumbUrl.isNotBlank() -> thumbUrl
                        isVideo -> "" // Never feed raw remote video streams to Coil image decoder
                        filesize in 0..20_000_000L -> fullUrl
                        else -> ""
                    }
                    if (selectedUrl.isBlank()) {
                        thumbnailMissCache[drivewsid] = System.currentTimeMillis()
                        throw Exception(
                            "缺少缩略图地址 (filesize=$filesize, isVideo=$isVideo, hasThumb=${thumbUrl.isNotBlank()}, hasUrl=${fullUrl.isNotBlank()})"
                        )
                    }
                    thumbnailUrlCache[drivewsid] = selectedUrl
                    selectedUrl
                }
            }
            deferred.complete(res.getOrNull())
            res
        } catch (e: CancellationException) {
            deferred.complete(null)
            throw e
        } catch (e: Throwable) {
            deferred.complete(null)
            Result.failure(e)
        } finally {
            thumbnailInFlight.remove(drivewsid, deferred)
        }
    }

    suspend fun getOrFetchThumbnailUrl(
        drivewsid: String,
        filesize: Long = 0L,
        isVideo: Boolean = false
    ): String? {
        return fetchThumbnailUrl(drivewsid, filesize, isVideo).getOrNull()
    }

    /**
     * Resolves an image-decodable thumbnail source (`File` or signed image `String` URL) for a
     * media Drive item strictly off the main thread.
     *
     * Fixes two real bugs:
     * 1. Avoids blocking UI composition with synchronous `previewDir.listFiles()` disk I/O.
     * 2. Never hands a locally-cached raw `.mp4`/`.mov` preview file to Coil (which has no video
     *    frame decoder and rendered a blank white card); instead extracts a JPEG frame via
     *    [android.media.MediaMetadataRetriever] into `cache/drive_thumbs/` or uses iCloud's
     *    server-side `thumbnailUrl`.
     */
    suspend fun resolveMediaThumbnail(item: DriveItemEntity): Any? = withContext(Dispatchers.IO) {
        val ext = item.extension?.lowercase()?.trim() ?: ""
        if (!app.acloudroid.qwq.feature.drive.ui.isMediaDriveItem(ext)) return@withContext null
        val isVideo = app.acloudroid.qwq.feature.drive.ui.isVideoDriveItem(ext)

        val thumbDir = File(appContext.cacheDir, "drive_thumbs").apply { if (!exists()) mkdirs() }
        val localThumbFile = File(thumbDir, "${DrivePreviewCache.sanitize(item.drivewsid)}.jpg")
        if (localThumbFile.exists() && localThumbFile.length() > 0L) {
            return@withContext localThumbFile
        }

        val cachedPreview = previewCache.findPreviewFile(item.drivewsid)
        if (cachedPreview != null && cachedPreview.length() > 0L) {
            if (!isVideo) {
                return@withContext cachedPreview
            }
            // Extract a real video frame into localThumbFile so Coil can decode it cleanly
            extractVideoFrameToJpeg(cachedPreview, localThumbFile)?.let { return@withContext it }
        }

        getOrFetchThumbnailUrl(item.drivewsid, item.size, isVideo = isVideo)
    }

    private fun extractVideoFrameToJpeg(videoFile: File, targetFile: File): File? {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    0L,
                    android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    256,
                    256
                )
            } else {
                retriever.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } ?: return null
            try {
                val temp = File(targetFile.parentFile, "${targetFile.name}.tmp")
                temp.outputStream().use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                }
                if (temp.length() > 0L) {
                    if (!temp.renameTo(targetFile)) {
                        temp.copyTo(targetFile, overwrite = true)
                        temp.delete()
                    }
                    targetFile
                } else {
                    temp.delete()
                    null
                }
            } finally {
                bitmap.recycle()
            }
        } catch (e: Exception) {
            Log.d(TAG, "extractVideoFrameToJpeg failed for ${videoFile.name}: ${e.message}")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Fetches and caches a media file's thumbnail image to `cacheDir/drive_thumbs/<hash>.jpg`.
     */
    suspend fun getOrFetchThumbnailFile(item: DriveItemEntity): File? = withContext(Dispatchers.IO) {
        val ext = item.extension?.lowercase()?.trim() ?: ""
        if (!app.acloudroid.qwq.feature.drive.ui.isMediaDriveItem(ext)) return@withContext null

        val thumbDir = File(appContext.cacheDir, "drive_thumbs").apply { if (!exists()) mkdirs() }
        val targetFile = app.acloudroid.qwq.util.SafeFileName.driveThumbFile(thumbDir, item.drivewsid)

        if (targetFile.exists() && targetFile.length() > 0) {
            return@withContext targetFile
        }

        val previewFile = previewCache.findPreviewFile(item.drivewsid)
        if (previewFile != null && previewFile.length() > 0) {
            if (!app.acloudroid.qwq.feature.drive.ui.isVideoDriveItem(ext)) {
                return@withContext previewFile
            }
            extractVideoFrameToJpeg(previewFile, targetFile)?.let { return@withContext it }
        }

        val url = fetchThumbnailUrl(
            item.drivewsid,
            item.size,
            isVideo = app.acloudroid.qwq.feature.drive.ui.isVideoDriveItem(ext)
        ).getOrNull() ?: return@withContext null

        thumbnailSemaphore.withPermit {
            if (targetFile.exists() && targetFile.length() > 0) {
                return@withPermit targetFile
            }

            val sessionCheck = ensureGoSession()
            if (sessionCheck.isFailure) return@withPermit null

            val tempFile = app.acloudroid.qwq.util.SafeFileName.resolveChildSafely(
                thumbDir,
                "${targetFile.name}.${java.util.UUID.randomUUID()}.tmp",
                fallback = "thumb.tmp"
            )
            val resultJson = Icloudcore.downloadToFileWithID(url, tempFile.absolutePath, 0L, item.docwsid)
            val downloadObj = JSONObject(resultJson)
            if (downloadObj.optBoolean("success", false) && tempFile.exists() && tempFile.length() > 0) {
                if (tempFile.renameTo(targetFile) || (targetFile.exists() && targetFile.length() > 0)) {
                    targetFile
                } else {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                    targetFile
                }
            } else {
                tempFile.delete()
                null
            }
        }
    }

    suspend fun downloadFile(
        drivewsid: String,
        onProgress: ((Int) -> Unit)? = null
    ): Result<DriveDownloadOutcome> {
        wipeBlocked()?.let { return Result.failure(it) }

        val item = try {
            dao.getById(drivewsid)
        } catch (e: Exception) {
            Log.e(TAG, "downloadFile: failed to read row $drivewsid", e)
            return Result.failure(e)
        } ?: return Result.failure(Exception("找不到该文件"))

        if (item.type != DriveItemEntity.TYPE_FILE) {
            return Result.failure(Exception("只有文件可以下载"))
        }

        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        return downloader.download(item, onProgress)
    }

    /**
     * Mints a fresh signed CDN URL for progressive video streaming (HTTP Range / ExoPlayer),
     * so large videos start playing immediately instead of downloading the entire file first.
     */
    suspend fun fetchVideoStreamUrl(drivewsid: String): Result<String> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it) }
        var sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        var jsonStr = Icloudcore.retrieveDownloadURL(drivewsid)
        if (isAuthError(jsonStr)) {
            sessionCheck = ensureGoSession(force = true)
            if (sessionCheck.isFailure) {
                return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话重建失败"))
            }
            jsonStr = Icloudcore.retrieveDownloadURL(drivewsid)
        }

        runCatching {
            val obj = JSONObject(jsonStr)
            if (!obj.optBoolean("success", false)) {
                throw Exception(obj.optString("errorMessage", "获取视频播放地址失败"))
            }
            val url = obj.optJSONObject("token")?.optString("url").orEmpty()
            if (url.isBlank()) {
                throw Exception("缺少视频播放地址")
            }
            url
        }
    }

    /**
     * Downloads [item] to the sandbox temporary preview cache (`cache/drive_preview/`).
     *
     * Returns the cached [File] on success.
     */
    suspend fun fetchFileToPreviewCache(
        item: DriveItemEntity,
        onProgress: ((Int) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        wipeBlocked()?.let { return@withContext Result.failure(it) }
        val cached = previewCache.findPreviewFile(
            drivewsid = item.drivewsid,
            expectedDisplayName = item.displayName,
            extension = item.extension.orEmpty()
        )
        if (cached != null && cached.length() > 0) {
            return@withContext Result.success(cached)
        }
        val sessionCheck = ensureGoSession()
        if (sessionCheck.isFailure) {
            return@withContext Result.failure(sessionCheck.exceptionOrNull() ?: Exception("会话建立失败"))
        }

        val targetFile = previewCache.getPreviewFile(
            drivewsid = item.drivewsid,
            extension = item.extension.orEmpty(),
            displayName = item.displayName
        )
        val result = downloader.downloadToCacheFile(item, targetFile, onProgress)
        if (result.isSuccess) {
            previewCache.cleanOldPreviews()
        }
        result
    }

    /**
     * Resolves a shareable FileProvider [Uri] for [item].
     *
     * Prefers already downloaded file in Downloads; falls back to fetching to [previewCache].
     */
    suspend fun getShareableUri(item: DriveItemEntity, context: Context): Result<Uri> = withContext(Dispatchers.IO) {
        val outcome = checkDownloadedFile(item)
        if (outcome?.uri != null) {
            return@withContext Result.success(outcome.uri)
        }

        val fileResult = fetchFileToPreviewCache(item)
        fileResult.mapCatching { file ->
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${app.acloudroid.qwq.BuildConfig.APPLICATION_ID}.fileprovider",
                file,
                item.displayName
            )
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(java.util.Locale.US, "%.1f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> String.format(java.util.Locale.US, "%.0f KB", bytes / (1L shl 10).toDouble())
        else -> "$bytes B"
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1L shl 20 -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / (1L shl 20).toDouble())
            bytesPerSec >= 1L shl 10 -> String.format(java.util.Locale.US, "%.0f KB/s", bytesPerSec / (1L shl 10).toDouble())
            bytesPerSec > 0 -> "$bytesPerSec B/s"
            else -> "0 B/s"
        }
    }

    companion object {
        private const val TAG = "DriveRepository"

        /** Hold recent upload rate briefly across MMCS chunk PUT boundaries. */
        private const val CHUNK_GAP_HOLD_MS = 5_000L

        /**
         * Sliding window for the transfer-speed readout.
         *
         * Long enough that per-chunk jitter does not make the number jump around, short enough
         * that a genuine stall shows up as `准备中...` within a couple of seconds instead of being
         * masked by the cumulative average it replaced.
         */
        private const val SPEED_WINDOW_MS = 2_000L

        /**
         * How long after an enqueue to re-check that a drain actually got scheduled.
         *
         * Deliberately later than `DriveViewModel`'s 800 ms check, and for a different failure:
         * `ExistingWorkPolicy.KEEP` treats an `ENQUEUED` work as handled, so when JobScheduler has
         * pushed that work out (measured: `TIME=+39m21s419ms`) every subsequent enqueue is silently
         * dropped. 800 ms is far too early to observe that; 15 s is comfortably past a healthy
         * dispatch while still short enough that the user has not given up.
         */
        private const val STUCK_RECHECK_DELAY_MS = 15_000L

        /** Apple's two "your session is no longer valid" statuses. */
        private val AUTH_STATUS_CODES = setOf(401, 421)

        /**
         * How many containers one incremental pass may visit.
         *
         * Not a correctness limit — the walk resumes on the next call. It exists so a large tree
         * cannot hold [DataMutationLock] for minutes and starve foreground folder refreshes.
         */
        internal const val DEFAULT_SYNC_CONTAINER_BUDGET = 500

        /** Containers probed per `POST /retrieveItemDetails` batch request. */
        private const val PROBE_BATCH_SIZE = 40

        /** Hard wall-clock cap for a single incremental sync pass so `isSyncing` never sticks. */
        private const val SYNC_PASS_TIMEOUT_MS = 45_000L

        private const val BUDGET_ABORT_REASON = "本轮已达容器预算，下次继续"

        /**
         * How long a completed sync walk stays authoritative for the automatic, on-open trigger.
         *
         * Deliberately short enough that tabbing away and back does not re-walk a large tree, and
         * long enough that it actually saves something: a full pass over a few hundred containers
         * takes minutes on mobile data. Five minutes mirrors
         * `PhotoRepository.REFRESH_DEDUP_WINDOW_MS`, the app's existing "probably still good" window.
         *
         * The manual sync button and pull-to-refresh bypass this entirely.
         */
        internal const val SYNC_THROTTLE_MS = 5 * 60 * 1000L

        /** Negative-cache TTL for files whose iCloud download token has no thumbnailUrl. */
        private const val THUMBNAIL_MISS_TTL_MS = 5 * 60 * 1000L
    }
}
