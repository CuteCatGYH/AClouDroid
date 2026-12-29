package app.acloudroid.qwq.ui.settings

import androidx.annotation.StringRes
import app.acloudroid.qwq.R

/**
 * Identity of one settings row.
 */
enum class SettingsItem {
    ICLOUD_STORAGE,
    ICLOUD_WEB,
    APP_LANGUAGE,
    UI_STYLE,
    MIUIX_BLUR,
    MIUIX_FLOATING_NAV_BAR,
    MIUIX_TILT_HIGHLIGHT,
    THEME_MODE,
    DYNAMIC_COLOR,
    COLOR_PALETTE,
    DYNAMIC_ICON_BACKGROUND,
    SHOW_ACCOUNT_AVATAR,
    CLOUD_MEDIA_PROVIDER,
    FULL_SCAN,
    DOWNLOAD_ALL,
    RE_LOGIN,
    MONTH_COVER_PREVIEW,
    LIVE_PHOTO_DOWNLOAD_FORMAT,
    MAP_TILE_PROVIDER,
    SCAN_FREQUENCY,
    CUSTOM_INTERVAL,
    NAV_BAR_ITEMS,
    BACKUP_CELLULAR_DATA,
    BACKUP_REQUIRE_CHARGING,
    BACKUP_BATTERY_NOT_LOW,
    BACKUP_CONCURRENT_LIMIT,
    BACKUP_NOTIFICATION,
    NATIVE_LARGE_UPLOAD,
    EDGE_AI_ENABLED,
    EDGE_AI_MODELS,
    EDGE_AI_SKIP_SCREENSHOTS,
    EDGE_AI_REQUIRE_CHARGING_WIFI,
    EDGE_AI_INDEX_CONTROL,
    BATTERY_OPTIMIZATION,
    KEEP_BACKGROUND_ALIVE,
    PERIODIC_BACKUP_INTERVAL,
    DRIVE_DISPLAY_MODE,
    DRIVE_SORT_FIELD,
    DRIVE_SORT_ORDER,
    REMINDERS_EXACT_ALARM,
    REMINDERS_FULL_SCREEN,
    REMINDERS_DEFAULT_STRONG_ALARM,
    REMINDERS_PRIORITY_ALARM_BINDING,
    REMINDERS_ALL_DAY_TIME,
    REMINDERS_SYNC_INTERVAL,
    CALENDAR_SYNC_ENABLED,
    CALENDAR_SYNC_NOW,
    CALENDAR_SYNC_RANGE,
    CALENDAR_SYNC_INTERVAL,
    CONTACTS_SYNC_ENABLED,
    CONTACTS_SYNC_NOW,
    CONTACTS_SYNC_PHOTOS,
    CONTACTS_SYNC_INTERVAL,
    AUTO_CHECK_UPDATE,
    REPAIR_SCREENSHOT_TAGS,
    CLEAR_THUMBNAIL_CACHE,
    REPLAY_OOBE,
    ABOUT
}

/** One titled block of rows inside a submenu detail screen. */
data class SettingsGroup(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int? = null,
    val items: List<SettingsItem>
)

/** High-level visual section on the top-level settings directory. */
enum class SettingsSection(@get:StringRes val titleRes: Int) {
    INTERFACE_DISPLAY(R.string.settings_section_interface),
    PHOTOS_AND_DRIVE(R.string.settings_section_photos_drive),
    SYSTEM_AND_SERVICES(R.string.settings_section_system_services),
    MORE(R.string.settings_section_more)
}

/**
 * Multi-item settings categories folded into second-level submenus while preserving their
 * original category names.
 */
