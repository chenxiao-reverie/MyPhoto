# MyPhoto · M4 回收站真机测试清单

> 版本：v1.0（2026-12-02）· 对应 APK：app-debug.apk（M4 debug，commit 2fa7b2f；单测 127/127）
> 验收结果：**adb 自动冒烟通过（2026-12-02 12:23–12:47，小米 15 Ultra / 澎湃 OS）**；标 ✓ 的项已由自动走查确认（截图 / dumpsys / 文件系统核对 / logcat 无 FATAL），未标的项待用户手动走查后补记
> **真机约束（用户要求）**：测试不得删除 11 月 30 日及之前的照片 → 全程只用自制样本：`/tmp/raw_preview_check.jpg` 复制为 `MyPhoto_M4_trash_01~04.jpg` 推到 `Pictures/MyPhotoM4/`（无 EXIF、日期=今天），验证后已清理；DCIM/Pictures 文件数核对：基线 4165 → 结束 4160（少的 5 个 = 4 个自制样本 + 1 个 M3 遗留在小米「最近删除」的测试视频副本），用户文件 11/30 8 项、12/1 3 项、12/2 7 项前后不变
> 测试目标：M4 两张任务卡 DoD（M4-T1 AC5 全链路无数据丢失；M4-T2 改短保留期可观察到删除通知）
> 设备：小米 15 Ultra（澎湃 OS 4，Android 15）· 台账对应：M4-T1 / M4-T2 真机验收项
> 结果记录方式：每项标 ✓ / ✗ / 部分；✗ 按 §7 格式记录后回填《MyPhoto-AI开发任务书》§9.3

## 0. 冒烟与升级前置

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-01 | 覆盖安装 ✓ | `adb install -r` 直接装 M4 APK 覆盖 0.3.0-M3（不卸载） | 装机成功；**索引不丢**：启动即有网格（今天 11 项含 4 个新样本，无需全盘重扫），回收站/统计 Tab 正常 —— 已确认（同机 debug key；M3 遗留的 T-01「覆盖安装索引不丢」至此补验通过） |
| T-02 | 三 Tab 回归 ✓ | 相册 / 统计 / 回收站来回切换；相册多选移入 | 不崩溃；M2/M3 路径行为不变；底栏回收站圆点随回收站空/非空显隐 |
| T-03 | logcat 巡检 ✓ | `adb logcat -d \| grep -c "FATAL EXCEPTION"` 跑完全部项 | 0 |

