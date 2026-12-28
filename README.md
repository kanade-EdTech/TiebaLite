# <p align="center">Tieba Lite</p>

<p align="center">
    <a href="https://github.com/kanade-EdTech/TiebaLite/actions/workflows/m0-baseline.yml">
        <img alt="M0 Baseline CI" src="https://github.com/kanade-EdTech/TiebaLite/actions/workflows/m0-baseline.yml/badge.svg?branch=codex/m0-baseline">
    </a>
    <a href="./LICENSE">
        <img alt="License" src="https://img.shields.io/badge/License-Apache%202.0-blue.svg">
    </a>
</p>

贴吧 Lite 是一个**非官方**的贴吧 Android 客户端（基于上游 [HuanCheng65/TiebaLite](https://github.com/HuanCheng65/TiebaLite) `v3.8.3`）。

> **说明：本软件及源码仅供学习交流使用，严禁用于商业用途。**

---

## 当前维护目标与状态

当前仓库正在分阶段推进 **安全整改、构建系统现代化与 Android 16（API 36）适配**，按 `M0`—`M8` 里程碑逐步迁移并独立回归：

- **当前工作分支**：`codex/m0-baseline`（阶段：**M0 建立基线，进行中**）
- **远端 CI 已验证基线（`e946acdf`，2026-10-19）**：可重复 Debug 构建、严格 Lint 错误阻断门禁（0 Error / 269 Warning）、GitHub Actions 双 API（API 29 / API 36）离线无账号 UI 自动化验证
- **本地工作区最新进展（2026-12-28，尚未提交 Git）**　已完成启动确认、三页导航、登录回跳、小吧主名单、后台一键签到、进吧看帖与[异常页面处理](./doc_CN/m0/M0_公开阅读与异常页面.md)。本轮通过 **87 项 JVM 单测**、**12 项主机脚本测试**，Lint 为 **0 个错误、264 个警告**。Android 10 和 16 模拟器各通过 **62 项固定数据测试、2 项匿名联网测试**。同版本覆盖安装及签到断点恢复沿用此前独立验证记录。
- **待完成项**：本地工作区增量改动提交与远端 CI 回归、专用测试账号联网/登录/真实签到与实体真机联合验收（M0 退出后进入 M1 安全止血）

完整状态、验证边界与阶段规划请参阅 **[中文文档总索引](./doc_CN/README.md)**。

---

## 技术基线（M0）

| 项目 | 当前基线值 | 目标方向（参见规划文档） |
|---|---|---|
| 应用版本 | `3.8.3 (38300)` | 维持平滑覆盖升级 |
| `compileSdk` / `targetSdk` / `minSdk` | `29` / `29` / `21` | 分阶段升级至 API 36 |
| Android Gradle Plugin / Gradle | `3.5.3` / `5.5` | M2 分阶段升级至现代 AGP 与 Gradle |
| 构建 JDK | JDK 8（CI 初始化新版 SDK 工具用 JDK 17） | M2 切换 JDK 17 |
| Kotlin | `1.3.72` | 随构建链升级 |
| Build Tools | `28.0.3` | M2 移除固定版本 |
| 后台任务依赖（工作区新增） | `androidx.work:work-runtime:2.5.0` | M4 复用并完成定时任务与平台适配 |

---

## 本地构建与测试

### 环境要求

- **JDK 8**（执行当前 Gradle 5.5 构建；若使用新版 Android Command-line Tools 管理 SDK，需 JDK 17）
- **Android SDK**：已安装 `platforms;android-29` 与 `build-tools;28.0.3`
- **签名说明**：Debug 构建不依赖发布密钥；当项目根目录不存在 `keystore.properties` 时会自动跳过 Release 签名配置

### 常用命令

Windows PowerShell（Linux / macOS 请将 `.\gradlew.bat` 替换为 `./gradlew`）：

```powershell
# 运行 JVM 单元测试、构建 Debug 与测试 APK 并执行严格 Lint 检查
.\gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --no-daemon --console=plain

# 运行主机侧 CI UI 辅助脚本单元测试
python -m unittest discover -s .github/scripts -p test_m0_ui_flows.py -v

# 可选：构建跨进程断点恢复独立测试包（不进入普通 Debug / Release 包）
.\gradlew.bat -PsignRecoveryTest :app:assembleRecovery --no-daemon --console=plain
```

在**独立空白测试模拟器**上运行普通包仪器测试与跨进程恢复脚本（详细前置条件见专项文档）：

```powershell
# 普通包全量仪器测试（排除需旧包的 upgrade 专项；使用本地模拟响应）
$runner = 'com.huanchengfly.tieba.post.test/androidx.test.runner.AndroidJUnitRunner'
adb -P $port -s $serial shell am instrument -w -e readingFixtures true -e signFixtures true -e notPackage com.huanchengfly.tieba.post.upgrade $runner

# 断点恢复测试（会切换网络、终止测试包进程并重启指定模拟器）
python -B .github/scripts/sign-recovery.py --port $port --serial $serial --avd $avd
```

> **提示与安全边界**：
> - 在 Windows 中文路径环境下，若遇到旧版构建工具编码或缓存解析错误，可附加 `-Dfile.encoding=UTF-8`（或在当前会话设置 `JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8`）；本机运行 Android Emulator 建议将 SDK 副本与 AVD 置于纯英文路径并使用独立 ADB 端口。
> - `connectedDebugAndroidTest`、`am instrument` 及 `sign-recovery.py` 仅应在空白测试模拟器或专用测试机上运行，**切勿在存有个人数据的主力设备上执行**。

Debug APK 默认输出路径：`app/build/outputs/apk/debug/3.8.3(38300)-debug.apk`。

---

## 文档导航

全部维护文档位于 [`doc_CN/`](./doc_CN/README.md)，按用途分层组织：

| 分类 | 入口 | 说明 |
|---|---|---|
| **总索引** | [doc_CN/README.md](./doc_CN/README.md) | 远端基线与本地工作区状态对照、全部文档导航与维护约定 |
| **顶层规划** | [API 36 安全适配方案](./doc_CN/planning/Android_API36_安全适配与功能优化方案.md) ｜ [API 36 开发实施计划](./doc_CN/planning/API36_开发实施计划.md) | 安全风险评估、API 31—36 适配策略、M0—M8 里程碑与发布门禁 |
| **近期专项规划** | [进吧看帖、小吧主与后台签到计划](./doc_CN/planning/进吧看帖_小吧主_后台签到开发计划.md) ｜ [配套提示词与思考强度](./doc_CN/planning/进吧看帖_小吧主_后台签到提示词.md) | 三项核心业务目标的排期、17 个可执行用例及分任务执行提示词 |
| **M0 总控与 CI 基线** | [基线报告](./doc_CN/m0/M0_基线报告.md) ｜ [功能验收清单](./doc_CN/m0/M0_功能验收清单.md) ｜ [无账号 UI 验收](./doc_CN/m0/M0_无账号UI验收.md) ｜ [Lint 门禁恢复](./doc_CN/m0/M0_Lint门禁恢复.md) | 构建/CI/Lint 基线、双 API 验收追踪与已提交的自动化门禁报告 |
| **M0 基础修复（未提交）** | [启动设置确认](./doc_CN/m0/M0_启动设置重复进入修复.md) ｜ [三页模式定案](./doc_CN/m0/M0_三页模式定案.md) ｜ [登录网页回跳修复](./doc_CN/m0/M0_登录网页回跳修复.md) | 引导重复进入确认、三页主导航定案与内置网页登录回跳修复 |
| **M0 业务专项（未提交）** | [小吧主名单](./doc_CN/m0/M0_小吧主名单.md) ｜ [后台一键签到](./doc_CN/m0/M0_后台一键签到.md) ｜ [签到断点恢复](./doc_CN/m0/M0_签到断点恢复.md) ｜ [覆盖安装与旧记录](./doc_CN/m0/M0_覆盖安装与旧记录.md) ｜ [进吧看帖稳定性](./doc_CN/m0/M0_进吧看帖稳定性.md) ｜ [图文与楼中楼](./doc_CN/m0/M0_图文看帖与楼中楼.md) ｜ [长图动图与视频](./doc_CN/m0/M0_长图动图与视频播放.md) ｜ [网络视频与图片保存](./doc_CN/m0/M0_网络视频与图片保存.md) | 三项业务目标与阅读/媒体/覆盖安装的逐阶段开发与双 API 验证记录 |
| **历史归档** | [足迹页改造](./doc_CN/archive/M0_足迹页改造.md) ｜ [三栏四栏对比包](./doc_CN/archive/M0_三栏四栏对比包.md) | 已被三页模式取代的历史探索与对比阶段记录 |

---

## 变更日志与开源许可

- 上游历史变更记录见 [CHANGELOG.md](./CHANGELOG.md)。
- 本项目基于 [Apache License 2.0](./LICENSE) 开源。
