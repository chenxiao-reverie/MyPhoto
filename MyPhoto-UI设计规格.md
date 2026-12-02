# MyPhoto · UI 设计规格

> 版本：v1.5（2026-12-02）· 配套《MyPhoto-需求确凿书与技术方案 v1.4》
> v1.5 变更（2026-12-02，用户裁决「把压缩功能给去了」）：压缩功能整体移除——压缩引擎、发布压缩模板、P4c 压缩模板编辑器、P3/P1 批量栏「压缩」按钮、P5 more「压缩…」「导出为 JPG…」、P8 压缩设置组、CompressConfirmDialog / CompressLaunchDialog / CompressLaunchViewModel / CompressTemplateEditor 组件全部下线；RAW 导出 JPG（ExportJpg）同批移除；P4 模板管理双组改单组（仅大小筛选）；P8 原压缩组改「净化」组（输出方式默认 + 另存位置保留，服务净化落盘）；P9 改名「处理任务」只留净化结果行；BatchActionBar 仅留「移入回收站」+ 溢出「元数据净化」；共享设施改名净化专用（SanitizeOutputPolicy / SanitizeOutputMode / SanitizeSaveLocation / SanitizeTask / SanitizeTaskStore / SanitizeWorker），prefs key 与通知渠道 id 沿用存量值保兼容；方案书 AC11/AC12 作废，有效 AC 11 条。
> v1.3 变更：新增 MetadataSanitizeDialog（净化检测摘要 + GPS/缩略图开关 + 三态复用）；P5 more 与批量栏溢出「元数据净化」入口；P9 任务中心支持净化任务类型
> v1.2 变更：P4 模板列表长按拖拽排序（顺序与置顶解耦，D19）
> v1.1 变更：新增 P9 压缩任务中心、P4c 压缩模板编辑器、CompressConfirmDialog（输出方式三态 + 记住勾选）、批量栏「压缩」按钮、P4 双组 Tab、P8 压缩设置组
> v1.4 变更（2026-12-02，M7 真机走查裁决）：移除 CompressConfirmDialog 与 MetadataSanitizeDialog 的「记住此方式，不再提醒」勾选——输出方式每次弹窗现选；设置页「默认输出方式」策略保留（覆盖/另存时压缩不弹窗直跑；「每次询问」时弹窗预选默认值）。D14 同步更新。（v1.5 起压缩功能整体移除，该策略改服务净化：三态语义不变，设置页「净化输出方式默认」）
> 定位：**AI 执行规格之二**——本文件是方案书 §13 `ui/` 包的实现依据；页面编号 P1–P9、组件名、令牌名在代码中直接使用。
> 已确认决策：D-UI1 底部三 Tab（相册/统计/回收站，筛选与模板从相册页进入）；D-UI2 简洁优雅风格（固定中性基底 + 单一低饱和强调色，不随壁纸取色）；D-UI3 Material 3 + Compose，深浅色跟随系统；~~D-UI4 压缩输出方式确认弹窗（三态，用户指定方案）~~（v1.5：压缩功能整体移除，D-UI4 随之下线；三态策略保留服务净化——SanitizeOutputMode 覆盖/另存/每次询问，MetadataSanitizeDialog 每次弹窗现选，设置页保留「净化输出方式默认」策略）。
> 可视化高保真稿见同目录《MyPhoto-UI设计稿.html》（8 屏）。

---

## 1. 设计原则（5 条，冲突时按序裁决）

1. **照片是主角**：界面中性低饱和；大图浏览纯黑沉浸底；任何 UI 元素不得压住照片主体。
2. **两击内到北极星**：主页首屏可见置顶模板胶囊，「一刻相册超限」≤2 击出结果（AC2 的 UI 保障）。
3. **信息密度服务决策**：凡涉及「看大小做决定」的场景（筛选结果/回收站/批量）用列表行直接展示数值；纯浏览场景用网格。
4. **状态诚实**：扫描进度、焦段「未知」组、无 EXIF、权限未授予，全部显式呈现，不用占位假数据。
5. **个人工具零仪式感**：仅破坏性操作（删除/彻底删除/恢复默认模板/清空回收站）二次确认，其余即时生效、少弹窗。

## 2. 设计令牌（Design Tokens）

### 2.1 色彩（浅色 / 深色成对，深色随系统）

