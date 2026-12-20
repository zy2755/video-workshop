# 视频工坊（Video Workshop）

一款本地运行的 Android 视频编辑工具，支持**视频倒放**、**视频合并**和**逐帧提取**。所有视频处理都在设备本地通过 FFmpeg 完成，不会上传到网络。

## 功能特性

### 视频倒放
- 生成低清倒放预览（短边最高 480p），可随时切换回原片对比
- 支持导出原始分辨率、1080p、720p
- 长视频按内存预算自动分段倒放，再按逆序无损拼接，避免占用过多内存
- 支持竖屏视频与无音轨视频

### 视频合并
- 一次选择多个本地视频，支持上移 / 下移调整拼接顺序，也可移除或清空
- 按当前顺序生成低清合并预览（最高 480p），确认画面、声音与顺序后再导出
- 以第一个视频的画幅和帧率为基准，其余片段等比缩放并留黑边
- 统一为 H.264 / AAC 48 kHz 双声道输出；无音轨片段自动补静音，保持音画同步
- 调整列表顺序或增删片段后，旧预览会自动失效并清理

### 逐帧提取
- 支持按设定间隔提取，或逐帧导出全部画面
- 支持 JPEG 与 PNG 两种图片格式
- 提供常用间隔预设和自定义间隔输入
- 实时估算输出数量与所需存储空间；超过 5000 张时会二次确认
- 导出后可查看首张图片，并可在相册中查看完整图片序列

### 通用体验
- Jetpack Compose + Material 3 界面，支持浅色 / 深色主题
- 任务进度实时反馈，支持取消、重试和结果播放
- 通过前台服务在后台继续处理，并在通知栏显示进度
- 旋转屏幕时保持当前选择与任务状态
- 对存储空间不足、文件损坏、格式不支持、编码失败、任务取消等情况提供中文错误提示
- 启动时自动清理未完成的临时任务目录

## 导出位置

- 视频：`相册 / Movies / 视频工坊`
- 图片序列：`相册 / Pictures / 视频工坊 / <任务文件夹>`

导出通过 MediaStore 完成，兼容 Android 10 及以上系统的分区存储。

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 语言 | Kotlin 2.2.21 |
| UI | Jetpack Compose（BOM 2025.09.01）、Material 3 |
| 导航 | Navigation Compose 2.9.8 |
| 生命周期 | Lifecycle 2.9.4 |
| 视频预览 | Media3 ExoPlayer 1.8.0 |
| 视频处理 | ffmpeg-kit-min-gpl 8.1.9（`dev.ffmpegkit-maintained`） |
| 构建 | Gradle 8.13、Android Gradle Plugin 8.13.0、JDK 17 |
| 系统版本 | minSdk 29（Android 10）、compileSdk / targetSdk 36 |

## 构建与测试

环境要求：
- JDK 17
- Android SDK（API 36）
- Android 设备或模拟器（Android 10 及以上）

```bash
# 运行单元测试
./gradlew testDebugUnitTest

# 运行 Lint
./gradlew lintDebug

# 构建 Debug APK
./gradlew assembleDebug
```

Debug APK 输出路径：

```text
app/build/outputs/apk/debug/app-debug.apk
```

Windows 下如果项目路径包含中文，工程已通过 `gradle.properties` 中的 `android.overridePathCheck=true` 以及测试 classpath 处理来兼容。

## 项目结构

```text
app/src/main/java/com/example/videoeditor/
├── MainActivity.kt
├── VideoEditorApp.kt
├── core/
│   ├── ffmpeg/       # FFmpeg 命令构建、执行、进度跟踪与错误映射
│   ├── media/        # 媒体探测、存储检查与 MediaStore 导出
│   ├── model/        # 媒体信息、处理选项与任务模型
│   ├── task/         # 任务调度、前台服务与通知
│   └── util/         # 帧率、尺寸、分块与空间估算等工具
├── feature/
│   ├── home/         # 首页
│   ├── reverse/      # 视频倒放
│   ├── merge/        # 视频合并（含预览）
│   └── extract/      # 逐帧提取
└── ui/
    ├── components/   # 视频选择、预览、信息卡片与进度卡片
    ├── navigation/   # 页面导航
    └── theme/        # Material 3 主题
```

## 权限说明

- **读取视频**：通过系统文件选择器（SAF）获取用户主动选择的文件访问权限，不申请全盘存储权限。
- **导出文件**：通过 MediaStore 写入系统相册目录。
- **通知（Android 13+）**：用于显示后台处理进度和完成 / 失败提醒。
- **前台服务**：用于在后台继续处理视频，避免切到后台时任务被中断。

## 已知限制

- 当前仓库不包含签名配置，`assembleDebug` 生成的是调试签名包；正式发布前请自行配置 release 签名。
- 预览视频为低清版本，仅用于确认效果，正式导出会使用更高分辨率与码率。
- 应用同一时间只运行一个处理任务。
- 逐帧提取大量画面时会占用较多存储空间，建议先根据页面估算确认可用空间。
- 测试环境为 Android 16（API 36）模拟器，Android 10–16 均在支持范围内。

## 许可证

本项目基于 [GNU General Public License v3.0](LICENSE) 发布。

项目使用 `ffmpeg-kit-min-gpl`（GPL-3.0，包含 x264 等 GPL 组件）。分发本应用或修改版本时，请遵守 GPL-3.0 及相关第三方组件的许可证要求。
