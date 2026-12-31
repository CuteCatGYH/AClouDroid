# AClouDroid Google Play 上架执行手册与表单清单

> 适用版本：`v0.3.5+`（`play` product flavor）  
> 签名策略：**方案 B — PEPK 托管现有 `CuteCatGYH` 发布密钥**（实现 Google Play / GitHub Release / F-Droid 三端无缝覆盖升级）  
> 账号规划：新注册 Google Play 个人开发者账号（首次正式版前需完成 12 人 × 14 天封闭测试）

---

## 一、`play` 渠道改造与包体规格速查

| 项目 | `play` 渠道状态 | 说明 |
| --- | --- | --- |
| 应用包名 | `app.acloudroid.qwq` | 与 GitHub / F-Droid 一致 |
| SDK / 16 KB 对齐 | `minSdk 29` / `targetSdk 37` / 全 4 个 `.so` 均 16 KB 对齐 | 已达标 |
| 产物格式 | Android App Bundle (`.aab`) | `./gradlew :app:bundlePlayRelease` |
| `versionCode` 编码 | `baseVersionCode * 10 + 5`（当前 `12` → `125`） | GitHub / F-Droid 分包为 `120..124`，下版 `base=13` 分包 `130..134`、Play `135`，三端覆盖升级严格单调不倒挂 |
| 语言包拆分 | `bundle.language.enableSplit = false` | 避免 Play 下发单语包导致应用内切换语言失效 |
| 自更新 | `ENABLE_SELF_UPDATE = false` | 完全关闭 GitHub Releases 检查与 APK 下载 |
| 移除的受限权限/组件 | `USE_EXACT_ALARM`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`、`USE_FULL_SCREEN_INTENT`、`ShizukuProvider` 及 `rikka.shizuku` 全部依赖 | 由 `app/src/play/AndroidManifest.xml` 与独立 flavor sourceSet 彻底剔除 |
| 保留的系统集成 | `SCHEDULE_EXACT_ALARM`（用户按需授权精准闹钟）、`ICloudMediaProvider`（用于向 Google 申请官方云端媒体白名单）、`ICloudDocumentsProvider`（SAF）、Calendar/Contacts SyncAdapter | 全部为 Play 合法路径 |

---

## 二、方案 B：PEPK 密钥托管与 Upload Key 准备

> ⚠️ **安全红线**：切勿将任何 `.jks` / `.keystore`、密码或加密密钥文件提交到 Git 仓库！

1. **在 Play Console 创建应用后，先进入「测试和发布 → 设置 → 应用签名（Play App Signing）」**，选择 **「导出并上传来自 Java 密钥库的密钥（Export and upload a key from a Java keystore）」**。
2. 从 Play Console 页面下载 `pepk.jar` 和 Google 提供的加密公钥（`encryption_public_key.pem`），使用你现有的 `CuteCatGYH` keystore 执行加密导出（确认证书指纹为 `f7dc2edc5b88d5f6dc1e23f0cd24308bf05ca6423157f7cb20ca5c54a8744e8a`）：
   ```bash
   java -jar pepk.jar \
     --keystore=/path/to/your-release.jks \
     --alias=your_key_alias \
     --output=encrypted_private_key.pem \
     --include-cert \
     --rsa-aes-encryption \
     --encryption-key-path=/path/to/encryption_public_key.pem
   ```
3. **强烈建议同时创建独立的 Upload Key**（上传密钥，只用于给传给 Google Play 的 `.aab` 签名，不与正式发布私钥混用）：
   ```bash
   keytool -genkeypair -v \
     -keystore play-upload-key.jks \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -alias play-upload
   keytool -export -rfc \
     -keystore play-upload-key.jks \
     -alias play-upload \
     -file upload_certificate.pem
   ```
4. 将 `encrypted_private_key.pem` 与 `upload_certificate.pem` 上传到 Play Console 完成绑定。
5. **打包并签名 Play AAB**：
   ```bash
   ./gradlew :app:bundlePlayRelease
   jarsigner -verbose -sigalg SHA256withRSA -digestalg SHA-256 \
     -keystore /path/to/play-upload-key.jks \
     app/build/outputs/bundle/playRelease/app-play-release.aab \
     play-upload
   ```
6. **本地实机用 `bundletool` 验收（上传前必跑）**：
   ```bash
   bundletool build-apks \
     --bundle=app/build/outputs/bundle/playRelease/app-play-release.aab \
     --output=/tmp/acloudroid-play.apks \
     --ks=/path/to/play-upload-key.jks --ks-key-alias=play-upload
   bundletool install-apks --apks=/tmp/acloudroid-play.apks
   ```
   验收要点：
   - OOBE 权限页不再出现「全屏强提醒」，电池优化跳转系统电池优化列表无崩溃；
   - 设置 → 关于页显示 `v0.3.5 (Build 125) · Google Play`，无「检查更新」，点击「隐私政策」正常打开；
   - 设置 → 系统照片选择器弹窗无 Shizuku / ADB / Root 入口，点按钮正常跳系统设置；
   - 提醒事项无全屏强提醒催促横幅，精准闹钟（`SCHEDULE_EXACT_ALARM`）与铃声通知正常触发。

---

## 三、隐私政策托管（已通过 Firebase Hosting 上线）

- **正式公开链接（HTTPS 免登录直达）**：`https://app.baka.ltd/privacy-policy`
- 应用内「设置 → 关于 → 隐私政策」与 Play Console 隐私政策字段均统一指向该地址。