| 令牌 | 浅色值 | 深色值 | 用途 |
|------|--------|--------|------|
| `bg` | #FAFAF7 | #131312 | 页面背景（纸白，微暖） |
| `surface` | #FFFFFF | #1D1D1B | 卡片、面板、BottomSheet |
| `chipBg` | #F1F0EB | #2A2A27 | 未选中 chip、分段控件轨道 |
| `outline` | #E5E3DD | #33322E | 分隔线、描边 |
| `textPrimary` | #1D1C1A | #E7E5E0 | 主文字 |
| `textSecondary` | #706E67 | #9C9992 | 次文字、元数据 |
| `accent` | #3E5C76 | #A6C2DB | 强调青蓝：选中态、主按钮、图表主色、选中网格描边 |
| `accentWeak` | #E3EAF2 | #22323F | 强调弱底：选中 chip 底、导航选中胶囊、图表次色 |
| `danger` | #B3261E | #F2B8B5 | 超限大小标注、删除按钮、危险确认 |
| `dangerWeak` | #F7E7E5 | #3A211F | 危险弱底 |
| `overlayScrims` | rgba(0,0,0,.45) | 同左 | BottomSheet 背后遮罩 |
| `badgeBg` | rgba(0,0,0,.55) | 同左 | LIVE/时长/RAW 角标底（永远深底白字，压在照片上） |
| `immersiveBg` | #000000 | #000000 | 详情页沉浸底 |

规则：`accent` 一处页面只出现一种语义（选中/主操作），不做双色强调；大小「超限」一律 `danger` 加粗，与普通大小同字号。

### 2.2 字体（全部系统默认 sans，不引自定义字体）

| 级别 | 规格 | 用途 |
|------|------|------|
| `t.pageTitle` | 22sp / w600 | 页面大标题（相册/统计中心/回收站） |
| `t.section` | 14sp / w600 | 分组标题、卡片标题 |
| `t.body` | 13sp / w400 | 正文、列表主行 |
| `t.meta` | 12sp / w400 | 元数据行（大小·日期·格式） |
| `t.badge` | 10sp / w500 | 角标、chip 文字、图表标签 |
| `t.num` | 13sp / w600 | 大小/计数数值（表格数字） |

### 2.3 几何与间距

- 间距基准 4dp：页边距 16 / 区块间距 20 / 分组内 12 / 列表行内 10。
- 圆角：卡片 16 / chip·胶囊 999 / BottomSheet 顶部 24 / 缩略图 8 / 按钮 12。
- 底部导航高度 64dp + 系统 inset；批量操作浮条悬浮 16dp。
- 网格：4 列（手机竖屏）、间隙 2dp（贴紧感）、比例 1:1。
- 列表行：缩略图 56dp；结果页/回收站通用。

### 2.4 图标

Material Symbols Outlined（Google Fonts variable icon，Compose 用 `material-icons-extended`）：
`photo_library`(相册) `donut_large`(统计) `delete_outline`(回收站) `tune`(筛选) `settings` `add` `arrow_back` `info` `more_vert` `sort` `push_pin` `content_copy` `edit` `restore_from_trash` `delete_forever` `check_circle` `radio_button_unchecked` `play_circle` `grid_view` `view_list` `refresh` `folder` `close` `expand_more`。

### 2.5 动效

- BottomSheet：250ms / 标准减速曲线；Sheet 内内容不逐项动画。
- 列表项删除：250ms 高度收起 + 淡出；Snackbar 200ms 上滑入。
- 网格图片占位：浅灰 `outline` 底色，加载完成 150ms 淡入；无 shimmer（个人工具不做花活）。
- 图表：首次进入 400ms 生长动画（一次，不循环）。

## 3. 信息架构与导航

### 3.1 底部导航（D-UI1）

| Tab | 图标 | 页面 | 职责 |
|-----|------|------|------|
| 相册 | photo_library | P1 | 浏览 + 筛选入口 + 模板入口 + 批量 + 详情 |
| 统计 | donut_large | P6 | 空间占用 + 拍摄分析 |
| 回收站 | delete_outline | P7 | 恢复/彻底删除/保留期 |

无 Tab 徽标计数（回收站数量提示放在 Tab 内小圆点即可，避免数字焦虑）。

### 3.2 页面地图

