# MyPhoto · M5 统计中心真机测试清单

> 版本：v1.1（2026-12-02）· 对应 APK：app-debug.apk（M5 debug，versionName 0.5.0-M5；单测 142/142）
> 验收结果：**adb 自动走查通过（2026-12-02 13:06–13:10，小米 15 Ultra / 澎湃 OS）**；✓ = 实测确认（uiautomator 文本 + 截图 + sqlite 核对），部分 = 代码确认但未逐帧观察，N/A = 本机数据不具备条件
> 测试目标：M5-T1（聚合与 SQL 手工核对一致、5 万级 ≤5 秒）/ M5-T2（AC9 图表：双维度、7 柱、Top5+其他环图、400ms 生长）/ M5-T3（AC9 下钻：柱/环段/类别/文件夹 → P3 预置筛选，P2 焦段 chips）
> 设备：小米 15 Ultra（澎湃 OS 4，Android 15）· 台账对应：§9.1 M5-T1/T2/T3、§9.4 AC9
> **真机约束**：全程只读观察（UI 点击下钻 + 只读 sqlite），未删除/移动任何用户文件，未执行批量操作

## 0. 冒烟与升级前置

| # | 测试项 | 步骤 | 通过判据 / 结果 |
|---|--------|------|---------|
| T-01 | 覆盖安装 ✓ | `adb install -r` 从 0.4.0-M4 覆盖装 0.5.0-M5 | 成功；`versionName=0.5.0-M5`；启动即有网格（索引不丢），无需重扫 |
| T-02 | 三 Tab 回归 ✓ | 相册/统计/回收站来回切换 | 不崩溃；统计顶栏「统计中心」+ 分段「空间占用/拍摄分析」；底栏回收站圆点行为不变 |
| T-03 | logcat 巡检 ✓ | 全程后 `adb logcat -d \| grep -c "FATAL EXCEPTION"` | **0** |
| T-04 | 权限与索引 ✓ | 安装后首次启动出现 PermissionGate → `appops set MANAGE_EXTERNAL_STORAGE allow` → 「我已授权，重新检查」 | 自动增量扫描约 36s 完成，2,432 项；统计页随后可读，无假数据 |

## 1. 空间占用（M5-T1）

| # | 测试项 | 步骤 | 通过判据 / 结果 |
|---|--------|------|---------|
| T-05 | 总览卡 ⭐ ✓ | 统计 → 空间占用 | UI「2,432 / 20.4 GB」；sqlite `COUNT=2432, SUM=21,923,005,155`（=20.4 GB）完全一致 |
| T-06 | 类别行 ✓ | 同上 | 照片 2,340 项 19.4 GB / live 87 项 864.8 MB / RAW 4 项 118.6 MB / 视频 1 项 45.8 MB；数量合计 2,432，大小合计与总览一致；占比条按大小归一化；回收站项未计入 |
| T-07 | 类别下钻 ⭐ ✓（AC9） | 点「RAW」行 | P3 标题「RAW · 4 项」、摘要「4 项 · 共 118.6 MB」；4 项均为 ARW/DNG；返回回统计页且 Tab 保持「空间占用」 |
| T-08 | 文件夹 Top10 ✓ | 同上 | 降序：宝贵时光 14.7 GB / 1,639 项 > Camera 5.1 GB / 702 项；占比条与大小一致 |
| T-09 | 文件夹下钻 ✓ | 点「宝贵时光」行 | P3「宝贵时光 · 1,639 项 · 14.7 GB」；sqlite 同 parentDir `COUNT=1639, SUM=15,760,259,458` 一致 |

## 2. 拍摄分析（M5-T2 / AC9）

