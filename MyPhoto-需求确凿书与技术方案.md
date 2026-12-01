# MyPhoto · 需求确凿书与技术方案书

> 版本：v1.2（v1.0 2026-12-01 初始 → v1.1 2026-12-01 增量 → v1.2 2026-12-01 压缩模块）
> v1.2 变更：① 新增压缩引擎（图片+视频，筛选结果与全库均可触发）② 新增发布压缩模板（小红书/抖音/微信/微博 + 自定义）③ 里程碑重排 M7（M6=压缩与发布模板）④ AC 扩至 AC12 ⑤ 决策日志扩至 D18 ⑥ 模板列表支持拖拽排序（D19）
> 目标设备：小米 15 Ultra（澎湃 OS 4）· 唯一用户：本人 · 个人 sideload APK，不上架

## 文档定位与 AI 执行约定

**本文档是 AI 开发代理的实现规格（spec），读者是执行编码的 AI，不是人类说明文档。**
**执行入口：《MyPhoto-AI开发任务书》（任务卡 + 硬约束速查 + 进度台账）——任何开发会话从该文件开始，本文件提供需求与架构依据。**

执行约定（硬规则）：
1. 按 §17 里程碑顺序实现，每个里程碑完成时对照 §6 验收标准自检后再进入下一个。
2. §5 技术栈与 §8 决策记录为硬约束：不得引入未列依赖、不得推翻已否决方案；确需变更，先改本文档再改代码。
3. §15 数据模型一次建齐（含 EXIF 统计列与两张模板表），避免后续 Room 迁移。
4. 术语与枚举以 §16 定义为准（category 枚举、焦段分档表、live 识别四级策略、压缩输出三态）。
5. 所有「AI 代决」项均已获用户确认（宽松模式），视同用户决策。

---

## 0. 一句话需求陈述

为唯一用户（我自己：小米 15 Ultra + Sony A7C）打造的个人安卓相册管理工具——全格式筛选查看（JPG/PNG/GIF/HEIC/ARW/DNG/live 图/视频）、完整模板管理的大小筛选（内置一刻相册超限模板）、**压缩引擎（图片/视频，可覆盖或另存、支持记住默认方式）与发布压缩模板（小红书/抖音/微信/微博，尺寸/质量/码率可编辑）**、统计中心（空间占用 + 焦段/机型拍摄分析）、EXIF 查看面板、自建回收站安全删除；一期嵌入预览快速闭环，预留接口给二期「编辑 + LUT + RAW 显影」。

## 1. 问题定义

**角色**：我自己（摄影爱好者 + 服务端研发）。
**场景**：相机（A7C）与手机拍摄的照片视频存于手机后，需要 ① 上传前选图筛选 → ② 超限/平台规格压缩 → ③ 初步编辑调参 → ④ 套 LUT/滤镜 → ⑤ 发布到社交平台 / 备份到一刻相册；期间还要回顾拍摄参数、分析拍摄焦段习惯。
**阻碍**：
- 现有相册管理软件均不满足需求：不支持按文件大小筛选（一刻相册对照片/视频有大小上限）；无「可管理的筛选模板」；RAW（ARW/DNG）管理与查看能力弱；无焦段/机型维度的拍摄统计；EXIF 查看体验差；**无内置压缩——超限文件要另开工具压，且各平台尺寸规格各不相同，手动逐张适配**；回收站不可控。
**后果**：每次备份/发布前的高频重复劳动（筛选+逐张压缩+手动改尺寸）；拍摄习惯无数据可看。
**现行替代方案**：系统相册 + 文件管理器逐张查大小 + 独立压缩 App（逐张、无模板）+ 一刻相册报错重试。均不够用，故自建。

## 2. 目标与指标

| 项 | 内容 |
|---|---|
| 北极星场景 | 「一键筛出全部不满足一刻相册限制的文件 → 一键按模板压缩完成」（照片 ≥35MB、视频 ≥100MB） |
| 基线（现状） | 文件管理器逐个查大小 + 独立压缩 App 逐张压：万级库需数小时 |
| 目标值 | ≤2 击出完整超限列表；万级库筛选响应 ≤5 秒；单张图片压缩 ≤3 秒（1080p 目标档）；视频转码走后台队列不阻塞 UI |
| 性能约束 | 5 万文件量级网格浏览、筛选与统计聚合流畅可用（AI 代决规模假设，见 §7-A5） |
| 方向 | 个人工具，无增长指标；以 §6 验收标准全部通过为「做成」 |

## 3. 用户与场景

- **主角色**：仅本人。明确不服务任何他人（不上架、不发布、无多用户）。
- **设备**：小米 15 Ultra（澎湃 OS 4，Android 15+ 底座）；相机 Sony A7C 一代（产出 ARW RAW + JPG 双格式文件）。
- **触发场景 1（高频）**：一批照片视频导入手机 → 打开「超限模板」→ 超限文件一键压缩（按输出方式处理原图）→ 其余直接备份一刻相册。
- **触发场景 2（高频）**：拍摄日选片 → 按格式 + 日期筛选 → 浏览对比 → 删除废片进回收站。
- **触发场景 3**：打开统计中心 → 看焦段分布与机型占比 → 点「长焦」下钻查看列表。
- **触发场景 4**：详情页查看 EXIF。
- **触发场景 5（新增）**：发小红书前 → 选中图 → 选「小红书」发布模板 → 批量压缩出规格图 → 发布。
- **触发场景 6（二期）**：对选中的图做初步编辑（PS 式调参）→ 套 LUT → 导出。

## 4. 范围（一期做 / 不做）

