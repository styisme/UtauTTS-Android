**简体中文** | [English](README.en.md) | [日本語](README.ja.md)

📖 **使用指南**：[简体中文](docs/USER_GUIDE_zh.md) ｜ **多语言说明**：[docs/LANGUAGES.md](docs/LANGUAGES.md)

# UtauTTS Android

> 把 [UtauTTS](https://github.com/yh2237/UtauTTS) 的 Go 合成引擎完整搬进 Android 的原生应用：离线运行，不需要 Qt、Termux 或任何外部运行时。

[![Version](https://img.shields.io/badge/version-1.1.0-512BD4)](CHANGELOG.md)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Made with AI](https://img.shields.io/badge/made%20with-AI-FF6B6B)](docs/AI_DISCLOSURE.md)
[![Platform](https://img.shields.io/badge/platform-Android%205.0%2B-brightgreen)]()
[![UI](https://img.shields.io/badge/UI-Material%20Design%203-6750A4)]()

---

## ⚠️ AI 生成声明

> **本项目由 AI 辅助生成。**
>
> 遵循 [AI 开发规范](https://github.com/styisme/ai-development-guidelines)，在此明确披露：
> - **AI 深度参与部分**：Gradle/AGP 工程化改造、Material 3 主题与两套布局、三语资源与 per-app locale 接线、`VoicebankInstaller` 的 SAF 复制与 character 文件补全、设置页与引擎 `settings` 映射、README/CHANGELOG/使用指南。
> - **开发者负责部分**：需求定义、方案取舍（如 ZIP 解压放在 Go 侧而非 Java 侧）、真机验收与发布决策。
>
> 构建机没有 KVM，本轮**未做真机运行验证**，具体边界见 [docs/AI_DISCLOSURE.md](docs/AI_DISCLOSURE.md)。

---

## 📦 版本与溯源

当前版本：**v1.1.0**（`versionCode 2`）。完整历史见 [CHANGELOG.md](CHANGELOG.md)。

- **上游**：[yh2237/UtauTTS](https://github.com/yh2237/UtauTTS)（MIT）。Go 引擎、WORLD、Open JTalk、音源与模型均来自上游/官方发行包。
- **v1.0.0**：最小可用移植。手工 `aapt2 + javac + d8 + apksigner` 构建，单个 Spinner + 文本框的极简界面。
- **v1.1.0**：本次重构。换成 Gradle + AGP，界面全面 MD3 化，加入中/英/日三语与声库导入，补齐分析预览、合成设置、音源详情。
- **包名不变**（`org.utautts.mobile`），签名沿用同一 keystore，可直接覆盖安装 v1.0.0。

---

## ✨ 核心特性

### 🎨 Material Design 3
- `Theme.Material3.DayNight.NoActionBar`，含深色配色；Android 12+ 自动套用 **Material You 动态取色**。
- MaterialToolbar、Filled/Elevated Card、Outlined TextField、Exposed Dropdown、Filled/Tonal/Text 三种按钮、LinearProgressIndicator、Slider、MaterialSwitch。
- 结果区用卡片呈现「读音 / 时长 / 采样率与单元数」，导入有独立进度弹窗。

### 🌏 中 / 英 / 日 三语
- 全部文案走资源：`values`（英文兜底）、`values-zh-rCN`、`values-ja`，共 83 条/语种。
- **自动识别**：默认跟随系统，系统是中文/日文时自动命中。
- **手动切换**：右上角「语言」→ 跟随系统 / 简体中文 / English / 日本語。
- API 33+ 注册进系统「应用语言」设置；API 21–32 由 AppCompat `autoStoreLocales` 持久化。

### 📥 声库导入（移植 OpenUtau 行为）
- **ZIP / UAR**：Shift-JIS 文件名自动解码、ZipSlip 防护、跳过 `install.txt`、单一顶层目录识别。
- **文件夹**：SAF 目录树递归复制，重名自动 `名称 (2)`。
- 安装后补 `character.txt`（写入 `name=`）与 `character.yaml`，并 `reloadVoicebanks` 热重载，无需重启。
- 音源详情弹窗显示类型、OTO 文件数、音素数、别名条目数与路径。

### 🎛️ 合成设置（对应引擎 9 个可见项）
| 分组 | 设置项 | 范围 / 默认 |
| --- | --- | --- |
| 时长 | `mora_duration_ms` | 20–1000，120 |
| 时长 | `pause_duration_ms` | 0–3000，180 |
| 时长 | `leading_preutterance_ms` | 0–300，0 |
| 语调 | `intonation_strength` | 0–8，4.0 |
| 语调 | `boundary_tone` | 开 |
| 语调 | `stretch_adapt` | 开 |
| 波形 | `pause_context` | 开 |
| 波形 | `timing_warp` | 开 |
| 波形 | `microprosody` | 开 |

值存 SharedPreferences，合成时以 `settings: {id: value}` 下发；滑块范围与引擎 `Min/Max/Step` 对齐。

### ⚙️ 合成链路
文本分析（读音 + モーラ数预览）→ 波形合成 → `MediaPlayer` 自动播放 → SAF 导出 WAV。
输出为 16-bit PCM，44.1 kHz（由引擎决定）；合成结果落在 `cacheDir`。

### 🔌 与上游引擎的关系
客户端只做 UI 与文件搬运，所有合成、分析、声库扫描、安装解压都在 Go 引擎里完成，
通过 `Engine.java` 的 `nativeCall(method, json)` 走与桌面版一致的 JSON-RPC。

---

## 🏗️ 架构

```
Java UI (MainActivity / SettingsActivity)
  └─ Engine.java ── JNI ──► libutautts.so            (Go c-shared)
                              ├─ internal/native      （voicebanks/analyze/synthesize/…）
                              ├─ internal/synth       （分析・韵律・渲染编排）
                              ├─ internal/worldrender ──dlopen──► libutautts-world-engine.so
                              ├─ internal/openjtalk   ──dlopen──► libutautts-openjtalk-engine.so
                              └─ internal/prosody     （纯 Go TCN）
```

- `libutautts*.so` 放 `app/src/main/jniLibs/<abi>/`，安装时解压到 `nativeLibraryDir` 再 `dlopen`；
- 音源 / 韵律模型 / JTalk 词典打进 `assets/data.zip`，首启解压到 `files/data`（约 180 MB）；
- 仓库不含上述大体积产物与密钥，复现方式见「构建」。

---

## 📥 声库安装：与 OpenUtau 的对应关系

| OpenUtau `VoicebankInstaller` | 本实现 |
| --- | --- |
| `AdjustBasePath`：根层有文件 → 以压缩包名建子目录 | `findVoicebankRoot` 找最浅的 `oto.ini`/`dsconfig.yaml`/`character.txt` 目录；根层散文件回退压缩包名 |
| 单一顶层目录 → 解到该目录 | `bankRoot = staging/<dir>`，重命名到 `voice/<dir>` |
| 跳过 `install.txt` | 安装时不解压该文件 |
| 含 `..` 的条目直接跳过（ZipSlip） | `safeRelativePath` + `withinDirectory` 双重校验 |
| 无 UTF-8 标记按 Shift-JIS 解码 | `zipEntryName` 对 `NonUTF8` 条目用 `japanese.ShiftJIS` |
| 缺 `character.txt` 时 touch + 生成 `character.yaml` | Java `postProcess`：写 `name=` 与 `text_encoding`/`singer_type` |
| 安装后刷新列表 | `reloadVoicebanks` 返回新列表并刷新下拉框 |

> 关键取舍：ZIP 解压不放在 Java 侧重复实现，直接复用引擎里已经过测试的安装器；
> Java 只负责 SAF 复制、文件夹导入与 character 文件补全。详见 [docs/PORTING.md](docs/PORTING.md)。

---

## 🔧 构建

前置：Android SDK 35 / Build-Tools 35、JDK 17、Go 1.27+、NDK r27、CMake/Ninja，以及上游 UtauTTS 源码。

```bash
# 1) 交叉编译 WORLD / Open JTalk（16KB 页对齐）
cmake -S native -B build/native-android-arm64 -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-21 \
  -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384"
cmake --build build/native-android-arm64 -j

# 2) Go 引擎（c-shared + JNI）
GOOS=android GOARCH=arm64 CGO_ENABLED=1 \
  CC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android21-clang \
  go build -buildmode=c-shared -trimpath \
  -ldflags="-s -w -extldflags=-Wl,-z,max-page-size=16384" \
  -o app/src/main/jniLibs/arm64-v8a/libutautts.so ./cmd/utautts-android

# 3) 资源包
cd android/data && zip -q -r -6 ../app/src/main/assets/data.zip voice models runtime

# 4) 出包
./build.sh        # 等价于 gradle :app:assembleRelease
```

- `local.properties` 的 `sdk.dir` 按本机修改（已 gitignore）。
- 签名默认读 `../utautts.keystore`（alias/密码 `utautts`，可用 `UTAUTTS_STORE_PASSWORD` 等环境变量覆盖）；
  无该文件时 release 不签名。
- 仓库不含 `assets/data.zip`、`jniLibs/`、`.so`、keystore 与 APK。

---

## ✅ 验证状态

已做：

- `:app:assembleRelease` 通过（AGP 8.7.3 / Gradle 8.10.2 / JDK 17）；
- `aapt2 dump badging`：minSdk 21、targetSdk 35、双 ABI、`zh-CN`/`ja` 资源存在；
- `aapt2 dump resources`：`demo_text` 在 en / zh-rCN / ja 下解析为三种不同文案；
- Manifest 含 `localeConfig` 与 `autoStoreLocales` 服务；
- `apksigner verify`（v1+v2+v3）、`zipalign -c -P 16` 通过；
- 引擎侧 `go test ./internal/native -run InstallVoicebank` 通过。

**未做**：真机 / 模拟器运行验证（构建机无 `/dev/kvm`）。首启解压、播放、导入弹窗、语言切换的
实际交互尚未在设备上点过。自检顺序见 [使用指南](docs/USER_GUIDE_zh.md#首次自检)。

---

## ⚠️ 已知限制

- `reference-matching`（Kokoro/WavLM）需要约 1 GB ONNX 模型与 ONNX Runtime，官方包本身是可选资源，本 APK 未内置。
- 仅 ARM ABI；x86_64 模拟器需自行补编译产物。
- `exportUstx` 需要完整工程 JSON（`project.utterances`），不是一段文本能直接导出的，故未接入 UI。
- CLI / HTTP Server 属于桌面场景，未移植。
- 内置模型只有 `frame-intonation-tcn-v12`，因此没有做模型下拉框。
- 内置音源为足立レイ ver3.5.0，使用请遵循其原始条款。

---

## 📁 目录

```
app/src/main/java/org/utautts/mobile/
  MainActivity.java        初始化、分析、合成、播放、导出、导入入口
  SettingsActivity.java    合成设置（Slider / Switch）
  SynthSettings.java       设置读写与 settings JSON
  LocaleUtil.java          per-app locale 切换
  VoicebankInstaller.java  SAF 复制、文件夹导入、character 文件补全
  Engine.java              JNI 封装
  UtauTTSApp.java          动态取色
app/src/main/res/          布局、三语文案、MD3 主题、locale 配置
docs/                      移植说明、使用指南、AI 披露、多语言说明
```

---

## 🤝 贡献与许可

提交前请读 [CONTRIBUTING.md](CONTRIBUTING.md)。代码与文档以 [MIT](LICENSE) 发布；
上游 UtauTTS 亦为 MIT，版权归原作者。
