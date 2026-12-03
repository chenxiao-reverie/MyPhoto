# MyPhoto · M7 元数据净化真机测试清单

> 版本：v1.1（2026-12-02，走查修复）· 对应 APK：app-debug.apk（M7，versionName 0.7.0-M7；单测 209/209）
> 验收结果：**AC13 全链路真机通过**（JPEG/PNG/WebP 三格式 + live 图分支 + 批量队列 + 三态之 SAVE_AS）；OVERWRITE 模式复用 M6 已验机制（单测 + 代码走查）；UI 入口走查项见文末
> **v1.1 变更（2026-12-02 真机走查裁决）**：去除两弹窗（MetadataSanitizeDialog / CompressConfirmDialog）「记住此方式，不再提醒」选框——输出方式每次弹窗现选（根因：净化链路记忆为半残实现，勾选只写设置默认值、弹窗仍每次出现；压缩链路记忆虽有效但同款机制一并移除以保交互一致）。设置页「默认输出方式」策略保留（覆盖/另存时压缩不弹窗直跑；每次询问时弹窗预选默认值）。commit 64b8b23
> **真机约束**：所有输入均为自制样本（PC 端合成 push 至 /sdcard/Pictures/ 与 /sdcard/DCIM/Camera/，只读原文件），验证后已全部删除；设备无自制样本残留；用户文件零改动
> 设备：小米 15 Ultra（f090d81a，Android 17/API 37）· 全程 logcat FATAL EXCEPTION = 0
> 验证工具链：debug-only `SanitizeSpikeActivity`（adb 驱动）+ PC 端 metadata-extractor 2.21.0 第三方断言 + Python 字节级 chunk/段扫描

## 0. 检测摘要（metadata-extractor 重读原文件）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-01 | 污染 JPEG 段枚举 ⭐ | ✓ | dirty3.jpg（1058B，合成样本）：detect 全段识别 EXIF/XMP/IPTC/C2PA(APP11)/COM/ICC/Adobe(APP14)/JFIF；EXIF 内 GPS/MakerNotes/Software/Thumbnail 标志位正确 |
| T-02 | live 图检测 | ✓ | MVIMG_20261202_112336.jpg（7.76MB 真机拍摄）：EXIF 13309B / ICC 732B / GCamera live 标记 APP1 1381B / APP4 605B / APP3 50759B；GCamera 混合 APP1 不误分类为 XMP |
| T-03 | PNG/WebP chunk 枚举 | ✓ | 合成 dirty_png.png：tEXt/eXIf/sBIT/iCCP 全识别；合成 dirty_webp.webp：EXIF/XMP/ICCP chunk 全识别（metadata-extractor 无 WebP chunk 级 API，§9.3 记录自研 RIFF 扫描边界） |

## 1. JPEG 净化全链路（AC13 核心，M7-T1/T2/T3）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-04 | 白名单重建 + 段级裁剪 ⭐ | ✓ | full 模式内存净化：1058B → 643B（saved=415）；REMOVED=XMP、IPTC、C2PA、注释、MakerNotes、Software、缩略图、GPS 定位 |
| T-05 | 双重重读验证（AC13 硬要求） ⭐ | ✓ | VERIFY-OK：metadata-extractor 目录级 + 字节级 marker 兜底 + AndroidX 字段逐一比对 + 像素逐字节一致 |
| T-06 | 白名单字段保留 ⭐ | ✓ | MDE-DIRS=[JPEG,JFIF,Exif IFD0,Exif SubIFD,ICC Profile,Huffman,File]；AX-READ make=SONY model=LCE-7C orientation=6 software=null gps=null hasThumbnail=false；PC 端 AssertClean：13 个白名单字段全保留（含 SubSec=123），非白名单目录（JpegComment/XMP/Photoshop/IPTC/MakerNotes/GPS/Thumbnail）全缺席 |
| T-07 | ICC 保留（不偏色） | ✓ | APP2(ICC) 原样保留（metadata-extractor ICC Profile 目录在产物中）；PNG iCCP/WebP ICCP 同口径保留 |
| T-08 | 像素零改动（AC13 硬要求） ⭐ | ✓ | SOS 后熵编码段逐字节一致（PC AssertClean 像素 80v80 比对通过）；PNG IDAT / WebP VP8 数据逐字节一致 |
| T-09 | 任务落盘（sanitizeTask + SAVE_AS） | ✓ | dirty_m7_compressed.jpg 落盘 643B；logcat TASK success=true saved=415 |

