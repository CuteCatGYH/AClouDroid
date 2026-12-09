package app.acloudroid.qwq.feature.contacts.data

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.util.Base64
import android.util.Log
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager
import app.acloudroid.qwq.feature.contacts.work.ContactsSyncScheduler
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Orchestrates bidirectional synchronization between iCloud Contacts (`contactsws`) and Android's
 * system [ContactsContract] provider on the unified AClouDroid iCloud system account.
 *
 * Sync order is strictly:
 * 1. Uplink local deletions (`DELETED=1`) and creations/edits (`DIRTY=1`) for Contacts & Groups
 *    (merging against cached `rawCardJson` to preserve Apple-specific fields like `photo` & `profiles`).
 * 2. Downlink via fast `POST /co/changeset` (2-byte `200 {}` idle check; `420` or non-empty falls back
 *    to `GET /co/startup` diffed by `(contactId, etag, photoSignature)`).
 */
class ContactsSyncRepository(
    private val appContext: Context,
    private val sessionManager: SessionManager,
    private val appSettings: AppSettings,
) {
    private val writer = ContactsProviderWriter(appContext.contentResolver)
    private val syncMutex = Mutex()
    private val isWiping = AtomicBoolean(false)
    private val isInternalProviderWrite = AtomicBoolean(false)
    private val lastInternalWriteEndMs = AtomicLong(0L)
    private val lastSyncCompletedMs = AtomicLong(appSettings.contactsLastSyncMs.value)
    private val recentlyUplinkedContacts = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val rawCardCacheFile: File
        get() = File(appContext.filesDir, RAW_CARD_CACHE_FILE)

    private val photoHashCacheFile: File
        get() = File(appContext.filesDir, PHOTO_HASH_CACHE_FILE)

    private val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var localChangeObserverRegistered = false
    private var debouncedPushJob: Job? = null

    private val localChangeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (isInternalProviderWrite.get() || isWiping.get()) return
            if (System.currentTimeMillis() - lastInternalWriteEndMs.get() < SELF_WRITE_COOLDOWN_MS) return
            if (!appSettings.contactsSyncEnabled.value) return
            if (!sessionManager.isLoggedIn()) return
            if (!ICloudContactsAccountManager.hasContactsPermissions(appContext)) return

            debouncedPushJob?.cancel()
            debouncedPushJob = observerScope.launch {
                delay(LOCAL_CHANGE_DEBOUNCE_MS)
                val acct = ICloudContactsAccountManager.getActiveAccount(appContext) ?: return@launch
                val hasDirty = runCatching {
                    writer.hasPendingLocalMutations(acct.name, acct.type)
                }.getOrDefault(false)
                if (hasDirty) {
                    Log.i(TAG, "Detected local contacts edit/delete; triggering bidirectional sync")
                    syncNow(forceFull = false)
                }
            }
        }
    }

    private val _uiState = MutableStateFlow(
        ContactsSyncUiState(
            isSyncing = false,
            lastSyncTimeMs = appSettings.contactsLastSyncMs.value,
            syncedContactsCount = appSettings.contactsSyncedCount.value,
            syncedGroupsCount = appSettings.contactsSyncedGroupsCount.value,
            accountName = ICloudContactsAccountManager.getActiveAccount(appContext)?.name.orEmpty(),
            lastError = null,
        )
    )
    val uiState: StateFlow<ContactsSyncUiState> = _uiState.asStateFlow()

    fun registerLocalChangeObserver() {
        if (localChangeObserverRegistered) return
        if (!ICloudContactsAccountManager.hasContactsPermissions(appContext)) return
        runCatching {
            appContext.contentResolver.registerContentObserver(
                ContactsContract.RawContacts.CONTENT_URI,
                true,
                localChangeObserver,
            )
            appContext.contentResolver.registerContentObserver(
                ContactsContract.Groups.CONTENT_URI,
                true,
                localChangeObserver,
            )
            localChangeObserverRegistered = true
            Log.i(TAG, "Registered ContactsContract RawContacts+Groups ContentObserver for instant uplink")
        }.onFailure {
            Log.w(TAG, "Failed to register Contacts ContentObserver: ${it.message}")
        }
    }

    fun hasPendingLocalMutations(): Boolean {
        val acct = ICloudContactsAccountManager.getActiveAccount(appContext) ?: return false
        if (!ICloudContactsAccountManager.hasContactsPermissions(appContext)) return false
        return runCatching { writer.hasPendingLocalMutations(acct.name, acct.type) }.getOrDefault(false)
    }

    // -------------------------------------------------------------------------
    // Logout / Wipe Lifecycle (AGENTS §5.5)
    // -------------------------------------------------------------------------

    fun beginWipe() {
        isWiping.set(true)
        debouncedPushJob?.cancel()
        lastSyncCompletedMs.set(0L)
        ContactsSyncScheduler.cancel(appContext)
    }

    fun endWipe() {
        isWiping.set(false)
    }

    suspend fun wipeAllData(): Boolean = withContext(Dispatchers.IO) {
        try {
            syncMutex.withLock {
                ContactsSyncScheduler.cancel(appContext)
                clearRawCardCache()
                val removed = ICloudContactsAccountManager.removeAllAccounts(appContext)
                appSettings.clearContactsSyncState()
                _uiState.value = ContactsSyncUiState()
                removed
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "wipeAllData failed", e)
            false
        }
    }

    suspend fun setEnabled(enabled: Boolean): ContactsSyncOutcome = withContext(Dispatchers.IO) {
        if (!enabled) {
            appSettings.setContactsSyncEnabled(false)
            ContactsSyncScheduler.cancel(appContext)
            debouncedPushJob?.cancel()
            syncMutex.withLock {
                val calendarEnabled = appSettings.calendarSyncEnabled.value
                val acct = ICloudContactsAccountManager.getActiveAccount(appContext)
                if (calendarEnabled) {
                    if (acct != null && ICloudContactsAccountManager.hasContactsPermissions(appContext)) {
                        runInternalProviderWrite {
                            writer.deleteAllContactsAndGroupsForAccount(acct.name, acct.type)
                        }
                    }
                    ICloudContactsAccountManager.disableContactsSync(appContext, calendarStillEnabled = true)
                } else {
                    ICloudContactsAccountManager.disableContactsSync(appContext, calendarStillEnabled = false)
                }
                clearRawCardCache()
                appSettings.clearContactsSyncState()
                _uiState.value = ContactsSyncUiState()
            }
            return@withContext ContactsSyncOutcome.Success(0, 0, 0, 0, 0, 0)
        }

        if (!ICloudContactsAccountManager.hasContactsPermissions(appContext)) {
            appSettings.setContactsSyncEnabled(false)
            return@withContext ContactsSyncOutcome.PermissionMissing
        }

        appSettings.setContactsSyncEnabled(true)
        registerLocalChangeObserver()
        ContactsSyncScheduler.apply(appContext, appSettings)
        syncNow(forceFull = true)
    }

    fun refreshAccountStatusFromSystem() {
        val acct = ICloudContactsAccountManager.getActiveAccount(appContext)
        val hasPerm = ICloudContactsAccountManager.hasContactsPermissions(appContext)
        val enabled = appSettings.contactsSyncEnabled.value
        val permMissingMsg = appContext.getString(R.string.settings_contacts_permission_missing)

        if (hasPerm && enabled) {
            registerLocalChangeObserver()
            ContactsSyncScheduler.apply(appContext, appSettings)
        }
        val counts = if (acct != null && hasPerm && enabled) {
            runCatching {
                writer.countSyncedContactsAndGroups(acct.name, acct.type)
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
            syncedContactsCount = counts?.first ?: appSettings.contactsSyncedCount.value,
            syncedGroupsCount = counts?.second ?: appSettings.contactsSyncedGroupsCount.value,
            lastSyncTimeMs = appSettings.contactsLastSyncMs.value,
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
                            summaryJson.optBoolean("hasContactsEndpoint", false)
                        if (hasActiveSession) {
                            return@withLock Result.success(Unit)
                        }
                    }

                    Log.i(TAG, "Initializing Go session for Contacts (force=$force)...")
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
                        val errMsg = json.optString("errorMessage", "Contacts session init failed")
                        return@withLock Result.failure(Exception(errMsg))
                    }
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

    // -------------------------------------------------------------------------
    // Sync Entry Points
    // -------------------------------------------------------------------------

    suspend fun syncIfStale(minIntervalMs: Long): ContactsSyncOutcome {
        if (!appSettings.contactsSyncEnabled.value) return ContactsSyncOutcome.Disabled
        if (hasPendingLocalMutations()) {
            return syncNow(forceFull = false)
        }
        val elapsed = System.currentTimeMillis() - lastSyncCompletedMs.get()
        if (elapsed < minIntervalMs && lastSyncCompletedMs.get() > 0L) {
            return ContactsSyncOutcome.Success(
                contactsCount = appSettings.contactsSyncedCount.value,
                groupsCount = appSettings.contactsSyncedGroupsCount.value,
                insertedCount = 0,
                updatedCount = 0,
                deletedCount = 0,
                uplinkedCount = 0,
            )
        }
        return syncNow(forceFull = false)
    }

    suspend fun syncDirtyOnly(): ContactsSyncOutcome {
        if (!appSettings.contactsSyncEnabled.value) return ContactsSyncOutcome.Disabled
        if (!hasPendingLocalMutations()) {
            return ContactsSyncOutcome.Success(
                contactsCount = appSettings.contactsSyncedCount.value,
                groupsCount = appSettings.contactsSyncedGroupsCount.value,
                insertedCount = 0,
                updatedCount = 0,
                deletedCount = 0,
                uplinkedCount = 0,
            )
        }
        return syncNow(forceFull = false)
    }

    suspend fun syncNow(forceFull: Boolean = false): ContactsSyncOutcome = withContext(Dispatchers.IO) {
        if (isWiping.get()) return@withContext ContactsSyncOutcome.Disabled
        if (!appSettings.contactsSyncEnabled.value) return@withContext ContactsSyncOutcome.Disabled
        if (!sessionManager.isLoggedIn()) {
            return@withContext ContactsSyncOutcome.AuthExpired(appContext.getString(R.string.auth_err_missing_cookie))
        }
        if (!ICloudContactsAccountManager.hasContactsPermissions(appContext)) {
            val msg = appContext.getString(R.string.settings_contacts_permission_missing)
            _uiState.value = _uiState.value.copy(isSyncing = false, lastError = msg)
            return@withContext ContactsSyncOutcome.PermissionMissing
        }

        syncMutex.withLock {
            if (isWiping.get() || !appSettings.contactsSyncEnabled.value) {
                return@withLock ContactsSyncOutcome.Disabled
            }
            _uiState.value = _uiState.value.copy(isSyncing = true, lastError = null)

            try {
                val sessionReady = ensureGoSession(force = false)
                if (sessionReady.isFailure) {
                    val msg = sessionReady.exceptionOrNull()?.message ?: "Session unavailable"
                    _uiState.value = _uiState.value.copy(isSyncing = false, lastError = msg)
                    return@withLock ContactsSyncOutcome.AuthExpired(msg)
                }

                val accountName = ICloudContactsAccountManager.resolveAccountName(sessionManager)
                val account = ICloudContactsAccountManager.ensureAccount(
                    context = appContext,
                    accountName = accountName,
                    syncIntervalMinutes = appSettings.contactsSyncIntervalMinutes.value,
                    calendarEnabled = appSettings.calendarSyncEnabled.value,
                ) ?: run {
                    val msg = "Failed to create Android system iCloud account"
                    _uiState.value = _uiState.value.copy(isSyncing = false, lastError = msg)
                    return@withLock ContactsSyncOutcome.NetworkError(msg)
                }

                val localeTag = currentICloudLocale()
                val order = "last,first"
                val rawCards = loadRawCardCache()
                var syncToken = appSettings.contactsSyncToken.value
                var prefToken = appSettings.contactsPrefToken.value

                // -------------------------------------------------------------
                // PHASE 1: UPLINK (Deletes -> Dirty Contacts -> Dirty Groups)
                // -------------------------------------------------------------
                var uplinkedCount = 0

                // 1a. Local Deleted Contacts
                val deletedContacts = writer.queryDeletedRawContacts(account.name, account.type)
                if (deletedContacts.isNotEmpty()) {
                    val toDeleteRemote = deletedContacts.filter { it.contactId.isNotBlank() && it.etag.isNotBlank() }
                    val localOnlyTombstones = deletedContacts.filter { it.contactId.isBlank() || it.etag.isBlank() }

                    if (toDeleteRemote.isNotEmpty()) {
                        val itemsArr = JSONArray().apply {
                            toDeleteRemote.forEach {
                                put(JSONObject().put("contactId", it.contactId).put("etag", it.etag))
                            }
                        }
                        val delResp = callWithAuthRetry {
                            Icloudcore.deleteContacts(itemsArr.toString(), syncToken, prefToken, localeTag, order)
                        }
                        val delErr = checkCoreOutcome(delResp)
                        if (delErr != null) {
                            _uiState.value = _uiState.value.copy(isSyncing = false, lastError = delErr.second)
                            return@withLock delErr.first
                        }
                        val dj = JSONObject(delResp)
                        syncToken = dj.optString("syncToken", syncToken).ifBlank { syncToken }
                        prefToken = dj.optString("prefToken", prefToken).ifBlank { prefToken }
                        runInternalProviderWrite {
                            toDeleteRemote.forEach {
                                writer.purgeDeletedRawContact(it.rawContactId, account.name, account.type)
                                rawCards.remove(it.contactId)
                            }
                        }
                        uplinkedCount += toDeleteRemote.size
                        Log.i(TAG, "Uplinked ${toDeleteRemote.size} contact deletion(s)")
                    }

                    if (localOnlyTombstones.isNotEmpty()) {
                        runInternalProviderWrite {
                            localOnlyTombstones.forEach {
                                writer.purgeDeletedRawContact(it.rawContactId, account.name, account.type)
                            }
                        }
                    }
                }

                // 1b. Local Created / Edited Contacts
                val photoHashes = loadPhotoHashCache()
                var photoHashesDirty = false
                val affectedLocalGroupIds = LinkedHashSet<Long>()
                val dirtyContacts = writer.queryDirtyRawContacts(account.name, account.type)
                for (dirty in dirtyContacts) {
                    val existingCid = dirty.contact.contactId
                    val baseRaw = if (existingCid.isNotBlank()) {
                        rawCards[existingCid].orEmpty()
                    } else {
                        ""
                    }

                    // Determine photo upload / removal intent by comparing local DisplayPhoto hash
                    // against the last synced local photo hash and cloud photo presence.
                    val localPhotoBytes = writer.readLocalPhotoBytes(dirty.rawContactId)
                    val localPhotoHash = localPhotoBytes?.let { sha256Hex(it) }.orEmpty()
                    val savedPhotoHash = if (existingCid.isNotBlank()) photoHashes[existingCid].orEmpty() else ""
                    val cloudHasPhoto = dirty.existingPhotoSignature.isNotBlank() || rawCardHasPhoto(baseRaw)

                    var contactToSend = dirty.contact
                    var attemptedPhotoUpload = false
                    var attemptedPhotoRemove = false
                    if (localPhotoBytes != null && (!cloudHasPhoto || (savedPhotoHash.isNotBlank() && localPhotoHash != savedPhotoHash))) {
                        val encoded = writer.encodePhotoForICloud(localPhotoBytes)
                        if (encoded != null) {
                            contactToSend = contactToSend.copy(
                                photo = encoded,
                                photoDataUrl = encoded.url,
                                photoRemove = false,
                            )
                            attemptedPhotoUpload = true
                            Log.i(TAG, "Attaching contact photo upload for rawId=${dirty.rawContactId} (${encoded.url.length} chars, ${encoded.cropWidth}x${encoded.cropHeight})")
                        }
                    } else if (localPhotoBytes == null && cloudHasPhoto && savedPhotoHash.isNotBlank()) {
                        contactToSend = contactToSend.copy(photoRemove = true)
                        attemptedPhotoRemove = true
                        Log.i(TAG, "Attaching contact photo removal for rawId=${dirty.rawContactId}")
                    } else if (localPhotoHash.isNotBlank() && savedPhotoHash.isBlank() && existingCid.isNotBlank()) {
                        photoHashes[existingCid] = localPhotoHash
                        photoHashesDirty = true
                    }

                    val contactJson = ContactMapper.toGoContactJson(contactToSend)
                    val upsertResp = callWithAuthRetry {
                        Icloudcore.upsertContact(contactJson, baseRaw, syncToken, prefToken, localeTag, order)
                    }
                    val upsertErr = checkCoreOutcome(upsertResp)
                    if (upsertErr != null) {
                        Log.w(TAG, "Uplink upsert failed for rawId=${dirty.rawContactId}: ${upsertErr.second}")
                        if (upsertErr.first is ContactsSyncOutcome.AuthExpired) {
                            _uiState.value = _uiState.value.copy(isSyncing = false, lastError = upsertErr.second)
                            return@withLock upsertErr.first
                        }
                        continue
                    }
                    val uj = JSONObject(upsertResp)
                    syncToken = uj.optString("syncToken", syncToken).ifBlank { syncToken }
                    prefToken = uj.optString("prefToken", prefToken).ifBlank { prefToken }
                    val returnedObj = uj.optJSONObject("contact")
                    val returned = returnedObj?.let { ContactMapper.parseContactObject(it) }
                    if (returned != null) {
                        if (returned.rawCardJson.isNotBlank()) {
                            rawCards[returned.contactId] = returned.rawCardJson
                        }
                        val updatedPhotoSig: String? = when {
                            attemptedPhotoUpload -> returned.photo?.signature.orEmpty()
                            attemptedPhotoRemove -> ""
                            else -> null
                        }
                        if (attemptedPhotoUpload && localPhotoHash.isNotBlank()) {
                            photoHashes[returned.contactId] = localPhotoHash
                            photoHashesDirty = true
                        } else if (attemptedPhotoRemove) {
                            photoHashes.remove(returned.contactId)
                            photoHashesDirty = true
                        }
                        val currentGroupSig = dirty.localGroupIds.sorted().joinToString(",")
                        val prevGroupIds = dirty.previousGroupSig
                            .split(",")
                            .mapNotNull { it.trim().toLongOrNull() }
                            .toSet()
                        if (dirty.localGroupIds != prevGroupIds) {
                            affectedLocalGroupIds.addAll(dirty.localGroupIds - prevGroupIds)
                            affectedLocalGroupIds.addAll(prevGroupIds - dirty.localGroupIds)
                        }
                        recentlyUplinkedContacts[returned.contactId] = System.currentTimeMillis()
                        runInternalProviderWrite {
                            writer.markRawContactSynced(
                                rawContactId = dirty.rawContactId,
                                contactId = returned.contactId,
                                etag = returned.etag,
                                groupSig = currentGroupSig,
                                accountName = account.name,
                                accountType = account.type,
                                photoSignature = updatedPhotoSig,
                            )
                        }
                        uplinkedCount++
                        Log.i(TAG, "Uplinked contact rawId=${dirty.rawContactId} -> id=${returned.contactId} (photoUploaded=$attemptedPhotoUpload photoSig=${returned.photo?.signature.orEmpty()})")
                    }
                }
                if (photoHashesDirty) {
                    savePhotoHashCache(photoHashes)
                }

                // 1c. Local Dirty / Deleted Groups
                val uplinkedLocalGroupIds = HashSet<Long>()
                val dirtyGroups = writer.queryDirtyGroups(account.name, account.type)
                for (grp in dirtyGroups) {
                    if (grp.deleted) {
                        if (grp.groupId.isNotBlank() && grp.etag.isNotBlank()) {
                            val delGrpResp = callWithAuthRetry {
                                Icloudcore.deleteContactGroup(grp.groupId, grp.etag, syncToken, prefToken, localeTag, order)
                            }
                            if (checkCoreOutcome(delGrpResp) == null) {
                                val gj = JSONObject(delGrpResp)
                                syncToken = gj.optString("syncToken", syncToken).ifBlank { syncToken }
                                prefToken = gj.optString("prefToken", prefToken).ifBlank { prefToken }
                                runInternalProviderWrite {
                                    writer.purgeDeletedGroup(grp.localGroupId, account.name, account.type)
                                }
                                uplinkedLocalGroupIds.add(grp.localGroupId)
                                uplinkedCount++
                            }
                        } else {
                            runInternalProviderWrite {
                                writer.purgeDeletedGroup(grp.localGroupId, account.name, account.type)
                            }
                            uplinkedLocalGroupIds.add(grp.localGroupId)
                        }
                    } else if (grp.name.isNotBlank()) {
                        val memberIds = writer.queryGroupMemberSourceIds(grp.localGroupId, account.name, account.type)
                        val grpJson = ContactMapper.toGoGroupJson(
                            ICloudContactGroup(
                                groupId = grp.groupId,
                                name = grp.name,
                                etag = grp.etag,
                                contactIds = memberIds,
                            )
                        )
                        val grpResp = callWithAuthRetry {
                            Icloudcore.upsertContactGroup(grpJson, syncToken, prefToken, localeTag, order)
                        }
                        if (checkCoreOutcome(grpResp) == null) {
                            val gj = JSONObject(grpResp)
                            syncToken = gj.optString("syncToken", syncToken).ifBlank { syncToken }
                            prefToken = gj.optString("prefToken", prefToken).ifBlank { prefToken }
                            val returnedGrp = gj.optJSONObject("group")?.let { ContactMapper.parseGroupObject(it) }
                            if (returnedGrp != null) {
                                runInternalProviderWrite {
                                    writer.markGroupSynced(
                                        localGroupId = grp.localGroupId,
                                        groupId = returnedGrp.groupId,
                                        etag = returnedGrp.etag,
                                        accountName = account.name,
                                        accountType = account.type,
                                    )
                                }
                                uplinkedLocalGroupIds.add(grp.localGroupId)
                                uplinkedCount++
                            }
                        }
                    }
                }

                // 1d. Existing groups whose membership changed via contact edits (GroupMembership)
                val membershipGroupsToPush = affectedLocalGroupIds - uplinkedLocalGroupIds
                if (membershipGroupsToPush.isNotEmpty()) {
                    val localGroupsById = writer.queryLocalGroupsPublic(account.name, account.type)
                        .associateBy { it.localGroupId }
                    for (localGrpId in membershipGroupsToPush) {
                        val grp = localGroupsById[localGrpId] ?: continue
                        if (grp.deleted || grp.sourceId.isBlank() || grp.title.isBlank()) continue
                        val memberIds = writer.queryGroupMemberSourceIds(grp.localGroupId, account.name, account.type)
                        val grpJson = ContactMapper.toGoGroupJson(
                            ICloudContactGroup(
                                groupId = grp.sourceId,
                                name = grp.title,
                                etag = grp.etag,
                                contactIds = memberIds,
                            )
                        )
                        val grpResp = callWithAuthRetry {
                            Icloudcore.upsertContactGroup(grpJson, syncToken, prefToken, localeTag, order)
                        }
                        if (checkCoreOutcome(grpResp) == null) {
                            val gj = JSONObject(grpResp)
                            syncToken = gj.optString("syncToken", syncToken).ifBlank { syncToken }
                            prefToken = gj.optString("prefToken", prefToken).ifBlank { prefToken }
                            val returnedGrp = gj.optJSONObject("group")?.let { ContactMapper.parseGroupObject(it) }
                            if (returnedGrp != null) {
                                runInternalProviderWrite {
                                    writer.markGroupSynced(
                                        localGroupId = grp.localGroupId,
                                        groupId = returnedGrp.groupId,
                                        etag = returnedGrp.etag,
                                        accountName = account.name,
                                        accountType = account.type,
                                    )
                                }
                                uplinkedCount++
                                Log.i(TAG, "Uplinked group membership update for '${grp.title}' (${memberIds.size} members)")
                            }
                        }
                    }
                }

                // Persist tokens & raw card cache after uplink
                if (syncToken.isNotBlank() && prefToken.isNotBlank()) {
                    appSettings.setContactsSyncTokens(syncToken, prefToken)
                }
                if (uplinkedCount > 0) {
                    saveRawCardCache(rawCards)
                }

                // -------------------------------------------------------------
                // PHASE 2: DOWNLINK (Fast Changeset Check -> Startup Diff)
                // -------------------------------------------------------------
                val localCountsBefore = writer.countSyncedContactsAndGroups(account.name, account.type)
                // Note: when we just uplinked mutations (uplinkedCount > 0) and !forceFull, we already
                // hold the authoritative etags + syncToken/prefToken from the write response. Skipping
                // an immediate /co/startup avoids iCloud's ~1-2s eventual-consistency lag where a freshly
                // created contact may not yet appear in /co/startup.
                var needFullFetch = forceFull || localCountsBefore.first == 0 ||
                    syncToken.isBlank() || prefToken.isBlank() ||
                    writer.hasOutdatedSchemaContacts(account.name, account.type)

                if (!needFullFetch && uplinkedCount == 0) {
                    val csResp = callWithAuthRetry {
                        Icloudcore.checkContactsChangeset(syncToken, prefToken, localeTag, order)
                    }
                    val csErr = checkCoreOutcome(csResp)
                    if (csErr != null) {
                        _uiState.value = _uiState.value.copy(isSyncing = false, lastError = csErr.second)
                        return@withLock csErr.first
                    }
                    val csJson = JSONObject(csResp)
                    needFullFetch = csJson.optBoolean("hasChanges", true) || csJson.optBoolean("needFullSync", true)
                }

                var insertedCount = 0
                var updatedCount = 0
                var deletedCount = 0
                var finalContactsCount = localCountsBefore.first
                var finalGroupsCount = localCountsBefore.second

                if (needFullFetch) {
                    val startupResp = callWithAuthRetry {
                        Icloudcore.fetchContactsStartup(localeTag, order)
                    }
                    val startupErr = checkCoreOutcome(startupResp)
                    if (startupErr != null) {
                        _uiState.value = _uiState.value.copy(isSyncing = false, lastError = startupErr.second)
                        return@withLock startupErr.first
                    }

                    val payload = ContactMapper.parseStartupPayload(startupResp)
                    if (payload.syncToken.isNotBlank() && payload.prefToken.isNotBlank()) {
                        syncToken = payload.syncToken
                        prefToken = payload.prefToken
                        appSettings.setContactsSyncTokens(syncToken, prefToken)
                    }

                    // Rebuild rawCardJson cache from authoritative startup snapshot
                    val nextRawCards = HashMap<String, String>(payload.contacts.size)
                    for (c in payload.contacts) {
                        if (c.rawCardJson.isNotBlank()) {
                            nextRawCards[c.contactId] = c.rawCardJson
                        }
                    }
                    // Retain raw cards for very recently uplinked contacts in case /co/startup lagged
                    val nowCheck = System.currentTimeMillis()
                    val protectedIds = recentlyUplinkedContacts.entries
                        .filter { nowCheck - it.value < RECENT_UPLINK_PROTECT_MS }
                        .map { it.key }
                        .toSet()
                    recentlyUplinkedContacts.entries.removeIf { nowCheck - it.value >= RECENT_UPLINK_PROTECT_MS }
                    for (pid in protectedIds) {
                        if (pid !in nextRawCards) {
                            rawCards[pid]?.let { nextRawCards[pid] = it }
                        }
                    }
                    saveRawCardCache(nextRawCards)

                    val syncPhotos = appSettings.contactsSyncPhotos.value
                    val stats = runInternalProviderWrite {
                        writer.syncDownlink(
                            accountName = account.name,
                            accountType = account.type,
                            remoteContacts = payload.contacts,
                            remoteGroups = payload.groups,
                            syncPhotos = syncPhotos,
                            protectedContactIds = protectedIds,
                        )
                    }
                    insertedCount = stats.inserted
                    updatedCount = stats.updated
                    deletedCount = stats.deleted

                    // Download & write changed/new contact photos incrementally
                    if (syncPhotos && stats.photoTasks.isNotEmpty()) {
                        var photosOk = 0
                        var downlinkHashDirty = false
                        for (task in stats.photoTasks) {
                            if (isWiping.get()) break
                            val photoResp = Icloudcore.fetchContactPhotoBase64(task.photoUrl)
                            val pJson = runCatching { JSONObject(photoResp) }.getOrNull() ?: continue
                            if (!pJson.optBoolean("success", false)) continue
                            val b64 = pJson.optString("imageBase64", "")
                            if (b64.isBlank()) continue
                            val jpeg = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: continue
                            val wrote = runInternalProviderWrite {
                                writer.writeContactPhoto(
                                    rawContactId = task.rawContactId,
                                    jpegBytes = jpeg,
                                    photoSignature = task.photoSignature,
                                    accountName = account.name,
                                    accountType = account.type,
                                )
                            }
                            if (wrote) {
                                photosOk++
                                writer.readLocalPhotoBytes(task.rawContactId)?.let { localBytes ->
                                    photoHashes[task.contactId] = sha256Hex(localBytes)
                                    downlinkHashDirty = true
                                }
                            }
                        }
                        if (downlinkHashDirty) {
                            savePhotoHashCache(photoHashes)
                        }
                        Log.i(TAG, "Synced $photosOk/${stats.photoTasks.size} contact photos")
                    }

                    val afterCounts = writer.countSyncedContactsAndGroups(account.name, account.type)
                    finalContactsCount = afterCounts.first
                    finalGroupsCount = afterCounts.second
                }

                val nowMs = System.currentTimeMillis()
                lastSyncCompletedMs.set(nowMs)
                appSettings.recordContactsSyncSummary(nowMs, finalContactsCount, finalGroupsCount)
                _uiState.value = ContactsSyncUiState(
                    isSyncing = false,
                    lastSyncTimeMs = nowMs,
                    syncedContactsCount = finalContactsCount,
                    syncedGroupsCount = finalGroupsCount,
                    accountName = account.name,
                    lastError = null,
                )
                Log.i(
                    TAG,
                    "Contacts sync complete: contacts=$finalContactsCount groups=$finalGroupsCount " +
                        "(+$insertedCount ~$updatedCount -$deletedCount uplink=$uplinkedCount full=$needFullFetch)"
                )
                ContactsSyncOutcome.Success(
                    contactsCount = finalContactsCount,
                    groupsCount = finalGroupsCount,
                    insertedCount = insertedCount,
                    updatedCount = updatedCount,
                    deletedCount = deletedCount,
                    uplinkedCount = uplinkedCount,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Contacts sync failed", e)
                val msg = e.message ?: "Unknown contacts sync error"
                _uiState.value = _uiState.value.copy(isSyncing = false, lastError = msg)
                ContactsSyncOutcome.NetworkError(msg)
            }
        }
    }

    private suspend fun callWithAuthRetry(block: () -> String): String {
        val first = block()
        val classified = classifyCoreResponse(first)
        if (classified.kind == CoreErrorKind.AUTH_EXPIRED) {
            Log.i(TAG, "Contacts call returned AUTH_EXPIRED; retrying once after forced session re-init")
            val reinit = ensureGoSession(force = true)
            if (reinit.isSuccess) {
                return block()
            }
        }
        return first
    }

    private fun checkCoreOutcome(jsonStr: String): Pair<ContactsSyncOutcome, String>? {
        val classified = classifyCoreResponse(jsonStr)
        return when (classified.kind) {
            CoreErrorKind.NONE -> null
            CoreErrorKind.AUTH_EXPIRED -> {
                val msg = classified.message.ifBlank { appContext.getString(R.string.auth_err_missing_cookie) }
                ContactsSyncOutcome.AuthExpired(msg) to msg
            }
            else -> {
                val msg = classified.message.ifBlank { "Contacts sync error" }
                ContactsSyncOutcome.NetworkError(msg) to msg
            }
        }
    }

    private inline fun <T> runInternalProviderWrite(block: () -> T): T {
        isInternalProviderWrite.set(true)
        return try {
            block()
        } finally {
            lastInternalWriteEndMs.set(System.currentTimeMillis())
            isInternalProviderWrite.set(false)
        }
    }

    private fun loadRawCardCache(): MutableMap<String, String> {
        val map = HashMap<String, String>()
        runCatching {
            val file = rawCardCacheFile
            if (!file.exists()) return map
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = json.optString(k, "")
                if (k.isNotBlank() && v.isNotBlank()) map[k] = v
            }
        }
        return map
    }

    private fun saveRawCardCache(map: Map<String, String>) {
        runCatching {
            val json = JSONObject()
            map.forEach { (k, v) -> json.put(k, v) }
            val tmp = File(appContext.filesDir, "$RAW_CARD_CACHE_FILE.tmp")
            tmp.writeText(json.toString(), Charsets.UTF_8)
            tmp.renameTo(rawCardCacheFile)
        }.onFailure {
            Log.w(TAG, "Failed to persist contacts raw card cache: ${it.message}")
        }
    }

    private fun clearRawCardCache() {
        runCatching { rawCardCacheFile.delete() }
        runCatching { File(appContext.filesDir, "$RAW_CARD_CACHE_FILE.tmp").delete() }
        runCatching { photoHashCacheFile.delete() }
        runCatching { File(appContext.filesDir, "$PHOTO_HASH_CACHE_FILE.tmp").delete() }
    }

    private fun loadPhotoHashCache(): MutableMap<String, String> {
        val map = HashMap<String, String>()
        runCatching {
            val file = photoHashCacheFile
            if (!file.exists()) return map
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = json.optString(k, "")
                if (k.isNotBlank() && v.isNotBlank()) map[k] = v
            }
        }
        return map
    }

    private fun savePhotoHashCache(map: Map<String, String>) {
        runCatching {
            val json = JSONObject()
            map.forEach { (k, v) -> json.put(k, v) }
            val tmp = File(appContext.filesDir, "$PHOTO_HASH_CACHE_FILE.tmp")
            tmp.writeText(json.toString(), Charsets.UTF_8)
            tmp.renameTo(photoHashCacheFile)
        }.onFailure {
            Log.w(TAG, "Failed to persist contacts photo hash cache: ${it.message}")
        }
    }

    private fun rawCardHasPhoto(rawCardJson: String): Boolean {
        if (rawCardJson.isBlank()) return false
        return runCatching {
            val photoObj = JSONObject(rawCardJson).optJSONObject("photo")
            photoObj != null && (photoObj.optString("url", "").isNotBlank() || photoObj.optString("signature", "").isNotBlank())
        }.getOrDefault(false)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX_CHARS[v ushr 4]).append(HEX_CHARS[v and 0x0F])
        }
        return sb.toString()
    }

    private fun currentICloudLocale(): String {
        val loc = Locale.getDefault()
        val lang = loc.language.lowercase(Locale.ROOT)
        val country = loc.country.uppercase(Locale.ROOT)
        return when {
            lang == "zh" && (country == "TW" || country == "HK" || country == "MO") -> "zh_TW"
            lang == "zh" -> "zh_CN"
            country.isNotBlank() -> "${lang}_${country}"
            else -> "en_US"
        }
    }

    companion object {
        private const val TAG = "ContactsSyncRepo"
        private const val LOCAL_CHANGE_DEBOUNCE_MS = 1_500L
        private const val SELF_WRITE_COOLDOWN_MS = 2_000L
        private const val RECENT_UPLINK_PROTECT_MS = 15_000L
        private const val RAW_CARD_CACHE_FILE = "icloud_contacts_raw_cards.json"
        private const val PHOTO_HASH_CACHE_FILE = "icloud_contacts_photo_hashes.json"
        private const val HEX_CHARS = "0123456789abcdef"
    }
}
