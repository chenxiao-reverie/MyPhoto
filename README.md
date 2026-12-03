<div align="center">

# 📸 MyPhoto

**本地相册管理工具：大文件筛选 · 元数据净化 · 统计分析 · 自建回收站**

全程本地处理，零联网、零上传

[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=android&logoColor=white)](https://developer.android.com/compose)
[![Min SDK](https://img.shields.io/badge/minSdk-33%20(Android%2013)-34A853)](https://developer.android.com/about/versions/13)
[![Release](https://img.shields.io/badge/release-0.7.0--M7-F9AB00)](../../releases)

</div>

---

## ✨ 功能

- **大文件筛选** —— 内置「一刻相册超限」模板（照片/RAW/live ≥ 30MB、视频 ≥ 100MB），一键筛出超限文件；模板支持自定义、置顶、拖拽排序
- **元数据净化** —— 字节级零重编码移除 EXIF / GPS / 内嵌缩略图 / MakerNotes 等敏感信息，像素逐字节不变；保留基础拍摄参数与 ICC 色彩配置，小米 live 图净化后仍可动态播放；支持批量队列
- **统计中心** —— 空间占用、焦段分布柱状图、机型环形图，点击下钻到筛选结果
- **EXIF / RAW / live** —— 全量 EXIF 查看；Sony ARW 内嵌预览；小米 MotionPhoto 动态播放
- **自建回收站** —— 删除文件离线保管（卸载 App 不丢），30 天保留、可恢复、防覆盖

## 📱 机型适配

| 维度 | 范围 |
|---|---|
| 系统 | **Android 13.0（API 33）+**，向上无硬限制（实测澎湃 OS 4 正常） |
| 架构 | arm64-v8a / armeabi-v7a / x86_64 全通用（纯 Kotlin，无 native 库） |
| 实测 | 小米 15 Ultra（澎湃 OS 4）全功能；其他品牌 Android 13+ 理论可用——live 图仅识别小米/谷歌/三星 MotionPhoto 系格式，其他自动降级为静态图 |
| 不支持 | HarmonyOS NEXT |

需授予「**所有文件访问权限**」与「通知权限」。

## 🚀 下载

前往 [**Releases**](../../releases) 下载 APK 安装即可。个人自用工具（sideload，未上架商店），请自行评估使用。

## 🔨 构建

```bash
# JDK 17 + Android SDK（compileSdk 35）
git clone https://github.com/chenxiao-reverie/MyPhoto.git
cd MyPhoto && ./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
# Release 签名读取根目录 keystore.properties（不入库）；缺失时产出 unsigned APK
```

## 📚 文档

全部设计/验收文档见 [docs/](docs/)：

- [需求确凿书与技术方案](docs/MyPhoto-需求确凿书与技术方案.md) · [UI 设计规格](docs/MyPhoto-UI设计规格.md) · [UI 设计稿](docs/MyPhoto-UI设计稿.html)
- [AI 开发任务书](docs/MyPhoto-AI开发任务书.md)（里程碑 M1–M7 任务卡与进度台账）· `docs/MyPhoto-M*测试清单.md`（验收记录）

## 🗺️ 路线图

M1–M7 已完成（扫描索引 → 筛选模板 → EXIF → 回收站 → 统计 → 输出策略 → 元数据净化）；下一步 **M8 打磨验收**；二期：编辑 + LUT + LibRaw RAW 显影。

## 📄 许可

个人项目，源码开放仅供学习交流，未授予商用授权。

---

<div align="center">

**Kotlin · Jetpack Compose · Room · Hilt · WorkManager · 纯本地隐私优先**

</div>
