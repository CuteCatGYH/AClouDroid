# iCloud 原生备忘录开发路线图 (TODO_NOTES.md)

> **定位**：基于真机实测探针结论，按由简入难（**N0 → N1 → N2 → N3**）逐步用原生实现替换当前的 WebView 占位（[AppShell.kt](../app/src/main/java/app/acloudroid/qwq/ui/AppShell.kt) `AppDestination.Notes`）。
>
> **核心结论**：现代 iCloud 备忘录网页端（`notes3`）全部运行在 **CloudKit `ckdatabasews`（容器 `com.apple.notes`）+ `cvws` CDN** 之上，且网关在携带 `X-APPLE-WEBAUTH-PCS-Notes` 时**自动解密全部 `ENCRYPTED_BYTES` 字段**。

## 阶段总览

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| **N0** | 协议侦察与样本字典补齐（富文本、清单、表格、`#标签`、PaperKit、音频、锁定备忘录） | ✅ 完成（见 [REFERENCE.md](REFERENCE.md) §6） |
| **N1** | Go 协议与 `topotext` 解码 + `NotesDatabase` 离线缓存 + 全文搜索 + 自适应原生阅读器（三主题/大屏多栏/图片音频预览/网页兜底） | ✅ 完成（Go + JVM 单测与小米 Pad 5 真机实测通过） |
| **N2** | Go `topotext` CRDT 增量写回 + 原生富文本/清单/表格编辑 + 文件夹管理 + 块重排/迁移 + 附件与 `#标签` 上传 | ✅ 完成（Go + JVM 单测与三主题双设备实机验证通过） |
| **N3** | 共享协作（`shared` DB、共享文件夹/笔记权限与协作链接展示）、Mode 1 本地解锁、Mode 2 网页引导、PDF/Markdown 富文本导出、系统分享创建 (`ShareToNoteActivity`) | 🟡 主体完成（仅纯 HTTP 新建 `cloudkit.share` 需网页端 PCS 握手、PaperKit 保持高清只读预览） |

## N1 验收基线

1. **Go 协议层**：`CheckNotesZone`、`FetchNotesChanges`（支持 `private` 与 `shared`）、`LookupNotesRecords`、`topotext` Protobuf 解码（正确处理 UTF-16 code unit 偏移、CRDT 墓碑 `f4=1`、`U+FFFC` 附件与 `InlineAttachment` 锚点）。
2. **数据层**：独立 `NotesDatabase`（`icloud_notes.db`，无 `fallbackToDestructiveMigration()`）；`Note` + `Note_UserSpecific` 增量合并不互相覆写；识别 `Deleted == 1` 或 `Folder == TrashFolder-CloudKit` 为最近删除；接入 `DataMutationLock` 与 `AuthViewModel.logout()` 四阶段清洗。
3. **UI 与适应性**：`NotesScreen` 支持手机单栏（文件夹 → 列表 → 详情 + 预测返回手势）与平板/折叠屏多栏联动，全量走 `ui/design/` 适配 Material 3 / Miuix / One UI 及深浅色模式；原生渲染标题/格式/清单/标签/图片/音频（Media3）/涂鸦预览图（按深浅色匹配 `PreviewAppearances`）/表格摘要或网格，对锁定与复杂格式提供安全只读保护与认证网页版跳转。

## N2 增量状态记录（原生富文本/清单/表格编辑、文件夹与附件上传，✅ 已完成）

