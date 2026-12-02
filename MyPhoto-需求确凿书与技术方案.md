# MyPhoto · 需求确凿书与技术方案书

> 版本：v1.3（v1.0 2026-12-01 初始 → v1.1 同日增量 → v1.2 同日压缩模块 → v1.3 2026-12-02 元数据净化）
> v1.3 变更：① 新增元数据净化功能（M7，以 ZenConverter「删敏感保显示」为范本，保留标准 EXIF 拍摄参数、去除其余全部元数据）② 原 M7 打磨验收顺延为 M8 ③ AC 扩至 AC13 ④ 决策日志扩至 D20 ⑤ 二期机动项增加 metadata-extractor MakerNotes 显示与 libexiv2 全量读写
> 目标设备：小米 15 Ultra（澎湃 OS 4）· 唯一用户：本人 · 个人 sideload APK，不上架

## 文档定位与 AI 执行约定

**本文档是 AI 开发代理的实现规格（spec），读者是执行编码的 AI，不是人类说明文档。**
**执行入口：《MyPhoto-AI开发任务书》（任务卡 + 硬约束速查 + 进度台账）——任何开发会话从该文件开始，本文件提供需求与架构依据。**

执行约定（硬规则）：
1. 按 §17 里程碑顺序实现，每个里程碑完成时对照 §6 验收标准自检后再进入下一个。
2. §5 技术栈与 §8 决策记录为硬约束：不得引入未列依赖、不得推翻已否决方案；确需变更，先改本文档再改代码。
3. §15 数据模型一次建齐（含 EXIF 统计列与两张模板表），避免后续 Room 迁移。
4. 术语与枚举以 §16 定义为准（category 枚举、焦段分档表、live 识别四级策略、压缩输出三态、净化保留/去除清单）。
5. 所有「AI 代决」项均已获用户确认（宽松模式），视同用户决策。

---

## 0. 一句话需求陈述

为唯一用户（我自己：小米 15 Ultra + Sony A7C）打造的个人安卓相册管理工具——全格式筛选查看（JPG/PNG/GIF/HEIC/ARW/DNG/live 图/视频）、完整模板管理的大小筛选（内置一刻相册超限模板）、压缩引擎与发布压缩模板、**元数据净化（保留标准 EXIF 拍摄参数，去除第三方软件写入的 XMP/IPTC/MakerNotes/C2PA 等全部敏感元数据，M7）**、统计中心（空间占用 + 焦段/机型拍摄分析）、EXIF 查看面板、自建回收站安全删除；一期嵌入预览快速闭环，预留接口给二期「编辑 + LUT + RAW 显影」。

## 1. 问题定义

**角色**：我自己（摄影爱好者 + 服务端研发）。
**场景**：相机（A7C）与手机拍摄的照片视频存于手机后：① 上传前选图筛选 → ② 超限/平台规格压缩 → ③ **净化第三方软件注入的敏感元数据** → ④ 初步编辑调参 → ⑤ 套 LUT/滤镜 → ⑥ 发布到社交平台 / 备份到一刻相册；期间还要回顾拍摄参数、分析拍摄焦段习惯。
**阻碍**：
- 现有相册管理软件均不满足需求：不支持按文件大小筛选（无可管理的筛选模板）；RAW（ARW/DNG）管理与查看能力弱；无焦段/机型维度的拍摄统计；EXIF 查看体验差；压缩需另开工具且平台规格各异；**部分软件会在处理过的图片里写入超出标准 EXIF 的私有元数据（XMP 编辑历史、IPTC、MakerNotes、C2PA 内容凭证、AI 标记等），分享时随图外泄，且现成工具做不到「只留标准拍摄参数、其余全删」**；回收站不可控。
**后果**：备份/发布前的高频重复劳动；元数据隐私外泄风险（设备指纹、软件指纹、编辑历史）；拍摄习惯无数据可看。
**现行替代方案**：系统相册 + 文件管理器逐张查大小 + 独立压缩 App + 在线元数据清除工具（上传第三方服务器，隐私与数据主权差）。均不够用，故自建。

## 2. 目标与指标

| 项 | 内容 |
|---|---|
| 北极星场景 | 「一键筛出全部不满足一刻相册限制的文件 → 一键按模板压缩完成 →（可选）净化后发布」 |
| 基线（现状） | 文件管理器逐个查大小 + 独立压缩 App + 在线清洗工具逐张上传：万级库需数小时且隐私无保障 |
| 目标值 | ≤2 击出完整超限列表；万级库筛选响应 ≤5 秒；单张图片压缩 ≤3 秒（1080p 目标档）；单张净化 ≤1 秒（JPEG 段级重写，无重编码）；视频转码走后台队列不阻塞 UI |
| 性能约束 | 5 万文件量级网格浏览、筛选与统计聚合流畅可用（AI 代决规模假设，见 §7-A5） |
| 方向 | 个人工具，无增长指标；以 §6 验收标准全部通过为「做成」 |

## 3. 用户与场景