### 一期做（由易到难排序）

| # | 功能 | 说明 |
|---|------|------|
| 1 | 全库扫描索引 | 自建 Room 索引（不依赖 MediaStore，覆盖 RAW）；后台首扫 + 增量刷新；扫描期同步提取 EXIF 统计字段 |
| 2 | 网格浏览与查看 | 按日期分组网格；大图查看；JPG/PNG/GIF（动图）/WEBP/HEIC 正常显示 |
| 3 | 大小筛选引擎 | 模板应用 + 自定义区间（大于/小于/介于），SQL 索引命中 + 分页 |
| 4 | 模板管理（大小筛选） | 完整管理：新建/编辑/复制/删除/重命名/置顶 + **列表拖拽排序**；内置「一刻相册超限」可编辑可删、可一键恢复默认 |
| 5 | 格式与日期筛选 | 按 类别 + 扩展名 + 日期段筛选、排序；焦段亦为筛选维度 |
| 6 | RAW 嵌入预览 | ARW（A7C）、DNG（小米 RAW）解析内嵌 JPEG 预览显示，不解码 RAW 数据 |
| 7 | live 图支持 | 小米动态照片识别 + 长按播放；静态帧正常显示 |
| 8 | 视频 | 播放（Media3）、列表展示大小与时长、适用大小筛选 |
| 9 | EXIF 查看 | 详情页信息面板：核心拍摄参数 + 文件信息；GPS 默认折叠 |
| 10 | 统计中心·空间占用 | 按类别/文件夹的占用空间汇总 |
| 11 | 统计中心·拍摄分析 | 焦段分布柱状图（6 档 + 未知组）+ 机型占比环形图；双维度；点击下钻；自绘 Canvas |
| 12 | 自建回收站 | 删除 → 回收站 → 恢复原路径 → 彻底删除；30 天保留期可配置 |
| 13 | 批量操作 | 多选批量删除/恢复/压缩 |
| 14 | **压缩引擎** | 图片压缩（自研 Luban 式管线：降采样→缩放→质量迭代）与视频转码（Media3 Transformer 后台队列）；**输出方式三态：每次询问（默认）/ 覆盖原图 / 另存副本**，确认弹窗可勾选「记住此方式」，设置页可修改默认；RAW 不参与压缩，提供「导出为 JPG」（一期基于内嵌最大预览，明示分辨率） |
| 15 | **发布压缩模板** | 模板管理页两组：「大小筛选模板」（现有）+「发布压缩模板」（内置 4 平台 + 通用保画质，共 5 个 seed，全部可编辑；自定义新建；分辨率/格式/质量/目标体积/码率字段完整）；两组列表均支持拖拽排序（同 #4） |

### 一期明确不做（≥2 项，与目标不冲突）

1. **不做相机导入**（USB OTG / WiFi 直传均不做）。
2. **不做编辑与 LUT**——二期立项（架构预留入口与接口）。
3. 不做云同步/云备份、不做多用户与账号体系、不上架应用商店、不做 iOS。
4. 模板不做导入/导出与云同步（纯本地 Room 存储）；机型系数换算表一期不实现（仅预留接口）。
5. 压缩不做「平台直传发布」（压完自己发）；不做 GIF 压缩（GIF 保持原样）；不做无损重编码优化。

### 二期范围（立项后细化）

初步编辑（裁剪/曝光/对比度/色彩，PS 式工具集）→ LUT/滤镜（.cube 套用）→ LibRaw RAW 显影（ARW 全分辨率解码，升级「导出 JPG」为全分辨率）→（机动）ffmpegkit-maintained x265 CRF 高压缩率视频档。

## 5. 约束（全部量化）

| 维度 | 约束 |
|------|------|
| 设备 | 小米 15 Ultra，澎湃 OS 4（Android 15+，API 35+），仅此一台真机 |
| 人力/时间 | 1 人，业余时间开发，不设死线；里程碑只排顺序不排日期 |
| 发布形态 | 个人 sideload APK；MANAGE_EXTERNAL_STORAGE 手动授权；无商店审核 |
| 技术栈 | Kotlin + Jetpack Compose（Material 3）+ Room + Media3（含 Transformer）+ Coil + Paging 3 + Hilt + WorkManager + androidx.exifinterface |
| 图表实现 | Compose Canvas 自绘，不引第三方图表库 |
| 图片压缩实现 | 自研管线（Luban 算法思想移植，Apache 2.0），不引 Luban 旧库依赖 |
| 数据规模 | 按 ≥5 万文件库可用设计（AI 代决，见 §7-A5） |
| 回收站保留期 | 30 天（可配置） |
| 超限模板默认值 | 照片 ≥35MB、视频 ≥100MB（数值可编辑） |
| 压缩输出方式默认 | 「每次询问」（可改：覆盖原图 / 另存副本，设置页修改） |

## 6. 验收标准（交付时逐条可观测验证）

