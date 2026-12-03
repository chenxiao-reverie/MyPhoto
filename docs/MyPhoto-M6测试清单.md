# MyPhoto · M6 压缩与发布模板真机测试清单

> 版本：v1.0（2026-12-02）· 对应 APK：app-debug.apk（M6，versionName 0.6.0-M6；单测 166/166）
> 验收结果：**M6-T0 Gate 通过 + AC11 图片部分真机通过 + M6-T4/T5 队列真机通过（串行/失败继续/线程 bug 修复）+ RAW 导出真机通过**；AC12 分辨率与模板方向一致性为**部分通过**（见 T-12）
> **真机约束**：所有输入均为自制样本（复制自已有照片/视频到 `/sdcard/Pictures/MyPhotoM6/`，只读原文件），验证后目录已删除；小米系统「最近删除」产生的 4 个测试副本也已清理；DCIM+Pictures 文件数 4162 → 4163（+1 为系统媒体库刷新计数，无自制样本残留）
> 设备：小米 15 Ultra（澎湃 OS 4，Android 15）· 全程 logcat FATAL EXCEPTION = 0

## 0. Gate 卡（M6-T0）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-01 | Transformer 硬件转码可用性 ⭐ | ✓ | debug-only `TransformerSpikeActivity` 真机：标准 H.264 3.30MB → H.264 6.88MB，`onCompleted` 成功、4.8s；A10 假设成立，继续 M6 |
| T-02 | 杜比视界限制 | ✓（已知限制） | 48MB 4K/60 `video/dolby-vision` 源报 `7001 Muxer error`；标准 H.264 同机成功 → 判定 DV profile 不支持，正式队列前置识别跳过（M6-T4 已落实） |

## 1. 图片压缩（AC11，M6-T1/T2/T3）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-03 | 小红书模板压缩 ⭐ | ✓ | 自制样本 7.5MB JPG → 模板（宽1080/q85/≤1500KB）→ **1080×1440 / 282KB**，落入目标体积 |
| T-04 | EXIF 方向回写 | ✓ | 输出 JPEG 的 EXIF：`orientation=upper-left`（NORMAL）、`software=MyPhoto-compress`；不再二次旋转 |
| T-05 | 输出三态设置 | ✓（单测） | `CompressOutputSettingsTest` 4 项：ASK/OVERWRITE/SAVE_AS 与另存位置持久化，Flow 与 sync 一致 |
| T-06 | 覆盖模式原图进回收站 | ✓（单测 + 代码） | `CompressOutputPolicy.prepareOverwrite` 调 `TrashRepository.moveToTrash`（M4 已真机验证可逆），真机未重复构造覆盖场景 |
| T-07 | P4c 模板 CRUD | ✓（单测） | 新建 trim/末位 sortIndex、编辑保留 isBuiltin+sortIndex、删除；校验 5 项（质量40–95/SCALE/码率） |
| T-08 | 批量压缩入口 UI | 待用户走查 | P1/P3 批量栏「压缩」按钮已启用，点后弹确认框并入队；设备锁屏期间未能完成 UI 点击走查 |
| T-20 | 弹窗语义（走查纠正后真机复验） ⭐ | ✓ | 真机走查：弹窗输出方式**仅「覆盖原图 / 另存副本」两项**（“每次询问”归设置页策略）；勾「记住此方式」出现说明「下次按『另存副本』直接执行」；确定后 `compress_output_mode=SAVE_AS` 持久化；**再次点压缩不再弹窗、直接入队**（产物 `_compressed_compressed.jpg` 生成）；随后经设置页改回「每次询问」（3 项可选）并清空任务记录，测试产物已删 |

## 2. 视频队列与任务中心（AC12，M6-T4/T5）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-09 | 串行队列 + 失败继续 ⭐ | ✓ | `QueueSpikeActivity` 入队 2 项（有效 mp4 + 不存在 mp4）：`valid.mp4:RUNNING → SUCCESS`，随后 `bad.mp4:FAILED(无法读取视频编码…)`；done=1/failed=1，失败不中断 |
| T-10 | Worker 前台通知 | ✓（代码 + 日志） | `CompressWorker` dataSync 前台服务（`compress` channel, id 1003），扫描期同类机制 M1/M4 已验 |
| T-11 | Transformer 线程 bug 修复 ⭐ | ✓ | 首轮真机失败 `IllegalStateException: Transformer is accessed on the wrong thread`（IO 线程构建）→ 改为 `withContext(Dispatchers.Main)` 构建/启动 → 复验 SUCCESS |
| T-12 | 视频分辨率符合模板 | **部分** | 抖音模板 1080×1920；源（1440×3200 带旋转）转码后显示 1920×864——缩放 effect 已生效（从 3200×1440 缩到 1920×864），但旋转方向导致与模板目标方向不一致。记录台账 §9.3，待 M8 调优旋转处理；码率/播放/队列均正常 |
| T-13 | 任务中心 P9 | ✓（单测） | 队列 5 项：去重/串行/失败继续/重试/持久化（SharedPreferences JSON）；进行中卡+结果行+汇总+清空已完成 UI 待用户走查 |

## 3. RAW 导出（M6-T6）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-14 | A7C ARW 导出 JPG ⭐ | ✓ | `ExportJpgSpikeActivity`：DSC09844.ARW（49MB）→ 内嵌预览 **1616×1080** → 导出 1080×1616 JPG（按 Orientation 转正）/ 386KB；q90；弹窗明示分辨率 |
| T-15 | P5 more 菜单 | 待用户走查 | RAW 项「导出为 JPG…」+ 分辨率明示，普通项「压缩…」已接线；设备锁屏期间未完成点击走查 |

## 4. 回归与清理

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-16 | 全量单测 | ✓ | 166/166，0 failure / 0 error |
| T-17 | assembleDebug | ✓ | BUILD SUCCESSFUL |
| T-18 | logcat 巡检 | ✓ | 全程 FATAL EXCEPTION = 0 |
| T-19 | 样本清理 | ✓ | `/sdcard/Pictures/MyPhotoM6/` 已删；小米「最近删除」4 个测试副本已删；用户文件零改动 |

## 5. 证据命令

```bash
ADB=~/Library/Android/sdk/platform-tools/adb
# Gate
$ADB shell am start -n com.chenxiao.myphoto/.spike.TransformerSpikeActivity --es input /path/in.mp4 --ei bitrate 4000000
$ADB logcat -d -s TransformerSpike:I
# 图片压缩
$ADB shell am start -n com.chenxiao.myphoto/.spike.ImageCompressSpikeActivity --es input /path/in.jpg --es output /path/out.jpg --ei targetKb 1500
$ADB logcat -d -s ImageCompressSpike:I
# RAW 导出
$ADB shell am start -n com.chenxiao.myphoto/.spike.ExportJpgSpikeActivity --es input /path/in.ARW --es output /path/out.jpg
$ADB logcat -d -s ExportJpgSpike:I
# 队列
$ADB shell am start -n com.chenxiao.myphoto/.spike.QueueSpikeActivity --es input /path/in.mp4
$ADB logcat -d -s QueueSpike:I
```