---

## 四、商店视觉素材与文案复核结论

仓库 `fastlane/metadata/android/{en-US,zh-CN}/` 已有现成素材，**上架 Google Play 前需注意以下 2 处视觉调整**：

1. **应用图标（`512×512` 满铺正方形 PNG — 已备好）**：
   - `fastlane/.../icon.png` 仅为 `192×192` 且带预裁透明圆角，不符合 Play 控制台要求；
   - 已按 Android Adaptive Icon 标准视口（`72/108`）+ 莫兰迪玫瑰粉底色（`#C3A4A0`）+ Lanczos-3 重采样导出专用于 Play Console 上传的 **32-bit 512×512 无圆角满铺图标**：[docs/play-assets/play-icon-512.png](play-assets/play-icon-512.png)（148 KB）。
2. **首版 Play 商店截图请先跳过 `phoneScreenshots/4.jpg`**：
   - `4.jpg` 展示的是「系统云端媒体设置（含 Google 相册图标）」。在 Google 官方批准 AClouDroid 加入 Cloud Media Provider 白名单之前，普通用户从 Play 安装后无法直接在该系统菜单中看到 AClouDroid，上架展示该图可能被 Play 审核判定为「功能与实际不符（Misleading Claims）」。
   - **建议**：首版上传 `phoneScreenshots/1, 2, 3, 5, 6, 7.jpg`（6 张手机图）+ `tenInchScreenshots/1, 2, 3, 4.jpg`（4 张平板图），待官方白名单获批后再补回 `4.jpg`。
   - （可选优化：英文主列表的 `featureGraphic.png` 与截图内的手机画面目前是中文界面，不影响过审；如面向海外推广，后续可在 Demo Mode 切英文重新截一批英文 UI 图。）
3. **商店标题 / 简介与免责声明**：
   - `title.txt`：`AClouDroid`（不含 Apple 商标，安全）
   - `short_description.txt`（已写明非官方开源客户端，长度均 ≤ 80 字符）
   - `full_description.txt`（首段明确直连 Apple、无开发者服务器，尾段附独立开源非官方免责声明）
   - 注：Play 商店文案如提及「可选强提醒」，在 `play` 版指闹钟铃声与锁屏高优先级通知，与实际一致。

---

## 五、Play Console 各项声明表单参考填写

### 1. App Access（应用访问说明）— **防止登录页秒拒的关键**
选择 **「All or some functionality in my app is restricted」→ Add instructions**：
- **Name**：`Offline Demo Mode (No Apple Account Required)`
- **Username / Password**：`N/A (Use Demo Mode button)`
- **Any other instructions**：
  > AClouDroid is an unofficial open-source third-party iCloud client. You do NOT need an Apple Account to review all features.
  > 1. Launch the app and go through the onboarding wizard (on the final step "Ready", tap **"Explore Offline Demo"** / **"离线演示模式"**), OR finish onboarding to reach the Sign-In screen and tap **"Try Demo Mode"** / **"演示模式"** (top-right on phone / left rail on tablet, or below the Sign In button).
  > 2. Confirm the dialog to enter Offline Demo Mode with bundled sample Photos (including Live Photos, Videos, Map, People, Memories), iCloud Drive, Notes, Reminders, Local Backup view, iCloud Storage view, and Settings.

### 2. Photo and Video Permissions Declaration（照片与视频权限声明）
- **保留权限**：`READ_MEDIA_IMAGES`、`READ_MEDIA_VIDEO`
- **Core use case**：选择 **Backup & Sync / Cloud Gallery**（相册自动云备份与跨设备同步）
- **Justification（审核说明）**：
  > AClouDroid's core functionality includes continuous background album backup from the user's local device folders to their personal iCloud Photos library (including Motion Photo to Apple Live Photo conversion and local-vs-cloud duplicate detection). One-time system Photo Picker selection cannot monitor newly captured photos across user-selected albums or run automated incremental backups in the background.