enum class SettingsSubmenu(
    val section: SettingsSection,
    @get:StringRes val titleRes: Int,
    @get:StringRes val subtitleRes: Int,
    val groups: List<SettingsGroup>
) {
    APPEARANCE(
        section = SettingsSection.INTERFACE_DISPLAY,
        titleRes = R.string.settings_group_appearance,
        subtitleRes = R.string.settings_submenu_appearance_sub,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_subgroup_theme_colors,
                items = listOf(
                    SettingsItem.THEME_MODE,
                    SettingsItem.DYNAMIC_COLOR,
                    SettingsItem.COLOR_PALETTE,
                    SettingsItem.DYNAMIC_ICON_BACKGROUND
                )
            ),
            SettingsGroup(
                titleRes = R.string.settings_subgroup_style_language,
                items = listOf(
                    SettingsItem.APP_LANGUAGE,
                    SettingsItem.UI_STYLE,
                    SettingsItem.MIUIX_BLUR,
                    SettingsItem.MIUIX_FLOATING_NAV_BAR,
                    SettingsItem.MIUIX_TILT_HIGHLIGHT,
                    SettingsItem.SHOW_ACCOUNT_AVATAR
                )
            )
        )
    ),
    NAVIGATION(
        section = SettingsSection.INTERFACE_DISPLAY,
        titleRes = R.string.settings_group_navigation,
        subtitleRes = R.string.settings_group_navigation_desc,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_group_navigation,
                descriptionRes = R.string.settings_group_navigation_desc,
                items = listOf(SettingsItem.NAV_BAR_ITEMS)
            )
        )
    ),
    AUTO_BACKUP(
        section = SettingsSection.PHOTOS_AND_DRIVE,
        titleRes = R.string.settings_group_auto_backup,
        subtitleRes = R.string.settings_submenu_auto_backup_sub,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_subgroup_background_keepalive,
                items = listOf(
                    SettingsItem.BATTERY_OPTIMIZATION,
                    SettingsItem.KEEP_BACKGROUND_ALIVE
                )
            ),
            SettingsGroup(
                titleRes = R.string.settings_subgroup_upload_conditions,
                items = listOf(
                    SettingsItem.PERIODIC_BACKUP_INTERVAL,
                    SettingsItem.BACKUP_CELLULAR_DATA,
                    SettingsItem.BACKUP_REQUIRE_CHARGING,
                    SettingsItem.BACKUP_BATTERY_NOT_LOW,
                    SettingsItem.BACKUP_CONCURRENT_LIMIT,
                    SettingsItem.BACKUP_NOTIFICATION
                )
            )
        )
    ),
    PHOTOS_LIBRARY(
        section = SettingsSection.PHOTOS_AND_DRIVE,
        titleRes = R.string.settings_group_photos_library,
        subtitleRes = R.string.settings_submenu_photos_library_sub,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_group_photos_library,
                descriptionRes = R.string.settings_group_photos_library_desc,
                items = listOf(
                    SettingsItem.FULL_SCAN,
                    SettingsItem.MONTH_COVER_PREVIEW,
                    SettingsItem.LIVE_PHOTO_DOWNLOAD_FORMAT,
                    SettingsItem.MAP_TILE_PROVIDER,
                    SettingsItem.REPAIR_SCREENSHOT_TAGS,
                    SettingsItem.CLEAR_THUMBNAIL_CACHE
                )
            ),
            SettingsGroup(
                titleRes = R.string.settings_group_auto_scan,
                descriptionRes = R.string.settings_group_auto_scan_desc,
                items = listOf(
                    SettingsItem.SCAN_FREQUENCY,
                    SettingsItem.CUSTOM_INTERVAL
                )
            )
        )
    ),
    DRIVE(
        section = SettingsSection.PHOTOS_AND_DRIVE,
        titleRes = R.string.settings_group_drive,
        subtitleRes = R.string.settings_submenu_drive_sub,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_group_drive,
                descriptionRes = R.string.settings_group_drive_desc,
                items = listOf(
                    SettingsItem.DRIVE_DISPLAY_MODE,
                    SettingsItem.DRIVE_SORT_FIELD,
                    SettingsItem.DRIVE_SORT_ORDER
                )
            )
        )
    ),
    REMINDERS(
        section = SettingsSection.PHOTOS_AND_DRIVE,
        titleRes = R.string.settings_group_reminders,
        subtitleRes = R.string.settings_submenu_reminders_sub,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_subgroup_reminders_alarm,
                descriptionRes = R.string.settings_subgroup_reminders_alarm_desc,
                items = listOf(
                    SettingsItem.REMINDERS_EXACT_ALARM,
                    SettingsItem.REMINDERS_FULL_SCREEN,
                    SettingsItem.REMINDERS_PRIORITY_ALARM_BINDING,
                    SettingsItem.REMINDERS_DEFAULT_STRONG_ALARM,
                    SettingsItem.REMINDERS_ALL_DAY_TIME
                )
            ),
            SettingsGroup(
                titleRes = R.string.settings_subgroup_reminders_sync,
                descriptionRes = R.string.settings_subgroup_reminders_sync_desc,
                items = listOf(
                    SettingsItem.REMINDERS_SYNC_INTERVAL
                )
            )
        )
    ),
    ICLOUD_STORAGE(
        section = SettingsSection.SYSTEM_AND_SERVICES,
        titleRes = R.string.settings_item_icloud_storage,
        subtitleRes = R.string.settings_item_icloud_storage_desc,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_item_icloud_storage,
                items = listOf(SettingsItem.ICLOUD_STORAGE)
            )
        )
    ),
    CALENDAR_SYNC(
        section = SettingsSection.SYSTEM_AND_SERVICES,
        titleRes = R.string.settings_group_calendar_sync,
        subtitleRes = R.string.settings_submenu_calendar_sync_sub,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_subgroup_calendar_account,
                descriptionRes = R.string.settings_subgroup_calendar_account_desc,
                items = listOf(
                    SettingsItem.CALENDAR_SYNC_ENABLED,
                    SettingsItem.CALENDAR_SYNC_NOW,
                    SettingsItem.CALENDAR_SYNC_RANGE,
                    SettingsItem.CALENDAR_SYNC_INTERVAL
                )
            )
        )
    ),
    CONTACTS_SYNC(
        section = SettingsSection.SYSTEM_AND_SERVICES,
        titleRes = R.string.settings_group_contacts_sync,
        subtitleRes = R.string.settings_submenu_contacts_sync_sub,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_subgroup_contacts_account,
                descriptionRes = R.string.settings_subgroup_contacts_account_desc,
                items = listOf(
                    SettingsItem.CONTACTS_SYNC_ENABLED,
                    SettingsItem.CONTACTS_SYNC_NOW,
                    SettingsItem.CONTACTS_SYNC_PHOTOS,
                    SettingsItem.CONTACTS_SYNC_INTERVAL
                )
            )
        )
    ),
    ADVANCED(
        section = SettingsSection.SYSTEM_AND_SERVICES,
        titleRes = R.string.settings_group_advanced,
        subtitleRes = R.string.settings_submenu_advanced_sub,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_subgroup_edge_ai,
                descriptionRes = R.string.settings_subgroup_edge_ai_desc,
                items = listOf(
                    SettingsItem.EDGE_AI_ENABLED,
                    SettingsItem.EDGE_AI_MODELS,
                    SettingsItem.EDGE_AI_SKIP_SCREENSHOTS,
                    SettingsItem.EDGE_AI_REQUIRE_CHARGING_WIFI,
                    SettingsItem.EDGE_AI_INDEX_CONTROL
                )
            ),
            SettingsGroup(
                titleRes = R.string.settings_group_advanced,
                descriptionRes = R.string.settings_group_advanced_desc,
                items = listOf(
                    SettingsItem.NATIVE_LARGE_UPLOAD,
                    SettingsItem.DOWNLOAD_ALL,
                    SettingsItem.RE_LOGIN
                )
            )
        )
    ),
    ABOUT(
        section = SettingsSection.MORE,
        titleRes = R.string.settings_group_about,
        subtitleRes = R.string.settings_group_about_desc,
        groups = listOf(
            SettingsGroup(
                titleRes = R.string.settings_group_about,
                items = listOf(
                    SettingsItem.AUTO_CHECK_UPDATE,
                    SettingsItem.ABOUT
                )
            )
        )
    );

    companion object {
        fun fromName(name: String?): SettingsSubmenu? {
            if (name.isNullOrBlank()) return null
            return entries.firstOrNull { it.name == name }
        }
    }
}