## 2. live 图分支（M7-T3 live 判定）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-10 | live 净化（GCamera XMP + 尾部 MP4 保留） ⭐ | ✓ | full：7758798B → 7694438B（saved=64360）；VERIFY-OK；MDE-DIRS 含 XMP（GCamera 标记保留正确）；REMOVED=缩略图、GPS 定位、APP3、APP4（不再谎报 XMP——混合 APP1 分类口径已修） |
| T-11 | live 动态段可播放性（解析层） ⭐ | ✓ | verifyLiveJpeg：尾部 MP4 从 MotionPhotoParser offset 起逐字节一致 + GCamera XMP APP1 仍在；task 落盘 LIVE-TASK-OK（动态段长度 2203476B 一致 / 尾距一致 / format=GCAMERA_CONTAINER 保留） |
| T-12 | 系统相册 live 识别 | 待用户走查 | 净化产物 MVIMG_…_compressed.jpg 已在验证后删除；走查方式：净化一张 live 图后在系统相册查看是否仍识别为动态照片（APP3/APP4 小米专有段按方案书 §16.9 白名单字面口径去除，最坏退化为静态图显示，文件不坏） |

## 3. PNG / WebP 净化（M7-T1 chunk 裁剪）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-13 | PNG chunk 净化 ⭐ | ✓ | task 落盘：217B → 117B（saved=100）；REMOVED=EXIF、文本元数据；PC 字节断言：tEXt/eXIf/sBIT 已去除，iCCP 保留（逐字节一致），IHDR/IDAT/IEND 逐字节一致 |
| T-14 | WebP chunk 净化 ⭐ | ✓ | full：VERIFY-OK，REMOVED=EXIF、XMP；task 落盘 204B → 96B（saved=108）；PC 字节断言：EXIF/XMP chunk 已去除，ICCP 保留（逐字节一致），VP8 像素数据逐字节一致 |

## 4. 批量队列与任务中心（M7-T4）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-15 | 批量入队 + WorkManager 串行 ⭐ | ✓ | batch 模式（真实 CompressTaskStore 入队 + WorkManager 调度真实 CompressWorker）：4 项（3 JPG + 1 WebP）全部 SUCCESS，4/4 |
| T-16 | 失败记录继续（不中断队列） ⭐ | ✓ | 混入畸形 JPEG（bad.jpg，非 SOI 开头）：RESULT [FAILED] err=「净化失败：不以 SOI(FFD8) 开头，不是 JPEG」，后续任务继续消费成功 |
| T-17 | 不支持格式不入队 | ✓ | fake.arw（RAW）入队前被 dispatch 拦截（SKIP 不支持格式）；不存在文件防御 SKIP |
| T-18 | 结果行数据完整 | ✓ | RESULT 行 before/after/saved/removedSummary/status/error 齐备（任务中心展示口径：removed=XMP、IPTC、C2PA、注释、APP14 Adobe、MakerNotes、Software、GPS 定位） |
| T-19 | 队列持久化 | ✓（代码 + M6 已验） | CompressTaskStore SharedPreferences JSON；SANITIZE 复用同一存储，summary() 汇总正常（total=7 done=6 failed=1） |

