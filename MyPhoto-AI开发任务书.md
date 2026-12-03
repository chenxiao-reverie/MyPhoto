# MyPhoto · AI 开发任务书

> 版本：v1.1（2026-12-02）· 本文件是**面向 AI 编码代理的总入口文档**  
> v1.1 变更：方案书升 v1.3 新增「元数据净化」功能 → 排期插入 M7（T1 段级裁剪 / T2 APP1 白名单重建 / T3 净化管线与入口 / T4 批量队列与验证），原打磨验收顺延为 M8  
> 配套：《MyPhoto-需求确凿书与技术方案 v1.2》《MyPhoto-UI设计规格 v1.2》《MyPhoto-UI设计稿.html》  
> 使用前提：本项目已通过需求确凿化收敛（8/8），需求冻结，进入分期执行阶段。



---

## 0. 使用协议（AI 会话开始时必读，按序执行）

1. **会话开始**：读本文件 §1–§5 + §9 进度台账 → 定位第一个非 DONE 的任务卡 → 读该任务卡 + 方案书/UI 规格对应章节 → 开始编码。
2. **完成一张任务卡**：对照卡片 DoD 自检通过 → 更新 §9 台账（状态/日期/备注）→ git commit（格式见 §4）。
3. **会话结束**：确保台账反映最新进度；未完成的 DOING 卡写清「下一步从哪行代码继续」。
4. **文档冲突裁决**：需求与架构 → 以方案书为准；UI 细节 → 以 UI 规格为准；设计稿仅视觉参照。本任务书只管「顺序、验收、进度」，不定义需求。
5. **绝对禁止**：
   - 擅自修改需求、架构、决策记录（D1–D19）、依赖白名单；
   - 引入 §3 白名单之外的任何依赖（发现确有必要 → 在台账 §9.3 记「阻塞：依赖申请」，停下等用户裁决）；
   - 跳过 DoD 自检直接进入下一卡；跳过里程碑顺序；
   - 发现文档疑似错误时自行「顺手修复」——在台账记「文档问题」并继续做不依赖该点的任务，等用户裁决。
6. **上下文自足**：本文件 + 两份 spec 是全部上下文，无需任何历史对话；所有领域术语（category 枚举、焦段分档、live 四级识别、输出方式三态等）定义在方案书 §15/§16。

## 1. 项目速览（1 分钟读完）

| 项    | 值                                                                                                                                                           |
| ---- | ----------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 是什么  | 个人自用安卓相册管理 APP：全格式筛选查看（JPG/PNG/GIF/HEIC/ARW/DNG/live 图/视频）+ 模板化大小筛选 + ~~压缩引擎与发布模板~~（v1.5 整体移除）~~+~~ 统计中心 + EXIF 查看 + 元数据净化 + 自建回收站                                                    |
| 唯一用户 | 老板本人（小米 15 Ultra，澎湃 OS 4 / Android 15+，API 35+）；相机 Sony A7C 一代                                                                                              |
| 发布形态 | 个人 sideload APK，不上架；权限走 MANAGE_EXTERNAL_STORAGE 手动授权                                                                                                        |
| 技术栈  | Kotlin + Jetpack Compose（Material 3）+ Room + Media3（~~含 Transformer~~ v1.5 起仅 ExoPlayer——压缩功能整体移除，transformer 依赖出白名单）+ Coil 3 + Paging 3 + Hilt + WorkManager + androidx.exifinterface + sh.calvin.reorderable |
| 硬红线  | 一期无 NDK；图表 Canvas 自绘；不上架；不改需求（改需求先改方案书）                                                                                                                     |
| 规模目标 | 5 万文件库流畅；筛选响应 ≤5 秒                                                                                                                                          |
| 包名   | `com.chenxiao.myphoto`                                                                                                                                      |

## 2. 权威文档索引

| 文件                    | 版本   | 职责                                                        | 何时读            |
| --------------------- | ---- | --------------------------------------------------------- | -------------- |
| MyPhoto-AI开发任务书（本文件）  | v1.0 | 执行顺序 / 验收 / 进度台账                                          | **每次会话必读**     |
| MyPhoto-需求确凿书与技术方案.md | ~~v1.2~~ **v1.4** | 需求唯一依据 + 架构 + 数据模型 + 核心算法（§8 决策 D1–D19、§15 数据模型、§16 技术方案） | 每张任务卡开工前读对应章节  |
| MyPhoto-UI设计规格.md     | ~~v1.2~~ **v1.5** | P1–P9 页面规格 + 设计令牌 + 组件清单 + 手势表                            | 写 UI 代码前读对应页面节 |
| MyPhoto-UI设计稿.html    | —    | 8 屏视觉参照                                                   | 对 UI 布局有疑问时    |

## 3. 硬约束速查（违规 = 任务失败）

### 3.1 依赖白名单（新增任何依赖必须先走 §0.5 阻塞流程）

Compose BOM / Material 3 / Room / Hilt / Coil 3 / Paging 3 / Media3（~~ExoPlayer + Transformer~~ v1.5：仅 ExoPlayer——Transformer 随视频压缩功能整体移除出白名单）/ WorkManager / androidx.exifinterface / kotlinx-serialization（模板 rulesJson）/ sh.calvin.reorderable / metadata-extractor（RAW 预览兜底校验，可选）/ junit + Robolectric（测试）。

### 3.2 禁止事项

1. 一期禁用 NDK / 任何 C++ 库（LibRaw 属二期）。
2. 禁引第三方图表库（P6 图表 Canvas 自绘）。
3. ~~禁引 Luban 旧库（压缩算法自研移植，方案书 §16.8）~~（v1.5：压缩功能整体移除，该条随功能下线留档）。
4. ~~禁引 ffmpeg-kit（已退役）——视频转码只用 Media3 Transformer~~（v1.5：视频压缩整体移除，Transformer 出白名单，该条留档）。
5. ~~禁止 GIF 压缩~~（v1.5：压缩功能整体移除）、禁止平台直传发布、禁止相机导入模块。
6. 禁止使用 MediaStore 作为唯一数据源（自建 Room 索引为准，方案书 D6）。
7. 版本锁定：M1-T1 初始化后锁定的版本号写入台账，后续里程碑禁升级 major。
8. **（v1.5 新增）一期不做图片/视频压缩与 RAW 导出 JPG**（用户裁决 2026-12-02，方案书 v1.4 §4「不做」清单 #7）：相关代码/模板/路由/表已整体移除，共享输出设施改名净化专用（SanitizeOutputPolicy 等）。

## 4. 环境与工作流

- **环境**：Android Studio 最新稳定版；JDK 17+；`targetSdk = 35`；`minSdk = 33`（AI 代决：覆盖 granular media permission 世代，留一台备用机余量；无需更早兼容分支）。
- **构建**：`./gradlew assembleDebug`；**真机安装**：`adb install -r app/build/outputs/apk/debug/app-debug.apk`（小米 15 Ultra 已开 USB 调试）。
- **权限手动授权**（每次全新安装后）：设置 → 应用 → MyPhoto → 其他权限 → 「所有文件访问权」。代码中 PermissionGate 引导跳转 `Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`。
- **提交规范**：每张任务卡至少 1 个 commit：`M{n}-T{m}: {中文摘要}`；DOING 中可多次 commit。
- **测试基线**：核心算法单元测试必须写：TIFF 预览解析（§16.2）、live 四级识别（§16.3）、焦段分档（§16.7）、体积迭代管线（§16.8）——用 Robolectric/纯 JVM 测试。

## 5. 任务总览（状态：TODO / DOING / DONE / BLOCKED）

| 里程碑        | 任务卡                                                                                         | 状态      |
| ---------- | ------------------------------------------------------------------------------------------- | ------- |
| M1 骨架      | T1 工程初始化 · T2 数据模型 · T3 权限流 · T4 扫描器 · T5 主页网格 · T6 基础查看                                    | 全部 DONE（真机验收 2026-12-01） |
| M2 筛选+模板   | T1 筛选引擎 · T2 模板管理页 · T3 批量多选 · T4 主页胶囊                                                      | 全部 DONE（真机验收 2026-12-01；遗留 RawQuery 悬空参数补丁待合入，见 §9.3） |
| M3 格式+EXIF | T1 RAW 预览 spike · T2 live 识别 spike · T3 live 播放 · T4 视频 · T5 EXIF 面板                        | 全部 DONE（adb 真机冒烟 + 用户走查回归轮通过；手动走查余项见测试清单 v1.2） |
| M4 回收站     | T1 回收站核心 · T2 保留期 Worker                                                                    | 全部 DONE（adb 真机全链路通过，含保留期「改短可观察删除通知」DoD） |
| M5 统计中心    | T1 统计聚合 · T2 图表自绘 · T3 下钻与焦段筛选                                                              | 全部 DONE（单测 142/142 + adb 真机走查通过） |
| M6 压缩      | T0 Transformer spike（Gate） · T1 图片管线 · T2 输出方式 · T3 发布模板编辑器 · T4 视频队列 · T5 任务中心 · T6 RAW 导出 | ~~全部 DONE（AC11 真机通过；AC12 部分通过；单测 166/166）~~ **整体移除（用户裁决 2026-12-02，方案书 v1.4）**：功能/模板/RAW 导出随代码删除；共享设施（输出三态/串行队列/任务中心）改名净化专用保留；AC11/AC12 作废，有效 AC 11 条 |
| M7 元数据净化 | T1 段级裁剪器 · T2 APP1 白名单重建 · T3 净化管线与入口 · T4 批量队列与验证                                   | 全部 DONE（AC13 真机通过；单测 209/209；附带回收站目录迁移真机通过；UI 走查余项见 M7 测试清单 §10） |
| M8 打磨验收    | T1 性能调优 · T2 设置完整 · T3 AC 终验跑表                                                              | 全部 TODO |

## 6. 任务卡格式说明

每张卡包含：**目标**（一句话）/ **要点**（实现步骤提示，细节以方案书引用章节为准）/ **DoD**（可观测验收，逐条自检）/ **关联**（AC 编号 + 方案书章节 + UI 规格页面）。

## 7. 任务卡明细

### M1 骨架

- **M1-T1 工程初始化**
  - 目标：可运行空壳，三 Tab 底部导航 + MyPhotoTheme（UI 规格 §2 全部令牌，浅深两套）。
  - 要点：单 Activity + Navigation Compose；Hilt 接入；包名 `com.chenxiao.myphoto`；锁版本入台账。
  - DoD：APK 装上真机可打开，三 Tab 可切换，深浅色跟随系统切换令牌。
  - 关联：UI 规格 §2/§3.1；方案书 §13。
- **M1-T2 数据模型**
  - 目标：Room 全表一次建齐（media_items 全字段+8 索引 / size_templates+seed / ~~compress_templates+5 seed~~〔v1.5：表随压缩功能移除，migration 1→2 DROP；M1 建表时为 v1.0 口径留档〕 / DAO）。
  - DoD：单元测试插入/查询 seed 与字段往返正确；`rulesJson` 序列化往返正确。
  - 关联：方案书 §15（字段与索引逐项照抄，不增不减）。
- **M1-T3 权限流**
  - 目标：PermissionGate 全屏引导 + 授权自检 + 跳转系统页（UI 规格 P1 权限态）。
  - DoD：拒绝权限只见引导页；手动授权后回到 APP 自动进入扫描。
  - 关联：UI 规格 §5 PermissionGate；方案书 §16.1。
- **M1-T4 扫描器**
  - 目标：ScanWorker 后台 `Files.walkFileTree` 全库扫描 → 入库；live 检测（四级识别，方案书 §16.3）+ EXIF 统计字段快提（§16.7）；进度回调 + TaskProgressBar；增量刷新比对。
  - DoD：混合库（≥1 万文件）扫描计数与文件管理器一致（AC1 前半）；扫描期间 UI 可用；白名单外文件不入库。
  - 关联：方案书 §16.1/§16.3/§16.7；UI 规格 P1。
- **M1-T5 主页网格**
  - 目标：Paging 3 + LazyVerticalGrid 4 列，日期分组头，角标体系（LIVE/时长/RAW），下拉增量刷新，空态。
  - DoD：5 万行量级流畅滚动；角标与文件属性一致。
  - 关联：UI 规格 P1；方案书 §16.1。
- **M1-T6 基础查看**
  - 目标：详情页沉浸黑底 + 手势（双击 2x/双指/左右滑 Paging）+ JPEG/PNG/GIF 动图/WEBP/HEIC 正常显示。
  - DoD：GIF 动态播放；缩放手势超界回弹。
  - 关联：UI 规格 P5；方案书 §16.2/§16.6。

### M2 核心筛选 + 模板管理

- **M2-T1 筛选引擎**：模板 SQL + 自定义区间 + 格式/日期/焦段维度 + 结果页列表（超限 danger 加粗）/网格切换 + 排序菜单。DoD：AC2（≤2 击、万级 ≤5 秒）。关联：方案书 §16.4；UI 规格 P2/P3。  
  |  |  |  
  | --- | --- |
