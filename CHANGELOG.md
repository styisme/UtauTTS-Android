# Changelog

本文件记录 UtauTTS Android 的版本更新历史。

格式基于 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.0.0/)，
版本号遵循 [Semantic Versioning](https://semver.org/lang/zh-CN/)：
修 bug 升 PATCH，新增功能/文档升 MINOR，破坏兼容才升 MAJOR。
`versionCode = 主版本 × 10000 + 次版本 × 100 + 修订号`。

> **溯源**：本项目是 [yh2237/UtauTTS](https://github.com/yh2237/UtauTTS) 的 Android 客户端，
> 版本号从 `v1.0.0` 独立计算；Go 引擎、WORLD、Open JTalk 与内置音源均来自上游。

---

## [Unreleased]

### Planned
- 真机回归：首启解压、播放、导入、语言切换的实际交互
- `x86_64` ABI（供模拟器与部分平板）
- 可选下载 `reference-matching` 模型（约 1 GB，ONNX Runtime）
- `exportUstx`（需要先定义移动端工程模型）
- 导入进度改为「解压阶段」的确定性百分比（当前只有文件复制阶段有进度）

---

## [1.1.0] - 2026-12-02

本次更新把「能跑的最小移植」升级为「可日常使用的 App」：界面换成 Material 3，
加入中/英/日三语与声库导入，并把引擎里用户可感知的能力全部接进 UI。

### Added

#### 🎨 Material Design 3
- 主题切换为 `Theme.Material3.DayNight.NoActionBar`，补齐深色配色（`values-night`）。
- Android 12+ 启用 `DynamicColors`，随壁纸取色；低版本回落到 baseline 紫。
- 主界面重写：MaterialToolbar、音源 Exposed Dropdown、Outlined 文本框、
  Filled「合成并播放」/ Tonal「分析」、Text「另存为 WAV」、结果卡片、LinearProgressIndicator。
- 新增设置页：4 个 `Slider` + 5 个 `MaterialSwitch`，数值实时回显。

#### 🌏 中 / 英 / 日 三语
- 文案全部资源化：`values`（英文兜底）、`values-zh-rCN`、`values-ja`，各 83 条。
- 右上角「语言」提供 跟随系统 / 简体中文 / English / 日本語。
- API 33+ 通过 `android:localeConfig` 接入系统「应用语言」；
  API 21–32 通过 `AppLocalesMetadataHolderService(autoStoreLocales=true)` 持久化。
- 默认文案从硬编码日文改为资源引用，示例句随语言变化。

#### 📥 声库导入（对齐 OpenUtau）
- ZIP/UAR 导入：复用引擎 `installVoicebank`（Shift-JIS 文件名、ZipSlip 防护、
  `install.txt` 跳过、单一根目录识别、原子替换旧目录、装完重载）。
- 文件夹导入：SAF `DocumentFile` 递归复制，重名自动 `名称 (2)`。
- 安装后 `postProcess` 补写 `character.txt`（`name=<目录名>`）与
  `character.yaml`（`text_encoding: UTF-8`、`singer_type: utau`）。
- 导入过程有不可取消的进度弹窗；失败弹出具体原因。

#### 🎛️ 合成设置
- 接入引擎 `settings` 表的 9 个可见项：`mora_duration_ms`、`pause_duration_ms`、
  `leading_preutterance_ms`、`intonation_strength`、`boundary_tone`、`stretch_adapt`、
  `pause_context`、`timing_warp`、`microprosody`。
- 范围/步长与引擎定义一致；存 SharedPreferences，合成时整体下发。

#### ⚙️ 其它能力
- 「分析」按钮：显示读音与モーラ数，不生成音频。
- 音源详情：类型、OTO 文件数、音素数、别名条目数、路径。
- 合成结果卡片：读音、时长、采样率与单元数。
- 新增「关于」：版本号与可用音源数。

### Changed
- **构建体系**：手工 `aapt2 + javac + d8 + apksigner` → **Gradle 8.10.2 + AGP 8.7.3**。
  原因是 MD3 组件与 AppCompat per-app locale 都以 AAR 带资源形式提供。
  保留 `minSdk 21`、`targetSdk 35`、双 ABI、16KB 页对齐与 `useLegacyPackaging`。
- 工程目录改为标准 `app/src/main/{java,res,assets,jniLibs}`。
- `build.sh` 改为 Gradle 入口；删除已失效的 `package.sh` 与旧 aapt2 流程。
- 版本号 `1.0.0/1` → `1.1.0/2`。

### Fixed
- **根层散文件的 ZIP 声库被命名为 `import`**：缓存副本统一叫 `import.zip` 时，
  引擎会用压缩包名建目录，导致所有这类声库同名。改为保留原始文件名。
- **API 21–32 语言选择不持久化**：补上 `autoStoreLocales` 服务声明。
- 设置页返回后主界面仍用旧参数：`onResume` 重新读取 `SynthSettings`。
- 合成失败只弹标题、不显示原因：错误详情并入弹窗正文。
- 结果卡片在「分析」后残留上一次时长：分析结果不再复用合成时长。

### Notes
- `versionCode 2`，APK `144,940,875 B`（约 138.2 MiB），
  SHA-256 `39519bee4ed624f5dac47cabdb73405742dac4dbeca88ce67e573710a3763f51`。
- 与 v1.0.0 使用同一 keystore（`CN=UtauTTS`），可直接覆盖安装。
- 仓库只提交源码与文档；APK、`assets/data.zip`（87.6 MB）、`jniLibs/`（64 MB）、
  keystore 均不入库。
- **验证边界**：构建、`aapt2` 资源/清单检查、`apksigner`、`zipalign`、
  引擎侧声库安装测试均通过；构建机无 `/dev/kvm`，**没有真机/模拟器运行验证**。

---

## [1.0.0] - 2026-12-02

首个可安装版本：把 Go 引擎以 `-buildmode=c-shared` 编成 `libutautts.so`，
WORLD / Open JTalk 用 NDK r27 交叉编译为独立 `.so` 供 `dlopen`，
内置足立レイ ver3.5.0 音源、`frame-intonation-tcn-v12` 韵律模型与 JTalk 词典。

### Added
- JNI 入口 `cmd/utautts-android`（`nativeCreate/nativeCall/nativeDestroy`），
  与桌面 `cmd/utautts-native` 共用 JSON-RPC 协议。
- Android 适配：`world_engine_path`/`temp_dir`/`cache_dir` 配置，
  `paths_mobile.go` 重定向 `TMPDIR`/`HOME`（Android 无 `/tmp`）。
- 首启解压 `assets/data.zip` 到 `files/data`。
- 极简 Java 界面：Spinner 选音源、文本框、合成/播放、WAV 导出。

### Notes
- `versionCode 1`，APK `158,970,979 B`，双 ABI，`apksigner` v1+v2+v3。
- 同样未做真机运行验证；用桌面同配置跑通了「分析→韵律→WORLD→WAV」链路。