| # | 验收动作 | 通过判据 |
|---|---------|---------|
| AC1 | 混合库（含 ARW/DNG/JPG/PNG/GIF/live 图/视频，≥1 万文件）首扫后，与文件管理器交叉核对 | 分类计数与总大小一致，误差 0 |
| AC2 | 打开「超限模板」操作 | ≤2 次点击；列表只含照片 ≥35MB 与视频 ≥100MB；万级库响应 ≤5 秒 |
| AC3 | 打开 A7C 实拍 ARW、小米实拍 DNG | 显示内嵌 JPEG 预览，可缩放查看 |
| AC4 | 打开小米动态照片 | 长按/点击可播放动态段；GIF 动态播放 |
| AC5 | 删除 → 回收站 → 恢复 → 彻底删除全链路 | 恢复后文件回到原路径且可被其他应用打开；无数据丢失；到期有通知 |
| AC6 | 视频播放 + 列表展示 | 播放流畅；大小与时长显示正确 |
| AC7 | 日常使用稳定性 | 个人使用期间无致命崩溃；出现即修复后才算验收通过 |
| AC8 | 模板管理页全部操作 | 新建/编辑/复制/删除/重命名/置顶/恢复默认全部可用；编辑数值后筛选结果立即生效 |
| AC9 | 统计中心·拍摄分析 | 焦段 6 档 + 未知组归组与抽样核对一致；机型分组正确；点图表下钻出对应列表；双维度切换正确 |
| AC10 | EXIF 信息面板 | ARW/DNG/JPG/HEIC 显示核心拍摄参数；无 EXIF 优雅降级；GPS 默认折叠、点击展开 |
| AC11 | **图片压缩全链路** | A7C JPG（38.2MB）按「小红书」模板压缩 → 输出宽 1080、≤1.5MB、无可见块状劣化；「覆盖」模式：原路径文件已替换且回收站内可找回原图；「另存」模式：原文件不动、新文件按规则落位；「记住方式」勾选后下次不再弹窗 |
| AC12 | **视频压缩与任务队列** | 1080p 视频按「抖音」模板转码 → 输出 1080×1920、码率符合模板、播放正常；批量转码后台串行执行、通知栏有进度、完成有反馈；转码期间 UI 可正常使用 |

## 7. 假设台账

| # | 假设 | 级别 | 证据/状态 | 若错会怎样 |
|---|------|------|----------|-----------|
| A1 | 小米动态照片为 JPEG 尾部嵌 MP4 单文件，可用 XMP 解析提取 | P0 | ✅ 已证实：小米官方 SDK 文档；开源项目逐字节实测（2024+ 走 GCamera MotionPhoto Container v1，末尾倒推 mp4_start） | live 播放不可用 → 兜底 ftail 扫描，仅显示静态帧 |
| A2 | ARW/DNG 内嵌 JPEG 预览可直接提取显示 | P0 | ✅ 已证实：TIFF 系结构内嵌预览为标准组成；PhotoSync/Photo Mate R3 先例 | RAW 显示占位图标；二期 LibRaw 兜底 |
| A3 | 一刻相册限制 = 照片 35MB、视频 100MB | P1 | ⚠️ 用户明确承接：视频 100MB 多方佐证；照片 35MB 以实际使用为准 | 模板数值可编辑，偏差仅改配置 |
| A4 | 个人 sideload + MANAGE_EXTERNAL_STORAGE 可行 | P1 | ✅ 已证实：无商店审核；小米设置提供授权入口 | 降级 READ_MEDIA_* + MediaStore 双轨（预留接口） |
| A5 | 文件库规模 ≤5 万级 | P1 | ⚠️ AI 代决：按 5 万设计性能目标 | 性能下降 → 分目录扫描策略 |
| A6 | 小米 RAW 输出为 .DNG 扩展名 | P2 | ⚠️ 常识推断（未实测） | 白名单可配置扩展名，添加即修复 |
| A7 | EXIF 35mm 等效焦距字段覆盖率足够（A7C 必写；小米一般写） | P1 | ⚠️ 用户明确承接（D9）：缺失归「未知」组 | 未知组偏高 → 二期系数接口兜底 |
| A8 | androidx.exifinterface 可读 ARW/DNG 全部核心 EXIF 字段 | P1 | ✅ 官方文档声明支持 ARW/DNG 读取，约 140 属性 | 个别字段缺 → 显示「—」不阻塞 |
| A9 | 平台尺寸数值可信（图片：多源一致；视频码率：经验值） | P1 | ✅/⚠️ 图片尺寸 3 个独立来源一致（小红书 1080×1440@3:4、抖音 1080×1920@9:16、微博 1080 方图、微信长边 1080 朋友圈策略）；视频码率无官方公开文档，按经验值内置 | 模板数值全部可编辑；实际使用后校准 |
| A10 | Media3 Transformer 在小米 15 Ultra（API 35）可正常硬件转码 | P1 | ⚠️ 官方 API，设备支持度高，但未真机实测 | M6 首日 spike 验证；失败则评估 ffmpegkit-maintained 分支（见 D15） |

## 8. 决策记录（含否决项）