- **主角色**：仅本人。明确不服务任何他人（不上架、不发布、无多用户）。
- **设备**：小米 15 Ultra（澎湃 OS 4，Android 15+ 底座）；相机 Sony A7C 一代（产出 ARW RAW + JPG 双格式文件）。
- **触发场景 1（高频）**：一批照片视频导入手机 → 打开「超限模板」→ 超限文件一键压缩 → 其余直接备份一刻相册。
- **触发场景 2（高频）**：拍摄日选片 → 按格式 + 日期筛选 → 浏览对比 → 删除废片进回收站。
- **触发场景 3**：打开统计中心 → 看焦段分布与机型占比 → 点「长焦」下钻查看列表。
- **触发场景 4**：详情页查看 EXIF。
- **触发场景 5**：发小红书前 → 选中图 → 选「小红书」发布模板 → 批量压缩出规格图 → 发布。
- **触发场景 6（新增）**：编辑软件处理过的图要外发 → 批量/单张「元数据净化」→ 只留标准拍摄参数，XMP/IPTC/MakerNotes/C2PA 等全消失 → 放心发布。
- **触发场景 7（二期）**：对选中的图做初步编辑（PS 式调参）→ 套 LUT → 导出。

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
| 14 | 压缩引擎 | 图片压缩（自研 Luban 式管线）与视频转码（Media3 Transformer 后台队列）；输出方式三态（每次询问/覆盖/另存，可记住默认，设置页可改）；RAW 不参与压缩，提供「导出为 JPG」 |
| 15 | 发布压缩模板 | 模板管理页两组：大小筛选模板 + 发布压缩模板（内置 5 seed 全部可编辑；分辨率/格式/质量/目标体积/码率完整）；两组均支持拖拽排序 |
| 16 | **元数据净化（M7 新增）** | 保留标准 EXIF 拍摄参数白名单，**去除其余全部元数据**：独立 XMP、IPTC/Photoshop(APP13)、MakerNotes、C2PA/JUMBF(APP11)、COM 注释、非拍摄 EXIF 字段；开关项：GPS（默认去除）、内嵌缩略图（默认去除）；固定保留 ICC 色彩配置与 Orientation（显示正确性）；**live 图分支**：保留 GCamera XMP 与尾部 MP4，净化后仍可播放；范围 = JPEG/PNG/WebP，**RAW 与 HEIC 排除**；输出方式复用三态机制；净化后自动重读验证 |

### 一期明确不做（≥2 项，与目标不冲突）

1. **不做相机导入**（USB OTG / WiFi 直传均不做）。
2. **不做编辑与 LUT**——二期立项（架构预留入口与接口）。
3. 不做云同步/云备份、不做多用户与账号体系、不上架应用商店、不做 iOS。
4. 模板不做导入/导出与云同步；机型系数换算表一期不实现（仅预留接口）。
5. 压缩不做「平台直传发布」；不做 GIF 压缩；不做无损重编码优化。
6. 净化不做：RAW/DNG/HEIC 净化（§16.9 范围界定）；「完全匿名」类承诺（平台标签可能来自像素水印或自申报，功能文案只承诺「移除清单内段落」）；元数据伪造/投毒（仅清除，不做 ZenConverter 的伪造功能）。

### 二期范围（立项后细化）

初步编辑（裁剪/曝光/对比度/色彩，PS 式工具集）→ LUT/滤镜（.cube 套用）→ LibRaw RAW 显影（ARW 全分辨率解码，升级「导出 JPG」为全分辨率）→（机动）ffmpegkit-maintained x265 CRF 高压缩率视频档 →（机动）**metadata-extractor MakerNotes 显示**（Sony 对焦距离/快门数/防抖等私有字段，纯 Java，依赖已在白名单）→（机动）**libexiv2 NDK 全量元数据读写**（与 LibRaw 同批引入摊薄成本）。

## 5. 约束（全部量化）

| 维度 | 约束 |
|------|------|
| 设备 | 小米 15 Ultra，澎湃 OS 4（Android 15+，API 35+），仅此一台真机 |
| 人力/时间 | 1 人，业余时间开发，不设死线；里程碑只排顺序不排日期 |
| 发布形态 | 个人 sideload APK；MANAGE_EXTERNAL_STORAGE 手动授权；无商店审核 |
| 技术栈 | Kotlin + Jetpack Compose（Material 3）+ Room + Media3（含 Transformer）+ Coil + Paging 3 + Hilt + WorkManager + androidx.exifinterface + sh.calvin.reorderable |
| 图表实现 | Compose Canvas 自绘，不引第三方图表库 |
| 图片压缩实现 | 自研管线（Luban 算法思想移植，Apache 2.0），不引 Luban 旧库依赖 |
| **净化实现** | **JPEG 段级裁剪 + EXIF APP1 白名单重建（自研，无重编码无新依赖）；PNG chunk 裁剪；WebP RIFF chunk 裁剪；不引 Commons Imaging/exiv2（二期机动）** |
| 数据规模 | 按 ≥5 万文件库可用设计（AI 代决，见 §7-A5） |
| 回收站保留期 | 30 天（可配置） |
| 超限模板默认值 | 照片 ≥35MB、视频 ≥100MB（数值可编辑） |
| 压缩输出方式默认 | 「每次询问」（可改：覆盖原图 / 另存副本，设置页修改）——净化复用同一机制 |
| 净化开关默认 | GPS = 去除；内嵌缩略图 = 去除（隐私优先，AI 代决，弹窗可改） |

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
| AC8 | 模板管理页全部操作 | 新建/编辑/复制/删除/重命名/置顶/拖拽排序/恢复默认全部可用；编辑数值后筛选结果立即生效 |
| AC9 | 统计中心·拍摄分析 | 焦段 6 档 + 未知组归组与抽样核对一致；机型分组正确；点图表下钻出对应列表；双维度切换正确 |
| AC10 | EXIF 信息面板 | ARW/DNG/JPG/HEIC 显示核心拍摄参数；无 EXIF 优雅降级；GPS 默认折叠、点击展开 |
| AC11 | 图片压缩全链路 | A7C JPG（38.2MB）按「小红书」模板压缩 → 宽 1080、≤1.5MB、无可见劣化；覆盖/另存两模式行为正确；记住方式后不再弹窗 |
| AC12 | 视频压缩与任务队列 | 1080p 视频按「抖音」模板转码 → 分辨率/码率符合模板、播放正常；批量后台串行 + 通知进度；UI 不阻塞 |
| AC13 | **元数据净化全链路** | 用含 XMP/IPTC/MakerNotes/C2PA(APP11)/COM/缩略图/GPS 的污染样本：净化后经 metadata-extractor + AndroidX 双重重读断言——非白名单段与字段全部消失、标准拍摄参数与 Orientation 保留、ICC 保留（显示不偏色不横置）；live 样本净化后动态段仍可播放；输出三态行为同 AC11；像素零改动（与原图逐字节比对像素段） |

