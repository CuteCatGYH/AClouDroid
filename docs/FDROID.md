# F-Droid & IzzyOnDroid 发布指南

本项目通过 Gradle `productFlavors`（维度 `distribution`）区分发行渠道，并内置了按 ABI 递增的 `versionCode` 映射与 Fastlane 商店元数据。

## 1. Gradle 渠道说明

| Flavor | `BuildConfig.ENABLE_SELF_UPDATE` | 适用渠道 | 构建命令 |
| :--- | :--- | :--- | :--- |
| `github`（默认） | `true`（开启 GitHub Release 检查与更新弹窗） | GitHub Releases | `./gradlew :app:assembleGithubRelease` |
| `fdroid` | `false`（彻底隐藏自更新入口与后台检查） | F-Droid 官方仓库（`fdroiddata`） / IzzyOnDroid | `./gradlew :app:assembleFdroidRelease` |

### 分 ABI `versionCode` 规则
为满足 F-Droid / IzzyOnDroid 多架构分包要求，[app/build.gradle.kts](../app/build.gradle.kts) 自动按 `baseVersionCode * 10 + abiOffset` 计算每个 APK 的 `versionCode`：
- `universal`: `+0`（例如 `12` → `120`，同版本中最低，确保从 universal 可平滑升至对应 ABI 分包或下一版 universal）
- `armeabi-v7a`: `+1`（例如 `12` → `121`）
- `arm64-v8a`: `+2`（例如 `12` → `122`）
- `x86`: `+3`（例如 `12` → `123`）
- `x86_64`: `+4`（例如 `12` → `124`）

> 单架构构建支持 `-PtargetAbis=<abi>`（如 `./gradlew :app:assembleFdroidRelease -PtargetAbis=arm64-v8a`），会仅输出对应 ABI 的 APK（不生成其他架构与 universal 包），同时保持相同的 `versionCode` 映射，便于 F-Droid 构建机节省内存与构建时间。

## 2. 源码合规核对清单
- **开源协议**：GPL-3.0-only（[LICENSE](../LICENSE)），全量依赖均来自 `google()` / `mavenCentral()`，无 GMS / Firebase / Crashlytics / 广告或闭源分析 SDK；`onnxruntime-android`（MIT）、`shizuku`（Apache-2.0）、`miuix`（Apache-2.0）均为合规开源依赖。
- **禁用 `DEPENDENCY_INFO_BLOCK`**：[app/build.gradle.kts](../app/build.gradle.kts) 已配置 `dependenciesInfo { includeInApk = false; includeInBundle = false }`，避免 AGP 注入 Google 专有加密依赖块。
- **Go 核心源码构建**：Git 仓库中的 `app/libs/icloudcore.aar` 与 `app/libs/icloudcore-sources.jar` 仅用于本地日常开发；F-Droid 构建配方必须通过 `rm:` 在扫描前删除它们，并在 `build:` 阶段（`fdroid scanner` 通过之后）通过 `gomobile bind -trimpath -ldflags="-s -w -buildid="` 从 `go-core/` 现场编译（见 [scripts/build_aar.sh](../scripts/build_aar.sh)）。
  - 当前 `go-core/go.mod` 固定要求 `go >= 1.26.0` 与 `golang.org/x/mobile v0.0.0-20261011034528-197770444867`。
- **离线地理索引**：`app/src/main/assets/geo/world_geo.aclg`（约 830 KB）由 [scripts/build_geo_index.py](../scripts/build_geo_index.py) 构建（Natural Earth 50m Public Domain + GeoNames `cities15000` CC-BY 4.0 + 中国省市区县边界 GeoJSON）。
  - **审核提示**：若 F-Droid 审核员对中国区 Aliyun DataV 边界数据的再分发协议提出疑问，可改用纯开源数据源（如 OpenStreetMap ODbL / GADM / Natural Earth）重新生成 `world_geo.aclg`。
- **离线演示模式原创素材**：`app/src/main/assets/demo/` 内的风景照片、实况照片伴生视频与短视频均为项目作者本人实拍的原创摄影作品，随本项目按 `GPL-3.0-only` 开源授权分发，不含第三方受限版权素材或个人隐私信息。
- **端侧 AI 模型**：APK 内不含任何闭源模型权重，仅集成开源 MIT 协议的 `onnxruntime-android` 推理引擎；模型文件由用户在设置页按需手动下载并做 SHA-256 校验。
- **Fastlane 元数据**：位于 `fastlane/metadata/android/{en-US,zh-CN}/`，F-Droid 与 IzzyOnDroid 均会自动读取。已完备 `title.txt`、`short_description.txt`、`full_description.txt`、`images/icon.png`、`images/featureGraphic.png`、`images/phoneScreenshots/`（7 张）、`images/tenInchScreenshots/`（4 张）与 `changelogs/{120..124}.txt`。

