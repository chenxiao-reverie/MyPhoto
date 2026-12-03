<div align="center">

# 📸 MyPhoto

**一款为「重度摄影用户」打造的本地相册管理工具**

大文件筛选 · 元数据净化 · 统计分析 · 自建回收站 —— 全程本地处理，零联网、零上传

[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=android&logoColor=white)](https://developer.android.com/compose)
[![Min SDK](https://img.shields.io/badge/minSdk-33%20(Android%2013)-34A853)](https://developer.android.com/about/versions/13)
[![Target SDK](https://img.shields.io/badge/targetSdk-35%20(Android%2015)-EA4335)](https://developer.android.com/about/versions/15)
[![Release](https://img.shields.io/badge/release-0.7.0--M7-F9AB00)](../../releases)
[![Tests](https://img.shields.io/badge/unit%20tests-209%20passing-00B200)]()

</div>

---

## 💡 为什么有这个项目

现有相册 App 解决不了摄影爱好者的高频痛点：

- 🗜️ **网盘超限**：一刻相册免费空间告急，需要快速找出 **照片 ≥ 35 MB / 视频 ≥ 100 MB** 的大文件批量处理
- 🕵️ **隐私残留**：照片的 **EXIF / XMP / GPS / 设备信息** 随手转发就泄露了拍摄位置与器材指纹
- 🗑️ **误删焦虑**：想删但怕手滑，需要一个不依赖厂商相册的、**卸载 App 也不丢文件** 的回收站
- 📊 **数据盲区**：拍了几万张照片，却不知道焦段分布、机身占比、空间都花在哪

MyPhoto 用一套**自建文件索引**（非 MediaStore）+ 纯本地管线解决这些问题。

## ✨ 核心特性

### 🧹 元数据净化（本项目最有特色的能力）

**字节级零重编码**移除照片敏感元数据，画质像素逐字节不变：

| 能力 | 说明 |
|---|---|
| JPEG 段级裁剪 | APP1 三分支处理：Exif 白名单重建（仅保留 21 个基础拍摄字段）/ GCamera live 标记保留 / 其余整体 DROP |
| GPS 与缩略图 | 恒去除（含 IFD1 内嵌缩略图，防小图泄露原图） |
| MakerNotes 恒去 | 厂商私有机身信息（对焦箱序列等）不可恢复 |
| ICC 色彩配置 | JPEG APP2 / PNG iCCP / WebP ICCP **同口径保留**，色彩不失真 |
| live 图兼容 | 小米 MotionPhoto：头部 live 标记与 EOI 后 MP4 视频尾部**原样保留**，净化后仍是 live |
| PNG / WebP | chunk 白名单裁剪（WebP 为自研 RIFF 扫描） |
| 验证闭环 | metadata-extractor 目录级检测 + 字节级 marker 兜底 + AndroidX 字段比对 + **像素逐字节断言**，验证失败保原文件不落盘 |
| 批量队列 | WorkManager 前台串行队列，失败续传，输出方式可选 覆盖（原图进回收站）/ 另存 |

### 🎯 大小模板筛选

- 内置「一刻相册超限」模板（照片 ≥ 35 MB / 视频 ≥ 100 MB）
- 模板完整 CRUD、置顶、长按拖拽排序，内置模板可编辑可恢复默认
- 支持「介于 + 类别 + 大小上下限」任意组合下钻

### 📈 统计中心

- **空间占用** + **拍摄分析**双维度：焦段分布柱状图（6 档 + 未知）、机型环形图（Top 5 + 其他）
- 图表 Canvas 自绘、点击下钻到对应筛选结果

### 📷 摄影级支持

- **RAW 预览**：Sony ARW（A7C 等一代机型）嵌入预览解析，自写 TIFF 头解析零依赖
- **EXIF 查看**：androidx.exifinterface 官方支持（含 ARW / DNG），详情页全量字段 + GPS 折叠展示
- **live 图**：小米 MotionPhoto 四级识别（GCamera Container / MicroVideoOffset / SEF / ftail），详情页直接播放视频段

### 🗑️ 自建回收站

- 删除文件迁入 `/storage/emulated/0/MyPhoto/.trash`（含 `.nomedia`，卸载 App 不丢文件）
- 30 天保留策略 + 恢复 + 后缀防覆盖（同名加时间戳，绝不覆盖既有文件）

## 📱 机型适配范围

> 唯一深度实测机型：**小米 15 Ultra（澎湃 OS 4）**。以下范围基于架构与权限模型推导。

| 维度 | 适配范围 | 说明 |
|---|---|---|
| **最低系统** | Android 13.0（API 33） | `minSdk 33` |
| **系统上限** | 向上兼容无硬限制 | 实测 Android 17（澎湃 OS 4，API 37）全功能正常 |
| **CPU 架构** | arm64-v8a / armeabi-v7a / x86_64 全通用 | 纯 Kotlin/JVM 实现，**无任何 native 库**，universal APK |
| **设备形态** | 手机 / 平板 | Jetpack Compose 自适应，已按 targetSdk 35 处理 edge-to-edge |
| **小米机型** | ✅ 全功能 | 含 live 图识别、软删除文件过滤、专有段净化 |
| **其他品牌**（三星 / OPPO / vivo / 荣耀 / Pixel 等，Android 13+） | ⚠️ 理论可用，核心功能无差别 | ① 大文件筛选 / 统计 / EXIF / 元数据净化 / 回收站均为通用能力，全功能可用；② live 图仅识别上述四种格式，其他格式自动降级为静态图（无崩溃）；③ 小米相册软删除过滤规则在其他机型不触发、无副作用 |
| **Sony 相机素材** | ✅ 与手机品牌无关 | ARW 预览 / EXIF 解析走 androidx.exifinterface，任何机型一致 |
| **HarmonyOS NEXT** | ❌ 不支持 | 华为新系统不再兼容 Android APK |

**权限要求**：需授予「**所有文件访问权限**」（MANAGE_EXTERNAL_STORAGE）——本地全库扫描的基础，各品牌授予入口见系统设置 → 应用 → MyPhoto → 权限。

## 🏗️ 技术栈

<details>
<summary>展开查看完整技术选型</summary>

| 层 | 选型 |
|---|---|
| 语言 / UI | Kotlin 2.0.21 + Jetpack Compose（BOM 2024.12）+ Material 3 |
| 架构 | 单 Activity + Navigation Compose，MVVM + Repository，Hilt 2.53.1 依赖注入 |
| 数据 | Room 2.6.1（自建索引，含 schema 版本迁移）+ Paging 3 |
| 异步 | Coroutines + WorkManager 2.9.1（前台 dataSync 扫描 / 净化串行队列） |
| 媒体 | Coil 3.0.4（含 GIF / 视频帧）+ Media3 ExoPlayer 1.5.1（视频播放） |
| 元数据 | androidx.exifinterface 1.3.7 + metadata-extractor 2.21.0 + 自研 JPEG/PNG/WebP 字节级重写器 |
| 测试 | JUnit4 + Robolectric 4.14.1，209 个单元测试 |

</details>

<details>
<summary>架构亮点（踩坑实录）</summary>

- **自建索引而非 MediaStore**：文件系统直接扫描（`Files.walkFileTree`），增量比对 `dateModified + sizeBytes`，规避 MediaStore 对 sideload 目录的覆盖盲区
- **小米相册软删除 = 原地改名 `.IMG_xxx` 隐藏文件**，扫描器专门过滤，避免索引出幽灵文件
- **targetSdk 35 坑**：WorkManager `SystemForegroundService` 必须显式声明 `foregroundServiceType="dataSync"`，否则启动即闪退
- **RawQuery 动态 SQL**：「子句与参数成对收集」防悬空绑定参数越界
- **live 图双路径**：头部含 GCamera 标记的混合 APP1 保留（即使载荷以 Adobe XMP 前缀开头）、EOI 后 MP4 尾部原样保留，断言口径为「长度 + 尾距 + format」三一致
- **净化管线**：内存净化 → 双重重读验证 → 三态落盘，任何验证失败保原文件，绝不产生半净化的坏文件

</details>

## 🚀 下载安装

前往 [**Releases**](../../releases) 下载最新 `MyPhoto-x.x.x-release.apk`：

1. 允许安装未知来源应用
2. 安装后启动，按引导授予「所有文件访问权限」与「通知权限」
3. 首次启动自动后台扫描全库（前台通知可见进度）

> ⚠️ 本项目为个人自用工具（sideload 安装，未上架任何商店），按你的需要自行评估使用。

## 🔨 从源码构建

```bash
# 环境要求：JDK 17 + Android SDK（compileSdk 35）
git clone https://github.com/chenxiao-reverie/MyPhoto.git
cd MyPhoto
./gradlew assembleRelease

# 产物：app/build/outputs/apk/release/app-release.apk
# Release 签名读取根目录 keystore.properties（不入库，见 .gitignore）；
# 该文件不存在时产出 unsigned APK，可用 Android Studio 直接以 debug 跑。
```

## 📚 项目文档

| 文档 | 内容 |
|---|---|
| [MyPhoto-需求确凿书与技术方案.md](MyPhoto-需求确凿书与技术方案.md) | 需求唯一依据：决策日志、live/净化技术方案（§16） |
| [MyPhoto-UI设计规格.md](MyPhoto-UI设计规格.md) | 页面规格 P1–P9、设计令牌、组件清单 |
| [MyPhoto-UI设计稿.html](MyPhoto-UI设计稿.html) | 视觉参照稿（浏览器打开） |
| [MyPhoto-AI开发任务书.md](MyPhoto-AI开发任务书.md) | 开发总入口：里程碑任务卡 M1–M7、进度台账、依赖白名单 |
| `MyPhoto-M*测试清单.md` | 各里程碑验收清单与真机走查记录 |

## 🗺️ 路线图

- [x] **M1** 项目骨架 / 扫描器 / 自建索引
- [x] **M2** 筛选引擎 + 大小模板 CRUD
- [x] **M3** 格式分类 + EXIF 全量查看
- [x] **M4** 自建回收站
- [x] **M5** 统计中心（焦段 / 机型图表）
- [x] **M6** 输出方式策略 + 任务队列
- [x] **M7** 元数据净化（JPEG / PNG / WebP / live + 批量队列）
- [ ] **M8** 打磨验收（性能调优 / 恢复路径 sizeBytes 同步 / AC 终验）
- [ ] **二期** 图片编辑 + LUT + LibRaw RAW 显影 + libexiv2 全量读写

## 📄 许可

个人项目，源码开放仅供学习交流；未授予任何商用授权。

---

<div align="center">

**Kotlin · Jetpack Compose · Room · Hilt · WorkManager · 纯本地隐私优先**

</div>