## 7. 假设台账

| # | 假设 | 级别 | 证据/状态 | 若错会怎样 |
|---|------|------|----------|-----------|
| A1 | 小米动态照片为 JPEG 尾部嵌 MP4 单文件，可用 XMP 解析提取 | P0 | ✅ 已证实：小米官方 SDK 文档；开源项目逐字节实测（2024+ 走 GCamera MotionPhoto Container v1，末尾倒推 mp4_start）；**M3 真机 spike 7/7 通过** | live 播放不可用 → 兜底 ftail 扫描 |
| A2 | ARW/DNG 内嵌 JPEG 预览可直接提取显示 | P0 | ✅ 已证实 + **M3 真机 spike 2/2 通过**（A7C ARW 1616×1080） | RAW 显示占位图标；二期 LibRaw 兜底 |
| A3 | 一刻相册限制 = 照片 35MB、视频 100MB | P1 | ⚠️ 用户明确承接 | 模板数值可编辑 |
| A4 | 个人 sideload + MANAGE_EXTERNAL_STORAGE 可行 | P1 | ✅ 已证实（M1 真机通过） | 降级 READ_MEDIA_* 双轨（预留接口） |
| A5 | 文件库规模 ≤5 万级 | P1 | ⚠️ AI 代决 | 性能下降 → 分目录扫描 |
| A6 | 小米 RAW 输出为 .DNG 扩展名 | P2 | ⚠️ 常识推断 | 白名单可配置 |
| A7 | EXIF 35mm 等效焦距字段覆盖率足够 | P1 | ⚠️ 用户承接（D9）：缺失归「未知」组 | 二期系数接口兜底 |
| A8 | androidx.exifinterface 可读 ARW/DNG 核心 EXIF | P1 | ✅ 官方文档 + M3 真机通过 | 字段缺 → 显示「—」 |
| A9 | 平台尺寸数值可信（图片多源一致；视频码率经验值） | P1 | ✅/⚠️ 模板全部可编辑兜底 | 实际使用后校准 |
| A10 | Media3 Transformer 在小米 15 Ultra 可正常硬件转码 | P1 | ⚠️ M6-T0 Gate 卡验证 | 评估 ffmpegkit-maintained 备选（D15） |
| A11 | **段级裁剪 + APP1 白名单重建后，产出文件可被主流解码器正常显示（含小米相册/微信/平台）** | P1 | ⚠️ 依据：JPEG 规范（解码仅需 DQT/SOF/DHT/SOS 像素段）；开源先例（ZenConverter/MetaPurge/EXIF Remove 均为段级无损方案且上架 F-Droid/Play 多年）；AC13 含重读验证 + 真机抽验 | 个别读取器兼容问题 → 保留清单扩容（如保留 APP14 Adobe）；极小概率全量回退重编码路线 |

## 8. 决策记录（含否决项）

| # | 决策 | 选了什么 | 否决了什么 | 为什么 |
|---|------|---------|-----------|--------|
| D1 | RAW 路线 | 一期嵌入预览 + 预留解码接口，二期 LibRaw | ① 一期完整解码；② 永远只做预览 | NDK 工作量与一期不成比例；二期编辑需真 RAW |
| D2 | 回收站 | 自建应用内回收站（30 天保留） | 系统 createTrashRequest / 混合双轨 | 系统不收录 ARW、保留期不可控 |
| D3 | 相机导入 | 不做 | USB OTG / WiFi 直传 | 非核心痛点的大工作量 |
| D4 | UI 技术栈 | Kotlin + Jetpack Compose | XML View 体系 | 新项目生态成熟 |
| D5 | 存储权限 | MANAGE_EXTERNAL_STORAGE | SAF 逐目录 | 全库扫描体验；sideload 无审核 |
| D6 | 数据源 | 自建 Room 索引为主 | 仅 MediaStore | ARW 不进媒体库；筛选字段自控 |
| D7 | live 图适配 | 小米格式为主 + GCamera 通用 + ftail 兜底 | 全厂商适配 | 唯一设备为小米 |
| D8 | 超限筛选形态 | 模板系统 + 自定义区间 | 仅自定义 / 仅预设 | 一键直达 + 任意值能力 |
| D9 | 焦段数据源 | 只读 EXIF 35mm 字段 + 未知组；预留系数接口 | 机型系数表 | 诚实统计零维护 |
| D10 | 统计形态 | 自绘 Canvas 图表 + 点击下钻 | 纯列表 / 无下钻 | 统计即筛选入口；零依赖 |
| D11 | 模板管理边界 | 完整 CRUD + 置顶 + 内置可编辑可恢复默认 | 内置锁定 / 仅数值编辑 | 模板是核心工作流载体 |
| D12 | EXIF GPS | 默认折叠，点击展开 | 直接展示 / 不显示 | 完整性与隐私平衡 |
| D13 | 文档定位 | AI 开发代理执行规格 | 人类说明文档 | 读者是 AI；约束绝对化 |
| D14 | 压缩输出方式 | 三态（每次询问默认/覆盖/另存）+ 设置页改默认；弹窗「记住此方式」选框已按用户 M7 真机走查裁决（2026-12-02）移除——输出方式每次弹窗现选，记忆功能下线（原因：净化链路记忆为半残实现——勾选只写设置默认值、弹窗仍每次出现且输出方式全列，与「不再提醒」承诺不符；压缩链路记忆虽有效但同款机制一并移除以保交互一致） | 单一固定策略 | 用户指定；消除重复弹窗 |
| D15 | 视频压缩路线 | Media3 Transformer | ① ffmpeg-kit（已退役）② ffmpegkit-maintained（二期机动）③ 纯 MediaCodec 自研 | 零新增依赖；官方维护；硬件加速 |
| D16 | 图片压缩路线 | 自研管线（Luban 算法移植） | 引 Luban 1.1.4 旧依赖 | ~150 行；避免过时依赖 |
| D17 | RAW 压缩边界 | RAW 不压缩；「导出 JPG」基于嵌入预览（明示分辨率） | RAW 压缩 / 无入口 | 有损压缩毁 RAW 价值 |
| D18 | 模板体系 | 管理页两组（大小筛选+发布压缩）统一置顶逻辑 | 固定不可编辑 / 混用规则引擎 | 用户确认；字段语义不同 |
| D19 | 模板排序 | 长按拖拽自由排序；pinned 与顺序解耦 | pinned 强制置顶 / 上下移按钮 | 用户要求；顺序即心智 |
| D20 | **元数据净化** | **段级裁剪（无损）为主 + EXIF APP1 白名单重建；保留清单 = 标准拍摄参数 + ICC + Orientation；开关 = GPS（默认去）/ 缩略图（默认去）；live 分支保留 GCamera XMP + 尾部 MP4；范围 = JPEG/PNG/WebP；输出复用三态；净化后自动重读验证** | ① 重编码法（画质有损、体积不可控）；② 引 Commons Imaging/exiv2（一期无新依赖原则，exiv2 二期机动）；③ 全删不保留（ICC/Orientation 误删导致偏色横置）；④ 元数据伪造投毒（超需求） | 用户指定「保留标准 EXIF 全字段、去除其余全部」；段级无损是开源生态验证过的主流方案（ZenConverter/MetaPurge/provenance-scrubber）；「白名单重建」是唯一能去除 EXIF 内部 MakerNotes/缩略图的手段 |

