# iCloud 原生提醒事项开发路线图 (TODO_REMINDERS.md)

> **定位**：基于真机只读探针结论（见 [REFERENCE.md](REFERENCE.md) §7），按 **R0 → R1 → R2 → R3** 分阶段以原生实现替换 [AppShell.kt](../app/src/main/java/app/acloudroid/qwq/ui/AppShell.kt) 中的 `AppDestination.Reminders` WebView 占位，并深度接入 Android 系统级精准闹钟、强提醒响铃与后台同步。
>
> **核心结论**：现代升级版 iCloud 提醒事项（`Account.DidFinishMigration = 1`）运行在 **CloudKit `ckdatabasews`（容器 `com.apple.reminders`）+ `cvws` CDN**，复用现有 `X-APPLE-WEBAUTH-PCS-Cloudkit` 自动解密全部 `ENCRYPTED_BYTES`；`TitleDocument` / `NotesDocument` 复用 `topotext` CRDT Protobuf（需兼容 GZIP + ZLIB 双压缩格式），字段冲突合并依赖 `ResolutionTokenMap`（CFAbsoluteTime），闹钟触发由 `Alarm` + `AlarmTrigger`（明文 JSON `DateComponentsData`）+ `DueDateResolutionTokenAsNonce` 驱动。

## 阶段总览

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| **R0** | 真机只读探针（端点、Cookie、Zone、RecordType 字典、`topotext` 双压缩、`ResolutionTokenMap`、`Alarm`/`AlarmTrigger` Nonce 破译） | ✅ 主体完成（见 [REFERENCE.md](REFERENCE.md) §7；重复/子任务/标签/分区可在实际样本出现后按字典扩展） |
| **R1** | Go 协议与写回引擎 + `RemindersDatabase` 离线库 + 系统精准闹钟（普通通知含快捷完成/推迟 + 强闹钟 `setAlarmClock` 全屏持续响铃）+ 后台同步（复用常驻服务 / WorkManager 定时降级）+ 三主题自适应原生 UI + 设置与权限引导 | ✅ 已完成（Go `-race` + JVM 单测全绿，小米 Pad 5 真机实测 4 列表 / 33 条 GZIP+ZLIB 提醒同步与三主题界面通过） |
| **R2** | 重复提醒（每日/周/月/年/自定义间隔与结束日期勾选推进下一期）、子任务层级（展示/折叠/勾选/新建）、图片与 URL 附件（点击直达浏览器）、桌面小组件（`RemindersAppWidgetProvider` 一键勾选/刷新/新建）、桌面快捷方式（`ACTION_NEW_REMINDER`） | ✅ 已完成（Go `-race` + JVM 单测全绿，小米 Pad 5 真机实测 `MIGRATION_1_2` 无损升级与同步通过） |
| **R3** | `#标签`（含共享提醒跨库个人标签 `SharedToMeReminderCKIdentifier`）、提前提醒（`DueDateDeltaAlertsData` 解析/写回 + 本地精准闹钟先响提前提醒再接续正点提醒）、列表 Emoji 图标（`BadgeEmblem`）、列表内手动排序写回（`ReorderRemindersInList`）、**iOS 26 / macOS 26「紧急」闹钟**（`UrgentPresentationAlarmsChecksum` 精准识别 + 自动强闹钟 + 2×3 仪表盘「紧急」分类）、**共享列表协作**（`shared` DB 多 Zone 增量同步与自动裁剪、`atomic=false` 写回、`cloudkit.share` 成员与只读权限控制、复制/分享协作链接、`Assignment` 指派成员读写）、位置/车载/发信息触发器只读展示与保存防误删；**剩余延后项**：地理围栏本地触发 | ✅ 除地理围栏外全部完成（Go `-race` + JVM 单测全绿，小米 Pad 5 真机实测 `MIGRATION_2_3`、共享列表 `雨` 与紧急提醒 `我思考` 全部验证通过） |

## R1 验收基线

1. **Go 协议层（`go-core/reminders.go`, `go-core/reminders_write.go`, `go-core/reminders_test.go`）**：
   - `notes_topotext.go` 支持按魔数自适应解压 **GZIP（`1f 8b`）** 与 **ZLIB（`78 01/5e/9c/da`）**，兼容 iOS 与 iCloud 网页端双来源记录。
   - 导出 `CheckRemindersZone`、`FetchRemindersChanges`、`LookupRemindersRecords`、`SaveReminder`、`ToggleReminderComplete`、`DeleteReminder`、`UpsertReminderList`、`UploadReminderAttachment`。
   - 写回完整维护 `ResolutionTokenMap`（`CFAbsoluteTime = UnixSec - 978307200` + 递增 `counter` + `replicaID`），以及 `Alarm` / `AlarmTrigger` 的原子创建、更新、软删除与 `DueDateResolutionTokenAsNonce = dueDateCounter * 1e11 + dueDateModTime`。
   - 完整解析单条 `CONFLICT` 响应码供 Kotlin 侧自动 `lookup` 刷新重试。
2. **Android 数据层（`feature/reminders/data/`）**：
   - 独立 `RemindersDatabase`（`icloud_reminders.db`，无 `fallbackToDestructiveMigration()`），含列表、提醒、闹钟/触发器、附件、重复规则与同步状态表；本地扩展字段保留每条提醒的「强闹钟模式」开关与本地推迟状态。
   - 接入 `AuthViewModel.logout()` 四阶段清洗（阻断 → 清库与取消全部已调度系统闹钟 → 释放守卫）。
3. **Android 系统闹钟与后台同步（`feature/reminders/alarm/`, `feature/reminders/work/`）**：
   - **普通提醒模式**：`AlarmManager.setExactAndAllowWhileIdle()` → 高优先级通知渠道（Heads-up），支持通知栏直接点「完成」「推迟 15 分钟」「推迟 1 小时」并后台写回 iCloud。
   - **强闹钟模式**：`AlarmManager.setAlarmClock()`（最高优先级穿透 Doze）→ 锁屏亮屏全屏响铃页（`ReminderAlarmActivity` + `ReminderAlarmService` 使用 `AudioAttributes.USAGE_ALARM` 持续响铃与震动，支持关闭/推迟/直接完成；Android 14+ 未授予 `USE_FULL_SCREEN_INTENT` 时自动降级高优先级通知并引导授权）。
   - **状态自愈**：注册 `BOOT_COMPLETED` / `LOCKED_BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` / `TIME_SET` / `TIMEZONE_CHANGED` / `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` 重建所有未来提醒闹钟。
   - **后台同步双模**：复用 `KeepAliveBackupService`（启用后台常驻时由常驻服务内协程按设定周期增量同步并重排闹钟）；未启用后台常驻时自动切换 `WorkManager` `RemindersSyncWorker`（可配置周期：15m / 30m / 1h / 2h / 6h / 关闭）。
4. **三主题原生 UI 与设置（`feature/reminders/ui/`, `ui/settings/`）**：
   - 全量走 `ui/design/` 适配 Material 3 / Miuix / One UI 及深浅色模式与手机单栏 / 平板多栏布局。
   - 智能汇总卡片（今天 / 计划 / 全部 / 旗标 / 已完成）+ 列表管理（增删改色）+ 提醒列表与完整编辑弹窗（标题/备注/列表/日期时间/全天/强闹钟开关/重复规则/旗标/优先级/图片附件/位置文案只读展示）+ 权限状态横幅与一键跳转设置。
   - 设置页新增「提醒事项」子菜单：精准闹钟权限、全屏响铃权限、默认提醒方式、全天提醒默认时刻、定期同步周期。