## 5. 三态输出与范围排除

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-20 | SAVE_AS（默认询问兜底） | ✓ | 全部 spike task/batch 落盘验证均走 SAVE_AS（产物 *_compressed.*） |
| T-21 | OVERWRITE（原图进回收站可逆） | ✓（单测 + 代码） | sanitizeCore 复用 CompressOutputPolicy.prepareOverwrite（M4 回收站机制已真机验证）；真机未重复构造覆盖场景（避免污染用户目录） |
| T-22 | ASK 兜底 SAVE_AS | ✓（代码走查） | CompressOutputPolicy.resolveMode：ASK → SAVE_AS，绝不静默覆盖 |
| T-22b | 输出方式每次询问（走查裁决后） | ✓（编译+冒烟，待视觉走查） | 「记住此方式」选框已移除（commit 64b8b23）：两弹窗 onConfirm 签名去 remember 参数、VM 去记忆写设置逻辑、设置页默认策略保留；assembleDebug 通过、冷启动无 FATAL、spike detect 两次 DETECT-OK（管线运行时完好）；弹窗视觉无选框待用户确认 |
| T-23 | RAW/DNG/HEIC/视频「暂不支持」 ⭐ | ✓ | unsupported 模式：DNG dispatch=UNSUPPORTED；sanitize/sanitizeTask 均返回错误文案「RAW 文件不参与净化（重编码会毁数据）」；UI 入口跳过并提示（enqueueSanitizeBatch 计数 skipped） |

## 6. 回收站目录迁移（M7 附带项）

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-28 | 旧目录 → 新目录迁移 ⭐ | ✓ | 构造旧目录样本（Android/media/com.chenxiao.myphoto/trash/mig_test_sample.txt）→ force-stop + monkey 冷启动应用 → logcat「回收站目录迁移：成功 1 项，失败 0 项」→ 文件出现在 /storage/emulated/0/MyPhoto/.trash/（同名无冲突直移）→ 旧目录空目录已删除；迁移代码：`MyPhotoApp.onCreate` IO 线程 `migrateLegacyTrash()`（逐文件 ATOMIC_MOVE，同名冲突加时间戳不覆盖，DB 行 path/parentDir 同步更新，失败不阻塞启动，重复调用幂等） |
| T-29 | 新目录 .nomedia | ✓ | /storage/emulated/0/MyPhoto/.trash/.nomedia 存在（系统相册不可见，R4 成立）；扫描器对「.」开头目录 SKIP_SUBTREE 不会重新入库 |

## 7. 回归与清理

| # | 测试项 | 结果 | 证据 |
|---|--------|------|------|
| T-30 | 全量单测 | ✓ | 209/209，0 failure / 0 error（含 M7 新增：iCCP 保留回归、GCamera 混合 APP1 分类口径、OTHER 段移除预览口径） |
| T-31 | assembleDebug | ✓ | BUILD SUCCESSFUL |
| T-32 | logcat 巡检 | ✓ | 全程 FATAL EXCEPTION = 0 |
| T-33 | 样本清理 | ✓ | /sdcard/Pictures/ 与 /sdcard/DCIM/Camera/ 全部自制样本与 *_compressed 产物已删除（含早期残留 IMG_20261202_112256_compressed.jpg）；回收站新目录迁移验证残留（legacy1/legacy2/export 测试文件）已清；用户文件零改动 |

## 8. 真机发现并已修复的问题（验证过程产出）