| # | 决策 | 选了什么 | 否决了什么 | 为什么 |
|---|------|---------|-----------|--------|
| D1 | RAW 路线 | 一期嵌入预览 + 预留解码接口，二期 LibRaw | ① 一期完整解码；② 永远只做预览 | ① NDK 工作量与一期目标不成比例；② 二期编辑需真 RAW 数据 |
| D2 | 回收站 | 自建应用内回收站（隐藏目录 + 30 天保留） | 系统 createTrashRequest / 混合双轨 | 系统回收站不收录 ARW、保留期不可控；代价见 R4 |
| D3 | 相机导入 | 不做，只管理已有文件 | USB OTG / WiFi 直传 | 非核心痛点的大工作量模块 |
| D4 | UI 技术栈 | Kotlin + Jetpack Compose | XML View 体系 | 新项目生态成熟；声明式 UI 上手无障碍 |
| D5 | 存储权限 | MANAGE_EXTERNAL_STORAGE | SAF 逐目录授权 | 全库扫描体验；sideload 无审核障碍 |
| D6 | 数据源 | 自建 Room 索引为主 | 仅依赖 MediaStore | ARW 不进媒体库；筛选字段需自控 |
| D7 | live 图适配 | 小米格式为主 + GCamera 通用解析 + ftail 兜底 | 全厂商适配 | 唯一设备为小米；兜底保证不崩 |
| D8 | 超限筛选形态 | 模板系统 + 自定义区间 | 仅自定义 / 仅预设档位 | 一刻相册模板一键直达 + 保留任意值能力 |
| D9 | 焦段数据源 | 只读 EXIF 35mm 字段，缺失归未知；预留系数接口 | 机型系数表一步到位 | 诚实统计零维护；系数表易错 |
| D10 | 统计形态 | 图表仪表盘（自绘 Canvas）+ 点击下钻 | 纯列表 / 无下钻 | 统计即筛选入口；零第三方依赖 |
| D11 | 模板管理边界 | 完整 CRUD + 置顶 + 内置可编辑可恢复默认 | 内置锁定 / 仅数值编辑 | 模板是核心工作流载体 |
| D12 | EXIF GPS | 默认折叠，点击展开 | 直接展示 / 不显示 | 完整性与隐私平衡 |
| D13 | 文档定位 | 本文档 = AI 执行规格 | 面向人类说明文档 | 读者是 AI；约束绝对化 |
| D14 | **压缩输出方式** | **三态：每次询问（默认）/ 覆盖原图 / 另存副本；确认弹窗可勾选「记住此方式」；设置页可改默认** | 单一固定策略 | 用户明确指定；覆盖与另存各有适用场景，记住机制消除重复弹窗 |
| D15 | **视频压缩路线** | **Media3 Transformer（官方硬件转码）** | ① ffmpeg-kit（已于 2025-01 退役、二进制下架）；② ffmpegkit-maintained 社区分支（体积 +~25MB，二期机动评估）；③ 纯 MediaCodec 自研（工作量） | 与现有 Media3 栈零新增依赖；官方维护；硬件加速 |
| D16 | **图片压缩路线** | **自研管线（Luban 算法思想移植）** | 引 Luban 1.1.4 旧依赖（2016 年、绑 RxJava1） | 算法仅约 150 行；避免过时依赖；参数需按模板定制 |
| D17 | **RAW 压缩边界** | RAW 不参与压缩；提供「导出为 JPG」（一期基于内嵌最大预览 ~1616×1080 并明示，二期 LibRaw 后升级全分辨率） | RAW 参与压缩 / 完全无入口 | 有损压缩毁 RAW 数据价值；导出满足社交发布场景 |
| D18 | **模板体系** | 模板管理页两组：大小筛选模板 + 发布压缩模板，统一管理同一套置顶逻辑 | 平台模板固定不可编辑 / 混用同一规则引擎 | 用户确认；字段语义不同故分表分编辑器 |
| D19 | **模板排序** | **列表长按拖拽自由排序（sortIndex 随拖拽回写）；置顶（pinned）与顺序解耦——pinned 仅控制主页胶囊行/压缩弹窗快捷显示，不强制排最前** | ① pinned 强制置顶排序（与自由拖拽冲突）；② 仅上移/下移按钮（操作繁琐） | 用户明确要求拖拽排序；顺序即用户心智，快捷显示是独立语义 |

## 9. 证据链

1. **LibRaw 支持 ARW 及 Android 集成先例**：PhotoSync（Kotlin + NDK + LibRaw 0.21.4，ARW/SR2 等 20+ 格式）；Photo Mate R3 商业先例；libraw.org 官方文档。——支撑 D1、A2。
2. **ARW 内嵌预览结构**：TIFF 系容器标准预览条目（0x0201/0x0202），纯 Java 可解析。——支撑 D1、D17。
3. **小米动态照片格式**：小米官方 SDK 文档（JPEG+MP4 合成）；MotionPhoto2AppleLivePhoto 实测（GCamera MotionPhoto Container v1 + 末尾倒推）；XHS_Downloader_Android 真机验收记录。——支撑 A1、D7。
4. **系统回收站 API 局限**：createTrashRequest 仅作用于 MediaStore 条目，ARW 不适用。——支撑 D2、D6。
5. **一刻相册视频 100MB 上限**：多方独立来源一致；照片 35MB 按用户提供值。——支撑 A3。
6. **动态照片厂商碎片化**：三星 SEF / OPPO 三件套 / 华为 LIVE\_ / vivo 双文件互不兼容。——支撑 D7。
7. **AndroidX ExifInterface 官方 RAW 支持**：读取支持 JPEG/PNG/WebP/HEIC/DNG/ARW 等，约 140 属性。——支撑 D9、D12、A8。
8. **Luban 图片压缩算法**：Curzibn/Luban（Apache 2.0），仿微信朋友圈策略，实测 13MB→141KB（微信实测 147KB）；算法 = 降采样基准分辨率 + 质量 60 迭代 + 体积校验；Luban 2（Kotlin 重写）改进为 1440p 基准 + 自适应策略。——支撑 D16、§16.8 管线。
9. **ffmpeg-kit 退役与社区分支**：官方 2025-01-06 归档、2025-04-01 Maven Central 二进制移除；社区分支 ffmpegkit-maintained（dev.ffmpegkit-maintained:ffmpeg-kit-full，同 API 同 artifact，支持 SDK 35 + 16KB pages，周更新 CVE 追踪）持续维护。——支撑 D15。
10. **Media3 Transformer**：Jetpack Media3 官方转码 API，硬件加速，支持分辨率缩放效果与编码参数设置，Media3 官方 demo 含 transformer 示例。——支撑 D15。
11. **平台图片尺寸（2026，三源交叉）**：小红书配图 1080×1440（3:4，信息流面积最大）且单文件 ≤1.5MB 最佳、>3MB 被大幅压缩（cardcrafter FAQ）；抖音封面/图文 1080×1920（9:16）+ 上下 ~150px 安全区；微博单图/九宫格 1080×1080；微信朋友圈方形缩略图 1080×1080 最佳、公众号封面 900×383。——支撑 A9、§16.8 模板数值。

