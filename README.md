# JM 下载独立版 · JM Downloader for Android

<p align="center">
  <img src="res/mipmap-xxxhdpi/ic_launcher.png" width="96" height="96" alt="JM Downloader Icon" />
</p>

一款 **100% 纯原生 Android SDK（Java / API 24–34）** 打造的轻量级暗黑系漫画搜索与多线程下载器。**零 AndroidX、零 Gradle、零第三方依赖库**，整个 APK 仅约 230 KB，支持完全独立运行、自定义保存目录、图片/PDF/ZIP 自由组合导出，以及媲美原生的三态标签搜索工作台。

---

## 核心特性

### 1. 原生级沉浸搜索工作台（V2.5）
- **搜索范围与直达**　可按 `综合 / 作品 / 作者 / 标签 / 角色` 查找，标题和作者中的匹配文字会高亮。未选标签时，输入纯数字、`JM 42`、`ＪＭ：４２` 或单条作品链接可直接读取作品资料。点开详情会复用已取得的资料。
- **三态标签筛选工作台（必含 + 禁用）**：
  - 自动拉取官方 `/categories` 4 大分组标签库（`主題A漫`、`角色 / 扮演`、`特殊PLAY`、`其他`，30 分钟缓存 + 离线 47 标签兜底），支持自定义标签输入（`-` 前缀自动识别为禁用）。
  - 标签胶囊三态点选循环：**未选 → `+必含`（暖琥珀高亮）→ `−禁用`（绯红警戒 + 删除线）→ 取消**，顶部同步显示活跃筛选条，支持一键 `×` 移除并自动重搜。
- **筛选与刷新**　可切换 `最新 / 最多观看 / 最多图片 / 最多喜欢` 和 `全部 / 今天 / 本周 / 本月`，也可以留空浏览。连续切换筛选时，停止操作 220 毫秒后才提交。当前搜索窗口在内存中保留最多 6 组非空首页结果，90 秒内切回可复用。手动点「搜索」可刷新。
- **结果与多选**　原生 ListView 复用卡片，按需加载封面。分页按实际返回条数计算，自动去重，点「回顶部」可快速修改筛选。点封面可查看详情，也可单本下载或跨页多选后「解析预览」「立即下载」。
- **最近搜索**　输入时只在本机最近 16 条记录中查找建议。点选记录可恢复关键词、范围、标签、排序和时间。旧版历史默认使用「最新」和「全部」。

### 2. Obsidian Studio 暗黑原生体验
- 深墨黑曜石 × 暖琥珀配色，100% 淘汰系统 `AlertDialog` 与 `PopupMenu`，统一采用自研双向动画暗黑底抽屉（`UiKit.AnimatedBottomSheet`）。
- 1–12 并发下载线程刻度尺（惯性回弹 + 触觉反馈）、呼吸脉冲任务控制台、真高度缓动展开终端日志底舱。
- 支持批量 ID/链接解析画廊（自动去重合并同系列作品）、原图自动反混淆还原。

### 3. 灵活输出与独立存储
- **多格式组合导出**：`图片` / `PDF` / `ZIP` 可任意多选组合。
- **自由保存位置**：默认统一保存至公共下载目录 `Download/JM 下载`（PDF / ZIP 自动归类至 `JM PDF`、`JM ZIP` 子目录）；支持系统文件夹选择器（SAF）、快捷预设与手动输入内部存储路径，不依赖任何第三方阅读器。

---

## 环境与离线构建

本工程无需 Gradle 或网络连接第三方 Maven 仓库，仅依赖标准 Android SDK 命令行工具与 JDK 17：

- JDK 17（`javac -source 11 -target 11`）
- Android SDK `android.jar`（API 34+，最低兼容 `minSdk 24`）
- `aapt2`、`d8`、`zipalign`、`apksigner`、`python3`

### 构建正式/本地测试 APK

```bash
SDK=/path/to/android-sdk AAPT2=/path/to/aapt2 sh build.sh
```

输出产物：`build/JM下载独立版.apk`。

- 未配置环境变量时，`build.sh` 会自动生成本地测试签名 `build/local-test.p12`（已在 `.gitignore` 中排除）。
- 使用自有发布签名时，请通过环境变量传入（切勿提交私钥至代码仓库）：

```bash
JM_KEYSTORE=/path/to/release.p12 \
JM_KEY_ALIAS=your-alias \
JM_KS_PASS=env:MY_KS_PASS \
sh build.sh
```

### 运行搜索逻辑测试

只需 JDK，在仓库根目录运行以下命令即可检查输入识别、标签、缓存键和分页。

```bash
src=src/com/dsh/jmdown/standalone
javac -encoding UTF-8 --release 11 -d build/search-tests \
    "$src/JmSearchSpec.java" "$src/SearchPaging.java" tests/SearchSpecTest.java
java -cp build/search-tests com.dsh.jmdown.standalone.SearchSpecTest
```

### 运行离线组件冒烟测试

```bash
sh test-ui/build.sh
adb install -t build/test-ui.apk
adb shell 'am instrument -w com.dsh.jmdown.standalone.components/com.dsh.jmdown.standalone.ComponentSmoke & sleep 1; am start -n com.dsh.jmdown.standalone.components/com.dsh.jmdown.standalone.MainActivity; wait'
adb uninstall com.dsh.jmdown.standalone.components
```

---

## 目录结构

```text
├── AndroidManifest.xml
├── build.sh                                  # 离线命令行构建脚本 (aapt2 -> javac -> d8 -> zipalign -> apksigner)
├── res/                                      # 矢量图标、多密度应用图标与基础资源
├── src/com/dsh/jmdown/standalone/
│   ├── MainActivity.java                     # 主工作台、画廊预览、任务控制台与底抽屉编排
│   ├── SearchDialog.java                     # V2.5 原生级沉浸搜索工作台（三态标签/历史/封面/批量下载）
│   ├── JmSearchSpec.java                     # 搜索范围、排序、时间、三态查询拼装与官方 4 组兜底标签库
│   ├── SearchHistoryStore.java               # 本地搜索历史 JSON 持久化（上限 16 条）
│   ├── SearchPaging.java                     # 分页进度、累计条数与重复页判断
│   ├── JmClient.java                         # 节点发现、签名加解密、分页搜索、标签拉取与封面解码
│   ├── UiKit.java                            # 暗黑主题 Token、纯 Canvas 矢量图标、动效与自定义基础组件
│   ├── AlbumDetails.java                     # 作品详情底抽屉与全屏双指缩放查看器
│   ├── BatchCoverList.java                   # 批量解析封面画廊
│   ├── DownloadService.java / DownloadEngine.java / ImageDecoder.java
│   ├── DownloadPaths.java / OutputFormats.java / ComicPdf.java / ComicZip.java
│   └── AlbumBatchPreview.java / AlbumInfo.java / MascotView.java
├── test-ui/build.sh                          # 离线组件测试 APK 构建脚本
├── tests/SearchSpecTest.java                 # 纯 JDK 搜索回归测试
└── tests/ComponentSmoke.java                 # 离线组件与生命周期回归测试
```

---

## 致谢与开源许可

- 本项目源码以 **[MIT License](LICENSE)** 开源。
- 界面微交互与动效原型部分借鉴并适配自 [Lucian UX/UI Prompt](https://lucianlabs.dev/uxui-prompt/)（MIT License, © 2026 Seokwoooo），详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 及对应源文件头部注释。

## 免责声明

本项目仅供学习纯原生 Android SDK 开发、网络协议封装与自定义 UI 动效研究使用，请遵守当地法律法规及目标站点服务条款，切勿用于任何商业或侵权用途。