1. **Go `topotext` CRDT 序列化与 CloudKit 写接口（`go-core/notes_topotext.go`, `go-core/notes_write.go`）**：
   - 基于旧文本与新文本最长公共前后缀（prefix/suffix diff）对既有 `Substring` DAG 节点精准切片/标删（`f4=1`）并插入新 `clientReplicaUuid`（持久存于 Room `note_sync_state`）生成的连续 `Substring` 与单调递增 `VectorTimestamp`，保留未改动段的历史节点与远端协作者节点。
   - **关键实测结构**：`ParagraphStyle` 的 `indent` 位于 Wire tag **4**（tag 3 为 writingDirection），`Todo` 位于 tag **5**，`blockquote` 位于 tag **8`。
   - 新增 `SaveNote`、`ToggleNoteChecklist`、`ToggleNotePin`（自动解析 `ownerUserRecordName` 生成 `Note_UserSpecific::<owner>/Private::Notes::<owner>::<noteId>`）、`UpsertNoteFolder`（create / update / forceDelete）、`MoveOrTrashNote`、`DeleteNotesRecords`、`UploadNoteAttachment`（复用 `uploadFileToUrl` 直传 MMCS 后创建 `Media` + `Attachment`）、`CreateNoteInlineHashtag`。
   - 检查 CloudKit `records/modify` 在 HTTP 200 时单个 record 内返回的 `serverErrorCode == "CONFLICT"` 并映射为结构化 `CONFLICT` 错误码，`NotesRepository` 在写入/移动冲突时自动 `lookup` 刷新 `changeTag` 与 `textDataRawBase64` 后自动重试一次。

2. **Room v2 迁移与离线/冲突防护（`NotesDatabase.kt`, `NotesEntities.kt`, `NotesDao.kt`, `NotesRepository.kt`）**：
   - 新增显式 `MIGRATION_1_2`（无破坏性清空），补充 `ownerUserRecordName`、`textDataRawBase64`、`foldersModTime`、`userSpecificRecordName`、`userSpecificChangeTag`、`localDirty` 与 `clientReplicaUuid`。
   - `NotesDao.mergeServerNote` 保护未同步本地修改及 `MoveOrTrashNote` 返回缺少 `TextDataEncrypted` 时的正文/结构不丢失。

3. **三风格自适应原生编辑界面（`NoteEditorPane.kt`, `NoteEditorDocumentHelper.kt`, `NotesRichContentRenderer.kt`, `NotesScreen.kt`）**：
   - 阅读模式直接点击核对清单圆圈即刻同步 CloudKit；右下角新建按钮、文件夹新建/重命名/删除（删除自动迁出备忘录防止孤儿）、置顶/移动文件夹/移入废纸篓/恢复/永久删除二次确认；块级富文本编辑器完整支持 Pinyin/IME 预编辑、回车延续或退出列表、退格缩进递减与段落合并、`Aa` 格式面板（标题/小标题/副标题/正文/等宽 + 粗体/斜体/下划线/删除线/高亮 + 引用 + 缩进）、`#标签` 创建与照片/文件上传并即时种入本地缓存；并已完成 `MergeableData` 原生表格编辑、块级长按拖拽重排/跨笔记移动、编辑保持滚动位置及 OneUI 键盘避让修复。

## N3 共享协作、导出与安全边界记录（🟡 主体完成）

1. **共享备忘录与共享文件夹（`go-core/notes.go`, `NotesEntities.kt`, `NotesRepository.kt`, `NotesMultiPaneLayout.kt`）**：
   - 并发拉取 `com.apple.notes` 的 `private` 与 `shared` 数据库，解析 `cloudkit.share` 的 `ownerDisplayName`、`sharePermission`（`READ_ONLY` / `READ_WRITE`）、`participantsSummary`、`shortGUID` 与 `displayedHostname` 拼出 `shareUrl`；支持共享文件夹与单条共享笔记的「已共享」智能过滤视图、权限只读保护与协作修改写回；`togglePinNote` 内置 `ERR_CONFLICT` 自动重试。
2. **「共享与导出」弹窗（方案 A + PDF / Markdown，`NotesExportHelper.kt`, `NotesScreen.kt`, `NotesViewModel.kt`）**：
   - **iCloud 协作链接**：已共享笔记或共享文件夹内子笔记通过 `effectiveShareUrl` 自动区分单条链接与文件夹共享链接（`isFolderLevelShareUrl`），支持一键拷贝、系统发送链接与网页管理；未共享私有笔记提供「前往网页端开启协作共享」跳转 `NotesWebFallbackDialog` 并在关闭时自动刷新（规避纯 HTTP 创建 `cloudkit.share` 缺 PCS `invitedPCS` 密钥被拒的协议限制，详见 [REFERENCE.md](REFERENCE.md) §6.8）。
   - **文档导出**：支持「以 PDF 格式分享」「以 Markdown (.md) 分享」与「拷贝为 Markdown」，完整保留标题/正文/等宽代码块/引文/列表/核对清单/`#标签`/行内富文本样式/带边框表格/图片（自动读取 `ExifInterface` 旋转纠偏）/浅色涂鸦预览与音频卡片，未解锁的锁定备忘录先提示解锁后导出。
3. **系统接入与锁定备忘录**：
   - 新增桌面新建备忘录快捷方式（`shortcuts.xml`）与系统分享接收器（`ShareToNoteActivity`，支持新建或追加到现有备忘录）；
   - Mode 1 锁定备忘录支持本地密码解锁（仅纯内存暂存、切后台自动锁回），Mode 2 提供钥匙串端到端加密说明与网页端打开引导。