## 1. 回收站核心（AC5 ⭐ M4-T1）

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-04 | 单项移入 ✓ | 相册长按样本 01 → 「移入回收站」 | Snackbar「已移入回收站 1 项」；网格即时少 1、今天 11→10 项；底栏回收站圆点亮；`Android/media/com.chenxiao.myphoto/trash/` 出现同名文件 + `.nomedia`；原路径文件不存在 |
| T-05 | P7 列表行 ✓ | 回收站 Tab | 顶栏「回收站」+ 右溢出；行 = 56dp 缩略图（真实画面）+ 原文件名 + 行 2「原目录末段 · 删除日期 · 剩余天数」+ 行尾 恢复 / 彻底删除 两图标钮；行 2 过长时折两行，剩余天数完整可见 |
| T-06 | 单项恢复 ⭐ ✓ | 行尾「恢复」钮 | Snackbar「已恢复到原位置」；文件回到原路径且 **mtime 保留**（11:56）；回收站空态；相册网格回到原位置；底栏圆点灭 |
| T-07 | 恢复冲突「(恢复)」后缀 ✓（单测） | 原路径被同名新文件占用时恢复 | 落为 `名(恢复).ext`，占用文件与占用行不受影响，绝不覆盖 —— `TrashRepositoryTest` 已覆盖；真机未构造同名冲突 |
| T-08 | 批量移入 + 多选恢复 ⭐ ✓ | 相册多选 3 项移入 → P7 长按首行 → 「全选」→ 浮条「恢复」 | 浮条「已选 3 项」+「恢复」「彻底删除」「取消」；恢复后 3 个文件全部回原位，Snackbar「已恢复 3 项到原位置」，空态；录屏 45s 逐帧核对 |
| T-09 | 单项彻底删除 ✓ | 行尾「彻底删除」→ 弹窗 → 确认 | 弹窗「彻底删除这个文件？「文件名」将从回收站永久删除，无法恢复。」取消 / danger 彻底删除；确认后文件与行均消失，Snackbar「已彻底删除 1 项」 |
| T-10 | 彻底清空 ✓ | 顶栏溢出「彻底清空」→ 弹窗 → 确认 | 溢出项 danger 色；弹窗「清空回收站？回收站中的 N 个文件将被永久删除」；确认后 trash 目录只剩 `.nomedia`，Snackbar「回收站已清空（N 项）」 |
| T-11 | 系统媒体库同步 ✓ | 移入后 / 恢复后 `content query` MediaStore | 移入后原路径的 MediaStore 行消失、trash 路径无行（`.nomedia` 生效，系统相册不可见 R4）；恢复后原路径行重新出现（同 id 2439），系统相册可见 |
| T-12 | 失败不中断 ✓（单测） | 回收站文件缺失时恢复 | 失败项计入 failed 并带原因，成功项照常恢复，失败行保持 trashed —— 单测覆盖；真机未构造缺失文件 |
| T-13 | 空态 ✓ | 回收站为空 | 居中「回收站是空的」+ 副文案「删除的文件会在这里保留 30 天」（随保留期变化：7 天 / 永久文案均验证） |
| T-14 | 不碰回收站外的行 ✓（单测） | `deleteForever` 传入活跃 id | 活跃行与文件原封不动 —— 单测「彻底删除不触碰回收站外的行」覆盖 |

## 2. 保留期（M4-T2）

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-15 | 保留期横幅 ✓ | 回收站有文件 | surface 卡 + 1px 细线「回收站文件保留 30 天，到期自动彻底删除」+ 尾部「修改」 |
| T-16 | 修改保留期 ✓ | 横幅「修改」→ 单选对话框 | 「回收站保留期」7 天 / 30 天 / 90 天 / 永久（当前项选中）；点「7 天」即生效关闭，横幅与行即时改为 7 天 |
| T-17 | 剩余天数 ✓ | 行 2 | 「剩余 7 天」；回拨 5 天后「剩余 2 天」且 **danger 加粗**；永久时「永久保留」 |
| T-18 | 临期横幅 ✓ | 有文件剩余 ≤3 天 | 横幅变 dangerWeak、文案前置「1 个文件即将删除。」 |
| T-19 | 临期通知 ✓ | 同上，下拉通知栏 | 通知「1 个文件即将从回收站删除 / 回收站保留期 7 天，1 个文件将在 3 天内自动彻底删除。打开回收站可恢复。」（channel trash，id 1002） |
| T-20 | 到期删除通知 ⭐ ✓（DoD） | 溢出「调试：最早项回拨 9 天」；另一轮：永久下回拨 9 天 → 改回 7 天 | 文件与行删除、回收站空态；通知「回收站到期清理 / 1 个文件已超过回收站保留期，已彻底删除」（id 1003）。两条路径均观察到 → **「改短保留期可观察到删除通知」DoD 通过** |
| T-21 | 每日 Worker 排期 ✓ | `dumpsys jobscheduler \| grep myphoto` | WorkManager SystemJobService 周期任务已排期，下次 +23h57m（24h 周期 KEEP）；启动与改保留期另有即时检查 |
| T-22 | 通知权限请求 ✓ | 回收站首次有文件 | 系统弹窗「允许 MyPhoto 发送通知？」→ 始终允许 → `POST_NOTIFICATIONS: granted=true`；只弹一次（标记后不再弹） |
| T-23 | 永久保留 ⭐ ✓ | 保留期改「永久」→ 回拨 9 天 | 横幅「回收站文件将永久保留，直到手动彻底删除」、行「永久保留」；回拨 9 天后 **文件仍在**，无删除、无通知 |
| T-24 | 临期提醒去重 ✓ | 20h 内第二次进入临期（回拨 5 天） | 横幅仍 dangerWeak，但 **不再重复发** 临期通知（dumpsys 无新 1002 记录） |
| T-25 | 验证后复位 ✓ | 改回 30 天、清空回收站、删除样本 | 横幅 / 空态文案回到 30 天；trash 目录只剩 `.nomedia`；样本目录删除；小米「最近删除」中的样本副本一并清除 |