- **M2-T2 模板管理页**：~~双组 Tab（大小筛选|发布压缩）~~（v1.5：压缩组整体移除，模板页改单组——仅大小筛选；D18 同步改）；大小模板完整 CRUD（P4b 编辑器）+ 恢复默认 seed（确认弹窗，seed 落末位）；**拖拽排序（sh.calvin.reorderable，D19：顺序=拖拽结果，pinned 仅控制快捷显示）**。DoD：AC8。关联：方案书 §16.4；UI 规格 P4/P4b。
- **M2-T3 批量多选**：长按进入多选、BatchActionBar（移入回收站按钮，压缩按钮此里程碑占位禁用）。DoD：多选勾选状态与操作正确。关联：UI 规格 §5。
- **M2-T4 主页胶囊行**：pinned 模板 chips 按 sortIndex 横向滚动 +「管理模板」入口 + 一键应用。DoD：北极星 ≤2 击路径走通。关联：UI 规格 P1。

### M3 格式补全 + EXIF

- **M3-T1 RAW 预览 spike（首日做）**：自写 TIFF 解析提取 A7C ARW + 小米 DNG 内嵌最大预览；metadata-extractor 兜底。DoD：AC3（真机实拍文件验证）。关联：方案书 §16.2。
- **M3-T2 live 识别 spike（首日做）**：四级识别单元测试（XMP Container / MicroVideoOffset / SEF / ftail）+ 小米真机样本验证偏移。DoD：识别率抽检 100%。关联：方案书 §16.3（R1 触发点）。
- **M3-T3 live 播放**：偏移提取 MP4 → cache → ExoPlayer；详情页 LIVE 徽标 + 播放钮。DoD：AC4。
- **M3-T4 视频**：ExoPlayer 播放 + Retriever 缩略图/时长入索引 + 列表展示。DoD：AC6。
- **M3-T5 EXIF 面板**：全量读取 + 分组展示 + GPS 折叠（D12）+ 无 EXIF 降级 + 路径长按复制。DoD：AC10。

### M4 回收站

- **M4-T1 回收站核心**：trash 目录 + rename 移入/恢复（占位加 `(恢复)`）/彻底删除 + 二次确认 + 列表页。DoD：AC5 全链路无数据丢失。
- **M4-T2 保留期 Worker**：每日检查 + 到期前 3 天通知 + 设置保留期。DoD：改短保留期可观察到删除通知。关联：方案书 §16.5（R7 卷判断）。

### M5 统计中心

- **M5-T1 统计聚合**：空间占用（类别/文件夹 GROUP BY + 占比）+ 拍摄分析聚合（焦段/机型）。DoD：聚合结果与 SQL 手工核对一致；5 万级 ≤5 秒。
- **M5-T2 图表自绘**：焦段柱状图（7 组、未知斜纹、数量/空间双维度）+ 机型环形图（Top5+其他）+ 400ms 生长动画。DoD：AC9 图表部分。
- **M5-T3 下钻与焦段筛选**：柱/环段点击 → P3 预置筛选；筛选器焦段 chips。DoD：AC9 下钻部分。

### ~~M6 压缩与发布模板~~（v1.5：整体移除——用户裁决 2026-12-02「把压缩功能给去了。还有发布压缩的模板」，方案书 v1.4 同步；以下卡留档备查）

- **M6-T0 Transformer spike（Gate 卡）**：真机单文件转码验证（1080p→码率减半）。**DoD：成功→继续；失败→台账记 BLOCKED（附 Logcat），等用户裁决 D15 备选，禁止自行换库。**（历史：Gate 通过；v1.5 Transformer 出白名单）
- **M6-T1 图片管线 ImageCompressor**：inSampleSize→SCALE/CROP 缩放→质量迭代（targetSizeKb，q 下限 40，≤6 轮）+ EXIF 方向回写；单元测试覆盖迭代逻辑。DoD：AC11 压缩质量与体积部分。（v1.5：代码删除，QualityIterationsTest 同删）
- **M6-T2 输出方式三态**：~~CompressConfirmDialog（覆盖/另存 + 记住勾选 → DataStore）~~ + 设置页默认与另存目录；覆盖模式 = 原图进回收站可逆实现（方案书 §16.8）。DoD：AC11 输出方式部分。**2026-12-02 M7 走查裁决：「记住勾选」已按用户要求移除（D14 更新），输出方式每次弹窗现选；设置页默认策略保留。**（v1.5：三态策略改名 SanitizeOutputMode/SanitizeSaveLocation 保留服务净化——落盘语义覆盖=原图进回收站可逆/另存=`_sanitized` 后缀或 MyPhotoSanitized 统一目录；prefs key 沿用 compress_output_mode/compress_save_location 存量兼容；设置页「压缩」组改「净化」组）
- **M6-T3 发布模板编辑器 P4c**：压缩模板 CRUD + 校验 + 平台徽标。DoD：模板参数可存取并驱动压缩。（v1.5：P4c 编辑器/路由/compress_templates 表/5 个平台 seed 整体移除；Room migration 1→2 DROP TABLE compress_templates）
- **M6-T4 视频队列**：VideoTranscoder（Transformer 封装）+ CompressWorker 串行队列 + 前台通知 + 失败记录继续。DoD：AC12。（v1.5：压缩分支删除；CompressWorker→SanitizeWorker 仅保留 SANITIZE 分派，串行队列机制保留）
- **M6-T5 任务中心 P9**：进行中卡 + 结果列表（原大小→新大小→节省）+ 失败重试。DoD：与队列联动。（v1.5：P9 改名「处理任务」仅展示净化结果行；CompressTaskStore→SanitizeTaskStore，prefs 文件名 myphoto_compress_tasks 不变）
- **M6-T6 RAW 导出 JPG**：嵌入预览 → q90 输出 + 弹窗明示分辨率。DoD：A7C ARW 导出成功且为 ~1616×1080。（v1.5：ExportJpg 同批移除——用户裁决与压缩同去掉；RAW 项 more 菜单仅保留「元数据净化」禁用提示）

### M7 元数据净化（v1.3 新增，方案书 §16.9）

- **M7-T1 JpegSegmentRewriter 段级裁剪器**：marker 流扫描（复用 M3 JPEG 结构扫描经验）→ 按保留清单重组字节（保留 SOI/APP0/APP2 ICC/DQT/SOF/DHT/SOS+像素/EOI，去除其余 APP 段与 COM）；PNG chunk 与 WebP RIFF 裁剪同步实现。
  - DoD：合成污染样本（APP1 XMP/APP11 JUMBF/APP13 IPTC/COM/缩略图）净化后，metadata-extractor 重读断言非白名单目录全部消失、像素段与原文件逐字节一致；畸形段（假 EOI、非法长度）不崩溃不产坏文件。
- **M7-T2 ExifRebuilder APP1 白名单重建**：读白名单字段（Make/Model/Lens/时间/曝光/ISO/焦距/白平衡/闪光/EV/Orientation/分辨率/ColorSpace）→ 按规范重建 TIFF APP1（小端、IFD0→ExifIFD 链，GPS/IFD1 按开关，恒去 MakerNotes/Software 等）→ 回写重算长度。
  - DoD：重建产物 AndroidX + metadata-extractor 双读字段一致；Orientation 保留（横图不横置）；无 GPS/缩略图残留；单测覆盖字段往返。
- **M7-T3 SanitizePipeline 净化管线与入口**：格式分派（JPEG/PNG/WebP；RAW/HEIC 明示「暂不支持」）→ live 分支（保留 GCamera XMP APP1 与尾部 MP4）→ SanitizeVerifier 双重重读验证（失败保原文件）→ MetadataSanitizeDialog（检测摘要卡 + GPS/缩略图开关 + 输出二态每次现选，复用 §16.8 落盘语义；「记住此方式」选框已按 2026-12-02 真机走查裁决移除）→ 详情页 more + 批量栏溢出入口。
  - DoD：AC13 全链路（污染样本净化断言 + live 样本净化后仍可播 + 三态行为同 AC11 + 像素零改动）。（v1.5 注：引用的 §16.8 落盘语义已由方案书 v1.4 重定义为净化输出策略 SanitizeOutputPolicy，行为口径不变）
- **M7-T4 批量队列与任务中心**：~~CompressWorker~~ **SanitizeWorker**（v1.5 改名）增 SANITIZE 任务类型（串行队列 + 通知）；任务中心结果行「已移除 XMP/IPTC/MakerNotes/…（−38KB）」。
  - DoD：批量净化 20+ 文件后台完成、UI 不阻塞、失败行可重试。（v1.5：压缩任务类型随功能移除，队列 JSON 残留 COMPRESS 任务读取时过滤丢弃；渠道 id "compress" 沿用）

- **M7 附带：回收站目录迁移（用户裁决 2026-12-02，随 M7 一起做）**：现路径 `Android/media/<包名>/trash/` 为应用专属外部目录，**卸载即连带删除**（M2 时期 3 张截图已因此丢失）。迁到非应用专属路径（候选 `/storage/emulated/0/MyPhoto/.trash/`，含 `.nomedia`，系统相册不可见）。实施顺序：先改方案书 §16.5 路径口径 → `TrashRepository.trashDir()` 改路径 + 首次启动把旧目录文件 rename 到新目录并更新行 path/parentDir → 真机验证「卸载重装后回收站文件仍在」。详见 §9.3。

### M8 打磨验收（原 M7 顺延）

- **M8-T1 性能调优**：网格滚动帧率、筛选耗时、聚合耗时、~~压缩/~~净化队列并发=1 落实。
- **M8-T2 设置页完整**：扫描目录/白名单/重扫、~~压缩组~~净化组（输出方式默认 + 另存位置，v1.5 语义改服务净化）、净化开关默认值、保留期、恢复默认、关于。
- **M8-T3 AC 终验跑表**：逐条执行 §6 AC1–AC13（~~AC11/AC12 已作废~~ v1.5：有效 AC 11 条），结果写入台账（§9.4），全过 = 一期验收完成。

> **v1.1 排期变更记录**（2026-12-02）：方案书升 v1.3 新增「元数据净化」→ 原 M7 打磨验收顺延为 M8；§6 验收标准扩至 AC13（方案书为准）。
> **v1.5 变更记录**（2026-12-02，用户裁决）：压缩功能整体移除（方案书 v1.4 / UI 规格 v1.5 / 本任务书同步）——M6 卡留档；共享设施改名净化专用（SanitizeOutputPolicy/SanitizeOutputMode/SanitizeSaveLocation/SanitizeTask/SanitizeTaskStore/SanitizeWorker，prefs key 与通知渠道 id 沿用存量值）；RAW 导出 JPG 同批移除；AC11/AC12 作废；media3-transformer 出白名单；Room version 1→2 migration DROP compress_templates。M8 范围相应收窄（旋转视频分辨率归一化调优随 AC12 关闭）。

## 8. Spike 与风险触发点（提前做，别等到集成期）

| 触发点           | 时机                  | 验证内容                    | 失败动作                 |
| ------------- | ------------------- | ----------------------- | -------------------- |
| RAW 预览        | M3 首日               | A7C ARW / 小米 DNG 嵌入预览提取 | 台账记 BLOCKED + 失败样本保留 |
| live 四级识别     | M3 首日               | 小米真机 Motion Photo 偏移    | 降级 ftail 兜底路径验证      |
| Transformer   | ~~M6 首日（Gate 卡 M6-T0）~~（v1.5：压缩移除，该 spike 随功能下线留档） | 硬件转码可用性                 | 台账记 BLOCKED，等用户裁决    |
| EXIF 35mm 覆盖率 | M3 完成后              | 真实库未知组占比（仅观察，无阈值）       | 结果记台账，供二期决策          |

## 9. 进度台账（AI 维护，每卡必更新）

### 9.1 任务状态表

