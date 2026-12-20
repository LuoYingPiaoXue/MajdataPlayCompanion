# MajdataPlay 伴侣 (MajdataPlayCompanion)

面向 **MajdataPlay Android APK 版**（数据目录：`/storage/emulated/0/Documents/MajdataPlay/`）的轻量级伴侣工具，集成谱面下载导入、在线皮肤管理与配置文件可视化编辑功能。

> 免责声明：本工具不内置、不提供任何受版权保护的谱面文件或第三方谱面站点链接，所有谱面来源均由用户自行添加与管理。本项目为社区独立工具，与 TeamMajdata 官方无隶属关系。

## 主要功能

- **内置 WebView 浏览器 & 书签管理**
  - 默认使用动态 **Chrome 手机版 UA**（基于设备系统 WebView 自动移除 `; wv` / `Version/x.x` 标识），支持切换 Chrome 桌面版、系统默认 WebView 或自定义 UA。
  - 自定义书签与启动首页管理；下载与浏览共享 Cookie、`User-Agent` 与 `Referer`。
  - 支持 RFC 5987 中文/日文文件名还原、实时下载进度、网页 `blob:` / `data:` 分片下载及 ZIP 魔数识别。
- **自动解析与分类导入 `.zip` / `.adx` 谱面**
  - 解析压缩包内 `maidata.txt`（支持 UTF-8-BOM、UTF-16、UTF-8、Shift_JIS、GB18030），按 `&version=` 与 `&title=` 自动创建目录：
    ```text
    /storage/emulated/0/Documents/MajdataPlay/MaiCharts/<Version>/<Title>/
    ```
  - 缺少 `&version=` 时自动归入 `Import` 目录；兼容平铺单曲包、外层包裹单曲包及多曲合集包。
  - 路径非法字符清洗、UTF-8 字节长度截断（防止 CJK 名称超出 255 字节上限）、屏蔽 `__MACOSX/` 与 Zip Slip 越界路径。
  - 遇到同名目录时弹窗选择：**跳过** / **保留两份 `(1)`** / **覆盖更新**（先写入临时目录再原子切换）。
  - 支持本地文件多选导入及系统「打开方式」导入。
- **在线皮肤管理（集成 [TeamMajdata/MajdataPlay-Skins](https://github.com/TeamMajdata/MajdataPlay-Skins)）**
  - 通过 `skins.txt` 索引拉取皮肤列表，默认 **腾讯 CNB 镜像优先（失败自动回退 GitHub）**，可手动切换首选源。
  - 安装至 `Documents/MajdataPlay/Skins/<皮肤名>/`，显示未安装 / 已安装 / 可更新 / 当前使用状态，支持删除与一键设为当前皮肤（更新 `settings.json` 中的 `Display.Skin`）。
- **MajdataPlay 配置文件编辑器**
  - **联网与镜像快捷设置**：支持 `Network.Online.Enable`、官方站与大陆镜像站预设、账号密码、自动登录与代理配置（兼容新版 `system-settings.json` 与旧版单文件 `settings.json`）。
  - **完整 JSON 配置编辑**：解析 `settings.json` 与 `system-settings.json`，对常见 `Display` / `Game` / `Judge` / `Volume` / `Touch` / `Common` / `Rendering` / `Audio` / `Network` 项提供中文说明、枚举下拉与 `Skins/` 动态列表，同时完整保留并支持编辑全部未知/未来字段，支持实时搜索。
  - 保存前自动生成 `.bak` 备份并通过 `.tmp` 原子替换。

## 使用提示

1. 首次使用前请先启动一次 MajdataPlay APK 版以生成数据目录。
2. Android 11+ 请在横幅提示中授予「所有文件访问权限」，以便直接读写 `/storage/emulated/0/Documents/MajdataPlay/`。
3. 修改 `settings.json` / `system-settings.json` 或切换当前皮肤前，请先**关闭 MajdataPlay 后台**，以免游戏退出时覆盖配置。
4. 导入新谱面后，重启 MajdataPlay 或在选曲界面长按 1P 三角键约 3 秒刷新曲库。

## 本地构建

环境要求：JDK 17+（推荐 JDK 21）、Android SDK 36、Gradle 8.14+。

```powershell
# 1. 在项目根目录配置 local.properties（指向你的 Android SDK）
#    sdk.dir=C:\\path\\to\\Android\\Sdk

# 2. 运行单元测试与 Debug 构建
gradle :app:testDebugUnitTest :app:assembleDebug

# 3. 如需 Release 正式签名，请参考 keystore.properties.example 创建 keystore.properties
gradle :app:assembleRelease
```

## License

[MIT](LICENSE)