## 3. F-Droid 官方源 `metadata/app.acloudroid.qwq.yml` 参考模板

> **关键生命周期提示**：F-Droid 构建顺序为 `checkout` → `rm` → `prebuild` → **`scan`** → `build` → `gradle`。
> 必须通过 `rm:` 删除预编译的 `icloudcore.aar` / `icloudcore-sources.jar`，并把 `gomobile bind` 放在 `build:`（而非 `prebuild:`）中执行，否则 `fdroid scanner` 会因检测到 `.aar` 二进制而报错。

```yaml
AntiFeatures:
  NonFreeNet:
    en-US: Connects to Apple's proprietary iCloud services, optional third-party Anisette
      servers for native large-file uploads, and online map tile services (AutoNavi
      / OpenStreetMap / OpenTopoMap / EOX).
Categories:
  - Cloud Storage & File Sync
  - Gallery
  - Note
License: GPL-3.0-only
AuthorName: CuteCatGYH
SourceCode: https://github.com/CuteCatGYH/AClouDroid
IssueTracker: https://github.com/CuteCatGYH/AClouDroid/issues
Changelog: https://github.com/CuteCatGYH/AClouDroid/releases

AutoName: AClouDroid

RepoType: git
Repo: https://github.com/CuteCatGYH/AClouDroid.git
Binaries: 
  https://github.com/CuteCatGYH/AClouDroid/releases/download/v%v/app-fdroid-arm64-v8a-release.apk

Builds:
  - versionName: 0.3.5
    versionCode: 122
    commit: 1197b0d655b6208f78b3c916282d3139cfb804f3
    subdir: app
    sudo:
      - apt-get update
      - apt-get install -y -t trixie-backports golang-go
    gradle:
      - fdroid
    output: build/outputs/apk/fdroid/release/app-fdroid-arm64-v8a-release-unsigned.apk
    srclibs:
      - go@go1.26.9
    rm:
      - app/libs/icloudcore.aar
      - app/libs/icloudcore-sources.jar
    prebuild:
      - sed -i -e 's/-Xmx2048m/-Xmx4096m/' ../gradle.properties
      - sdkmanager 'platforms;android-37.0' 'build-tools;36.0.0'
      - pushd $$go$$/src
      - ./make.bash
      - popd
      - export PATH="$$go$$/bin:$HOME/go/bin:$PATH"
      - export ANDROID_NDK_HOME="$$NDK$$"
      - go install golang.org/x/mobile/cmd/gomobile@197770444867
      - go install golang.org/x/mobile/cmd/gobind@197770444867
      - gomobile init
      - pushd ../go-core
      - gomobile bind -target=android/arm64 -androidapi 29 -javapkg=com.getup -o /tmp/warm.aar
        .
      - popd
      - rm -f /tmp/warm.aar /tmp/warm-sources.jar
    build:
      - export PATH="$$go$$/bin:$HOME/go/bin:$PATH"
      - export ANDROID_NDK_HOME="$$NDK$$"
      - export GOPROXY=off
      - pushd ../go-core
      - gomobile bind -target=android/arm64 -androidapi 29 -javapkg=com.getup -trimpath
        -ldflags="-s -w -buildid=" -o ../app/libs/icloudcore.aar .
      - popd
    ndk: 29.0.14206865
    gradleprops:
      - targetAbis=arm64-v8a

AllowedAPKSigningKeys: f7dc2edc5b88d5f6dc1e23f0cd24308bf05ca6423157f7cb20ca5c54a8744e8a

AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[\d.]+$
VercodeOperation:
  - '%c * 10 + 2'
CurrentVersion: 0.3.5
CurrentVersionCode: 122
```

> **多架构扩展说明**：如需同时分发 `armeabi-v7a`（`121`）、`x86`（`123`）、`x86_64`（`124`），在 `Builds:` 中复制对应条目并替换：
> - `armeabi-v7a`：`versionCode: 121`、`gradleprops: [targetAbis=armeabi-v7a]`、`-target=android/arm`、`output: .../app-fdroid-armeabi-v7a-release-unsigned.apk`
> - `x86`：`versionCode: 123`、`gradleprops: [targetAbis=x86]`、`-target=android/386`、`output: .../app-fdroid-x86-release-unsigned.apk`
> - `x86_64`：`versionCode: 124`、`gradleprops: [targetAbis=x86_64]`、`-target=android/amd64`、`output: .../app-fdroid-x86_64-release-unsigned.apk`
> - 同时将 `VercodeOperation:` 改为数组形式（`'%c * 10 + 1'` .. `'%c * 10 + 4'`）。
>
> 发版前请同步更新 `fastlane/metadata/android/{en-US,zh-CN}/changelogs/<versionCode>.txt`。
