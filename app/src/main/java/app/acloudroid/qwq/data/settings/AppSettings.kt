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
        prefs.edit {
            putInt("$KEY_GUIDE_SEEN_PREFIX$flowId", version)
            if (flowId == GUIDE_FLOW_OOBE) {
                putBoolean(KEY_OOBE_COMPLETED, true)
                putInt(KEY_OOBE_COMPLETED_VERSION, version)
            }
        }
        _seenGuideVersions.value = _seenGuideVersions.value + (flowId to version)
        if (flowId == GUIDE_FLOW_OOBE) {
            _oobeCompleted.value = true
            _oobeCompletedVersion.value = version
        }
    }

    /**
     * Convenience wrapper for marking the initial OOBE flow completed.
     */
    fun markOobeCompleted(version: Int = CURRENT_OOBE_VERSION) {
        markGuideSeen(GUIDE_FLOW_OOBE, version)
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
        private const val KEY_GALLERY_VIEW_MODE = "gallery_view_mode"
        private const val KEY_SCAN_FREQUENCY = "scan_frequency"
        private const val KEY_CUSTOM_INTERVAL_DAYS = "custom_interval_days"
        private const val KEY_MONTH_COVER_ENABLED = "month_cover_enabled"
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
        private const val KEY_OOBE_COMPLETED = "oobe_completed"
        private const val KEY_OOBE_COMPLETED_VERSION = "oobe_completed_version"
        private const val KEY_GUIDE_SEEN_PREFIX = "guide_seen_version_"
        private const val KEY_REMINDERS_DEFAULT_STRONG_ALARM = "reminders_default_strong_alarm"
        private const val KEY_REMINDERS_PRIORITY_ALARM_BINDING = "reminders_priority_alarm_binding"
        private const val KEY_REMINDERS_ALL_DAY_HOUR = "reminders_all_day_hour"
        private const val KEY_REMINDERS_ALL_DAY_MINUTE = "reminders_all_day_minute"
        private const val KEY_REMINDERS_SYNC_INTERVAL_MINUTES = "reminders_sync_interval_minutes"

        const val GUIDE_FLOW_OOBE = "oobe"
        const val CURRENT_OOBE_VERSION = 1
        const val MIN_CUSTOM_DAYS = 1
        const val MAX_CUSTOM_DAYS = 365
        const val DEFAULT_CUSTOM_DAYS = 14
    }
}
