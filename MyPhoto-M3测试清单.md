# MyPhoto · M3 格式补全 + EXIF 真机测试清单

> 版本：v1.2（2026-12-02）· 对应 APK：app-debug.apk（0.3.0-M3；单测 113/113，含两项真机 spike）
> 验收结果：**adb 自动冒烟通过（2026-12-02 10:45–11:08，小米 15 Ultra / 澎湃 OS）**；标 ✓ 的项已由自动走查确认（截图 + logcat 无 FATAL），未标的项待用户手动走查后补记
> 回归轮（11:30–11:45）：用户走查反馈「位置展开跳回顶部」「返回过渡不自然」两项已修复并录屏逐帧验证（见 §9.3）；用户补拍的小米 DNG / 杜比视界视频样本一并验证
> 样本：RAW spike 2 个 ARW（DSC06184 / DSC09844，1616×1080，TIFF 路径，Orientation=8 已注入 EXIF）+ 2 个小米专业模式 DNG（IMG_20261202_112255/112256.dng，4096×3072 内嵌预览，TIFF 路径，Orientation=6 已注入）；live spike 7 张动态（6 张小米原生 GCAMERA_CONTAINER + 1 张微信导出 MICROVIDEO）+ 5 张普通 JPG（0 误判）
> 测试目标：M3 五张任务卡 DoD（真机项）+ AC3（RAW 预览）+ AC4（live 识别与播放）+ AC6（视频播放）+ AC10（EXIF 面板）
> 设备：小米 15 Ultra（澎湃 OS 4）· 台账对应：M3-T1/T2/T3/T4/T5 真机验收项
> 结果记录方式：每项标 ✓ / ✗ / 部分；✗ 按 §7 格式记录后回填《MyPhoto-AI开发任务书》§9.3

## 0. 冒烟与升级前置

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-01 | 覆盖安装 | 直接安装新 APK（不卸载旧版） | 装机成功；**M1 索引不丢**（schema 未变，无需全盘重扫）；网格照常 —— **部分**：手机上的 M2 包由另一台电脑的 debug key 签名，`INSTALL_FAILED_UPDATE_INCOMPATIBLE`，用户卸载后全新安装（0.3.0-M3）启动正常；覆盖安装场景留待下次发版验证 |
| T-02 | 三 Tab 回归 | 切 相册/统计/回收站；跑一遍 M2 清单 T-03/T-07/T-29 | 不崩溃；M2 路径行为不变 |

## 1. RAW 嵌入预览（AC3 ⭐ M3-T1）

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-03 | A7C ARW 网格 ✓ | 主页滚到 DSCxxxxx.ARW；筛选 RAW → 网格模式 | 格子显示相机内嵌 JPEG 预览（非灰底占位 icon）；滚动无明显卡顿 —— 已确认：筛选 RAW 命中 2 项，缩略图为内嵌预览，竖拍 DSC06184 方向正确 |
| T-04 | 小米 DNG 网格 ⭐ ✓ | 专业模式 DNG 样本同上 | 同上；两种 RAW 均命中 —— 用户补拍 `DCIM/Camera/Raw/IMG_20261202_112255/112256.dng`：网格格显示内嵌预览（非占位 icon）、带 RAW 角标；详情页预览竖向正确 |
| T-05 | **RAW spike 样本** ⭐ ✓ | `adb pull` 2 个 ARW + 2 个 DNG 到 `~/myphoto-samples/raw/`，运行 `RawPreviewExtractor` 的样本校验（见 §6 命令） | 4/4 提取成功：ARW 均 1616×1080、offset 135330、JPEG 276127 / 630932 字节、Orientation=8；DNG 均 4096×3072、offset 7030916 / 7540936、JPEG 5242144 / 5972319 字节、Orientation=6；四个文件 viaFallback=false 且均已注入 Exif APP1 |
| T-06 | ARW 详情页 ✓ | 点开 ARW | 显示预览；双击 2x / 双指缩放 / 左右滑切到相邻图正常 —— 预览显示且竖拍方向正确已确认；缩放手势待手动 |
| T-07 | P3 列表行 RAW ✓ | 筛选 RAW → P3 列表模式 | 56dp 缩略图为内嵌预览；元数据行（大小/分辨率）正确 —— 已确认（47.2 MB · 2026-08-25 · ARW） |
| T-08 | 预览缓存 ✓ | 同一 ARW 二次打开；`adb shell ls -la /data/data/com.chenxiao.myphoto/cache/raw_preview/` | 二次秒出；目录有 `<sha1>.jpg`；改文件后（dateModified 变）重新提取 —— `run-as` 确认 2 个 `<sha1>.jpg`，字节数与 spike 报表一致 |
| T-09 | 提取失败降级 | 把任意文本改名 `.arw` 放入相册目录重扫 | 网格占位 icon、详情占位 icon，不崩溃；logcat 无 FATAL |

