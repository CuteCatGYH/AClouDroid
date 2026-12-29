package app.acloudroid.qwq.data.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.core.content.edit
import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.theme.AppColorPalette
import app.acloudroid.qwq.ui.theme.ThemeMode
import app.acloudroid.qwq.ui.theme.UiStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * View layout modes for the photo gallery.
 */
enum class GalleryViewMode(@StringRes val labelRes: Int) {
    DAY(R.string.enum_unit_day),
    MONTH(R.string.enum_unit_month)
}

/**
 * View display modes for iCloud Drive items.
 */
enum class DriveDisplayMode(@StringRes val labelRes: Int) {
    LIST(R.string.enum_view_list),
    GRID(R.string.enum_view_grid)
}

/**
 * Sorting field options for iCloud Drive items.
 */
enum class DriveSortField(@StringRes val labelRes: Int) {
    NAME(R.string.enum_sort_name),
    DATE_MODIFIED(R.string.enum_sort_date),
    SIZE(R.string.enum_sort_size),
    TYPE(R.string.enum_sort_type)
}

/**
 * Sorting direction for iCloud Drive items.
 */
enum class DriveSortOrder(@StringRes val labelRes: Int) {
    ASCENDING(R.string.enum_order_asc),
    DESCENDING(R.string.enum_order_desc)
}

/**
 * Schedule for the periodic full-library reconciliation walk.
 */
enum class ScanFrequency(@StringRes val labelRes: Int) {
    OFF(R.string.enum_freq_off),
    DAILY(R.string.enum_freq_daily),
    WEEKLY(R.string.enum_freq_weekly),
    MONTHLY(R.string.enum_freq_monthly),
    CUSTOM(R.string.enum_freq_custom)
}

/**
 * Policy for mapping CloudKit Reminder priority (High=1, Medium=5, Low=9, None=0)
 * to Android Strong Alarm mode when a reminder does not have an explicit per-item override.
 */
enum class RemindersPriorityAlarmBinding(@StringRes val labelRes: Int) {
    OFF(R.string.settings_reminders_priority_binding_off),
    HIGH_ONLY(R.string.settings_reminders_priority_binding_high),
    MEDIUM_AND_HIGH(R.string.settings_reminders_priority_binding_med_high)
}

/**
 * Download packaging format for converting iCloud Live Photos into local single-file dynamic photos.
 */
enum class LivePhotoDownloadFormat(@StringRes val labelRes: Int) {
    AUTO(R.string.enum_live_photo_format_auto),
    UNIVERSAL(R.string.enum_live_photo_format_universal),
    XIAOMI_NATIVE(R.string.enum_live_photo_format_xiaomi)
}

/** Minimum number of geotagged photos before GPS distribution participates in AUTO map selection. */
const val MIN_GEO_PHOTOS_FOR_AUTO_MAP = 5

/**
 * User preference for selecting the Photo Map base tile provider.
 */
enum class MapTileProviderPreference(@StringRes val labelRes: Int) {
    AUTO(R.string.enum_map_provider_auto),
    AMAP(R.string.enum_map_provider_amap),
    OPENSTREETMAP(R.string.enum_map_provider_osm),
    OPENTOPOMAP(R.string.enum_map_provider_opentopomap)
}

/**
 * Concrete map tile provider resolved from [MapTileProviderPreference].
 *
 * Coordinate systems match each provider's actual tiles:
 * - [AMAP] uses GCJ-02 in China mainland (requires WGS-84 → GCJ-02 offset).
 * - [OPENSTREETMAP] and [OPENTOPOMAP] (plus EOX Sentinel-2 satellite) use WGS-84 globally.
 */
enum class ResolvedMapProvider(
    val usesGcj02: Boolean,
    val nativeDarkTiles: Boolean,
    @StringRes val labelRes: Int,
    val attributionText: String
) {
    AMAP(
        usesGcj02 = true,
        nativeDarkTiles = false,
        labelRes = R.string.enum_map_provider_amap,
        attributionText = "© 高德地图"
    ),
    OPENSTREETMAP(
        usesGcj02 = false,
        nativeDarkTiles = false,
        labelRes = R.string.enum_map_provider_osm,
        attributionText = "© OpenStreetMap · EOX"
    ),
    OPENTOPOMAP(
        usesGcj02 = false,
        nativeDarkTiles = false,
        labelRes = R.string.enum_map_provider_opentopomap,
        attributionText = "© OpenTopoMap · EOX"
    )
}

fun resolveMapProvider(
    preference: MapTileProviderPreference,
    isChinaMainlandAccount: Boolean,
    locale: java.util.Locale = java.util.Locale.getDefault(),
    chinaMainlandPhotoRatio: Float? = null
): ResolvedMapProvider = when (preference) {
    MapTileProviderPreference.AMAP -> ResolvedMapProvider.AMAP
    MapTileProviderPreference.OPENSTREETMAP -> ResolvedMapProvider.OPENSTREETMAP
    MapTileProviderPreference.OPENTOPOMAP -> ResolvedMapProvider.OPENTOPOMAP
    MapTileProviderPreference.AUTO -> {
        var chinaScore = 0
        // Signal 1: iCloud account region (strong China indicator; weak global because mainland users often use US/HK/JP Apple IDs)
        chinaScore += if (isChinaMainlandAccount) 3 else -1
        // Signal 2: Device / app language
        val lang = locale.language.lowercase(java.util.Locale.ROOT)
        val country = locale.country.uppercase(java.util.Locale.ROOT)
        val script = locale.script.lowercase(java.util.Locale.ROOT)
        val isSimplifiedChina = lang == "zh" && (
            country == "CN" ||
                (script == "hans" && country != "TW" && country != "HK" && country != "MO") ||
                (country.isEmpty() && script.isEmpty())
            )
        chinaScore += if (isSimplifiedChina) 2 else -1
        // Signal 3: Photo GPS distribution (only when enough geotagged photos exist)
        if (chinaMainlandPhotoRatio != null) {
            chinaScore += when {
                chinaMainlandPhotoRatio >= 0.60f -> 3
                chinaMainlandPhotoRatio <= 0.25f -> -2
                else -> 0
            }
        }
        if (chinaScore > 0) ResolvedMapProvider.AMAP else ResolvedMapProvider.OPENSTREETMAP
    }
}

enum class AiModelMirror(val baseUrl: String, @StringRes val labelRes: Int) {
    HF_MIRROR("https://hf-mirror.com", R.string.enum_ai_mirror_cn),
    HUGGINGFACE("https://huggingface.co", R.string.enum_ai_mirror_hf),
    CUSTOM("", R.string.enum_ai_mirror_custom)
}

/**
 * Vision accuracy tier controlling face detector, face recognizer, and pet detector models.
 */
enum class AiVisionTier(val humanModelVer: Int, @StringRes val labelRes: Int) {
    LIGHTWEIGHT(1, R.string.enum_ai_tier_lightweight),
    BALANCED(2, R.string.enum_ai_tier_balanced),
    FLAGSHIP(3, R.string.enum_ai_tier_flagship)
}

/**
 * App-wide user preferences.
 */
class AppSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------------------------------
    // Appearance & Theme
    // ---------------------------------------------------------------------------------------

    private val _uiStyle = MutableStateFlow(
        UiStyle.fromStorageKey(prefs.getString(KEY_UI_STYLE, null))
    )
    val uiStyle: StateFlow<UiStyle> = _uiStyle.asStateFlow()

    fun setUiStyle(value: UiStyle) {
        val effective = if (value.isSelectable) value else UiStyle.MATERIAL
        prefs.edit { putString(KEY_UI_STYLE, effective.storageKey) }
        _uiStyle.value = effective
    }

    private val _themeMode = MutableStateFlow(
        ThemeMode.entries
            .firstOrNull { it.name == prefs.getString(KEY_THEME_MODE, null) }
            ?: ThemeMode.SYSTEM
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(value: ThemeMode) {
        prefs.edit { putString(KEY_THEME_MODE, value.name) }
        _themeMode.value = value
    }

    private val _useDynamicColor = MutableStateFlow(
        prefs.getBoolean(KEY_USE_DYNAMIC_COLOR, true)
    )
    val useDynamicColor: StateFlow<Boolean> = _useDynamicColor.asStateFlow()

    fun setUseDynamicColor(value: Boolean) {
        prefs.edit { putBoolean(KEY_USE_DYNAMIC_COLOR, value) }
        _useDynamicColor.value = value
    }

    private val _colorPalette = MutableStateFlow(
        AppColorPalette.fromStorageKey(prefs.getString(KEY_COLOR_PALETTE, null))
    )
    val colorPalette: StateFlow<AppColorPalette> = _colorPalette.asStateFlow()

    fun setColorPalette(value: AppColorPalette) {
        prefs.edit { putString(KEY_COLOR_PALETTE, value.storageKey) }
        _colorPalette.value = value
    }

    private val _customThemeColor = MutableStateFlow(
        AppColorPalette.normalizeOpaqueArgb(
            prefs.getInt(KEY_CUSTOM_THEME_COLOR, AppColorPalette.DEFAULT_CUSTOM_SEED_ARGB)
        )
    )
    val customThemeColor: StateFlow<Int> = _customThemeColor.asStateFlow()

    fun setCustomThemeColor(argb: Int) {
        val opaque = AppColorPalette.normalizeOpaqueArgb(argb)
        prefs.edit { putInt(KEY_CUSTOM_THEME_COLOR, opaque) }
        _customThemeColor.value = opaque
    }

    /**
     * Ephemeral in-memory preview override used while the user edits a custom color in Settings.
     * Never persisted to SharedPreferences; cleared automatically when the dialog dismisses.
     */
    private val _customThemeColorPreview = MutableStateFlow<Int?>(null)
    val customThemeColorPreview: StateFlow<Int?> = _customThemeColorPreview.asStateFlow()

    fun setCustomThemeColorPreview(argb: Int?) {
        _customThemeColorPreview.value = argb?.let { AppColorPalette.normalizeOpaqueArgb(it) }
    }

    private val _miuixBlurEnabled = MutableStateFlow(
        prefs.getBoolean(
            KEY_MIUIX_BLUR_ENABLED,
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
        ) && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
    )
    val miuixBlurEnabled: StateFlow<Boolean> = _miuixBlurEnabled.asStateFlow()

    fun setMiuixBlurEnabled(value: Boolean) {
        val supported = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
        val effective = value && supported
        prefs.edit {
            putBoolean(KEY_MIUIX_BLUR_ENABLED, effective)
            if (!effective) {
                putBoolean(KEY_MIUIX_FLOATING_NAV_BAR, false)
            }
        }
        _miuixBlurEnabled.value = effective
        if (!effective && _miuixFloatingNavBar.value) {
            _miuixFloatingNavBar.value = false
        }
    }

    private val _miuixFloatingNavBar = MutableStateFlow(
        _miuixBlurEnabled.value && prefs.getBoolean(KEY_MIUIX_FLOATING_NAV_BAR, true)
    )
    val miuixFloatingNavBar: StateFlow<Boolean> = _miuixFloatingNavBar.asStateFlow()

    fun setMiuixFloatingNavBar(value: Boolean) {
        val effective = value && _miuixBlurEnabled.value
        prefs.edit { putBoolean(KEY_MIUIX_FLOATING_NAV_BAR, effective) }
        _miuixFloatingNavBar.value = effective
    }

    private val _miuixTiltHighlight = MutableStateFlow(
        prefs.getBoolean(KEY_MIUIX_TILT_HIGHLIGHT, false)
    )
    val miuixTiltHighlight: StateFlow<Boolean> = _miuixTiltHighlight.asStateFlow()

    fun setMiuixTiltHighlight(value: Boolean) {
        prefs.edit { putBoolean(KEY_MIUIX_TILT_HIGHLIGHT, value) }
        _miuixTiltHighlight.value = value
    }

    private val _showAccountAvatar = MutableStateFlow(
        prefs.getBoolean(KEY_SHOW_ACCOUNT_AVATAR, true)
    )
    val showAccountAvatar: StateFlow<Boolean> = _showAccountAvatar.asStateFlow()

    fun setShowAccountAvatar(value: Boolean) {
        prefs.edit { putBoolean(KEY_SHOW_ACCOUNT_AVATAR, value) }
        _showAccountAvatar.value = value
    }

    private val _dynamicIconBackground = MutableStateFlow(
        prefs.getBoolean(KEY_DYNAMIC_ICON_BACKGROUND, false)
    )
    val dynamicIconBackground: StateFlow<Boolean> = _dynamicIconBackground.asStateFlow()

    fun setDynamicIconBackground(value: Boolean) {
        prefs.edit { putBoolean(KEY_DYNAMIC_ICON_BACKGROUND, value) }
        _dynamicIconBackground.value = value
    }

    private val _memoryWebHintDismissed = MutableStateFlow(
        prefs.getBoolean(KEY_MEMORY_WEB_HINT_DISMISSED, false)
    )
    val memoryWebHintDismissed: StateFlow<Boolean> = _memoryWebHintDismissed.asStateFlow()

    fun dismissMemoryWebHint() {
        prefs.edit { putBoolean(KEY_MEMORY_WEB_HINT_DISMISSED, true) }
        _memoryWebHintDismissed.value = true
    }

    fun getPickerCollectionRevision(): Long =
        prefs.getLong(KEY_PICKER_COLLECTION_REVISION, 0L)

    @Synchronized
    fun bumpPickerCollectionRevision(): Long {
        val next = prefs.getLong(KEY_PICKER_COLLECTION_REVISION, 0L) + 1L
        prefs.edit { putLong(KEY_PICKER_COLLECTION_REVISION, next) }
        return next
    }

    // ---------------------------------------------------------------------------------------
    // Language
    // ---------------------------------------------------------------------------------------

    private val _appLanguage = MutableStateFlow(AppLanguage.current())
    val appLanguage: StateFlow<AppLanguage> = _appLanguage.asStateFlow()

    fun setAppLanguage(value: AppLanguage) {
        AppLanguage.applyLanguage(value)
        _appLanguage.value = value
    }

    fun syncAppLanguageFromSystem() {
        _appLanguage.value = AppLanguage.current()
    }

    // ---------------------------------------------------------------------------------------
    // Gallery View Mode (Day / Month)
    // ---------------------------------------------------------------------------------------

    private val _galleryViewMode = MutableStateFlow(
        GalleryViewMode.entries
            .firstOrNull { it.name == prefs.getString(KEY_GALLERY_VIEW_MODE, null) }
            ?: GalleryViewMode.DAY
    )
    val galleryViewMode: StateFlow<GalleryViewMode> = _galleryViewMode.asStateFlow()

    fun setGalleryViewMode(value: GalleryViewMode) {
        prefs.edit { putString(KEY_GALLERY_VIEW_MODE, value.name) }
        _galleryViewMode.value = value
    }

    // ---------------------------------------------------------------------------------------
    // Photo Grid Columns (Day & Month view column count)
    // ---------------------------------------------------------------------------------------

    private val _dayGridColumns = MutableStateFlow(
        prefs.getInt(KEY_DAY_GRID_COLUMNS, 0)
    )
    val dayGridColumns: StateFlow<Int> = _dayGridColumns.asStateFlow()

    fun setDayGridColumns(value: Int) {
        prefs.edit { putInt(KEY_DAY_GRID_COLUMNS, value) }
        _dayGridColumns.value = value
    }

    private val _monthGridColumns = MutableStateFlow(
        prefs.getInt(KEY_MONTH_GRID_COLUMNS, 0)
    )
    val monthGridColumns: StateFlow<Int> = _monthGridColumns.asStateFlow()

    fun setMonthGridColumns(value: Int) {
        prefs.edit { putInt(KEY_MONTH_GRID_COLUMNS, value) }
        _monthGridColumns.value = value
    }

    private val _driveGridColumns = MutableStateFlow(
        prefs.getInt(KEY_DRIVE_GRID_COLUMNS, 0)
    )
    val driveGridColumns: StateFlow<Int> = _driveGridColumns.asStateFlow()

    fun setDriveGridColumns(value: Int) {
        prefs.edit { putInt(KEY_DRIVE_GRID_COLUMNS, value) }
        _driveGridColumns.value = value
    }

    // ---------------------------------------------------------------------------------------
    // Periodic full scan
    // ---------------------------------------------------------------------------------------

    private val _scanFrequency = MutableStateFlow(
        ScanFrequency.entries
            .firstOrNull { it.name == prefs.getString(KEY_SCAN_FREQUENCY, null) }
            ?: ScanFrequency.OFF
    )
    val scanFrequency: StateFlow<ScanFrequency> = _scanFrequency.asStateFlow()

    fun setScanFrequency(value: ScanFrequency) {
        prefs.edit { putString(KEY_SCAN_FREQUENCY, value.name) }
        _scanFrequency.value = value
    }

    private val _customIntervalDays = MutableStateFlow(
        prefs.getInt(KEY_CUSTOM_INTERVAL_DAYS, DEFAULT_CUSTOM_DAYS).coerceIn(MIN_CUSTOM_DAYS, MAX_CUSTOM_DAYS)
    )
    val customIntervalDays: StateFlow<Int> = _customIntervalDays.asStateFlow()

    fun setCustomIntervalDays(value: Int) {
        val clamped = value.coerceIn(MIN_CUSTOM_DAYS, MAX_CUSTOM_DAYS)
        prefs.edit { putInt(KEY_CUSTOM_INTERVAL_DAYS, clamped) }
        _customIntervalDays.value = clamped
    }

    // ---------------------------------------------------------------------------------------
    // Month cover previews (jump panel)
    // ---------------------------------------------------------------------------------------

    private val _monthCoverEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_MONTH_COVER_ENABLED, true)
    )
    val monthCoverEnabled: StateFlow<Boolean> = _monthCoverEnabled.asStateFlow()

    fun setMonthCoverEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_MONTH_COVER_ENABLED, value) }
        _monthCoverEnabled.value = value
    }

    // ---------------------------------------------------------------------------------------
    // Live Photo download format (Universal Motion Photo vs Xiaomi Dynamic Photo)
    // ---------------------------------------------------------------------------------------

    private val _livePhotoDownloadFormat = MutableStateFlow(
        LivePhotoDownloadFormat.entries
            .firstOrNull { it.name == prefs.getString(KEY_LIVE_PHOTO_DOWNLOAD_FORMAT, null) }
            ?: LivePhotoDownloadFormat.AUTO
    )
    val livePhotoDownloadFormat: StateFlow<LivePhotoDownloadFormat> = _livePhotoDownloadFormat.asStateFlow()

    fun setLivePhotoDownloadFormat(value: LivePhotoDownloadFormat) {
        prefs.edit { putString(KEY_LIVE_PHOTO_DOWNLOAD_FORMAT, value.name) }
        _livePhotoDownloadFormat.value = value
    }

    // ---------------------------------------------------------------------------------------
    // Photo Map tile provider
    // ---------------------------------------------------------------------------------------

    private val _mapTileProvider = MutableStateFlow(
        MapTileProviderPreference.entries
            .firstOrNull { it.name == prefs.getString(KEY_MAP_TILE_PROVIDER, null) }
            ?: MapTileProviderPreference.AUTO
    )
    val mapTileProvider: StateFlow<MapTileProviderPreference> = _mapTileProvider.asStateFlow()

    fun setMapTileProvider(value: MapTileProviderPreference) {
        prefs.edit { putString(KEY_MAP_TILE_PROVIDER, value.name) }
        _mapTileProvider.value = value
    }

    // ---------------------------------------------------------------------------------------
    // Bottom Navigation Bar Items
    // ---------------------------------------------------------------------------------------

    private val _navBarDestinations = MutableStateFlow(
        (prefs.getStringSet(KEY_NAV_BAR_DESTINATIONS, null)?.mapNotNull { name ->
            app.acloudroid.qwq.ui.navigation.AppDestination.entries.find { it.name == name }
        }?.toSet() ?: (app.acloudroid.qwq.ui.navigation.AppDestination.entries.toSet() - app.acloudroid.qwq.ui.navigation.AppDestination.FindMy)) +
            app.acloudroid.qwq.ui.navigation.AppDestination.Photos
    )
    val navBarDestinations: StateFlow<Set<app.acloudroid.qwq.ui.navigation.AppDestination>> = _navBarDestinations.asStateFlow()

    fun setNavBarDestinations(destinations: Set<app.acloudroid.qwq.ui.navigation.AppDestination>) {
        // Photos hosts the Account & Settings entry point, so it must always stay enabled.
        val normalized = destinations + app.acloudroid.qwq.ui.navigation.AppDestination.Photos
        prefs.edit { putStringSet(KEY_NAV_BAR_DESTINATIONS, normalized.map { it.name }.toSet()) }
        _navBarDestinations.value = normalized
    }

    // ---------------------------------------------------------------------------------------
    // Automatic Photo Backup Preferences
    // ---------------------------------------------------------------------------------------

    private val _enabledBackupBucketIds = MutableStateFlow(
        prefs.getStringSet(KEY_ENABLED_BACKUP_BUCKET_IDS, emptySet())?.toSet() ?: emptySet()
    )
    val enabledBackupBucketIds: StateFlow<Set<String>> = _enabledBackupBucketIds.asStateFlow()

    fun toggleBackupBucketId(bucketId: String, enabled: Boolean) {
        val current = _enabledBackupBucketIds.value.toMutableSet()
        if (enabled) current.add(bucketId) else current.remove(bucketId)
        prefs.edit { putStringSet(KEY_ENABLED_BACKUP_BUCKET_IDS, current) }
        _enabledBackupBucketIds.value = current
    }

    fun clearEnabledBackupBuckets() {
        prefs.edit {
            remove(KEY_ENABLED_BACKUP_BUCKET_IDS)
            remove(KEY_SCREENSHOT_SUBTYPE_MIGRATION_VERSION)
        }
        _enabledBackupBucketIds.value = emptySet()
    }

    /**
     * Persisted version of the one-time background migration that backfills `assetSubtypeV2 = 3`
     * for screenshots uploaded by this app prior to ISS-103.
     */
    var screenshotSubtypeMigrationVersion: Int
        get() = prefs.getInt(KEY_SCREENSHOT_SUBTYPE_MIGRATION_VERSION, 0)
        set(value) {
            prefs.edit { putInt(KEY_SCREENSHOT_SUBTYPE_MIGRATION_VERSION, value) }
        }

    fun markScreenshotSubtypeMigrationDone(version: Int = CURRENT_SCREENSHOT_SUBTYPE_MIGRATION_VERSION) {
        screenshotSubtypeMigrationVersion = version
    }

    private val _allowCellularUpload = MutableStateFlow(
        prefs.getBoolean(KEY_ALLOW_CELLULAR_UPLOAD, false)
    )
    val allowCellularUpload: StateFlow<Boolean> = _allowCellularUpload.asStateFlow()

    fun setAllowCellularUpload(value: Boolean) {
        prefs.edit { putBoolean(KEY_ALLOW_CELLULAR_UPLOAD, value) }
        _allowCellularUpload.value = value
    }

    private val _requireCharging = MutableStateFlow(
        prefs.getBoolean(KEY_REQUIRE_CHARGING, false)
    )
    val requireCharging: StateFlow<Boolean> = _requireCharging.asStateFlow()

    fun setRequireCharging(value: Boolean) {
        prefs.edit { putBoolean(KEY_REQUIRE_CHARGING, value) }
        _requireCharging.value = value
    }

    private val _requireBatteryNotLow = MutableStateFlow(
        prefs.getBoolean(KEY_REQUIRE_BATTERY_NOT_LOW, true)
    )
    val requireBatteryNotLow: StateFlow<Boolean> = _requireBatteryNotLow.asStateFlow()

    fun setRequireBatteryNotLow(value: Boolean) {
        prefs.edit { putBoolean(KEY_REQUIRE_BATTERY_NOT_LOW, value) }
        _requireBatteryNotLow.value = value
    }

    private val _maxConcurrentUploads = MutableStateFlow(
        prefs.getInt(KEY_MAX_CONCURRENT_UPLOADS, 2).coerceIn(1, 3)
    )
    val maxConcurrentUploads: StateFlow<Int> = _maxConcurrentUploads.asStateFlow()

    fun setMaxConcurrentUploads(value: Int) {
        val clamped = value.coerceIn(1, 3)
        prefs.edit { putInt(KEY_MAX_CONCURRENT_UPLOADS, clamped) }
        _maxConcurrentUploads.value = value
    }

    private val _showBackupNotification = MutableStateFlow(
        prefs.getBoolean(KEY_SHOW_BACKUP_NOTIFICATION, true)
    )
    val showBackupNotification: StateFlow<Boolean> = _showBackupNotification.asStateFlow()

    fun setShowBackupNotification(value: Boolean) {
        prefs.edit { putBoolean(KEY_SHOW_BACKUP_NOTIFICATION, value) }
        _showBackupNotification.value = value
    }

    private val _forceUploadUntilTimestamp = MutableStateFlow(
        prefs.getLong(KEY_FORCE_UPLOAD_UNTIL, 0L)
    )
    val forceUploadUntilTimestamp: StateFlow<Long> = _forceUploadUntilTimestamp.asStateFlow()

    fun enableForceUploadForOneHour() {
        val until = System.currentTimeMillis() + 3600_000L
        prefs.edit { putLong(KEY_FORCE_UPLOAD_UNTIL, until) }
        _forceUploadUntilTimestamp.value = until
    }

    fun isForceUploadActive(): Boolean {
        return _forceUploadUntilTimestamp.value > System.currentTimeMillis()
    }

    private val _periodicBackupInterval = MutableStateFlow(
        prefs.getLong(KEY_PERIODIC_BACKUP_INTERVAL, 0L).coerceAtLeast(0L)
    )
    val periodicBackupInterval: StateFlow<Long> = _periodicBackupInterval.asStateFlow()

    fun setPeriodicBackupInterval(minutes: Long) {
        val clamped = minutes.coerceAtLeast(0L)
        prefs.edit { putLong(KEY_PERIODIC_BACKUP_INTERVAL, clamped) }
        _periodicBackupInterval.value = clamped
    }

    private val _keepBackgroundAlive = MutableStateFlow(
        prefs.getBoolean(KEY_KEEP_BACKGROUND_ALIVE, false)
    )
    val keepBackgroundAlive: StateFlow<Boolean> = _keepBackgroundAlive.asStateFlow()

    fun setKeepBackgroundAlive(value: Boolean) {
        prefs.edit { putBoolean(KEY_KEEP_BACKGROUND_ALIVE, value) }
        _keepBackgroundAlive.value = value
    }

    // ---------------------------------------------------------------------------------------
    // iCloud Drive Display & Sorting Preferences
    // ---------------------------------------------------------------------------------------

    private val _driveDisplayMode = MutableStateFlow(
        DriveDisplayMode.entries
            .firstOrNull { it.name == prefs.getString(KEY_DRIVE_DISPLAY_MODE, null) }
            ?: DriveDisplayMode.LIST
    )
    val driveDisplayMode: StateFlow<DriveDisplayMode> = _driveDisplayMode.asStateFlow()

    fun setDriveDisplayMode(value: DriveDisplayMode) {
        prefs.edit { putString(KEY_DRIVE_DISPLAY_MODE, value.name) }
        _driveDisplayMode.value = value
    }

    private val _driveSortField = MutableStateFlow(
        DriveSortField.entries
            .firstOrNull { it.name == prefs.getString(KEY_DRIVE_SORT_FIELD, null) }
            ?: DriveSortField.NAME
    )
    val driveSortField: StateFlow<DriveSortField> = _driveSortField.asStateFlow()

    fun setDriveSortField(value: DriveSortField) {
        prefs.edit { putString(KEY_DRIVE_SORT_FIELD, value.name) }
        _driveSortField.value = value
    }

    private val _driveSortOrder = MutableStateFlow(
        DriveSortOrder.entries
            .firstOrNull { it.name == prefs.getString(KEY_DRIVE_SORT_ORDER, null) }
            ?: DriveSortOrder.ASCENDING
    )
    val driveSortOrder: StateFlow<DriveSortOrder> = _driveSortOrder.asStateFlow()

    fun setDriveSortOrder(value: DriveSortOrder) {
        prefs.edit { putString(KEY_DRIVE_SORT_ORDER, value.name) }
        _driveSortOrder.value = value
    }

    // ---------------------------------------------------------------------------------------
    // Reminders Alarm & Background Sync
    // ---------------------------------------------------------------------------------------

    private val _remindersDefaultStrongAlarm = MutableStateFlow(
        prefs.getBoolean(KEY_REMINDERS_DEFAULT_STRONG_ALARM, false)
    )
    val remindersDefaultStrongAlarm: StateFlow<Boolean> = _remindersDefaultStrongAlarm.asStateFlow()

    fun setRemindersDefaultStrongAlarm(value: Boolean) {
        prefs.edit { putBoolean(KEY_REMINDERS_DEFAULT_STRONG_ALARM, value) }
        _remindersDefaultStrongAlarm.value = value
    }

    private val _remindersPriorityAlarmBinding = MutableStateFlow(
        RemindersPriorityAlarmBinding.entries
            .firstOrNull { it.name == prefs.getString(KEY_REMINDERS_PRIORITY_ALARM_BINDING, null) }
            ?: RemindersPriorityAlarmBinding.OFF
    )
    val remindersPriorityAlarmBinding: StateFlow<RemindersPriorityAlarmBinding> =
        _remindersPriorityAlarmBinding.asStateFlow()

    fun setRemindersPriorityAlarmBinding(value: RemindersPriorityAlarmBinding) {
        prefs.edit { putString(KEY_REMINDERS_PRIORITY_ALARM_BINDING, value.name) }
        _remindersPriorityAlarmBinding.value = value
    }

    private val _remindersAllDayHour = MutableStateFlow(
        prefs.getInt(KEY_REMINDERS_ALL_DAY_HOUR, 9).coerceIn(0, 23)
    )
    val remindersAllDayHour: StateFlow<Int> = _remindersAllDayHour.asStateFlow()

    private val _remindersAllDayMinute = MutableStateFlow(
        prefs.getInt(KEY_REMINDERS_ALL_DAY_MINUTE, 0).coerceIn(0, 59)
    )
    val remindersAllDayMinute: StateFlow<Int> = _remindersAllDayMinute.asStateFlow()

    fun setRemindersAllDayTime(hour: Int, minute: Int) {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        prefs.edit {
            putInt(KEY_REMINDERS_ALL_DAY_HOUR, h)
            putInt(KEY_REMINDERS_ALL_DAY_MINUTE, m)
        }
        _remindersAllDayHour.value = h
        _remindersAllDayMinute.value = m
    }

    /**
     * Periodic background sync interval in minutes for Reminders (0 = off).
     * When [keepBackgroundAlive] is ON, KeepAliveBackupService runs the sync loop at this interval.
     * When [keepBackgroundAlive] is OFF, WorkManager runs at max(15, interval) minutes.
     */
    private val _remindersSyncIntervalMinutes = MutableStateFlow(
        prefs.getLong(KEY_REMINDERS_SYNC_INTERVAL_MINUTES, 30L)
    )
    val remindersSyncIntervalMinutes: StateFlow<Long> = _remindersSyncIntervalMinutes.asStateFlow()

    fun setRemindersSyncIntervalMinutes(minutes: Long) {
        val clamped = minutes.coerceAtLeast(0L)
        prefs.edit { putLong(KEY_REMINDERS_SYNC_INTERVAL_MINUTES, clamped) }
        _remindersSyncIntervalMinutes.value = clamped
    }

    // ---------------------------------------------------------------------------------------
    // System Calendar Sync (AccountManager + SyncAdapter + CalendarContract)
    // ---------------------------------------------------------------------------------------

    private val _calendarSyncEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_CALENDAR_SYNC_ENABLED, false)
    )
    val calendarSyncEnabled: StateFlow<Boolean> = _calendarSyncEnabled.asStateFlow()

    fun setCalendarSyncEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_CALENDAR_SYNC_ENABLED, value) }
        _calendarSyncEnabled.value = value
    }

    private val _calendarSyncIntervalMinutes = MutableStateFlow(
        prefs.getLong(KEY_CALENDAR_SYNC_INTERVAL_MINUTES, 30L)
    )
    val calendarSyncIntervalMinutes: StateFlow<Long> = _calendarSyncIntervalMinutes.asStateFlow()

    fun setCalendarSyncIntervalMinutes(minutes: Long) {
        val clamped = minutes.coerceAtLeast(0L)
        prefs.edit { putLong(KEY_CALENDAR_SYNC_INTERVAL_MINUTES, clamped) }
        _calendarSyncIntervalMinutes.value = clamped
    }

    private val _calendarSyncPastMonths = MutableStateFlow(
        prefs.getInt(KEY_CALENDAR_SYNC_PAST_MONTHS, 12)
    )
    val calendarSyncPastMonths: StateFlow<Int> = _calendarSyncPastMonths.asStateFlow()

    private val _calendarSyncFutureMonths = MutableStateFlow(
        prefs.getInt(KEY_CALENDAR_SYNC_FUTURE_MONTHS, 24)
    )
    val calendarSyncFutureMonths: StateFlow<Int> = _calendarSyncFutureMonths.asStateFlow()

    fun setCalendarSyncRangeMonths(pastMonths: Int, futureMonths: Int) {
        val p = pastMonths.coerceIn(1, 120)
        val f = futureMonths.coerceIn(1, 120)
        prefs.edit {
            putInt(KEY_CALENDAR_SYNC_PAST_MONTHS, p)
            putInt(KEY_CALENDAR_SYNC_FUTURE_MONTHS, f)
            // Force next sync to re-fetch events for the new time window.
            remove(KEY_CALENDAR_LAST_WINDOW_KEY)
        }
        _calendarSyncPastMonths.value = p
        _calendarSyncFutureMonths.value = f
        _calendarLastWindowKey.value = ""
    }

    private val _calendarLastSyncMs = MutableStateFlow(
        prefs.getLong(KEY_CALENDAR_LAST_SYNC_MS, 0L)
    )
    val calendarLastSyncMs: StateFlow<Long> = _calendarLastSyncMs.asStateFlow()

    private val _calendarSyncedCalendarsCount = MutableStateFlow(
        prefs.getInt(KEY_CALENDAR_SYNCED_CALS, 0)
    )
    val calendarSyncedCalendarsCount: StateFlow<Int> = _calendarSyncedCalendarsCount.asStateFlow()

    private val _calendarSyncedEventsCount = MutableStateFlow(
        prefs.getInt(KEY_CALENDAR_SYNCED_EVENTS, 0)
    )
    val calendarSyncedEventsCount: StateFlow<Int> = _calendarSyncedEventsCount.asStateFlow()

    private val _calendarLastWindowKey = MutableStateFlow(
        prefs.getString(KEY_CALENDAR_LAST_WINDOW_KEY, "").orEmpty()
    )
    val calendarLastWindowKey: StateFlow<String> = _calendarLastWindowKey.asStateFlow()

    fun updateCalendarSyncSnapshot(
        lastSyncMs: Long,
        calendarsCount: Int,
        eventsCount: Int,
        windowKey: String,
    ) {
        prefs.edit {
            putLong(KEY_CALENDAR_LAST_SYNC_MS, lastSyncMs)
            putInt(KEY_CALENDAR_SYNCED_CALS, calendarsCount)
            putInt(KEY_CALENDAR_SYNCED_EVENTS, eventsCount)
            putString(KEY_CALENDAR_LAST_WINDOW_KEY, windowKey)
        }
        _calendarLastSyncMs.value = lastSyncMs
        _calendarSyncedCalendarsCount.value = calendarsCount
        _calendarSyncedEventsCount.value = eventsCount
        _calendarLastWindowKey.value = windowKey
    }

    fun clearCalendarSyncState() {
        prefs.edit {
            putBoolean(KEY_CALENDAR_SYNC_ENABLED, false)
            putLong(KEY_CALENDAR_LAST_SYNC_MS, 0L)
            putInt(KEY_CALENDAR_SYNCED_CALS, 0)
            putInt(KEY_CALENDAR_SYNCED_EVENTS, 0)
            remove(KEY_CALENDAR_LAST_WINDOW_KEY)
        }
        _calendarSyncEnabled.value = false
        _calendarLastSyncMs.value = 0L
        _calendarSyncedCalendarsCount.value = 0
        _calendarSyncedEventsCount.value = 0
        _calendarLastWindowKey.value = ""
    }

    // ---------------------------------------------------------------------------------------
    // System Contacts Sync (Unified iCloud Account + SyncAdapter + ContactsContract)
    // ---------------------------------------------------------------------------------------

    private val _contactsSyncEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_CONTACTS_SYNC_ENABLED, false)
    )
    val contactsSyncEnabled: StateFlow<Boolean> = _contactsSyncEnabled.asStateFlow()

    fun setContactsSyncEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_CONTACTS_SYNC_ENABLED, value) }
        _contactsSyncEnabled.value = value
    }

    private val _contactsSyncIntervalMinutes = MutableStateFlow(
        prefs.getLong(KEY_CONTACTS_SYNC_INTERVAL_MINUTES, 30L)
    )
    val contactsSyncIntervalMinutes: StateFlow<Long> = _contactsSyncIntervalMinutes.asStateFlow()

    fun setContactsSyncIntervalMinutes(minutes: Long) {
        val clamped = minutes.coerceAtLeast(0L)
        prefs.edit { putLong(KEY_CONTACTS_SYNC_INTERVAL_MINUTES, clamped) }
        _contactsSyncIntervalMinutes.value = clamped
    }

    private val _contactsSyncPhotos = MutableStateFlow(
        prefs.getBoolean(KEY_CONTACTS_SYNC_PHOTOS, true)
    )
    val contactsSyncPhotos: StateFlow<Boolean> = _contactsSyncPhotos.asStateFlow()

    fun setContactsSyncPhotos(value: Boolean) {
        prefs.edit { putBoolean(KEY_CONTACTS_SYNC_PHOTOS, value) }
        _contactsSyncPhotos.value = value
    }

    private val _contactsSyncToken = MutableStateFlow(
        prefs.getString(KEY_CONTACTS_SYNC_TOKEN, "").orEmpty()
    )
    val contactsSyncToken: StateFlow<String> = _contactsSyncToken.asStateFlow()

    private val _contactsPrefToken = MutableStateFlow(
        prefs.getString(KEY_CONTACTS_PREF_TOKEN, "").orEmpty()
    )
    val contactsPrefToken: StateFlow<String> = _contactsPrefToken.asStateFlow()

    fun setContactsSyncTokens(syncToken: String, prefToken: String) {
        prefs.edit {
            putString(KEY_CONTACTS_SYNC_TOKEN, syncToken)
            putString(KEY_CONTACTS_PREF_TOKEN, prefToken)
        }
        _contactsSyncToken.value = syncToken
        _contactsPrefToken.value = prefToken
    }

    private val _contactsLastSyncMs = MutableStateFlow(
        prefs.getLong(KEY_CONTACTS_LAST_SYNC_MS, 0L)
    )
    val contactsLastSyncMs: StateFlow<Long> = _contactsLastSyncMs.asStateFlow()

    private val _contactsSyncedCount = MutableStateFlow(
        prefs.getInt(KEY_CONTACTS_SYNCED_COUNT, 0)
    )
    val contactsSyncedCount: StateFlow<Int> = _contactsSyncedCount.asStateFlow()

    private val _contactsSyncedGroupsCount = MutableStateFlow(
        prefs.getInt(KEY_CONTACTS_SYNCED_GROUPS, 0)
    )
    val contactsSyncedGroupsCount: StateFlow<Int> = _contactsSyncedGroupsCount.asStateFlow()

    fun recordContactsSyncSummary(lastSyncMs: Long, contactsCount: Int, groupsCount: Int) {
        prefs.edit {
            putLong(KEY_CONTACTS_LAST_SYNC_MS, lastSyncMs)
            putInt(KEY_CONTACTS_SYNCED_COUNT, contactsCount)
            putInt(KEY_CONTACTS_SYNCED_GROUPS, groupsCount)
        }
        _contactsLastSyncMs.value = lastSyncMs
        _contactsSyncedCount.value = contactsCount
        _contactsSyncedGroupsCount.value = groupsCount
    }

    fun clearContactsSyncState() {
        prefs.edit {
            putBoolean(KEY_CONTACTS_SYNC_ENABLED, false)
            putLong(KEY_CONTACTS_LAST_SYNC_MS, 0L)
            putInt(KEY_CONTACTS_SYNCED_COUNT, 0)
            putInt(KEY_CONTACTS_SYNCED_GROUPS, 0)
            remove(KEY_CONTACTS_SYNC_TOKEN)
            remove(KEY_CONTACTS_PREF_TOKEN)
        }
        _contactsSyncEnabled.value = false
        _contactsLastSyncMs.value = 0L
        _contactsSyncedCount.value = 0
        _contactsSyncedGroupsCount.value = 0
        _contactsSyncToken.value = ""
        _contactsPrefToken.value = ""
    }

    // ---------------------------------------------------------------------------------------
    // Software Updates
    // ---------------------------------------------------------------------------------------

    private val _autoCheckUpdate = MutableStateFlow(
        prefs.getBoolean(KEY_AUTO_CHECK_UPDATE, true)
    )
    val autoCheckUpdate: StateFlow<Boolean> = _autoCheckUpdate.asStateFlow()

    fun setAutoCheckUpdate(value: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_CHECK_UPDATE, value) }
        _autoCheckUpdate.value = value
    }

    private val _lastUpdateCheckTimestamp = MutableStateFlow(
        prefs.getLong(KEY_LAST_UPDATE_CHECK_TIMESTAMP, 0L)
    )
    val lastUpdateCheckTimestamp: StateFlow<Long> = _lastUpdateCheckTimestamp.asStateFlow()

    fun setLastUpdateCheckTimestamp(value: Long) {
        prefs.edit { putLong(KEY_LAST_UPDATE_CHECK_TIMESTAMP, value) }
        _lastUpdateCheckTimestamp.value = value
    }

    // ---------------------------------------------------------------------------------------
    // OOBE & Reusable Feature Guide Flows (What's New / Onboarding)
    // ---------------------------------------------------------------------------------------

    private val _oobeCompleted = MutableStateFlow(
        prefs.getBoolean(KEY_OOBE_COMPLETED, false)
    )
    val oobeCompleted: StateFlow<Boolean> = _oobeCompleted.asStateFlow()

    private val _oobeCompletedVersion = MutableStateFlow(
        prefs.getInt(KEY_OOBE_COMPLETED_VERSION, 0)
    )
    val oobeCompletedVersion: StateFlow<Int> = _oobeCompletedVersion.asStateFlow()

    private val _seenGuideVersions = MutableStateFlow<Map<String, Int>>(
        loadSeenGuideVersions()
    )
    val seenGuideVersions: StateFlow<Map<String, Int>> = _seenGuideVersions.asStateFlow()

    private fun loadSeenGuideVersions(): Map<String, Int> = buildMap {
        if (prefs.getBoolean(KEY_OOBE_COMPLETED, false)) {
            put(
                GUIDE_FLOW_OOBE,
                prefs.getInt(KEY_OOBE_COMPLETED_VERSION, CURRENT_OOBE_VERSION).coerceAtLeast(1)
            )
        }
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(KEY_GUIDE_SEEN_PREFIX) && value is Int) {
                put(key.removePrefix(KEY_GUIDE_SEEN_PREFIX), value)
            }
        }
    }

    /**
     * Marks a reusable guide flow (e.g. initial OOBE or a future major-update "What's New" guide)
     * as seen at [version]. Subsequent launches skip it until a higher version is shipped.
     */
    fun markGuideSeen(flowId: String, version: Int) {
        markGuidesSeen(listOf(flowId to version))
    }

    /**
     * Atomically marks one or more reusable guide flows as seen at their given versions.
     */
    fun markGuidesSeen(entries: List<Pair<String, Int>>) {
        if (entries.isEmpty()) return
        val updatedMap = _seenGuideVersions.value.toMutableMap()
        var oobeVer: Int? = null
        prefs.edit {
            entries.forEach { (flowId, version) ->
                putInt("$KEY_GUIDE_SEEN_PREFIX$flowId", version)
                updatedMap[flowId] = version
                if (flowId == GUIDE_FLOW_OOBE) {
                    putBoolean(KEY_OOBE_COMPLETED, true)
                    putInt(KEY_OOBE_COMPLETED_VERSION, version)
                    oobeVer = version
                }
            }
        }
        _seenGuideVersions.value = updatedMap
        oobeVer?.let { ver ->
            _oobeCompleted.value = true
            _oobeCompletedVersion.value = ver
        }
    }

    /**
     * Convenience wrapper for marking the initial OOBE flow completed.
     */
    fun markOobeCompleted(version: Int = CURRENT_OOBE_VERSION) {
        markGuideSeen(GUIDE_FLOW_OOBE, version)
    }

    // ---------------------------------------------------------------------------------------
    // On-device Edge AI (Default OFF, opt-in download)
    // ---------------------------------------------------------------------------------------

    private val _edgeAiEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_EDGE_AI_ENABLED, false)
    )
    val edgeAiEnabled: StateFlow<Boolean> = _edgeAiEnabled.asStateFlow()

    fun setEdgeAiEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_EDGE_AI_ENABLED, value) }
        _edgeAiEnabled.value = value
    }

    private val _edgeAiRequireChargingWifi = MutableStateFlow(
        prefs.getBoolean(KEY_EDGE_AI_REQUIRE_CHARGING_WIFI, true)
    )
    val edgeAiRequireChargingWifi: StateFlow<Boolean> = _edgeAiRequireChargingWifi.asStateFlow()

    fun setEdgeAiRequireChargingWifi(value: Boolean) {
        prefs.edit { putBoolean(KEY_EDGE_AI_REQUIRE_CHARGING_WIFI, value) }
        _edgeAiRequireChargingWifi.value = value
    }

    private val _edgeAiFacePetEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_EDGE_AI_FACE_PET_ENABLED, true)
    )
    val edgeAiFacePetEnabled: StateFlow<Boolean> = _edgeAiFacePetEnabled.asStateFlow()

    fun setEdgeAiFacePetEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_EDGE_AI_FACE_PET_ENABLED, value) }
        _edgeAiFacePetEnabled.value = value
    }

    private val _edgeAiOcrEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_EDGE_AI_OCR_ENABLED, true)
    )
    val edgeAiOcrEnabled: StateFlow<Boolean> = _edgeAiOcrEnabled.asStateFlow()

    fun setEdgeAiOcrEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_EDGE_AI_OCR_ENABLED, value) }
        _edgeAiOcrEnabled.value = value
    }

    private val _edgeAiSemanticEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_EDGE_AI_SEMANTIC_ENABLED, true)
    )
    val edgeAiSemanticEnabled: StateFlow<Boolean> = _edgeAiSemanticEnabled.asStateFlow()

    fun setEdgeAiSemanticEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_EDGE_AI_SEMANTIC_ENABLED, value) }
        _edgeAiSemanticEnabled.value = value
    }

    private val _edgeAiModelMirror = MutableStateFlow(
        AiModelMirror.entries
            .firstOrNull { it.name == prefs.getString(KEY_EDGE_AI_MODEL_MIRROR, null) }
            ?: AiModelMirror.HF_MIRROR
    )
    val edgeAiModelMirror: StateFlow<AiModelMirror> = _edgeAiModelMirror.asStateFlow()

    fun setEdgeAiModelMirror(value: AiModelMirror) {
        prefs.edit { putString(KEY_EDGE_AI_MODEL_MIRROR, value.name) }
        _edgeAiModelMirror.value = value
    }

    private val _edgeAiCustomMirrorUrl = MutableStateFlow(
        prefs.getString(KEY_EDGE_AI_CUSTOM_MIRROR_URL, "").orEmpty()
    )
    val edgeAiCustomMirrorUrl: StateFlow<String> = _edgeAiCustomMirrorUrl.asStateFlow()

    fun setEdgeAiCustomMirrorUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        prefs.edit { putString(KEY_EDGE_AI_CUSTOM_MIRROR_URL, cleaned) }
        _edgeAiCustomMirrorUrl.value = cleaned
    }

    private val _edgeAiVisionTier = MutableStateFlow(
        run {
            val saved = prefs.getString(KEY_EDGE_AI_VISION_TIER, null)
            val parsed = AiVisionTier.entries.firstOrNull { it.name == saved }
            when {
                parsed != null -> parsed
                // Preserve existing v1 lightweight pack installs until user upgrades tier.
                prefs.getBoolean(KEY_EDGE_AI_ENABLED, false) &&
                    java.io.File(context.applicationContext.filesDir, "ai_models/vision_face_pet/det_500m.onnx").exists() ->
                    AiVisionTier.LIGHTWEIGHT
                else -> AiVisionTier.BALANCED
            }
        }
    )
    val edgeAiVisionTier: StateFlow<AiVisionTier> = _edgeAiVisionTier.asStateFlow()

    fun setEdgeAiVisionTier(value: AiVisionTier) {
        prefs.edit { putString(KEY_EDGE_AI_VISION_TIER, value.name) }
        _edgeAiVisionTier.value = value
    }

    private val _edgeAiFlagshipPetEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_EDGE_AI_FLAGSHIP_PET_ENABLED, false)
    )
    val edgeAiFlagshipPetEnabled: StateFlow<Boolean> = _edgeAiFlagshipPetEnabled.asStateFlow()

    fun setEdgeAiFlagshipPetEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_EDGE_AI_FLAGSHIP_PET_ENABLED, value) }
        _edgeAiFlagshipPetEnabled.value = value
    }

    private val _edgeAiSkipScreenshots = MutableStateFlow(
        prefs.getBoolean(KEY_EDGE_AI_SKIP_SCREENSHOTS, true)
    )
    val edgeAiSkipScreenshots: StateFlow<Boolean> = _edgeAiSkipScreenshots.asStateFlow()

    fun setEdgeAiSkipScreenshots(value: Boolean) {
        prefs.edit { putBoolean(KEY_EDGE_AI_SKIP_SCREENSHOTS, value) }
        _edgeAiSkipScreenshots.value = value
    }

    private val _edgeAiPrivacyNoticeAccepted = MutableStateFlow(
        prefs.getBoolean(KEY_EDGE_AI_PRIVACY_NOTICE_ACCEPTED, false)
    )
    val edgeAiPrivacyNoticeAccepted: StateFlow<Boolean> = _edgeAiPrivacyNoticeAccepted.asStateFlow()

    fun setEdgeAiPrivacyNoticeAccepted(value: Boolean) {
        prefs.edit { putBoolean(KEY_EDGE_AI_PRIVACY_NOTICE_ACCEPTED, value) }
        _edgeAiPrivacyNoticeAccepted.value = value
    }

    var edgeAiFaceClusterEpoch: Int
        get() = prefs.getInt(KEY_EDGE_AI_FACE_CLUSTER_EPOCH, 0)
        set(value) = prefs.edit { putInt(KEY_EDGE_AI_FACE_CLUSTER_EPOCH, value) }

    var edgeAiFaceRescanFinalizedEpoch: Int
        get() = prefs.getInt(KEY_EDGE_AI_FACE_RESCAN_FINALIZED_EPOCH, 0)
        set(value) = prefs.edit { putInt(KEY_EDGE_AI_FACE_RESCAN_FINALIZED_EPOCH, value) }

    private val _photosUnnamedPeopleCollapsed = MutableStateFlow(
        prefs.getBoolean(KEY_PHOTOS_UNNAMED_PEOPLE_COLLAPSED, false)
    )
    val photosUnnamedPeopleCollapsed: StateFlow<Boolean> = _photosUnnamedPeopleCollapsed.asStateFlow()

    fun setPhotosUnnamedPeopleCollapsed(collapsed: Boolean) {
        prefs.edit { putBoolean(KEY_PHOTOS_UNNAMED_PEOPLE_COLLAPSED, collapsed) }
        _photosUnnamedPeopleCollapsed.value = collapsed
    }

    fun effectiveEdgeAiMirrorBaseUrl(): String {
        val mirror = _edgeAiModelMirror.value
        if (mirror == AiModelMirror.CUSTOM) {
            return _edgeAiCustomMirrorUrl.value.ifBlank { AiModelMirror.HF_MIRROR.baseUrl }
        }
        return mirror.baseUrl
    }

    companion object {
        private const val PREFS_NAME = "icloud_droid_settings"
        private const val KEY_UI_STYLE = "ui_style"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_USE_DYNAMIC_COLOR = "use_dynamic_color"
        private const val KEY_COLOR_PALETTE = "color_palette"
        private const val KEY_CUSTOM_THEME_COLOR = "custom_theme_color"
        private const val KEY_MIUIX_BLUR_ENABLED = "miuix_blur_enabled"
        private const val KEY_MIUIX_FLOATING_NAV_BAR = "miuix_floating_nav_bar"
        private const val KEY_MIUIX_TILT_HIGHLIGHT = "miuix_tilt_highlight"
        private const val KEY_SHOW_ACCOUNT_AVATAR = "show_account_avatar"
        private const val KEY_DYNAMIC_ICON_BACKGROUND = "dynamic_icon_background"
        private const val KEY_MEMORY_WEB_HINT_DISMISSED = "memory_web_hint_dismissed"
        private const val KEY_PICKER_COLLECTION_REVISION = "picker_collection_revision"
        private const val KEY_GALLERY_VIEW_MODE = "gallery_view_mode"
        private const val KEY_SCAN_FREQUENCY = "scan_frequency"
        private const val KEY_CUSTOM_INTERVAL_DAYS = "custom_interval_days"
        private const val KEY_MONTH_COVER_ENABLED = "month_cover_enabled"
        private const val KEY_LIVE_PHOTO_DOWNLOAD_FORMAT = "live_photo_download_format"
        private const val KEY_MAP_TILE_PROVIDER = "map_tile_provider"
        private const val KEY_NAV_BAR_DESTINATIONS = "nav_bar_destinations"
        private const val KEY_ENABLED_BACKUP_BUCKET_IDS = "enabled_backup_bucket_ids"
        private const val KEY_ALLOW_CELLULAR_UPLOAD = "allow_cellular_upload"
        private const val KEY_REQUIRE_CHARGING = "require_charging"
        private const val KEY_REQUIRE_BATTERY_NOT_LOW = "require_battery_not_low"
        private const val KEY_MAX_CONCURRENT_UPLOADS = "max_concurrent_uploads"
        private const val KEY_SHOW_BACKUP_NOTIFICATION = "show_backup_notification"
        private const val KEY_FORCE_UPLOAD_UNTIL = "force_upload_until"
        private const val KEY_PERIODIC_BACKUP_INTERVAL = "periodic_backup_interval"
        private const val KEY_KEEP_BACKGROUND_ALIVE = "keep_background_alive"
        private const val KEY_DRIVE_DISPLAY_MODE = "drive_display_mode"
        private const val KEY_DRIVE_SORT_FIELD = "drive_sort_field"
        private const val KEY_DRIVE_SORT_ORDER = "drive_sort_order"
        private const val KEY_AUTO_CHECK_UPDATE = "auto_check_update"
        private const val KEY_LAST_UPDATE_CHECK_TIMESTAMP = "last_update_check_timestamp"
        private const val KEY_DAY_GRID_COLUMNS = "day_grid_columns"
        private const val KEY_MONTH_GRID_COLUMNS = "month_grid_columns"
        private const val KEY_DRIVE_GRID_COLUMNS = "drive_grid_columns"
        private const val KEY_OOBE_COMPLETED = "oobe_completed"
        private const val KEY_OOBE_COMPLETED_VERSION = "oobe_completed_version"
        private const val KEY_GUIDE_SEEN_PREFIX = "guide_seen_version_"
        private const val KEY_REMINDERS_DEFAULT_STRONG_ALARM = "reminders_default_strong_alarm"
        private const val KEY_REMINDERS_PRIORITY_ALARM_BINDING = "reminders_priority_alarm_binding"
        private const val KEY_REMINDERS_ALL_DAY_HOUR = "reminders_all_day_hour"
        private const val KEY_REMINDERS_ALL_DAY_MINUTE = "reminders_all_day_minute"
        private const val KEY_REMINDERS_SYNC_INTERVAL_MINUTES = "reminders_sync_interval_minutes"
        private const val KEY_CALENDAR_SYNC_ENABLED = "calendar_sync_enabled"
        private const val KEY_CALENDAR_SYNC_INTERVAL_MINUTES = "calendar_sync_interval_minutes"
        private const val KEY_CALENDAR_SYNC_PAST_MONTHS = "calendar_sync_past_months"
        private const val KEY_CALENDAR_SYNC_FUTURE_MONTHS = "calendar_sync_future_months"
        private const val KEY_CALENDAR_LAST_SYNC_MS = "calendar_last_sync_ms"
        private const val KEY_CALENDAR_SYNCED_CALS = "calendar_synced_cals"
        private const val KEY_CALENDAR_SYNCED_EVENTS = "calendar_synced_events"
        private const val KEY_CALENDAR_LAST_WINDOW_KEY = "calendar_last_window_key"
        private const val KEY_CONTACTS_SYNC_ENABLED = "contacts_sync_enabled"
        private const val KEY_CONTACTS_SYNC_INTERVAL_MINUTES = "contacts_sync_interval_minutes"
        private const val KEY_CONTACTS_SYNC_PHOTOS = "contacts_sync_photos"
        private const val KEY_CONTACTS_SYNC_TOKEN = "contacts_sync_token"
        private const val KEY_CONTACTS_PREF_TOKEN = "contacts_pref_token"
        private const val KEY_CONTACTS_LAST_SYNC_MS = "contacts_last_sync_ms"
        private const val KEY_CONTACTS_SYNCED_COUNT = "contacts_synced_count"
        private const val KEY_CONTACTS_SYNCED_GROUPS = "contacts_synced_groups"
        private const val KEY_EDGE_AI_ENABLED = "edge_ai_enabled"
        private const val KEY_EDGE_AI_REQUIRE_CHARGING_WIFI = "edge_ai_require_charging_wifi"
        private const val KEY_EDGE_AI_FACE_PET_ENABLED = "edge_ai_face_pet_enabled"
        private const val KEY_EDGE_AI_OCR_ENABLED = "edge_ai_ocr_enabled"
        private const val KEY_EDGE_AI_SEMANTIC_ENABLED = "edge_ai_semantic_enabled"
        private const val KEY_EDGE_AI_MODEL_MIRROR = "edge_ai_model_mirror"
        private const val KEY_EDGE_AI_CUSTOM_MIRROR_URL = "edge_ai_custom_mirror_url"
        private const val KEY_EDGE_AI_VISION_TIER = "edge_ai_vision_tier"
        private const val KEY_EDGE_AI_FLAGSHIP_PET_ENABLED = "edge_ai_flagship_pet_enabled"
        private const val KEY_EDGE_AI_SKIP_SCREENSHOTS = "edge_ai_skip_screenshots"
        private const val KEY_EDGE_AI_PRIVACY_NOTICE_ACCEPTED = "edge_ai_privacy_notice_accepted"
        private const val KEY_EDGE_AI_FACE_CLUSTER_EPOCH = "edge_ai_face_cluster_epoch"
        private const val KEY_EDGE_AI_FACE_RESCAN_FINALIZED_EPOCH = "edge_ai_face_rescan_finalized_epoch"
        private const val KEY_PHOTOS_UNNAMED_PEOPLE_COLLAPSED = "photos_unnamed_people_collapsed"
        private const val KEY_SCREENSHOT_SUBTYPE_MIGRATION_VERSION = "screenshot_subtype_migration_version"

        const val CURRENT_SCREENSHOT_SUBTYPE_MIGRATION_VERSION = 1
        const val GUIDE_FLOW_OOBE = "oobe"
        const val CURRENT_OOBE_VERSION = 1
        const val MIN_CUSTOM_DAYS = 1
        const val MAX_CUSTOM_DAYS = 365
        const val DEFAULT_CUSTOM_DAYS = 14
    }
}
