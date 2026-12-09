# iCloud 系统日历同步开发路线图 (TODO_CALENDAR.md)

> **定位**：通过 Android 标准 `AccountManager` + `SyncAdapter` + `CalendarContract`（`com.android.calendar`）在系统中创建 iCloud 日历账号，让小米日历、三星日历、Google 日历等原生日历 App 无缝展示并双向同步 iCloud 日历、受邀人与日程提醒。
>
> **核心结论**：经真机受控探针实测（见 [REFERENCE.md](REFERENCE.md) §8），iCloud 日历通过现有 WebView Cookie 直接访问 `webservices["calendar"]`（`pXX-calendarws.icloud.com[.cn]`）纯 JSON REST 接口，**零额外登录、零新增 PCS Cookie、零 Shizuku/白名单依赖**。

## 阶段总览

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| **C0** | 真机协议探针（验证 `calendarws` vs CalDAV vs CloudKit；实测 `/ca/allcollections`、`/ca/events`、`/ca/eventdetail`、全天/多日全天闭区间规范、`endDate[6]` 反转陷阱、`Alarm.measurement` JSON 对象、顶层 `Invitee[]`/`Recurrence[]` 与 `methodOverride=PUT|DELETE` 写删通道） | ✅ 已完成（见 [REFERENCE.md](REFERENCE.md) §8） |
| **C1** | **系统日历账号与下行同步 MVP**：Go `calendarws` 读接口 + `ICloudCalendarAuthenticatorService` + `ICloudCalendarSyncService` + `CalendarProviderWriter`（`CAL_SYNC2/3` `ctag`/`etag` 两级增量 diff + UTC 全天开区间映射 + 提醒写入）+ 设置页「系统日历同步」子菜单 + `logout()` 自动移除系统账号 | ✅ 已完成（Go `-race` + JVM 单测全绿，双机端到端验证通过） |
| **C2** | **双向同步、受邀人、附件附注、原生重复规则与全天候即时同步**：个人可写日历升级 `CAL_ACCESS_OWNER` 与 `supportsUploading="true"`；`UpsertCalendarEvent`/`DeleteCalendarEvent`（更新前自动读回并保护原附件/受邀人/地图链接）；原生 `CalendarContract.Attendees` 写入与附件摘要附注（上行自动剥离 `--- iCloud 链接 ---` 与 `--- iCloud 附件 ---` 合成块防重复）；RFC 5545 `RRULE` ↔ `calendarws Recurrence[]` 双向编解码；三层即时上行（1s `Events+Reminders` `ContentObserver` + 独立内核级 `CalendarContentTriggerWorker` + 系统 `SyncAdapter`）；默认 30 分钟自动同步周期并对齐提醒事项后台常驻（支持 5 分钟间隔） | ✅ 已完成（Go `-race` + JVM 单测全绿；小米 Pad 5 实机零人工干预完成新建 2.1s / 编辑 1.2s / 删除 1.8s 自动上行闭环；小米 & 三星双机实测通过） |

## 验收基线

1. **Go 协议层（`go-core/calendar.go`, `go-core/calendar_write.go`, `go-core/calendar_test.go`, `go-core/account.go`, `go-core/session.go`, `go-core/core.go`）**：
   - `/validate` 路由表提取并规范化 `CalendarwsURL`（回写 `Session.CalendarwsURL` 并在 `GetSessionStateSummary()` 暴露 `hasCalendarEndpoint`）。
   - 导出 `FetchCalendarCollections`、`FetchCalendarEvents`、`FetchCalendarEventDetail`、`UpsertCalendarEvent`、`DeleteCalendarEvent`。
   - 内置 `Alarm` 按 `guid` 去重、`json.RawMessage` 双格式 `measurement` 解码、忽略反转 `endDate[6]`（写入精确编码 `1440 - endMin`）、顶层 `Invitee[]`/`Recurrence[]` 关联与 `RRULE` 双向编解码；更新既有日程前自动读回原记录以保护附件、受邀人与地图元数据，并防御性剥离旧版备注尾部的重复 URL。
2. **Android 系统账号与同步层（`feature/calendar/`）**：
   - 按 `buildType` 隔离 `calendar_account_type`（`app.acloudroid.qwq.calendar` / `app.acloudroid.qwq.debug.calendar`），Debug 与 Release 同机共存不冲突。
   - `ICloudCalendarAuthenticatorService` + `ICloudCalendarSyncService` 运行在主进程（避免多进程 `EncryptedSharedPreferences`/Go Session 竞态）。
   - `CalendarProviderWriter` 使用 `CALLER_IS_SYNCADAPTER=true` 写入 `CalendarContract.Calendars`（可写个人日历 `CAL_ACCESS_OWNER`，只读/订阅日历 `CAL_ACCESS_READ`；`0xFFRRGGBB` 满不透明度颜色；`CAL_SYNC2/3` 存 `ctag`/`etag` 避免 `CAL_SYNC1` 触发多余 `FEED` 同步）、`Events`（全天 UTC 开区间、重复主事件 `RRULE` + `DURATION` + `DTEND=null`）、`Reminders` 与 `Attendees`。
   - 每次同步严格遵循 **先上行（`DIRTY=1`/`DELETED=1`）→ 再下行对账**，避免覆盖未上传本地改动。
3. **即时同步、后台保活与生命周期**：
   - **即时上行**：进程存活期由 `Events + Reminders` 1s 防抖 `ContentObserver` 秒推；App 被划掉/杀进程后由独立工作名 `icloud_calendar_content_trigger_sync` 的 `CalendarContentTriggerWorker`（`JobScheduler` `addContentUriTrigger`，1~4s 延迟）拉起上行并自动续挂；开机/升级经 `ReminderBootReceiver` 恢复。
   - **周期同步**：默认 30 分钟；开启「保持后台常驻」时托管给 `KeepAliveBackupService` 并解锁 **每 5 分钟**选项，关闭常驻时回落 WorkManager（≥15 分钟）与系统 `SyncAdapter`。
   - **退出登录清洗**：接入 `AuthViewModel.logout()` 四阶段清洗（`beginWipe` → `removeAllAccounts` 级联清日历 → `endWipe`），退出或换号零残留。
