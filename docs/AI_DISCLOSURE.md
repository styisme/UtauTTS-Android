# AI 生成说明

本项目（**UtauTTS Android**）是 [yh2237/UtauTTS](https://github.com/yh2237/UtauTTS) 的 Android 客户端移植。
从 v1.0.0 的最小可用包到 v1.1.0 的 MD3 重构，代码、布局、文案与文档大量使用大型语言模型（LLM）生成。

本说明遵循 [AI 开发规范](https://github.com/styisme/ai-development-guidelines)，界定 AI 与人类在项目中的
实际贡献与责任边界。

相关文档：[README](../README.md) ｜ [CHANGELOG](../CHANGELOG.md) ｜ [贡献指南](../CONTRIBUTING.md) ｜ [使用指南](USER_GUIDE_zh.md)。

---

## 🤖 AI 深度参与的部分

### v1.1.0（MD3 重构）

- **构建体系迁移**：把手工 `aapt2 + javac + d8 + apksigner` 流水线改成 Gradle 8.10.2 + AGP 8.7.3，
  处理 `jniLibs.useLegacyPackaging`（`.so` 必须解压才能 `dlopen`）、`minSdk 21` 下的 Java 8 兼容、
  条件签名（keystore 不存在时不签 release）。
- **MD3 界面**：`Theme.Material3.DayNight.NoActionBar` 与 baseline/深色两套色板、
  主界面与设置页的全部布局与样式引用、`DynamicColors` 动态取色接线。
- **三语系统**：83 条文案 × 3 语种、`locales_config.xml`、`LocaleUtil`、
  以及 API 21–32 需要的 `AppLocalesMetadataHolderService` 声明。
- **声库导入**：`VoicebankInstaller` 的 SAF 复制、文件夹递归、`character.txt`/`character.yaml` 补全、
  重名编号；对引擎 `installVoicebank` 的调用与错误呈现。
- **设置页**：9 个引擎 settings 的滑块/开关、范围对齐、SharedPreferences 读写与 `settings` 映射。
- **文档**：本 README 三语版本、CHANGELOG、使用指南、多语言说明、贡献指南。

### v1.0.0（最小移植）

- JNI 入口 `cmd/utautts-android`、`Engine.java` 封装；
- WORLD/Open JTalk 的 NDK 交叉编译参数与 16KB 页对齐；
- `paths_mobile.go` 对 `TMPDIR`/`HOME` 的重定向（Android 无 `/tmp`，否则 WORLD 渲染直接失败）；
- `assets/data.zip` 的打包与首启解压逻辑。

### 典型 AI 失误（已修）

- **压缩包名丢失**：Java 侧把导入缓存统一命名为 `import.zip`，而引擎对「根层散文件」的声库
  会用压缩包名建目录，导致所有这类声库都叫 `import`。改成保留 SAF 显示名。
- **旧系统语言不持久化**：只写了 `setApplicationLocales`，漏了 `autoStoreLocales` 服务声明，
  API 32 及以下重启后会回到系统语言。
- **弹窗类型不匹配**：Material 的 `MaterialAlertDialogBuilder.create()` 返回 AppCompat 的
  `AlertDialog`，字段却声明成 `android.app.AlertDialog`，编译期即报错。

---

## 🧑‍💻 人类负责的部分

- **需求与取舍**：确定「MD3 + 三语 + OpenUtau 装声库 + 原版功能」的范围；
  拍板 ZIP 解压复用 Go 引擎而不是在 Java 里重写；接受「无真机验证」先出包。
- **验收**：检查 APK 的 minSdk/ABI/签名/对齐、三语资源是否真的解析为不同文案、
  声库安装行为是否与 OpenUtau 对齐。
- **发布**：版本号、CHANGELOG 口径、私密仓库与分发方式。

---

## ⚠️ 已知风险与边界

- **未做真机/模拟器运行验证**：构建机没有 `/dev/kvm`。因此首启解压、`MediaPlayer` 播放、
  SAF 导入弹窗、语言切换的实际交互没有在设备上点过；仅完成编译、资源、签名与静态检查。
- **未验证的假设**：Android 5.0–6.0 老机型上 180 MB 解压耗时与 `largeHeap` 是否足够；
  部分国产 ROM 对 `ACTION_OPEN_DOCUMENT_TREE` 的实现差异。
- **未接入的能力**：`reference-matching`（约 1 GB 模型 + ONNX Runtime）、`exportUstx`（需要工程 JSON）、
  CLI/HTTP Server。
- **AI 生成代码的固有风险**：边缘情况、并发与生命周期处理可能不完整；所有代码欢迎 Issue 指出。

---

## ✅ 责任声明

- 本项目按 **MIT** 分发，不提供任何明示或暗示的担保；
- AI 生成的代码已经过构建与静态验证，但**不保证在所有设备上的稳定性**；
- 使用内置音源（足立レイ ver3.5.0）请遵循其原始使用条款；
- 因使用本软件造成的任何损失，作者与贡献者不承担责任。