## 10. 剩余风险与开放问题

| # | 风险/问题 | 等级 | 应对 |
|---|----------|------|------|
| R1 | 小米 live 图 GainMap 段导致偏移计算错误 | 中 | 末尾倒推策略（先例已验证）；真机样本 M3 首日 spike |
| R2 | 个别 ARW 预览条目非标准，提取失败 | 低 | 占位图标 + 统计；二期 LibRaw 解决 |
| R3 | 澎湃 OS 4「所有文件访问」授权入口变动 | 低 | 预留 MediaStoreReader 双轨接口 |
| R4 | 自建回收站文件移出后系统相册不可见 | 已知代价 | 个人清理场景可接受；回收站有完整列表与恢复入口 |
| R5 | 一刻相册照片 35MB 数值与官方实际不符 | 低 | 模板可编辑 |
| R6 | 5 万+ 文件首扫耗时（叠加 EXIF 提取） | 中 | 后台 WorkManager + 进度 UI + 头段读取 + 失败静默 |
| R7 | renameTo 跨卷失败（SD 卡文件） | 低 | 回收站固定主存储同卷；SD 卡文件走系统删除确认 |
| R8 | 手机侧 EXIF 35mm 字段覆盖率未实测 | 低 | 未知组诚实显示 + 接口预留 |
| R9 | Media3 Transformer 真机兼容性未实测 | 低 | M6 首日 spike（单文件转码验证）；异常时核对小米编码器列表；仍失败评估 D15 备选 |
| R10 | 视频批量转码耗时与发热 | 中 | WorkManager 串行队列 + 前台通知进度 + 预估时长；UI 不阻塞 |
| R11 | 覆盖模式误操作风险 | 低 | 覆盖模式实现 = 原图进回收站（30 天可找回），见 §16.8 |
| R12 | 平台规格变动（官方调整尺寸/限制） | 低 | 模板数值全部可编辑（A9）；证据链 #10 附来源 |
| 开放 | 二期编辑/LUT 选型（AGSL vs OpenGL ES 3D LUT vs GPUImage） | — | 一期收尾出预研清单 |

## 11. 确凿度评分（v1.2 重判，8/8）

| # | 项目 | 判定 | 依据 |
|---|------|------|------|
| 1 | 目标可量化 | ✓ | 北极星（筛选→压缩闭环）+ 基线 + 目标值（≤2 击/≤5s/单张 ≤3s/后台队列），§2 |
| 2 | 范围有边界 | ✓ | 一期做 15 项、不做 ≥5 项（导入/编辑 LUT/云同步/上架/平台直传/GIF 压缩/无损重编码），§4 |
| 3 | 用户与场景具体 | ✓ | 唯一用户 + 六大触发场景，§3 |
| 4 | 约束已量化 | ✓ | 设备/人力/发布形态/技术栈/压缩实现路线/规模/保留期/模板数值/输出方式默认值，§5 |
| 5 | 成功标准可验证 | ✓ | AC1–AC12 逐条可观测动作，§6 |
| 6 | 关键假设已验证 | ✓ | P0 两项实证；P1 全部用户承接、AI 代决或证据支撑（A3/A5/A6/A7/A9/A10），§7 |
| 7 | 反例已排除 | ✓ | 18 条决策含明确否决项（D1–D18） |
| 8 | 用户明确签字 | ✓ | v1.2 四项变更（含 Q1 用户自定义方案）均获用户逐条确认 |

> 运行配置：宽松模式 + Markdown 产物（首轮默认，已沿用）。

## 12. 推荐技能组合

| 技能 | 用途 |
|------|------|
| tencent-docs（已可用） | 方案书导入腾讯文档在线协作/批注 |
| xiaoxu-plus（已用） | 本需求确凿化流程 |
| 后续开发 | 安卓编码由 WorkBuddy 直接完成；二期调研用 domain_search |

---

# 技术方案

## 13. 总体架构

单模块 + 分层分包：

```
app/src/main/java/com/chenxiao/myphoto/
├── MyPhotoApp.kt                 # Application，Hilt 入口
├── MainActivity.kt               # 单 Activity + Compose Navigation
├── data/
│   ├── scanner/                  # MediaScanner（全库扫描 + 增量刷新 + live 检测 + EXIF 统计字段提取）
│   ├── db/                       # Room：MediaDao / SizeTemplateDao / CompressTemplateDao / TrashDao
│   ├── repository/               # Media / Trash / SizeTemplate / CompressTemplate / Stats Repository
│   └── settings/                 # DataStore：扫描目录、保留期、压缩输出方式与另存目录
├── media/
│   ├── preview/                  # 缩略图管线（Coil + 自定义 Keyer）
│   ├── raw/                      # RawPreviewExtractor（TIFF 系嵌入预览，纯 Kotlin）
│   ├── exif/                     # ExifReader（统计字段快速提取 + 详情页全量读取 + 方向回写）
│   ├── live/                     # MotionPhotoParser（四级识别）
│   ├── video/                    # Media3 播放器封装 + Retriever
│   └── compress/                 # ImageCompressor（图片管线）+ VideoTranscoder（Transformer 封装）+ ExportJpg（RAW 导出）
├── ui/
│   ├── gallery/                  # 网格主页
│   ├── filter/                   # 筛选器
│   ├── templates/                # 模板管理页（两组：大小筛选 | 发布压缩）+ 两个编辑器
│   ├── detail/                   # 详情页 + EXIF 面板
│   ├── stats/                    # 统计中心
│   ├── tasks/                    # 压缩任务中心（队列/进度/重试）
│   ├── trash/                    # 回收站页
│   └── settings/                 # 设置页（含压缩输出方式默认）
└── worker/                       # ScanWorker / TrashRetentionWorker / CompressWorker（串行队列）
```

