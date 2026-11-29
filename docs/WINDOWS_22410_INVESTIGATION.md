# Windows `-22410` 排查报告（2026-11-26 ~ 2026-11-28）

## 1. 一句话结论

**GSA `-22410` 包含两层叠加原因：（1）自 2026-10 起 Apple 在 `gsa.apple.com/grandslam/GsService2` 对 ADI 平台与 `X-Mme-Client-Info` 做匹配校验，`Windows ADI` 配 `com.apple.AOSKit` 会触发 `hsc=409 → -22410`，改为 GSA 阶段发 `com.apple.iTunes/12.9.3`、MobileMe/CloudKit 阶段切回 Windows `AOSKit` 可绕过；（2）**微软商店版 iCloud `15.10.39.0`（MSIX x64 `CoreADI`）** 即使重建全新 `adi.pb` 并改发 `com.apple.iTunes`，仍会在 2FA 后二次 SRP 触发 `-22410`；只有**非商店经典版 iCloud `7.4`（或 iTunes 同源 `CoreADI`）** 搭配该分流方案能全链路跑通 `LOGIN PASS` + `CKAPPINIT PASS`。**

1. **最终根因与 2026-11-28 完整解法（已实测闭环 + 开源矩阵印证）**：
   - 当使用 Windows `iCloud` 配置出的 `<PC> <Windows; ...>` `adi.pb` 直接以 `com.apple.AOSKit` 身份访问 `gsa.apple.com/grandslam/GsService2` 时，首轮 SRP `complete` 虽成功并在受信任设备弹出 2FA，但服务端返回异常的 **`Status.hsc=409`（`0x199`）、`au=""`、`pet=true`**，`/auth/verify/trusteddevice` 返回 HTTP `401`，`/GsService2/validate` 返回 `ec=0` 但 **`idmsdata=""`**，随后二次 SRP `init` 及该 `MD-M` 此后的所有 SRP `init` 都会立即被标记为 **`-22410`**。
   - 结合 `Dadoum/anisette-v3-server#61/#62`（2026-10 平台校验矩阵）实测证实：`Windows ADI` 走 GSA 时将 `X-Mme-Client-Info` 设为 **`<PC> <Windows;6.2(0,0);9200> <com.apple.iTunes/12.9.3>`** 可正常通过 GSA 与 2FA 而不被拉黑；进一步实验同时证明 `mmeAuthToken` 与 `mobileMeLogin` 传入的 `X-Mme-Client-Info` 强绑定——若全程用 `com.apple.iTunes`，`get_account_settings` 仅返回 `[mailToken mmeAuthToken]`（缺少 `cloudKitToken`）；而**仅在 GSA 阶段使用 `com.apple.iTunes/12.9.3` 换取 `PET`，进入 `mobileMeLogin` / `get_account_settings` / `ckAppInit` 后切回 Windows `AOSKit`**，即可同时拿到 `mmeAuthToken` 与 `cloudKitToken` 并打开 Photos zone（`CKAPPINIT PASS`）。
   - **开源对照印证**：查阅 `rileytestut/AltServer-Windows`（`AnisetteDataManager.cpp` L78, L380–424）源码可见，AltServer 不直接拿 `<PC> <Windows>` + `AOSKit` 走 `GsService2`，而是将机器配置为 Mac 身份；而自 2026-10 起 `anisette-v3-server#62` 验证 Android `libCoreADI.so` 在 `midFinishProvisioning` 会触发 `-29003`，只有 Mac ADI+Mac 与 Windows ADI+`com.apple.iTunes` 通过。
2. **为什么官方 iCloud 重登没有消除 `-22410`（已实测）**：在 `.59`（商店版）与 `.238`（经典版）客户端内重新验证登录 Apple 账户后，`C:\ProgramData\Apple Computer\iTunes\adi\adi.pb` 文件时间戳仍未变化（`.59` 仍停留在 `2026-11-19 20:21`、`MD-M sha256=e96f01f86aa23216`），重启 `anisette-server.exe` 读出的仍是已被标黑的旧 `MD-M`，`init` 依旧报 `-22410`。
3. **经典版 vs 商店版的架构事实（已实测）**：非商店经典独立版 iCloud `7.4` 的 `AOSKit.dll`（`129.8.2.225`）仅为 **32 位 (`x86`)**，当前 `anisette-server.exe` 为 **64 位 (`x64`)** 无法加载它；而商店版 `15.10.39.0` 原生为 `x64`，且能正常生成有效指纹与正常轮转的 OTP。