/**
 * One clickable row in the top-level settings directory: either opens a [SettingsSubmenu]
 * or invokes a single-action [SettingsItem] directly in place (e.g. System Photo Picker / iCloud Web).
 */
sealed interface SettingsTopEntry {
    data class Submenu(val submenu: SettingsSubmenu) : SettingsTopEntry
    data class DirectItem(val item: SettingsItem) : SettingsTopEntry
}

/** One section block in the top-level settings directory. */
data class SettingsSectionSpec(
    val section: SettingsSection,
    val entries: List<SettingsTopEntry>
)

/**
 * Searchable representation of one settings item resolved in the current locale.
 * Pure data structure so filtering can be unit-tested on the JVM without Android Context.
 */
data class SettingsSearchCandidate(
    val item: SettingsItem,
    val title: String,
    val subtitle: String,
    val categoryLabel: String,
    val targetSubmenu: SettingsSubmenu?,
    val aliases: List<String> = emptyList()
)

/**
 * Declarative layout of the categorized settings screen.
 */
object SettingsCatalog {

    /** Top-level directory sections preserving original category names. */
    val sections: List<SettingsSectionSpec> = listOf(
        SettingsSectionSpec(
            section = SettingsSection.INTERFACE_DISPLAY,
            entries = listOf(
                SettingsTopEntry.Submenu(SettingsSubmenu.APPEARANCE),
                SettingsTopEntry.Submenu(SettingsSubmenu.NAVIGATION)
            )
        ),
        SettingsSectionSpec(
            section = SettingsSection.PHOTOS_AND_DRIVE,
            entries = listOf(
                SettingsTopEntry.Submenu(SettingsSubmenu.AUTO_BACKUP),
                SettingsTopEntry.Submenu(SettingsSubmenu.PHOTOS_LIBRARY),
                SettingsTopEntry.Submenu(SettingsSubmenu.DRIVE),
                SettingsTopEntry.Submenu(SettingsSubmenu.REMINDERS)
            )
        ),
        SettingsSectionSpec(
            section = SettingsSection.SYSTEM_AND_SERVICES,
            entries = listOf(
                SettingsTopEntry.Submenu(SettingsSubmenu.ICLOUD_STORAGE),
                SettingsTopEntry.DirectItem(SettingsItem.CLOUD_MEDIA_PROVIDER),
                SettingsTopEntry.Submenu(SettingsSubmenu.CALENDAR_SYNC),
                SettingsTopEntry.Submenu(SettingsSubmenu.CONTACTS_SYNC),
                SettingsTopEntry.DirectItem(SettingsItem.ICLOUD_WEB),
                SettingsTopEntry.Submenu(SettingsSubmenu.ADVANCED)
            )
        ),
        SettingsSectionSpec(
            section = SettingsSection.MORE,
            entries = listOf(
                SettingsTopEntry.DirectItem(SettingsItem.REPLAY_OOBE),
                SettingsTopEntry.Submenu(SettingsSubmenu.ABOUT)
            )
        )
    )