```
P1 相册主页 ─┬─ 顶部筛选按钮 → P2 筛选面板(BottomSheet) → P3 筛选结果页
             ├─ 模板胶囊「管理模板」/ 面板内入口 → P4 模板管理 → P4b 规则编辑器(全屏)
             ├─ 点缩略图 → P5 详情页（+EXIF BottomSheet）
             ├─ 长按 → 批量选择 → BatchActionBar
             ├─ 顶栏齿轮 → P8 设置
             └─ 下拉 → 增量刷新（顶部进度条）
P6 统计中心 ─┬─ Tab1 空间占用 ─ 点类别/文件夹 → P3（复用结果页，预置筛选）
             └─ Tab2 拍摄分析 ─ 点柱/环段 → P3（同上）
P7 回收站 ── 行内恢复/删除；多选批量恢复/彻底删除
P9 处理任务中心（~~压缩任务中心~~ v1.5 改名；净化队列）← 全局任务条（顶栏下进度槽，扫描/净化共用）点击进入
P2/P3/P4b/~~P4c~~/P5/P9/P8 均为相册 Tab 内的二级页面（返回回 P1；P4c 压缩模板编辑器 v1.5 随功能移除）
```

## 4. 页面规格

### P1 相册主页 GalleryScreen

自上而下：
1. **状态条区**：扫描中显示 2dp 线性进度条 + `t.meta` 文案「正在建立索引 1,234 / 12,000」；完成后消失。
2. **顶栏**：左 `t.pageTitle`「相册」；右两个图标钮 `tune`（筛选，激活时 accent 色 + 顶部 4dp 圆点）、`settings`。
3. **模板胶囊行**（横向滚动，高 36dp）：pinned 模板按 sortIndex 排列（选中态 accentWeak/accent）；末尾固定「管理模板」文字胶囊（textSecondary + `push_pin` 图标语义反转→进入 P4）。
4. **日期分组网格**：分组头（`t.section`「今天 · 12 月 1 日」+ 右侧 `t.meta`「128 项」，sticky 效果可不做，滚动即过）；网格见 §2.3。
5. **缩略图角标**：左下 `LIVE`（badgeBg）；右下时长 `mm:ss`（视频）；右上 `RAW`（ARW/DNG）；多选态右上角换勾选圈（未选 `radio_button_unchecked` 白描边，已选 `check_circle` accent 白底）。
6. **多选 BatchActionBar**：深色浮条（#26251F，圆角 16）——左「已选 N 项 · 全选」，右 danger 主按钮「移入回收站」+ 次按钮「取消」；溢出菜单「元数据净化」（~~「压缩」次按钮 v1.5 移除——压缩功能整体下线~~）。
7. **下拉刷新**：触发增量扫描，顶部出现 §1 进度条。

状态：权限未授予 → 全屏 PermissionGate（图标 + 「MyPhoto 需要「所有文件访问权」才能建立索引」+ 主按钮「去授权」（跳系统页）+ 次按钮「我已授权，重新检查」）；首扫中网格可用（旧数据）+ 空库 EmptyState（「还没有建立索引」+「立即扫描」）。

### P2 筛选面板 FilterSheet（ModalBottomSheet，占屏 ~78%）

自上而下（每组标题 `t.section`）：
1. 拖动条 + 标题行「筛选」+ 右「重置」（textSecondary）。
2. **模板**：pinned 模板 chip 单选（选中即应用）。
3. **大小**：类别分段（全部/照片/视频）+ 操作符下拉（大于/小于/介于）+ 数值输入框（`t.num`，后缀「MB」；介于显示两个输入框）。
4. **格式**：多选 chips：JPG / PNG / GIF / HEIC / RAW（ARW·DNG 合一） / 视频。
5. **日期**：快捷 chips（今天 / 7 天 / 30 天）+「自定义」→ 起止日期选择行。
6. **焦段**：多选 chips：超广 / 广角 / 标准 / 中焦 / 长焦 / 超长焦（枚举见方案书 §16.7 分档表）。
7. **底部固定主按钮**：「查看 268 项结果」（accent 实底白字，N 实时防抖 300ms 更新）。

交互：条件变更即时改 N；「重置」清空全部条件（含模板选中态）；点遮罩/下滑关闭（条件保留，顶栏 `tune` 保持激活点）。

### P3 筛选结果页 FilterResultScreen（P2 与 P6 下钻共用）

