# iCloud 原生备忘录开发路线图 (TODO_NOTES.md)

> **定位**：基于真机实测探针结论，按由简入难（**N0 → N1 → N2 → N3**）逐步用原生实现替换当前的 WebView 占位（[AppShell.kt](../app/src/main/java/app/acloudroid/qwq/ui/AppShell.kt) `AppDestination.Notes`）。
>
> **核心结论**：现代 iCloud 备忘录网页端（`notes3`）全部运行在 **CloudKit `ckdatabasews`（容器 `com.apple.notes`）+ `cvws` CDN** 之上，且网关在携带 `X-APPLE-WEBAUTH-PCS-Notes` 时**自动解密全部 `ENCRYPTED_BYTES` 字段**。

## 阶段总览

| 阶段 | 内容 | 状态 |
| --- | --- | --- |
| **N0** | 协议侦察与样本字典补齐（富文本、清单、表格、`#标签`、PaperKit、音频、锁定备忘录） | ✅ 完成（见 [REFERENCE.md](REFERENCE.md) §6） |
| **N1** | Go 协议与 `topotext` 解码 + `NotesDatabase` 离线缓存 + 全文搜索 + 自适应原生阅读器（三主题/大屏多栏/图片音频预览/网页兜底） | ✅ 完成（Go + JVM 单测与小米 Pad 5 真机实测通过） |
| **N2** | Go `topotext` CRDT 增量写回 + 原生富文本/清单编辑 + 文件夹管理 + 图片/文件附件上传 | ⏳ 待 N1 验收后 |
| **N3** | 表格原生编辑（`MergeableData` CRDT）、共享协作（`shared` DB / `cksharews`）、锁定备忘录本地解锁、系统分享创建 | ⏳ 后期 |

## N1 验收基线

1. **Go 协议层**：`CheckNotesZone`、`FetchNotesChanges`（支持 `private` 与 `shared`）、`LookupNotesRecords`、`topotext` Protobuf 解码（正确处理 UTF-16 code unit 偏移、CRDT 墓碑 `f4=1`、`U+FFFC` 附件与 `InlineAttachment` 锚点）。
2. **数据层**：独立 `NotesDatabase`（`icloud_notes.db`，无 `fallbackToDestructiveMigration()`）；`Note` + `Note_UserSpecific` 增量合并不互相覆写；识别 `Deleted == 1` 或 `Folder == TrashFolder-CloudKit` 为最近删除；接入 `DataMutationLock` 与 `AuthViewModel.logout()` 四阶段清洗。
3. **UI 与适应性**：`NotesScreen` 支持手机单栏（文件夹 → 列表 → 详情 + 预测返回手势）与平板/折叠屏多栏联动，全量走 `ui/design/` 适配 Material 3 / Miuix / One UI 及深浅色模式；原生渲染标题/格式/清单/标签/图片/音频（Media3）/涂鸦预览图（按深浅色匹配 `PreviewAppearances`）/表格摘要或网格，对锁定与复杂格式提供安全只读保护与认证网页版跳转。

## N2 增量状态记录（原生富文本编辑 / 清单 / 文件夹 / 附件上传，已完成实现与单测）

1. **Go `topotext` CRDT 序列化与 CloudKit 写接口（`go-core/notes_topotext.go`, `go-core/notes_write.go`）**：
   - 基于旧文本与新文本最长公共前后缀（prefix/suffix diff）对既有 `Substring` DAG 节点精准切片/标删（`f4=1`）并插入新 `clientReplicaUuid`（持久存于 Room `note_sync_state`）生成的连续 `Substring` 与单调递增 `VectorTimestamp`，保留未改动段的历史节点与远端协作者节点。
   - **关键实测结构**：`ParagraphStyle` 的 `indent` 位于 Wire tag **4**（tag 3 为 writingDirection），`Todo` 位于 tag **5**，`blockquote` 位于 tag **8`。
   - 新增 `SaveNote`、`ToggleNoteChecklist`、`ToggleNotePin`（自动解析 `ownerUserRecordName` 生成 `Note_UserSpecific::<owner>/Private::Notes::<owner>::<noteId>`）、`UpsertNoteFolder`（create / update / forceDelete）、`MoveOrTrashNote`、`DeleteNotesRecords`、`UploadNoteAttachment`（复用 `uploadFileToUrl` 直传 MMCS 后创建 `Media` + `Attachment`）、`CreateNoteInlineHashtag`。
   - 检查 CloudKit `records/modify` 在 HTTP 200 时单个 record 内返回的 `serverErrorCode == "CONFLICT"` 并映射为结构化 `CONFLICT` 错误码，`NotesRepository` 在写入/移动冲突时自动 `lookup` 刷新 `changeTag` 与 `textDataRawBase64` 后自动重试一次。

2. **Room v2 迁移与离线/冲突防护（`NotesDatabase.kt`, `NotesEntities.kt`, `NotesDao.kt`, `NotesRepository.kt`）**：
   - 新增显式 `MIGRATION_1_2`（无破坏性清空），补充 `ownerUserRecordName`、`textDataRawBase64`、`foldersModTime`、`userSpecificRecordName`、`userSpecificChangeTag`、`localDirty` 与 `clientReplicaUuid`。
   - `NotesDao.mergeServerNote` 保护未同步本地修改及 `MoveOrTrashNote` 返回缺少 `TextDataEncrypted` 时的正文/结构不丢失。

3. **三风格自适应原生编辑界面（`NoteEditorPane.kt`, `NoteEditorDocumentHelper.kt`, `NotesRichContentRenderer.kt`, `NotesScreen.kt`）**：
   - 阅读模式直接点击核对清单圆圈即刻同步 CloudKit；右下角新建按钮、文件夹新建/重命名/删除（删除自动迁出备忘录防止孤儿）、置顶/移动文件夹/移入废纸篓/恢复/永久删除二次确认；块级富文本编辑器完整支持 Pinyin/IME 预编辑、回车延续或退出列表、退格缩进递减与段落合并、`Aa` 格式面板（标题/小标题/副标题/正文/等宽 + 粗体/斜体/下划线/删除线/高亮 + 引用 + 缩进）、`#标签` 创建与照片/文件上传并即时种入本地缓存。
