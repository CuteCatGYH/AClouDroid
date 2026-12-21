package app.acloudroid.qwq.feature.notes.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.acloudroid.qwq.di.appContainer
import app.acloudroid.qwq.feature.notes.data.NoteAttachmentEntity
import app.acloudroid.qwq.feature.notes.data.NoteDocumentModel
import app.acloudroid.qwq.feature.notes.data.NoteEntity
import app.acloudroid.qwq.feature.notes.data.NoteFolderEntity
import app.acloudroid.qwq.feature.notes.data.NoteInlineAttachmentEntity
import app.acloudroid.qwq.feature.notes.data.NoteMediaEntity
import app.acloudroid.qwq.feature.notes.data.NoteParagraphModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphStyles
import app.acloudroid.qwq.feature.notes.data.NoteTableModel
import app.acloudroid.qwq.feature.notes.data.NotesExportHelper
import app.acloudroid.qwq.feature.notes.data.NotesJsonParser
import app.acloudroid.qwq.feature.notes.data.NotesRichDocumentSerializer
import app.acloudroid.qwq.feature.notes.data.NotesSyncSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

sealed class NoteFolderFilter {
    data object All : NoteFolderFilter()
    data object Shared : NoteFolderFilter()
    data class Folder(val recordName: String, val title: String) : NoteFolderFilter()
    data object Trash : NoteFolderFilter()
}

data class NotesSyncUiState(
    val isSyncing: Boolean = false,
    val errorMessage: String? = null,
    val lastSyncAtMs: Long = 0L,
    val lastSummary: NotesSyncSummary? = null,
)

data class NotesWriteUiState(
    val isSaving: Boolean = false,
    val isUploadingAttachment: Boolean = false,
    val lastSavedAtMs: Long = 0L,
    val errorMessage: String? = null,
)

data class SelectedNoteBundle(
    val note: NoteEntity,
    val document: NoteDocumentModel,
    val attachmentsById: Map<String, NoteAttachmentEntity>,
    val attachments: List<NoteAttachmentEntity>,
    val mediaById: Map<String, NoteMediaEntity>,
    val inlineById: Map<String, NoteInlineAttachmentEntity>,
    val isSessionUnlocked: Boolean = false,
)

data class NoteUnlockUiState(
    val isUnlocking: Boolean = false,
    val unlockingNoteId: String? = null,
    val errorMessage: String? = null,
)