1. 顶栏：返回 + 标题（模板名 /「筛选结果」/「长焦 · 2,134 项」等下钻语境）+ 右 `sort`（菜单：大小降序/升序/日期新→旧）+ `grid_view`/`view_list` 切换。
2. **摘要行**：`t.meta`「268 项 · 共 42.6 GB」。
3. **列表行**（默认）：缩略图 56dp + 两行文字——行 1 文件名（`t.body`）；行 2 元数据（`t.meta`）：**大小（超限项 danger 加粗）**· 日期 · 格式 ·（视频）时长·分辨率；行尾勾选圈（点行进入多选）。
4. 网格模式：4 列 + 角标同 P1，长按进多选。
5. BatchActionBar：相册来源 = ~~「压缩」（accent 次主按钮 → CompressConfirmDialog）~~（v1.5 移除）「移入回收站」（danger 主按钮）+ 溢出「元数据净化」；回收站来源变体 = 「恢复」「彻底删除」。
6. 空态 EmptyState：「没有符合条件的文件」+「调整筛选」按钮（返回 P2）。

### P4 模板管理 TemplateScreen（~~两组~~ 单组，v1.5；D18 同步改）

1. 顶栏：返回 + 「模板管理」+ 右溢出菜单（「恢复内置模板」→ ConfirmDialog，重建「一刻相册超限」seed；~~压缩组重建 5 个平台 seed~~ v1.5 移除）。
2. ~~**页内顶 Tab**：「大小筛选 | 发布压缩」（分段控件，样式同 P6 页内 Tab；记住上次停留的组）~~（v1.5：压缩组整体移除，页面不再分 Tab，直接呈现模板列表）。
3. **模板列表**：模板卡片 = 名称（`t.section`）+ pinned 图钉 + 规则摘要（`t.meta`，如「照片·RAW·live ≥ 35MB ／ 视频 ≥ 100MB」）+ 行尾溢出菜单（编辑/复制/重命名/置顶/删除，删除二次确认）；置顶卡片排最前。
4. ~~**发布压缩组**：卡片结构相同，规则摘要显示压缩参数（如「宽 1080 · JPEG q85 · ≤1.5MB ／ 视频 1080×1920 · 8Mbps」）；内置 5 seed（小红书/抖音/微信/微博/通用保画质）名称前带平台小徽标。~~（v1.5：发布压缩模板功能整体移除，5 个平台 seed 随 compress_templates 表经 Room migration 1→2 DROP 清理）
5. **拖拽排序（D19）**：列表支持**长按卡片拖拽排序**——拖拽中卡片浮起（阴影 + 轻微放大），其余项让位动画，松手回写 sortIndex；**顺序完全由拖拽决定，pinned 不强制排最前**（pinned 仅控制主页胶囊行显示~~与压缩弹窗快捷显示~~）；主页胶囊行顺序 = sortIndex。
6. **FAB**：`add`「新建模板」→ 规则编辑器（P4b）。~~（压缩组 → P4c，v1.5 移除）~~

### P4b 规则编辑器 TemplateEditorScreen（全屏页）

1. 顶栏：取消（左）+ 标题「新建模板/编辑模板」+ 保存（右上，`t.section` accent，校验不过置灰）。
2. 名称输入框（单行）。
3. **置顶开关行**（Switch + 说明「在主页胶囊行显示」）。
4. **规则行列表**（每行 surface 卡片）：类别多选 chips（照片 / RAW / live 图 / 视频，≥1）+ 操作符下拉（大于/小于/介于）+ 数值输入（整数 MB）+ 行尾删除按钮（仅剩 1 行时禁用）。「介于」行显示两个输入框（max>min 校验）。
5. 「+ 添加规则」文字按钮。
6. 校验失败行内红字提示（`t.meta` danger），不弹窗。
7. 编辑内置模板时顶部信息条：「这是内置模板，可编辑；误删可从设置恢复默认」。

### ~~P4c 压缩模板编辑器 CompressTemplateEditorScreen（全屏页）~~（v1.5：随压缩功能整体移除，路由 COMPRESS_TEMPLATE_EDITOR 同步下线；seed 5 模板废弃）

### P5 详情页 DetailScreen（沉浸式）