**数据流**：ScanWorker 扫描（含 EXIF 提取）→ Room → Repository Flow → Compose UI；筛选 = SQL + Paging 3；统计 = GROUP BY 聚合；压缩 = CompressWorker 串行队列（WorkManager，前台通知）→ 按输出方式落盘 → 更新索引。

## 14. 技术选型

| 层 | 选型 | 理由 |
|----|------|------|
| 语言/UI | Kotlin 2.x + Jetpack Compose + Material 3 | D4 |
| 依赖注入 | Hilt | 标配 |
| 本地库 | Room 2.7+ | 自建索引 + 两张模板表 + 聚合（D6/D11/D18） |
| 图片加载 | Coil 3（含 GIF） | GIF 动图；自定义 Keyer 复用嵌入预览 |
| EXIF 解析 | androidx.exifinterface | 官方支持 ARW/DNG/HEIC 读取与 XMP（证据链 7） |
| 视频播放 | Media3 / ExoPlayer | 官方推荐 |
| **视频转码** | **Media3 Transformer** | 官方硬件转码 API；分辨率缩放 + 编码参数；零新增依赖（D15，证据链 10） |
| **图片压缩** | **自研 ImageCompressor（BitmapFactory + Bitmap.compress）** | Luban 算法思想；无新依赖（D16，证据链 8） |
| 分页 | Paging 3 Compose | 5 万级网格 |
| 图表 | Compose Canvas 自绘 | 零第三方依赖（D10） |
| **拖拽排序** | **sh.calvin.reorderable（Compose，MIT）** | LazyColumn 拖拽排序的标准方案，轻量专注（D19） |
| 设置 | DataStore Preferences | 扫描目录/保留期/压缩输出方式/另存目录 |
| 后台任务 | WorkManager | 首扫、增量、回收站到期、**压缩串行队列** |
| RAW 预览 | 自写 TIFF 解析（~200 行） | 无 NDK（D1） |
| 二期候选 | LibRaw（NDK）· AGSL/OpenGL LUT · GPUImage · ffmpegkit-maintained（x265 CRF 档） | 仅预研记录 |

## 15. 数据模型（Room，一次建齐）

```kotlin
@Entity(tableName = "media_items")
data class MediaItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val path: String, val parentDir: String, val fileName: String, val ext: String,
    val category: String,             // PHOTO | RAW | LIVE_PHOTO | VIDEO | OTHER
    val sizeBytes: Long,
    val width: Int, val height: Int,
    val durationMs: Long,
    val dateTaken: Long, val dateModified: Long,
    // live 图
    val isLive: Boolean = false,
    val liveVideoOffset: Long = 0, val liveVideoLength: Long = 0,
    val liveFormat: String? = null,   // GCAMERA_CONTAINER | MICROVIDEO | SEF | FTAIL
    // EXIF 统计字段
    val cameraMake: String? = null, val cameraModel: String? = null,
    val lensModel: String? = null,
    val focalLen35mm: Int? = null,
    val focalBand: String? = null,    // ULTRA_WIDE|WIDE|STANDARD|MID_TELE|TELE|SUPER_TELE|UNKNOWN
    val aperture: Double? = null, val shutterSpeed: String? = null, val iso: Int? = null,
    // 回收站
    val trashed: Boolean = false, val trashedAt: Long? = null, val originalPath: String? = null
)
// 索引：path UNIQUE、(category, sizeBytes)、(trashed, dateTaken)、ext、parentDir、
//       focalBand、cameraModel、dateTaken
```

```kotlin
@Entity(tableName = "size_templates")
data class SizeTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val rulesJson: String,            // List<SizeRule> JSON
    val isBuiltin: Boolean = false, val pinned: Boolean = false, val sortIndex: Int = 0
)
data class SizeRule(val category: String, val op: String, val minMb: Long, val maxMb: Long)
// 内置 seed：一刻相册超限（照片/RAW/live ≥35MB；视频 ≥100MB），pinned=true
```

```kotlin
@Entity(tableName = "compress_templates")
data class CompressTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val platform: String,             // XHS | DOUYIN | WECHAT | WEIBO | GENERAL | CUSTOM
    // 照片参数
    val photoFormat: String,          // JPEG | WEBP
    val jpegQuality: Int,             // 40–95
    val targetWidth: Int,             // 0 = 不限制
    val targetHeight: Int,            // 0 = 不限制（SCALE 模式下按比例适配非零边）
    val fitMode: String,              // SCALE（保比例缩放，默认）| CROP（中心裁剪到目标比例）
    val targetSizeKb: Int,            // 0 = 不做体积迭代；>0 = 超限降质迭代目标
    // 视频参数
    val videoWidth: Int,              // 0 = 不转码视频
    val videoHeight: Int,
    val videoBitrateMbps: Int,
    val videoKeepAudio: Boolean = true,
    // 通用
    val isBuiltin: Boolean = false, val pinned: Boolean = false, val sortIndex: Int = 0
)
```