---

## 2. 实验矩阵（全部时间均为 2026-11-26，除非另有标注）

> 账号代号说明：**账号 A** = 同一测试 Apple ID（两台 Windows 机器的 iCloud 客户端均已登录此账号）；**账号 X** = 虚构的不存在账号（用于确认服务端正常走账号校验路径）。所有 `init` 实验均使用 `go-core/native/live_init_test.go`（`TestLiveInitOnly`，无密码、不触发 2FA），每组仅发 1 次。

| 编号 | 时间 | 指纹来源 | 发送身份摘要 | 测试操作 & 账号 | 结果（实测） | 性质 |
|---|---|---|---|---|---|---|
| 基线 | 11-25 21:33 | 商店版PC `15.10.39.0` | 真实 AOSKit 身份（`73194688..`） | GSA `init`（账号 A） | ✅ `OK` | 实测（交接记录） |
| 基线 | 11-25 21:35 | 商店版PC `15.10.39.0` | 真实 AOSKit 身份（`73194688..`） | 完整登录（账号 A） | ❌ Mac 弹 2FA，App 跳过验证码 → 401；此后 21:50 起连续 `-22410` | 实测（交接记录） |
| **E0** | 15:43 / 15:47 | 商店版PC `15.10.39.0` | 包外读取缓存 DLL | 连续 2 次 + 重启 1 次 + 35s 间隔采样 | `Device-Id`/`LU`/`MD-M` 跨重启不变；`X-Apple-I-MD` 35s 后变化（`MD_CHANGED=True`）；`adi` 在 `ProgramData`（11-19） | 实测 |
| **E3** | 15:47 | 商店版PC `15.10.39.0` | `Invoke-CommandInDesktopPackage` | 尝试包上下文启动 | ❌ `0x80070005 E_ACCESSDENIED`（SSH 会话无权） | 实测 |
| **E1-1** | 16:27 | 商店版PC `15.10.39.0` | 真实 AOSKit（`MD-M: okxnjSEa..`） | GSA `init`（账号 A） | ❌ `GSA error -22410: This action could not be completed. Try again.` | 实测 |
| **E1-2** | 16:27 | 商店版PC `15.10.39.0` | 真实 AOSKit（`MD-M: okxnjSEa..`） | GSA `init`（账号 X） | `GSA error -20970: Your account information was entered incorrectly.`（对照组有效） | 实测 |
| **E1-3** | 16:27 | `new.ani.sidestore.io` | SideStore Mac 身份 | GSA `init`（账号 A） | ✅ `OK`（账号 A 未被全平台封禁） | 实测 |
| **E2** | 16:37 | 商店版PC `15.10.39.0` | 真实 AOSKit + 临时改 `gsa.go` UA/capp/cbid/svct 为 Windows `iCloud` | GSA `init`（账号 A） | ❌ `GSA error -22410`（H3 证伪，已还原 `gsa.go`） | 实测 |
| **E4** | 16:40 | 经典版PC `7.4`（全新 PC） | 32位探针 AltServer 伪装 Mac + 随机 UUID（`MD-M: yjzCqasS..` 旧） | GSA `init`（账号 A） | ❌ `GSA error -22410`（**此时污染了该旧 MD-M**） | 实测 |
| **E4b-1** | 16:48 | 经典版PC `7.4` | 32位探针提取真实 x86 AOSKit 身份（仍沿用 16:40 旧 `MD-M`） | GSA `init`（账号 A） | ❌ `GSA error -22410` | 实测 |
| **E4b-2** | 16:49 | 经典版PC `7.4` | 32位探针真实 x86 AOSKit 身份（旧 `MD-M`） | GSA `init`（账号 X） | `GSA error -20970: Your account information was entered incorrectly.` | 实测 |
| **E4c-1** | 16:54 | 经典版PC `7.4` | **备份并清空 `ProgramData\...\adi`，重启 iCloud 生成全新 `MD-M`** + 真实 x86 AOSKit 身份 | GSA `init`（账号 A） | ✅ **`OK`**（同一 PC、同一账号 A、仍登着经典版 iCloud） | 实测 |
| **E4c-2** | 17:00 | 经典版PC `7.4` | 同 E4c-1 全新 `MD-M` + 真实 x86 AOSKit 身份 | 完整登录 `BeginLogin`（账号 A，真实密码） | GSA SRP ✅ (`pet=true au=""`) → `mobileMeLogin` 触发 Mac 2FA 弹窗，但代码未进验证码框直接 `v1 loginDelegates HTTP 200 status=1` / `setup/authenticate HTTP 401` 退出 | 实测 |
| **P2-1** | 17:17 | 经典版PC `7.4` | 重置 ADI（`MD-M sha256=26627e2eb0a626e6`） | `mme_2fa_probe` 抓完整 `Status` + `/GsService2/validate` | 首次抓到 `Status.hsc=0x199 (409), au="", pet=true`；`/validate` 返回 `HTTP 200 ec=0 idmsdata=""`；随后 `re-SRP` 即报 `-22410` | 实测 |
| **P2-2** | 21:24 | 经典版PC `7.4` | 重置 ADI（`MD-M sha256=d2726605d061dbf2`） | `hsc==409` 按 `trustedDeviceSecondaryAuth` 推送 2FA | `pushTrustedDevice` 返回 HTTP `401` → 回退 `requestSMS` HTTP `403`，但 Mac 已在 SRP `complete` 弹窗；随后 `init` 即报 `-22410` | 实测 |
| **P2-3** | 21:33 | 经典版PC `7.4` | 重置 ADI（`MD-M sha256=f1950b3b2ad8b603`） | 跳过推送（`hsc=409`）+ `/validate` 后直接用首轮 PET 调 MobileMe | `/validate` `ec=0` → 直接 MobileMe 仍 `status=1`/`401` → 回退二次 SRP 报 `-22410` | 实测 |
| **P2-4** | 21:46–21:48 | 商店版PC `15.10.39.0` | 官方客户端重验证登录后重启 `anisette-server.exe` | 检查 `adi` 目录与无密码 `init` | `adi.pb` 仍为 `11-19 20:21`，`MD-M` 仍为 `e96f01f86aa23216`，`init` 仍 `-22410`（官方重登未重建 `adi.pb`） | 实测 |
| **实验 1** | 21:57 | 经典版PC `7.4` | 重置 ADI（`MD-M sha256=4f5bac2091960263`），**0 次无密码 `init`** | 直接执行 `e4c_login` 完整登录（排除 `init` 占次数假设） | 首轮 `BeginLogin` OK（`hsc=409`）→ 2FA 后直接 MobileMe 401 → 二次 SRP 仍 `-22410` | 实测 |
| **实验 2** | 22:03 | 经典版PC `7.4` | 重置 ADI（`MD-M sha256=9b53761b9a646617`），0 次 `init` + Windows `iCloud` 头与 `cpd` | `gsa.go` 切为 `Apple-iCloud/7.4` UA 与 `iCloud`/`com.apple.iCloud` | 首轮 `hsc=409` → `/validate` `HTTP 200 ec=0 has_idmsdata=false` → MobileMe 401 → 二次 SRP 仍 `-22410` | 实测 |
| **实验 3** | 22:15 | 经典版PC `7.4` | 重置 ADI（`MD-M sha256=40a5c55865c37532`），0 次 `init` + 完全对齐 `AltSign` `cpd`/头 | `gsa.go` 对齐精简 `cpd`（整型 `RINFO` 等）、4 头 POST 与 `Xcode` 2FA 头 | 结果仍一字不差：`hsc=409` → `/validate` `ec=0 has_idmsdata=false` → MobileMe 401 → 二次 SRP `-22410` | 实测 |
| **实验 4** | 11-28 | 商店版PC `.59`（独立临时目录） | C++/x64 ELF loader + `libCoreADI.so` (`Provision` 原型) | `midStartProvisioning` → `ADIProvisioningStart` → `midFinishProvisioning` | `Start` 两步成功，但 `midFinishProvisioning` 返回 HTTP `401 ec=-29003`（确认被 Apple 封堵，已回退原型） | 实测 |
| **实验 5** | 11-28 | 经典版PC `7.4` | 重置 ADI（`42cb660c529f6ace`）+ GSA/MobileMe 均覆写为 `<PC> <Windows;6.2(0,0);9200> <com.apple.iTunes/12.9.3>` | `e4c_login` 全程 2FA + 二次登录 + `get_account_settings` | 2FA 过审无 `-22410`（紧接 `complete` 遇 `HTTP 503`），再次登录即 `hsc=200` + `LOGIN PASS`；但 `get_account_settings` 仅返回 `[mailToken mmeAuthToken]`，切 `AOSKit` 查 `get_account_settings` 报 401 | 实测 |
| **实验 6** | 11-28 | 经典版PC `7.4` | 沿用实验 5 已信任 ADI，GSA 保持 `com.apple.iTunes/12.9.3`，MobileMe/CloudKit 切回 Windows `AOSKit` | `mobileMeLogin` → `get_account_settings` → `ckAppInit` | ✅ **`LOGIN PASS` + `CKAPPINIT PASS: Photos zone opened!`** | 实测 |
| **实验 7** | 11-28 | 经典版PC `7.4` | 收口进 `go-core/native`，代理关闭覆写（原样转发 `.238` Windows `AOSKit` JSON），重置全新 ADI（`d428292f99ce0075`） | 完整 2FA 流程；`validate` 后 1.5s 内遇 `HTTP 503` 升级为 `2s→4s→8s→15s` 退避后复测同一 ADI | 2FA 校验使 `d428292f99ce0075` 完成信任（未触发 `-22410`），复测直接 `hsc=200` + **`LOGIN PASS` + `CKAPPINIT PASS: Photos zone opened!`** | 实测 |
| **实验 8** | 11-28 | 商店版PC `15.10.39.0`（`.59`） | 两次清空 `adi` 生成全新 `MD-M`（`07d0568cdbffa768`、`d0c6b20f0c2edd1c`），分别配 `com.apple.iTunes/12.9.3` 与 `<PC> <Windows; 6.2.9200.9974; Win8 Core; x64> <com.apple.iTunes/12.13.4.4>`（全新服务端进程） | 完整 2FA 流程（`e4c_login`） | 首轮均 `hsc=409`，2FA 后二次 SRP `init` 仍报 **`-22410`**（确认微软商店版 MSIX `CoreADI` 不可用于 GSA `com.apple.iTunes` 分流） | 实测 |
| **实验 9** | 11-28 | `.59` 桌面版 iTunes `12.13.12.3` 签发 `adi.pb` + 商店版 `15.10.39.0` `AOSKit.dll` | 清空 `adi` 后由 `C:\Program Files\iTunes\iTunes.exe`（`CoreADI64.dll 4.17.0`）自动生成全新 `adi.pb`（`MD-M sha256=faecbfc7fe1aed45`），服务端仍加载商店版 `AOSKit.dll` | 完整 2FA 流程（`e4c_login`） | 首轮 `hsc=409`，2FA 后二次 SRP `init` 仍报 **`-22410`**（证实不能经由商店版 `AOSKit.dll` 生成 OTP，必须直接调用非商店版组件） | 实测 |
| **实验 10** | 11-28 | `.59` 桌面版 iTunes `12.13.12.3`（未登录）`CoreADI64.dll (v4.17.0)` + 商店版 `AOSKit.dll (133.3)` | 隔离目录用桌面版 `CoreADI64.dll v4.17.0` 替换商店版 `v7.2.0`（已确认进程实际加载 `CoreADI64.dll v4.17.0`）并全新生成 `adi.pb`（`MD-M sha256=5d1b5f6421cbf98b`） | 完整 2FA 流程（`e4c_login`） | `self-test OK`，首轮 `hsc=409`，2FA 后二次 SRP `init` 仍报 **`-22410`**（排除了 `CoreADI64.dll` 版本差异本身） | 实测 |
| **实验 11** | 11-28 | `.59` 桌面版 iTunes `12.13.12.3`（清 `adi` 后重登）+ 商店版 `AOSKit.dll (15.10.39.0)` | 清空 `adi` 后在桌面版 iTunes 重新登录账号 A 生成全新 `506B` `adi.pb`（`MD-M sha256=4a1e342362776aa4`），走原版 `anisette-server.exe` | 完整登录（`e4c_login`） | 首轮 `BeginLogin init` 即报 **`-22410`**（已穷尽排除商店版 `AOSKit.dll 15.10.39.0` 路径） | 实测 |
| **实验 12** | 11-28 | `.238` 经典版 PC `7.4` + 仓库正式编译 **`anisette-server-x86.exe`** | `build.bat x86` 编译（动态定位 32 位 `AOSKit.dll` 内部函数，无硬编码 RVA）→ `.238` 原样吐出指纹（`MD-M sha256=d428292f99ce0075`） | `e4c_login` 完整登录 + `ckAppInit` | `self-test OK`，`hsc=200` → **`LOGIN PASS` + `CKAPPINIT PASS: Photos zone opened!`** | 实测 |