## 9. 证据链

1. **LibRaw 支持 ARW 及 Android 集成先例**：PhotoSync（Kotlin+NDK+LibRaw 0.21.4）；Photo Mate R3；libraw.org。——D1、A2。
2. **ARW 内嵌预览结构**：TIFF 系容器标准预览条目，纯 Java 可解析。——D1、D17。
3. **小米动态照片格式**：小米官方 SDK 文档（JPEG+MP4 合成）；MotionPhoto2AppleLivePhoto 实测；XHS_Downloader_Android 真机验收；**M3 真机 spike 7/7（6 GCAMERA_CONTAINER + 1 MICROVIDEO）**。——A1、D7。
4. **系统回收站 API 局限**：createTrashRequest 仅作用于 MediaStore 条目。——D2、D6。
5. **一刻相册视频 100MB 上限**：多方独立来源；照片 35MB 按用户提供值。——A3。
6. **动态照片厂商碎片化**：三星 SEF / OPPO 三件套 / 华为 LIVE\_ / vivo 双文件互不兼容。——D7。
7. **AndroidX ExifInterface 官方 RAW 支持**：读取支持 JPEG/PNG/WebP/HEIC/DNG/ARW 等，约 140 属性；XMP 可读原始字节但独立段不被 saveAttributes 覆写。——D9、D12、A8。
8. **Luban 图片压缩算法**：Curzibn/Luban（Apache 2.0）仿微信朋友圈策略，实测 13MB→141KB（微信 147KB）。——D16、§16.8。
9. **ffmpeg-kit 退役与社区分支**：官方 2025-01-06 归档、2025-04-01 二进制下架；ffmpegkit-maintained（同 API，支持 SDK 35 + 16KB pages）持续维护。——D15。
10. **Media3 Transformer**：官方硬件转码 API。——D15。
11. **平台图片尺寸（2026，三源交叉）**：小红书 1080×1440@3:4 且 ≤1.5MB 最佳；抖音 1080×1920@9:16；微博 1080 方图；微信朋友圈长边 1080。——A9、§16.8。
12. **元数据净化（v1.3 新增）**：
    a. **JPEG 段结构**：SOI/APP0/APP1(EXIF 或 XMP)/APP2(ICC)/APP13(Photoshop/IPTC)/APP14(Adobe)/DQT/SOF/DHT/SOS(像素)/EOI——「像素数据在 SOS 与 EOI 之间，剥离元数据不用碰像素」（zerotool.dev 段结构指南）。
    b. **无损 vs 重编码实证**：段删除字节级零损耗；重编码画质有损且体积不可控（实测清空 EXIF 反而 +102KB；oschina.net/SeaTunnel 实测帖）。
    c. **ZenConverter 范本**（Kotlin 开源，「删敏感保显示」）：移除 EXIF 敏感字段/XMP/IPTC/Photoshop/注释，保留 JFIF/ICC/Adobe 显示段；JPG-only 不重编码原地、先备份；实现于 MetadataPrivacyManager.kt（GitCode 博客）。
    d. **AndroidX 边界**：清 EXIF ≠ 清 XMP——XMP 可同时在 EXIF 段内与独立段，saveAttributes 只写回 EXIF 段；导出后必须用新解析器重读验证，Orientation/缩略图/GPS 需分别处理（covebase.app「Android 图像导出中的 EXIF/XMP 元数据策略」）。
    e. **C2PA/AI 元数据**：C2PA manifest 存于 JPEG APP11(JUMBF)/PNG caBX/WebP chunk；XMP 携带 DigitalSourceType/iptcExt:AISystemUsed/AIPromptInformation；段级手术无损移除；合规边界——Adobe Firefly 条款禁止移除 Content Credentials、像素水印（SynthID 类）元数据工具无法移除（firstclicktools.com、ipvoid.com、metadata-editor.com、github.com/VanguardArts/provenance-scrubber）。
    f. **安卓开源先例**：ZenConverter（Kotlin）、EXIF Remove（GPL-3.0，F-Droid，保留 HDR GainMap 与 Orientation 的细节处理）、MetaJammer（ISC，按类别开关）、MetaPurge（字节级物理移段）、provenance-scrubber（MIT）——均为个人开发者千行级实现，验证工作量与可行性。
    g. **专业工具策略**：exiftool `-all= -tagsfromfile @ -icc_profile` 白名单回填模式；两大经典坑 = ICC 误删偏色、PNG/WebP 元数据在别的容器（zz1984.com）。
    h. **metadata-extractor**：纯 Java 无 JNI，支持 ARW(Sony) 等 RAW 与 Sony MakerNotes 解码、XMP/IPTC/ICC 结构化（github.com/drewnoakes/metadata-extractor）——AC13 双重重读验证的工具 + 二期 MakerNotes 显示候选。