### 3. Foreground Service Permissions Declaration（前台服务声明）
- **声明类型**：`dataSync`（用于 `SystemForegroundService` WorkManager 任务及 `KeepAliveBackupService`）
  - 注：`ReminderAlarmService` 使用 `shortService`（≤ 2 分钟自动停止），不触发受限 FGS 审查。
- **Use case & Justification**：
  > `FOREGROUND_SERVICE_DATA_SYNC` is used for user-initiated and user-enabled long-running data synchronization tasks with iCloud: (1) incremental background photo/video backup to iCloud Photos, (2) batch downloading iCloud Photos/Drive files to local storage, and (3) full iCloud library metadata scans. A persistent progress notification with Pause/Cancel controls is displayed while active.
- **需录制并上传 YouTube（设为 Unlisted 不公开）的演示视频（30–60 秒）**：
  1. 进入 Demo Mode 或登录状态 → 打开「备份」Tab 勾选一个本地相册或触发下载队列 / 全库扫描；
  2. 下拉系统通知栏，清晰展示带实时进度条和「暂停/取消」按钮的前台服务通知；
  3. 点击通知内的「取消」或停止操作，展示通知随之消失。

### 4. Data Safety（数据安全表单）
严格与 [PRIVACY.md](../PRIVACY.md) 对齐：
- **Does your app collect or share any of the required user data types?** → **No**（开发者不运营任何服务器；数据由用户设备直连用户自己的 Apple iCloud 账户，无开发者侧收集，无广告/统计共享）。
  - *备注*：根据 Google Play Data Safety 定义，端到端直连用户自有第三方云服务且不经由开发者服务器中转/收集的数据不计入开发者收集，但如审核员询问，可附注说明「User-initiated direct sync with Apple iCloud; optional map tiles and SHA-256 verified ONNX model downloads only when triggered by user; zero developer servers」。
- **Is all of the user data collected by your app encrypted in transit?** → **Yes**（全链路 HTTPS/TLS）
- **Privacy Policy URL**：`https://app.baka.ltd/privacy-policy`

### 5. 其他常规问卷
- **App Category**：Productivity（效率）或 Tools（工具）
- **Ads**：No, my app does not contain ads
- **Content Rating (IARC)**：无暴力/色情/赌博/用户生成公开社区内容，通常评定为 `Everyone / 3+`
- **Target Audience**：选择 **13–15, 16–17, 18 and over**（或仅 **18 and over**），**切勿勾选 13 岁以下**，避免触发 Families 儿童政策专项审查
- **News / COVID-19 / Financial / Government / Health**：全部选 **No**

---

## 六、新个人开发者账号 12 人 × 14 天封闭测试通关指南

1. 注册 Google Play 个人开发者账号（一次性 \$25，完成实名与支付验证，**务必由本人操作**）。
2. 创建应用 → 选择 **Closed testing（封闭测试）** 轨道，上传签名后的 `app-play-release.aab`。
3. 招募 **15–20 名**测试者（留出余量防中途退出跌破 12 人），将他们的 Google Play 邮箱加入测试列表（或建一个 Google Group 统一管理）。
4. 审核通过后，把 **Web Opt-in 链接**发给测试者，请每位测试者在手机上点「成为测试人员」并从 Play 商店安装打开至少一次，**持续保持已加入状态满连续 14 天**。
5. 14 天期间收集真实反馈（例如在 GitHub Issues / 群里记录），并在第 7–10 天发 1 个小修复版本（`baseVersionCode = 13` → `135`），有助于正式版申请问卷一次性通过。
6. 满 14 天后提交 **Apply for Production Access** 问卷，如实填写测试来源、收到的反馈以及对应修复即可。

---

## 七、向 Google 申请官方 Android Cloud Media Provider 白名单

本 `play` 版本**已完整保留 `ICloudMediaProvider`**（authority: `app.acloudroid.qwq.cloudmedia`，仅移除了 Shizuku 依赖和提权注入代码），为官方白名单接入做好了准备：
1. 先完成 Google Play 正式版上架（Google 审核 Cloud Media Provider 试点资格要求应用已在 Google Play 上架且包名与签名证书可验证）。
2. 通过 Android 官方文档入口（[Android Photo Picker Cloud Media Provider Pilot](https://developer.android.com/training/data-storage/shared/photopicker#cloud-media-providers) / Google Partner 申请表单）提交包名 `app.acloudroid.qwq`、发布证书 SHA-256（`f7dc2edc5b88d5f6dc1e23f0cd24308bf05ca6423157f7cb20ca5c54a8744e8a`）与说明文档。
3. 获批并由 Google Play Services 下发白名单后，用户点击应用内「设置 → 系统照片选择器 → 前往系统设置」即可直接勾选 AClouDroid，无需 Shizuku 或 ADB，届时也可把 `phoneScreenshots/4.jpg` 补回商店截图。