| 任务卡                | 状态    | 完成日期       | Commit | 备注                                                                                                                                                                                                                                             |
| ------------------ | ----- | ---------- | ------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| M1-T1              | DONE  | 2026-12-01 | M1-T1  | 三 Tab + MyPhotoTheme 全令牌（浅深两套）；真机装机验证通过                                                                                                                                                                                                        |
| M1-T2              | DONE  | 2026-12-01 | M1-T2  | Room 全表+8 索引+6 seed 建齐；单测（seed 往返/rulesJson 序列化/字段往返/path 唯一约束）通过                                                                                                                                                                              |
| M1-T3              | DONE  | 2026-12-01 | M1-T3  | PermissionGate + ON_RESUME 自检；真机 授权/拒绝/重扫 链路通过（含 WorkManager 按需初始化修复，见 §9.3）                                                                                                                                                                   |
| M1-T4              | DONE  | 2026-12-01 | M1-T4  | 扫描器/四级识别/EXIF 快提/前台通知；真机 T-07 计数核对（替代法）与增量增删通过；小米软删除隐藏文件过滤修复 + 进度「x / y」（见 §9.3）                                                                                                                                                               |
| M1-T5              | DONE  | 2026-12-01 | M1-T5  | Paging 网格+日期分组+角标+下拉刷新+空态；真机流畅度/角标一致性通过                                                                                                                                                                                                        |
| M1-T6              | DONE  | 2026-12-01 | M1-T6  | 沉浸查看+全套手势+GIF/视频帧显示；真机通过（详情 Long 路由与相邻取项修复，见 §9.3）                                                                                                                                                                                             |
| M2-T1              | DONE  | 2026-12-01 | M2-T1  | 筛选引擎：FilterSpec+SQL构建器（RawQuery）/P2 FilterSheet/P3 结果页（列表网格切换+排序+超限danger+摘要行）/导航/tune激活点；单测 10 项全过。**真机 AC2（≤2击路径、万级≤5秒）由用户自行验收，待反馈**                                                                                                                                                                   |
| M2-T2              | DONE  | 2026-12-01 | M2-T2  | P4 模板管理：双组 Tab（记住停留组）/大小模板完整 CRUD（编辑/复制/重命名/置顶/删除二次确认）/P4b 规则编辑器（类别多选→按类别展开、行内校验、内置信息条）/两组长按拖拽排序回写 sortIndex（D19）/恢复默认 seed 落末位（确认弹窗）；单测 15 项全过。**压缩组 CRUD 编辑器（P4c）按任务书归 M6-T3，本期压缩组仅列表/置顶/排序/恢复默认；真机 AC8 由用户自行验收** |
| M2-T3              | DONE  | 2026-12-01 | M2-T3  | 批量多选：P1/P3 长按进多选（默认勾选）、点击切换、全选（当前已加载项）、勾选圈（右上/行尾）、未选压暗；BatchActionBar（#26251F 圆角16 悬浮）= 压缩占位禁用 + 移入回收站 + 取消；移入回收站最小链路 `TrashRepository.moveToTrash`（同卷 rename 进 Android/media/<pkg>/trash + DB trashed/originalPath，失败不中断 Snackbar danger）；单测 4 项全过。**真机由用户自行验收** |
| M2-T4              | DONE  | 2026-12-01 | M2-T4  | 主页胶囊行：pinned 大小模板按 sortIndex 横向滚动（选中态 accentWeak/accent）+ 末尾「管理模板」入口（→P4）；点胶囊 = 以模板为唯一条件一键直达 P3（北极星 ≤2 击）。~~压缩组 pinned 胶囊待 M6 有压缩动作后再接入（方案书 §16.4 两组前缀图标）~~ **v1.5：压缩功能整体移除，压缩组胶囊永不接入（口径关闭）；真机由用户自行验收** |
| M3-T1              | DONE  | 2026-12-02 | M3-T1  | RAW 内嵌预览：`RawPreviewExtractor`（TIFF IFD0/SubIFD/嵌套 IFD 扫描取最大 JPEG，JPEG 结构扫描兜底）+ `RawPreviewCache`（cache/raw_preview/<sha1>.jpg，键含 dateModified/size）+ Coil `RawPreviewFetcher` 接入缩略图/列表/详情。**真机 spike 2/2 ARW**（1616×1080、offset 135330、TIFF 路径命中 viaFallback=false）；A7C 预览 JPEG 无 EXIF、IFD0 Orientation=8 → 注入最小 Exif APP1 让 Coil 按竖向显示。**小米 DNG 2/2 补验（2026-12-02 用户补拍专业模式样本）**：4096×3072 内嵌预览、TIFF 路径、Orientation=6 注入，网格/详情竖向正确 |
| M3-T2              | DONE  | 2026-12-02 | M3-T2  | live 四级识别：XMP Container（级 1）/ MicroVideoOffset（级 2）/ SEF（级 3）/ 尾段 ftyp 扫描（级 4，尾向分窗）+ `MotionPhotoValidator` box 链校验。**真机 spike 7/7 动态样本识别**（6 小米 GCAMERA_CONTAINER + 1 微信 MICROVIDEO），offset 与暴力扫描 ftyp 真值逐一相等，5/5 普通 JPG 零误判。基于小米 15 Ultra 实测修正：级 1 按 Mime 选视频项（GainMap 项也带 Length）、扣除 `Item:Padding`；级 4 由「只看最后 1MB」改尾向分窗（小米 MP4 2.4MB）。详见 §9.3 |
| M3-T3              | DONE  | 2026-12-02 | M3-T3  | live 播放：`LiveVideoExtractor`（按 offset 切 MP4，级 4 结果按 `Mp4Boxes` 裁尾）→ cache/live_video/<sha1>.mp4 → ExoPlayer；详情页 LIVE 徽标 + 播放钮（播放中变 ✕，播完回静帧）。**真机通过**：MVIMG_20261005_154116 播放/回静帧正常，缓存 2506924 字节 = Item:Length |
| M3-T4              | DONE  | 2026-12-02 | M3-T4  | 视频：ExoPlayer + `PagerFriendlyPlayerView`（横向拖动交给 Pager）+ 控制器；扫描器把 `METADATA_KEY_VIDEO_ROTATION` 90/270 的宽高对调入索引；P3 行显示「MP4 · 时长 · 分辨率」。**真机通过**（手机无在库视频，临时推入动态照片 MP4 验证后已删除）：自动播放、翻页、竖屏 1008×1344 正确 |
| M3-T5              | DONE  | 2026-12-02 | M3-T5  | EXIF 面板：`ExifReader` 全量读取（ExifInterface，支持 JPEG/RAW）+ `ExifSheet` 分组展示（机型/镜头/焦距(等效)/光圈/快门/ISO/EV/白平衡/闪光灯/时间 + 文件信息 + 位置默认折叠 D12 + 无 EXIF 降级 + 路径长按复制）。**真机通过**：小米 JPG 与 A7C ARW 参数均正确显示 |
| M4-T1              | DONE  | 2026-12-02 | M4-T1  | 回收站核心：`TrashRepository` 补 restore（rename 回原路径，占用加「(恢复)」）/ deleteForever（File.delete + 删行）/ emptyTrash，移入时建 `.nomedia`（系统媒体库不索引，R4），移入/恢复后 `MediaScannerConnection.scanFile` 同步系统媒体库；P7 `TrashScreen` + `TrashViewModel`：顶栏溢出「彻底清空」（二次确认）、列表行（56dp 缩略图 + 原文件名 + 「原目录末段 · 删除日期」+ 行尾 恢复/彻底删除 图标钮，彻底删除二次确认）、长按多选 → BatchActionBar「恢复」「彻底删除」、空态。单测 +8（恢复/冲突(恢复)后缀不覆盖/失败不中断/彻底删除不碰活跃行/清空）=121/121。**真机（自制样本 Pictures/MyPhotoM4 4 张，未动任何既有照片）**：单项移入→P7 行→恢复回原位（mtime 保留）✓；3 项移入→长按全选→批量恢复 ✓；单项彻底删除弹窗→删除 ✓；溢出「彻底清空」弹窗→清空 ✓；DCIM/Pictures 文件数 4165→4163 仅少 2 个自制样本 |
| M4-T2              | DONE  | 2026-12-02 | M4-T2  | 保留期：`AppSettings`（SharedPreferences，7/30/90/永久，默认 30；DataStore 不在白名单，见 §9.3）+ `TrashRetention.runOnce`（到期 `deleteForever` + 「已彻底删除」通知；剩余 1..3 天 → 「即将删除」通知）+ `TrashRetentionWorker`（`TrashScheduler`：unique periodic 24h KEEP + 启动/改保留期后 unique one-time 即时检查；JobScheduler 实测下次 +23h57m）+ `SystemTrashNotifier`（channel "trash"，临期提醒 20h 去重，无权限静默跳过）。P7 补保留期横幅（surface 卡 / 临期 dangerWeak 前置「N 个文件即将删除」+「修改」→ 7/30/90/永久 单选对话框）、行 2 追加「剩余 N 天」（≤3 天 danger 加粗，行 2 允许折两行）、空态文案随保留期、首次有文件时请求 POST_NOTIFICATIONS。单测 +6（永久不处理 / 30 天临期+到期 / 改 7 天 DoD 场景 / 剩 4 天不提醒 / remainingDays 边界 / 设置读写持久）=127/127。**真机**：保留期改 7 天 → 横幅与行即时更新；调试回拨 5 天 → 横幅 dangerWeak「1 个文件即将删除」+ 行「剩余 2 天」红字 + 通知「1 个文件即将从回收站删除」；再回拨 9 天 → 文件与行删除、空态、通知「回收站到期清理：1 个文件已超过回收站保留期，已彻底删除」（DoD ✓）。验证后保留期已复位 30 天、样本与通知清理 |
| M5-T1              | DONE  | 2026-12-02 | M5-T1  | 统计聚合：`StatsDao` 5 条 GROUP BY（总览/类别/文件夹 Top10/焦段 7 组/机型 make+model 联合分组，全部 `trashed=0`，焦段 NULL/空串/脏值归 UNKNOWN）+ `StatsRepository` Flow 快照（Top5+其他机片、占比留 UI 按维度换算）+ Hilt provider。`StatsAggregationTest` 4 项：手工核对总数 466MB/类别/文件夹顺序/焦段 7 组守恒/机型 Top5+其他可下钻；**5 万行聚合 112ms ≤5 秒** |
| M5-T2              | DONE  | 2026-12-02 | M5-T2  | P6 统计中心实装：`StatsViewModel` Flow 快照；页内「空间占用/拍摄分析」分段 + 总览卡 + 类别/文件夹 Top10 占比条；`FocalBarChart`（7 柱、柱顶数值、最高柱 accent/其余 accentWeak、未知斜纹、Canvas 自绘）+ `CameraDonutChart`（Top5+其他、中心总数、图例）；首次进入 400ms 生长动画一次；命中检测抽成纯函数 `StatsChartGeometry`（柱 x 槽位 / 环极角反算，中心空白不响应）+ 3 项单测。全部取 myPhoto() 令牌，环段色由 accent 派生（深浅主题自动适配）。**真机通过**：adb 截图（浅/深/双维度）7 柱合计 2,432 == 文件总数、未知柱斜纹清晰、环图 Top5+其他合计 2,432/100%；真机回归修复①页内 Tab 补 `fillMaxWidth()`（原「空间占/拍摄分」截断）②图例长机型名改 weight+Ellipsis ③`cameraLabel` 去 Make 前缀重复。测试清单 v1.1 T-05~T-18 |
| M5-T3              | DONE  | 2026-12-02 | M5-T3  | 下钻：P6 类别/文件夹行、柱、环段/图例 → `Routes.filterResult(FilterSpec, title)` → P3；`FilterSpec` 新增 `categories/parentDirs/cameraRefs`（@Serializable，导航往返单测覆盖），`FilterQueryBuilder` 增加对应组内 OR 条件并让 UNKNOWN 覆盖 `focalBand IS NULL/''/'UNKNOWN'`；P2 焦段 6 档 chips 保持规格，仅 UNKNOWN 下钻激活时补一个可移除「未知」chip。`StatsDrillDownTest` 6 项（真执行 + 占位符≡参数数 + 序列化往返）+ 路由往返 1 项；全量 142/142。**真机通过**：RAW 类别 4 项、宝贵时光文件夹 1,639 项、长焦 466 项、未知 497 项、SONY 526 项、其他 9 项逐条与 sqlite 核对一致；P2 广角 chip 724 项一致；测试清单 v1.1 T-07/T-09/T-13~T-16/T-19 |
| M6-T0              | ~~DONE~~ **已移除**（v1.5，留档） | 2026-12-02 | M6-T0 | **Gate 通过**：引入 `media3-transformer 1.5.1`（白名单内 D15），建 debug-only `TransformerSpikeActivity`（adb 广播式启动，输出写 app 内部 cache，观测 TAG=TransformerSpike）。小米 15 Ultra 真机：标准 H.264 源 3.30MB → H.264 输出 6.88MB，`onCompleted` 成功、elapsed≈4.8s → **硬件转码可用性 A10 验证通过，继续 M6 后续卡**。诊断记录：① 杜比视界源（`video/dolby-vision` 4K/60，48MB）报 `7001 Muxer error`；② 首轮输出写外部 app 专属目录失败，改内部 cache 后正常。**v1.5（2026-12-02 用户裁决）：压缩功能整体移除 → transformer 依赖出白名单与 build.gradle.kts，TransformerSpikeActivity 删除，A10 失效** |
| M6-T1              | ~~DONE~~ **已移除**（v1.5，留档） | 2026-12-02 | M6-T1 | 图片管线：`QualityIterations` 纯算法 + `ImageCompressor`（Bitmap 降采样→方向矩阵→缩放→逐轮真编码逼近 targetSizeKb→ExifInterface 方向回写 NORMAL）；单测 9 项（`QualityIterationsTest`），全量 151/151。**v1.5：ImageCompressor/QualityIterations 及 QualityIterationsTest 随功能删除** |
| M6-T2              | ~~DONE~~ **已移除→改名净化专用**（v1.5，留档） | 2026-12-02 | M6-T2 | 输出方式三态（D14）：`AppSettings` 扩 compressOutputMode/compressSaveLocation SharedPreferences 持久化；`CompressConfirmDialog`；`CompressOutputPolicy`（另存后缀/统一目录、覆盖模式原图进回收站可逆）；P8 设置页最小版。单测 4 项（`CompressOutputSettingsTest`）。同日走查纠正：弹窗只列覆盖/另存两项，`resolveMode` 兜底 ASK→SAVE_AS。**v1.5：压缩 UI 删除；三态策略改名 SanitizeOutputMode/SanitizeSaveLocation/SanitizeOutputPolicy 保留服务净化——prefs key（compress_output_mode/compress_save_location）与 store 串（ASK/OVERWRITE/SAVE_AS）不变保存量兼容；设置页「压缩」组改「净化」组；CompressOutputSettingsTest→SanitizeOutputSettingsTest** |
| M6-T3              | ~~DONE~~ **已移除**（v1.5，留档） | 2026-12-02 | M6-T3 | P4c 压缩模板编辑器：`CompressTemplateRepository` 增 CRUD；`CompressTemplateValidation` 纯校验 + 单测 5 项；P4c 表单 + 路由。**v1.5：P4c 编辑器/路由 COMPRESS_TEMPLATE_EDITOR/CompressTemplate 实体+Dao/CompressTemplateValidation 与其测试/5 个平台 seed 整体删除；TemplateDraft/TemplateDraftCodec 被 P4b 大小编辑器与 ExifSheet 引用故保留（codec 测试保留）；Room version 1→2 migration DROP TABLE compress_templates；P4 模板页双组改单组** |
| M6-T4              | ~~DONE~~ **已移除→队列净化化**（v1.5，留档） | 2026-12-02 | M6-T4 | 视频队列：`VideoTranscoder`（Transformer 封装 + 杜比视界前置跳过）+ `CompressExecutor` + `CompressWorker`（HiltWorker 串行 + dataSync 前台通知 + 失败继续）；`CompressLaunchDialog`。**v1.5：VideoTranscoder/CompressExecutor/LaunchDialog 删除；CompressWorker→SanitizeWorker 仅保留 SANITIZE 分派（串行队列/通知/失败继续机制保留，CHANNEL_ID 值 "compress" 沿用）；media3-transformer 出依赖** |
| M6-T5              | ~~DONE~~ **已移除→改名净化专用**（v1.5，留档） | 2026-12-02 | M6-T5 | P9 任务中心：进行中卡 + 结果列表 + 失败重试 + 汇总行 + 清空已完成；`CompressTaskStore`（SharedPreferences 持久化，不增 Room 表）；Gallery 顶栏任务入口 + 路由。**v1.5：CompressTask→SanitizeTask（删 TYPE_COMPRESS/templateId/templateName 字段）、CompressTaskStore→SanitizeTaskStore（prefs 文件名 myphoto_compress_tasks 不变，队列 JSON 残留 COMPRESS 任务读取过滤丢弃）；P9 改名「处理任务」仅展示净化结果行（清空历史队列）** |
| M6-T6              | ~~DONE~~ **已移除**（v1.5，留档） | 2026-12-02 | M6-T6 | RAW 导出 JPG（D17）：`ExportJpg` 内嵌最大预览→转正→q90→方向回写；`previewSize()` 弹窗明示分辨率；P5 more 菜单实装。**v1.5：用户裁决与压缩同批移除——ExportJpg/ExportJpgSpikeActivity 删除，RAW 项 more 菜单仅留「元数据净化」禁用提示；二期 LibRaw 显影取代一期嵌入预览方案** |
| M7-T1              | DONE  | 2026-12-02 | M7-T1  | 段级裁剪器：`JpegSegmentRewriter`（marker 流扫描，跳 FF00/FFD0-D7；APP1 三分支——Exif 替换为重建产物/GCamera XMP 保留/其余 DROP；APP2 全保留含 ICC+MPF；SOS 后熵编码扫描至 EOI；live 分支 EOI 后尾部 MP4 原样；畸形段防御：假 EOI/非法长度/越界/中途 SOI/无 SOS/无 EOI → MalformedJpegException 不产坏文件）+ `PngChunkRewriter`（保留 IHDR/PLTE/IDAT/IEND/tIME/iCCP/acTL/fcTL/fdAT，去 tEXt/iTXt/zTXt/eXIf/sBIT）+ `WebpChunkRewriter`（RIFF chunk 遍历，保留 VP8/VP8L/VP8X/ALPH/ICCP，去 EXIF/XMP）。单测：段重组/双头 SOI 修复/live 双路径/PNG 跨格式 ICC 口径回归 = 40 项 metadata 包全绿 |
| M7-T2              | DONE  | 2026-12-02 | M7-T2  | APP1 白名单重建：`ExifRebuilder`（ExifFields 21 字段；readFields 用 AndroidX ExifInterface 读白名单；rebuild 内联/外存 TIFF 布局，IFD0+ExifIFD 链、tag 升序、值区 4 字节对齐；GPS/IFD1 按开关默认恒去——AndroidX API 不暴露原 GPS/IFD1 字节，方案书偏差记 §9.3；恒去 MakerNotes/Software/Artist）。真机 dirty3.jpg：重建 APP1 327B，13 个白名单字段双读一致（含 SubSec=123）、Orientation=6 保留、Software/Artist/GPS/缩略图/MakerNotes 全去除 |
| M7-T3              | DONE  | 2026-12-02 | M7-T3  | 净化管线与入口：`SanitizePipeline`（格式分派 JPEG/PNG/WebP，RAW/HEIC/视频 UNSUPPORTED；live 分支判定 category=isLive；sanitizeCore 五步：白名单字段→内存净化字节→双重重读验证→removedSummary→三态落盘，失败保原文件不产半净产物）+ `SanitizeVerifier`（verifyJpeg 六层断言/verifyPng/verifyWebp/verifyLiveJpeg：metadata-extractor 目录级 + 字节级 marker 兜底 + AndroidX 字段逐一比对 + 像素/IDAT/VP8 逐字节 + 尾部 MP4 逐字节 + GCamera 标记仍在）+ `SegmentInventory`（基于 metadata-extractor 2.21.0：JPEG 段枚举按载荷分 Exif/XMP/GCamera/IPTC/C2PA/ICC/COM；PNG chunk 枚举；WebP 自研 RIFF 扫描——库无 chunk 级 API，§9.3 记能力边界）+ `MetadataSanitizeDialog`（检测摘要卡+开关+三态）+ 详情页 more/批量栏溢出入口 + AppSettings sanitizeKeepGps/Thumbnail 开关持久化。**真机 AC13 全链路通过**（spike + PC 第三方断言，详见 M7 测试清单）；真机回归修复 4 项（PNG iCCP 误删/GCamera 混合 APP1 文案口径/APP 序号 off-by-one/OTHER 段漏报移除预览） |
| M7-T4              | DONE  | 2026-12-02 | M7-T4  | 批量队列与任务中心：`CompressWorker` 增 TYPE_SANITIZE 分派（复用串行队列 + dataSync 前台通知 + 失败记录继续 + 覆盖模式同步 updateSize）；`CompressTaskStore` 复用（type 字段 SANITIZE，不增 Room 表）；`GalleryViewModel.enqueueSanitizeBatch/enqueueSanitize`（不支持格式跳过计数提示）+ `DetailViewModel.openSanitize/confirmSanitize`（单张交互式弹窗不入队）。**真机 batch 模式端到端**：4 项入队→WorkManager 调度真实 CompressWorker 串行消费 4/4 SUCCESS；混入畸形 JPEG → FAILED 记录后继续；RAW 不入队；结果行 before/after/saved/removedSummary/error 齐备。**v1.5（2026-12-02）：压缩功能整体移除后设施改名——CompressWorker→SanitizeWorker（删压缩分支）、CompressTaskStore→SanitizeTaskStore（prefs 文件名不变）、CompressTask→SanitizeTask（仅保留 SANITIZE 类型）；M7 净化行为零回归（重跑单测 209 项 + 真机 AC13 回归验证）** |
| M7 附带            | DONE  | 2026-12-02 | M7-附  | 回收站目录迁移：方案书 §16.5 路径口径先改；`TrashRepository.trashDir()` 迁到 `/storage/emulated/0/MyPhoto/.trash/`（含 `.nomedia`，卸载应用不丢文件）；`MyPhotoApp` 启动时 IO 线程 `migrateLegacyTrash()`（旧 Android/media 目录逐文件 rename，同名冲突加时间戳，绝不覆盖，失败不阻塞启动，DB 行 path/parentDir 同步更新，结果记日志）。单测覆盖迁移逻辑；真机验证见 M7 测试清单 T-28 |

