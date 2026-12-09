# iCloud 系统联系人同步开发路线图 (TODO_CONTACTS.md)

> **定位**：与系统日历共享**单一统一 Android `iCloud` 系统账号**（同 Google 账号体验），通过 `AccountManager` + `SyncAdapter`（`com.android.contacts`）+ `ContactsContract` 将 iCloud 联系人、分组与高清头像无缝双向同步至小米联系人、三星联系人、Google 联系人等原生系统通讯录 App。
>
> **核心结论**：经真机受控探针实测（见 [REFERENCE.md](REFERENCE.md) §9），iCloud 联系人通过现有 WebView Cookie 直接访问 `webservices["contacts"]`（`pXX-contactsws.icloud.com[.cn]`）REST JSON 接口与 `gateway.icloud.com[.cn]` 头像下载通道，**零额外登录、零 App 专用密码、零 Shizuku 依赖**。

## 阶段总览

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| **K0** | 真机协议探针（验证 `contactsws` vs CardDAV vs `contactsweb` vs `uploadimagews`；实测 `/co/startup`、`/co/changeset` `200 {}` / `420` 语义、`/co/contacts/card` 与 `/co/groups/card` 全套 CRUD、必传 `order`/`locale` 参数、PUT 整卡覆盖语义、头像下载与丰富自定义标签） | ✅ 已完成（见 [REFERENCE.md](REFERENCE.md) §9） |
| **K1** | **统一单一系统账号（方案 B）与下行同步**：升级 `ICloudSystemAccountManager` 让日历与联系人共享同一个 `iCloud` 系统账号（按 Authority 独立启停清理，仅双方均关或退登时移除账号）；Go `contactsws` 读接口与头像下载；`ContactsProviderWriter`（`Settings.UNGROUPED_VISIBLE=1`、`Groups` + `GroupMembership`、分片 `applyBatch`、`DisplayPhoto` 高清头像写入并清 `DIRTY=0`）；设置页「系统联系人同步」子菜单（含缺权自动拉起授权 / 静默拒绝跳系统设置 / `ON_RESUME` 自动刷新） | ✅ 已完成（Go `-race` + 493 JVM 单测全绿，小米 & 三星双机验证通过） |
| **K2** | **双向同步、合并保真与全天候即时上行**：Go `UpsertContact`（更新前基于原 `rawCardJson` 合并保护云端 `photo`/`profiles`/`whitelisted`/`nonGregorianBirthday`）、`DeleteContacts`、`UpsertContactGroup`、`DeleteContactGroup`；防写后 300ms 读延迟保护（上行后信任权威响应 `syncToken`/`etag` + 15s 近期上行保护窗）；三层即时上行（1.5s 防抖 `RawContacts+Groups` `ContentObserver` + 独立内核级 `ContactsContentTriggerWorker` + 系统 `SyncAdapter`）；默认 30 分钟自动同步周期并对齐后台常驻（支持 5 分钟间隔）；接入 `AuthViewModel.logout()` 四阶段清洗 | ✅ 已完成（小米 Pad 5 & 三星 SM-F9760 双机端到端新建/编辑/删除闭环实测通过） |

## 验收基线

1. **Go 协议层（`go-core/contacts.go`, `go-core/contacts_write.go`, `go-core/contacts_test.go`, `go-core/account.go`, `go-core/session.go`, `go-core/core.go`）**：
   - `/validate` 路由表提取并规范化 `ContactswsURL`（并在 `GetSessionStateSummary()` 暴露 `hasContactsEndpoint`）。
   - 导出 `FetchContactsStartup`、`CheckContactsChangeset`、`FetchContactPhotoBase64`、`UpsertContact`、`DeleteContacts`、`UpsertContactGroup`、`DeleteContactGroup`。
   - 所有请求统一附带必传参数 `order=last,first` 与 `locale`；`CheckContactsChangeset` 将 `200 {}` 识别为零流量无变更、`420` 识别为触发全量对账；`UpsertContact` 更新前自动以原 `rawCardJson`（缺失时查云端兜底）为基底合并，防止误清云端 `photo`、`profiles`、`whitelisted` 等专有字段。
2. **统一系统账号与 Android 同步层（`feature/account/`, `feature/contacts/`）**：
   - 方案 B 单一账号：同一 `iCloud` 系统账号下同时挂载 `com.android.calendar` 与 `com.android.contacts` 两个主进程 `SyncAdapter`，在系统「设置 → 账号」中呈现与 Google 账号一致的原生双开关体验。
   - 独立关闭日历或联系人仅清理对应 Provider 数据并停用对应 Authority，绝不误删另一模块数据；仅在两者均关闭或退出登录时移除系统账号。
   - 在 `ICloudContactsSyncService` 挂载完整符合 AOSP `BaseAccountType` 校验规则的 `android.provider.CONTACTS_STRUCTURE`（`res/xml/contacts.xml`，包含完整 `<EditSchema>`，单值 `DataKind` 必须使用 `maxOccurs="1"`，且 `kind="name"` 必须声明全部 7 个 `supports*` 属性），使三星/小米/Google 通讯录将 `iCloud` 识别为原生可写账号并展示在「按存储位置查看」与新建联系人存储位置选择器中；同时显式写入 `ContactsContract.Settings.UNGROUPED_VISIBLE = 1`。
   - 写入 `DisplayPhoto` 流后立即显式清 `RawContacts.DIRTY = 0`（规避 AOSP `ContactsProvider2` 忽略 `CALLER_IS_SYNCADAPTER` 的陷阱）；单批 `applyBatch` 上限 180 ops 防 Binder `TransactionTooLargeException`。
3. **即时同步、后台保活与已知边界**：
   - **即时上行**：1.5s 防抖进程内 `ContentObserver` + 独立工作名 `icloud_contacts_content_trigger_sync` 的 `ContactsContentTriggerWorker`（1~4s 延迟，杀进程仍可用）+ 系统 `SyncAdapter`；开机/升级经 `ReminderBootReceiver` 恢复。
   - **周期同步**：默认 30 分钟；开启「保持后台常驻」时托管给 `KeepAliveBackupService` 并解锁 **每 5 分钟**选项，关闭常驻时回落 WorkManager（≥15 分钟）。
   - **头像双向同步**：已完整支持高清头像双向同步——下行通过 `gateway.icloud.com[.cn]` 写入 `DisplayPhoto`；上行按苹果官方 `contacts2` 编码规范将本地 `DisplayPhoto` 压缩为 `<= 229,376` 字符的 `data:image/jpeg;base64,...` 内联 `photo.url` + `crop` 提交至 `/co/contacts/card`（支持新建上传、更换更新、删除移除及基于本地 SHA-256 哈希防重复上传）。