13. **M3 真机 spike 实证（2026-12-02）**：RAW 预览 2/2（A7C ARW 1616×1080，Orientation=8 注入）；live 四级识别 7/7（含微信导出 MICROVIDEO）、普通 JPG 零误判；MVIMG 真机播放→回静帧通过。——A1/A2 强化。

## 10. 剩余风险与开放问题

| # | 风险/问题 | 等级 | 应对 |
|---|----------|------|------|
| R1 | 小米 live 图 GainMap 段导致偏移计算错误 | 低（M3 spike 已解：三 Item 布局 + Item:Padding 扣除 + 尾向分窗） | 真机样本验证已通过，保留回归单测 |
| R2 | 个别 ARW 预览条目非标准，提取失败 | 低 | 占位图标 + 统计；二期 LibRaw |
| R3 | 澎湃 OS「所有文件访问」授权入口变动 | 低 | 预留 MediaStoreReader 双轨 |
| R4 | 自建回收站文件移出后系统相册不可见 | 已知代价 | 个人清理场景可接受 |
| R5 | 一刻相册照片 35MB 数值与官方实际不符 | 低 | 模板可编辑 |
| R6 | 大库首扫耗时（叠加 EXIF 提取） | 中 | 后台扫描 + 头段读取 + 失败静默 |
| R7 | renameTo 跨卷失败（SD 卡） | 低 | 回收站固定主存储同卷 |
| R8 | 手机侧 EXIF 35mm 字段覆盖率未实测 | 低 | 未知组诚实显示 + 接口预留 |
| R9 | Media3 Transformer 真机兼容性未实测 | 低 | M6-T0 Gate spike |
| R10 | 视频批量转码耗时与发热 | 中 | 串行队列 + 前台通知 + 预估时长 |
| R11 | 覆盖模式误操作风险 | 低 | 原图进回收站 30 天兜底 |
| R12 | 平台规格变动 | 低 | 模板数值可编辑 |
| R13 | **净化后文件兼容性（个别读取器对重写后 APP1 的解析差异；XMP 独立段漏删）** | 中 | AC13 双重读验证 + 真机抽验（系统相册/微信/平台上传各验一次）；保留清单可扩容；未验证容器标注 unknown 不谎称干净 |
| 开放 | 二期编辑/LUT 选型（AGSL vs OpenGL ES 3D LUT vs GPUImage）；净化是否支持批量预览污染摘要 | — | 一期收尾出预研清单 |

## 11. 确凿度评分（v1.3 重判，8/8）

| # | 项目 | 判定 | 依据 |
|---|------|------|------|
| 1 | 目标可量化 | ✓ | 北极星（筛选→压缩→净化闭环）+ 基线 + 目标值（≤2 击/≤5s/压缩 ≤3s/净化 ≤1s），§2 |
| 2 | 范围有边界 | ✓ | 一期做 16 项、不做 ≥6 项（含 RAW/HEIC 净化、伪造投毒、匿名承诺），§4 |
| 3 | 用户与场景具体 | ✓ | 唯一用户 + 七大触发场景，§3 |
| 4 | 约束已量化 | ✓ | 设备/人力/发布/技术栈/压缩与净化实现路线/规模/保留期/模板数值/输出与开关默认值，§5 |
| 5 | 成功标准可验证 | ✓ | AC1–AC13 逐条可观测动作，§6 |
| 6 | 关键假设已验证 | ✓ | P0 两项 M3 spike 实证；P1 全部承接/代决/证据支撑（A3/A5/A6/A7/A9/A10/A11），§7 |
| 7 | 反例已排除 | ✓ | 20 条决策含明确否决项（D1–D20） |
| 8 | 用户明确签字 | ✓ | v1.3 由用户指定功能与排期（「调研加入 ZenConverter 的功能…排期放在 M7」），按宽松模式随文档确认 |

> 运行配置：宽松模式 + Markdown 产物（已沿用）。

## 12. 推荐技能组合

| 技能 | 用途 |
|------|------|
| tencent-docs（已可用） | 方案书导入腾讯文档在线协作 |
| xiaoxu-plus / deep-research（已用） | 需求确凿化与技术调研 |
| 后续开发 | 安卓编码由 WorkBuddy 直接完成；二期调研用 domain_search |

---

# 技术方案

## 13. 总体架构

单模块 + 分层分包：