1. 底 `immersiveBg` 纯黑；图片 fit 居中，双击 2x / 双指缩放 / 单指拖动（缩放时）。
2. 悬浮顶栏（渐变 scrim 保证可读）：返回（白）、`info`（呼出 EXIF Sheet）、`more_vert`（菜单：~~「压缩…」→ CompressConfirmDialog~~（v1.5 移除）、~~RAW 项「导出为 JPG…」~~（v1.5：RAW 导出 JPG 同批移除；RAW 项仅显示「元数据净化…」禁用态并提示「暂不支持」）、「元数据净化…」→ MetadataSanitizeDialog、「打开方式…」「显示文件信息」）。
3. **live 图**：左下 `LIVE` 徽标常显；中央/右下 `play_circle` 半透明按钮 → 提取 MP4 → 圆角卡片内 ExoPlayer 自动播放，播放中按钮变 `close`（退出回静帧）。
4. **视频**：直接 ExoPlayer + 底部进度条（白）+ 时长。
5. **左右滑**切换上/下一张（Paging 预加载相邻 2 张）。
6. **EXIF BottomSheet**（`info` 呼出，半屏可展开全屏）：
   - 组「拍摄参数」：机型 / 镜头 / 焦距（手机显示「8.6mm（等效 23mm）」；A7C 显示「41mm」）/ 光圈 / 快门 / ISO / 曝光补偿 / 白平衡 / 闪光灯 / 拍摄时间。行式 label（textSecondary）+ value（`t.body`）；缺项显示「—」。
   - 组「文件信息」：格式 / 大小 / 分辨率 / 路径（路径行长按复制，Toast「已复制」）。
   - 组「位置」：**默认折叠**行「位置信息（点击展开）」（D12）→ 展开显示经纬度文本；再点收起。
   - 无 EXIF 文件：仅文件信息组 + 首行说明「此文件不包含拍摄参数」。

### P6 统计中心 StatsScreen

1. 顶栏：「统计中心」。
2. **页内顶 Tab**（分段）：空间占用 | 拍摄分析。
3. **Tab1 空间占用**：
   - 总览卡：文件总数 + 总占用（`t.num` 大号）。
   - 类别块：照片/RAW/live 图/视频 每行：名称 + 数量 + 大小 + 占比条（accent 单色，宽度=占比）→ 点击下钻 P3。
   - 文件夹块：Top 10 文件夹行（folder 图标 + 路径末段 + 大小 + 占比条）→ 点击下钻。
4. **Tab2 拍摄分析**（自绘 Canvas，方案书 §16.7）：
   - 维度分段切换：「数量」/「占用空间」（SegmentedButton）。
   - **焦段分布柱状图**（全宽卡片）：7 柱（超广/广角/标准/中焦/长焦/超长焦/未知），柱顶数值，柱下标签（`t.badge`）；最高柱 accent、其余 accentWeak、未知柱斜纹填充（视觉区分「数据缺失」）；点击柱下钻。
   - **机型占比环形图**（卡片）：中心总张数；环段 = 各机型（`cameraMake+cameraModel`）Top5 + 其他；下方图例行（色点 + 机型 + 数量·百分比）；点击环段下钻。
   - 空态：库内无 EXIF 数据时整卡显示说明「未读取到拍摄参数，先完成一次扫描」。

### P7 回收站 TrashScreen

1. 顶栏：「回收站」+ 右溢出（「彻底清空」二次确认）。
2. **保留期横幅**（surface 卡）：「回收站文件保留 30 天，到期自动彻底删除」+ 尾部文字按钮「修改」（→ P8 滚动到保留期项）；有文件临期（≤3 天）时横幅变 dangerWeak 且文案前置「N 个文件即将删除」。
3. **列表行**：缩略图 + 文件名 + 行 2（`t.meta`）：原路径末段 · 删除日期 · **剩余天数**（≤3 天 danger）+ 行尾两个图标钮：`restore_from_trash`（即时恢复 + Snackbar「已恢复到原位置」）/ `delete_forever`（二次确认）。
4. 多选：长按进 BatchActionBar（「恢复」「彻底删除」双按钮）。
5. 空态：「回收站是空的」。

### P8 设置 SettingsScreen