**压缩模板内置 seed（5 个，全部可编辑；数值来源证据链 #11，码率为经验值 A9）**：

| seed | 照片 | 视频 |
|------|------|------|
| 小红书 | 宽 1080 · SCALE · JPEG q85 · 目标 ≤1500KB | 1080×1920 · 8Mbps |
| 抖音 | 1080×1920 · SCALE · JPEG q85 | 1080×1920 · 10Mbps |
| 微信朋友圈 | 长边 1080 · SCALE · JPEG q65（朋友圈策略） | 1080 宽 · 6Mbps |
| 微博 | 宽 1080 · SCALE · JPEG q85 | 1080p · 8Mbps |
| 通用保画质 | 不缩分辨率 · JPEG q88 · 不迭代 | 1080p · 12Mbps |

超限模板查询示例：

```sql
SELECT * FROM media_items
WHERE trashed = 0
  AND ( (category IN ('PHOTO','RAW','LIVE_PHOTO') AND sizeBytes >= 36700160)
     OR (category = 'VIDEO' AND sizeBytes >= 104857600) )
ORDER BY sizeBytes DESC
```

统计聚合示例（焦段）：

```sql
SELECT COALESCE(focalBand,'UNKNOWN') AS band, COUNT(*) AS cnt, SUM(sizeBytes) AS totalBytes
FROM media_items
WHERE trashed = 0 AND category IN ('PHOTO','RAW','LIVE_PHOTO')
GROUP BY band
```

## 16. 核心技术方案

### 16.1 全库扫描与索引

- 权限：MANAGE_EXTERNAL_STORAGE（设置页引导 + 状态自检）。
- 默认扫描目录：`/storage/emulated/0/DCIM`、`Pictures`、`Download`，可增删。
- 首扫 WorkManager 后台 `Files.walkFileTree`；增量比对 `dateModified + sizeBytes`。
- live 检测与 EXIF 统计字段提取扫描时一并完成（只对 JPEG/HEIC/RAW；只读头段；失败留 null 不重试）。
- 扫描期间 UI 可用，完成后 Swap。

### 16.2 RAW 嵌入预览提取

- TIFF 系（ARW/DNG）→ IFD0/SubIFD 预览条目 → 最大预览字节段 → Coil 显示。
- 自写解析 ~200 行 Kotlin；metadata-extractor 兜底校验；无 NDK。
- 预览缓存：LruCache + cache 目录，Key = `path + dateModified`。
- 白名单默认：`jpg jpeg png gif webp heic heif bmp dng arw srw mp4 mov mkv 3gp webm`（可编辑）。

### 16.3 live 图识别与播放（小米格式）

四级识别（扫描期，命中即停）：
1. XMP `GCamera:MotionPhoto="1"` + `Container:Directory` → Item:Length，`mp4_start = fileSize - videoLength`；
2. XMP `GCamera:MicroVideo:Offset` → 直接偏移；
3. 三星 SEF 尾标探测（SEFH/SEFT）；
4. 兜底：`FFD9` 后扫描 `ftyp` box。

播放：按 offset/length 提取 MP4 → Media3 ExoPlayer；列表角标 LIVE。

### 16.4 大小筛选与模板管理

- 查询走 `(category, sizeBytes)` 索引 + Paging 3；结果页显示大小，可按大小排序。
- 自定义面板：类别 × 大于/小于/介于 × MB；格式 chips、日期段、焦段维度同面板。
- **模板管理页两组（D18）**：页内顶 Tab「大小筛选 | 发布压缩」；两组列表均支持**长按拖拽排序**（sh.calvin.reorderable，拖拽中卡片浮起 + 让位动画，松手批量回写 sortIndex）；pinned 与顺序解耦（D19）；主页胶囊行/压缩弹窗快捷 chips 按 sortIndex 显示两组 pinned 模板（前缀图标区分类型）。
- 大小模板：内置 seed「一刻相册超限」可编辑可删，「恢复默认」重建 seed（覆盖前确认弹窗），重建的 seed sortIndex 置于列表末位。

### 16.5 自建回收站

- 目录：`/storage/emulated/0/Android/media/<包名>/trash/`（同卷 rename 原子）。
- 删除 = rename(trash) + DB 标记；恢复 = rename 回原路径（占用则加 `(恢复)` 后缀）；彻底删除 = File.delete + 删行。
- 保留期 30 天（可配 7/30/90/永久）；TrashRetentionWorker 每日检查，到期前 3 天通知。
- 已知代价（R4）：进站文件系统相册不可见。

### 16.6 视频支持

- Media3 ExoPlayer 播放；Retriever 取缩略图 + 时长入索引；大小筛选对 VIDEO 生效。

### 16.7 EXIF 与统计中心

- ExifReader：扫描期快提 9 个统计字段；详情页全量实时读；无 EXIF 优雅降级。
- 焦段分档表：ULTRA_WIDE <16 / WIDE 16–24 / STANDARD 24–35 / MID_TELE 35–70 / TELE 70–200 / SUPER_TELE >200 / UNKNOWN（EXIF 缺失）。
- `FocalFallback` 接口预留（一期空实现）。
- 统计中心：Tab1 空间占用（类别/文件夹 + 占比条 + 下钻）；Tab2 拍摄分析（焦段柱状图 7 组、机型环形图 Top5+其他、数量/空间双维度、点击下钻）；Canvas 自绘；聚合走索引，5 万级 ≤5 秒。

