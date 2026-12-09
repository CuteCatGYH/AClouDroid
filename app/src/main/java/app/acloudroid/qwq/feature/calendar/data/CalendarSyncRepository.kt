package app.acloudroid.qwq.feature.calendar.data

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.util.Log
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.calendar.account.ICloudCalendarAccountManager
import app.acloudroid.qwq.feature.calendar.work.CalendarSyncScheduler
import app.acloudroid.qwq.feature.photos.data.CoreErrorKind
import app.acloudroid.qwq.feature.photos.data.classifyCoreResponse
import com.getup.icloudcore.Icloudcore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Orchestrates bidirectional synchronization between iCloud Calendar (`calendarws`) and Android's
 * system [CalendarContract] provider:
 * 1. Uplink: pushes locally created/edited (`DIRTY=1`) and deleted (`DELETED=1`) events to iCloud.
 * 2. Downlink: reconciles collections (`ctag`), events (`etag`), reminders, attendees (`/ca/eventdetail`),
 *    attachment summaries, and native RRULE recurring masters.
 */
class CalendarSyncRepository(
    private val appContext: Context,
    private val sessionManager: SessionManager,
    private val appSettings: AppSettings,
) {
    private val writer = CalendarProviderWriter(appContext.contentResolver)
    private val syncMutex = Mutex()
    private val isWiping = AtomicBoolean(false)
    private val isInternalProviderWrite = AtomicBoolean(false)
    private val lastSyncCompletedMs = AtomicLong(appSettings.calendarLastSyncMs.value)

    private val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var localChangeObserverRegistered = false
    private var debouncedPushJob: Job? = null

    private val localChangeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (isInternalProviderWrite.get() || isWiping.get()) return
            if (!appSettings.calendarSyncEnabled.value) return
            if (!sessionManager.isLoggedIn()) return
            if (!ICloudCalendarAccountManager.hasCalendarPermissions(appContext)) return

            debouncedPushJob?.cancel()
            debouncedPushJob = observerScope.launch {
                delay(LOCAL_CHANGE_DEBOUNCE_MS)
                val acct = ICloudCalendarAccountManager.getActiveAccount(appContext) ?: return@launch
                val hasDirty = runCatching {
                    writer.hasPendingLocalMutations(acct.name, acct.type)
                }.getOrDefault(false)
                if (hasDirty) {
                    Log.i(TAG, "Detected local calendar edit/delete; triggering bidirectional sync")
                    syncNow(forceFull = false)
                }
            }
        }
    }

    private val _uiState = MutableStateFlow(
        CalendarSyncUiState(
            isSyncing = false,
            lastSyncTimeMs = appSettings.calendarLastSyncMs.value,
            syncedCalendarsCount = appSettings.calendarSyncedCalendarsCount.value,
            syncedEventsCount = appSettings.calendarSyncedEventsCount.value,
            accountName = ICloudCalendarAccountManager.getActiveAccount(appContext)?.name.orEmpty(),
            lastError = null,
        )
    )
    val uiState: StateFlow<CalendarSyncUiState> = _uiState.asStateFlow()

    fun registerLocalChangeObserver() {
        if (localChangeObserverRegistered) return
        if (!ICloudCalendarAccountManager.hasCalendarPermissions(appContext)) return
        runCatching {
            appContext.contentResolver.registerContentObserver(
                CalendarContract.Events.CONTENT_URI,
                true,
                localChangeObserver,
            )
            appContext.contentResolver.registerContentObserver(
                CalendarContract.Reminders.CONTENT_URI,
                true,
                localChangeObserver,
            )
            localChangeObserverRegistered = true
            Log.i(TAG, "Registered CalendarContract Events+Reminders ContentObserver for instant uplink")
        }.onFailure {
            Log.w(TAG, "Failed to register Calendar ContentObserver: ${it.message}")
        }
    }

    fun hasPendingLocalMutations(): Boolean {
        val acct = ICloudCalendarAccountManager.getActiveAccount(appContext) ?: return false
        if (!ICloudCalendarAccountManager.hasCalendarPermissions(appContext)) return false
        return runCatching { writer.hasPendingLocalMutations(acct.name, acct.type) }.getOrDefault(false)
    }

    // -------------------------------------------------------------------------
    // Logout / Wipe Lifecycle (AGENTS §5.5)
    // -------------------------------------------------------------------------

    fun beginWipe() {
        isWiping.set(true)
        debouncedPushJob?.cancel()
        lastSyncCompletedMs.set(0L)
        CalendarSyncScheduler.cancel(appContext)
    }

    fun endWipe() {
        isWiping.set(false)
    }

    suspend fun wipeAllData(): Boolean = withContext(Dispatchers.IO) {
        try {
            syncMutex.withLock {
                CalendarSyncScheduler.cancel(appContext)
                val removed = ICloudCalendarAccountManager.removeAllAccounts(appContext)
                appSettings.clearCalendarSyncState()
                _uiState.value = CalendarSyncUiState()
                removed
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "wipeAllData failed", e)
            false
        }
    }

    suspend fun setEnabled(enabled: Boolean): CalendarSyncOutcome = withContext(Dispatchers.IO) {
        if (!enabled) {
            appSettings.setCalendarSyncEnabled(false)
            CalendarSyncScheduler.cancel(appContext)
            debouncedPushJob?.cancel()
            syncMutex.withLock {
                val contactsEnabled = appSettings.contactsSyncEnabled.value
                if (contactsEnabled) {
                    val acct = ICloudCalendarAccountManager.getActiveAccount(appContext)
                    if (acct != null && ICloudCalendarAccountManager.hasCalendarPermissions(appContext)) {
                        isInternalProviderWrite.set(true)
                        try {
                            writer.deleteAllCalendarsForAccount(acct.name, acct.type)
                        } finally {
                            isInternalProviderWrite.set(false)
                        }
                    }
                    ICloudCalendarAccountManager.disableCalendarSync(appContext, contactsStillEnabled = true)
                } else {
                    ICloudCalendarAccountManager.disableCalendarSync(appContext, contactsStillEnabled = false)
                }
                appSettings.clearCalendarSyncState()
                _uiState.value = CalendarSyncUiState()
            }
            return@withContext CalendarSyncOutcome.Success(0, 0, 0, 0, 0)
        }

        if (!ICloudCalendarAccountManager.hasCalendarPermissions(appContext)) {
            appSettings.setCalendarSyncEnabled(false)
            return@withContext CalendarSyncOutcome.PermissionMissing
        }

        appSettings.setCalendarSyncEnabled(true)
        registerLocalChangeObserver()
        CalendarSyncScheduler.apply(appContext, appSettings)
        syncNow(forceFull = true)
    }

    fun refreshAccountStatusFromSystem() {
        val acct = ICloudCalendarAccountManager.getActiveAccount(appContext)
        val hasPerm = ICloudCalendarAccountManager.hasCalendarPermissions(appContext)
        val enabled = appSettings.calendarSyncEnabled.value
        val permMissingMsg = appContext.getString(R.string.settings_calendar_permission_missing)

        if (hasPerm && enabled) {
            registerLocalChangeObserver()
            CalendarSyncScheduler.apply(appContext, appSettings)
        }
        val counts = if (acct != null && hasPerm) {
            runCatching {
                writer.countSyncedCalendarsAndEvents(acct.name, acct.type)
            }.getOrNull()
        } else {
            null
        }
        val currentErr = _uiState.value.lastError
        val nextErr = when {
            enabled && !hasPerm -> permMissingMsg
            hasPerm && currentErr == permMissingMsg -> null
            else -> currentErr
        }
        _uiState.value = _uiState.value.copy(
            accountName = acct?.name.orEmpty(),
            syncedCalendarsCount = counts?.first ?: appSettings.calendarSyncedCalendarsCount.value,
            syncedEventsCount = counts?.second ?: appSettings.calendarSyncedEventsCount.value,
            lastSyncTimeMs = appSettings.calendarLastSyncMs.value,
            lastError = nextErr,
        )
    }

    // -------------------------------------------------------------------------
    // Session Guarantee (AGENTS §5.1)
    // -------------------------------------------------------------------------

    private suspend fun ensureGoSession(force: Boolean = false): Result<Unit> =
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
                            summaryJson.optBoolean("hasCalendarEndpoint", false)
                        if (hasActiveSession) {
                            return@withLock Result.success(Unit)
                        }
                    }

                    Log.i(TAG, "Initializing Go session for Calendar (force=$force)...")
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
                        val coreErr = classifyCoreResponse(jsonResult)
                        val errMsg = if (coreErr.kind == CoreErrorKind.AUTH_EXPIRED) {
                            val deadToken = sessionManager.extractAuthTokenValue(cookieStr)
                            sessionManager.invalidateToken(deadToken)
                            appContext.getString(R.string.auth_err_expired)
                        } else {
                            coreErr.message.ifBlank { appContext.getString(R.string.auth_err_session_init_failed) }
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
    // Bidirectional Synchronization Pipeline (Uplink first -> Downlink second)
    // -------------------------------------------------------------------------

    suspend fun syncIfStale(minIntervalMs: Long = 20_000L): CalendarSyncOutcome {
        if (!appSettings.calendarSyncEnabled.value) {
            return CalendarSyncOutcome.Success(0, 0, 0, 0, 0, skippedUnchanged = true)
        }
        val acct = ICloudCalendarAccountManager.getActiveAccount(appContext)
        val hasDirty = acct != null &&
            ICloudCalendarAccountManager.hasCalendarPermissions(appContext) &&
            runCatching { writer.hasPendingLocalMutations(acct.name, acct.type) }.getOrDefault(false)
        val now = System.currentTimeMillis()
        if (!hasDirty && now - lastSyncCompletedMs.get() < minIntervalMs) {
            return CalendarSyncOutcome.Success(
                collectionsCount = appSettings.calendarSyncedCalendarsCount.value,
                totalEvents = appSettings.calendarSyncedEventsCount.value,
                eventsInserted = 0,
                eventsUpdated = 0,
                eventsDeleted = 0,
                skippedUnchanged = true,
            )
        }
        return syncNow(forceFull = false)
    }

    suspend fun syncNow(forceFull: Boolean = false): CalendarSyncOutcome = withContext(Dispatchers.IO) {
        if (isWiping.get()) {
            return@withContext CalendarSyncOutcome.Error("Logout wipe in progress")
        }
        if (!ICloudCalendarAccountManager.hasCalendarPermissions(appContext)) {
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                lastError = appContext.getString(R.string.settings_calendar_permission_missing),
            )
            return@withContext CalendarSyncOutcome.PermissionMissing
        }

        syncMutex.withLock {
            if (isWiping.get()) {
                return@withLock CalendarSyncOutcome.Error("Logout wipe in progress")
            }

            _uiState.value = _uiState.value.copy(isSyncing = true, lastError = null)
            isInternalProviderWrite.set(true)
            try {
                val sessionRes = ensureGoSession(force = false)
                if (sessionRes.isFailure) {
                    val msg = sessionRes.exceptionOrNull()?.message ?: "Session error"
                    _uiState.value = _uiState.value.copy(isSyncing = false, lastError = msg)
                    return@withLock CalendarSyncOutcome.AuthError(msg)
                }

                val tzId = TimeZone.getDefault().id
                val defaultZone = TimeZone.getDefault().toZoneId()
                val lang = resolveCalendarLang()

                // -----------------------------------------------------------------
                // PHASE 1: UPLINK (Push local creates/edits/deletes BEFORE downlink)
                // -----------------------------------------------------------------
                var pushedCount = 0
                val existingAccount = ICloudCalendarAccountManager.getActiveAccount(appContext)
                if (existingAccount != null) {
                    val pending = writer.queryPendingLocalMutations(existingAccount.name, existingAccount.type)
                    if (pending.isNotEmpty()) {
                        Log.i(TAG, "Uplink: found ${pending.size} pending local calendar mutation(s)")
                    }
                    for (dirty in pending) {
                        if (dirty.collectionReadOnly) {
                            Log.w(TAG, "Skipping local edit on read-only calendar guid=${dirty.collectionGuid}")
                            continue
                        }
                        if (dirty.deleted) {
                            if (dirty.guid.isBlank()) {
                                writer.purgeDeletedEventRow(existingAccount.name, existingAccount.type, dirty.localEventId)
                                continue
                            }
                            val delResp = callWithAuthRetry {
                                Icloudcore.deleteCalendarEvent(dirty.collectionGuid, dirty.guid, dirty.etag, tzId, lang)
                            }
                            val delErr = classifyCoreResponse(delResp)
                            if (delErr.kind == CoreErrorKind.NONE) {
                                writer.purgeDeletedEventRow(existingAccount.name, existingAccount.type, dirty.localEventId)
                                pushedCount++
                                Log.i(TAG, "Uplink DELETE OK guid=${dirty.guid}")
                            } else {
                                Log.w(TAG, "Uplink DELETE failed guid=${dirty.guid}: ${delErr.kind} ${delErr.message}")
                            }
                        } else {
                            val reqJson = CalendarEventMapper.buildUpsertRequestJson(dirty, defaultZone, lang)
                            val upResp = callWithAuthRetry {
                                Icloudcore.upsertCalendarEvent(reqJson)
                            }
                            val upErr = classifyCoreResponse(upResp)
                            if (upErr.kind == CoreErrorKind.NONE) {
                                val upJson = JSONObject(upResp)
                                val newGuid = upJson.optString("guid", dirty.guid)
                                val newEtag = upJson.optString("etag", dirty.etag)
                                val syncKey = if (dirty.syncId.contains('#')) dirty.syncId else newGuid
                                writer.markEventSynced(
                                    accountName = existingAccount.name,
                                    accountType = existingAccount.type,
                                    localEventId = dirty.localEventId,
                                    syncKey = syncKey,
                                    guid = newGuid,
                                    etag = newEtag,
                                )
                                pushedCount++
                                Log.i(TAG, "Uplink UPSERT OK localId=${dirty.localEventId} guid=$newGuid etag=$newEtag")
                            } else {
                                val rawErrCode = runCatching { JSONObject(upResp).optString("errorCode", "") }.getOrDefault("")
                                Log.w(TAG, "Uplink UPSERT failed localId=${dirty.localEventId}: ${upErr.kind}/$rawErrCode ${upErr.message}")
                                if (rawErrCode == "CONFLICT" && dirty.syncId.isNotBlank()) {
                                    // Server version moved ahead; clear DIRTY so downlink reconciles to server truth.
                                    writer.markEventSynced(
                                        accountName = existingAccount.name,
                                        accountType = existingAccount.type,
                                        localEventId = dirty.localEventId,
                                        syncKey = dirty.syncId,
                                        guid = dirty.guid,
                                        etag = "",
                                    )
                                }
                            }
                        }
                    }
                }

                // -----------------------------------------------------------------
                // PHASE 2: DOWNLINK (Collections -> Events + Invitees -> CalendarProvider)
                // -----------------------------------------------------------------
                val collectionsJson = callWithAuthRetry {
                    Icloudcore.fetchCalendarCollections(tzId, lang)
                }
                val colErr = classifyCoreResponse(collectionsJson)
                if (colErr.kind != CoreErrorKind.NONE) {
                    return@withLock handleFailure(colErr.kind, colErr.message)
                }

                val collections = CalendarEventMapper.parseCollectionsJson(collectionsJson)
                val accountName = ICloudCalendarAccountManager.resolveAccountName(sessionManager)
                val account = ICloudCalendarAccountManager.ensureAccount(
                    context = appContext,
                    accountName = accountName,
                    syncIntervalMinutes = appSettings.calendarSyncIntervalMinutes.value,
                    contactsEnabled = appSettings.contactsSyncEnabled.value,
                )
                if (account == null) {
                    val msg = "Failed to register Android system calendar account"
                    _uiState.value = _uiState.value.copy(isSyncing = false, lastError = msg)
                    return@withLock CalendarSyncOutcome.Error(msg)
                }

                val colSyncRes = writer.syncCollections(account.name, account.type, collections)

                val pastMonths = appSettings.calendarSyncPastMonths.value
                val futureMonths = appSettings.calendarSyncFutureMonths.value
                val (startDate, endDate) = CalendarEventMapper.computeSyncWindow(
                    today = LocalDate.now(),
                    pastMonths = pastMonths,
                    futureMonths = futureMonths,
                )
                val windowKey = "$SYNC_SCHEMA_TAG:$startDate:$endDate"
                val prevWindowKey = appSettings.calendarLastWindowKey.value

                if (pushedCount == 0 && !forceFull && !colSyncRes.anyCollectionChanged && prevWindowKey == windowKey) {
                    val nowMs = System.currentTimeMillis()
                    val (calCnt, evCnt) = writer.countSyncedCalendarsAndEvents(account.name, account.type)
                    recordSuccess(nowMs, calCnt, evCnt, windowKey, account.name)
                    Log.i(TAG, "Calendar sync skipped (ctags unchanged): calendars=$calCnt events=$evCnt")
                    return@withLock CalendarSyncOutcome.Success(
                        collectionsCount = calCnt,
                        totalEvents = evCnt,
                        eventsInserted = 0,
                        eventsUpdated = 0,
                        eventsDeleted = 0,
                        eventsPushed = 0,
                        skippedUnchanged = true,
                    )
                }

                val existingEtags = writer.queryExistingEventEtags(account.name, account.type)

                val eventsJson = callWithAuthRetry {
                    Icloudcore.fetchCalendarEvents(startDate, endDate, tzId, lang)
                }
                val evErr = classifyCoreResponse(eventsJson)
                if (evErr.kind != CoreErrorKind.NONE) {
                    return@withLock handleFailure(evErr.kind, evErr.message)
                }

                val rawRemoteEvents = CalendarEventMapper.parseEventsJson(eventsJson)

                // Enrich events that have an organizer (shared/invited events) with /ca/eventdetail
                // so Android CalendarContract.Attendees displays full attendee names & statuses.
                val enrichedEvents = rawRemoteEvents.map { ev ->
                    val needsDetail = ev.organizer.isNotBlank() &&
                        ev.invitees.isEmpty() &&
                        (forceFull || prevWindowKey != windowKey || existingEtags[ev.syncKey] != ev.etag)
                    if (!needsDetail) {
                        ev
                    } else {
                        enrichEventDetail(ev, tzId, lang)
                    }
                }

                val mappedEvents = enrichedEvents.map { CalendarEventMapper.mapEvent(it, defaultZone) }

                val stats = writer.syncEvents(
                    accountName = account.name,
                    accountType = account.type,
                    guidToLocalCalendarId = colSyncRes.guidToLocalCalendarId,
                    remoteEvents = mappedEvents,
                    forceUpdateAll = forceFull || prevWindowKey != windowKey,
                )

                val nowMs = System.currentTimeMillis()
                recordSuccess(
                    nowMs = nowMs,
                    calendarsCount = colSyncRes.guidToLocalCalendarId.size,
                    eventsCount = stats.totalRemoteEvents,
                    windowKey = windowKey,
                    accountName = account.name,
                )
                Log.i(
                    TAG,
                    "Calendar sync complete window=[$startDate..$endDate] cals=${colSyncRes.guidToLocalCalendarId.size} " +
                        "events=${stats.totalRemoteEvents} pushed=$pushedCount ins=${stats.inserted} upd=${stats.updated} del=${stats.deleted}"
                )
                CalendarSyncOutcome.Success(
                    collectionsCount = colSyncRes.guidToLocalCalendarId.size,
                    totalEvents = stats.totalRemoteEvents,
                    eventsInserted = stats.inserted,
                    eventsUpdated = stats.updated,
                    eventsDeleted = stats.deleted,
                    eventsPushed = pushedCount,
                    skippedUnchanged = false,
                )
            } catch (e: CancellationException) {
                _uiState.value = _uiState.value.copy(isSyncing = false)
                throw e
            } catch (e: SecurityException) {
                Log.w(TAG, "Calendar permission revoked during sync", e)
                _uiState.value = _uiState.value.copy(
                    isSyncing = false,
                    lastError = appContext.getString(R.string.settings_calendar_permission_missing),
                )
                CalendarSyncOutcome.PermissionMissing
            } catch (e: Exception) {
                Log.e(TAG, "Calendar sync failed", e)
                val msg = e.message ?: "Calendar sync error"
                _uiState.value = _uiState.value.copy(isSyncing = false, lastError = msg)
                CalendarSyncOutcome.Error(msg)
            } finally {
                isInternalProviderWrite.set(false)
            }
        }
    }

    private suspend fun enrichEventDetail(
        ev: RemoteCalendarEvent,
        tzId: String,
        lang: String,
    ): RemoteCalendarEvent {
        val detailJson = callWithAuthRetry {
            Icloudcore.fetchCalendarEventDetail(ev.pGuid, ev.guid, tzId, lang)
        }
        val err = classifyCoreResponse(detailJson)
        if (err.kind != CoreErrorKind.NONE) return ev
        val parsed = runCatching { CalendarEventMapper.parseEventsJson(detailJson) }.getOrDefault(emptyList())
        val detail = parsed.firstOrNull() ?: return ev
        return ev.copy(
            invitees = if (detail.invitees.isNotEmpty()) detail.invitees else ev.invitees,
            attachments = if (detail.attachments.isNotEmpty()) detail.attachments else ev.attachments,
            alarms = if (detail.alarms.isNotEmpty()) detail.alarms else ev.alarms,
            rrule = detail.rrule.ifBlank { ev.rrule },
        )
    }

    private suspend fun callWithAuthRetry(block: () -> String): String {
        val first = block()
        val firstErr = classifyCoreResponse(first)
        if (firstErr.kind != CoreErrorKind.AUTH_EXPIRED) {
            return first
        }
        Log.w(TAG, "Calendar call got AUTH_EXPIRED, rebuilding Go session once...")
        val rebuild = ensureGoSession(force = true)
        if (rebuild.isFailure) return first
        return block()
    }

    private fun handleFailure(kind: CoreErrorKind, message: String): CalendarSyncOutcome {
        val clean = message.ifBlank { kind.name }
        _uiState.value = _uiState.value.copy(isSyncing = false, lastError = clean)
        return if (kind == CoreErrorKind.AUTH_EXPIRED) {
            CalendarSyncOutcome.AuthError(clean)
        } else {
            CalendarSyncOutcome.Error(clean)
        }
    }

    private fun recordSuccess(
        nowMs: Long,
        calendarsCount: Int,
        eventsCount: Int,
        windowKey: String,
        accountName: String,
    ) {
        lastSyncCompletedMs.set(nowMs)
        appSettings.updateCalendarSyncSnapshot(
            lastSyncMs = nowMs,
            calendarsCount = calendarsCount,
            eventsCount = eventsCount,
            windowKey = windowKey,
        )
        _uiState.value = CalendarSyncUiState(
            isSyncing = false,
            lastSyncTimeMs = nowMs,
            syncedCalendarsCount = calendarsCount,
            syncedEventsCount = eventsCount,
            accountName = accountName,
            lastError = null,
        )
    }

    private fun resolveCalendarLang(): String {
        val loc = Locale.getDefault()
        return if (loc.language.equals("zh", ignoreCase = true)) "zh-cn" else "en-us"
    }

    companion object {
        private const val TAG = "CalendarSyncRepo"
        /** Bump whenever synced fields/schema expand (c2_1: cleanly delimited URL block). */
        private const val SYNC_SCHEMA_TAG = "c2_1"
        private const val LOCAL_CHANGE_DEBOUNCE_MS = 1000L
    }
}