---

## 3. 身份与 ADI 存储对比表（仅记录脱敏哈希）

| 项目 | 商店版 PC（`15.10.39.0`） | 经典版 PC（`7.4`，E4/E4b 旧 ADI） | 经典版 PC（`7.4`，E4c 重置 ADI 后） | SideStore 公开对照 |
|---|---|---|---|---|
| `X-Mme-Device-Id` | `73194688..` (`40ac53e3f725546b`, len=62) | `8CFCDA97..` (`228a07192e05f67e`, len=62) | `8CFCDA97..` (`228a07192e05f67e`, len=62) | `2643D57D..` (len=36) |
| `X-Apple-I-MD-LU` | `8D6BCB6A..` (`bf5fdca0f5b74142`, len=32) | `2A440979..` (`8c2e14162ee72fb8`, len=32) | `2A440979..` (`8c2e14162ee72fb8`, len=32) | `MjY0M0Q1..` (len=48) |
| `X-Apple-I-MD-M` | `okxnjSEa..` (`e96f01f86aa23216`, len=80) | `yjzCqasS..` (`5fbc549f1f0b27d4`, len=80) | `yjzCqasS..` (`68c02ac6a3862836`, len=80) | `x+MffmDL..` (len=80) |
| `X-Mme-Client-Info` | `<PC> <Windows; 6.2.9200.9974; Win8 Core; x64> <com.apple.AOSKit/133.3 (com.apple.iCloud/15.10.39.0)>` | `<PC> <Windows; 6.2.9200/SP0.0; W> <com.apple.AOSKit/129.7 (com.apple.iCloud/7.4)>` | 同左 | `<MacBookPro13,3> <Mac OS X;10.12.6;16G29> <com.apple.AuthKit/1 (com.apple.akd/1.0)>` |
| ADI 存储位置 | `C:\ProgramData\Apple Computer\iTunes\adi\`（`LocalCache` 内无 `adi` 副本） | `C:\ProgramData\Apple Computer\iTunes\adi\` | 同左（16:54 重新生成 `adi.pb` + `adi-A0F89D8E.pb`） | 远端服务器 |
| 偏好文件位置 | 仅包内 `LocalCache\Roaming\Apple Computer\Preferences\com.apple.AOSKit.plist` | `%APPDATA%\Apple Computer\Preferences\com.apple.AOSKit.plist` | 同左 | — |

---

## 4. 假设验证结论

1. **H1（商店版打包 / ADI 状态错位导致 `-22410`）**：**证伪（高置信度）**。
   - E0 确认商店版包内并无单独的虚拟化 `adi` 目录，包外服务端运行时的 OTP 也能随时间正常轮转（35s `MD_CHANGED=True`）。
   - E4/E4b/E4c 在全新的非商店经典版 PC 上完整复现了“异常尝试 → 同一 `MD-M` 在 `init` 阶段持续 `-22410` → 清空 `adi` 换新 `MD-M` 后立即 `init OK`”，且实验 1–3 在经典版上 100% 复现 `hsc=409` → `-22410`。
2. **H2（无密码 `TestLiveInitOnly` 消耗未完成 `init` 配额）**：**证伪（高置信度）**。
   - 实验 1 在重置 ADI 后发送 **0 次** `TestLiveInitOnly`，直接调用 `BeginLogin` → `SubmitCode`，二次 SRP `init` 依然报 `-22410`。
3. **H3（GSA 请求头混搭 / `cpd` 扩展字段 / 2FA 请求头缺失）**：**证伪（高置信度）**。
   - 实验 2（干净 `MD-M` + Windows `iCloud` UA/`capp`/`cbid`/`svct`）与实验 3（干净 `MD-M` + 完全对齐 `AltSign` 的 `ALTAppleAPI+Authentication.m` 精简 `cpd`、整型 `X-Apple-I-MD-RINFO`、4 头 POST 与 `Xcode` 2FA 头）均与之前一字不差：首轮返回 `hsc=409, au=""`，`/validate` 返回 `ec=0` 但 `has_idmsdata=false`，直接 MobileMe 仍 `status=1`/`401`，二次 SRP 均报 `-22410`。
4. **真实根因（高置信度，实测闭环 + 开源源码印证）**：
   - `gsa.apple.com/grandslam/GsService2`（`akd` 原生 SRP + `/auth/verify/trusteddevice` + `/GsService2/validate` + 二次 SRP）是面向 Mac/iOS `AuthKit` 的协议流程，要求客户端处于 Mac/iOS `AuthKit` 身份语义下。
   - 直接复用 Windows `iCloud` 生成的 `<PC> <Windows; ...>` `adi.pb` 时，Apple 在首轮 `complete` 即返回 `hsc=409, au=""`，不进入 `trustedDeviceSecondaryAuth`，`/validate` 不下发 `idmsdata`（不升级 PET），并把该 Windows `MD-M` 在后续 `GsService2` SRP `init` 上拉黑为 **`-22410`**。
   - 对照 `rileytestut/AltServer-Windows`（`AnisetteDataManager.cpp` L78, L380–424）可见：连 AltServer 自身也不直接拿 `<PC> <Windows>` 身份跑 `GsService2`，而是将机器临时配置为 `<MacBookPro15,1> <Mac OS X;...>` 身份后再生成 Anisette。
   - 而官方 iCloud for Windows 客户端重新登录/验证不会重建 `C:\ProgramData\Apple Computer\iTunes\adi\adi.pb`，因此旧 `MD-M` 仍保持 `-22410`。

---

## 5. 最终解决方案与落地状态

1. **已落地的客户端分流方案（无需重写 Windows `anisette-server`）**：
   - **`go-core/native/anisette.go`**：新增 `gsaClientInfoFor` 与 `icloudClientInfoFor`。当识别到 Windows 指纹（`<PC>` / `<Windows>`）时，GSA 阶段统一发送 `<PC> <Windows;6.2(0,0);9200> <com.apple.iTunes/12.9.3>` 以避免 `-22410`；MobileMe / CloudKit 阶段保持服务端原样返回的 Windows `AOSKit` 字符串（若服务端本身发 `com.apple.iTunes`，则自动回退到 Windows iCloud `AOSKit`），确保换出的 `mmeAuthToken` 包含 `cloudKitToken`。
   - **`go-core/native/gsa.go`、`mme.go`、`ck.go`**：接入 `gsaClientInfoFor` / `icloudClientInfoFor`，识别 `Status.hsc == 409`（`au=""` 时等待用户直接输入已推送的 2FA 验证码），并在 GSA `HTTP 503` 时记录 `Retry-After`。
   - **`go-core/native/login.go`**：`SubmitCode` 在 2FA 校验通过后重新拉取一次 Anisette 再做二次 SRP，并对 `validate` 后紧随的瞬时 `HTTP 503` 提供 `2s → 4s → 8s → 15s` 退避重试与 Anisette 刷新。
   - **`go-core/native/native_test.go`**：补充 `gsaClientInfoFor` 与 `icloudClientInfoFor` 单测，全量 `go test -count=1 ./...` 通过。
2. **Windows 服务端现状与恢复方法（32 位经典版 `x86` 已落地并验证）**：
   - 实验 8–11 已实测排除微软商店版 `AOSKit.dll 15.10.39.0`；只有**非商店经典版 iCloud（`7.4`）32 位 x86 `AOSKit.dll`** 能配合上述客户端分流跑通全链路。
   - `scripts/anisette_server/windows` 已落地 `build.bat x86`（产出 `anisette-server-x86.exe`，动态定位 32 位 `AOSKit.dll` 内部函数，无硬编码 RVA），并在 `.238` 上完整通过 `self-test OK`、`LOGIN PASS` 与 `CKAPPINIT PASS`（实验 12）。
   - 若此前用已被拉黑的 `MD-M` 触发过 `-22410`，在经典版 iCloud 环境下一次性清空 `C:\ProgramData\Apple Computer\iTunes\adi\` 并重开一次 iCloud 生成新 `adi.pb` 即可恢复。