## 2. live 识别 + 播放（AC4 ⭐ M3-T2/T3）

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-10 | 重新扫描 | 设置/下拉刷新触发全量或增量扫描 | live 图主页角标 LIVE + 详情页 LIVE 徽标常显；普通照片无 LIVE |
| T-11 | **live spike 样本** ⭐ ✓ | 相机拍 5 张动态照片 + 5 张普通照片 → `adb pull` 到 `~/myphoto-samples/live/` → 运行 `LiveSamplesSpikeTest`（见 §6 命令） | 识别率 100% —— 7/7 动态样本识别（6 GCAMERA_CONTAINER + 1 MICROVIDEO），offset 与全文件暴力扫描的 ftyp 位置逐一相等；5/5 普通 JPG 零误判；格式分布记入台账 §9.3 |
| T-12 | 播放链路 ⭐ ✓ | 详情页点 play_circle | 圆角卡片内自动播放（有声）；播完自动回静帧；播放中按钮变 close，点 close 立即回静帧 —— MVIMG_20261005_154116：1 s 时在圆角卡片内播放、按钮变 ✕，播完回静帧；close 手动项待走查 |
| T-13 | 播放中翻页 | 播放中左右滑到相邻图 | 立即停止、无串音；翻回不自动重播（需再点播放） |
| T-14 | 退后台/锁屏 | 播放中按 Home / 锁屏 | 停止播放；回前台停留在静帧 |
| T-15 | 提取缓存 ✓ | 播放过后 `adb shell ls cache/live_video/`；二次点播 | 有 `<sha1>.mp4`（可 `adb pull` 出来用系统播放器验证可播）；二次秒开 —— `run-as` 确认 `ffb43d72….mp4` = 2506924 字节（= XMP Item:Length），cat 出来 ftyp 完整 |
| T-16 | GainMap 尾段（R1）✓ | 若库内有 UltraHDR 动态照片（照片详情见「HDR」标识）→ 播放 | 仍可播放（级 4 降级 + box 链裁尾）；无则记「无样本」 —— 小米 MVIMG 自带 `hdrgm:Version` + **GainMap Container Item（带 Item:Length）**，实测 MP4 仍在文件尾、级 1 按 Mime 选视频项命中（旧逻辑会误取 GainMap 的 Length）|
| T-17 | 普通照片误判 ✓ | 抽 20 张普通 JPG/HEIC 看 LIVE 角标 | 0 误判 —— spike 5/5 普通 JPG 未判 live；主页普通照片无 LIVE 角标 |

## 3. 视频播放（AC6 M3-T4）

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-18 | 自动播放 ⭐ ✓ | 滑到视频页 | 自动播放有声；控制器显示：底部白色进度条 + 当前/总时长；可拖动、可暂停 —— 手机无在库视频，临时推入动态照片中的真实 MP4（2.5 s，小米相机 H.264）到 DCIM/Camera 验证后已删除；自动播放、控制器（上一首/快退 5/暂停/快进 15/下一首、00:02 · 00:03）正常。回归轮补验用户自拍 `VID_20261202_111939_DOLBY.mp4`（4 s，杜比视界）：`c2.qti.dv.decoder` 硬解正常、播完停在末帧、控制器可重播 |
| T-19 | 翻页暂停/续播 | 滑走再滑回；退后台再回 | 翻走暂停，翻回续播；退后台暂停、回前台续播 |
| T-20 | 视频页左右滑 ⭐ ✓ | 在视频画面上横向拖动 | 能翻页（PagerFriendlyPlayerView 把横向拖动交给 Pager）；竖向/点击仍触发控制器显隐 —— 播放中左滑切到下一页、右滑回到视频页均成功，无崩溃；点击显隐待手动 |
| T-21 | 竖拍视频尺寸 ✓ | 找竖拍视频（相机竖握拍一段）→ 重扫 → P3 列表 | 分辨率显示 1080×1920（对调后），不是 1920×1080 —— 竖屏样本 P3 行显示「1008 × 1344」，详情页画面方向正确 |
| T-22 | 音频焦点/拔耳机 | 播放中拔耳机 / 来电 | 拔耳机立即暂停；来电暂停、挂断后续播 |
| T-23 | 其他容器 | .mov / .mkv / .webm 各抽 1 个 | 可播放（ExoPlayer 容器支持） |