### 16.8 压缩引擎与发布模板（v1.2 新增）

**输出方式机制（D14，用户指定）**：
- 执行前 ConfirmDialog：三选一「覆盖原图 | 另存副本 |（取消）」+ 勾选框「记住此方式，不再提醒」。
  - 勾选记住 → 写入 DataStore，此后不再弹窗，直接按记住的方式执行；
  - 不勾选 → 每次执行都弹窗询问；
  - 设置页「压缩」组随时改默认方式（每次询问 / 覆盖原图 / 另存副本）与另存目录。
- **覆盖原图实现（可逆设计）**：新文件写临时路径 → 原文件 rename 移入自建回收站（trashed=1，originalPath 记原路径）→ 新文件 rename 回原路径 → 索引行更新（新 sizeBytes/width/height/dateModified）。效果：原路径永远有文件，30 天内可从回收站找回压前原图。
- **另存副本实现**：原文件不动；新文件默认落原目录、文件名加 `_compressed` 后缀（如 `DSC04127_compressed.jpg`）；设置页可改为统一输出目录（默认 `/storage/emulated/0/Pictures/MyPhoto_压缩输出/`）；新文件入索引。

**图片管线 ImageCompressor（D16，自研 Luban 式，纯 Kotlin 无 NDK）**：
1. `BitmapFactory.Options.inSampleSize` 解码至不超过目标分辨率 2 倍（省内存）；
2. 精确缩放：`fitMode=SCALE` 按比例适配 targetWidth/targetHeight（单边为 0 时按另一边等比）；`fitMode=CROP` 中心裁剪至目标比例（默认 SCALE，不改变构图）；
3. `Bitmap.compress(FORMAT, quality)`：JPEG 或有损 WebP；
4. 体积迭代（`targetSizeKb > 0`）：超限则 quality −10 重试（下限 40），仍超则宽高 ×0.9 循环，最多 6 轮；
5. EXIF 方向保留（orientation 回写输出文件）；dateTaken 继承原图。

**RAW「导出为 JPG」（D17）**：RawPreviewExtractor 取最大嵌入预览 → JPEG q90 输出；导出前弹窗明示输出分辨率（约 1616×1080，硬编码此说明文案）；二期 LibRaw 后自动升级全分辨率。

**视频转码 VideoTranscoder（D15，Media3 Transformer）**：
- `TransformationRequest` + 分辨率缩放 effect（Presentation/ScaleToFit）+ 编码参数（视频码率/H.264、音频保留/码率）；
- 输出 MP4（H.264 + AAC，兼容性优先）；帧率保持原视频；
- 转码到 cache 临时文件 → 按输出方式落盘（同图片）→ 更新索引（sizeBytes/分辨率更新，durationMs 不变）。

**压缩任务队列 CompressWorker**：
- WorkManager 唯一长时任务串行执行（逐文件），前台通知「正在压缩 3/20 · DSC04127.ARW → 已完成 12」；
- 批量任务确认弹窗展示预估总时长（视频按码率估算，图片按经验常数）；
- 失败单文件记录原因，队列继续；任务中心可重试失败项；
- 完成 → Snackbar（前台）/ 通知（后台）+ 任务中心结果列表（原大小 → 新大小 → 节省量）。

**压缩入口（两处）**：① P3 结果页 / P1 网格批量栏「压缩」按钮（批量）；② P5 详情页 more 菜单「压缩…」（单张）。筛选面板不加入口，避免过载。

## 17. 分期路线图（业余节奏，只排顺序不排日期）

| 里程碑 | 内容 | 产出判据 |
|--------|------|---------|
| **M1 骨架** | 工程初始化、权限流、扫描器 + 首扫进度、日期分组网格、基础大图查看、**数据模型一次建齐（全部表与索引）** | AC1 |
| **M2 核心筛选 + 模板管理** | 大小筛选引擎、格式/日期筛选、批量选择、模板管理页（两组框架，发布组占位）+ 主页胶囊 | AC2、AC8 |
| **M3 格式补全 + EXIF** | RawPreviewExtractor、live 识别 + 播放、视频播放、扫描期 EXIF 提取、详情页 EXIF 面板 | AC3、AC4、AC6、AC10 |
| **M4 回收站** | 删除/恢复/彻底删除、保留期 Worker + 通知 | AC5 |
| **M5 统计中心** | 空间占用 + 拍摄分析 + 下钻 + 焦段筛选维度 | AC9 |
| **M6 压缩与发布模板** | **Transformer spike（R9 首日验证）→ 图片管线 → 输出方式三态 + 记住机制 → 发布模板编辑器 → 视频转码队列 + 任务中心 → RAW 导出 JPG** | AC11、AC12 |
| **M7 打磨验收** | 性能调优（含压缩队列）、设置页完整、AC7 稳定性观察、全部 AC 终验 | 全部 AC 通过 |
| **二期** | 编辑基础（AGSL）→ LUT（.cube）→ LibRaw 显影（导出 JPG 升级全分辨率）→ 机动：ffmpegkit-maintained x265 CRF 档、机型系数表 | 二期独立方案书 |

## 18. 风险应对索引

见 §10。里程碑对应动作：R1/R2 → M3 首日 spike；R6 → M1 后台扫规避；R7 → M4 卷判断；R8 → M3 后观察；**R9 → M6 首日 Transformer spike**；R10 → M6 队列串行 + 通知；R11 → 覆盖模式进回收站兜底（§16.8）。

---

*本文档由小需 Plus 需求确凿化流程产出（v1.2），为 M1 开工的唯一依据；修改需求请先改此文档再动代码。*