| # | 问题 | 修复 |
|---|------|------|
| F-01 | PNG iCCP 被误删（显示偏色风险，与 JPEG APP2(ICC)/WebP ICCP 口径冲突） | PngChunkRewriter/SanitizeVerifier/SanitizePipeline 三处同步加 iCCP 保留 + 单测回归；真机复验 saved=16B（仅 sBIT 去除） |
| F-02 | live 混合 APP1（Adobe XMP 前缀 + GCamera 标记共存）被检测摘要分类为 XMP → REMOVED 谎报「XMP」（实际保留） | SegmentInventory 增 isGCameraPayload 判定（与 rewriter/verifier 同口径），分类为「GCamera live 标记」不进移除清单；SanitizePipeline OTHER 分支同步豁免；真机复验 REMOVED 不再含 XMP |
| F-03 | SegmentInventory APP 序号 off-by-one（APP3 显示为 APP4） | `appNum = byteValue - 0xE0`（去 +1） |
| F-04 | OTHER 段（APP3/APP4/APP14 Adobe 等）漏报移除预览 | buildRemovedSummary OTHER 分支兜底改为输出 label（GCamera 豁免）；真机 REMOVED 如实含「APP14 Adobe」「APP3」「APP4」 |
| F-05 | 净化弹窗勾「记住此方式，不再提醒」后输出方式仍有内容（记忆承诺未兑现） | 根因：净化链路记忆为半残实现——勾选只写 settings 默认值，但净化弹窗入口不判断默认值、每次必弹，RadioGroup 仍全列；压缩链路记忆有效但同款机制一并移除（用户裁决「算了，把选框去了」）。改动：两弹窗删选框 UI + onConfirm 去 remember 参数；GalleryViewModel/DetailViewModel/CompressLaunchViewModel 去记忆写设置逻辑；设置页默认输出方式策略保留（覆盖/另存时压缩不弹窗直跑）。文档同步：方案书 D14、UI 规格 v1.4、任务书 M6-T2/M7-T3/§9.3 |

## 9. 证据命令

```bash
ADB=~/Library/Android/sdk/platform-tools/adb
# 检测摘要
$ADB shell am start -n com.chenxiao.myphoto/.spike.SanitizeSpikeActivity --es input /sdcard/Pictures/dirty.jpg --es mode detect
# 全链路（内存净化 + 双重验证 + 第三方重读）
$ADB shell am start -n com.chenxiao.myphoto/.spike.SanitizeSpikeActivity --es input /sdcard/Pictures/dirty.jpg --es mode full
# live 分支专项
$ADB shell am start -n com.chenxiao.myphoto/.spike.SanitizeSpikeActivity --es input /sdcard/DCIM/Camera/MVIMG_xxx.jpg --es mode live
# 任务落盘（SAVE_AS）
$ADB shell am start -n com.chenxiao.myphoto/.spike.SanitizeSpikeActivity --es input /sdcard/Pictures/dirty.jpg --es mode task [--es category LIVE_PHOTO]
# 批量队列（真实 WorkManager + CompressWorker）
$ADB shell am start -n com.chenxiao.myphoto/.spike.SanitizeSpikeActivity --es input "/sdcard/Pictures/a.jpg,/sdcard/Pictures/b.jpg,/sdcard/Pictures/c.webp" --es mode batch
# 范围排除
$ADB shell am start -n com.chenxiao.myphoto/.spike.SanitizeSpikeActivity --es input /sdcard/Pictures/x.dng --es mode unsupported
# 取证据
$ADB logcat -d -s SanitizeSpike:I
```

## 10. 待用户走查（UI 层，spike 无法覆盖）

1. 详情页 more →「元数据净化…」弹窗：检测摘要卡展示（发现哪些段）+ GPS/缩略图开关 + 输出方式两项（覆盖/另存，每次弹窗现选，无「记住」选框——v1.1 走查修复后口径）
2. 批量栏溢出菜单 →「净化」→ 多选入队 → 任务中心结果行「已移除…（−X KB）」展示
3. T-12 系统相册对净化后 live 图的动态识别（APP3/APP4 去除后的兼容性观察）
4. RAW/HEIC 项「净化」入口的「暂不支持」提示文案
5. **v1.1 新增**：压缩入口（批量栏「压缩」/详情页压缩）弹窗同样无「记住此方式」选框；设置页默认输出方式改为覆盖/另存时压缩不弹窗直跑的行为保持（M6 已验机制，不回归）