## 4. EXIF 面板（AC10 M3-T5）

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-24 | A7C JPG ⭐ | 详情页点 info | 机型「SONY ILCE-7C」、镜头、焦距「41mm」（实际=等效只显一个）、光圈 F2.8、快门 1/250s、ISO、曝光补偿「+0.3 EV」、白平衡、闪光灯、拍摄时间；缺项显「—」 |
| T-25 | 小米 JPG ⭐ ✓ | 同上 | 焦距「8.6mm（等效 23mm）」；机型「Xiaomi 15 Ultra」 —— IMG_20261129_181505.jpg：机型 Xiaomi 15 Ultra、焦距「8.7mm（等效 46mm）」、F1.63、1/8、ISO 1250、−2 EV、白平衡 自动、闪光灯「强制闪光（未触发）」、拍摄时间 |
| T-26 | ARW / DNG ✓ | 点 info | 显示核心拍摄参数（ExifInterface 支持 RAW）；分辨率 6000×4000 —— DSC06184.ARW：SONY ILCE-7C、E 28-200mm F2.8-5.6 A071、97mm、F5.6、1/100、ISO 200、0 EV、白平衡 手动；小米 DNG：机型「Xiaomi 15 Ultra/25019PNF3C」（文件 Make/Model 原样）、格式 RAW、12.9 MB、路径；焦距/光圈等显示「—」—— 小米 DNG 不写标准 EXIF 拍摄参数（macOS ImageIO 独立读数同样为空，参数只在配对 JPG 中），属数据事实 |
| T-27 | 无 EXIF 降级 | 截图 PNG / GIF / MP4 | 首行「此文件不包含拍摄参数」+ 仅文件信息组，不崩溃 |
| T-28 | 位置折叠（D12）✓ | 有 GPS 的照片 → info | 默认折叠「位置信息（点击展开）」→ 点开展开经纬度（+海拔）→ 再点折叠 —— 回归轮修复后录屏验证：面板全展开态点开，面板底部对齐、向上长高两行，坐标「34.77531° N, 113.72871° E」+「海拔 0.0 m」原地出现；再点收起恢复 |
| T-29 | 路径长按复制 | 长按「路径」行 | Toast「已复制」；粘贴到备忘录路径正确 |
| T-30 | 面板随翻页刷新 | 面板打开时左右滑 | 内容切换为新页的 EXIF（不残留上一张） |
| T-31 | 文件信息 ✓ | 任意文件 | 格式 / 大小 / 分辨率 / 时长（视频）与实际一致 —— JPG「3.8 MB / 3072 × 4096 / 路径」、MP4「2.0 MB · MP4 · 00:02 · 1008 × 1344」与 MediaStore 一致 |

## 5. 回归与稳定性

| # | 测试项 | 步骤 | 通过判据 |
|---|--------|------|---------|
| T-32 | M2 回归 | 跑 M2 清单 T-03 / T-07 / T-15 / T-29 | 行为不变 |
| T-33 | logcat 巡检 ✓ | `adb logcat *:E` 跑完上面全部项 | 无 FATAL / 无 ExoPlayer 解码错误堆栈 —— 自动走查全程无 FATAL、无 PlaybackException |
| T-34 | 连续播放发热 | 视频连续播放 5 分钟（含翻页 10 次） | 无明显卡顿；logcat 无 OOM；返回网格内存回落 |
| T-35 | 页面过渡（回归轮）✓ | 相册/结果页 → 打开照片、视频 → 返回 | 打开：详情页 220ms 淡入、首帧即为缩略图占位、不闪黑；返回：相册+底栏在下层就位、详情页 220ms 淡出，无挤压跳动、无 700ms 透底。录屏逐帧（50ms）验证照片与视频两种返回 |

## 6. 样本 spike 命令（T-05 / T-11）

```bash
# 拉样本（路径按手机实际相册目录调整；小米 15 Ultra 实测：动态照片在「宝贵时光」相册，DCIM/Camera 近期无动态）
ADB=~/Library/Android/sdk/platform-tools/adb
# 手机端先按 XMP 标记筛出动态照片（只读前 256KB）
$ADB shell 'for f in /sdcard/Pictures/Gallery/owner/宝贵时光/*.jpg; do head -c 262144 "$f" | grep -q -a -e "GCamera:MotionPhoto" -e "GCamera:MicroVideo" && echo "$f"; done'
$ADB pull "/sdcard/Pictures/Gallery/owner/宝贵时光/MVIMG_xxxx.jpg" ~/myphoto-samples/live/      # 动态（含 MVIMG_* 与 IMG_*）
$ADB pull /sdcard/DCIM/Camera/IMG_xxxx.jpg ~/myphoto-samples/live/                              # 普通 JPG 作负样本
$ADB pull "/sdcard/Pictures/Gallery/owner/宝贵时光/DSCxxxxx.ARW" ~/myphoto-samples/raw/        # A7C ARW

# live 识别 spike（样本目录存在时执行，否则测试跳过）
cd /Users/junqiaolv/Documents/00-Projects/01-application/Android/MyPhoto
MYPHOTO_LIVE_SAMPLES=~/myphoto-samples/live ./gradlew :app:testDebugUnitTest --tests "com.chenxiao.myphoto.media.live.LiveSamplesSpikeTest" -i | grep -A 40 "LiveSamplesSpikeTest report"

# RAW 样本：把 ARW/DNG 复制到 ~/myphoto-samples/raw/ 后运行（目录存在时执行，否则跳过）
MYPHOTO_RAW_SAMPLES=~/myphoto-samples/raw ./gradlew :app:testDebugUnitTest --tests "com.chenxiao.myphoto.media.raw.RawSamplesSpikeTest" -i | grep -A 20 "RawSamplesSpikeTest report"

# 真机缓存核对（debug 包可 run-as）
$ADB shell run-as com.chenxiao.myphoto ls -la cache/raw_preview cache/live_video
```
