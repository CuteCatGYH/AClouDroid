# F-Droid & IzzyOnDroid 发布指南

本项目通过 Gradle `productFlavors`（维度 `distribution`）区分发行渠道，并内置了按 ABI 递增的 `versionCode` 映射与 Fastlane 商店元数据。

## 1. Gradle 渠道说明

| Flavor | `BuildConfig.ENABLE_SELF_UPDATE` | 适用渠道 | 构建命令 |
| :--- | :--- | :--- | :--- |
| `github`（默认） | `true`（开启 GitHub Release 检查与更新弹窗） | GitHub Releases / IzzyOnDroid | `./gradlew :app:assembleGithubRelease` |
| `fdroid` | `false`（彻底隐藏自更新入口与后台检查） | F-Droid 官方仓库（`fdroiddata`） | `./gradlew :app:assembleFdroidRelease` |

### 分 ABI `versionCode` 规则
为满足 F-Droid / IzzyOnDroid 多架构分包要求，[app/build.gradle.kts](../app/build.gradle.kts) 自动按 `baseVersionCode * 10 + abiOffset` 计算每个 APK 的 `versionCode`：
- `armeabi-v7a`: `+1`（例如 `11` → `111`）
- `arm64-v8a`: `+2`（例如 `11` → `112`）
- `x86`: `+3`（例如 `11` → `113`）
- `x86_64`: `+4`（例如 `11` → `114`）

## 2. 源码合规核对清单
- **开源协议**：GPLv3（[LICENSE](../LICENSE)），全量依赖均来自 `google()` / `mavenCentral()`，无 GMS / Firebase / 跟踪器。
- **Go 核心源码构建**：提交 F-Droid 官方源时，构建机需在 `prebuild` 阶段删除预编译的 `app/libs/icloudcore*`，再通过 `gomobile bind`（见 [scripts/build_aar.sh](../scripts/build_aar.sh)）从 `go-core/` 现场编译。
- **离线地理索引**：`app/src/main/assets/geo/world_geo.aclg` 由 [scripts/build_geo_index.py](../scripts/build_geo_index.py) 基于开源地理数据构建。
- **Fastlane 元数据**：位于 `fastlane/metadata/android/{en-US,zh-CN}/`，IzzyOnDroid 与 F-Droid 均会自动读取。

## 3. F-Droid 官方源 `metadata/app.acloudroid.qwq.yml` 参考模板

```yaml
Categories:
  - Internet
  - Multimedia
License: GPL-3.0-only
AuthorName: CuteCatGYH
SourceCode: https://github.com/CuteCatGYH/AClouDroid
IssueTracker: https://github.com/CuteCatGYH/AClouDroid/issues
Changelog: https://github.com/CuteCatGYH/AClouDroid/releases

AutoName: AClouDroid

AntiFeatures:
  NonFreeNet:
    en-US: Connects to Apple's proprietary iCloud services (and optional third-party Anisette servers for native large-file uploads).

RepoType: git
Repo: https://github.com/CuteCatGYH/AClouDroid.git

Builds:
  - versionName: 0.3.4
    versionCode: 112
    commit: v0.3.4
    subdir: app
    gradle:
      - fdroid
    output: build/outputs/apk/fdroid/release/app-arm64-v8a-fdroid-release-unsigned.apk
    prebuild:
      - rm -f libs/icloudcore.aar libs/icloudcore-sources.jar
      - cd ../go-core && gomobile bind -target=android/arm64 -androidapi 29 -javapkg=com.getup -o ../app/libs/icloudcore.aar .

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: 0.3.4
CurrentVersionCode: 112
```

> **说明**：如需同时分发 `armeabi-v7a`，可在 `Builds:` 中新增一条 `versionCode: 111`、`-target=android/arm` 的条目。发版前请同步更新 `fastlane/metadata/android/{en-US,zh-CN}/changelogs/<versionCode>.txt`。