分组列表（标准 M3 ListItem）：
1. **扫描**：扫描目录（子页：目录列表 + 添加/删除）；文件类型白名单（子页：chip 编辑）；「立即全盘重扫」行（点击 → ConfirmDialog → 顶部进度）。
2. **~~压缩~~ 净化（v1.5 改名）**：默认输出方式（每次询问 / 覆盖原图 / 另存副本，单选对话框；语义改为「净化输出方式默认」——覆盖=原图进回收站可逆，另存=`_sanitized` 后缀或 MyPhotoSanitized 统一目录；prefs key 沿用 compress_output_mode 存量兼容）；另存位置（原目录加 `_sanitized` 后缀 / 统一目录，子页选择；原 `_compressed`/MyPhotoCompressed 口径随压缩功能移除）；~~「恢复内置压缩模板」~~（v1.5 移除）。
3. **回收站**：保留期（7 / 30 / 90 天 / 永久，单选对话框）。
4. **模板**：「恢复内置大小模板」。
5. **关于**：版本号；「需求与方案文档」行（仅展示，无操作）。

### P9 处理任务中心 TasksScreen（~~压缩任务中心~~ v1.5 改名；仅净化队列）

1. 顶栏：返回 + 「处理任务」（~~任务中心~~）。
2. **进行中卡片**：当前任务（已完成/总数 + 当前文件名 + 「取消」按钮；~~模板名~~ v1.5 移除——压缩模板功能下线）。
3. **结果列表**：每行 = 缩略图 + 文件名 + 净化行「已移除 XMP / IPTC / MakerNotes / 缩略图（−38 KB）」（`t.num` + `t.meta`）+ 状态标记（成功 / 失败原因）；失败行尾「重试」按钮。~~压缩行「38.2 MB → 1.2 MB（省 37.0 MB）」~~（v1.5 移除）。
4. 顶部汇总行（`t.meta`）：「本次共 N 项 · 成功 · 失败」。~~「· 节省 X GB」~~（v1.5 移除——无压缩口径）。
5. 空态 EmptyState：「暂无处理任务」（原「暂无压缩任务」）。

## 5. 全局组件清单

| 组件 | 规格 | 出现处 |
|------|------|--------|
| `BottomNavBar` | 3 Tab，选中 accentWeak 胶囊包图标，标签 `t.badge`；回收站非空时图标右上 4dp accent 圆点 | 全局 |
| `BatchActionBar` | 深色浮条 #26251F 圆角 16，悬浮底部 16dp；左计数+全选，右操作按钮组（~~相册来源：压缩 + 移入回收站~~ v1.5：仅「移入回收站」）+ 溢出菜单「元数据净化」 | P1/P3/P7 |
| `ConfirmDialog` | M3 AlertDialog：标题 + 说明 + 取消/危险主按钮（danger 文字） | 删除/清空/恢复默认/全盘重扫 |
| ~~`CompressConfirmDialog`~~ | ~~输出方式选择（覆盖原图 \| 另存副本）+ 模板选择 chips + 预估时长行；RAW 项切换「导出为 JPG」文案~~（v1.5：随压缩功能整体移除；输出方式三态策略保留服务净化——MetadataSanitizeDialog 每次弹窗现选，设置页保留默认策略） | ~~P1/P3/P5~~（v1.5 下线） |
| `MetadataSanitizeDialog` | **净化前检测摘要卡**（发现：XMP/IPTC/C2PA/GPS/MakerNotes/缩略图，各带「将移除」danger 徽章）+ 保留说明行（标准拍摄参数 / ICC / Orientation 恒保留）+ 开关（GPS 去除〔默认开〕、内嵌缩略图去除〔默认开〕）+ 输出方式二态（覆盖/另存，每次弹窗现选，预选为设置页默认值；「记住」勾选已按 v1.4 走查裁决移除）；RAW/HEIC 项禁用并提示「暂不支持」；净化文案只承诺「移除清单内的元数据段」 | 净化触发处（P1/P3/P5） |
| `TaskProgressBar` | 顶栏下 2dp 进度槽（扫描/~~压缩~~净化共用，互斥显示；~~压缩态文案「正在压缩 3/20」~~ v1.5：净化态文案「正在净化 3/20」）+ 点击进 P9 | P1 全局 |
| `Snackbar` | 底部浮出（BatchActionBar 之上），单条，3s 自动消失 | 恢复/复制路径等反馈 |
| `EmptyState` | 居中：Material icon 48dp（outline 色）+ 标题 `t.section` + 副文案 `t.meta` + 可选主按钮 | 各列表 |
| `PermissionGate` | 全屏：大图标 + 说明 + 「去授权」accent 主按钮 + 「重新检查」次按钮 | P1 |
| `ScanProgressBar` | 顶栏下 2dp LinearProgressIndicator + 计数文案 | P1 |
| `ExifSheet` | P5 专属 BottomSheet，行式 label/value | P5 |
| `FilterChipRow` | 横向滚动 chip 行（选中 accentWeak/accent 描边） | P2/P4b |