    /** Direct single-action items kept inline on the top-level directory. */
    val directItems: List<SettingsItem> = sections
        .flatMap { it.entries }
        .filterIsInstance<SettingsTopEntry.DirectItem>()
        .map { it.item }

    /** Maps every [SettingsItem] inside a submenu back to its owning [SettingsSubmenu]. */
    val itemToSubmenu: Map<SettingsItem, SettingsSubmenu> = buildMap {
        SettingsSubmenu.entries.forEach { submenu ->
            submenu.groups.forEach { group ->
                group.items.forEach { item ->
                    put(item, submenu)
                }
            }
        }
    }

    /** Multilingual search aliases to help users find settings by common keywords. */
    fun aliasesFor(item: SettingsItem): List<String> = when (item) {
        SettingsItem.ICLOUD_STORAGE -> listOf("icloud", "icloud+", "storage", "quota", "space", "family", "upgrade", "backup", "储存", "存储", "空间", "容量", "扩容", "家人", "方案", "升级")
        SettingsItem.ICLOUD_WEB -> listOf("icloud", "web", "网页", "官网")
        SettingsItem.APP_LANGUAGE -> listOf("language", "locale", "中文", "english", "语言")
        SettingsItem.UI_STYLE -> listOf("material", "miuix", "one ui", "hyperos", "风格", "主题")
        SettingsItem.MIUIX_BLUR -> listOf("blur", "glass", "毛玻璃", "高斯模糊")
        SettingsItem.MIUIX_FLOATING_NAV_BAR -> listOf("floating", "capsule", "悬浮", "胶囊", "底栏")
        SettingsItem.MIUIX_TILT_HIGHLIGHT -> listOf("gyro", "tilt", "流光", "陀螺仪")
        SettingsItem.THEME_MODE -> listOf("dark", "light", "night", "深色", "浅色", "暗黑")
        SettingsItem.DYNAMIC_COLOR -> listOf("monet", "wallpaper", "动态取色", "动态色彩", "壁纸")
        SettingsItem.COLOR_PALETTE -> listOf("palette", "hex", "rgb", "pink", "玫瑰粉", "调色板", "自定义", "配色")
        SettingsItem.DYNAMIC_ICON_BACKGROUND -> listOf("icon", "monet", "launcher", "图标", "桌面图标", "背景", "莫奈")
        SettingsItem.SHOW_ACCOUNT_AVATAR -> listOf("avatar", "头像")
        SettingsItem.CLOUD_MEDIA_PROVIDER -> listOf("shizuku", "photo picker", "云端媒体", "系统整合", "照片选择器")
        SettingsItem.FULL_SCAN -> listOf("scan", "reconcile", "全盘扫描", "对账")
        SettingsItem.DOWNLOAD_ALL -> listOf("export", "download", "下载全部", "导出")
        SettingsItem.RE_LOGIN -> listOf("login", "account", "cookie", "重登", "重新登录", "账号")
        SettingsItem.MONTH_COVER_PREVIEW -> listOf("cover", "封面", "年月")
        SettingsItem.LIVE_PHOTO_DOWNLOAD_FORMAT -> listOf("live photo", "motion photo", "xiaomi", "hyperos", "miui", "mvimg", "实况", "动态照片", "小米", "格式")
        SettingsItem.MAP_TILE_PROVIDER -> listOf("map", "tile", "amap", "osm", "openstreetmap", "opentopomap", "topo", "eox", "高德", "地形", "地图", "数据源", "提供商")
        SettingsItem.SCAN_FREQUENCY -> listOf("schedule", "periodic", "扫描频率", "自动扫描")
        SettingsItem.CUSTOM_INTERVAL -> listOf("interval", "间隔", "天数")
        SettingsItem.NAV_BAR_ITEMS -> listOf("tab", "bottom bar", "导航栏", "底栏", "备忘录", "查找")
        SettingsItem.BACKUP_CELLULAR_DATA -> listOf("cellular", "4g", "5g", "流量", "移动网络")
        SettingsItem.BACKUP_REQUIRE_CHARGING -> listOf("charging", "充电")
        SettingsItem.BACKUP_BATTERY_NOT_LOW -> listOf("battery", "低电量")
        SettingsItem.BACKUP_CONCURRENT_LIMIT -> listOf("concurrent", "并发", "线程")
        SettingsItem.BACKUP_NOTIFICATION -> listOf("notification", "通知")
        SettingsItem.NATIVE_LARGE_UPLOAD -> listOf("mmcs", "1gb", "大文件", "云上贵州", "原生上传")
        SettingsItem.EDGE_AI_ENABLED -> listOf("ai", "face", "pet", "ocr", "siglip", "端侧", "智能", "人脸", "宠物", "语义搜图", "文字识别")
        SettingsItem.EDGE_AI_MODELS -> listOf("ai", "model", "onnx", "download", "glint", "dinov2", "arcface", "模型", "下载", "离线", "旗舰", "均衡")
        SettingsItem.EDGE_AI_SKIP_SCREENSHOTS -> listOf("ai", "screenshot", "截图", "截屏", "过滤", "人物", "宠物")
        SettingsItem.EDGE_AI_REQUIRE_CHARGING_WIFI -> listOf("ai", "charging", "wifi", "充电", "扫描条件")
        SettingsItem.EDGE_AI_INDEX_CONTROL -> listOf("ai", "index", "scan", "索引", "聚类")
        SettingsItem.BATTERY_OPTIMIZATION -> listOf("doze", "battery", "电池优化", "白名单")
        SettingsItem.KEEP_BACKGROUND_ALIVE -> listOf("foreground", "保活", "后台")
        SettingsItem.PERIODIC_BACKUP_INTERVAL -> listOf("backup", "interval", "备份间隔", "定时")
        SettingsItem.DRIVE_DISPLAY_MODE -> listOf("drive", "grid", "list", "云盘", "列表", "网格")
        SettingsItem.DRIVE_SORT_FIELD -> listOf("drive", "sort", "排序")
        SettingsItem.DRIVE_SORT_ORDER -> listOf("drive", "asc", "desc", "正序", "倒序")
        SettingsItem.REMINDERS_EXACT_ALARM -> listOf("alarm", "exact", "reminder", "提醒", "闹钟", "精准闹钟")
        SettingsItem.REMINDERS_FULL_SCREEN -> listOf("fullscreen", "alarm", "ring", "全屏", "响铃", "强提醒")
        SettingsItem.REMINDERS_DEFAULT_STRONG_ALARM -> listOf("strong", "alarm", "ring", "强闹钟", "默认提醒")
        SettingsItem.REMINDERS_PRIORITY_ALARM_BINDING -> listOf("priority", "high", "alarm", "binding", "优先级", "绑定", "高优先级", "强闹钟")
        SettingsItem.REMINDERS_ALL_DAY_TIME -> listOf("allday", "time", "全天", "默认时间", "提醒时间")
        SettingsItem.REMINDERS_SYNC_INTERVAL -> listOf("reminders", "sync", "workmanager", "保活", "同步周期", "提醒同步")
        SettingsItem.CALENDAR_SYNC_ENABLED -> listOf("calendar", "google", "account", "sync", "日历", "行事历", "谷歌日历", "系统账号")
        SettingsItem.CALENDAR_SYNC_NOW -> listOf("calendar", "sync", "refresh", "日历", "立即同步")
        SettingsItem.CALENDAR_SYNC_RANGE -> listOf("calendar", "range", "window", "日历", "时间范围")
        SettingsItem.CALENDAR_SYNC_INTERVAL -> listOf("calendar", "interval", "schedule", "日历", "同步周期")
        SettingsItem.CONTACTS_SYNC_ENABLED -> listOf("contacts", "address book", "phonebook", "account", "sync", "联系人", "通讯录", "联络人", "系统账号")
        SettingsItem.CONTACTS_SYNC_NOW -> listOf("contacts", "sync", "refresh", "联系人", "通讯录", "立即同步")
        SettingsItem.CONTACTS_SYNC_PHOTOS -> listOf("contacts", "photo", "avatar", "联系人", "头像")
        SettingsItem.CONTACTS_SYNC_INTERVAL -> listOf("contacts", "interval", "schedule", "联系人", "同步周期")
        SettingsItem.AUTO_CHECK_UPDATE -> listOf("update", "version", "更新")
        SettingsItem.REPAIR_SCREENSHOT_TAGS -> listOf("screenshot", "repair", "tag", "subtype", "截屏", "截图", "修复", "标签")
        SettingsItem.CLEAR_THUMBNAIL_CACHE -> listOf("cache", "coil", "缓存", "清理")
        SettingsItem.REPLAY_OOBE -> listOf("oobe", "welcome", "guide", "onboarding", "新手", "引导", "欢迎", "向导")
        SettingsItem.ABOUT -> listOf("about", "github", "log", "诊断日志", "版本", "关于")
    }

    /**
     * Filters [candidates] by [query] (case-insensitive substring match across title, subtitle,
     * category label, and aliases). Blank queries return an empty list.
     */
    fun filterSearchCandidates(
        query: String,
        candidates: List<SettingsSearchCandidate>
    ): List<SettingsSearchCandidate> {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        return candidates.filter { candidate ->
            val haystack = buildString {
                append(candidate.title.lowercase())
                append(' ')
                append(candidate.subtitle.lowercase())
                append(' ')
                append(candidate.categoryLabel.lowercase())
                candidate.aliases.forEach { alias ->
                    append(' ')
                    append(alias.lowercase())
                }
            }
            tokens.all { token -> haystack.contains(token) }
        }
    }
}