```
app/src/main/java/com/chenxiao/myphoto/
├── MyPhotoApp.kt / MainActivity.kt
├── data/
│   ├── scanner/                  # MediaScanner（扫描 + live 检测 + EXIF 统计字段提取）
│   ├── db/                       # Room：MediaDao / SizeTemplateDao / CompressTemplateDao / TrashDao
│   ├── repository/               # Media / Trash / SizeTemplate / CompressTemplate / Stats / Sanitize Repository
│   └── settings/                 # DataStore：扫描目录、保留期、压缩与净化输出方式
├── media/
│   ├── preview/                  # Coil 缩略图管线
│   ├── raw/                      # RawPreviewExtractor（TIFF 系嵌入预览）
│   ├── exif/                     # ExifReader（快提 + 全量 + 方向回写）
│   ├── live/                     # MotionPhotoParser（四级识别）+ LiveVideoExtractor
│   ├── video/                    # Media3 播放器封装
│   ├── compress/                 # ImageCompressor + VideoTranscoder + ExportJpg
│   └── metadata/                 # ★ M7：JpegSegmentRewriter（段级裁剪）+ ExifRebuilder（APP1 白名单重建）
│                                #   + PngChunkRewriter + WebpChunkRewriter + SanitizePipeline + SanitizeVerifier
├── ui/                           # gallery / filter / templates / detail / stats / tasks / trash / settings
└── worker/                       # ScanWorker / TrashRetentionWorker / CompressWorker（压缩+净化双类型队列）
```

**数据流**：ScanWorker → Room → Repository Flow → Compose UI；筛选 = SQL + Paging 3；统计 = GROUP BY；压缩/净化 = CompressWorker 串行队列 → 按输出方式落盘 → 更新索引。

## 14. 技术选型

