# 核心参考开源项目 (GitHub 源码对照表)

> 在开发 Go 协议层与 Android 特性适配时，无需从零抓包，请直接对照以下成熟开源项目的实现逻辑。
>
> 返回 [TODO.md](TODO.md)

---

## 1. Go 语言底座与会话管理 (直接复用/移植)

### [rclone/rclone](https://github.com/rclone/rclone)

- **重点参考路径**：[`backend/iclouddrive/api`](https://github.com/rclone/rclone/tree/master/backend/iclouddrive/api)
- **参考价值**：已用 Go 完整实现 iCloud 的 `Session` 管理、`Trust Token` 自动续期、PCS (Protected Cloud Storage) Cookie 握手以及 HTTP 请求头伪装。
- **注意**：`rclone` 目前仅实现了云盘（`iclouddrive`），未内置照片后端，因此我们只抽取其 `api` 包作为底层网络与鉴权底座。

**本项目已复用点**：

- `Session` 结构设计（见 [ISS-001](CHANGELOG_ISSUES.md#iss-001-cookie-值双引号未剥离导致-go-静默丢弃全部凭证)）
- `/setup/ws/1/validate` 握手流程（见 [ISS-002](CHANGELOG_ISSUES.md#iss-002-accountlogin-调用顺序错误返回-400-missing-apple_id-field)）
- `tap()` Token 静默刷新流程（**尚未移植**，见 TODO Phase 1 遗留项）

---

## 2. CloudKit (`ckdatabasews`) 照片协议逆向字典

### [icloud-photos-downloader/icloud_photos_downloader (`icloudpd`)](https://github.com/icloud-photos-downloader/icloud_photos_downloader)

- **重点参考路径**：`src/pyicloud_ipd/services/photos.py`
- **参考价值**：目前社区维护最活跃的 iCloud 照片同步工具。完美展示了如何处理国区（`icloud.com.cn`）路由、CloudKit `PrimarySync` 分区初始化、游标分页拉取以及 Live Photo 下载。
- **本项目用途**：Phase 2 的 `/records/query` 分页实现、Phase 4 的 Live Photo 下载

### [picklepete/pyicloud](https://github.com/picklepete/pyicloud)

- **重点参考路径**：`pyicloud/services/photos.py`
- **参考价值**：Python 版 iCloud 协议鼻祖，适合快速查阅 `CPLAsset` 与 `CPLMaster` 的 JSON 字段映射关系。
- **本项目用途**：字段字典速查

### [steilerDev/icloud-photos-sync](https://github.com/steilerDev/icloud-photos-sync)

- **参考价值**：展示了如何利用 CloudKit 的 `syncToken` / `zoneChangeToken` 获取增量变更（Delta Sync），而非每次全量遍历图库。
- **本项目用途**：Phase 2 增量同步实现

---

## 2A. 本项目实测的字段字典 (云上贵州账号)

> **来源**：2026-10 在真实账号上跑的一次性探针（`/records/lookup` **不带 `desiredKeys`**，
> 以探针服务器实际存储的全部字段）。所有结论均为实测，非推测。
> 探针代码已删除，结论保留在本节。

### 2A.1 `CPLMaster` 完整字段列表

从一条真实照片的 master 记录中实测到 32 个字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `recordName` | string | 主键，对应项目中的 `masterId` |
| `itemType` | string | UTI，如 `public.heic` / `public.jpeg` |
| `filenameEnc` | base64 | 文件名（需 base64 解码） |
| `originalOrientation` | int | 原始旋转角 |
| `importDate` | date | 导入 iCloud 的时间 |
| `originalCreationDate` | date | **拍摄时间（EXIF 原始）** |
| `recordModificationDate` | date | 记录最后修改时间 |
| **`mediaMetaDataEnc`** | base64 | **EXIF/GPS 元数据（binary plist）→ 见 2A.2** |
| **`mediaMetaDataType`** | string | 固定为 `CGImageProperties` |
| **`resOriginalFingerprint`** | string | **原图指纹 = `recordName` = MMCS `fileChecksum`**（21 字节 Base64，见 §3A.4） |
| `resJPEGMedFingerprint` | string | 中图指纹 |
| `resJPEGThumbFingerprint` | string | 缩略图指纹 |
| `resOriginalRes` / `resJPEGMedRes` / `resJPEGThumbRes` | ASSETID | 三类资源（见 2A.3） |
| `resOriginalWidth/Height` | int | 原图尺寸 |
| `resJPEGMedWidth/Height` | int | 中图尺寸 |
| `resJPEGThumbWidth/Height` | int | 缩略图尺寸 |
| `resOriginalFileType` / `resJPEGMedFileType` / `resJPEGThumbFileType` | string | MIME |
| `resOriginalFileSize` / `resJPEGMedFileSize` / `resJPEGThumbFileSize` | int | 字节数 |
| `dataClassType` | int | 数据分类（照片/视频） |
| `videoFrameRate` | int | 视频帧率 |
| `fullSizeJPEGSource` | string | 全尺寸 JPEG 来源 |
| `importedBy` | ref | 导入设备/应用引用 |
| `importedByBundleIdentifierEnc` | base64 | **导入应用 Bundle ID**（可用于分类） |
| `importedByDisplayNameEnc` | base64 | 导入应用显示名 |

> [!NOTE]
> `mediaMetaDataEnc` 是 **精简后的元数据**（实测 742~3859 字节），不是完整 EXIF 块。
> Apple 只保留了展示需要的子集，这反而降低了传输与解析开销。

### 2A.2 `mediaMetaDataEnc` 内部结构

- **编码**：base64 外层，解出后是 **binary plist**（魔数 `bplist00`）
- **顶层字典**：与 Apple `CGImageProperties` 常量同构

| 子字典 | 实测包含的键 |
| --- | --- |
| `{TIFF}` | `Model`、`DateTime`、`ResolutionUnit`、`XResolution`、`YResolution`、`PixelXDimension`、`PixelYDimension` |
| `{Exif}` | `DateTimeOriginal`、`FNumber`、`ExposureTime`、`ISOSpeedRatings`、`FocalLength`、`FocalLenIn35mmFilm`、`LensModel`、`BrightnessValue`、`ExposureBiasValue`、`Make`、`Model` |
| `{GPS}` | `Latitude`、`Longitude`、`Altitude`、`Speed`、`ImgDirection`、`HPositioningError`、`DateStamp`、`TimeStamp` |
| `{PNG}` | `DPIWidth`、`DPIHeight`、`ColorModel`、`ProfileName`、`Orientation` |
| 其他 | `{IPTC}`、`PrimaryImage`、`Headroom`、`Depth` |

**实测样本分布**（扫描 25 条记录）：

| 类型 | 字节数 | 是否带 `{GPS}` | 数量 |
| --- | --- | --- | --- |
| 相机拍摄（开启定位） | 3775~3859 | 是 | 8 条 |
| 截图 / 未开定位 | 742~1035 | 否 | 17 条 |

> [!IMPORTANT]
> **`{GPS}` 字典不是必然存在的。** 截图、或拍摄时关闭了定位服务的照片都没有。
> 任何详情面板必须按字段存在性条件渲染，不能假设 GPS 恒有。

### 2A.3 资源对象（ASSETID）的子键

```json
"resOriginalRes": ["size", "wrappingKey", "referenceChecksum", "downloadURL", "fileChecksum"]
```

| 子键 | 用途 |
| --- | --- |
| `downloadURL` | 临时直链，寿命 ~15-18 分钟（见 [ISS-026](CHANGELOG_ISSUES.md#iss-026)） |
| `size` | 字节数 |
| `fileChecksum` | 内容校验和 |
| `referenceChecksum` | 引用校验和 |
| `wrappingKey` | 加密密钥材料 |

### 2A.4 `CPLAsset` 上的位置字段

除 master 的 EXIF 之外，`CPLAsset` 自身还带：

```
assetDate, masterRef, locationEnc
```

> [!TIP]
> `locationEnc` 是**独立的位置字段**。只需判断“有没有位置”而不需要解码整个 plist 时，
> 直接读它即可，无需解析 `mediaMetaDataEnc`。

### 2A.5 对后续功能的影响

| 功能 | 数据来源 | 可行性 |
| --- | --- | --- |
| 照片详情面板 | `mediaMetaDataEnc` | ✅ 光圈/快门/ISO/焦距/镜头 + GPS |
| 列表位置标记 | `CPLAsset.locationEnc` | ✅ 无需解码 plist |
| **Phase 3 上传查重** | 本地指纹索引 + `photo_assets.masterId` + `/records/lookup` | ✅ 已闭环（两阶段，见 §3A.4） |
| Albums 按来源分类 | `importedByBundleIdentifierEnc` | ✅ 区分拍摄 vs 导入 |

**唯一未解决的工程问题**：Go 标准库没有 binary plist 解析器。
建议引入 [`howett.net/plist`](https://pkg.go.dev/howett.net/plist)（纯 Go、无 CGO，兼容 gomobile）。

---

## 2B. CloudKit 相簿、智能相簿、人物与回忆实测扩展字典（P0 探针结论，2026-12-12）

> 基于云上贵州真机账号（17,987 个 `CPLAsset`、39 个 `CPLAlbum`、1,216 个 `CPLContainerRelation`、122 个 `CPLPerson`、117 个 `CPLFaceCrop`、669 个 `CPLMemory`）四轮只读探针实测验证，所有字段名与枚举均经真实请求返回确认。

### 2B.1 查询视图（`records/query`）与全量增量边界

| RecordType / Query Type | 支持状态 | 说明 |
| :--- | :--- | :--- |
| `CPLAlbumByPositionLive` | `200 OK` | 按 `position` 列出全部活跃相簿与文件夹；`CPLAlbum` 与 `CPLAlbumByPositionInParent` 分别返回 `400 FIELD_NOT_QUERYABLE` / `404` |
| `CPLContainerRelationLiveByAssetDate` | `200 OK` | **必带过滤条件** `filterBy: [{fieldName: "parentId", comparator: "EQUALS", fieldValue: {type: "STRING", value: "<albumId>"}}]`；单次同时返回 **`CPLContainerRelation` + `CPLAsset` + `CPLMaster` 三元组** |
| `CPLAssetAndMasterInSmartAlbumByAssetDate` | `200 OK` | **必带参数** `smartAlbum` 字符串过滤，实测有效枚举：`FAVORITE`、`VIDEO`、`LIVE`、`DEPTH`（人像）、`SCREENSHOT`、`SELFIE`、`PANORAMA`、`SLOMO`、`TIMELAPSE`、`ANIMATED`；`HyperionIndexCountLookup` 对应 `CPLAssetInSmartAlbumByAssetDate:<TitleCase>`（其中 `Depth`、而 `Selfie`/`Animated` 在云上账号实测计数为 `0`，且 iCloud 网页端不展示此二项；`BurstStack` 可通过 `CPLAssetBurstStackAssetByAssetDate` 取计数，但公开 `records/query` 列表仅存在带参的 `CPLAssetAndMasterInBurstByAssetDate`（需 `burstId`），15+ 候选全量列表 `recordType` 与 `BURST*` 枚举均返回 `404`/`400`） |
| `CPLAssetAndMasterHiddenByAssetDate` | `200 OK` | 独立查询隐藏相册（对应 `HyperionIndexCountLookup` 中的 `CPLAssetHiddenByAssetDate`） |
| `CPLAssetAndMasterDeletedByExpungedDate` | `200 OK` | 独立查询**最近删除**（对应 `HyperionIndexCountLookup` 中的 `CPLAssetDeletedByExpungedDate`）；返回 `CPLAsset` + `CPLMaster`，含 `isDeleted: 1`、`dateExpunged`（INT64 毫秒时间戳，+30 天自动清除倒计时）与 `isExpunged`；写回均走 `records/modify` `update` `CPLAsset`（移入最近删除 `isDeleted=1`、恢复 `isDeleted=0`、永久删除 `isExpunged=1`，严禁使用 hard `delete`）；全球账号（`icloud.com`）与云上贵州（`icloud.com.cn`）共用同一 CloudKit schema |
| `CPLPerson` / `CPLFaceCrop` / `CPLMemory` | `400 FIELD_NOT_QUERYABLE` | 不可用 `records/query` 直接查询，**必须走 `records/changes`** 全量/增量同步获取（配合 `desiredKeys` 与 `syncToken`） |

### 2B.2 相簿与文件夹（`CPLAlbum` + `CPLContainerRelation`）

1. **`CPLAlbum` 关键字段**：
   - `albumType` (`INT64`)：`0` = 用户相簿；`3` = 文件夹（含系统保留虚拟根节点 `----Root-Folder----`、`----Project-Root-Folder----` 及用户新建文件夹）。
   - `albumNameEnc` (`ENCRYPTED_BYTES`)：由服务端 PCS 自动解密为 UTF-8 明文的 Base64。
   - `parentId` (`STRING`, 可选)：子相簿/子文件夹的父文件夹 ID（缺失或为 `----Root-Folder----` 视为顶层）。实测 `CPLContainerRelation` 仅承载资产与相簿关系（`itemId` 均为 `CPLAsset`，未发现以 `CPLAlbum` 作为 `itemId` 的关系记录）。
   - `position` (`INT64`)、`sortType` (`INT64`)、`sortTypeExt` (`INT64`)、`sortAscending` (`INT64`)、`importedByBundleIdentifierEnc` (`ENCRYPTED_BYTES`)。
   - **`CPLAlbum` 写回与软删除约束（实测）**：新增走 `records/modify` `create`；重命名走 `update`（`albumNameEnc` + `userModificationDate` + `recordChangeTag`）；**删除 `CPLAlbum` 不可用 `operationType: "delete"`（CloudKit 返回 `BAD_REQUEST - delete not allowed`），必须走 `operationType: "update"` 将 `isDeleted` 置 `1` 触发软删除**，从而从 `CPLAlbumByPositionLive` 摘除并在 `records/changes` 下发失效标记。
2. **`CPLContainerRelation` 关键字段与写回约定**：
   - `recordName` 格式：`<assetRecordName>-IN-<albumRecordName>`。
   - `containerId` (`STRING`) = 所属相簿 `recordName`、`itemId` (`STRING`) = `CPLAsset.recordName`、`position` (`INT64`)、`isKeyAsset` (`INT64`, `0`/`1`)。
   - 新增/移出照片写回使用 `records/modify` 操作 `CPLContainerRelation` 记录（移出照片实测支持 `operationType: "delete"`）；收藏写入使用 `records/modify` `update` `CPLAsset.isFavorite` (`0`/`1`) 并附带 `recordChangeTag` 触发乐观并发检查。

### 2B.3 人物与宠物（`CPLPerson` + `CPLFaceCrop` + `CPLAsset.faces`）与 E2EE 边界

1. **`CPLPerson`（全部可读且自动解密）**：
   - `displayName` / `personFullNameEnc` (`ENCRYPTED_BYTES` -> Base64 明文 UTF-8)。
   - `verifiedType` (`INT64`)：`1` = 已确认命名人物（如实测账号 19 人）；`2` = 未命名系统建议聚类（92 条）；`-2` = 已合并别名，通过 **`mergeTargetRef.recordName`** 指向主 `CPLPerson`（11 条，需递归解析归并到主 ID）。
   - `detectionTypeEnc` (`ENCRYPTED_BYTES` -> `NSKeyedUnarchiver`/`bplist00` 整数：`0` = 传统未区分、`1` = 人类；Apple 文档/CoreData 中 `2`+ 表示宠物/猫狗，实测账号未出现可读的 `>= 2` 宠物记录）。
   - `manualSortOrder` (`INT64`)。
2. **`CPLFaceCrop`（人物头像缩略图）**：
   - `personRef.recordName` 指向 `CPLPerson`，`type` (`INT64`: `5` 或 `12`)，`resFaceCropRes` (`ASSETID`，含签名 `downloadURL` 直接下载人脸头像缩略图，无 E2EE 封装)。
3. **人物-照片关联与 E2EE 硬边界（关键结论）**：
   - 旧字段 `CPLAsset.people` 在 iOS 17+ 账号中已废弃（全量 17,987 项均为空）。
   - **可读旧索引 `CPLAsset.faces`**：`ENCRYPTED_BYTES` 字段由 PCS 解密为 Protobuf（重复 tag 2 消息中嵌套 tag 1 36 位 `personUUID` 字符串，35/36 实测 UUID 直接匹配 `PrimarySync` 的 `CPLPerson.recordName`），可提取人物与资产关联（实测账号中仅 40 个资产保留该字段，其余在 iOS 18+ 已迁移）。
   - **新计算索引 `CPLAsset.resComputeStateData`（E2EE 不可解密）**：下载 `ASSETID` 实测前导魔法字节为 `41454131`（`AEA1` Apple Encrypted Archive）及域标识 `"com.apple.photos.backend.client-side-encryption."`。该客户端端到端加密包存储了新版人脸识别与宠物聚类结果，第三方无硬件密钥无法解密。
   - **端到端策略**：支持展示 `CPLPerson`（`verifiedType == 1` + 合并别名解析）、`CPLFaceCrop` 头像及所有含可读 `CPLAsset.faces` 的匹配照片（含按 `detectionType` 区分人类/宠物预留），并在人物页坦诚提示 E2EE 边界说明。

### 2B.4 回忆（`CPLMemory`）与短片播放边界

1. **`CPLMemory` 关键字段（实测 669 条均无预渲染 MP4）**：
   - 文本与日期：`title` / `subtitle`（Base64 明文 UTF-8）、`createDate`（毫秒时间戳，注意不是 `creationDate`）、`type`、`subtype`、`score`、`isFavorite`、`isRejected`、`isUserCreated`、`remappedRef`。
   - `assetList` (`BYTES` -> Protobuf)：多条 `field 1` 嵌套结构，内含 `field 1`（36 位 `CPLAsset.recordName`）与 `field 4`（`CPLMaster.recordName`，如 `"AUX44YPHbSyv0lbv..."`）。
   - `graphData` (`BYTES` -> `bplist00` `NSKeyedArchiver`)：含 `info.keyAssetUUID`（封面 `CPLAsset` UUID）、`storyRecipeData`（Base64 JSON，描述配乐建议 `applemusic`/`flexmusic` 与 `storyColorGradeCategory` 等配方，**无成片视频**）、`storyTitleCategory` 等。
   - `resCustomUserAssetList` 仅 2 字节，确认 CloudKit **不下发预渲染回忆 MP4 视频**。
2. **呈现与播放方案**：客户端本地解码 `assetList` 与 `graphData`（封面图 `keyAssetUUID`）构建原生回忆卡片与照片集浏览，同时保留“网页端播放回忆短片”入口，通过内置授权 WebView 打开 `https://www.icloud.com[.cn]/photos/`。

---

## 3. CloudKit 照片上传协议参考 (攻克上传难点)

### [simulot/immich-go](https://github.com/simulot/immich-go) / [bbernhard/icloud-photos-uploader](https://github.com/bbernhard/icloud-photos-uploader)

- **参考价值**：由于 `icloudpd` 仅支持下载，上传照片至 iCloud 的 `records/modify` 与 `/assets/upload` (MMCS 对象存储分块上传) 报文结构需参考此类上传工具。
- **备选方案**：直接通过桌面浏览器在 `icloud.com.cn` 手动上传一张图进行抓包对照。
- **本项目用途**：Phase 3 流式上传链路

### 本项目已实测通过的端到端上传三步法（Round 2 探针，2026-10）

> **已验证闭环**：端到端返回 `200 OK`，且上传后 `syncIncremental()` 能把新 asset 拉回本地
> `photo_assets`。**大文件不需要分片**（已实测 16MB 图片与 105MB 视频）。

| 步骤 | 接口 | 关键点 |
| --- | --- | --- |
| ① 申令牌 | `POST /assets/upload` | 传本地文件的 **SHA-256**（Base64，44 字符）作 `signature`；返回 `recordName`（UUID，**仅本次会话票据**）与 `singleFileUpload` 直链（`cws.icloud-content.com.cn`） |
| ② 传字节 | `POST {uploadUrl}`（`application/octet-stream`） | **零内存流式**：`http.NewRequest(POST, uploadUrl, *os.File)` + 显式 `req.ContentLength = fileInfo.Size()`，严禁 `os.ReadFile`/`io.ReadAll`（[PITFALLS §4](PITFALLS.md)）。返回 `receipt.singleFile`（含 `fileChecksum` / `referenceChecksum` / `wrappingKey` / `size`） |
| ③ 提交记录 | `POST /records/modify` | **同一个 `operations` 数组内原子提交两条 `create`**：先 `CPLMaster`（`recordName` = `receipt.singleFile.fileChecksum`，**不是 UUID**；`resOriginalRes` = `receipt` 对象；`resOriginalFingerprint` = 同一值），再 `CPLAsset`（`masterRef` 指向该 master） |

> [!CAUTION]
> **只建 `CPLMaster` 不建 `CPLAsset`，照片在任何客户端都不会显示。**
> 项目在 [ISS-030](CHANGELOG_ISSUES.md#iss-030) 中已严令丢弃“未配对的孤儿 master”，
> 所以单建 master 等于把照片扔进黑洞。

---

## 3A. Phase 3 已知可复用项清单

> **编写时点**：2026-10，基于 Phase 2 完成后的代码现状逐项核对（非推测）。
> 开工前请重新确认这些位置未被重构。

### 3A.1 可直接复用（无需改动）

#### Go 协议底座

上传链路的“外壳”全部现成 —— 上传只是换一个 `path` 去请求，Cookie、Header、路由都已解决。

| 能力 | 位置 | 为何可直接用 |
| --- | --- | --- |
| `Session.NewRequest` | `go-core/session.go` | 自动注入 Cookie + 匹配区域的 `Origin`/`Referer` |
| `Session.CookieMap` | `go-core/session.go` | 跨子域手动注入，绕开 `com.cn` 公共后缀问题 |
| `photosBaseURL(path)` | `go-core/photos.go` | 拼 CloudKit URL（含 `clientId`/`dsid`/`remapEnums`） |
| `errors.go` 全套 | `go-core/errors.go` | `ClassifyHTTPStatus` / `ClassifyNetErr` + 8 个错误码 |
| `ExtractAndSaveCookies` | `go-core/session.go` | 上传过程中的 Cookie 轮换会自动保存 |
| `ClientID` 持久化 | `go-core/session.go` | 上传同样需要稳定 clientId |

#### Android 基础设施

| 能力 | 位置 | 说明 |
| --- | --- | --- |
| `ensureGoSession()` | `PhotoRepository` | 会话守卫，上传前必过 |
| `classifyCoreResponse()` | `PhotoRepository` | 错误分类，**上传错误码必须在此扩展** |
| `dataMutationMutex` | `PhotoRepository` | 写操作互斥锁，**上传必须共用这把，不得另起** |
| `isWipeInProgress()` | `PhotoRepository` | 登出守卫，上传中遇到登出要立即放弃 |
| WorkManager + 前台服务 + 通知 | `feature/photos/work/` | `MonthScanWorker` / `ScanNotificationHelper` / `ScanScheduler` 可直接当模板 |
| 周期调度 | `PeriodicScanScheduler` | 加个 `ContentObserver` 触发器即可 |
| Room Migration 范例 | `PhotoDatabase.MIGRATION_3_4` | 新增上传进度表时照抄 |
| 手写 DI | `AppContainer` | 加个 `lazy` 字段即可 |

### 3A.2 可复用但需扩展

**① binary plist 解析器已存在**

`FetchPhotoMetadata` 内部的 `decodeMediaMetaData` 已能把 `mediaMetaDataEnc` 解成结构化 EXIF/GPS。
P3 读本地照片 EXIF 时可沿用同一套解析思路（虽然输入源不同）。

**② `MediaStoreDownloader` 是写入方向的现成教材**

它已在做**写 MediaStore**：`ContentValues`、`RELATIVE_PATH`、`IS_PENDING`、
`DATE_ADDED` / `DATE_MODIFIED` 的用法可直接参考（P3 是反向读，但列名与权限模型一致）。

其中 `copyExifAttributes(srcExif, dstExif)` 说明项目已有 `ExifInterface` 读写经验，
P3 用它读 `DateTimeOriginal` 正好。

**③ 批量 `/records/lookup` 模式**

`RefreshAssetUrls` 的请求构造、分批、错误处理可照搬到查重场景。

### 3A.3 完全缺失（P3 主体工作量）

| 缺口 | 现状 |
| --- | --- |
| **任何写操作能力** | Go 侧**完全没有** `/records/modify`、`/assets/upload`、MMCS 分块上传 |
| **指纹索引未建立** | `resOriginalFingerprint` 等于 `masterId`，已经以 `photo_assets.masterId` 形式存在；缺的是 **本地文件 → 指纹** 的反向索引（MMCS 算法或 `sha256` 映射表） |
| **上传进度表** | `scan_state` 是扫描专用（AGENTS 明确禁止复用），需新建 |
| **MediaStore 读取 + ContentObserver** | 全项目 **0 处** `ContentObserver`，目前只下载不监听 |
| **`PCS-Photos` Cookie 校验** | 当前只校验 `PCS-CloudKit`，无 `PCS-Photos` 校验 —— 这是 AGENTS §12 的红线要求 |

### 3A.4 三个开工前必须先想清楚的问题

> [!IMPORTANT]
> **① 指纹链路已闭环（Round 2 探针），不再是未知数。**
>
> 先把两个“哈希”分开，它们不是一回事：
>
> | 哈希 | 长度 | 谁产生 | 用途 |
> | --- | --- | --- | --- |
> | **SHA-256** | 32 字节 / 44 字符 Base64（`=` 结尾） | 客户端 | 仅作 `/assets/upload` 的**签名** |
> | **MMCS `fileChecksum`** | 21 字节 / 28 字符 Base64（`A` 开头，首字节 `0x01`） | 服务端（上传后） | **即 `resOriginalFingerprint`，即 `masterId`** |
>
> 实测铁律：`masterId == resOriginalFingerprint == receipt.singleFile.fileChecksum`。
>
> 查重因此分两阶段：
> 1. **第 1 层（本地，零网络）**：在 Go 层复现 MMCS 21 字节指纹算法，拿结果直接查
>    `photo_assets.masterId`；暂不做算法时退化为 `(filePath, fileSize, lastModified, sha256) → masterId`
>    本地映射表（代价：识别不了其他 Apple 设备已上传过的同一张原图）
> 2. **第 2 层（云端兜底）**：`/records/lookup`，`recordName = fingerprint`，`desiredKeys = ["recordName"]`

> [!WARNING]
> **② 现有的“删除”不是主动写云端，不能当上传模板。**
>
> ISS-031 的实现是**被动对账**：发现云端 `isDeleted=1` 后清理本地，
> 并未发 `/records/modify`。所以它只能提供“软删除”这个概念，
> **无法**作为上传写操作的代码模板。

> [!CAUTION]
> **③ `resOriginalFingerprint` 不要直接加进 `defaultDesiredKeys`。**
>
> 那会让**每一次分页查询**的响应都变大（全库扫描有上百次请求）。
> 而且它本来就等于 `recordName` —— 查重时连这一列都不必取，`desiredKeys` 只写 `["recordName"]` 即可。

---

## 4. Android 端动态照片 (Motion Photo) 拆解与合成参考

### [deckerst/aves](https://github.com/deckerst/aves)

- **备选参考**：Android 官方 `ExifInterface` XMP 规范
- **参考价值**：处理三星等 Android 设备的 Motion Photo（单文件尾部追加 MP4 封装）与苹果 Live Photo（`HEIC/JPG` + `.MOV` 双文件通过 `ContentIdentifier` 绑定）之间的容器拆解与 XMP 元数据解析。
- **本项目用途**：Phase 4 跨生态动态照片互转

### 4A. 小米动态照片（HyperOS / MIUI）实测结构字典

> **来源**：2026-12-10，小米平板 5（`nabu` / `21051182C`，Android 16，HyperOS `OS3.0.304.0.WNSCNXM`，`com.miui.gallery 4.3.1.6`，`com.android.camera 6.0.001240.1`），实拍样本 `/sdcard/DCIM/Camera/MVIMG_20261210_221252.jpg`（`9,364,209` 字节）及 10 组逐项 `force-stop` 相册识别矩阵探针（详见 [ISS-098](CHANGELOG_ISSUES.md#iss-098小米动态照片双向兼容上传微视频检测与下载打包适配)）。

#### 文件布局与关键标记

| 区域 | 偏移 / 标识 | 实测内容 |
| --- | --- | --- |
| 文件命名 | 前缀 `MVIMG_` | 相机直出为 `MVIMG_YYYYMMDD_HHMMSS.jpg`（HyperOS 3 相册不强依赖前缀，旧版 MIUI 12~14 兼容建议保留） |
| EXIF SubIFD (`0x8769`) | **Tag `0x8897`** | `type=1 (BYTE)`, `count=1`, `value=1` —— **小米原生 MicroVideo 判定开关** |
| XMP APP1 (`0x05f5`) | `http://ns.adobe.com/xap/1.0/\0` | Google **MicroVideo v1**：`GCamera:MicroVideo="1"`、`GCamera:MicroVideoVersion="1"`、`GCamera:MicroVideoOffset="5143416"`、`GCamera:MicroVideoPresentationTimestampUs="1237362"`（**无 `GCamera:MotionPhoto="1"`，无 `<Container:Directory>`**）；部分机型亦使用 `MiCamera:` 命名空间 |
| 静图结束 | `0x406777..0x406778` | JPEG EOI `FF D9`（总长 `4,220,793` B） |
| 伴生视频 | `[fileSize - MicroVideoOffset .. EOF)` | ISO-BMFF `ftypmp42` (`isom`, `mp42`) + `mdat` + `moov`（HEVC `hvc1` + AAC `mp4a`，精确 `5,143,416` B） |

#### `com.miui.gallery 4.3.1.6` 两条识别路径（实测）

| 路径 | 必要条件 | 相册日志 / UI 行为 | 适用场景 |
| --- | --- | --- | --- |
| **小米原生路径**（`XIAOMI_NATIVE`） | **EXIF `0x8897=1`** + 单段纯 MicroVideo v1 XMP（`GCamera:MicroVideo="1"` + `MicroVideoOffset`，不写 `MotionPhoto="1"`） | `XMPMeta type = 1`，触发完整原生底栏 `special_type_enter_middle`（「动态照片」胶囊 + 播放/编辑） | 小米/Redmi/POCO 设备本地下载（默认 `AUTO` 命中） |
| **Google v2 路径**（`UNIVERSAL`） | 单段 XMP 内含规范 `<rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Length="..."/></rdf:li>`（可同时携带 v1 字段与 `0x8897=1` 及 UltraHDR `GainMap`） | `MiuiGallery2_XmpHelper: isGoogleMotionPhoto`，右上角显示「动态照片」标识并可正常播放（含 `ftypqt  `） | 跨品牌设备下载 & `ICloudMediaProvider` 系统照片选择器 |

> [!WARNING]
> 若原图已有 XMP（如 UltraHDR `hdrgm` + `GainMap`），绝不可追加第二个 XMP APP1 段；必须合并为唯一 XMP 段，否则小米相册与 `ExifInterface` 均只读首段而丢弃动态照片标记。

### 4B. Apple「媒体类型」智能相簿 CloudKit 写入规则实测表（ISS-100）

| 智能相簿 | `CPLAsset.assetSubtype` | `CPLAsset.assetSubtypeV2` | 其他关键字段 | 安卓上传支持 |
| --- | --- | --- | --- | --- |
| 视频 | `0` | `0` | `dataClassType=2`, `itemType=public.mpeg-4` / `com.apple.quicktime-movie` | ✅ 已支持 |
| 实况照片 | `0` | `2` | `resOriginalVidComplRes`, `mediaGroupId`, `vidCompl*` | ✅ 已支持（Motion Photo + 小米动态照片） |
| 截屏 | `0` | `3` | `mediaMetaDataEnc`: `{Exif}.UserComment` / `{TIFF}.ImageDescription` / `{PNG}.Description = "Screenshot"` | ✅ 已支持（`Screenshots` 目录 / 文件名） |
| 录屏 | `0` | `102` | `dataClassType=2` | ✅ 已支持（录屏目录 / 文件名前缀） |
| RAW | `0` | `0` | `itemType` / `resOriginalFileType = com.adobe.raw-image` 等 RAW UTI | ✅ 已支持（`.dng`/`.arw`/`.cr2`/`.cr3`/`.nef`/`.orf`/`.raf`/`.rw2`） |
| 全景照片 | `1` | `1` | 非截屏，GPano XMP 或 `PANO` + 宽高比 ≥ 2.0 | ✅ 已支持 |
| 慢动作 | `100` | `100` | `dataClassType=2`, `videoFrameRate >= 100` | ✅ 已支持 |
| 延时摄影 | `101` | `101` | `dataClassType=2` | ✅ 按文件名关键词（`TIMELAPSE`/`HYPERLAPSE`）支持 |
| 自拍 | `0` | `0`/`2` | CloudKit 无字段，端侧强依赖 Apple `Make`/`LensMake`/`LensModel`/`{MakerApple}` | ❌ 生态限制（不建议伪造） |
| 人像 | `0` | `0` | `adjustmentRenderType=26626` + Apple HEIC `AVDepthData` 视差图 | ❌ 需 Apple 景深容器 |
| 连拍快照 | `0` | `0` | 同组共享 `burstId` + `burstFlags` | ⚠️ 需跨文件连拍分组（暂未实现） |

---

## 5. iCloud Drive 实测字段字典 (D0 探针结论)

> **来源**：2026-11，真实账号（云上贵州，`dsid=20118126497`）
> 一次性 `androidTest` 探针（进程内调用，因为 Cookie 在加密存储里）。
> **探针代码已删除**（PITFALLS §15），结论保留于此。
> 完整报文与逐步结果存档在 `.artifacts/drive-d0-findings.artifact.md`。

### 5.0 端点

| 服务 | 端点 | 用途 |
| --- | --- | --- |
| `drivews` | `https://pXX-drivews.icloud.com[.cn]` | 目录列举（`retrieveItemDetailsInFolders`） |
| `docws` | `https://pXX-docws.icloud.com[.cn]` | 下载（`/ws/com.apple.CloudDocs/download/by_id`） |
| `ckdatabasews` | 同 Photos | CloudKit 层（D3 可能用得上） |

两者都从 `/validate` 的 `webservices` 直接取得，**不需要额外握手**。
`Session.DrivewsURL` 已落地（`account.go` 的 `handleValidateResponse`）。

### 5.1 节点类型：用 `type`，没有 `bundleType`

> [!CAUTION]
> **`bundleType` 字段不存在。** 41 个子项中一个都没有。
> 任何「用 bundleType 区分文件夹与文档包」的设计都必须作废。

| `type` | 含义 | 可否下钻 |
| --- | --- | --- |
| `FOLDER` | 普通文件夹 | ✅ |
| `FILE` | 文件 | ❌ |
| `APP_LIBRARY` | **App 文档容器**（列在根目录，带 App 图标） | ✅ |

**`APP_LIBRARY` 不是 iWork 文档包**，而是第三方/系统 App 的 iCloud 同步目录。
实测样本：Keynote、Preview、GarageBand、Shortcuts、Shadowrocket、Days Matter、StressWatch。

特征：

| 特征 | 值 |
| --- | --- |
| `docwsid` | 恒为字面量 **`"documents"`** |
| `zone` | 应用自己的容器（`com.apple.Keynote` 等），**不是** `com.apple.CloudDocs` |
| `icons[]` | App 图标，走 `https://pXX-drivews.../getIcons?id=<zone>&field=icon120x120_iOS` |
| `supportedTypes` / `supportedExtensions` | 该 App 支持的类型 |

### 5.2 `drivewsid` 格式（最重要的约定）

```
<TYPE>::<zone>::<docwsid>
```

| 例子 | 说明 |
| --- | --- |
| `FOLDER::com.apple.CloudDocs::root` | 根目录，`docwsid` 是字面量 `root` |
| `FOLDER::com.apple.CloudDocs::<UUID>` | 普通文件夹 |
| `FILE::com.apple.CloudDocs::<UUID>` | 普通文件 |
| `FOLDER::com.apple.Keynote::documents` | Keynote 的 App 容器 |

> [!IMPORTANT]
> `parentId` 存的是**完整的 `drivewsid`**，不是裸 UUID。
> 发请求时也只接受完整形式 —— 传裸 `"root"` 会得到 `{"errorReason":"Bad Request"}`。

### 5.3 节点字段覆盖度（41 个子项统计）

| 字段 | 覆盖 | 适用 | 说明 |
| --- | --- | --- | --- |
| `drivewsid` / `docwsid` / `zone` / `name` / `parentId` / `etag` / `type` / `dateCreated` | 41/41 | 全部 | 通用 |
| `item_id` | 34/41 | FOLDER + FILE | CloudKit 内部 id |
| `size` / `dateModified` / `dateChanged` | 24/41 | FILE | 字节数 / 时间戳 |
| `extension` | 23/41 | FILE | 扩展名（无点） |
| `lastOpenTime` | 20/41 | FILE | 最近打开时间 |
| `assetQuota` / `fileCount` / `shareCount` / `shareAliasCount` / `directChildrenCount` | 10/41 | FOLDER | 目录统计 |
| `maxDepth` / `icons` / `supportedTypes` / `supportedExtensions` | 7/41 | APP_LIBRARY | 容器元数据 |

> [!NOTE]
> `dateCreated` 格式为 ISO8601 UTC（`2026-02-05T05:57:15Z`）。
> 与 Photos 的 epoch 毫秒完全不同 —— 不要复用 `assetDate` 的解析函数。

### 5.4 zone 分布（真实账号）

| zone | 数量 |
| --- | --- |
| `com.apple.CloudDocs` | 34（用户自己的 Drive） |
| `com.apple.Keynote` / `com.apple.Preview` | 各 1 |
| `iCloud.is.workflow.my.workflows` | 1（快捷指令） |
| `iCloud.com.<vendor>.<app>` | 4（第三方 App） |

**产品结论**：根目录应当是「用户文件夹 + 一列 App 容器」，两者视觉上要区分开。

### 5.5 已实测通过的请求格式

#### 列举目录

```
POST https://pXX-drivews.icloud.com[.cn]/retrieveItemDetailsInFolders
Content-Type: application/json

[{"drivewsid":"FOLDER::com.apple.CloudDocs::root","partialData":false,"includeHierarchy":false}]
```

> [!CAUTION]
> **三个已验证的坑：**
> 1. 加 `/ws/com.apple.CloudDocs/` 前缀 → **400 且 body 长度为 0**
>    （网关层直接拒绝，连 handler 都没进）
> 2. `drivewsid` 只写 `"root"` → `{"errorReason":"Bad Request"}`
> 3. 响应是**顶层数组**，不是 `{"items":[...]}`
>    （按后者解析会得到空列表且**不报错** —— 与 PITFALLS §16 同一类失效）

响应结构：

```json
[{
  "drivewsid": "FOLDER::com.apple.CloudDocs::root",
  "docwsid": "root",
  "zone": "com.apple.CloudDocs",
  "type": "FOLDER",
  "directChildrenCount": 35,
  "items": [ /* 直接子项，同结构但无 items */ ]
}]
```

> [!NOTE]
> **无 query 参数**：不需要 `dsid`、`clientId`、`clientBuildNumber`。
> 账号完全由 Cookie 识别。（Photos 的 CloudKit 接口全都需要，别照抄。）

#### 下载令牌

```
GET https://pXX-docws.icloud.com[.cn]/ws/com.apple.CloudDocs/download/by_id?document_id=<docwsid>
```

```json
{
  "document_id": "<docwsid>",
  "item_id": "CKH_...",
  "owner_dsid": "...",
  "data_token":      { "url": "https://cvws.icloud-content.com[.cn]/B/...", "token": "...", "signature": "...", "wrapping_key": "...", "reference_signature": "..." },
  "thumbnail_token": { "url": "...", "token": "...", "signature": "...", "wrapping_key": "...", "reference_signature": "..." },
  "double_etag": "gqp::gm9"
}
```

> [!IMPORTANT]
> `data_token.url` 落在 **`cvws.icloud-content.com[.cn]`**，与 Photos 是**同一个 CDN**。
> 因此 AGENTS §6 的 `URL_MAX_AGE_MS = 12min` 与三层刷新去重**大概率可直接复用** ——
> 但寿命结论**必须先在 D4 用 curl 实测**（PITFALLS §3：这类结论不许猜）。
>
> `thumbnail_token` 是白送的：D7 的缩略图不需要自己生成。

### 5.6 已确认**不存在**的能力

| 能力 | 证据 |
| --- | --- |
| `changes/database`（结构增量） | `404 WSModuleNotFoundException: "Module changes could not be found."` |

> [!WARNING]
> 这**推翻**了 `docs/TODO_DRIVE.md` §5（D3）里「`changes/zone` + `changes/database` 两路增量」的设计前提。
> D3 已重新侦察完毕，结论见 §5.7。

### 5.7 结构增量机制（D3 侦察结论）

> **来源**：2026-11，同一真实账号，`androidTest` 进程内探针。探针代码已删除。

#### 结论：Drive 没有全局游标 delta，**用 `etag` 轮询**

共尝试了 13 种请求形态，全部有对照实验（用已知可用的 CloudKit 主机做 control）。

| 候选 | 结果 | 判定 |
| --- | --- | --- |
| `changes/zone` POST（空 token） | 404 `WSModuleNotFoundException` | ❌ 不存在 |
| `changes/zone` POST（zones body） | 404 同上 | ❌ |
| `changes/zone` GET | 404 同上 | ❌ |
| `changes/database` GET | 404 同上 | ❌ |
| `changes/database` POST + dsid | 404 同上 | ❌ |
| `records/changes` on CloudDocs zone | 401 `AUTHENTICATION_FAILED: no auth method found` | ❌ 无此 zone |
| `zones/list` on ck host for CloudDocs | 401 同上 | ❌ 无此 zone |
| docws + CloudKit 路径 | 401 空 body | ❌ docws **不是** CloudKit DB |
| **对照**：ck 主机 `zones/list` | **200 / 469 B** | ✅ 证明探针本身没写错 |
| **`retrieveItemDetails`** | **200 / 284 B**（`{"items":[...]}` 包裹） | ✅ **可用** |
| 根目录重列两次比 `etag` | `nrp` vs `nrp`，35 项 / 701 文件均一致 | ✅ **稳定** |

#### 三条硬结论

**① `changes/*` 这条线彻底死透。** 不是名字问题：
所有形态（POST/GET、空 token / zones body / dsid）都返回同一个
`WSModuleNotFoundException`。Drive **没有** CloudKit 式的全局变更游标。

**② `com.apple.CloudDocs` 不是 CloudKit zone。**
拿**已知能用**的 CloudKit 主机（Photos 的 `ckdatabasews`）去查它，得到
`401 AUTHENTICATION_FAILED: no auth method found`；同主机对 `com.apple.photos.cloud` 却返回 200。
对照成立，所以这是真的“不存在这个 zone”，不是路径拼错。

**③ `retrieveItemDetails` 是那个“轻量变体”，但 body 形状不同（又是个坑）。**

| 端点 | body 形状 |
| --- | --- |
| `retrieveItemDetailsInFolders` | **裸数组** `[{...}]` |
| `retrieveItemDetails` | **包裹** `{"items":[{...}]}` |

> [!CAUTION]
> 两个端点只差个名字，body 形状却不同。用裸数组打 `retrieveItemDetails`
> 得到的是 `400 {"errorReason":"Bad Request","wantDiagnostics":true}` ——
> 是**处理层解析失败**，不是端点不存在。这个 400 和“端点没有”很难区分。

#### 落地到 D3 的设计

**采用「目录级 etag 差量列举」，而不是全局游标同步：**

1. 只在 **`etag` 变化**（或 `directChildrenCount` 变化）时重列该目录
2. `etag` 存在每个节点上（`FOLDER` / `FILE` / `APP_LIBRARY` 都有），
   而且稳定（同内容两次列举完全一致）
3. `retrieveItemDetails` 不返回子项，正好用来**廉价地探一个节点的当前 etag**

> [!TIP]
> 对几千文件的量级这完全够用，且比游标同步更好调：
> 出问题时只需回答“哪个目录的 etag 没变”这一个问题。
> 代价是**发现不了“从未展开过的目录里新增的文件”** —— 但那类目录本来就没缓存，
> 展开时必然全量拉，不丢东西。

#### 仍未验证

- **删除**的表示方式：Drive 的“最近删除”很可能是个独立 zone（类似 Photos 的回收站），
  未在本轮探明。D3 实现删除感知前需补一轮。
- `etag` 的**作用域**：目前只验证了它稳定，未验证“子文件内容变化是否会 bump 父目录 etag”。
  若不会，则内容变化检测仍需要 `retrieveItemDetails` 逐节点比对。

---

### 5.8 第二轮侦察：回收站 / etag / 上传（D3b）

> **来源**：2026-11，同一账号，`androidTest` 进程内探针（两轮）。探针代码已删除。

#### A. 回收站：仍然没找到入口

| 尝试 | 结果 |
| --- | --- |
| `trash` / `Trash` / `root_trash` 作为 `drivewsid` | `200`，但每项 `{"items":[],"status":"ID_INVALID"}` |
| `/ws/com.apple.CloudDocs/trash/items` | 404 `Module trash could not be found` |
| `/ws/com.apple.CloudDocs/list/trash` | 404 `WSHandlerNotFoundException: could not find handler for endpoint 'POST trash'` |
| `/ws/com.apple.CloudDocs/changes/trash` | 404 同上（changes） |

> [!IMPORTANT]
> 注意 `ID_INVALID` 和 `WSHandlerNotFoundException` 的**区别**：
> 前者说明“路径对了、id 不存在”（`retrieveItemDetailsInFolders` 正常工作只是找不到这个 id），
> 后者说明“这个 handler 压根没有”。
> 两条信息指向同一个结论：Drive 回收站**不是** docws 上的一个模块。
>
> **仍未找到入口。** 可能路径：网页端的回收站走的是另一个前端专用 endpoint，
> 或者在 `ckdatabasews` 的某个 zone 里。D3 若不做删除感知，可以绕开；
> 要做就必须再从网页端抓一次包。

#### B. `etag` 作用域：稳定，但只证实了前半句

样本：`Desktop` 目录，19 个子项，连续两次列举（间隔 250ms）：

```
etag compare: 19 children, all etags identical across 2 listings
```

`retrieveItemDetails` 单独查该目录返回 `etag=hnz`，与列表里的一致。

> [!WARNING]
> **只证明了“没变化时 etag 稳定”。**
> “子文件内容变了会不会 bump 父目录 etag” **没验** —— 那需要真去改一个文件。
> 因此在验证之前，**文件夹级 etag 轮询不能用来检测文件内容变化**，
> 只能用来检测「目录结构（增/删/改名）」的变化。

#### C. 上传：令牌已打通，请求形状是逐个字段试出来的

服务端**按固定顺序**校验字段，每次只报第一个缺失项。这反而是最快的探明方式：

| 尝试 | 服务端原话 |
| --- | --- |
| `{filesize, filesignature}` | `must specify document type in upload request` |
| `+ type:FILE` | `filename field required to upload file` |
| `+ filenameEnc`（base64） | 仍然报 `filename field required` —— **`filenameEnc` 不认，要明文 `filename`** |
| `+ filename`（明文） | `content_type field required to upload file` |
| **`+ content_type`** | **✅ 200 —— 拿到上传令牌** |

**最终可用请求体**（`POST {docws}/ws/com.apple.CloudDocs/upload/web`）：

```json
{
  "filesize": 44,
  "filesignature": "<SHA-256 base64>",
  "type": "FILE",
  "filename": "probe_upload.txt",
  "content_type": "text/plain"
}
```

**响应**：

```json
[{
  "document_id": "99509BE9-...",
  "url": "https://cws.icloud-content.com.cn:443/20118126497/singleFileUpload?tk=...&ref=...&c=com.apple.clouddocs&z=com.apple.CloudDocs&uuid=...&dataclass=com.app",
  "owner": "20118126497",
  "owner_id": "_b7c0d2c4..."
}]
```

> [!IMPORTANT]
> **字段名踩坑记录：**
>
> | 直觉 | 实际 |
> | --- | --- |
> | `filenameEnc`（呼应 Photos 的 `filenameEnc`） | ❌ 不认，要**明文** `filename` |
> | `content_type` 可省 | ❌ 必填 |
> | `type` 填 UTI（`public.plain-text`） | 用 `FILE` 就够了（v7 成功）；UTI 未单独测 |
>
> `url` 与 Photos 的 `/assets/upload` 同构（都是 `cws` / `singleFileUpload`），
> **但 Drive 返回的是一个数组**，而 Photos 返回的是 `singleFileUpload` 对象。

#### D. 服务权限（为系统文件选择器做准备）

本账号 `status == active` 的 31 个服务（节选相关）：

```
docws, drivews, ckdatabasews, cksharews, ubiquity,
iworkexportws, iworkthumbnailws, keyvalue,
notes, photos, photosupload, sharedlibrary, sharedstreams
```

> [!TIP]
> `iworkexportws` + `iworkthumbnailws` 存在，意味着 iWork 文档包
> **有服务端提供的导出/缩略图接口**，不必客户端自己解包。
> `cksharews` 存在，意味着共享文件有独立的 CloudKit 入口。

---

### 5.9 全部端点逐个实测（第三轮）

> 对照 rclone 的 16 个端点逐一实测。**全部亲自验过**，不依赖第三方仓库。

#### 总表

| # | 端点 | 方法 | 结果 |
| --- | --- | --- | --- |
| 1 | `{drivews}/retrieveItemDetails` | POST | ✅ 200（`{"items":[…]}` 包裹） |
| 2 | `{drivews}/retrieveItemDetailsInFolders` | POST | ✅ 200（**裸数组**） |
| 3 | `{docws}/ws/com.apple.CloudDocs/list/lookup_by_path?unified_format=true` | POST | ✅ 200，body 是 **JSON 字符串** `"/Documents"` |
| 4 | 同上 `?unified_format=false` | POST | ✅ 200，返回另一套字段（`document_id` / `mtime` / `deleted`…）|
| 5 | `{docws}/v1/item/{item_id}` | GET | ✅ 200，含 `item_info.urls.url_download` |
| 6 | `{docws}/v1/enumerate/{item_id}?limit=N` | GET | ✅ 200，但返回 **`{}`**（该 id 是文件不是目录） |
| 7 | `{docws}/ws/com.apple.CloudDocs/download/by_id?document_id=` | GET | ✅ 200，`data_token.url` |
| 8 | `data_token.url`（`cvws` CDN） | GET | ✅ **206**（`Range: bytes=0-0`） |
| 9 | `{drivews}/moveItemsToTrash` | POST | ✅ **200 —— 回收站入口找到了** |
| 10 | `{drivews}/createFolders` | POST | ✅ 200，返回新文件夹含 `drivewsid`/`etag` |
| 11 | `{drivews}/renameItems` | POST | ✅ 200，`etag` 递增 |
| 12 | `{drivews}/moveItems` | POST | ✅ 200 |
| 13 | `{docws}/v1/item/copy/{item_id}` | POST | ✅ 200（**会真的复制**） |
| 14 | `{docws}/ws/com.apple.CloudDocs/upload/web` | POST | ✅ 200，拿到上传令牌 |
| 16 | `{docws}/ws/com.apple.CloudDocs/update/documents` | POST | ✅ 200（`command` 必填） |

#### 关键结论

**① 回收站入口是 `{drivews}/moveItemsToTrash`（POST）。**
前两轮在 docws 上找 `trash` 模块全部 404，因为它根本不在 docws 上。

```json
{"items":[{"drivewsid":"...","etag":"...","clientId":"..."}]}
```

**② 写接口全部要带 `etag`。** `renameItems` / `moveItems` / `moveItemsToTrash`
的 body 里每个 item 都含 `etag` —— 这是 **乐观并发控制**。
tag 不对时服务端会拒绝，所以本地必须每次写前先拿到最新 etag。

**③ `lookup_by_path` 的 body 是一个 JSON 字符串，不是对象。**

```json
"/Documents"
```

而 `unified_format=true` / `false` 返回**两套完全不同的字段结构**：

| 格式 | 返回形态 | 典型字段 |
| --- | --- | --- |
| `true` | 与 `retrieveItemDetails` 同构 | `drivewsid` / `zone` / `type` / `etag` |
| `false` | 文档层视图 | `document_id` / `mtime` / `ctime` / `btime` / `size` / `deleted` |

**④ `update/documents` 必填 `command`。** 传 `{}` 得到
`Unexpected input at [line: 1, column: 2]`；传 `{"command":"add_file",…}` 则 200。

**⑤ 写接口的 body 形状不对称，易错：**

| 端点 | body |
| --- | --- |
| `retrieveItemDetails` | `{"items":[…]}` 包裹 |
| `retrieveItemDetailsInFolders` | 裸数组 |
| `lookup_by_path` | **裸字符串** |
| `createFolders` | `{destinationDrivewsId, folders:[…]}` |
| 其余写接口 | `{items:[…]}` |

> [!CAUTION]
> **`/v1/item/copy/{id}` 会真的复制文件。** 本想用它探明“缺字段会怎么报错”，
> 结果它成功了并且在 `/Documents` 里创建了一份「`.localized` 2」。
> 已用 `moveItemsToTrash` 清掉（并把原 `.localized` 一并处理，
> 该文件是 macOS 的自动生成垃圾文件）。
> **做这类探针时，先假定写接口会成功，不要假定它会报错。**

#### 服务端字段的额外发现

`unified_format=false` 的返回里带了客户端能直接用的时间戳（秒这里毫秒）：

| 字段 | 含义 |
| --- | --- |
| `mtime` / `ctime` / `btime` | ms 时间戳（修改/创建/备份） |
| `size` | 目录为 `-1` |
| `deleted` | bool，**软删除标记** |
| `etag` | 形如 `npq::`（带后缀） |
| `status.status_code` | `0` 表示 OK |

> [!TIP]
> `unified_format=false` 返回的 `deleted` 字段可能比 `moveItemsToTrash` 更容易用于删除检测。
>
> **2026-12 补测已打通完整原生回收站协议（实机 `p203-drivews.icloud.com.cn` 验证通过）：**
> - **列举回收站**：`POST {drivews}/retrieveItemDetailsInFolders`，body 传 `[{"drivewsid":"TRASH_ROOT","partialData":false,"includeHierarchy":false}]`（返回项额外包含 `restorePath` 原路径与 `dateExpiration` 30 天到期 UTC 时间；回收站内文件夹可继续按其 `drivewsid` 下钻）。
> - **恢复项目**：`POST {drivews}/putBackItemsFromTrash`，body `{"items":[{"drivewsid":"...","etag":"..."}]}`（响应返回恢复后的 `parentId` 与新 `etag`，支持 `ETAG_CONFLICT` 自动重试）。
> - **永久删除**：`POST {drivews}/deleteItems`，body `{"items":[{"drivewsid":"...","etag":"...","clientId":"..."}]}`（响应 `status: "OK"` 后立即从 `TRASH_ROOT` 消失）。

---

### 5.11 CDN 直链 Header 约束与下载通知（D4 实测结论）

#### A. CDN 直链 503 避坑
- `Session.NewRequest` 会给请求自动注入 `Origin: https://www.icloud.com` 与 `Referer: https://www.icloud.com/`，对 `cws`/`cvws` 签名下载直链会导致 **HTTP 503 Bad Gateway**。
- 下载必须通过标准的 `http.NewRequest` 构造纯净请求，不带 `Origin` / `Referer` / Cookie。

#### B. 同名文件不覆盖策略
- 本地下载采用非破坏性命名逻辑：同名文件自动累加 `name (1).ext`、`name (2).ext` 后缀，后缀保留在扩展名之前。
- 取消“先删后写”流程，防止下载失败时弄丢本地已有文件。

#### C. 下载通知与点击调起
- 使用 `icloud_drive_download` 专用通知渠道。
- 采样 `tempFile.length()` 实时刷新通知栏百分比/已下载大小。
- 下载完成通知挂载 `PendingIntent`（`Intent.ACTION_VIEW` + `FLAG_GRANT_READ_URI_PERMISSION`），点击直接唤起系统或第三方应用打开本地 `content://` 文件。

---

### 5.10 尚未验证（D5~D7 的前置）

| 问题 | 归属阶段 |
| --- | --- |
| Drive 直链的**真实寿命**（已验 206，未验多久后失效） | D4（curl 定时实测）|
| **读回收站内容的接口**（写入口 `moveItemsToTrash` 已找到） | 删除感知 |
| **子文件内容变更是否 bump 父目录 `etag`** | 内容变更检测 |
| 同名文件冲突语义 | D6 |
| iWork 文档包（`.pages`）是否显示为 FILE | D2 后补验 |
| 共享文件（`share` / `shareID`）的权限模型 | D6 之后 |

---

### 5.12 iCloud Drive 上传协议完整链路（D5 探针实测结论）

> **来源**：2026-11，同一账号，真机进程内探针（`DriveUploadProbeTest`）。

#### 上传四步走全流程

```
[客户端] ──1. POST /upload/web──> [docws] 返回 document_id + cws singleFileUpload URL
[客户端] ──2. POST bytes stream─> [cws] 传输二进制，返回 fileChecksum / receipt / wrappingKey
[客户端] ──3. POST /update/docs──> [docws] command="add_file", path={"path": "/file.txt"} 提交节点
[客户端] ──4. retrieveDetails ──> [drivews] 确认文件入库，拿到 ETag (nug::nuf)
```

#### 详细协议约束与报文细节

**① 第一步：申请上传 Token (`POST {docws}/ws/com.apple.CloudDocs/upload/web`)**
- Request Body:
  `{"filesize": 101, "filesignature": "<SHA-256 Base64>", "type": "FILE", "filename": "a.txt", "content_type": "text/plain"}`
- Response Body (裸数组):
  `[{"document_id": "17B0A6F2-...", "url": "https://cws.icloud-content.com.cn:443/20118126497/singleFileUpload?tk=..."}]`

**② 第二步：流式上传字节 (`POST {cws_singleFileUpload_url}`)**
- Header 约束：**切勿带 `Origin` / `Referer` / Cookie**，纯净 `http.NewRequest` + `Content-Type: application/octet-stream`
- 支持 `Content-Range: bytes 0-N/Total` 分片上传
- Response Body:
  `{"singleFile": {"fileChecksum": "AXnovuZELn9BJgHCqyb+/OTs+nit", "receipt": "CAogT+gv...", "size": 101, "wrappingKey": "..."}}`

**③ 第三步：提交/挂载节点 (`POST {docws}/ws/com.apple.CloudDocs/update/documents`)**
- **必须字段与结构**：
  必须包含嵌套对象 `path` 以及包含 5 个 MMCS 凭证字段的 `data` 对象，否则 CloudDocs 会把文件大小归零为 0 字节：
  ```json
  {
    "command": "add_file",
    "document_id": "17B0A6F2-...",
    "path": {"path": "/a.txt"},
    "data": {
      "signature": "<fileChecksum>",
      "receipt": "<receipt>",
      "size": 101,
      "reference_signature": "<referenceChecksum>",
      "wrapping_key": "<wrappingKey>"
    }
  }
  ```
- **避坑红线**：
  1. `path` 必须是**嵌套 JSON 对象** `{"path": "/a.txt"}`，不能是字符串 `"/a.txt"`（否则报 `add_file operation requires value for path.path`）。
  2. 不能把 `fileChecksum` / `receipt` 作为顶层字段（服务端 Strict Deserializer 会报 `Unexpected input` 400）；必须且只能包含在 `"data"` 对象中。
- Response Body:
  `{"status": {"status_code": 0, "error_message": "OK"}, "results": [{"status": {"status_code": 0, "error_message": "OK"}, "document": {"document_id": "17B0A6F2-...", "item_id": "CKH_..."}}]}`

**④ 第四步：幂等与查重**
- 每次调用 `/upload/web` 都会签发新的 `document_id`。
- 上传前先通过 `/retrieveItemDetailsInFolders` 查重文件名与 ETag，防止产生同名副本。

---

## 6. iCloud Notes 实测字段字典（N0 探针结论）

> **来源**：2026-12，真实国区账号（`dsid=20118126497`，真机 `21051182C`），累计 4 轮只读探针（219 条记录，含富文本/清单/表格/`#标签`/图片/语音/PaperKit 涂鸦/锁定备忘录）及 `icloud.com.cn/notes/` 网页端抓包。探针代码已删除。

### 6.0 端点与鉴权结论

| 服务 / Cookie | 实测结论 |
| --- | --- |
| `X-APPLE-WEBAUTH-PCS-Notes` / `PCS-Sharing` | 登录态 Cookie 已自带（68 字符），无需额外握手 |
| `webservices["notes"]` (`pXX-notesws`) | **废弃/非网页端主入口**（`/` 与 `/na/notes` 返回 HTTP 400） |
| `ckdatabasews` 容器 | **`com.apple.notes`**（`production/private` 与 `production/shared`） |
| `private/zones/list` | `Notes`（`REGULAR_CUSTOM_ZONE`、`atomic: true`）、`Metadata`（`MigrationState`）、`_defaultZone` |
| `records/query` | ❌ `Note` / `Folder` / `Attachment` 均未建索引（`400 Type is not marked indexable`）；网页端仅查 `SearchIndexes(indexName="recents")` |
| `records/changes` / `changes/zone` / `records/lookup` | ✅ **200 OK**（全量与增量同步主通道） |
| `records/modify` / `assets/upload` | ✅ 可达校验层（空数组返回 `400 array must not be empty`） |
| **PCS 加密字段行为** | **服务端自动解密**：携带 `X-APPLE-WEBAUTH-PCS-Notes` 时，普通记录的 `ENCRYPTED_BYTES` 字段返回解密后的明文 UTF-8 或 Gzip Protobuf |

### 6.1 CloudKit RecordType 总表（实测 11 类）

| RecordType | 关键字段（实测） | 说明 |
| --- | --- | --- |
| `AccountData` | `LockedNotesMode`（实测 `2`） | 账户级备忘录配置 |
| `Folder` / `Folder_UserSpecific` | `TitleEncrypted`、`MinimumSupportedNotesVersion` | 内置 `DefaultFolder-CloudKit`（`"Notes"`）与 `TrashFolder-CloudKit`（`"Recently Deleted"`） |
| `Note` | `TitleEncrypted`、`SnippetEncrypted`、`TextDataEncrypted`、`Folder`、`Folders`、`FoldersModificationDate`、`CreationDate`、`ModificationDate`、`Deleted`、`AttachmentViewType`、`PaperStyleType`、`MinimumSupportedNotesVersion`、`FirstAttachmentThumbnail` (`ASSETID`)、`FirstAttachmentThumbnailOrientation`、`FirstAttachmentUTIEncrypted`、`ReplicaIDToNotesVersionDataEncrypted`、`ReplicaIDToUserIDEncrypted` | 核心笔记；**注意**移入最近删除可能只改 `Folder = TrashFolder-CloudKit` 而 `Deleted` 仍为 `0`（或同时为 `1`） |
| `Note_UserSpecific` | `Note`、`Folder`、`IsPinned`、`IsSystemPaper`、`Deleted`、`LastViewedModificationDate`、`HostApplicationIdentifierEncrypted`（如 `com.apple.calculator`） | 与 `Note` 分开下发，合入库时**禁止覆盖正文** |
| `PasswordProtectedNote` / `_UserSpecific` | 同 `Note` + `CryptoSalt`、`CryptoInitializationVector`、`CryptoTag`、`CryptoWrappedKey`（`BYTES`）、`CryptoIterationCount`（`INT64`） | **独立 RecordType**；`TitleEncrypted` 仍为明文，`TextDataEncrypted` 为本地加密密文 |
| `Attachment` | `UTI`、`UTIEncrypted`、`Media`、`ParentAttachment`、`Note`、`TitleEncrypted`、`SummaryEncrypted`、`OcrSummaryEncrypted`、`ImageClassificationSummaryEncrypted`、`HandwritingSummaryEncrypted`、`MetadataData`（Paper JSON）、`MergeableDataEncrypted`（表格/音频转写 CRDT）、`PreviewImages`（`ASSETID_LIST`）、`PreviewAppearances`（`0`=浅/`1`=深）、`PreviewWidths`/`Heights`/`Scales`、`FallbackImage`、`FallbackTitle`/`SubtitleIOS`/`SubtitleMac`、`Width`/`Height`/`Orientation`/`Duration`/`FileSize`、`MinimumSupportedNotesVersion` | 实测 UTI 含 `public.heic`/`jpeg`/`png`、`com.apple.m4a-audio`、`public.mpeg-4-audio`、`com.apple.notes.table`、`com.apple.paper` |
| `Media` | `Asset`（`ASSETID` → `cvws` 直链）、`FilenameEncrypted`、`Deleted`、`MinimumSupportedNotesVersion` | 与 `Attachment.Media` 1:1 关联 |
| `InlineAttachment` | `Note`、`UTIEncrypted`（如 `com.apple.notes.inlinetextattachment.hashtag`）、`AltTextEncrypted`（`"#标签"`）、`TokenContentIdentifierEncrypted`、`Deleted` | 正文中对应 `\ufffc` + `AttributeRun.f12` |
| `Hashtag` | `DisplayTextEncrypted`、`StandardizedContentEncrypted`、`CreationDate`、`Deleted` | 全局标签字典 |

### 6.2 `Note.TextDataEncrypted` 线格式（`topotext` CRDT Protobuf）

1. Base64 解码 → Gzip（`1f 8b 08`）解压 → Protobuf `Document`：
   - `Document.f1` (`varint`): version（0）
   - `Document.f2` (`bytes`): `NoteContainer { f1: 0, f2: 0, f3: MergeableString }`
   - `MergeableString`:
     - `f2` (`string`): 全文 UTF-8（硬换行 `\n`，软换行 `\u2028`，内嵌附件/内联标签占位符 `U+FFFC` `\ufffc`）
     - `f3` (`repeated Substring`): CRDT 字符区间（`f1: charID`, `f2: length`, `f4: 1` 表示已删除墓碑）
     - `f4` (`VectorTimestamp`): 协作时钟
     - `f5` (`repeated AttributeRun`): **按 UTF-16 code unit 计数**（即直接对应 Kotlin `String.length`）：
       - `f1` (`varint`): `length`
       - `f2` (`ParagraphStyle`): `f1=styleType`（`0` 标题、`1` 小标题、`2` 副标题、`4` 等宽、`100` 项目符号、`101` 短横线、`102` 编号、`103` 核对清单；缺省为正文）、`f2=alignment`、`f3` / `f4=indent`、`f5=Todo{ f1: uuid(16B), f2: done }`、`f8=blockquote`、`f9=paragraphUuid(16B)`
       - `f5` (`varint`): `fontHints` bitmask（`1`=粗体、`2`=斜体、`3`=粗斜体）
       - `f6` (`varint`): `underlined`（`1`）
       - `f7` (`varint`): `strikethrough`（`1`）
       - `f9` (`string`): `link` URL
       - `f10` (`Color`): RGB 颜色
       - `f12` (`AttachmentInfo`): `{ f1: recordName, f2: uti }`（关联 `Attachment` 或 `InlineAttachment`）
       - `f13` (`varint`): 编辑时间戳
       - `f14` (`varint`): `highlight` / 强调样式（实测 `2`）


### §6.6 N2 写回与 CRDT/CloudKit 写入协议实证（2026-12-04 实机与跨端联调确认）

- **`topotext` `ParagraphStyle` Wire 字段分布**：
  - `f1` (sint32/int32): `styleType`（`-1`=Body, `0`=Title, `1`=Heading, `2`=Subheading, `4`=Monospace, `100`=Bullet, `101`=Dash, `102`=Numbered, `103`=Checklist）。
  - `f2` (int32): `alignment`；`f3` (int32): `hint/writingDirection`；**`f4` (int32): `indent`（实机验证确认为 tag 4，非 tag 3）**。
  - `f5` (`Todo` message): `f1 = 16B todoUuid`，`f2 = done (varint 0/1)`；仅修改 `f5.f2` 即可就地完成核对清单勾选写回而无需重写 `Substring` DAG。
  - `f8` (int32/varint): `blockquote (1)`；`f9` (16B bytes): `paragraphUuid`。
- **`topotext` `Substring` / `VectorTimestamp` 关键不变量（跨 Apple 原生备忘录实测红线）**：
  - **`TopoID.replicaIdx` 必须为 1-based**：索引 `1..len(VectorTimestamp)` 指向时钟表对应条目；**`replicaIdx == 0` 严格保留给首尾哨兵**（起哨兵 `{0, 0}` 与止哨兵 `{0, 4294967295/-1}`）。若非哨兵 `Substring` 使用 `replicaIdx == 0` 或重复 `TopoID(0, 0)`，Apple 端 `Notes.app` 在 `(NotesShared) Loading versioned document` 解包 `TTMergeableString` 时会触发死循环并持续膨胀内存至 Jetsam 崩溃（实测高达 `82.43 GB`）。
  - **`VectorTimestamp` 严格按 UUID 无符号字节序升序排列**：新增本地副本 UUID 须按字节序插入并对所有现存 `Substring` 的 `replicaIdx` 同步重映射（全库 38 条真机样本 100% 满足）。
  - **时钟与区间约束**：每个非哨兵 `Substring` 必须满足 `1 <= charID.replicaIdx <= N`、`charID.clock + length <= vt[charID.replicaIdx-1].charC`、各副本字符区间互不重叠，以及 **`timestamp.clock < vt[timestamp.replicaIdx-1].attrC`**（新建/插入时取递增前 `attrClock` 作 `timestamp.clock` 再递增 `attrC`）。`validateTopotextCRDT` 在序列化前强制校验上述全部不变量，且检测到历史异常 `replicaIdx == 0` 节点时自动单副本重建自愈。
- **所有权标识与 `Note_UserSpecific`**：
  - 根文件夹或备忘录 timestamps 中的 `created.userRecordName`（如 `_<32hex>`）即所有者标示；当备忘录尚未在云端建立 `Note_UserSpecific` 时，通过 `records/modify` 创建 `recordName = "Note_UserSpecific::<owner>/Private::Notes::<owner>::<noteId>"`、`fields.Note = {"recordName": <noteId>, "action": "NONE"}`、`fields.Folder = {"recordName": <folderId>, "action": "NONE"}`、`fields.IsPinned = {"value": 0|1}`、`fields.LastViewedModificationDate = {"value": <nowMs>}`。
- **文件夹创建与删除行为（实机联调修正）**：
  - CloudKit `Folder` recordType **不包含 `Deleted` 或 `SortOrder` 字段**（发送会触发 `BAD_REQUEST: Field Deleted not found in Folder`）；`Deleted` 属于 `Folder_UserSpecific` / `Note`。
  - 删除文件夹先将其中活跃备忘录迁移至 `DefaultFolder-CloudKit` 再对 `Folder` 执行 `forceDelete`；由于迁移后 CloudKit `VALIDATE` 引用索引存在短暂传播延迟或与 Apple 端并发推送竞争，`NotesRepository.deleteFolder` 遇到 `VALIDATING_REFERENCE_ERROR` 时延迟 `800ms` 增量同步并重放迁移后再重试删除一次。
- **CloudKit 200 状态字内嵌冲突**：
  - `records/modify` 对单条记录乐观锁失败常返回 **HTTP 200** + `records[i].serverErrorCode = "CONFLICT"`；客户端需解析条级 `serverErrorCode` 并在一次 `lookup` 拉取最新 `recordChangeTag` 与 `TextDataEncrypted` 后重放写操作。

---

### §6.7 N3-0 实账只读探测结论（表格 CRDT、涂鸦 PaperKit 与 Mode 2 锁定备忘录，2026-12-05）

1. **原生表格 (`com.apple.notes.table`) `Attachment.MergeableDataEncrypted` 完整 `ICTable` 结构**（经真实 2×2 表格 `"表格 1/2/3/4"` 解包验证）：
   - `Attachment` 核心字段：`UTI` / `UTIEncrypted` (`"com.apple.notes.table"`)、`SummaryEncrypted` (`"表格 1\n表格 2\n表格 3\n表格 4\n"`，按**行优先**逐行逐列拼接换行)、`MinimumSupportedNotesVersion = 14`、`FallbackTitle = "表格"`、`Note` (REFERENCE)、`MergeableDataEncrypted` (Base64 → Gzip → `VersionedDocument` Protobuf)。
   - `VersionedDocument` 内 `CRDT::Document` 结构：
     - `f1`：`VectorTimestamp`（含 replica 时钟表）；`f3`：`object[]` 对象池（按 0-based 索引由各子节点以 `CRDT.ObjectRef { f6(varint): objIndex }` 引用）；`f4`：`keyTable[]`（如 `"identity"`, `"cellColumns"`, `"UUIDIndex"`, `"crRows"`, `"crColumns"`, `"crTableColumnDirection"`, `"self"`）；`f5`：`typeTable[]`（第 16 项为 `"com.apple.notes.ICTable"`）；`f6`：`uuidTable[]`（16B UUID）；`f7`：全局 `VectorTimestamp`。
     - `object[0]`（`ICTable` Dictionary）通过 `keyTable` 指向：
       - `crRows` (`OrderedSet`, `f16`)：`f16.f1` 为 `TTMergeableString`（占位符 `U+FFFC` + `f16.f1.f2[]` 携带行排序序列 UUID）；`f16.f2`（Dictionary）把各排位 UUID 映射到**行键 UUID 对象**（`cellColumns` 内使用的 Row UUID）。
       - `crColumns` (`OrderedSet`, `f16`)：同理定序出各列的**列键 UUID 对象**（`cellColumns` 外层键）。
       - `cellColumns` (`Dictionary`, `f6`)：两层嵌套字典 `colUuidObj -> rowUuidDictionary -> rowUuidObj -> cellObj`，每个 `cellObj` 为标准 `TTMergeableAttributedString`（Tag `f10`）。
       - `crTableColumnDirection`：`RegisterLatest (f1)` 指向 `"CRTableColumnDirectionLeftToRight"`。
2. **手写与涂鸦 (`com.apple.paper`) `Attachment` 字段结构**：
   - 不含 `MergeableDataEncrypted`；绘图核心数据库存放于 CloudKit `PaperDatabase`（`ASSETID`），辅以 `FallbackImage`（`ASSETID`）、`FallbackPDF`（`ASSETID`）、`PreviewImages`（`ASSETID_LIST`, `[0, 1]` 深浅色预览图）、`MetadataData`（Base64 JSON 含画布宽高与原点：`paperContentBoundsOriginXKey` / `YKey` / `WidthKey` / `HeightKey` / `hasMathKey` / `hasEnhancedCanvasKey` / `hasNewInksKey`）、`HandwritingSummaryEncrypted` 与 `MinimumSupportedNotesVersion = 14`。
3. **设备密码锁定备忘录 (`PasswordProtectedNote`, `AccountData.LockedNotesMode = 2`)**：
   - 实测账号内 `AccountData.LockedNotesMode = 2` 下新建的锁定备忘录：
     - **`CryptoIterationCount = 0`**（无 PBKDF2 迭代参数）、`CryptoSalt` (16B)、`CryptoInitializationVector` (16B)、`CryptoTag` (16B)、`CryptoWrappedKey` (16B)、`MinimumSupportedNotesVersion = 9`；
     - `TextDataEncrypted` 并非原始加密流，而是 `NSKeyedArchiver` **`bplist00`** 归档的 **`ICCryptoEncryptionObject`**（含 `encryptedData`、`wrappedEncryptionKey`、`metadata` `{accountKeyIdentifier, cipherVersion, objectIdentifier}`、`unauthenticatedMetadata`）。
   - **密码学边界结论**：Mode 2 密钥由 Apple 设备的 iCloud 钥匙串 / CloudKit PCS（Manatee）托管而非从独立密码通过 PBKDF2 派生；Web 会话（cookies）不含设备钥匙串圈私钥，因此 Android 第三方端无法本地解密 Mode 2 备忘录，仅可对历史自定义密码（**Mode 1：`CryptoIterationCount > 0`**）实现本地 PBKDF2-HMAC-SHA256 + AES-KW + AES-GCM 解密。

---

### §6.8 N3 共享备忘录 / 共享文件夹与协作链接探针结论（2026-12-08）

1. **`com.apple.notes` `shared` 数据库 (`cloudkit.share`) 实测结构**：
   - `/database/1/com.apple.notes/production/shared/zones/list` 返回他人共享给当前账号的所有自定义 Zone（如 `ownerRecordName` 归属分享者的 `Notes` Zone），再经 `shared/records/changes` 拉取 `Folder`、`Note`、`Attachment`、`Media`、`InlineAttachment` 与 `cloudkit.share`（记录名 `Share-<UUID>`）。
   - `cloudkit.share` 顶层及字段关键属性：`shortGUID`（如 `"07cYQd-MtuQT2Zyh5FPy9Bm2Q"`）、`displayedHostname`（国区为 `"www.icloud.com.cn"`）、`participants`（含 `owner` / `userIdentity.nameComponents` / `permission`）、`publicPermission`、`rootRecord`（指向被共享的 `Note` 或 `Folder`）。
   - **官方协作链接拼接公式**：`https://<displayedHostname>/notes/<shortGUID>`（`displayedHostname` 缺失时默认 `www.icloud.com`），与网页端/Apple 端「拷贝链接」完全一致。
2. **单条共享 vs 共享文件夹权限与链接继承**：
   - **单条笔记共享**：`cloudkit.share.rootRecord` 指向 `Note`，`Note.shareRecordName` 非空；
   - **共享文件夹**：`cloudkit.share.rootRecord` 指向 `Folder`，子 `Note` 自身 `shareRecordName` 为空而 `folderId` 指向该共享 `Folder`；客户端通过 `(folderId, scope = "shared")` 解析 `effectiveSharePermission` / `isReadOnlyShared` / `effectiveShareUrl` / `isFolderLevelShareUrl`，只读共享禁用写操作并在正文顶部展示分享者与权限提示。
   - **置顶记录归属**：`Note_UserSpecific` 在共享库 Zone 中同样可能返回 `ERR_CONFLICT`，`togglePinNote` 需走 `CONFLICT` 刷新重放逻辑。
3. **纯 HTTP 新建 `cloudkit.share` 协议边界**：
   - 向私有库 `ckdatabasews` 直接发送新建 `cloudkit.share`（或向分享记录写入受邀人）会返回 **`BAD_REQUEST: Record must already exist and have a stable URL`** / **`NOT_FOUND: Missing share to add correct share keys`**——Apple 要求浏览器/客户端本地完成 Web PCS 密钥交换并附带 `invitedPCS`、`selfAddedPCS`、`shortTokenHash` 字段。
   - 因此对已共享笔记/文件夹，客户端直接提供原生「拷贝共享链接 / 发送共享链接 / 网页管理」；对未共享私有笔记，提供「前往网页端开启协作共享」跳转入口并在关闭后自动增量同步，同时全量支持多页 A4 PDF 与 Markdown 富文本导出。

---

## 7. iCloud Reminders 实测字段字典（R0 探针结论）

> **来源**：2026-12-08，真实国区账号（`dsid=20118126497`，真机 `21051182C`），两轮只读探针（43 条记录：33 `Reminder` / 4 `List` / 2 `Alarm` / 2 `AlarmTrigger` / 1 `Attachment` / 1 `Account`）。临时探针代码已删除。

### 7.0 端点与鉴权结论

| 服务 / Cookie | 实测结论 |
| --- | --- |
| Cookie | 无独立 `PCS-Reminders`；现有 `X-APPLE-WEBAUTH-PCS-Cloudkit` 自动解密全部 `ENCRYPTED_BYTES` |
| `webservices["reminders"]` (`pXX-remindersws`) | `/rd/startup` 返回 `200` 但 `Reminders: []`（仅历史迁移列表壳子），**不可作为数据源** |
| `ckdatabasews` 容器 | **`com.apple.reminders`**（`production/private` 与 `production/shared`） |
| `private/zones/list` | `Reminders`（`REGULAR_CUSTOM_ZONE`、`atomic: true`）、`RemindersMigration`、`_defaultZone` |
| `records/query` | ❌ `Reminder` / `List` / `Account` 均报 `400 FIELD_NOT_QUERYABLE` |
| `records/changes` / `changes/database` / `records/modify` / `assets/upload` | ✅ 全通（全量/增量同步主通道为 `records/changes` + `syncToken`） |

### 7.1 CloudKit RecordType 实测字段表

| RecordType | 关键字段（实测） | 说明 |
| --- | --- | --- |
| `Account` | `DidChooseToMigrate`, `DidFinishMigration`, `ListIDsMergeableOrdering` (`BYTES`), `PersonIDSalt` (`ENCRYPTED_BYTES`), `ResolutionTokenMap`, `SharedListIDsToOwnerNames` | `recordName = Account/<ownerRecordName>`；`ListIDsMergeableOrdering` 为 CRDT `OrderedSet` Protobuf |
| `List` | `Name`, `Color` (JSON: `daHexString`/`ckSymbolicColorName`/RGBA), `IsGroup`, `IsLinkedToAccount`, `ReminderIDs` (JSON UUID 数组), `SortingStyle`, `ShouldAutoCategorizeItems`, `ShouldCategorizeGroceryItems`, `Deleted`, `ResolutionTokenMap` | `recordName = List/<UUID>` |
| `Reminder` | `TitleDocument` (`ENCRYPTED_BYTES`), `NotesDocument` (`ENCRYPTED_BYTES`), `List` (`REFERENCE`), `Completed`, `CompletionDate`, `AllDay`, `StartDate`, `DueDate`, `TimeZone`, `Flagged`, `Priority` (`0`无/`1`高/`5`中/`9`低), `AlarmIDs`, `AttachmentIDs`, `RecurrenceRuleIDs`, `HashtagIDs`, `AssignmentIDs`, `CreationDate`, `LastModifiedDate`, `Deleted`, `ResolutionTokenMap` | `recordName = Reminder/<UUID>`，`parent = List/<UUID>` |
| `Alarm` | `AlarmUID`, `Reminder` (`REFERENCE`), `TriggerID`, `DueDateResolutionTokenAsNonce` (`NUMBER_DOUBLE`), `Deleted` | `recordName = Alarm/<UUID>`，`parent = Reminder/<UUID>` |
| `AlarmTrigger` | `Alarm` (`REFERENCE`), `Type` (`"Date"` 等), `DateComponentsData` (`BYTES`), `Deleted` | `recordName = AlarmTrigger/<UUID>`，`parent = Alarm/<UUID>`；`DateComponentsData` 为明文 UTF-8 JSON |
| `Attachment` | `FileAsset` (`ASSETID` → `cvws`), `FileName`, `FileSize`, `Type` (`"Image"` 等), `UTI`, `Width`, `Height`, `Reminder` (`REFERENCE`), `Deleted` | `recordName = Attachment/<UUID>`，`parent = Reminder/<UUID>` |

### 7.2 写回三大协议红线（实测确认）

1. **`TitleDocument` / `NotesDocument` 双压缩格式**：均封装与 Notes 同构的 `topotext` (`TTMergeableString`) Protobuf，但 iOS 原生使用 **GZIP（`1f 8b 08`）**、iCloud 网页端使用 **ZLIB（`78 9c`）**。解码必须按首字节魔数自动识别。
2. **`ResolutionTokenMap` 字段级 CRDT**：JSON 结构 `{"map": {"<camelCaseField>": {"replicaID": "<UUID>", "counter": N, "modificationTime": <CFAbsoluteTime>}}}`，其中 `CFAbsoluteTime = UnixSeconds - 978307200.0`。任何字段修改必须递增对应 `counter` 并刷新 `modificationTime`，否则 Apple `remindd` 合并时会丢弃修改。
3. **`Alarm.DueDateResolutionTokenAsNonce` 精确公式**：实测与 `Reminder.ResolutionTokenMap["dueDate"]` 严格对应：
   `DueDateResolutionTokenAsNonce = float64(dueDateToken.counter) * 1e11 + dueDateToken.modificationTime`
   （实测样本：`counter=1, modificationTime=759304427.59735799` → `1.0075930442759735E11`）。

### 7.3 R3 扩展样本实测补充（2026-12-08，69 条记录）

| RecordType / 字段 | 实测线格式与语义 |
| --- | --- |
| `Hashtag` | `recordName = Hashtag/<UUID>`，`parent = null`，字段：`Name`（无 `#` 前缀）、`Reminder` (`REFERENCE`)、`CreationDate`、`Type = 0`、`Deleted`；关联至 `Reminder.HashtagIDs` |
| 子任务 (`Reminder.ParentReminder`) | `ParentReminder` (`REFERENCE` → 父 `Reminder/<UUID>`)，`parent` 与 `List` 仍指向所属 `List/<UUID>`，`ResolutionTokenMap` 含 `parentReminder` |
| 提前提醒 (`Reminder.DueDateDeltaAlertsData`) | `ENCRYPTED_BYTES` 自动解密为**明文 UTF-8 JSON**：`{"accountIdentifier":...,"reminderIdentifier":...,"dueDateDeltaAlerts":[{"identifier":...,"dueDateDeltaUnit":0,"dueDateDeltaCount":-30,"creationDate":<CFAbsoluteTime>,"minimumSupportedAppVersion":0}]}`（`unit`: `0`=分、`1`=时、`2`=天、`3`=周、`4`=月） |
| URL 附件 (`Attachment`) | `Type = "URL"`、`UTI = "public.url"`、`URL = "http://..."`、`Reminder` (`REFERENCE`)，无需 MMCS 上传（可另含服务端自动生成的 `MetadataAsset`） |
| `RecurrenceRule` | `Frequency`（`0`日/`1`周/`2`月/`3`年）、`Interval`、`EndDate` (`TIMESTAMP`)、`FirstDayOfTheWeek`、`OccurrenceCount`、`Reminder` (`REFERENCE`) |
| `List.BadgeEmblem` | 图标名（如 `"lifestyle2"`）或 Emoji JSON（如 `{"Emoji" : "🤪"}`）；购物列表带 `ShouldCategorizeGroceryItems = 1` 与 `GroceryLocaleID` |
| 只读扩展触发器与字段 | `AlarmTrigger(Type="Location")` 带 `Title`/`Latitude`/`Longitude`/`Radius`/`Proximity`（`1`到达/`2`离开）；`AlarmTrigger(Type="Vehicle")` 带 `Event`（`1`上车/`2`下车）；`Reminder.ContactHandles` 为 `{"phones":[...],"emails":[...]}` |

### 7.4 R3 共享列表协作与 iOS 26 / macOS 26「紧急」闹钟探针结论（2026-12-11）

1. **`com.apple.reminders` `shared` 数据库（`cloudkit.share` + `Assignment`）实测结构**：
   - `shared/zones/list` 返回他人共享给当前账号的 `Reminders` Zone（`ownerRecordName` 归属分享者，**注意 `"atomic": false`**，写回共享库时必须关闭 `atomic`）。
   - `private` 库 `Account.SharedListIDsToOwnerNames` 记录 `<listUUID> -> <ownerRecordName>` 映射。
   - `shared/records/changes` 返回 `cloudkit.share`（含 `shortGUID`、`displayedHostname`、`owner`、`participants[]` 含 `participantId`/`userRecordName`/`nameComponents`/`permission`、`RootRecord = List/<UUID>`）、共享 `List`（顶层自带 `share`/`shortGUID`/`displayedHostname`）、`Reminder`、`Alarm`、`AlarmTrigger`、`Attachment`、`RecurrenceRule` 与 `Assignment`。
   - **官方共享链接公式**：`https://<displayedHostname>/reminders/<shortGUID>`（与 Notes 共享链接同构）。
   - **`Assignment`（指派给）记录**：`recordName = Assignment/<UUID>`，`parent = Reminder/<UUID>`，字段含 `EncryptedAssigneeIdentifier`（匹配 `participants[].participantId`）、`EncryptedOriginatorIdentifier`、`OwningReminderIdentifier`、`Reminder` (`REFERENCE`)、`AssignedDate`、`Status = 1`、`Deleted`。
   - **共享提醒的个人 `#标签` 跨库存储规则**：受邀者在共享提醒上添加的 `#标签` 并不写入 `shared` 库，而是存放在本人 **`private` 库的 `Hashtag` 记录**，无 `Reminder` 引用字段，改由 `SharedToMeReminderCKIdentifier = <reminderUUID>` 关联回共享提醒。
2. **iOS 26 / macOS 26「紧急」（Urgent Alarm）真实判定与双向写回协议**：
   - `ResolutionTokenMap` 中的 `prefersUrgentPresentationStyleForDateAlarms` 在所有 iOS 26 提醒上默认存在（未开启「紧急」时也会出现），**不可用于判断紧急状态**。
   - 开启/关闭「紧急」开关后（**个人与共享提醒均相同**），`Reminder` 记录写入 **`UrgentPresentationAlarmsAsData`（`ASSETID`）** 与 **`UrgentPresentationAlarmsChecksum`（128 字符 SHA-512 十六进制）**，并在 `ResolutionTokenMap` 递增 `urgentPresentationAlarmsChecksum`。
   - `UrgentPresentationAlarmsAsData` 下载内容为明文 UTF-8 JSON：
     `{"account":[{"personID":"<Base64>","isEnabled":true|false,"modifiedOn":<CFAbsoluteTime>}],"minimumSupportedVersion":20251103}`
   - **`personID` 派生公式（已实账密码学验证）**：`Base64(HMAC-SHA256(key = Base64Decode(Account.PersonIDSalt), msg = UTF8(ownerRecordName)))`；共享提醒内每个参与者按各自 `personID` 独立保存 `isEnabled` 开关状态。

---

## 8. iCloud Calendar 实测协议字典（C0 探针结论）

> **来源**：2026-12-09，真实国区账号（`dsid=20118126497`，小米 Pad 5 SDK 36 与三星 SM-F9760 SDK 37），4 轮受控探针（含只读端点枚举、CalDAV/CloudKit 排除验证、以及全天/多日全天日程「创建 → 读回 → 删除清零」闭环）。临时探针代码与云端测试事件已全部清理。

### 8.0 端点与鉴权结论

| 服务 / 协议 | 实测结论 |
| --- | --- |
| **Web `webservices["calendar"]`（主通道）** | `https://p203-calendarws.icloud.com.cn:443`（`status=active`）；**直接复用现有 Web Cookie**，无需独立 `PCS-Calendar` Cookie 或 App 专用密码 |
| **标准 CalDAV (`pXX-caldav.icloud.com[.cn]`)** | Web Cookie 发 `PROPFIND /{dsid}/calendars/` 返回 **`HTTP 401 WWW-Authenticate: Basic realm="MMCalDav"`**，无法复用 Web 会话 |
| **CloudKit (`ckdatabasews`)** | `com.apple.calendar` / `com.apple.calendars` / `com.apple.ical` 全部返回 **`401 AUTHENTICATION_FAILED`**，日历不走 CloudKit |

### 8.1 `calendarws` 核心端点与参数约束

| 端点 | 方法与参数约束 | 返回体与注意事项 |
| --- | --- | --- |
| `/ca/allcollections` | `GET`，必填 `dsid`, `lang`, `usertz`, `startDate`, `endDate`（**短窗口 ~1 个月**；不带日期或 3 个月跨度返回 `HTTP 400`） | `{"Collection": [...]}`，含全部日历本及日历本级 **`ctag`**（用于零流量变更判断） |
| `/ca/startup` | `GET`，同上（单月窗口 `200`，3 个月窗口或 `POST` 返回 `400`） | `{"Collection": [...]}`（当窗口内有日程时同时返回 `Event`/`Alarm`） |
| `/ca/events` | `GET`，必填 `dsid`, `lang`, `usertz`, `startDate`, `endDate`（**实测支持 3 年 ~ 10 年大跨度一次性拉取**） | 无事件返回 `{}`；有事件返回 `{"Event": [...], "Alarm": [...]}` |
| `/ca/eventdetail/{pGuid}/{guid}` | `GET`，带 `dsid`, `lang`, `usertz` | 返回 `extendedDetailsAreIncluded: true`、`invitees: []` 与完整 `Alarm[]` |
| `/ca/events/{pGuid}/{guid}`（写入） | `POST` + `?methodOverride=PUT`（含 `startDate`/`endDate`）；Body: `{"Event": {...}, "ClientState": {"Collection": [{"guid":..., "ctag":...}]}}` | `HTTP 200`，返回 `{"guid": ..., "pGuid": ..., "ChangeSet": {...}}` |
| `/ca/events/{pGuid}/{guid}`（删除） | `POST` + `?methodOverride=DELETE`；Body: `{"Event": {"pGuid": ..., "guid": ...}, "ClientState": ...}` | `HTTP 200`，返回 `{"ChangeSet": {...}}` |

### 8.2 实测数据结构陷阱（必须遵守）

1. **`endDate[6]` 含义反转**：iCloud 日期 7 元组中 `startDate = [yyyyMMdd, y, m, d, h, min, minutesFromMidnight]`，但 **`endDate[6] = 1440 - minutesFromMidnight`**（距午夜剩余分钟数，供 Web UI 计算底部偏移）。解析必须只取 `[1..5]`（年/月/日/时/分），不得依赖 `[6]`。
2. **全天日程为闭区间且 `tz: null`**：
   - 单日全天（如 `2026-12-20`）：`allDay=true, tz=null, startDate=[20261220,2026,12,20,0,0,0], endDate=[20261220,2026,12,20,0,0,0], duration=0`。
   - 三日全天（`12-20..12-22`）：`startDate=12-20, endDate=12-22, duration=2880`。
   - 写入 Android `CalendarContract.Events` 时必须转为 **UTC 开区间**：`EVENT_TIMEZONE="UTC"`、`ALL_DAY=1`、`DTSTART = UTC(startDate 00:00)`、`DTEND = UTC(endDate 00:00) + 1 day`。
3. **`Alarm.measurement` 为 JSON 对象且 `Alarm[]` 有重复**：
   - `/ca/events` 响应中 `Alarm[].measurement` 为原生 JSON 对象 `{"before":true,"weeks":0,"days":0,"hours":1,"minutes":0,"seconds":0}`（Go 端用 `json.RawMessage` 兼容对象与字符串双形态）。
   - 同一 `Alarm.guid` 会在 `Alarm[]` 中重复出现，必须按 `guid` 去重。
4. **Android `CalendarContract.Calendars.CAL_SYNC1` 陷阱**：
   - AOSP `CalendarProvider` 将 `CAL_SYNC1` 视为传统 Google Calendar Feed URL，写入 `ctag` 到 `CAL_SYNC1` 会为每个日历本触发额外的 `FEED` 同步任务。同步游标 `ctag` / `etag` 必须存放于 **`CAL_SYNC2` / `CAL_SYNC3`**。

### 8.3 C2 双向写回、受邀人、附件与重复规则实测补充（2026-12-09）

1. **受邀人（`Invitee[]`）与附件（`attachments[]`）真实结构**：
   - `/ca/events` 列表接口仅返回 `organizer` 字符串与 `attachments: [{id, name, size(字符串), type, url}]`；受邀人对象不内嵌在 `Event.invitees`（该字段仅为 ID 字符串数组 `["<evGuid>:<email>"]`），而是由 `/ca/eventdetail/{pGuid}/{guid}` 在顶层 **`"Invitee": [...]`** 返回（含 `commonName`、`email`、`inviteeStatus`：`ACCEPTED`/`DECLINED`/`TENTATIVE`/`NEEDS-ACTION`、`isOrganizer`、`isMe`）。
   - **行程时间提醒边界**：苹果 `calendarws` 会直接过滤 Mac/iOS 的「行程时间（`X-APPLE-TRAVEL-DURATION`）」及绑定行程时间的动态出发提醒（返回 `"alarms": []`），仅返回普通固定时间提醒。
2. **写回与重复规则（`POST /ca/events/{pGuid}/{guid}?methodOverride=PUT`）**：
   - **定时+提醒写入**：`Alarm[].measurement` 必须传原生 JSON 对象 `{"before":true,"weeks":0,"days":0,"hours":0,"minutes":15,"seconds":0}`（传字符串报 `400`），且 `endDate[6]` 严格满足 `1440 - (endHour*60 + endMinute)`。
   - **重复规则写入**：`Event.recurrence` 填 `"<guid>:RECURRENCE"`、`Event.recurrenceMaster = true`，并在顶层传 `"Recurrence": [{"guid":"<guid>:RECURRENCE","pGuid":"<guid>","freq":"daily|weekly|monthly|yearly","interval":1,"count":3,"byDay":[...]}]`（内嵌 `Event.recurrence = {...}` 报 `400`）。
   - **回读新 `etag` 与字段保真**：PUT `200` 响应不直接返回新 `etag`，需紧接一次 `/ca/eventdetail` 回读以回写本地 `SYNC_DATA1`；更新已有事件前先读回 `/ca/eventdetail` 合并未知字段，可避免误删 Mac 端已挂载的附件、地图链接与受邀人。

---

## 9. iCloud 联系人协议（`contactsws`，K0 真机实测 2026-12-09）

### 9.0 端点与鉴权结论

| 服务 / 协议 | 实测结论 |
| --- | --- |
| **Web `webservices["contacts"]`（主通道）** | `https://p203-contactsws.icloud.com.cn:443`（`status=active`）；**直接复用现有 Web Cookie**，无需独立 PCS Cookie 或 App 专用密码，覆盖联系人 + 分组全套读写删 |
| **头像下载与上传（`photo`）** | **下行**：`photo.url` 位于 `https://gateway.icloud.com[.cn]/contacts/{dsid}/ck/card/{hash}`，带现有 Web Cookie `GET` 返回 `HTTP 200 image/jpeg`（无 Cookie 返回 `421`）；**上行**：经分析官方 `icloud.com/applications/contacts2` 逻辑并真机实测，`uploadimagews` 已废弃（返回 `410 Gone`），真实上传通道为在 `POST /co/contacts/card`（新建）或 `POST /co/contacts/card?method=PUT`（更新）请求体中直接内联 `photo: {"url": "data:image/jpeg;base64,...", "crop": {"x":0,"y":0,"width":W,"height":H}}`（data URL 上限 `229376` 字符），服务端返回全新 `photo.signature` 与 `gateway` URL；移除头像时从卡片中删除 `photo` 字段即可 |
| **标准 CardDAV（`pXX-contacts.icloud.com[.cn]`）** | Web Cookie 请求 `/{dsid}/carddavhome/card/` 返回 `HTTP 400 Bad Request`，不走 Web Cookie 体系 |

### 9.1 `contactsws` 核心端点与必传参数约束

> **强制参数约束**：除 `/co/startup` 外，`/co/changeset`、`/co/contacts/card`、`/co/groups/card` **全部必须携带 `order=last,first` 与 `locale=zh_CN`**（连同 `clientVersion=2.1`、`dsid`、`clientId`、`clientBuildNumber`、`clientMasteringNumber`），缺少 `order` / `locale` 直接返回 **`HTTP 400 Bad Request`**。

| 端点 | 方法与参数 | 实测返回与语义 |
| --- | --- | --- |
| `/co/startup` | `GET`，带 `clientVersion=2.1`, `dsid`, `locale`, `order=last,first` | **`HTTP 200`**；返回 `contacts[]`、`groups[]`、`collections[]`、`syncToken`（64 字符）、`prefToken`（24 字符）、`meCardId`、`contactsOrder[]`、`headerPositions`、`recentlyDeleted` |
| `/co/changeset` | `POST`（`GET` 返回 `405`），Query 带 `prefToken` + `syncToken` + `order` + `locale`，空体或 `{}` | **无变更时返回 `HTTP 200 {}`**（零流量心跳检查）；**有变更或 token 过期返回 `HTTP 420 {"errorReason":"Invalid sync token","errorCode":420}`**（客户端收到 420 或非空变更后回落 `/co/startup` 全量对账即可，~350ms） |
| `/co/contacts/card`（读取） | `GET`（或 `POST?method=GET`），带 `prefToken`, `syncToken`, `order`, `locale` | **`HTTP 200`**；返回 `{"contacts": [...]}` |
| `/co/contacts/meCard` | `GET`，同上（`/co/meCard` 返回 `403`） | **`HTTP 200`**；返回当前账号「我的名片」联系人 |
| `/co/contacts/card`（新建） | `POST`，Body: `{"contacts": [{contactId(UUID), firstName, lastName, ...}]}` | **`HTTP 200`**；返回新 `contacts[]`（含服务端 `etag`）、新 `syncToken`、`prefToken`、`contactsOrder` |
| `/co/contacts/card`（更新） | `POST` + `?method=PUT`，Body: `{"contacts": [{contactId, etag, ...}]}` | **`HTTP 200`**，返回递增的新 `etag` 与新 `syncToken`/`prefToken`；**严格为整卡覆盖语义**——未传字段会被服务端清空，因此**更新前必须先与云端/本地缓存原卡合并**，保护 `photo`、`profiles`、`whitelisted`、`relatedNames`、`IMs` 等字段 |
| `/co/contacts/card`（删除） | `POST` + `?method=DELETE`，Body: `{"contacts": [{"contactId":"...","etag":"..."}]}` | **`HTTP 200`**；返回 `deletes: {"contactIds": [...]}` 与新 `syncToken`/`prefToken` |
| `/co/groups/card`（分组增/改/删） | `POST`（新建）/ `POST?method=PUT`（改名或更新 `contactIds`）/ `POST?method=DELETE`（删除），Body: `{"groups": [{groupId, etag?, name?, contactIds?}]}` | 全部 **`HTTP 200`**；返回最新 `groups[]` 或 `deletes: {"groupIds": [...]}` 与新 `syncToken`/`prefToken` |

### 9.2 实测字段形态与边界陷阱

1. **自定义标签极其丰富**：实测真实通讯录中 `phones[].label` 含空字符串 `""`、运营商中文（`中国移动`/`中国联通`/`中国电信`/`中国广电`）、地区/Emoji（`香港`/`🇵🇭`）及标准值（`MOBILE`/`HOME`/`WORK`/`OTHER`）；`emailAddresses[].label` 含 `""`、`iCloud`、`Gmail`、`QQ`、`私人`、`个人`、`personal`、`HOME`、`WORK`。映射至 Android `ContactsContract` 时，非标准标签必须严格落为 `TYPE_CUSTOM` + `LABEL` 并在上行原样写回，严禁丢弃或强行归一为 `OTHER`。
2. **复合嵌套字段精确结构**：
   - `streetAddresses`: `[{"label":"HOME", "field":{"street":"...", "subLocality":"...", "city":"...", "state":"...", "postalCode":"...", "country":"...", "countryCode":"cn"}}]`
   - `IMs`: `[{"label":"QQ"|"WeChat"|..., "field":{"IMService":"...", "userName":"..."}}]`
   - `profiles`: `[{"field":"...", "user":"..."}]`
   - `relatedNames`: `[{"label":"PARTNER"|"PARENT"|"BROTHER"|"SPOUSE"|"CHILD"|"FATHER"|"MOTHER"|"YoungerBrother"|"YoungerSister"|<自定义>, "field":"..."}]`
   - `urls`: `[{"label":"HOMEPAGE"|"HOME"|<自定义>, "field":"..."}]`
   - `birthday`: `"YYYY-MM-DD"`（若无年份需兼容 `1604-MM-DD` / `isBirthdayYearless`）
   - `photo`: `{"signature":"<24chars>", "url":"https://gateway.icloud.com[.cn]/contacts/...", "crop":{"x":0,"y":0,"width":320,"height":320}}`
3. **分组归属存储在 `groups[].contactIds`**：联系人卡片自身不带 `groupIds` 数组，而是在顶层 `groups[]` 的每个分组对象里维护 `contactIds: ["<contactId>", ...]`。
4. **整卡覆盖保护**：`POST /co/contacts/card?method=PUT` 会丢弃请求体中缺失的任何字段。Android 上行更新既有联系人前，必须将本地改动合并到原卡 JSON（保留原 `photo`、`profiles`、`whitelisted`、`isGuardianApproved`、`nonGregorianBirthday` 及未编辑扩展字段）后再提交。

---

## 10. iCloud 储存空间协议（真机实测 2026-12-29）

对标 `icloud.com[.cn]/storage/`，兼容国区（`icloud.com.cn`）与国际区（`icloud.com`），均直接复用已登录 Web Cookie（调用前需过滤空值 Cookie 项，见 [PITFALLS.md §27](PITFALLS.md)）：

| 能力 | 端点与方法 | 实测字段与要点 |
| --- | --- | --- |
| **总览与分类用量** | `POST {accountBase}/setup/ws/1/storageUsageInfo`（回退 `setupBase`） | 返回 `storageUsageInfo`（`totalStorageInBytes` / `usedStorageInBytes` / `commerceStorageInBytes` / `compStorageInBytes`）、`storageUsageByMedia[]`（`mediaKey` / `displayLabel` / `displayColor` / `usageInBytes`）、`quotaStatus`、`familyStorageUsageInfo.familyMembers[]`；采用 1024 二进制换算 |
| **备份设备数** | `GET {accountBase}/setup/web/device/getDevices` | 与官方网页端一致，仅统计 `latestBackup` 非空（或显式备份标记）的设备，不把无备份的 Mac / Watch 算入 |
| **云端照片与视频精确计数** | `POST {ckdatabasews}/database/1/com.apple.photos.cloud/production/private/records/lookup` | 查询 `zoneName="PrimarySync"`、`recordName="PrimarySync-0000-LI"`（`CPLLibraryInfo`），取 `fields.photosCount.value` 与 `fields.videosCount.value` |
| **家庭成员头像** | `Icloudcore.fetchContactsStartup` + `fetchContactPhotoBase64`（回退 `getFamilyMemberPhoto`） | 优先按 `familyMembers[].appleId` 或姓名匹配通讯录 `photo.url` 并下载（Go 层返回字段为 `imageBase64`） |
| **官方扩容方案预览** | `GET https://gatewayws.icloud.com[.cn]/acsegateway/v1/accounts/{dsid}/web/screens/upsells/{base64(ctx)}` | `ctx = externalApp_com.apple.icloud_yourStoragePage`；仅展示 Apple 官方档位与参考价，客户端无任何内购 |
| **可用 Apple 设备与跳转通知** | `GET {setupBase}/setup/ws/1/getCoDEligibleDevicesList`（回退 `POST .../cb`）；`POST {setupBase}/setup/ws/1/continueOnDevice` | 管理储存空间传 `{"feature":"iCloudStorageManage"}`；查看方案跳转传 `{"feature":"iCloudPlanUpgradePayOnDevice","context":"...","action":"..."}`，仅向用户 Apple 设备发送跳转通知 |