## 3. 回归与稳定性

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-26 | M3 回归 | 详情页打开 / 返回、EXIF 面板、模板页 | 行为不变（本轮仅抽查相册网格、详情入口无崩溃；过渡与 EXIF 面板待用户走查） |
| T-27 | 数据安全核对 ⭐ ✓ | 文件系统计数 + MediaStore 行核对 | 用户文件零变化：11/30 8 项、12/1 3 项、12/2 7 项前后一致；MediaStore 无 MyPhoto_M4 残留行；M2 遗留 3 条陈旧行（§9.3）未动 |
| T-28 | 小米系统副作用 ✓ | 移入回收站时观察通知栏 | 系统弹「提示：照片和视频被删除」——纯 `adb mv` 移出 Pictures 同样触发，属系统对媒体目录的 FileObserver 行为，非本 APP 所致；移入回收站**不会**在小米「最近删除」留下副本（仅 `adb rm` 删除的样本出现副本，已清除） |

## 4. 样本与命令

```bash
ADB=~/Library/Android/sdk/platform-tools/adb
# 自制样本（无 EXIF、日期=今天；不要用真实照片）
mkdir -p /tmp/m4files && for i in 01 02 03 04; do cp /tmp/raw_preview_check.jpg /tmp/m4files/MyPhoto_M4_trash_$i.jpg; done
$ADB shell 'mkdir -p /sdcard/Pictures/MyPhotoM4'
for i in 01 02 03 04; do $ADB push /tmp/m4files/MyPhoto_M4_trash_$i.jpg /sdcard/Pictures/MyPhotoM4/; done
# 启动 APP 自动增量扫描（或下拉刷新）→ 样本出现在「今天」首行

# 回收站目录 / .nomedia
$ADB shell 'ls -la /sdcard/Android/media/com.chenxiao.myphoto/trash/'

# MediaStore 行（移入后应无 trash 路径行；恢复后原路径行回来）
$ADB shell content query --uri content://media/external/images/media --projection _display_name:_data | grep MyPhoto_M4

# 通知与 Worker 排期
$ADB shell cmd statusbar expand-notifications   # 截图后 cmd statusbar collapse
$ADB shell dumpsys notification --noredact | grep -E "id=100[23]|android.title=|android.text=" | grep -A2 chenxiao
$ADB shell dumpsys jobscheduler | grep -A3 "com.chenxiao.myphoto/androidx.work"
$ADB shell dumpsys package com.chenxiao.myphoto | grep "POST_NOTIFICATIONS: granted"

# 清理（样本目录、小米最近删除副本、MediaStore 行）
$ADB shell 'rm -rf /sdcard/Pictures/MyPhotoM4; rm -f /sdcard/DCIM/.globalTrash/.MyPhoto_M4_*.jpg'

# 单测
cd /Users/junqiaolv/Documents/00-Projects/01-application/Android/MyPhoto
./gradlew :app:testDebugUnitTest --offline -q     # 127/127（TrashRepositoryTest 12 + TrashRetentionTest 6）
```

## 5. 待用户走查

- 真实照片（12/1 截图或今日照片）移入 → 恢复的「数据安全感」体感；是否接受「移入时系统弹『照片和视频被删除』提示」（系统行为，无法关闭）。
- 回收站 Tab 的视觉密度（行高 / 图标钮 / 横幅）是否符合预期。
- 是否清理 M2 遗留的 3 条 MediaStore 陈旧行（§9.3，不影响本 APP）。
- 卸载应用会连带删除回收站目录（方案书路径口径），是否接受 / 是否二期换目录（§9.3）。