## 6. 状态与异常设计总表

| 状态 | 表现 | 出现处 |
|------|------|--------|
| 首扫进行中 | 顶部进度条 + 计数；网格展示已入库部分 | P1 |
| 增量刷新 | 同上（更短） | P1 |
| 空结果 | EmptyState | P3/P6/P7 |
| 无 EXIF | 详情面板降级说明 | P5 |
| 焦段未知 | UNKNOWN 组显式展示（斜纹柱） | P6 |
| 权限未授予 | PermissionGate 全屏 | P1 首启 |
| 扫描失败/IO 错误 | Snackbar「扫描失败：{原因}」+ 重试按钮 | P1 |
| 删除失败（跨卷等） | Snackbar danger「无法移入回收站：{原因}」，不中断流程 | P1/P3 |
| live 解析失败 | 仅显示静态帧，无 LIVE 徽标 | P5 |
| 预览提取失败 | 占位图标（RAW 灰底 icon） | P1/P5 |

## 7. 手势表

| 手势 | 位置 | 行为 |
|------|------|------|
| 长按 | P1/P3/P7 列表项 | 进入多选（默认勾选该项） |
| 长按拖动 | P4 模板卡片 | 拖拽排序（卡片浮起 + 让位动画，松手回写顺序） |
| 下拉 | P1 顶部 | 增量刷新 |
| 双击 | P5 大图 | 2x 缩放切换 |
| 双指 | P5 大图 | 缩放 1x–5x，超界回弹 |
| 左右滑 | P5（图片未缩放时） | 上/下一张 |
| 下滑 | P2/P5 Sheet | 关闭 |
| 长按 | P5 文件路径行 | 复制路径 |

## 8. 页面 ↔ 方案书功能 ↔ 验收标准映射

| 页面 | 方案书功能（§4） | 验收 |
|------|------------------|------|
| P1 | #1 扫描索引 / #2 网格浏览 / #13 批量 | AC1 |
| P2 + P3 | #3 筛选引擎 / #5 格式日期筛选（含焦段维度） | AC2 |
| P4 + P4b | #4 模板管理（~~+ P4c #15 发布压缩模板~~ v1.5 移除） | AC8（~~AC11、AC12 作废~~） |
| P5 | #6 RAW 预览 / #7 live 图 / #8 视频 / #9 EXIF / ~~#14 压缩（单张入口）~~（v1.5 移除）/ #16 元数据净化（more 菜单） | AC3 / AC4 / AC6 / AC10 / AC13 |
| P6 | #10 空间占用 / #11 拍摄分析 | AC9 |
| P7 | #12 回收站 | AC5 |
| P9 | ~~#14 压缩 +~~ #16 净化（队列/结果/重试） | AC13（~~AC11、AC12 作废~~） |
| P8 | 约束项（扫描目录/保留期/白名单/恢复默认） | — |

## 9. Compose 实现提示（约束级）

- 导航：单 Activity + Navigation-Compose；底部 3 Tab 为顶层 destination，P2–P8 均从相册 Tab 出栈入栈；P3 是共享 destination（P2/P6 两处导航）。
- P2 用 `ModalBottomSheet`；P5 EXIF 用 `BottomSheetScaffold` 或同组件半屏态。
- 列表/网格：Paging 3 + `LazyVerticalGrid`（P1）/`LazyColumn`（P3/P7）；分组头用 grid 的 span 全宽 item。
- 图表：P6 两图各一个 `Canvas` composable + 点击命中检测（柱 = x 区间；环 = 极角反算），数据经 `StatsRepository` Flow。
- 拖拽排序：P4 用 `sh.calvin.reorderable` 的 `ReorderableLazyColumn`（长按拖起 + `ReorderableItem` 浮起态），落点后 Repository 批量回写 sortIndex（D19）。
- 角标/胶囊等常量直接引用 §2 令牌名（`MyPhotoTheme` 中定义 `ExtendedColors`，不依赖 Material 默认色板硬编码）。
- 深色主题：仅切换令牌值（§2.1 深色列），布局零分支。

---

*本规格与《MyPhoto-UI设计稿.html》一一对应；实现时以本文件为准，设计稿仅作视觉参照。修订需同步两文件并更新版本号。*
