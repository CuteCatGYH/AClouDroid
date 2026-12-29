package app.acloudroid.qwq.di

import android.content.Context
import app.acloudroid.qwq.data.lock.DataMutationLock
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.feature.drive.data.DriveDatabase
import app.acloudroid.qwq.feature.drive.data.DriveRepository
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.photos.data.MonthScanEngine
import app.acloudroid.qwq.feature.photos.data.PhotoDatabase
import app.acloudroid.qwq.feature.photos.data.PhotoRepository

/**
 * Single owner of app-scoped dependencies.
 *
 * This is deliberately hand-written rather than Hilt: the graph is tiny, and an explicit
 * container keeps the wiring readable while the app grows from one feature (photos) to many
 * (photos / drive / notes). Adding a feature means adding a field here — not cloning another
 * `getInstance()` singleton template.
 *
 * [SessionManager] lives here on purpose: cookies, dsid and the session generation counter are
 * shared by every iCloud feature, not just photos.
 */
class AppContainer(private val appContext: Context) {

    val sessionManager: SessionManager by lazy {
        SessionManager(appContext)
    }

    /**
     * User preferences.
     *
     * Lives here (not in a feature package) because settings are app-wide: the periodic scan
     * scheduler, the settings screen, and any future feature all read the same instance.
     */
    val appSettings: AppSettings by lazy {
        AppSettings(appContext)
    }

    /** App-wide Gmail-style Undo banner controller anchored above the bottom navigation bar. */
    val undoBannerController: app.acloudroid.qwq.ui.design.AppUndoBannerController by lazy {
        app.acloudroid.qwq.ui.design.AppUndoBannerController()
    }

    /** App context, for the schedulers that need it without holding an Activity. */
    val context: Context get() = appContext

    /**
     * The one lock every data-mutating background path takes — photos and drive alike.
     *
     * App-scoped on purpose: two feature-local locks would each look correct and still let a
     * photo reconcile and a drive upload interleave against the same iCloud account
     * (AGENTS §12, "上传任务必须共用这把，不得另起").
     */
    val dataMutationLock: DataMutationLock by lazy {
        DataMutationLock()
    }

    val photoDatabase: PhotoDatabase by lazy {
        PhotoDatabase.getInstance(appContext)
    }

    val nativeUploadRepository: app.acloudroid.qwq.feature.photos.data.NativeUploadRepository by lazy {
        app.acloudroid.qwq.feature.photos.data.NativeUploadRepository(sessionManager)
    }

    val storageRepository: app.acloudroid.qwq.feature.storage.data.ICloudStorageRepository by lazy {
        app.acloudroid.qwq.feature.storage.data.ICloudStorageRepository(sessionManager)
    }

    val photoRepository: PhotoRepository by lazy {
        PhotoRepository(photoDatabase, sessionManager, appSettings, appContext, dataMutationLock, nativeUploadRepository)
    }

    /**
     * Walks the whole library into month sections (P2-016).
     *
     * App-scoped rather than ViewModel-scoped on purpose: the scan must keep running when the
     * screen goes away, and it is driven from both the UI (`viewModelScope`) and
     * `MonthScanWorker`. Both paths contend on the same instance, which serialises them.
     */
    val monthScanEngine: MonthScanEngine by lazy {
        MonthScanEngine(photoDatabase, photoRepository, appSettings)
    }

    val localAlbumRepository: app.acloudroid.qwq.feature.local.data.LocalAlbumRepository by lazy {
        app.acloudroid.qwq.feature.local.data.LocalAlbumRepository(appContext)
    }

    val driveDatabase: DriveDatabase by lazy {
        DriveDatabase.getInstance(appContext)
    }

    val driveRepository: DriveRepository by lazy {
        DriveRepository(driveDatabase, sessionManager, dataMutationLock, appContext, nativeUploadRepository)
    }

    val notesDatabase: app.acloudroid.qwq.feature.notes.data.NotesDatabase by lazy {
        app.acloudroid.qwq.feature.notes.data.NotesDatabase.build(appContext)
    }

    val notesMediaCache: app.acloudroid.qwq.feature.notes.data.NotesMediaCache by lazy {
        app.acloudroid.qwq.feature.notes.data.NotesMediaCache(appContext)
    }

    val notesRepository: app.acloudroid.qwq.feature.notes.data.NotesRepository by lazy {
        app.acloudroid.qwq.feature.notes.data.NotesRepository(
            appContext = appContext,
            db = notesDatabase,
            mediaCache = notesMediaCache,
            sessionManager = sessionManager,
            // Notes uses an isolated Room DB (`icloud_notes.db`), so it must not block behind a
            // long-running Drive folder walk while still serializing its own writes & logout wipe.
            dataMutationLock = DataMutationLock(),
        )
    }

    val remindersDatabase: app.acloudroid.qwq.feature.reminders.data.RemindersDatabase by lazy {
        app.acloudroid.qwq.feature.reminders.data.RemindersDatabase.build(appContext)
    }

    val remindersRepository: app.acloudroid.qwq.feature.reminders.data.RemindersRepository by lazy {
        app.acloudroid.qwq.feature.reminders.data.RemindersRepository(
            appContext = appContext,
            db = remindersDatabase,
            sessionManager = sessionManager,
            dataMutationLock = DataMutationLock(),
        )
    }

    val calendarSyncRepository: app.acloudroid.qwq.feature.calendar.data.CalendarSyncRepository by lazy {
        app.acloudroid.qwq.feature.calendar.data.CalendarSyncRepository(
            appContext = appContext,
            sessionManager = sessionManager,
            appSettings = appSettings,
        )
    }

    val contactsSyncRepository: app.acloudroid.qwq.feature.contacts.data.ContactsSyncRepository by lazy {
        app.acloudroid.qwq.feature.contacts.data.ContactsSyncRepository(
            appContext = appContext,
            sessionManager = sessionManager,
            appSettings = appSettings,
        )
    }

    val updateRepository: app.acloudroid.qwq.feature.update.data.UpdateRepository by lazy {
        app.acloudroid.qwq.feature.update.data.UpdateRepository(appSettings, appContext)
    }

    val aiPhotoCoordinator: app.acloudroid.qwq.feature.photos.ai.work.AiPhotoCoordinator by lazy {
        app.acloudroid.qwq.feature.photos.ai.work.AiPhotoCoordinator(
            context = appContext,
            database = photoDatabase,
            photoRepository = photoRepository,
            sessionManager = sessionManager,
            appSettings = appSettings
        )
    }

    val batchDownloadManager: app.acloudroid.qwq.feature.photos.data.BatchDownloadManager by lazy {
        app.acloudroid.qwq.feature.photos.data.BatchDownloadManager(
            appContext,
            photoDatabase.batchDownloadDao(),
            photoDatabase.photoDao()
        )
    }

    // Future features plug in here:
    // val notesRepository: NotesRepository by lazy { NotesRepository(...) }
}