**M1 真机验收：2026-12-01 完成，T-01~T-29 全项通过（测试清单 v1.1，含 T-07 三路替代核对）。**
**M2 真机验收：2026-12-01 完成（测试清单 v1.0 走查 + adb 驱动抽查）。遗留 1 项崩溃类问题已定位待合入修复，见 §9.3 RawQuery 悬空参数。**
**M3 真机验收：2026-12-02 adb 自动冒烟通过（测试清单 v1.1：18 项 ✓、1 项部分、13 项待用户手动走查；全量单测 113/113）。回归轮（同日 11:30–11:45，测试清单 v1.2）：用户反馈「位置展开跳回顶部」「返回过渡不自然」已修复并录屏验证；小米 DNG 2/2 补验通过。遗留：覆盖安装因换机签名不一致未能验证（T-01，下次发版验）。**→ T-01 已于 M4 验收补验通过（同机 debug key 覆盖 0.3.0-M3 → M4，索引不丢）。**
**M4 真机验收：2026-12-02 adb 自动冒烟通过（测试清单 v1.0：T-01~T-25、T-27、T-28 ✓，T-07/T-12/T-14 由单测覆盖；全量单测 127/127）。AC5 全链路无数据丢失 + T2 DoD「改短保留期可观察到删除通知」均通过；全部用自制样本，用户文件零变化（11/30 8 项、12/1 3 项、12/2 7 项前后一致）。待用户走查：测试清单 §5。**
**M5 真机验收：2026-12-02 adb 自动走查通过（测试清单 v1.1：13:06–13:10，T-01~T-11、T-13~T-16、T-18、T-19、T-21、T-22 ✓，T-12 部分〔未逐帧录屏〕、T-17 N/A〔本机有 EXIF〕、T-20 部分〔EXIF/回收站未重复走查〕；全量单测 142/142）。AC9 图表 + 下钻全部与 sqlite 核对一致；全程只读、用户文件零触碰；真机回归修复 3 处 UI 瑕疵。**
**M6 真机验收：2026-12-02 debug spike 走查（测试清单 v1.0：T-01~T-07/T-09~T-11/T-13/T-14/T-16~T-19 ✓，T-08/T-15 待用户走查〔设备锁屏期间未点击 UI〕，T-12 部分〔旋转视频分辨率方向与模板不一致，待 M8 调优〕；全量单测 166/166）。Gate 通过、AC11 通过、AC12 部分通过；真机发现并修复 Transformer 错线程 bug；自制样本及小米「最近删除」副本全部清理，logcat FATAL 0。**
**M7 真机验收：2026-12-02 debug spike + PC 第三方断言（测试清单 v1.0：T-01~T-33 ✓，其中 T-04~T-11/T-13~T-18/T-23/T-28 为真机实跑，T-12 系统相册 live 识别与 §10 UI 走查项待用户走查；全量单测 209/209）。AC13 全链路真机通过：JPEG/PNG/WebP 三格式 + live 图分支 + 批量队列 + 三态之 SAVE_AS；双重重读（metadata-extractor + AndroidX）+ 像素逐字节零改动 + live 尾部 MP4 逐字节一致；真机回归修复 4 项（iCCP 误删/GCamera 文案口径/APP 序号 off-by-one/OTHER 漏报预览）；附带回收站目录迁移真机通过；自制样本与迁移验证残留全部清理，logcat FATAL 0。**

### 9.2 版本锁定记录（M1-T1 填写）

| 项                                               | 版本                                    |
| ----------------------------------------------- | ------------------------------------- |
| AGP / Gradle                                    | 8.7.3 / 8.9                           |
| Kotlin（含 Compose plugin / serialization plugin） | 2.0.21                                |
| KSP                                             | 2.0.21-1.0.28                         |
| Compose BOM                                     | 2024.12.01（material3 1.3.1）           |
| Hilt                                            | **2.53.1**（初选 2.52 触发 KSP bug，见 §9.3） |
| androidx.hilt                                   | 1.2.0                                 |
| Room                                            | 2.6.1                                 |
| Paging                                          | 3.3.5                                 |
| Coil                                            | 3.0.4（core / compose / gif / video）   |
| Media3                                          | 1.5.1（~~含 transformer~~ v1.5：transformer 随压缩功能移除出依赖，仅保留 exoplayer/ui） |
| WorkManager                                     | 2.9.1                                 |
| exifinterface                                   | 1.3.7                                 |
| kotlinx-serialization                           | 1.7.3                                 |
| Robolectric / junit                             | 4.14.1 / 4.13.2                       |
| sh.calvin.reorderable（M2-T2 新增，白名单内）       | **2.4.0**（锁版；2.x 为 Kotlin 2.0/Compose 1.7 兼容线，API：`rememberReorderableLazyListState` + `ReorderableItem` + `longPressDraggableHandle`） |

### 9.3 阻塞与文档问题记录