| # | 测试项 | 步骤 | 通过判据 / 结果 |
|---|--------|------|---------|
| T-10 | 维度切换 ⭐ ✓ | 「数量」/「占用空间」 | 柱顶：724→6.5 GB、466→4.0 GB、497→3.1 GB；图例 526→5.5 GB、1,573→13.2 GB；柱高按维度重归一，最高柱仍 accent |
| T-11 | 焦段柱状图 ⭐ ✓ | 观察 7 柱 | 数值 28 / 724 / 327 / 379 / 466 / 11 / 497，合计 **2,432 = 文件总数**；最高柱（广角）accent、其余 accentWeak、未知柱斜纹；柱顶数值与柱下 `t.badge` 标签完整可见 |
| T-12 | 400ms 生长动画 部分 | 代码 `Animatable(0f)→tween(400)` 一次；未逐帧录屏 | 静态进入/切换维度后均可正确渲染；逐帧时长未验证 |
| T-13 | 焦段下钻 ⭐ ✓（AC9） | 点「长焦」柱 | P3「长焦 · 466 项 · 4.0 GB」；sqlite `focalBand='TELE'` → `COUNT=466, SUM=4,322,372,482` 一致 |
| T-14 | 未知柱下钻 ⭐ ✓ | 点「未知」柱 | P3「未知 · 497 项 · 3.1 GB」；sqlite `focalBand IS NULL/''/'UNKNOWN'` → 497 一致（覆盖 NULL 与空串两态） |
| T-15 | 机型环形图 ⭐ ✓ | 观察环图与图例 | Top5 + 其他（6 片）：Xiaomi 15 Ultra 1,573/65%（13.2 GB）、SONY ILCE-7C 526/22%、未知机型 264/11%、Xiaomi 13 54/2%、Xiaomi 2211133C 6/0%、其他 9/0%；合计 2,432、百分比合计 100%；中心显示 2,432 |
| T-16 | 环段/图例下钻 ⭐ ✓（AC9） | 点 SONY 图例行；再点「其他」 | SONY → P3「526 项 · 5.5 GB」，sqlite `cameraMake='SONY' AND cameraModel='ILCE-7C'` → 526 / 5,913,600,292 一致；其他（5 个机型合并 refs）→ 9 项，一致 |
| T-17 | 无 EXIF 空态 N/A | 库内有 EXIF | 本机 2,432 项中 264 项无机型、497 项无等效焦距，未知组显式展示；「全库无 EXIF」空态由代码分支覆盖，未构造空库 |
| T-18 | 深浅色主题 ✓ | 系统切深色后重进统计 | 柱图/环图/未知斜纹在深色卡上清晰；图例不溢出；切回浅色正常（截图 `/tmp/m5-stats-dark.png`） |

## 3. P2 焦段 chips 与回归

| # | 测试项 | 步骤 | 通过判据 / 结果 |
|---|--------|------|---------|
| T-19 | 焦段 chips ✓ | 相册 → tune → 点「广角」 | 面板显示 6 档 chips（超广/广角/标准/中焦/长焦/超长焦，超长焦在折叠下方）；选中「广角」与 sqlite `focalBand='WIDE'` → 724 一致；条件保留、计数联动 |
| T-20 | M2/M3/M4 回归 部分 | 相册网格、P3 结果页、模板胶囊、P2 面板抽查 | 均无崩溃/布局异常；EXIF 面板与回收站行操作本轮未重复走查（沿用 M3/M4 结论） |
| T-21 | 响应时间 ✓ | 进入统计 → 图表可见；点柱 → P3 首屏 | 本库 2,432 项即时响应；5 万级以单测 112ms 为准（≤5 秒 DoD） |
| T-22 | 数据安全核对 ✓ | 全程未执行任何写文件/删除操作，仅 UI 只读下钻 + `run-as cat` 只读 DB | 用户照片视频零触碰；DCIM+Pictures 文件数 4,159（与本次操作前一致，期间无样本写入） |

## 4. 证据与命令

```bash
ADB=~/Library/Android/sdk/platform-tools/adb
$ADB install -r app/build/outputs/apk/debug/app-debug.apk
$ADB shell dumpsys package com.chenxiao.myphoto | grep versionName     # 0.5.0-M5
$ADB exec-out run-as com.chenxiao.myphoto cat databases/myphoto.db > /tmp/m5-myphoto.db
sqlite3 /tmp/m5-myphoto.db "SELECT COUNT(*), SUM(sizeBytes) FROM media_items WHERE trashed=0;"
sqlite3 /tmp/m5-myphoto.db "SELECT COALESCE(NULLIF(focalBand,''),'UNKNOWN'), COUNT(*) FROM media_items WHERE trashed=0 GROUP BY 1;"
sqlite3 /tmp/m5-myphoto.db "SELECT COALESCE(cameraMake,''), COALESCE(cameraModel,''), COUNT(*) FROM media_items WHERE trashed=0 GROUP BY 1,2 ORDER BY 3 DESC;"
$ADB logcat -d | grep -c "FATAL EXCEPTION"                             # 0
```

截图：`/tmp/m5-stats-shooting.png`（修复前）、`/tmp/m5-stats-fixed2.png`（浅色）、`/tmp/m5-stats-bytes.png`（占用空间维度）、`/tmp/m5-stats-dark.png`（深色）。
真机回归修复：① 页内 Tab 未 `fillMaxWidth()` 导致「空间占/拍摄分」截断 → 补满宽；② 图例长机型名与数值挤压 → label `weight + Ellipsis`；③ EXIF Make 前缀重复（Xiaomi Xiaomi 15 Ultra）→ `cameraLabel` 去重。