| 层 | 选型 | 理由 |
|----|------|------|
| 语言/UI | Kotlin 2.x + Jetpack Compose + Material 3 | D4 |
| 依赖注入 | Hilt | 标配 |
| 本地库 | Room 2.7+ | 自建索引 + 模板表 + 聚合 |
| 图片加载 | Coil 3（含 GIF） | GIF；自定义 Keyer 复用嵌入预览 |
| EXIF 解析 | androidx.exifinterface | 官方支持 ARW/DNG/HEIC 读取与 XMP |
| 视频播放 | Media3 / ExoPlayer | 官方推荐 |
| 视频转码 | Media3 Transformer | 官方硬件转码；零新增依赖（D15） |
| 图片压缩 | 自研 ImageCompressor | Luban 算法移植（D16） |
| **元数据净化** | **自研 JpegSegmentRewriter / ExifRebuilder / Png·Webp chunk 裁剪（纯 Kotlin，无新依赖）；字段读取复用 androidx.exifinterface，验证加 metadata-extractor（白名单内）** | 段级无损零重编码（D20，证据链 12）；不引 Commons Imaging/exiv2（二期机动） |
| 分页 | Paging 3 Compose | 5 万级网格 |
| 图表 | Compose Canvas 自绘 | 零依赖（D10） |
| 设置 | DataStore Preferences | 扫描/保留期/输出方式 |
| 后台任务 | WorkManager | 首扫/增量/回收站到期/**压缩与净化队列** |
| RAW 预览 | 自写 TIFF 解析 | 无 NDK（D1） |
| 二期候选 | LibRaw（NDK）· AGSL/OpenGL LUT · GPUImage · ffmpegkit-maintained · metadata-extractor MakerNotes 显示 · libexiv2 全量读写 | 仅预研记录 |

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
    val isLive: Boolean = false,
    val liveVideoOffset: Long = 0, val liveVideoLength: Long = 0,
    val liveFormat: String? = null,
    val cameraMake: String? = null, val cameraModel: String? = null,
    val lensModel: String? = null,
    val focalLen35mm: Int? = null,
    val focalBand: String? = null,
    val aperture: Double? = null, val shutterSpeed: String? = null, val iso: Int? = null,
    val trashed: Boolean = false, val trashedAt: Long? = null, val originalPath: String? = null
)
// 索引：path UNIQUE、(category, sizeBytes)、(trashed, dateTaken)、ext、parentDir、
//       focalBand、cameraModel、dateTaken
```

```kotlin
@Entity(tableName = "size_templates")   // 大小筛选模板（D8/D11/D19）
data class SizeTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val rulesJson: String,
    val isBuiltin: Boolean = false, val pinned: Boolean = false, val sortIndex: Int = 0
)
data class SizeRule(val category: String, val op: String, val minMb: Long, val maxMb: Long)

@Entity(tableName = "compress_templates")  // 发布压缩模板（D18）
data class CompressTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val platform: String,   // XHS|DOUYIN|WECHAT|WEIBO|GENERAL|CUSTOM
    val photoFormat: String, val jpegQuality: Int,
    val targetWidth: Int, val targetHeight: Int, val fitMode: String, val targetSizeKb: Int,
    val videoWidth: Int, val videoHeight: Int, val videoBitrateMbps: Int,
    val videoKeepAudio: Boolean = true,
    val isBuiltin: Boolean = false, val pinned: Boolean = false, val sortIndex: Int = 0
)
// 内置 seed：小红书（宽1080·q85·≤1500KB / 1080×1920·8Mbps）、抖音（1080×1920·q85 / 10Mbps）、
// 微信朋友圈（长边1080·q65 / 6Mbps）、微博（宽1080·q85 / 8Mbps）、通用保画质（不缩·q88 / 12Mbps）
```

超限模板查询与统计聚合 SQL 同 v1.2（见 §16.4/§16.7），此处不重复。

## 16. 核心技术方案

### 16.1 全库扫描与索引
- MANAGE_EXTERNAL_STORAGE（设置页引导 + 自检）；默认目录 DCIM/Pictures/Download 可增删；WorkManager 后台 walkFileTree；增量比对 dateModified+sizeBytes；live 检测与 EXIF 快提扫描期完成（头段读取、失败静默）；扫描期 UI 可用。

### 16.2 RAW 嵌入预览提取
- TIFF 系（ARW/DNG）IFD0/SubIFD 预览条目 → 最大预览字节段 → Coil 显示；自写解析 + metadata-extractor 兜底；LruCache + 磁盘缓存；白名单默认 jpg/jpeg/png/gif/webp/heic/heif/bmp/dng/arw/srw/mp4/mov/mkv/3gp/webm。

### 16.3 live 图识别与播放（小米格式）
- 四级识别：XMP GCamera Container（M3 实测：Primary/GainMap/MotionPhoto 三 Item + Item:Padding 扣除，末尾倒推 mp4_start）→ MicroVideoOffset → SEF → 尾向分窗 ftyp 扫描 + box 链校验。播放：offset/length 切 MP4 → cache → ExoPlayer；真机 7/7 spike 验证（R1 已解）。

### 16.4 大小筛选与模板管理
- Room 索引 + Paging 3；自定义面板（类别×操作符×MB）+ 格式 chips + 日期段 + 焦段维度；**RawQuery 子句与参数成对收集**（§9.3 悬空参数教训：BETWEEN 无效时整组跳过，占位符≡参数数有回归单测）。
- 模板管理页两组（D18）+ 双组长按拖拽排序（sh.calvin.reorderable，D19）+ 内置 seed 恢复默认；主页胶囊行 = pinned 模板按 sortIndex（≤2 击北极星）。

### 16.5 自建回收站
- `/storage/emulated/0/MyPhoto/.trash/` 同卷 rename 原子；恢复原路径（占用加后缀）；30 天保留可配（7/30/90/永久）+ 到期通知；已知代价：进站文件系统相册不可见。
- **目录迁移（M7 附带项，2026-12-02 裁决）**：v0.6.0 及之前为 `Android/media/<包名>/trash/`（卸载即删）；v0.7.0 起迁到 `/storage/emulated/0/MyPhoto/.trash/`（含 `.nomedia`），卸载应用不丢文件。首次启动检测旧目录存在 → 逐文件 rename 到新目录（同名冲突加时间戳后缀，绝不覆盖）并更新 DB 行 path/parentDir；迁移结果记日志。

### 16.6 视频支持
- Media3 ExoPlayer + PagerFriendlyPlayerView；Retriever 缩略图/时长/旋转宽高对调入索引；大小筛选对 VIDEO 生效。

### 16.7 EXIF 与统计中心
- ExifReader：扫描期 9 字段快提；详情页全量读；无 EXIF 降级；GPS 折叠（D12）。
- 焦段分档：ULTRA_WIDE<16 / WIDE 16–24 / STANDARD 24–35 / MID_TELE 35–70 / TELE 70–200 / SUPER_TELE>200 / UNKNOWN；FocalFallback 接口预留。
- 统计中心：Tab1 空间占用（类别/文件夹+下钻）；Tab2 拍摄分析（焦段柱状图 7 组含未知斜纹、机型环形图 Top5+其他、数量/空间双维度、点击下钻）；Canvas 自绘；聚合走索引 ≤5 秒。

### 16.8 压缩引擎与发布模板
- 输出方式（D14）：**三态属于设置页默认值**（每次询问 / 覆盖原图 / 另存副本）；**ConfirmDialog 只列两种落盘方式（覆盖 / 另存）+「记住此方式，不再提醒」**——勾选后把所选落盘方式写为默认，下次不再弹窗；设置默认非「每次询问」时直接按默认执行、不弹窗。「每次询问」不是落盘方式，不得出现在弹窗的单选组里。覆盖 = 原图进回收站可逆；另存 = `_compressed` 后缀或统一目录。
- ImageCompressor（D16）：inSampleSize → SCALE/CROP → 质量迭代（targetSizeKb，q 下限 40，≤6 轮）→ EXIF 方向回写。
- RAW「导出 JPG」（D17）：嵌入最大预览 → q90，弹窗明示分辨率；二期 LibRaw 升级。
- VideoTranscoder（D15）：Media3 Transformer（缩放 effect + 码率）→ H.264 MP4 → 三态落盘。
- CompressWorker：串行队列 + 前台通知 + 失败记录继续 + 任务中心重试（§16.9 净化复用同一队列，任务类型 SANITIZE）。
- 入口：批量栏（压缩/移入回收站双主按钮）+ 详情页 more；面板不加入口。

### 16.9 元数据净化（v1.3 新增，M7）

**目标（D20）**：去除第三方软件写入的敏感元数据，只留标准拍摄参数——以 ZenConverter「删敏感保显示」为范本，段级无损、零重编码。

**保留 / 去除清单（白名单即语义）**：

| 处理 | 内容 |
|------|------|
| 结构段保留（原样） | SOI、APP0(JFIF)、APP2(ICC 色彩配置)、DQT、SOF、DHT、SOS+像素数据、EOI |
| EXIF APP1 → **白名单重建** | 保留字段：Make / Model / LensModel / DateTimeOriginal+SubSec / ExposureTime / FNumber / ISOSpeedRatings / FocalLength / FocalLengthIn35mmFilm / WhiteBalance / Flash / ExposureBias / Orientation / PixelX·YDimension / ColorSpace；**去除：MakerNotes(0x927C)、GPS IFD（开关，默认去）、IFD1 缩略图（开关，默认去）、Software/Artist/Owner 等非拍摄字段** |
| 段去除 | 其余全部 APP 段（含独立 XMP APP1、APP11 JUMBF/C2PA、APP13 IPTC/Photoshop、APP14 Adobe）、COM 注释 |
| PNG | chunk 裁剪：保留 IHDR/PLTE/IDAT/IEND/tIME/必要的 acTL·fcTL·fdAT(动图)；去除 tEXt/iTXt/zTXt/eXIf |
| WebP | RIFF chunk 裁剪：保留 VP8/VP8L/VP8X/ALPH/ICCP(色彩)；去除 EXIF/XMP chunk |
| live 图分支 | **保留 GCamera XMP 独立 APP1（live 标记）与尾部 MP4 原样**；EXIF APP1 走白名单重建；其余段照删 → 净化后动态段仍可播放（MotionPhotoParser 依赖字段完好） |
| 范围排除 | RAW（ARW/DNG，重编码毁数据且 TIFF 无段结构）、HEIC（一期无样本无需求，明示「暂不支持」） |

**实现组件（media/metadata/ 包，纯 Kotlin 无新依赖）**：
- `JpegSegmentRewriter`：marker 流扫描（复用 M3 JPEG 结构扫描经验）→ 按保留清单重组字节；APP1 内容替换为重建产物（长度重算）。
- `ExifRebuilder`：以 ExifReader.readFullExif 读出白名单字段 → 按规范重建 TIFF 结构 APP1（字节序小端、IFD0→ExifIFD 链、 Orientation 恒保留、GPS/IFD1 按开关）→ 与原 APP1 做字段级 diff 供验证。
- `PngChunkRewriter` / `WebpChunkRewriter`：chunk 遍历 + 白名单过滤（长度字段重算）。
- `SanitizePipeline`：格式分派（JPEG/PNG/WebP，其余直接跳过并标记「暂不支持」）→ live 分支 → 重读验证 → 三态落盘。
- `SanitizeVerifier`（AC13 核心）：净化产物用 metadata-extractor + AndroidX **双重重读**，断言：非白名单目录/段不存在（XMP 独立段、APP11、APP13、MakerNotes、GPS、缩略图）、白名单字段值与原值一致、Orientation/ICC 在、**像素段与原文件逐字节一致**；任何断言失败 → 保留原文件并报错（不输出半净产物）。
- 开关持久化：GPS/缩略图开关注记入 DataStore（与压缩输出方式同组）；确认弹窗展示**净化前检测摘要**（发现哪些段：XMP/IPTC/C2PA/GPS/缩略图/MakerNotes——读取用 metadata-extractor）。

**入口与队列**：详情页 more「元数据净化…」（单张）；P1/P3 批量栏溢出菜单「净化」（批量）；批量走 CompressWorker（任务类型 SANITIZE）串行队列 + 通知；任务中心展示「已移除 XMP/IPTC/…（文件 −38KB）」结果行。

**合规文案约束**：功能描述只承诺「移除清单内的元数据段」，不承诺「抹掉 AI 痕迹/完全匿名」（像素水印与平台自检测不可控，Firefly 类条款亦禁止移除 Content Credentials——个人自用无碍，文案须诚实）。

## 17. 分期路线图（业余节奏，只排顺序不排日期）

| 里程碑 | 内容 | 产出判据 |
|--------|------|---------|
| **M1 骨架** | 工程初始化、权限流、扫描器 + 首扫进度、日期分组网格、基础查看、数据模型一次建齐 | AC1 ✅（2026-12-01 真机通过） |
| **M2 核心筛选 + 模板管理** | 筛选引擎、格式/日期/焦段筛选、批量选择、模板管理（两组+拖拽排序）+ 主页胶囊 | AC2、AC8 ✅（2026-12-01 真机通过，遗留 RawQuery 悬空参数补丁待合入见 §10/任务书 §9.3） |
| **M3 格式补全 + EXIF** | RAW 预览、live 识别+播放、视频、EXIF 面板 | AC3、AC4、AC6、AC10 阶段通过（2026-12-02 adb 冒烟 + 用户走查） |
| **M4 回收站** | 删除/恢复/彻底删除、保留期 Worker + 通知 | AC5 |
| **M5 统计中心** | 空间占用 + 拍摄分析 + 下钻 + 焦段筛选维度 | AC9 |
| **M6 压缩与发布模板** | Transformer spike（Gate）→ 图片管线 → 输出三态 → 发布模板编辑器 → 视频队列 + 任务中心 → RAW 导出 JPG | AC11、AC12 |
| **M7 元数据净化（v1.3 新增）** | JpegSegmentRewriter → ExifRebuilder（APP1 白名单重建）→ PNG/WebP 裁剪 → SanitizePipeline + Verifier → 确认弹窗与入口接线 → 批量队列 | AC13 |
| **M8 打磨验收（原 M7 顺延）** | 性能调优（含压缩/净化队列）、设置页完整、AC7 稳定性观察、全部 AC 终验 | 全部 AC 通过 |
| **二期** | 编辑基础（AGSL）→ LUT → LibRaw 显影 → 机动：ffmpegkit-maintained CRF 档、机型系数表、metadata-extractor MakerNotes 显示、libexiv2 全量元数据读写 | 二期独立方案书 |

## 18. 风险应对索引

见 §10。里程碑对应动作：R6 → M1 已解；R7 → M4 卷判断；R8 → M3 后观察；R9 → M6-T0 Gate spike；R10 → M6 队列；R11 → 覆盖进回收站兜底；**R13 → M7-T3 SanitizeVerifier 双重读验证 + 真机抽验（系统相册/微信/平台各验一次）**。

---

*本文档由小需 Plus 需求确凿化流程产出（v1.3），为 M4 开工的唯一依据；修改需求请先改此文档再动代码。元数据净化的技术调研结论与出处见同日调研记录（deep-research，证据链 #12）。*
