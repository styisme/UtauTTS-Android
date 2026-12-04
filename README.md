**简体中文** | [English](README.en.md) | [日本語](README.ja.md)

📖 **使用指南**：[简体中文](docs/USER_GUIDE_zh.md) ｜ **多语言说明**：[docs/LANGUAGES.md](docs/LANGUAGES.md)

# UtauTTS Android

> 把 [UtauTTS](https://github.com/yh2237/UtauTTS) 的 Go 合成引擎完整搬进 Android 的原生应用：离线运行，不需要 Qt、Termux 或任何外部运行时。

[![Version](https://img.shields.io/badge/version-1.9.0-512BD4)](CHANGELOG.md)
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

当前版本：**v1.9.0**（`versionCode 10900`）。完整历史见 [CHANGELOG.md](CHANGELOG.md)。

- **上游**：[yh2237/UtauTTS](https://github.com/yh2237/UtauTTS)（MIT）。Go 引擎、WORLD、Open JTalk、音源与模型均来自上游/官方发行包。
- **v1.0.0**：最小可用移植。手工 `aapt2 + javac + d8 + apksigner` 构建，单个 Spinner + 文本框的极简界面。
- **v1.1.0**：换成 Gradle + AGP，界面全面 MD3 化，加入中/英/日三语与声库导入，补齐分析预览、合成设置、音源详情。
- **v1.2.0**：接入中文→日语音素器（`ja-zh`）、合成语言与模型下拉、USTX 导出，构建迁移到 GitHub Actions。
- **v1.3.0**：主界面改为对话式（自动断句、逐句演唱），背景显示声库立绘。
- **包名不变**（`org.utautts.mobile`），签名沿用同一 keystore，可直接覆盖安装 v1.0.0。

---

## ✨ 核心特性

### 💬 对话式主界面（v1.3.0）
- 输入一段话 → 自动断句 → **每句一个气泡、自动换行**，按顺序逐句合成并播放。
- 朗读气泡显示读音与「合成中 / 朗读中 / 点击重播」，点气泡可单独重播。
- **背景显示当前声库立绘**：朗读时提亮并轻微放大，读完恢复半透明；底部显示声库名（参考 OpenUtau）。
- 顶部三个选择器保留：音源 / 合成语言 / 模型；菜单可清空对话、进入单句模式。

### 🎙️ 导出全部音频（v1.9.0）
- 对话页溢出菜单「导出全部音频」会按卡片顺序、各自的声库与语言逐段合成，句间留 160 ms 空白，合并成一个 WAV。
- 编辑过的卡片保留 `mora_durations_ms` / `manual_pitch`，整卡单次合成，避免点位错位。
- 合成时显示进度；完成后走系统文件选择器保存，文件名 `utautts_YYYYMMDD_HHmmss.wav`。

### ✏️ 单句编辑页（v1.8.0）
- **长按对话卡片左侧的声库图标**（或卡片菜单「编辑句子」）进入这一句的独立编辑页。
- 钢琴卷帘里上下拖动改音高（±800 cent、10 cent 吸附），左右拖动改时长（音符 20–1000 ms、停顿 20–3000 ms）。
- 音素页展示引擎解析出的辅音 / 元音与逐 mora 时长；保存后按整句合成，手动点位不会因二次断句错位。
- 试听与保存都走同一引擎，改正文会重新解析并清空旧的手动音高。

### 🔊 Android TTS（v1.7.0）
- 在系统「文字转语音」里把 UtauTTS 设为引擎后，其它应用可直接调用 `TextToSpeech.speak()`。
- 设置页「Android TTS」可选择朗读声库；切换即时生效，无需重启。
- 长文本按句切批（引擎单次上限 500 字符），WAV 解析后以 PCM 16-bit 流式交给系统。
- 首次绑定后台预热资源解压；仍建议先打开一次 UtauTTS，避免第一次朗读等待。

### 🎨 Material Design 3
- `Theme.Material3.DayNight.NoActionBar`，含深色配色；Android 12+ 自动套用 **Material You 动态取色**。
- MaterialToolbar、Filled/Elevated Card、Outlined TextField、Exposed Dropdown、Filled/Tonal/Text 三种按钮、LinearProgressIndicator、Slider、MaterialSwitch。
- 结果区用卡片呈现「读音 / 时长 / 采样率与单元数」，导入有独立进度弹窗。

### 🌏 中 / 英 / 日 三语
- 全部文案走资源：`values`（英文兜底）、`values-zh-rCN`、`values-ja`，共 94 条/语种。
- **自动识别**：默认跟随系统，系统是中文/日文时自动命中。
- **手动切换**：右上角「语言」→ 跟随系统 / 简体中文 / English / 日本語。
- API 33+ 注册进系统「应用语言」设置；API 21–32 由 AppCompat `autoStoreLocales` 持久化。

### 🈶 中文 → 日语读音（`ja-zh`）
- 移植 [openutau-cn-to-ja](https://github.com/styisme/openutau-cn-to-ja) 的读音核心：汉字先转拼音，再映射成日语音节。
- 覆盖 406 条全拼映射与 20 条多音字；数字、百分比、小数、日期、时间按中文读法展开；中文标点转日文标点。
- 典型读音：`天` → `tya+n`（ちゃん）、`花` → `ふぁ`、`音乐` → `いんゆえ`。
- 自动语调：引擎保留拼音四声（含三声变调、不/一/连读变调），按音节分组生成轮廓；不再关闭 `apply_pitch`。

### 🅰️ 英语 → 日语读音（`en-ja`）
- 引擎先用 `en-arpasing` 得到 ARPAbet，再按 en2ja 替换表转假名。
- 第 1 重音、第 2 重音与无重音会保留到假名音节，按音节生成高/中/低轮廓。

### 🎛️ 合成语言与模型
- 「合成语言」下拉：**自动** / 日语 / 中文→日语 / 英语 / 中文（`zh-cvvc`）。
- **自动**按字符判定优先级：含假名 → 日语；含汉字 → 中文→日语；含拉丁字母 → 英语。
- 「模型」下拉由引擎 `models` 动态填充，不再硬取第一个模型。

### 💾 USTX 导出
- 菜单「导出 USTX」走 SAF 保存，写出 `utautts-project`（`format_version` 8），
  含 text、voicebank_id、tone、language、phonemizer、model_id、mora/pause/intonation。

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

## 🔧 构建（GitHub Actions）

APK 全部由 CI 产出，工作流见 `.github/workflows/android.yml`，细节见 [docs/CI.md](docs/CI.md)。

- **push 到 main**：构建并上传 artifact；
- **push `v*` tag**：构建 + 自动创建 Release，附 APK 与 `SHA256SUMS.txt`；
- **手动**：Actions 页面 `Run workflow`。

流水线：检出本仓库 → 检出上游固定 commit（`ae063c1`）→ `git apply engine/utautts-android.patch`
→ `scripts/build-native-android.sh`（Go c-shared + WORLD + Open JTalk，双 ABI）
→ `scripts/build-assets.py`（音源 Shift-JIS 解码、模型、JTalk 词典 → `data.zip`）
→ `./gradlew :app:assembleRelease` → `zipalign` / `apksigner` 校验 → 上传。

本地复现：

```bash
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.2.12479018
export UPSTREAM=/path/to/UtauTTS          # 已 apply 补丁

./scripts/build-native-android.sh "$UPSTREAM" app/src/main/jniLibs
python3 scripts/build-assets.py "$UPSTREAM" app/src/main/assets/data.zip
# 签名密钥不随仓库分发：把维护者提供的 utautts.keystore 放到仓库根目录
# （CI 从 ANDROID_KEYSTORE_BASE64 secret 注入）
./gradlew --no-daemon :app:assembleRelease
```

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
- CLI / HTTP Server 属于桌面场景，未移植。
- 内置模型只有 `frame-intonation-tcn-v12`；下拉框已做，填入更多模型即可扩展。
- 中日混排里的英文单词按「字読み」逐字母读，尚未做英语音译。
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

上游原始协议与随附通知也已逐字副本放入本仓库：

- [LICENSE-UPSTREAM](LICENSE-UPSTREAM)：上游 `LICENSE` 原文（MIT，Copyright (c) 2026 yh）
- [LICENSE-SCOPE.md](LICENSE-SCOPE.md)：上游许可证适用范围（链接已指向 `LICENSE-UPSTREAM`）
- [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt)：第三方组件通知
- [licenses/](licenses/)：上游随附的各许可证全文
- [docs/VOICEBANK_LICENSE.md](docs/VOICEBANK_LICENSE.md)：内置音源「足立レイ ver3.5.0」的原始使用条款入口