data class NoteAudioPlayerState(
    val mediaId: String? = null,
    val title: String = "",
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class NotesViewModel(application: Application) : AndroidViewModel(application) {

    private val container = application.appContainer()
    private val repository = container.notesRepository
    private val sessionManager = container.sessionManager

    private val _folderFilter = MutableStateFlow<NoteFolderFilter>(NoteFolderFilter.All)
    val folderFilter: StateFlow<NoteFolderFilter> = _folderFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedNoteId = MutableStateFlow<String?>(null)
    val selectedNoteId: StateFlow<String?> = _selectedNoteId.asStateFlow()

    private val _syncState = MutableStateFlow(NotesSyncUiState())
    val syncState: StateFlow<NotesSyncUiState> = _syncState.asStateFlow()

    private val _cachedMediaPaths = MutableStateFlow<Map<String, String>>(emptyMap())
    val cachedMediaPaths: StateFlow<Map<String, String>> = _cachedMediaPaths.asStateFlow()

    private val _failedMediaKeys = MutableStateFlow<Set<String>>(emptySet())
    val failedMediaKeys: StateFlow<Set<String>> = _failedMediaKeys.asStateFlow()

    private val _audioPlayerState = MutableStateFlow(NoteAudioPlayerState())
    val audioPlayerState: StateFlow<NoteAudioPlayerState> = _audioPlayerState.asStateFlow()

    private val _writeState = MutableStateFlow(NotesWriteUiState())
    val writeState: StateFlow<NotesWriteUiState> = _writeState.asStateFlow()

    private val _isEditing = MutableStateFlow(false)
    val isEditing: StateFlow<Boolean> = _isEditing.asStateFlow()

    private val _draftNoteId = MutableStateFlow<String?>(null)
    private val _draftDocument = MutableStateFlow<NoteDocumentModel?>(null)
    val draftDocument: StateFlow<NoteDocumentModel?> = _draftDocument.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _editorHistoryRevision = MutableStateFlow(0)
    val editorHistoryRevision: StateFlow<Int> = _editorHistoryRevision.asStateFlow()

    // Pure-memory unlocked documents for legacy PasswordProtectedNote (never persisted to Room).
    private val _unlockedDocuments = MutableStateFlow<Map<String, NoteDocumentModel>>(emptyMap())
    private val _unlockState = MutableStateFlow(NoteUnlockUiState())
    val unlockState: StateFlow<NoteUnlockUiState> = _unlockState.asStateFlow()

    private val _transferCandidates = MutableStateFlow<List<NoteEntity>>(emptyList())
    val transferCandidates: StateFlow<List<NoteEntity>> = _transferCandidates.asStateFlow()

    private val _isTransferring = MutableStateFlow(false)
    val isTransferring: StateFlow<Boolean> = _isTransferring.asStateFlow()

    private val documentHistory = NoteDocumentHistory()
    private val inFlightMediaKeys = ConcurrentHashMap.newKeySet<String>()
    private val saveMutex = Mutex()
    private var lastSavedSignature: String = ""
    private var autoSaveJob: Job? = null
    private var syncJob: Job? = null
    private var audioProgressJob: Job? = null
    private var exoPlayer: ExoPlayer? = null

    val isChinaMainland: Boolean
        get() = sessionManager.isChinaMainland()

    private val _pendingDeletedFolderIds = MutableStateFlow<Set<String>>(emptySet())
    private val _pendingTrashedNoteIds = MutableStateFlow<Set<String>>(emptySet())

    val folders: StateFlow<List<NoteFolderEntity>> = combine(
        repository.observeActiveFolders(),
        _pendingDeletedFolderIds
    ) { list, hidden ->
        if (hidden.isEmpty()) list else list.filterNot { it.recordName in hidden }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allActiveCount: StateFlow<Int> = combine(
        repository.observeActiveNotesCount(),
        _pendingTrashedNoteIds
    ) { count, pending ->
        (count - pending.size).coerceAtLeast(0)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val sharedNotesCount: StateFlow<Int> = repository.observeSharedNotesCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val trashCount: StateFlow<Int> = combine(
        repository.observeTrashedNotesCount(),
        _pendingTrashedNoteIds
    ) { count, pending ->
        count + pending.size
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val folderCounts: StateFlow<Map<String, Int>> = repository.observeFolderNoteCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val notes: StateFlow<List<NoteEntity>> = combine(
        combine(_folderFilter, _searchQuery) { filter, q -> filter to q }.flatMapLatest { (filter, query) ->
            when (filter) {
                NoteFolderFilter.All -> repository.observeAllActiveNotes(query)
                NoteFolderFilter.Shared -> repository.observeSharedNotes(query)
                NoteFolderFilter.Trash -> repository.observeTrashedNotes(query)
                is NoteFolderFilter.Folder -> repository.observeNotesInFolder(filter.recordName, query)
            }
        },
        _folderFilter,
        _pendingTrashedNoteIds
    ) { list, filter, pending ->
        if (pending.isEmpty() || filter == NoteFolderFilter.Trash) list else list.filterNot { it.recordName in pending }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selectedNoteBundle: StateFlow<SelectedNoteBundle?> = _selectedNoteId.flatMapLatest { noteId ->
        if (noteId.isNullOrBlank()) {
            flowOf(null)
        } else {
            val baseBundleFlow = combine(
                repository.observeNoteById(noteId),
                repository.observeAttachmentsForNote(noteId),
                repository.observeMediaForNote(noteId),
                repository.observeInlineAttachmentsForNote(noteId),
            ) { note, attachments, mediaList, inlines ->
                if (note == null) {
                    null
                } else {
                    SelectedNoteBundle(
                        note = note,
                        document = NotesJsonParser.parseDocumentJson(note.documentJson, note.plainText),
                        attachmentsById = attachments.associateBy { it.recordName },
                        attachments = attachments,
                        mediaById = mediaList.associateBy { it.recordName },
                        inlineById = inlines.associateBy { it.recordName },
                    )
                }
            }
            combine(baseBundleFlow, _unlockedDocuments) { base, unlockedMap ->
                if (base == null) {
                    null
                } else {
                    val unlockedDoc = unlockedMap[base.note.recordName]
                    if (base.note.isLocked && unlockedDoc != null) {
                        base.copy(document = unlockedDoc, isSessionUnlocked = true)
                    } else {
                        base
                    }
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            var lastSeenWipe = repository.wipeGeneration.value
            repository.wipeGeneration.collect { gen ->
                if (gen != lastSeenWipe) {
                    lastSeenWipe = gen
                    clearUnlockedSessionMemory()
                    clearHistory()
                    _folderFilter.value = NoteFolderFilter.All
                    _searchQuery.value = ""
                    _selectedNoteId.value = null
                    _draftNoteId.value = null
                    _draftDocument.value = null
                    _isEditing.value = false
                    _syncState.value = NotesSyncUiState()
                }
            }
        }
    }

    fun onNotesTabEntered() {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            _syncState.update { it.copy(isSyncing = true, errorMessage = null) }
            val result = repository.syncIncrementalIfStale()
            result.fold(
                onSuccess = { summary ->
                    _syncState.update {
                        it.copy(
                            isSyncing = false,
                            errorMessage = null,
                            lastSyncAtMs = System.currentTimeMillis(),
                            lastSummary = summary,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _syncState.update {
                        it.copy(
                            isSyncing = false,
                            errorMessage = err.message ?: "Sync failed",
                        )
                    }
                }
            )
        }
    }

    fun refresh(forceFull: Boolean = false) {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _syncState.update { it.copy(isSyncing = true, errorMessage = null) }
            val result = repository.syncIncremental(forceFull = forceFull)
            result.fold(
                onSuccess = { summary ->
                    _syncState.update {
                        it.copy(
                            isSyncing = false,
                            errorMessage = null,
                            lastSyncAtMs = System.currentTimeMillis(),
                            lastSummary = summary,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _syncState.update {
                        it.copy(
                            isSyncing = false,
                            errorMessage = err.message ?: "Sync failed",
                        )
                    }
                }
            )
        }
    }

    fun dismissError() {
        _syncState.update { it.copy(errorMessage = null) }
    }

    fun selectFolder(filter: NoteFolderFilter) {
        if (filter == NoteFolderFilter.Trash) {
            getApplication<Application>().appContainer().undoBannerController.flushPending()
        }
        _folderFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectNote(recordName: String) {
        val prevId = _draftNoteId.value
        val prevDoc = _draftDocument.value
        if (_isEditing.value && prevId != null && prevId != recordName && prevDoc != null) {
            autoSaveJob?.cancel()
            viewModelScope.launch { commitDocumentInternal(prevId, prevDoc) }
        }
        if (_selectedNoteId.value != recordName) {
            _isEditing.value = false
            _draftNoteId.value = null
            _draftDocument.value = null
            lastSavedSignature = ""
            clearHistory()
            _selectedNoteId.value = recordName
            viewModelScope.launch {
                repository.backfillMissingTableJson(recordName)
            }
        }
    }

    fun clearSelection() {
        finishEditingAndSave(exitEditMode = true)
        clearHistory()
        _selectedNoteId.value = null
    }

    // -------------------------------------------------------------------------
    // N2 Editing, Undo/Redo, Folders, Checklists & Attachments
    // -------------------------------------------------------------------------

    private fun syncHistoryFlags() {
        _canUndo.value = documentHistory.canUndo
        _canRedo.value = documentHistory.canRedo
    }

    private fun clearHistory() {
        documentHistory.clear()
        _editorHistoryRevision.value = 0
        syncHistoryFlags()
    }

    private fun resetHistory(noteId: String, initialDoc: NoteDocumentModel) {
        documentHistory.reset(noteId, NoteEditorDocumentHelper.ensureEditableDocument(initialDoc))
        _editorHistoryRevision.value = 0
        syncHistoryFlags()
    }

    fun dismissWriteError() {
        _writeState.update { it.copy(errorMessage = null) }
    }

    fun selectNoteFromExternalEntry(recordName: String) {
        if (recordName.isBlank()) return
        _folderFilter.value = NoteFolderFilter.All
        selectNote(recordName)
        refresh(forceFull = false)
    }

    fun unlockNoteWithPassword(noteId: String, password: String) {
        viewModelScope.launch {
            _unlockState.value = NoteUnlockUiState(isUnlocking = true, unlockingNoteId = noteId)
            repository.unlockLockedNoteWithPassword(noteId, password).fold(
                onSuccess = { doc ->
                    _unlockedDocuments.update { it + (noteId to doc) }
                    _unlockState.value = NoteUnlockUiState()
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _unlockState.value = NoteUnlockUiState(
                        isUnlocking = false,
                        unlockingNoteId = noteId,
                        errorMessage = err.message ?: "Unlock failed",
                    )
                },
            )
        }
    }

    fun lockNoteSession(noteId: String? = null) {
        if (noteId == null) {
            clearUnlockedSessionMemory()
        } else {
            _unlockedDocuments.update { it - noteId }
            _unlockState.value = NoteUnlockUiState()
        }
    }

    fun clearUnlockedSessionMemory() {
        _unlockedDocuments.value = emptyMap()
        _unlockState.value = NoteUnlockUiState()
    }

    fun insertNewTable(noteId: String, afterParagraphIndex: Int? = null) {
        viewModelScope.launch {
            autoSaveJob?.cancel()
            saveMutex.withLock {
                _writeState.update { it.copy(isSaving = true, errorMessage = null) }
                val baseDoc = _draftDocument.value?.takeIf { _draftNoteId.value == noteId }
                    ?: repository.getNoteById(noteId)?.let {
                        NotesJsonParser.parseDocumentJson(it.documentJson, it.plainText)
                    }
                    ?: NoteDocumentModel()
                val newTable = NoteTableModel.empty(rows = 2, cols = 2)
                repository.saveTableAttachment(
                    noteId = noteId,
                    attachmentId = null,
                    table = newTable,
                    baseDocument = baseDoc,
                    insertAfterParagraphIndex = afterParagraphIndex,
                ).fold(
                    onSuccess = { (_, updatedNote) ->
                        val refreshedDoc = updatedNote?.let {
                            NoteEditorDocumentHelper.ensureEditableDocument(
                                NotesJsonParser.parseDocumentJson(it.documentJson, it.plainText)
                            )
                        } ?: baseDoc
                        lastSavedSignature = "$noteId::${NotesRichDocumentSerializer.toJsonString(refreshedDoc)}"
                        if (_selectedNoteId.value == noteId || _draftNoteId.value == noteId) {
                            if (documentHistory.noteId != noteId || documentHistory.current == null) {
                                documentHistory.reset(noteId, NoteEditorDocumentHelper.ensureEditableDocument(baseDoc))
                            }
                            documentHistory.recordChange(refreshedDoc, allowCoalesce = false)
                            syncHistoryFlags()
                            _draftNoteId.value = noteId
                            _draftDocument.value = refreshedDoc
                            _isEditing.value = true
                        }
                        _writeState.update {
                            it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis(), errorMessage = null)
                        }
                    },
                    onFailure = { err ->
                        if (err is CancellationException) throw err
                        _writeState.update {
                            it.copy(isSaving = false, errorMessage = err.message ?: "Insert table failed")
                        }
                    },
                )
            }
        }
    }

    fun saveTableAttachment(noteId: String, attachmentId: String, updatedTable: NoteTableModel) {
        viewModelScope.launch {
            saveMutex.withLock {
                _writeState.update { it.copy(isSaving = true, errorMessage = null) }
                val baseDoc = _draftDocument.value?.takeIf { _draftNoteId.value == noteId }
                repository.saveTableAttachment(
                    noteId = noteId,
                    attachmentId = attachmentId,
                    table = updatedTable,
                    baseDocument = baseDoc,
                ).fold(
                    onSuccess = {
                        _writeState.update {
                            it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis(), errorMessage = null)
                        }
                    },
                    onFailure = { err ->
                        if (err is CancellationException) throw err
                        _writeState.update {
                            it.copy(isSaving = false, errorMessage = err.message ?: "Save table failed")
                        }
                    },
                )
            }
        }
    }

    fun loadTransferCandidates(excludeNoteId: String) {
        viewModelScope.launch {
            _transferCandidates.value = repository.getUnlockedEditableNotes(excludeNoteId)
        }
    }

    fun transferBlocksToNote(
        sourceNoteId: String,
        targetNoteId: String?,
        paragraphIndices: Set<Int>,
        move: Boolean,
        createNewTarget: Boolean = false,
        onComplete: (Result<String>) -> Unit = {},
    ) {
        viewModelScope.launch {
            autoSaveJob?.cancel()
            _isTransferring.value = true
            _writeState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                saveMutex.withLock {
                    val resolvedTargetId = if (createNewTarget || targetNoteId.isNullOrBlank()) {
                        val targetFolder = when (val f = _folderFilter.value) {
                            is NoteFolderFilter.Folder -> f.recordName
                            else -> NoteFolderEntity.DEFAULT_FOLDER_ID
                        }
                        val created = repository.createNote(
                            folderId = targetFolder,
                            initialDocument = NoteDocumentModel(paragraphs = listOf(NoteParagraphModel(styleType = NoteParagraphStyles.TITLE))),
                        ).getOrElse { err ->
                            _writeState.update { it.copy(isSaving = false, errorMessage = err.message) }
                            onComplete(Result.failure(err))
                            return@withLock
                        }
                        created.recordName
                    } else {
                        targetNoteId
                    }

                    val baseSourceDoc = _draftDocument.value?.takeIf { _draftNoteId.value == sourceNoteId }
                        ?: repository.getNoteById(sourceNoteId)?.let {
                            NotesJsonParser.parseDocumentJson(it.documentJson, it.plainText)
                        }

                    val res = repository.transferBlocksToNote(
                        sourceNoteId = sourceNoteId,
                        targetNoteId = resolvedTargetId,
                        paragraphIndices = paragraphIndices.toList(),
                        move = move,
                        baseSourceDocument = baseSourceDoc,
                    )
                    res.fold(
                        onSuccess = { (savedTarget, savedSource) ->
                            if (savedSource != null) {
                                val nextDoc = NoteEditorDocumentHelper.ensureEditableDocument(
                                    NotesJsonParser.parseDocumentJson(savedSource.documentJson, savedSource.plainText)
                                )
                                lastSavedSignature = "$sourceNoteId::${NotesRichDocumentSerializer.toJsonString(nextDoc)}"
                                if (_draftNoteId.value == sourceNoteId && _isEditing.value) {
                                    _draftDocument.value = nextDoc
                                    documentHistory.recordChange(nextDoc, allowCoalesce = false)
                                    syncHistoryFlags()
                                    _editorHistoryRevision.value += 1
                                }
                            }
                            _writeState.update {
                                it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis(), errorMessage = null)
                            }
                            onComplete(Result.success(savedTarget.recordName))
                        },
                        onFailure = { err ->
                            if (err is CancellationException) throw err
                            _writeState.update {
                                it.copy(isSaving = false, errorMessage = err.message ?: "Transfer blocks failed")
                            }
                            onComplete(Result.failure(err))
                        },
                    )
                }
            } finally {
                _isTransferring.value = false
            }
        }
    }

    fun enterEditMode(bundle: SelectedNoteBundle? = selectedNoteBundle.value) {
        val target = bundle ?: return
        if (target.note.isLocked || target.note.isTrashed) return
        val editableDoc = NoteEditorDocumentHelper.ensureEditableDocument(target.document)
        lastSavedSignature = "${target.note.recordName}::${NotesRichDocumentSerializer.toJsonString(editableDoc)}"
        _draftNoteId.value = target.note.recordName
        _draftDocument.value = editableDoc
        _isEditing.value = true
        val historyMatchesActiveNote = documentHistory.noteId == target.note.recordName &&
            documentHistory.current?.let { NoteEditorDocumentHelper.ensureEditableDocument(it) } == editableDoc
        if (!historyMatchesActiveNote) {
            documentHistory.reset(target.note.recordName, editableDoc)
        }
        syncHistoryFlags()
    }

    fun updateDraftDocument(
        doc: NoteDocumentModel,
        isComposing: Boolean = false,
        allowCoalesce: Boolean = true,
    ) {
        val noteId = _draftNoteId.value ?: _selectedNoteId.value ?: return
        if (documentHistory.noteId != noteId || documentHistory.current == null) {
            val baseline = _draftDocument.value ?: doc
            documentHistory.reset(noteId, baseline)
        }
        documentHistory.recordChange(
            nextDocument = doc,
            allowCoalesce = allowCoalesce,
            isComposing = isComposing,
        )
        syncHistoryFlags()
        _draftDocument.value = doc
        scheduleAutoSave(noteId, doc)
    }

    fun undoEdit() {
        val noteId = _draftNoteId.value ?: _selectedNoteId.value ?: return
        if (documentHistory.noteId != noteId) return
        val restored = documentHistory.undo() ?: return
        applyHistoryDocument(noteId, restored)
    }

    fun redoEdit() {
        val noteId = _draftNoteId.value ?: _selectedNoteId.value ?: return
        if (documentHistory.noteId != noteId) return
        val restored = documentHistory.redo() ?: return
        applyHistoryDocument(noteId, restored)
    }

    private fun applyHistoryDocument(noteId: String, doc: NoteDocumentModel) {
        syncHistoryFlags()
        _editorHistoryRevision.value += 1
        if (_isEditing.value) {
            _draftNoteId.value = noteId
            _draftDocument.value = doc
            scheduleAutoSave(noteId, doc)
        } else {
            autoSaveJob?.cancel()
            _draftNoteId.value = noteId
            _draftDocument.value = doc
            viewModelScope.launch {
                commitDocumentInternal(noteId, doc)
                if (!_isEditing.value && _draftNoteId.value == noteId && _draftDocument.value == doc) {
                    _draftNoteId.value = null
                    _draftDocument.value = null
                }
            }
        }
    }

    fun finishEditingAndSave(exitEditMode: Boolean = true) {
        val noteId = _draftNoteId.value ?: _selectedNoteId.value
        val doc = _draftDocument.value
        autoSaveJob?.cancel()
        if (exitEditMode) {
            _isEditing.value = false
        }
        if (!noteId.isNullOrBlank() && doc != null) {
            viewModelScope.launch {
                commitDocumentInternal(noteId, doc)
                if (!_isEditing.value && _draftNoteId.value == noteId && _draftDocument.value == doc) {
                    _draftNoteId.value = null
                    _draftDocument.value = null
                }
            }
        } else if (exitEditMode) {
            _draftNoteId.value = null
            _draftDocument.value = null
        }
    }

    private fun scheduleAutoSave(noteId: String, doc: NoteDocumentModel) {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(1_200L)
            commitDocumentInternal(noteId, doc)
        }
    }

    private suspend fun commitDocumentInternal(noteId: String, doc: NoteDocumentModel) {
        val sig = "$noteId::${NotesRichDocumentSerializer.toJsonString(doc)}"
        withContext(NonCancellable) {
            saveMutex.withLock {
                if (sig == lastSavedSignature) return@withLock
                _writeState.update { it.copy(isSaving = true, errorMessage = null) }
                try {
                    repository.saveNoteDocument(noteId, doc).fold(
                        onSuccess = { saved ->
                            lastSavedSignature = sig
                            _writeState.update {
                                it.copy(
                                    isSaving = false,
                                    lastSavedAtMs = saved.modTime.takeIf { ts -> ts > 0L } ?: System.currentTimeMillis(),
                                    errorMessage = null,
                                )
                            }
                        },
                        onFailure = { err ->
                            if (err is CancellationException) throw err
                            _writeState.update {
                                it.copy(
                                    isSaving = false,
                                    errorMessage = err.message ?: "Save failed",
                                )
                            }
                        },
                    )
                } finally {
                    _writeState.update { state ->
                        if (state.isSaving) state.copy(isSaving = false) else state
                    }
                }
            }
        }
    }

    fun createAndEditNewNote() {
        val targetFolderId = when (val f = _folderFilter.value) {
            is NoteFolderFilter.Folder -> f.recordName
            NoteFolderFilter.Trash -> {
                _folderFilter.value = NoteFolderFilter.All
                NoteFolderEntity.DEFAULT_FOLDER_ID
            }
            NoteFolderFilter.Shared,
            NoteFolderFilter.All -> NoteFolderEntity.DEFAULT_FOLDER_ID
        }
        viewModelScope.launch {
            val prevId = _draftNoteId.value
            val prevDoc = _draftDocument.value
            if (_isEditing.value && prevId != null && prevDoc != null) {
                autoSaveJob?.cancel()
                commitDocumentInternal(prevId, prevDoc)
            }
            _writeState.update { it.copy(isSaving = true, errorMessage = null) }
            val initialDoc = NoteDocumentModel(
                plainText = "",
                paragraphs = listOf(NoteParagraphModel(styleType = NoteParagraphStyles.TITLE)),
            )
            repository.createNote(targetFolderId, initialDoc).fold(
                onSuccess = { created ->
                    val parsedDoc = NoteEditorDocumentHelper.ensureEditableDocument(
                        NotesJsonParser.parseDocumentJson(created.documentJson, created.plainText)
                    )
                    lastSavedSignature = "${created.recordName}::${NotesRichDocumentSerializer.toJsonString(parsedDoc)}"
                    _selectedNoteId.value = created.recordName
                    _draftNoteId.value = created.recordName
                    _draftDocument.value = parsedDoc
                    _isEditing.value = true
                    resetHistory(created.recordName, parsedDoc)
                    _writeState.update {
                        it.copy(
                            isSaving = false,
                            lastSavedAtMs = System.currentTimeMillis(),
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _writeState.update {
                        it.copy(isSaving = false, errorMessage = err.message ?: "Failed to create note")
                    }
                },
            )
        }
    }

    fun toggleChecklistItem(noteId: String, paragraphIndex: Int, done: Boolean) {
        if (_isEditing.value && _draftNoteId.value == noteId) {
            val currentDoc = _draftDocument.value ?: return
            val nextDoc = NoteEditorDocumentHelper.toggleTodoDone(currentDoc, paragraphIndex)
            updateDraftDocument(nextDoc, allowCoalesce = false)
            return
        }
        val baseDoc = selectedNoteBundle.value
            ?.takeIf { it.note.recordName == noteId }
            ?.document
            ?.let { NoteEditorDocumentHelper.ensureEditableDocument(it) }
        val expectedNextDoc = baseDoc?.let { NoteEditorDocumentHelper.toggleTodoDone(it, paragraphIndex) }
        viewModelScope.launch {
            saveMutex.withLock {
                _writeState.update { it.copy(isSaving = true, errorMessage = null) }
                repository.toggleChecklistItem(noteId, paragraphIndex, done).fold(
                    onSuccess = {
                        if (baseDoc != null && expectedNextDoc != null && _selectedNoteId.value == noteId) {
                            if (documentHistory.noteId != noteId || documentHistory.current == null) {
                                documentHistory.reset(noteId, baseDoc)
                            }
                            documentHistory.recordChange(expectedNextDoc, allowCoalesce = false)
                            syncHistoryFlags()
                        }
                        _writeState.update {
                            it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis(), errorMessage = null)
                        }
                    },
                    onFailure = { err ->
                        if (err is CancellationException) throw err
                        _writeState.update {
                            it.copy(isSaving = false, errorMessage = err.message ?: "Checklist update failed")
                        }
                    },
                )
            }
        }
    }

    fun togglePinNote(note: NoteEntity) {
        viewModelScope.launch {
            _writeState.update { it.copy(isSaving = true, errorMessage = null) }
            repository.togglePinNote(note.recordName, !note.isPinned).fold(
                onSuccess = {
                    _writeState.update { it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis()) }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _writeState.update { it.copy(isSaving = false, errorMessage = err.message ?: "Pin update failed") }
                },
            )
        }
    }

    fun moveNoteToFolder(noteId: String, targetFolderId: String) {
        viewModelScope.launch {
            if (_isEditing.value && _draftNoteId.value == noteId) {
                _draftDocument.value?.let { commitDocumentInternal(noteId, it) }
            }
            _writeState.update { it.copy(isSaving = true, errorMessage = null) }
            repository.moveNoteToFolder(noteId, targetFolderId).fold(
                onSuccess = {
                    _writeState.update { it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis()) }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _writeState.update { it.copy(isSaving = false, errorMessage = err.message ?: "Move failed") }
                },
            )
        }
    }

    fun trashNote(noteId: String) {
        if (noteId in _pendingTrashedNoteIds.value) return
        val appCtx = getApplication<Application>()
        if (_draftNoteId.value == noteId) {
            autoSaveJob?.cancel()
            _isEditing.value = false
            _draftNoteId.value = null
            _draftDocument.value = null
        }
        if (documentHistory.noteId == noteId) {
            clearHistory()
        }
        if (_selectedNoteId.value == noteId) {
            _selectedNoteId.value = null
        }
        _pendingTrashedNoteIds.update { it + noteId }

        appCtx.appContainer().undoBannerController.show(
            message = appCtx.getString(app.acloudroid.qwq.R.string.undo_msg_note_trashed),
            actionLabel = appCtx.getString(app.acloudroid.qwq.R.string.action_undo),
            onUndo = {
                _pendingTrashedNoteIds.update { it - noteId }
            },
            onCommit = {
                viewModelScope.launch {
                    _writeState.update { it.copy(isSaving = true, errorMessage = null) }
                    repository.trashNote(noteId).fold(
                        onSuccess = {
                            _writeState.update { it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis()) }
                        },
                        onFailure = { err ->
                            if (err is CancellationException) throw err
                            _writeState.update { it.copy(isSaving = false, errorMessage = err.message ?: "Move to trash failed") }
                        },
                    )
                    _pendingTrashedNoteIds.update { it - noteId }
                }
            }
        )
    }

    fun restoreNote(noteId: String, targetFolderId: String = NoteFolderEntity.DEFAULT_FOLDER_ID) {
        viewModelScope.launch {
            _writeState.update { it.copy(isSaving = true, errorMessage = null) }
            repository.restoreNote(noteId, targetFolderId).fold(
                onSuccess = {
                    if (_folderFilter.value == NoteFolderFilter.Trash && _selectedNoteId.value == noteId) {
                        _selectedNoteId.value = null
                    }
                    _writeState.update { it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis()) }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _writeState.update { it.copy(isSaving = false, errorMessage = err.message ?: "Restore failed") }
                },
            )
        }
    }

    fun permanentDeleteNote(noteId: String) {
        viewModelScope.launch {
            if (_draftNoteId.value == noteId) {
                autoSaveJob?.cancel()
                _isEditing.value = false
                _draftNoteId.value = null
                _draftDocument.value = null
            }
            _writeState.update { it.copy(isSaving = true, errorMessage = null) }
            repository.permanentDeleteNote(noteId).fold(
                onSuccess = {
                    if (documentHistory.noteId == noteId) {
                        clearHistory()
                    }
                    if (_selectedNoteId.value == noteId) {
                        _selectedNoteId.value = null
                    }
                    _writeState.update { it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis()) }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _writeState.update { it.copy(isSaving = false, errorMessage = err.message ?: "Delete failed") }
                },
            )
        }
    }

    fun createFolder(title: String) {
        viewModelScope.launch {
            _writeState.update { it.copy(isSaving = true, errorMessage = null) }
            repository.createFolder(title).fold(
                onSuccess = { folder ->
                    _folderFilter.value = NoteFolderFilter.Folder(folder.recordName, folder.title)
                    _writeState.update { it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis()) }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _writeState.update { it.copy(isSaving = false, errorMessage = err.message ?: "Create folder failed") }
                },
            )
        }
    }

    fun renameFolder(folderId: String, newTitle: String) {
        viewModelScope.launch {
            _writeState.update { it.copy(isSaving = true, errorMessage = null) }
            repository.renameFolder(folderId, newTitle).fold(
                onSuccess = { folder ->
                    val currentFilter = _folderFilter.value
                    if (currentFilter is NoteFolderFilter.Folder && currentFilter.recordName == folder.recordName) {
                        _folderFilter.value = NoteFolderFilter.Folder(folder.recordName, folder.title)
                    }
                    _writeState.update { it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis()) }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _writeState.update { it.copy(isSaving = false, errorMessage = err.message ?: "Rename folder failed") }
                },
            )
        }
    }

    fun deleteFolder(folderId: String) {
        if (folderId in _pendingDeletedFolderIds.value) return
        val appCtx = getApplication<Application>()
        _pendingDeletedFolderIds.update { it + folderId }
        val currentFilter = _folderFilter.value
        if (currentFilter is NoteFolderFilter.Folder && currentFilter.recordName == folderId) {
            _folderFilter.value = NoteFolderFilter.All
        }
        appCtx.appContainer().undoBannerController.show(
            message = appCtx.getString(app.acloudroid.qwq.R.string.undo_msg_note_folder_deleted),
            actionLabel = appCtx.getString(app.acloudroid.qwq.R.string.action_undo),
            onUndo = {
                _pendingDeletedFolderIds.update { it - folderId }
            },
            onCommit = {
                viewModelScope.launch {
                    _writeState.update { it.copy(isSaving = true, errorMessage = null) }
                    repository.deleteFolder(folderId).fold(
                        onSuccess = {
                            _writeState.update { it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis()) }
                        },
                        onFailure = { err ->
                            if (err is CancellationException) throw err
                            _writeState.update { it.copy(isSaving = false, errorMessage = err.message ?: "Delete folder failed") }
                        },
                    )
                    _pendingDeletedFolderIds.update { it - folderId }
                }
            }
        )
    }

    fun attachUriToNote(noteId: String, uri: Uri) {
        viewModelScope.launch {
            autoSaveJob?.cancel()
            saveMutex.withLock {
                _writeState.update { it.copy(isUploadingAttachment = true, errorMessage = null) }
                val baseDoc = _draftDocument.value?.takeIf { _draftNoteId.value == noteId }
                repository.attachUriToNote(noteId, uri, baseDoc).fold(
                    onSuccess = { (_, savedNote) ->
                        val refreshedDoc = NoteEditorDocumentHelper.ensureEditableDocument(
                            NotesJsonParser.parseDocumentJson(savedNote.documentJson, savedNote.plainText)
                        )
                        lastSavedSignature = "$noteId::${NotesRichDocumentSerializer.toJsonString(refreshedDoc)}"
                        if (_selectedNoteId.value == noteId || _draftNoteId.value == noteId) {
                            if (documentHistory.noteId != noteId || documentHistory.current == null) {
                                val fallbackBase = baseDoc ?: selectedNoteBundle.value
                                    ?.takeIf { it.note.recordName == noteId }
                                    ?.document
                                    ?.let { NoteEditorDocumentHelper.ensureEditableDocument(it) }
                                if (fallbackBase != null) {
                                    documentHistory.reset(noteId, fallbackBase)
                                }
                            }
                            documentHistory.recordChange(refreshedDoc, allowCoalesce = false)
                            syncHistoryFlags()
                        }
                        if (_draftNoteId.value == noteId && _isEditing.value) {
                            _draftDocument.value = refreshedDoc
                        }
                        _writeState.update {
                            it.copy(
                                isUploadingAttachment = false,
                                lastSavedAtMs = System.currentTimeMillis(),
                                errorMessage = null,
                            )
                        }
                    },
                    onFailure = { err ->
                        if (err is CancellationException) throw err
                        _writeState.update {
                            it.copy(
                                isUploadingAttachment = false,
                                errorMessage = err.message ?: "Attachment upload failed",
                            )
                        }
                    },
                )
            }
        }
    }

    fun addHashtagToNote(noteId: String, rawTag: String, paragraphIndex: Int? = null) {
        viewModelScope.launch {
            autoSaveJob?.cancel()
            saveMutex.withLock {
                _writeState.update { it.copy(isSaving = true, errorMessage = null) }
                val inline = repository.addHashtagToNote(noteId, rawTag).getOrElse { err ->
                    if (err is CancellationException) throw err
                    _writeState.update { it.copy(isSaving = false, errorMessage = err.message ?: "Hashtag failed") }
                    return@withLock
                }
                val baseDoc = _draftDocument.value?.takeIf { _draftNoteId.value == noteId }
                    ?: repository.getNoteById(noteId)?.let {
                        NotesJsonParser.parseDocumentJson(it.documentJson, it.plainText)
                    }
                    ?: NoteDocumentModel()
                val targetIdx = paragraphIndex?.coerceIn(0, (baseDoc.paragraphs.lastIndex).coerceAtLeast(0))
                val (updatedDoc, _) = NoteEditorDocumentHelper.appendAttachmentSpan(
                    doc = baseDoc,
                    attachmentId = inline.recordName,
                    attachmentUti = inline.uti,
                    inlineAtParagraphIndex = targetIdx,
                )
                val normalizedUpdatedDoc = NoteEditorDocumentHelper.ensureEditableDocument(updatedDoc)
                if (_draftNoteId.value == noteId && _isEditing.value) {
                    _draftDocument.value = normalizedUpdatedDoc
                }
                val saveRes = repository.saveNoteDocument(noteId, normalizedUpdatedDoc)
                saveRes.fold(
                    onSuccess = {
                        lastSavedSignature = "$noteId::${NotesRichDocumentSerializer.toJsonString(normalizedUpdatedDoc)}"
                        if (_selectedNoteId.value == noteId || _draftNoteId.value == noteId) {
                            if (documentHistory.noteId != noteId || documentHistory.current == null) {
                                documentHistory.reset(
                                    noteId,
                                    NoteEditorDocumentHelper.ensureEditableDocument(baseDoc),
                                )
                            }
                            documentHistory.recordChange(normalizedUpdatedDoc, allowCoalesce = false)
                            syncHistoryFlags()
                        }
                        _writeState.update {
                            it.copy(isSaving = false, lastSavedAtMs = System.currentTimeMillis(), errorMessage = null)
                        }
                    },
                    onFailure = { err ->
                        if (err is CancellationException) throw err
                        _writeState.update {
                            it.copy(isSaving = false, errorMessage = err.message ?: "Save hashtag failed")
                        }
                    },
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // On-Demand Local Cache Downloads (via Go cvws downloader)
    // -------------------------------------------------------------------------

    fun thumbCacheKey(noteId: String): String = "thumb:$noteId"
    fun mediaCacheKey(mediaId: String): String = "media:$mediaId"
    fun previewCacheKey(attachmentId: String, darkMode: Boolean): String =
        "preview:$attachmentId:${if (darkMode) 1 else 0}"

    fun ensureThumbDownloaded(note: NoteEntity) {
        if (note.firstAttachmentThumbUrl.isBlank()) return
        val key = thumbCacheKey(note.recordName)
        if (_cachedMediaPaths.value.containsKey(key) || _failedMediaKeys.value.contains(key)) return
        if (!inFlightMediaKeys.add(key)) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = repository.downloadNoteThumbToCache(note)
                res.fold(
                    onSuccess = { file ->
                        _cachedMediaPaths.update { it + (key to file.absolutePath) }
                        _failedMediaKeys.update { it - key }
                    },
                    onFailure = {
                        _failedMediaKeys.update { it + key }
                    }
                )
            } finally {
                inFlightMediaKeys.remove(key)
            }
        }
    }

    fun ensureMediaDownloaded(media: NoteMediaEntity, utiHint: String, forceRetry: Boolean = false) {
        val key = mediaCacheKey(media.recordName)
        if (forceRetry) {
            _failedMediaKeys.update { it - key }
        }
        if (_cachedMediaPaths.value.containsKey(key) || (!forceRetry && _failedMediaKeys.value.contains(key))) return
        if (!inFlightMediaKeys.add(key)) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = repository.downloadMediaToCache(media, extensionHint = utiHint)
                res.fold(
                    onSuccess = { file ->
                        _cachedMediaPaths.update { it + (key to file.absolutePath) }
                        _failedMediaKeys.update { it - key }
                    },
                    onFailure = {
                        _failedMediaKeys.update { it + key }
                    }
                )
            } finally {
                inFlightMediaKeys.remove(key)
            }
        }
    }

    fun ensureAttachmentPreviewDownloaded(
        attachment: NoteAttachmentEntity,
        darkMode: Boolean,
        forceRetry: Boolean = false,
    ) {
        val key = previewCacheKey(attachment.recordName, darkMode)
        if (forceRetry) {
            _failedMediaKeys.update { it - key }
        }
        if (_cachedMediaPaths.value.containsKey(key) || (!forceRetry && _failedMediaKeys.value.contains(key))) return
        if (!inFlightMediaKeys.add(key)) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = repository.downloadAttachmentPreviewToCache(attachment, darkMode)
                res.fold(
                    onSuccess = { file ->
                        _cachedMediaPaths.update { it + (key to file.absolutePath) }
                        _failedMediaKeys.update { it - key }
                    },
                    onFailure = {
                        _failedMediaKeys.update { it + key }
                    }
                )
            } finally {
                inFlightMediaKeys.remove(key)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Inline Audio Playback (Media3 ExoPlayer over Local Downloaded m4a)
    // -------------------------------------------------------------------------

    fun toggleAudioPlayback(
        media: NoteMediaEntity,
        title: String,
        utiHint: String,
        expectedDurationMs: Long,
    ) {
        val current = _audioPlayerState.value
        if (current.mediaId == media.recordName && exoPlayer != null && current.errorMessage == null) {
            val player = exoPlayer ?: return
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(0L)
                }
                player.play()
            }
            return
        }

        _audioPlayerState.value = NoteAudioPlayerState(
            mediaId = media.recordName,
            title = title,
            isLoading = true,
            isPlaying = false,
            currentPositionMs = 0L,
            durationMs = expectedDurationMs.coerceAtLeast(0L),
            errorMessage = null,
        )

        viewModelScope.launch(Dispatchers.IO) {
            val fileRes = repository.downloadMediaToCache(media, extensionHint = utiHint)
            fileRes.fold(
                onSuccess = { file ->
                    _cachedMediaPaths.update { it + (mediaCacheKey(media.recordName) to file.absolutePath) }
                    launch(Dispatchers.Main) {
                        startLocalAudioPlayer(
                            mediaId = media.recordName,
                            title = title,
                            file = file,
                            fallbackDurationMs = expectedDurationMs,
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _audioPlayerState.update {
                        it.copy(
                            isLoading = false,
                            isPlaying = false,
                            errorMessage = err.message ?: "Audio download failed",
                        )
                    }
                }
            )
        }
    }

    fun seekAudio(positionMs: Long) {
        exoPlayer?.seekTo(positionMs.coerceAtLeast(0L))
        _audioPlayerState.update { it.copy(currentPositionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun stopAudio() {
        audioProgressJob?.cancel()
        audioProgressJob = null
        exoPlayer?.stop()
        _audioPlayerState.value = NoteAudioPlayerState()
    }

    private fun startLocalAudioPlayer(
        mediaId: String,
        title: String,
        file: File,
        fallbackDurationMs: Long,
    ) {
        val player = exoPlayer ?: ExoPlayer.Builder(getApplication()).build().also { created ->
            exoPlayer = created
            created.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    val dur = created.duration.takeIf { it > 0L } ?: _audioPlayerState.value.durationMs
                    _audioPlayerState.update {
                        it.copy(
                            isPlaying = isPlaying,
                            isLoading = false,
                            durationMs = dur,
                        )
                    }
                    if (isPlaying) {
                        startAudioTicker()
                    } else {
                        audioProgressJob?.cancel()
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_READY -> {
                            val dur = created.duration.takeIf { it > 0L } ?: _audioPlayerState.value.durationMs
                            _audioPlayerState.update { it.copy(isLoading = false, durationMs = dur) }
                        }
                        Player.STATE_ENDED -> {
                            audioProgressJob?.cancel()
                            _audioPlayerState.update {
                                it.copy(isPlaying = false, currentPositionMs = 0L)
                            }
                        }
                        else -> Unit
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    audioProgressJob?.cancel()
                    _audioPlayerState.update {
                        it.copy(
                            isLoading = false,
                            isPlaying = false,
                            errorMessage = error.message ?: "Playback error",
                        )
                    }
                }
            })
        }

        player.stop()
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
        player.playWhenReady = true
        _audioPlayerState.value = NoteAudioPlayerState(
            mediaId = mediaId,
            title = title,
            isLoading = true,
            isPlaying = false,
            currentPositionMs = 0L,
            durationMs = fallbackDurationMs,
        )
    }

    private fun startAudioTicker() {
        audioProgressJob?.cancel()
        audioProgressJob = viewModelScope.launch {
            while (true) {
                val player = exoPlayer ?: break
                val dur = player.duration.takeIf { it > 0L } ?: _audioPlayerState.value.durationMs
                _audioPlayerState.update {
                    it.copy(
                        currentPositionMs = player.currentPosition.coerceAtLeast(0L),
                        durationMs = dur,
                    )
                }
                if (!player.isPlaying) break
                delay(200L)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Share Helpers
    // -------------------------------------------------------------------------

    fun buildShareNoteTextIntent(context: Context, note: NoteEntity): Intent {
        val text = buildString {
            if (note.title.isNotBlank()) {
                append(note.title.trim())
            }
            val body = note.plainText.trim()
            if (body.isNotBlank() && body != note.title.trim()) {
                if (isNotEmpty()) append("\n\n")
                append(body)
            }
        }.ifBlank { note.snippet }

        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, note.title)
            putExtra(Intent.EXTRA_TEXT, text)
        }.let { Intent.createChooser(it, null).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) } }
    }

    fun buildShareFileIntent(context: Context, file: File, mimeType: String): Intent {
        val uri = repository.getShareableUri(file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.let { Intent.createChooser(it, null).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) } }
    }

    fun buildShareLinkIntent(url: String, title: String = ""): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, url)
        }
        return Intent.createChooser(sendIntent, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun activeDocumentFor(bundle: SelectedNoteBundle): NoteDocumentModel {
        return if (_isEditing.value && _draftNoteId.value == bundle.note.recordName) {
            _draftDocument.value ?: bundle.document
        } else {
            bundle.document
        }
    }

    fun buildNoteMarkdownText(bundle: SelectedNoteBundle): String {
        return NotesExportHelper.buildMarkdown(
            note = bundle.note,
            document = activeDocumentFor(bundle),
            attachmentsById = bundle.attachmentsById,
            mediaById = bundle.mediaById,
            inlineById = bundle.inlineById,
        )
    }

    suspend fun exportNoteToMarkdownFile(bundle: SelectedNoteBundle): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                NotesExportHelper.exportToMarkdownFile(
                    context = getApplication(),
                    note = bundle.note,
                    document = activeDocumentFor(bundle),
                    attachmentsById = bundle.attachmentsById,
                    mediaById = bundle.mediaById,
                    inlineById = bundle.inlineById,
                )
            }.onFailure {
                if (it is CancellationException) throw it
            }
        }

    suspend fun exportNoteToPdfFile(bundle: SelectedNoteBundle): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val doc = activeDocumentFor(bundle)
                val resolvedFiles = ConcurrentHashMap<String, File>()
                for (att in bundle.attachments) {
                    val uti = att.uti.lowercase(Locale.ROOT)
                    if (uti == "com.apple.paper" || uti.contains("drawing")) {
                        val pKey = previewCacheKey(att.recordName, darkMode = false)
                        val existing = _cachedMediaPaths.value[pKey]?.let(::File)
                            ?.takeIf { it.exists() && it.length() > 0L }
                        val file = existing ?: repository.downloadAttachmentPreviewToCache(att, darkMode = false)
                            .getOrNull()
                            ?.also { downloaded ->
                                _cachedMediaPaths.update { it + (pKey to downloaded.absolutePath) }
                            }
                        if (file != null && file.exists() && file.length() > 0L) {
                            resolvedFiles[att.recordName] = file
                        }
                    } else if (
                        uti.startsWith("public.heic") || uti.startsWith("public.jpeg") ||
                        uti.startsWith("public.png") || uti.startsWith("public.webp") ||
                        uti == "public.image"
                    ) {
                        val media = att.mediaId.takeIf { it.isNotBlank() }?.let { bundle.mediaById[it] } ?: continue
                        val mKey = mediaCacheKey(media.recordName)
                        val existing = _cachedMediaPaths.value[mKey]?.let(::File)
                            ?.takeIf { it.exists() && it.length() > 0L }
                        val file = existing ?: repository.downloadMediaToCache(media, extensionHint = att.uti)
                            .getOrNull()
                            ?.also { downloaded ->
                                _cachedMediaPaths.update { it + (mKey to downloaded.absolutePath) }
                            }
                        if (file != null && file.exists() && file.length() > 0L) {
                            resolvedFiles[att.recordName] = file
                        }
                    }
                }
                NotesExportHelper.exportToPdfFile(
                    context = getApplication(),
                    note = bundle.note,
                    document = doc,
                    attachmentsById = bundle.attachmentsById,
                    attachments = bundle.attachments,
                    mediaById = bundle.mediaById,
                    inlineById = bundle.inlineById,
                    resolveImageFile = { att, _ -> resolvedFiles[att.recordName] },
                )
            }.onFailure {
                if (it is CancellationException) throw it
            }
        }

    override fun onCleared() {
        super.onCleared()
        audioProgressJob?.cancel()
        val p = exoPlayer
        exoPlayer = null
        if (p != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                p.release()
            } else {
                Handler(Looper.getMainLooper()).post { p.release() }
            }
        }
    }
}