| 日期 | 卡片 | 问题 | 状态 |
|------|------|------|------|
| 2026-12-01 | M1-T1 | Hilt 2.52 + KSP：@HiltAndroidApp 类实现多接口时 KSP 报「base class must extend Application. Found: kotlin.Any」（复现：实现 coil 的 ImageLoaderFactory 接口；仅继承 Application 或 Configuration.Provider 均不触发）→ 升级 Hilt 2.53.1 解决（仍在白名单内，仅版本修正） | 已解决 |
| 2026-12-01 | M1-T1 | Coil 3.0.4 真实 API 与常见旧文档差异：①无 coil3.ImageLoaderFactory，全局自定义走 SingletonImageLoader.Factory（newImageLoader(context)）；②GifDecoder/VideoFrameDecoder 须以 .Factory() 注册且 GIF 解码器为 AnimatedImageDecoder.Factory（API 28+）/GifDecoder.Factory；③crossfade 仅 Boolean 重载（crossfade(true)） | 已解决 |
| 2026-12-01 | M1-T4 | MotionPhotoParser 的 MicroVideo 偏移语义按「末尾倒推」实现（方案书 A1）；构造样本单测通过，真实小米样本待 M3-T2 spike 校正 | 已解决（2026-12-02 M3-T2 真机样本：微信导出 mmexport 的 offset = size − MicroVideoOffset 与暴力扫描 ftyp 位置完全一致，末尾倒推语义正确） |
| 2026-12-01 | M1-T4（测试项 T-07） | 小米文件管理器「筛选」功能实测点不动，原计数核对方法受阻；结论：**非 APP bug**（系统文件管理器自身问题，APP 无法影响） | 已解决：测试清单升 v1.1，改 相册计数 / 搜索扩展名 / 电脑 adb 基准 三路替代核对 |
| 2026-12-01 | M1-T3/T4 | 默认 WorkManagerInitializer 先以默认配置初始化 WorkManager，忽略 MyPhotoApp 的 Configuration.Provider，导致 @HiltWorker ScanWorker 无法实例化、点「立即扫描」无反应（真机 T-05）→ 清单移除默认 initializer 走按需初始化注入 HiltWorkerFactory；同步把进度条计数对齐为「正在建立索引 x / y 项」 | 已解决 |
| 2026-12-01 | M1-T4 | targetSdk 35 下 ScanWorker 用 setForeground(FOREGROUND_SERVICE_TYPE_DATA_SYNC)，但 WorkManager 的 SystemForegroundService 未声明 foregroundServiceType，startForeground 抛 MissingForegroundServiceTypeException（WorkManager 2.9.1 未捕获该类，主线程直接闪退）→ 清单以 tools:node="merge" 为 SystemForegroundService 补 android:foregroundServiceType="dataSync" | 已解决 |
| 2026-12-01 | M1-T6 | 详情页闪退：detail/{itemId} 未声明 navArgument 类型，默认按 String 存，DetailViewModel 用 SavedStateHandle 按 Long 读取触发 ClassCastException → 声明 type = NavType.LongType | 已解决 |
| 2026-12-01 | M1-T4（测试项 T-11） | 增量删除不消失：小米相册软删除把原图**原地改名**为 .IMG_xxx/.VID_xxx（回收站期），扩展名不变 → 扫描器把改名文件当新文件重新入库，旧行不删 → 扫描 visitFile 跳过点前缀隐藏文件，原路径行由 toRemove 正常清除；从最近删除恢复后（去点）自动重新入库 | 已解决（真机复测通过） |
| 2026-12-01 | M1-T6 | 详情页左右滑取相邻项 SQL 排序取了极端值而非紧邻值（newer 用 DESC 取到最新、older 用 ASC 取到最旧）→ 交换两查询排序方向，View 层 asReversed 拼接「新→旧」窗口 | 已解决 |
| 2026-12-01 | M1-T4（测试项 T-11） | 增量删除不生效（真机）：小米相册软删除会把原图原地改名为 .IMG_xxx/.VID_xxx（回收站期），walkFileTree 把该隐藏文件当作新图重新入库，故网格不消失 → 扫描期跳过点号开头的隐藏文件，让原路径行被 toRemove 清除；清空回收站后文件彻底消失同样由 toRemove 覆盖 | 已解决 |
| 2026-12-01 | M1-T6（测试项 T-23） | 详情页左右滑翻到「最早/最晚 2 张」而非相邻：getNewerNeighbors/getOlderNeighbors 分别用 DESC/ASC 取了极端值 → 改为 ASC/DESC 取最靠近 current 的紧邻项 | 已解决 |
| 2026-12-01 | M2-T2 | `companion object` 常量不能跨文件 `import Foo.BAR`（需 `Foo.Companion.BAR`）→ 页面直接引用 `TemplateViewModel.TAB_SIZE`；`Modifier.longPressDraggableHandle()` 只能在 `ReorderableItem` 内容 lambda（ReorderableCollectionItemScope）内调用 | 已解决 |
| 2026-12-01 | M2-T2/T3 | 拖拽排序落库策略：`onMove` 同步改本地顺序（库要求 onMove 返回前列表已更新，否则拖拽项闪烁），排序请求经无界 Channel 串行落库；落库期间（pending>0）不应用 Room 回流，避免拖拽中列表回跳 | 已解决 |
| 2026-12-01 | M2-T3 | 任务卡「移入回收站」在 M2 需可操作，而回收站核心归 M4-T1 → 先落 `TrashRepository.moveToTrash` 最小链路（同卷 rename + DB 标记），M4-T1 在其上补恢复/彻底删除/列表/保留期。**M4 完成前移入回收站的文件仅能从文件管理器（Android/media/com.chenxiao.myphoto/trash/）手动取回，真机验收多选时请勿选重要文件** | 已解决（2026-12-02 M4-T1 收口：恢复/彻底删除/清空/P7 列表落地，真机全链路通过） |
| 2026-12-01 | M2-T4 | 方案书 §16.4 要求主页胶囊行显示两组 pinned 模板（前缀图标区分），但压缩模板在 M6 前无动作入口 → 本期仅显示大小筛选组 pinned，压缩组胶囊在 M6-T3（压缩动作可用）接入；未改文档，待用户裁决是否接受此分期。**v1.5（2026-12-02）：压缩功能整体移除 → 压缩组胶囊永不接入，本分期裁决自动关闭（无需再裁决）** | 已关闭（v1.5 功能移除） |
| 2026-12-01 | M2-T1（真机回归） | P2「全部 >35MB」结果仍为全部：操作符下拉把「大于」映射为 `sizeOp=null`（= 未启用自定义大小的哨兵值），输入数值后条件被构建器跳过 → 下拉改为 GE/LE/BETWEEN 三值；输入数值时若未显式选操作符自动置 GE。已补 `FilterRepositoryExecTest`（RawQuery 真执行）与 `FilterResultRouteArgsTest`（导航参数往返）证明数据层与解码链路正确 | 已解决（待用户复测） |
| 2026-12-01 | M2-T1（真机回归） | 结果页可能先闪一屏「全部文件」：P3 VM 在模板规则尚未读出（null）时就构建了无模板条件的 Pager → 改为规则读出后再构建 Pager（loaded 标记），空态判定加 rulesReady 前置 | 已解决（待用户复测） |
| 2026-12-01 | M2-T2（真机回归） | P4b 顶栏「取消/保存」被状态栏遮挡不可点：根导航对二级页面把顶部 inset 置 0 → 除详情页（沉浸式自处理）外所有页面统一应用 Scaffold 顶部 padding（P3/P4/P4b 同步修复） | 已解决（待用户复测） |
| 2026-12-01 | M2-T1（真机回归） | P2 输入 MB 时输入法遮住输入框：首修加 `imePadding()` 无效——M3 1.3.1 `ModalBottomSheet` 在外层 Box 统一消费 ime inset（Sheet 内补 0），且 Sheet 默认「半展开」态只露内容下半段，键盘顶起后「大小」栏被推出可视区 → `rememberModalBottomSheetState(skipPartiallyExpanded = true)` 整张展开。**真机 adb 复现+截图验证通过**：键盘占下 35%，「0 MB」输入框完整可见 | 已解决（真机验证） |
| 2026-12-01 | M2-T2（真机回归） | 用户反馈「恢复默认」弹窗黑框看不到内容：adb 驱动真机分别在浅色/深色模式截图，对话框均为正常容器（浅：白底黑字红按钮；深：#1E1E24 底白字粉红按钮），未复现。顺带发现所有 `DropdownMenu` 用 Material 默认淡紫/灰紫容器 → 统一改 `surface` 令牌。待用户复测；若复现请截图 | 观察中 |
| 2026-12-01 | M2-T1（logcat 巡检发现） | 真机 18:15 一次 FATAL：自定义大小「介于 + 类别（照片/视频）+ 上限≤下限」时 `catClause` 参数已入队而 `sizeClause=null` 整组跳过 → SQL 无占位符却带参数 → `Cannot bind argument at index 1...0 parameters` 绑定越界。既有测试『自定义大小类别分段』仅覆盖 sizeCat=ALL 故未暴露。修复=子句与参数**成对收集、确认使用后再入队**（语义不变：无效整组跳过，与既有测试一致）+ 补 2 项回归单测（占位符≡参数数恒等、事故组合可执行）；**修复补丁已验证（56/56 绿）并存档于 `.workbuddy/fix-rawquery-dangling-args.patch`，未合入工作区——合入与否由老板决定** | 已定位，补丁待决定合入 |
| 2026-12-02 | M3-T1 | 任务卡写「metadata-extractor 兜底」，实际未引入该依赖（避免新增白名单外库）：TIFF 路径未命中时用 JPEG SOI/SOF0 结构扫描兜底（`viaFallback=true` 标记）。未改任务卡文字，口径以本条为准 | 已解决（偏差记录） |
| 2026-12-02 | M3-T1 | A7C ARW 切出的预览 JPEG 仅 DQT/DHT/SOF0/SOS 四段、无 EXIF，而 RAW IFD0 Orientation=8（竖拍横存）→ Coil 显示为横向。修法：`RawPreview.readOrientation` 读 IFD0 0x0112，`withExifOrientation` 在 SOI 后注入 36 字节最小 Exif APP1（FF E1 0022 "Exif\0\0" + 26 字节 LE TIFF 仅 Orientation），已含 Exif 段或 Orientation=1 原样返回；+4 单测。真机 DSC06184 竖向正确 | 已解决（真机验证） |
| 2026-12-02 | M3-T2 | **小米 HyperOS（15 Ultra）动态照片 XMP 实测（R1 校正项）**：属性形式 `GCamera:MotionPhoto="1"` + **3 个 `Container:Item`**：Primary(image/jpeg 无 Length)、**GainMap(image/jpeg 带 Item:Length)**、MotionPhoto(video/mp4 带 Item:Length + **`Item:Padding="0"`**)，并带 `hdrgm:Version="1.0"`（UltraHDR）。视频仍在文件尾（`size − Item:Length` == 暴力扫描 ftyp 位置），GainMap 数据位于 MP4 之前。旧实现「取第一个带 Length 的 Item」会误选 GainMap 项 → 级 1 改为按 Mime `video/*` 优先、并扣除 Item:Padding；+单测「级1_小米MVIMG布局_GainMap项带Length与Padding」 | 已解决（真机 6/6 GCAMERA_CONTAINER） |
| 2026-12-02 | M3-T2 | 级 4（尾段扫描）原实现只读文件**最后 1MB** 找 `ftyp`：小米动态照片 MP4 为 2.1–2.5MB，`ftyp` 永远落在窗口之外，级 4 形同虚设 → 改为从文件尾按 4MB 分窗向前扫描（窗口重叠 8 字节防跨界）；`LiveSamplesSpikeTest` 增加暴力全文件 ftyp 真值列，断言解析 offset 必须落在真值上、文件内有 MP4 却未识别即失败 | 已解决 |
| 2026-12-02 | M3-T2（spike 样本） | 手机全盘无 DNG；DCIM/Camera 近期无动态照片，动态照片全部在 `Pictures/Gallery/owner/宝贵时光/`（MVIMG_*/IMG_* 40+）。样本拉取命令改为先按 XMP 标记（`head -c 262144 | grep GCamera:MotionPhoto/MicroVideo`）筛出再 pull；测试清单 §6 同步 | 已解决 |
| 2026-12-02 | M3-T3 | `LiveVideoExtractor` 对级 4（尾段扫描）结果切出的 MP4 可能带尾部 GainMap/多余字节 → 用 `Mp4Boxes` 解析 box 链，裁到 moov 结束；级 1/2 的 Length 结果原样使用。实测缓存 mp4 2506924 字节 = Item:Length，box 链 ftyp→mdat→moov 恰好铺满 | 已解决 |
| 2026-12-02 | M3-T4 | `androidx.media3.ui.PlayerView` 自行消费横向触摸，放在 Compose `HorizontalPager` 内会导致视频页无法左右翻页 → `PagerFriendlyPlayerView` 重写 `onTouchEvent`，横向拖动交给父 Pager，纵向/点击仍触发控制器显隐。真机播放中左右滑翻页通过 | 已解决（真机验证） |
| 2026-12-02 | M3-T4 | 竖拍视频 MediaStore 宽高未按旋转对调（`METADATA_KEY_VIDEO_ROTATION` 为 90/270 时 width/height 需互换）→ 扫描器入库时对调；P3 行「1008 × 1344」正确 | 已解决（真机验证） |
| 2026-12-02 | M3-T4（真机） | 手机在库视频为 0（仅有 9 个视频且全在 `DCIM/.globalTrash/`，不在 MediaStore）→ 把动态照片切出的真实 MP4 临时推到 `DCIM/Camera/MyPhoto_M3_video_test.mp4` 并广播扫描，验证 T-18/T-20/T-21/T-31 后 `content delete` + rm 清除，MediaStore 查无 | 已解决（验证后清理） |
| 2026-12-02 | M3-T1（真机安装） | 覆盖安装失败 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`：手机上 M2 包由另一台电脑的 debug keystore 签名（证书 SHA-256 `c3774a53…`），本机 `~/.android/debug.keystore` 为 `72bf0f7f…`，无原钥匙 → **用户卸载旧包后全新安装 0.3.0-M3**；全新安装后先用 `appops set … MANAGE_EXTERNAL_STORAGE allow` 授权再重扫（2,426 项）。**T-01「覆盖安装索引不丢」本轮未能验证** | 已解决（T-01 于 2026-12-02 M4 验收补验通过：同机 debug key `adb install -r` 覆盖 0.3.0-M3 → M4，启动即有网格、无需重扫） |
| 2026-12-02 | M3-T5 | `ExifInterface` 白平衡常量（`WHITE_BALANCE_AUTO` 等）为 Short 而非 Int，`when` 匹配需统一类型；闪光灯按位解释（触发/未触发/强制/抑制）格式化为「强制闪光（未触发）」；镜头字段为空显示「—」 | 已解决 |
| 2026-12-02 | M3（编译坑） | ① KDoc 内写 `video/*` 会被当成注释结束 → 改写措辞；② `object` 内不能再写 `companion object`；③ Coil 3.0.4 `Fetcher` 签名为 `ImageSource`（非 `key: Any`）；④ JUnit 4.12 `assertArrayEquals` 无 range 重载 → `copyOfRange`；⑤ 同一测试内两次 `fileOf` 同名文件冲突 → 传 name 参数 | 已解决 |
| 2026-12-02 | M3-T1（DoD） | DoD 要求「小米 DNG」验证，首轮手机无 DNG 样本 → 用户补拍专业模式 DNG 2 个（`DCIM/Camera/Raw/`）后 `RawSamplesSpikeTest` 2/2：4096×3072、offset 7030916 / 7540936、viaFallback=false、Orientation=6 注入；真机网格/详情竖向正确。DNG 的 EXIF 只含 Make/Model（小米 DNG 不写标准拍摄参数，macOS ImageIO 读数一致）→ 面板焦距等显示「—」属数据事实 | 已解决（真机验证） |
| 2026-12-02 | M3-T5（用户走查） | EXIF 面板全展开态点「位置信息（点击展开）」后整张面板弹回半屏、可见区变成拍摄参数，需再上滑才能看到坐标。录屏复现：点击后下一帧面板顶边落到 y=1600（屏高一半）。根因：M3 1.3.1 `ModalBottomSheet` 在内容高度变化时重算锚点并重新 show()，`skipPartiallyExpanded=false` 给了它可回落的半展开锚 → 改为 `skipPartiallyExpanded = true`（信息面板只需全展开）；录屏验证面板底部对齐、向上长高两行、坐标原地出现 | 已解决（真机录屏验证） |
| 2026-12-02 | 导航（用户走查） | 详情页返回相册过渡不自然，录屏（50ms/帧）拆成两段：① NavHost 默认 700ms 交叉淡入，照片一直「透」在网格下到 2.2s 才干净；② NavHost 的 inset padding 随 `currentRoute` 瞬变——返回第一帧详情页被状态栏+底栏高度挤压（照片上移约 165px）、底栏瞬现。修法：NavHost 改为「新页淡入盖在旧页上 / 返回时顶层淡出露出下层」220ms、无交叉淡入；inset 移入各 destination（顶层页含底栏高度），底栏隐藏时用同高 Spacer 占位保证 `innerPadding` 恒定、显隐 220ms 淡入淡出；详情页大图以缩略图内存缓存为占位（`memoryCacheKey` / `placeholderMemoryCacheKey`），打开不再闪黑。录屏验证照片、视频（杜比视界 `c2.qti.dv.decoder`）两种返回均无挤压、无透底；模板页顶栏 / Tab 切换 inset 回归正常 | 已解决（真机录屏验证） |
| 2026-12-02 | M4-T1 | 回收站目录 `Android/media/<pkg>/trash/` 在 Android 10+ 会被系统 MediaStore 当作应用共享媒体目录索引，与 R4「系统相册不可见」冲突 → 建目录时写入 `.nomedia`（真机验证：移入后系统媒体库无该文件）；移入/恢复后调用 `MediaScannerConnection.scanFile` 让系统媒体库清掉陈旧条目 / 重新收录恢复文件（失败不影响主流程）。未改方案书路径口径 | 已解决（真机验证） |
| 2026-12-02 | M4-T1 | R7（SD 卡跨卷）：`moveToTrash`/`restore` 仍用 `ATOMIC_MOVE` 同卷 rename，SD 卡文件会以单项失败（原因进 Snackbar）而不进入回收站；方案书「SD 卡文件走系统删除确认」的系统删除流程本期未实现（小米 15 Ultra 无 SD 卡，无法验证），待有 SD 卡设备时在 M8 打磨补 | 观察中（不阻塞） |
| 2026-12-02 | M4-T1（真机约束） | 用户要求测试不得删除 11/30 及之前的照片 → 真机验证全部用自制样本（`/tmp/raw_preview_check.jpg` 复制 4 份推到 `Pictures/MyPhotoM4/`，无 EXIF、日期为今天），验证后清理；DCIM/Pictures 文件数核对 4165→4163 仅少 2 个自制样本 | 已解决 |
| 2026-12-02 | M4-T1（MediaStore 巡检） | M2 期间（无 scanFile）移入回收站的 3 张 12/1 截图在系统 MediaStore 留有 3 条陈旧行（id 2427–2429，`_data` 指向 trash 目录、文件已不存在；用户已手动取回原图，相册网格正常显示）。M4-T1 起 `scanFile` 已避免新增陈旧行。**用户裁决删除（2026-12-02）**：已 `content delete` MediaStore `_id` 91871–91873，3 张 19:04 的真实截图行未受影响。补记：这 3 行对应的 19:03:04/06/07 三张截图正是 M2 测试时移入回收站、随后卸载应用时随 `Android/media/<pkg>/` 一并丢失的文件（全盘无副本），即下一条「卸载丢回收站」的实例 | 已解决（已清理） |
| 2026-12-02 | M4-T1（风险） | 方案书 §16.5 回收站目录位于 `Android/media/<pkg>/trash/`：**卸载应用时系统会连带删除该目录（含回收站内文件）**——本次换机卸载 0.3.0-M2 后目录已不存在即为例证。属方案书既定路径的已知代价（R4 之外的补充），APP 内无法规避；**用户裁决（2026-12-02）：改用非应用专属目录，与 M7 元数据净化一起实施**（见 §7 M7 附带项；届时先改方案书 §16.5 再改代码，含旧目录迁移）。M7 前测试清单继续写明「卸载前先清空或取回回收站文件」 | 已裁决（排期 M7） |
| 2026-12-02 | M4-T2 | 方案书 §14 设置存储写 DataStore Preferences，但 DataStore 不在任务书 §3.1 白名单且本机离线无 Gradle 缓存 → 保留期先用 `AppSettings`（SharedPreferences，可替换实现），**未新增依赖**；M8-T2 设置页统一时若要改 DataStore 需先走 §0.5 阻塞流程并迁移该键（`myphoto_settings` / `trash_retention_days`）。**v1.5 口径落定**：方案书 v1.4 §14 已更正为「设置存储=SharedPreferences（AppSettings）」——DataStore 不在白名单且无迁移必要，本条裁决关闭，M8-T2 按 SharedPreferences 口径实施 | 已关闭（v1.5 方案书 v1.4 更正） |
| 2026-12-02 | M4-T2 | UI 规格 P7 横幅「修改」写「→ P8 滚动到保留期项」，P8 设置页归 M8-T2 → 本期在 P7 内弹 7/30/90/永久 单选对话框（与 P8「单选对话框」交互一致，同一设置源），M8-T2 实装 P8 时复用 `AppSettings.retentionDays` 并把横幅改为跳转；未改文档 | 偏差记录（待 M8-T2 收口） |
| 2026-12-02 | M4-T2 | 任务书 M4-T2 DoD「改短保留期可观察到删除通知」真机无法等真实保留期 → debug 包 P7 溢出菜单加两项「调试：最早项回拨 5 天（临期）/ 9 天（到期）」（`FLAG_DEBUGGABLE` 判定，release 不显示），仅改 trashedAt 后触发即时检查；正式包无此入口 | 已解决（工具性偏差，不影响用户口径） |
| 2026-12-02 | M4-T2（真机） | ① 移入回收站时小米系统弹「提示：照片和视频被删除」通知：纯 `adb mv` 把文件移出 Pictures 同样触发（系统对媒体目录的 FileObserver 行为），非本 APP `scanFile` 所致，不影响功能；② 移入回收站不会在小米「最近删除」留下副本（4 个样本中仅被 `adb rm` 删除的那个出现 `.globalTrash` 副本）；③ POST_NOTIFICATIONS 在回收站首次有文件时请求一次（小米弹窗「始终允许」），拒绝则通知静默跳过、保留期清理照常 | 已解决（记录） |
| 2026-12-02 | M5-T2 | 设计稿环图用固定色值（#3E5C76/#7FA0BF/…），UI 规格令牌只允许 accent 一处语义 → 环段配色改为由 `ink.accent` 按 alpha 0.82/0.64/0.48/0.32 派生 + `textSecondary` 收尾，深浅主题自动适配；柱图严格按规格用 accent/accentWeak + 未知斜纹，未改设计稿/规格 | 偏差记录（视觉等价，零硬编码） |
| 2026-12-02 | M5-T3 | UI 规格 P2 焦段区写明 6 档 chips（不含未知）→ 默认仍只渲染 6 档；`FilterSheet` 附带一个防御性分支：若 spec 已带 `UNKNOWN`（例如 M8 加 P3→P2 回填时）则显式显示可移除「未知」chip。当前 P3 无 tune 入口，该分支在 M5 主线走查中不可达，不影响 P6 未知柱下钻本身（由 P3 标题与结果数验证）；未改文档 | 已说明（防御性代码，待 M8 P3→P2 回填时生效） |
| 2026-12-02 | M5（真机） | 单测/编译阶段 adb 设备曾从 USB 断开（`adb devices` 为空），用户重插后已完成 13:06–13:10 全量 adb 走查（覆盖安装/图表/双维度/四类下钻/深浅色/logcat 0 FATAL）→ AC9 由「阶段通过」转「真机通过」 | 已解决 |
| 2026-12-02 | M6-T0（限制） | 杜比视界视频（`video/dolby-vision`，A7C 手机录的 4K/60 48MB）经 Transformer 报 `7001 Muxer error`；同机标准 H.264 源转码成功 → 判定为 DV profile 兼容性限制而非硬件转码不可用。**M6-T4 `VideoTranscoder.probe()` 已前置识别 `video/dolby-vision` 并跳过记失败原因，不进入 Transformer**，未改文档决策（D15 不变） | 已解决（防护已落实） |
| 2026-12-02 | M6-T4（真机 bug） | `CompressWorker` 在 Dispatchers.IO 构建 Transformer → 真机 `IllegalStateException: Transformer is accessed on the wrong thread`，首轮 valid.mp4 也 FAILED。改为 `withContext(Dispatchers.Main)` 构建/start（实际编码仍由 Transformer 后台完成）→ 复验 SUCCESS。同时把缩放 effect 从 `Transformer.Builder.setVideoEffects` 改挂 `EditedMediaItem.setEffects`（Media3 1.5.1 对旋转源更可靠） | 已修复 |
| 2026-12-02 | M6-T2（真机走查纠正） | 老板指出弹窗「输出方式」出现 4 项（含“每次询问”“记住此方式，不再提醒”），混淆了「落盘方式」与「询问策略」。核对 UI 规格 §5 / 任务书 M6-T2 原文：**弹窗只列 覆盖原图 / 另存副本 两项 + 记住勾选；“每次询问”属设置页默认值策略**。连带修 3 个逻辑洞：① 弹窗此前永远弹出，「记住」不生效；② 弹窗选“每次询问”会静默退化成另存（假选项）；③ 勾记住 + 选询问时勾选无效。现语义：设置默认=每次询问→弹窗二选一；默认=覆盖/另存→不弹窗直跑；勾记住→写默认、下次不弹。`resolveMode` 纯函数兜底 ASK→SAVE_AS（绝不静默覆盖），新增 3 项单测 | 已修复（单测 169/169） |
| 2026-12-02 | M6-T4（限制） | 抖音模板 1080×1920，源为 1440×3200 带 90° 旋转：设置 `ScaleAndRotateTransformation.setScale(0.6)` 后输出显示 1920×864（缩放已生效），但旋转方向与模板目标方向不一致。Media3 1.5.1 保留源旋转元数据并对编码尺寸缩放，需额外做旋转归一化才能精确匹配目标宽高。未换库、未改规格；AC12 记「部分通过」 | 待 M8 调优（旋转归一化） |
| 2026-12-02 | M7-T1（按原方案引入库） | 任务书 M3-T1 口径更正：metadata-extractor **按 v1.3 方案书 §16.9 原计划引入**（版本锁定 2.21.0，任务书 §5 依赖白名单内），用于段枚举/检测摘要/双重重读验证的工具侧；自研部分仅为「净化执行」（JpegSegmentRewriter/ExifRebuilder/chunk rewriter，纯字节零重编码）。用户指令「有成熟方案选择成熟方案」；M3-T1 原「自研 JPEG 结构扫描兜底」记录不变（那是 RAW 预览路径，不涉及本依赖） | 已解决（口径更正） |
| 2026-12-02 | M7-T1（库能力边界） | metadata-extractor 2.21.0 对 WebP 仅暴露 WebpDirectory 宽高/Alpha/动画 4 个 tag，**无 chunk 级公开枚举 API** → WebP 检测摘要用自研 RIFF chunk 扫描（只读 chunk 头不读大数据），方案书 §16.9 检测侧记录此边界；PNG 用库 PngChunkReader 全枚举（实证可用）、JPEG 用 JpegSegmentReader（APP0..APPF+COM） | 已解决（§9.3 方案书同步记录） |
| 2026-12-02 | M7-T2（实现口径） | ① IFD1 缩略图恒去：AndroidX ExifInterface API 不暴露原缩略图字节，无法「按开关保留原字节」→ keepThumbnail 语义=接口预留，开关打开仍去除（方案书 §16.9 开关默认去除，偏差记录待二期 libexiv2 补全）；② keepGps 同理——重建器不从原文件提取 GPS 字节（防位置信息回带），开关打开仍去除；③ AndroidX 1.3.7 只读行为：RATIONAL tag getAttribute 返回 Double 字符串化形态（"0.016666666666666666"），ExifRebuilder 以 BigDecimal 级精确十进制展开转分数编码，误差 <1e-17，重读数值一致；④ Orientation 合成：文件无 Orientation tag 时 AndroidX getAttributeInt 返回 0（ORIENTATION_UNDEFINED），readFields 不参与 hasAny 判定，产物不写该 tag 属正常 | 已说明（偏差记录，方案书 §16.9 白名单语义不变） |
| 2026-12-02 | M7-T1（PNG 签名坑） | metadata-extractor PngChunkReader 严格校验 PNG 签名 89 50 4E 47 0D 0A 1A 0A——合成样本曾误写首字节 0x8A 致库抛异常（「库坏了」假象）；修复样本生成器后正常。生产文件不受影响 | 已解决（样本合成器修复） |
| 2026-12-02 | 用户裁决（压缩移除） | 老板指令「算了，把压缩功能给去了吧。还有发布压缩的模板。」→ **压缩功能整体移除**（方案书 v1.4 / UI 规格 v1.5 / 任务书 v1.5 同步先行）。范围裁决三问：① 共享设施（被 M7 净化复用）→ 保留+改名净化专用（SanitizeOutputPolicy/SanitizeOutputMode/SanitizeSaveLocation/SanitizeTask/SanitizeTaskStore/SanitizeWorker，净化行为零回归）；② RAW 导出 JPG（ExportJpg）→ 一并移除；③ 历史压缩任务记录 → 清空队列+只留净化行（任务中心改展示净化结果行）。**改名映射与存量兼容口径**：类名全改但 prefs key（compress_output_mode/compress_save_location）、队列 prefs 文件名（myphoto_compress_tasks）、通知渠道 id（compress）不变保存量兼容；store 串 ASK/OVERWRITE/SAVE_AS 不变；队列 JSON 残留 COMPRESS 任务读取时过滤丢弃。Room v1 无迁移原则的既定例外：version 1→2 + Migration(1,2) DROP TABLE compress_templates。依赖：media3-transformer 出白名单与 build.gradle.kts（仅压缩视频用；exoplayer/ui 保留服务视频播放）。AC11/AC12 作废（有效 AC 11 条）；AC13 口径改为「输出三态行为（每次询问默认/覆盖/另存，覆盖=原图进回收站可逆）」；M8 范围收窄（旋转视频分辨率归一化随 AC12 关闭）。压缩弹窗闪退问题随功能移除消解，不再追查；微信朋友圈模板口径调整（此前已暂停）随压缩模板移除而关闭 | 已执行（文档侧 v1.4/v1.5/v1.5 归档 6e65f5b/40a0dc2；代码侧随 M8 前置实施） |
| 2026-12-02 | M6 压缩移除（实施记录） | 代码侧整体移除清单：删 `media/compress/{ImageCompressor,VideoTranscoder,CompressExecutor,QualityIterations,ExportJpg}.kt`、`data/db/{CompressTemplate,CompressTemplateDao}.kt`、`data/template/CompressTemplateValidation.kt`、`ui/components/{CompressConfirmDialog,CompressLaunchDialog,CompressLaunchViewModel}.kt`、`ui/template/CompressTemplateEditor*`、debug spike {ImageCompress,Transformer,ExportJpg}SpikeActivity；MyPhotoDatabase version 1→2 + Migration(1,2) DROP compress_templates（schema 2.json 导出：仅 media_items/size_templates）；build.gradle.kts 与 libs.versions.toml 去 media3-transformer。共享设施改名：CompressOutputPolicy→data/sanitize/SanitizeOutputPolicy（`_compressed`→`_sanitized`、`MyPhotoCompressed`→`MyPhotoSanitized`）；CompressOutputMode→SanitizeOutputMode；CompressSaveLocation→SanitizeSaveLocation；CompressTask→SanitizeTask（删 TYPE_COMPRESS/templateId/templateName）；CompressTaskStore→SanitizeTaskStore（prefs 文件名不变，read() 过滤历史 COMPRESS 行）；CompressWorker→SanitizeWorker（删压缩分支与 executor/templateRepository 注入，CHANNEL_ID 值保留 "compress"）。消费方五屏适配（Gallery/Detail/Tasks/Template/Settings）+ BatchActionBar 去压缩动作参数 + FilterResultScreen 去压缩入口。**保留判定**：TemplateDraft/TemplateDraftCodec 被 P4b 大小编辑器与 ExifSheet 引用，**保留**（TemplateDraftCodecTest 保留）。测试清理：CompressOutputSettingsTest→SanitizeOutputSettingsTest、CompressTaskStoreTest→SanitizeTaskStoreTest（5 用例保留）、删 QualityIterationsTest/CompressTemplateValidationTest、TemplateRepositoryTest/DatabaseSeedTest 去压缩组、SanitizePipelineLogicTest 断言口径 `_compressed`→`_sanitized`。验证：单测 192/192 全绿（209 基线 −17 压缩相关用例，数量守恒）；assembleDebug 通过；**真机回归 2026-12-03 完成（见下行 2026-12-03 记录）** | 已归档（代码 commit 见 §9.1；单测 192/192 + assembleDebug + 真机全链路通过） |
| 2026-12-03 | 压缩移除后真机验证（f090d81a） | 装机（app-debug.apk 70,593,547B）冷启动 FATAL=0（全程 0）。**数据层 spike**：SanitizeSpike detect/full/task 全绿——合成污染样本（APP9+IPTC+Software+GPS）→ full：VERIFY-OK 双重重读、REMOVED=IPTC/APP9/Software/GPS 定位、第三方复核 make=SONY/model=ILCE-7C/software=null/gps=null；task：SAVE_AS 落盘 `dirty_remove_check_sanitized.jpg`（489→353B）；QueueSpike：valid SUCCESS + bad FAILED（ENOENT 记录后继续）串行 2/2。**存量兼容**：队列 prefs JSON key `compress_tasks_v1` 原样写入 SANITIZE 行（无 templateId/templateName）；settings `compress_output_mode=SAVE_AS` 改名后照常读出。**UI 六屏走查（uiautomator 文本层）**：①画廊「压缩」0 命中，批量栏仅全选/移入回收站/取消，溢出菜单仅「元数据净化」；②详情页 more 仅「元数据净化…」，弹窗=检测摘要+保留清单+双开关+两态输出（记住 0 命中）；③批量净化端到端：另存副本→SanitizeWorker→队列 SUCCESS（removed=['Software']）→DCIM 落 `_sanitized`（76426→76260B）；④覆盖模式端到端：原图进 `/sdcard/MyPhoto/.trash/`（mtime 保留）→DCIM 原路径写净化产物→恢复时 rename `(恢复).jpg` 绝不覆盖（TrashRepository.restoreTarget）→回收站清空；⑤任务中心「本次共 N 项 · 成功 X · 失败 Y」口径、「节省」0 命中、失败行带重试；⑥模板页单组「一刻相册超限」无 Tab 无压缩组；⑦设置页「净化」分组（三态/另存位置/保留期）；⑧统计中心 2,443 项/20.4GB 渲染正常（改名零回归）。**WAL 教训**：run-as cat 单拉主 db 丢未落盘写入，须 db+wal+shm 三件套同拉。**现场清理（08:41）**：精确区分真实素材（IMG_20261202_112256.jpg 原图/.dng/MVIMG×2/VID_DOLBY，绝不动）与测试派生产物 8 个（5 compressed 副本+(恢复)+_sanitized+dirty×2），**隔离非删除** mv 到 `/sdcard/.myphoto_cleanup_pending/`（.nomedia 不可见）待复查后彻底删除；隔离后冷启动 ScanWorker SUCCESS，DB 8 行全清（toRemove 机制），画廊「昨天」组 12→8 项，FATAL 0，真实素材 DB 行原样。**观察项②结论**：网格渲染正常（19 缩略图=DB 活跃行），此前「仅渲染部分」=视口截图时机误导非 bug。**观察项①仍留 M8**：恢复后扫描 `(恢复)` 行 sizeBytes 停在净化后值（恢复 rename 不更新 size，扫描器 dateModified 同值跳过比对）→ M8 评估是否补恢复路径 updateSize。**现场清理终态（08:44，老板裁决「隔离区删除吧」）**：隔离区 8 文件+.nomedia 逐文件 rm（无通配）、隔离目录 rmdir；删后核实真实素材 4 件零波及（.dng 在 Raw/ 子目录）、Pictures 无 dirty 残留、app 专属目录净、回收站仅 .nomedia、冷启动 FATAL=0、DCIM/Camera 704 项。观察项①②随 M8 处理（①恢复路径 sizeBytes 更新口径评估、②已关闭非 bug） | 已解决（真机全链路通过；现场清理完成；观察项①入 M8、②关闭） |
| 2026-12-02 | M7-T3（真机回归修复 4 项） | ① **PNG iCCP 误删**（真机发现）：真机 PNG 净化 saved=327B 实为删了内嵌 ICC → 显示偏色风险，与 JPEG APP2(ICC)/WebP ICCP 保留口径冲突。PngChunkRewriter/SanitizeVerifier/SanitizePipeline 三处同步加 iCCP 保留 + 单测回归，复验 saved=16B（仅 sBIT 去除）；② **GCamera 混合 APP1 文案口径**：小米 live 图混合 APP1 以 Adobe XMP 命名空间开头但内含 GCamera: 标记，rewriter 按 live 分支保留它，但 SegmentInventory 把它分类为 XMP → REMOVED 谎报「移除 XMP」与实际不符。修复：inventory 增 isGCameraPayload 判定（与 rewriter/verifier 同口径，全载荷扫描），分类为「GCamera live 标记」不进移除清单；③ **APP 序号 off-by-one**：inventory `appNum = byteValue - 0xE0 + 1` 致 APP3 显示为 APP4（真机样本无 APP3/APP4 未暴露，构造样本单测暴露）→ 去 +1；④ **OTHER 段漏报移除预览**：buildRemovedSummary 的 OTHER 分支兜底 null 吞掉了 rewriter 实际 DROP 的 APP3/APP4/APP14 Adobe 等 → 兜底改为输出 label（GCamera 与 ICC 类豁免） | 已修复（单测 209/209 + 真机复验） |
| 2026-12-02 | M7-T3（live 图结构实证） | 小米 MVIMG 字节级结构（真机样本 7.76MB）：头部 = Exif APP1(大端 TIFF) + APP3 ALGO_COMMON(46KB) + APP4 XIAOMI_CUSTOMIZE(605B, 含水印/设备 JSON) + **混合 APP1(Adobe XMP 命名空间 + GCamera 标记共存同一载荷 1381B)** + APP2 ICC + APP3 OISINFO + APP2 MPF → DQT/SOF0/DHT/SOS → 熵编码区 → 首个 EOI → 尾部 = FFD8 + XMP APP1 + MP4（GCAMERA_CONTAINER）。JpegSegmentRewriter 双路径正确性：头部混合 APP1 由 isGCameraXmp 命中保留；EOI 后尾部由 keepLiveXmp 分支原样保留。**已知行为**：APP3/APP4 小米专有段按方案书 §16.9 白名单字面口径去除（APP4 含设备/水印信息，本应净化）；系统相册对净化产物的 live 动态识别依赖 APP3/APP4 的可能性待用户走查（T-12），最坏退化为静态图显示，文件不坏 | 已记录（T-12 待用户走查） |
| 2026-12-02 | M7 附带（回收站迁移） | 迁移实现：`MyPhotoApp.onCreate` IO 线程调 `TrashRepository.migrateLegacyTrash()`（旧目录 Android/media/<pkg>/trash → 新目录 /storage/emulated/0/MyPhoto/.trash，逐文件 ATOMIC_MOVE，同名冲突加时间戳绝不覆盖，DB 行 path/parentDir 同步更新，失败不阻塞启动，重复调用幂等，旧目录空后删除）。真机验证：构造旧目录样本 → 冷启动 → logcat「成功 1 项，失败 0 项」→ 文件出现在新目录、旧目录删除。**注意**：新目录在共享存储根，卸载应用不丢文件（裁决目标达成）；`.nomedia` + 扫描器「.」开头目录 SKIP_SUBTREE 保证 R4（系统相册不可见）仍成立 | 已解决（真机验证） |
| 2026-12-02 | M7-T3（真机走查裁决） | 老板真机走查反馈：净化弹窗勾「记住此方式，不再提醒」后输出方式仍有内容。根因分析——**净化链路的记忆是半残实现**：勾选只把所选方式写为设置默认值，但净化弹窗入口（详情页 more / 批量栏溢出）不判断默认值、每次必弹，`defaultMode` 仅作 RadioGroup 预选，故「不再提醒」承诺未兑现；压缩链路（CompressLaunchDialog）记忆则有效（默认非 ASK 时不弹窗直跑）。**用户裁决：「算了，把记住此方式选框给去了」——两弹窗同款机制一并移除（交互一致），输出方式每次弹窗现选；设置页「默认输出方式」策略保留（覆盖/另存时压缩仍不弹窗直跑，净化弹窗每次弹但预选默认值）**。改动：D14/UI 规格 v1.4/任务书 M6-T2·M7-T3 文档同步；代码侧 MetadataSanitizeDialog/CompressConfirmDialog 删选框 UI，onConfirm 签名去 remember 参数，GalleryViewModel.enqueueSanitizeBatch/DetailViewModel.confirmSanitize/CompressLaunchViewModel.launch 去记忆写设置逻辑，CompressLaunchDialog 直跑分支 remember=false 恒值简化 | 待真机复验弹窗无选框 |

### 9.4 AC 验收记录（M7-T3 填写）

| AC | 结果 | 证据（抽样数据/截图路径） |
|----|------|--------------------------|
| AC1（前半：扫描计数） | 阶段通过（M1，2026-12-01） | T-07A 相册计数 + T-07B RAW 搜索计数核对一致；T-07C adb 基准待装机时补跑 |
| AC2（筛选 ≤2 击、万级 ≤5 秒） | **真机通过（2026-12-01，adb 驱动 + 截图；v1.6 阈值 30MB 口径下复核待跑）** | 自定义「全部 ≥35MB」→ 按钮「查看 3 项结果」→ P3 列表 3 项（IMG_20260610 48.2MB / DSC09844.ARW 47.2MB / DSC06184.ARW 46.8MB），与 `sqlite3` 直接核对 media_items 完全一致；P2 点模板 chip 与主页胶囊两条路径均直达标题「一刻相册超限」3 项；响应即时（无计时器，2,423 项目录）。**万级 ≤5 秒待库量增长后补测** |
| AC8（模板管理） | 真机部分通过（2026-12-01） | adb 驱动：主页「管理模板」→ P4 顶栏在状态栏下方、Tab/卡片/图钉/摘要正确、溢出菜单、恢复默认确认弹窗渲染正常（浅/深色截图）；新建/编辑/拖拽/删除由用户走查；单测 TemplateRepositoryTest 8 项 + TemplateDraftCodecTest 7 项通过 |
| AC7（阶段性） | M1 观察通过（2026-12-01） | T-28 半天无致命崩溃、T-29 进程回收索引不丢；持续观察至 M7 终验 |
| AC3（RAW 内嵌预览） | 阶段通过（M3，2026-12-02 adb 真机） | 筛选 RAW → 2 项，P3 行与网格缩略图均为内嵌预览、竖拍 DSC06184 方向正确；`RawSamplesSpikeTest` ARW 2/2 1616×1080 + 小米 DNG 2/2 4096×3072（均 TIFF 路径）；cache/raw_preview 2 个 `<sha1>.jpg` 字节数与报表一致 |
| AC4（live 识别与播放） | 阶段通过（M3，2026-12-02 adb 真机） | `LiveSamplesSpikeTest` 7/7 动态识别（6 GCAMERA_CONTAINER + 1 MICROVIDEO，offset == ftyp 真值）、5/5 普通 JPG 零误判；详情页 LIVE 徽标 + ▶ → 圆角卡片播放 → 播完回静帧；cache/live_video mp4 2506924 字节 = Item:Length |
| AC6（视频播放） | 阶段通过（M3，2026-12-02 adb 真机，临时样本） | 手机无在库视频，用动态照片切出的真实 MP4 临时入库验证：自动播放、控制器、播放中左右翻页、竖屏 1008×1344；验证后已删除。**用户自拍视频后请复测 T-18/T-19** |
| AC10（EXIF 面板） | 阶段通过（M3，2026-12-02 adb 真机） | 小米 JPG：机型/焦距 8.7mm（等效 46mm）/F1.63/1/8/ISO 1250/−2 EV/白平衡/闪光灯/时间/文件信息/位置折叠态；A7C ARW：ILCE-7C/E 28-200mm/97mm/F5.6/1/100/ISO 200 |
| AC5（回收站全链路无数据丢失） | 阶段通过（M4，2026-12-02 adb 真机，自制样本） | 移入 → P7 列表 → 恢复：文件回原路径、mtime 保留、系统媒体库行恢复（content query id 2439）；3 项批量恢复全部回位；彻底删除 / 清空后文件与行均消失；回收站目录含 `.nomedia`（系统相册不可见）；保留期：改 7 天 + 调试回拨 → 临期提醒通知（id 1002）与到期删除通知（id 1003）均观察到，永久模式下回拨 9 天不删除；单测 TrashRepositoryTest 12 + TrashRetentionTest 6；用户文件零变化（DCIM/Pictures 4160 项核对） |
| AC9（统计中心·拍摄分析） | 真机通过（M5，2026-12-02 adb 走查 + 单测 142/142） | 焦段 7 柱合计 2,432 == 文件总数（28/724/327/379/466/11/497），NULL/空串归 UNKNOWN；机型 Top5+其他合计 2,432、百分比 100%；数量/占用空间双维度柱顶与图例同步换算（长焦 466↔4.0 GB、SONY 526↔5.5 GB）。下钻逐条 sqlite 核对：RAW 4、文件夹 1,639、长焦 466、未知 497、SONY 526、其他 9；P2 广角 chip 724 一致。深浅色图表可读、logcat FATAL 0；5 万行聚合 112ms。证据：`MyPhoto-M5测试清单.md` v1.1 + `/tmp/m5-stats-{fixed2,bytes,dark}.png` |
| AC11（图片压缩全链路） | ~~真机通过（M6，2026-12-02，单测 166/166）~~ **作废（v1.5，2026-12-02 用户裁决压缩功能整体移除）** | 7.5MB JPG 按「小红书」模板（宽1080/≤1500KB）压缩 → 1080×1440 / 282KB；EXIF 方向回写 NORMAL + software 标记；输出三态/另存位置持久化 4 项单测；覆盖模式原图进回收站（M4 已真机验证可逆）。证据：测试清单 v1.0 T-03~T-06。**作废说明**：压缩引擎/发布模板整体删除；三态输出策略保留服务净化（AC13 口径吸收） |
| AC12（视频压缩与任务队列） | ~~部分通过（M6，2026-12-02）~~ **作废（v1.5）** | Transformer 真机硬件转码 Gate 通过；串行队列 + 失败记录继续 + Worker 前台通知 + UI 不阻塞真机验证（valid SUCCESS → bad FAILED 不中断）；真机发现并修复「Transformer 错线程」bug（改 Dispatchers.Main 构建）。**未达标项**：抖音模板 1080×1920，带旋转源（1440×3200）转码后显示 1920×864——缩放生效但旋转方向与目标不一致，已记 §9.3 待 M8 调优；码率/播放/队列本身正常。证据：测试清单 v1.0 T-09~T-12。**作废说明**：视频压缩随功能移除，Transformer 出依赖；串行队列机制保留服务净化批量（SanitizeWorker）；「旋转视频分辨率归一化」M8 调优项随 AC12 关闭 |
| AC13（净化全链路） | **真机通过（M7，2026-12-02，单测 209/209）** | 污染样本（合成 dirty3.jpg 含 XMP/IPTC/C2PA(APP11)/COM/Adobe(APP14)/缩略图/GPS/MakerNotes/Software + 真机 MVIMG live 图 + 合成 PNG/WebP）三格式净化：①**双重重读断言**（metadata-extractor 2.21.0 目录级 + 字节级 marker 兜底 + AndroidX ExifInterface 字段逐一比对 + PC 端第三方断言工具 ALL PASS）——非白名单段/字段全消失、13 个白名单拍摄字段全保留（含 SubSec）、Orientation=6 保留、ICC 保留（JPEG APP2/PNG iCCP/WebP ICCP 同口径）、像素/IDAT/VP8 逐字节零改动；②live 分支：GCamera XMP 混合 APP1 保留 + 尾部 MP4 逐字节一致 + MotionPhotoParser 解析口径「长度/尾距/format」三一致（LIVE-TASK-OK）；③三态输出 SAVE_AS 真机落盘、OVERWRITE 复用 M6 机制（单测+代码）、ASK 兜底 SAVE_AS；④批量队列：真实 WorkManager + CompressWorker 串行 4/4 SUCCESS、畸形项 FAILED 记录后继续、RAW 不入队、结果行数据齐备；⑤RAW/DNG/HEIC dispatch=UNSUPPORTED + UI 跳过提示；⑥附带项：回收站目录迁移真机通过（旧目录样本迁入 MyPhoto/.trash + 旧目录删除）。**真机回归修复 4 项**（PNG iCCP 误删/GCamera 文案口径/APP 序号 off-by-one/OTHER 漏报预览，见 §9.3）。**待用户走查**：UI 弹窗与入口（详情页 more/批量栏溢出）、系统相册对净化 live 图的动态识别（T-12，APP3/APP4 按白名单字面口径去除）。证据：`MyPhoto-M7测试清单.md` v1.0（T-01~T-33）+ debug-only SanitizeSpikeActivity 日志（TAG=SanitizeSpike） |

| 2026-12-03 | 用户裁决（超限模板阈值 35→30） | 老板指令「一刻相册的模板是照片大于 30MB」→ **内置「一刻相册超限」模板阈值 35MB→30MB**（方案书 v1.6：照片/RAW/live ≥30MB、视频 ≥100MB 不变；「大于」按 ≥ 语义=SizeOps.GE，Enums.kt 既定口径，无需新增 GT 操作符）。**存量同步**：设备 DB id=1 种子行（早前编辑器已改 30）经 adb 直改 rulesJson 与新 seed 对齐；**恢复默认语义不变**（D11：restoreSizeDefaults 按名称去重、缺失才重建，不覆盖已编辑内置模板；本次代码 seed 同步为 30，直改 DB 避免「恢复默认回退 35」错觉）。文档先行：方案书 v1.6（A3/AC2/默认值/证据链#5/R5 五处+版本头）、UI 规格 v1.6（摘要示例）、任务书 v1.6 | 已执行（SeedData 35→30 + 三文档同步；真机复核本轮做） |
## 10. 变更管理与二期占位

- 需求变更流程：用户提出 → 先改《需求确凿书与技术方案》→ 再同步本任务书任务卡 → 台账记变更。AI 不得反向操作。
- 二期（编辑/LUT/LibRaw/系数表/~~CRF 视频档~~〔v1.5：随压缩移除，ffmpegkit-maintained 备选退役〕）不在本任务书范围；一期 AC 全过后由用户另行立项。**二期补充（v1.5）**：metadata-extractor MakerNotes 显示、libexiv2 全量读写（方案书 v1.4 §4 机动项）；LibRaw 显影取代一期 RAW 嵌入预览方案。
- 方案书 §10 风险表 R1–R12（~~R9/R10/R12 失效~~ v1.5）与本文件 §8 触发点联动，开发时对照执行。

---

*本任务书随里程碑推进由 AI 持续更新（§9）；结构性修改（任务卡增删/DoD 变更）必须由用户确认后进行。*
