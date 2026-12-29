<p align="center">
  <img src="docs/images/ic_launcher_round.png" width="100" alt="AClouDroid Icon"/>
</p>

<h1 align="center">AClouDroid</h1>

<p align="center">
  <b>在 Android 上直接访问你的 iCloud ！不需要 iPhone ，不需要 iPad ，也不需要开电脑</b>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-10%2B-34A853?logo=android&logoColor=white" alt="Android 10+"/>
  <img src="https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin Compose"/>
  <img src="https://img.shields.io/badge/Go-gomobile-00ADD8?logo=go&logoColor=white" alt="Go gomobile"/>
  <img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="GPL-3.0"/>
</p>

<p align="center">
  <a href="https://github.com/CuteCatGYH/iClouDroid/releases">下载安装</a> · <a href="https://github.com/CuteCatGYH/iClouDroid/issues">问题反馈</a>
</p>

---

## ✨ 功能特性

**📷 浏览你的 iCloud**
登录 Apple ID，在 Android 上查看 iCloud 中的照片库、云盘文件。支持月分组视图与年月快速跳转，也可全屏预览并查看 EXIF/GPS 元数据。

**🔄 本地相册自动备份至 iCloud**
支持后台增量上传照片和视频至 iCloud。自动识别 Motion Photo（安卓动态照片），以 Apple 原生 Live Photo 格式无损写入。内置本地指纹与云端双重查重，可避免重复上传。

**📸 Live Photo双向互转**
- **下载**：iCloud Live Photo → Google Motion Photo、小米动态照片
- **上传**：本地 Motion Photo、小米动态照片 → Apple Live Photo

**📁 iCloud Drive 云盘**
支持浏览、上传与下载文件，也可新建和重命名，或移动与删除内容，同时支持查看 iWork 文档。

**📝 iCloud 原生备忘录**
支持查看与原生编辑富文本与核对清单，也支持原生表格和 `#标签`。日常使用涵盖拖拽排版和图片/音频/涂鸦预览，同时支持共享备忘录与共享文件夹协作查看及系统分享直存。导出方面支持 iCloud 协作链接、多页 PDF 和 Markdown 分享。

**📱 系统集成**

- 接入系统文件选择器，可从任意支持系统文件选择器的 APP 中直接访问 iCloud 内容
- 接入系统分享菜单，现可直接使用系统分享功能将文件上传至 iCloud Drive / iCloud Photo
- 支持 Android 13+ `CloudMediaProvider`。在微信、小红书等第三方 App 选图时，可直接选择 iCloud 照片与视频。
- **系统日历与联系人双向同步**：在 Android 系统账户中创建统一的原生 `iCloud` 账号，无需额外密码或步骤，即可直接同步至系统日历与通讯录。日历同步涵盖受邀人与提醒，以及重复规则和附件摘要。联系人同步支持分组与高清头像，以及自定义标签，在系统日历或通讯录中新建/编辑/删除后会自动写回 iCloud。

**🎨 多套原生设计语言与高级材质**
内置 **Material 1/3**、**Miuix (HyperOS)** 与 **One UI 8/9** 四套可切换的界面风格。支持 Android 12+ Monet 动态取色与浅色 / AMOLED 纯黑深色外观，并支持 Android 13+ 实时毛玻璃、渐进模糊顶栏和悬浮毛玻璃胶囊底栏。

---

## 🚀 开始使用

1. 安装并打开 APP，跟随向导完成自定义设置
2. 使用 Apple ID 登录（记得勾选「信任此浏览器」）
3. 开始浏览与同步
4. **可选**：进入「设置 → 系统整合」，通过 Shizuku 授权激活云端媒体提供方

---

## 📊 功能状态

| 功能 | 状态 |
| --- | --- |
| iCloud 登录（国区 / 国际区） | ✅ |
| 照片与视频浏览（日视图 / 月视图） | ✅ |
| 月分组 + 年月快速跳转 | ✅ |
| EXIF 元数据查看 | ✅ |
| Live Photo 下载自动转换为与本机兼容的动态照片 | ✅ |
| 本地相册自动备份上传 | ✅ |
| Motion Photo 上传自动转换为 Live Photo  | ✅ |
| 系统 PhotoPicker 集成 (Android 13+) | ✅ |
| 定时周期扫描与全量对账 | ✅ |
| iCloud Drive 文件管理 | ✅ |
| 动态 Monet 取色与深/浅色外观 | ✅ |
| 多套界面风格（Material 3 / Miuix / One UI 8/9）与实时毛玻璃 | ✅ |
| iCloud 备忘录（富文本 / 清单 / 表格 / 共享查看 / PDF 与 Markdown 导出） | ✅ |
| iCloud 提醒事项（原生编辑 / 精准闹钟与强提醒 / 桌面小组件） | ✅ |
| iCloud 系统日历双向同步  | ✅ |
| iCloud 系统联系人双向同步 | ✅ |
| 原生 iCloud 储存空间查看与家庭共享用量（支持 4 套风格可视化与「在设备上继续」） | ✅ |

---

## ❓ 常见问题

**Q：我的密码安全吗？**
A：登录完全通过本地 WebView 进行，与浏览器登录 icloud.com 一致。App 仅加密保存 Apple 颁发的会话凭证（Cookie/Token），不保存任何密码

**Q：第一次加载为什么要等一会？**
A：首次需要从 iCloud 读取全部数据索引。App 支持后台扫描，你可以先浏览已加载的内容

**Q：设置要在哪里才能找到？**
A：设置选项在“照片”页面右上角的账号信息按钮里哦

**Q：遇到 bug 该怎么反馈？**
A：请前往『设置-关于』中导出日志，并前往 [Issues](https://github.com/CuteCatGYH/AClouDroid/issues) 页面提交反馈

**Q：我用的是某国产手机，为什么我手机拍摄的动态照不被支持？**
A：部分国内厂商使用的动态照片不是标准的 Motion Photo，需要进行针对性适配。若请求适配，请提交[Issues](https://github.com/CuteCatGYH/AClouDroid/issues)并附对应机型所拍摄的动态照片

---

## 📌 注意事项

- 在 iPhone/Mac 上新拍的照片需上传至 iCloud 并在 AClouDroid 触发同步后才会呈现
- 开启自动备份时，建议将 AClouDroid 的电池优化设为「不受限制」，可在设置内调整备份相关选项。

---

## 🤝 致谢

本项目在开发过程中参考了以下开源项目：

- [rclone/rclone](https://github.com/rclone/rclone) — HTTP 会话与网络通信底座
- [icloud-photos-downloader/icloud_photos_downloader](https://github.com/icloud-photos-downloader/icloud_photos_downloader) — CloudKit 协议结构与字段对照参考
- [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) — HyperOS 风格 Compose 组件与实时毛玻璃材质库

---

## 📜 License

This project is licensed under the [GNU General Public License v3.0](LICENSE).

---

> **免责声明**：本项目为个人开发的第三方开源客户端，与 Apple Inc. 无任何关联。
> 使用前请确保你了解并遵守 iCloud 的使用条款，并自行承担账号与数据相关风险。
