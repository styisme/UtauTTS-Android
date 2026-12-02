# UtauTTS Android（v1.1.0）

把 [yh2237/UtauTTS](https://github.com/yh2237/UtauTTS) 的 Go 合成引擎搬到 Android 的原生 App：
不依赖 Qt、Termux 或任何外部运行时，安装即可离线合成。

本仓库是 **Android 客户端源码**。Go 引擎、WORLD/Open JTalk 交叉编译产物、内置音源与模型体积很大，
不随仓库分发（见「构建」一节自行生成）。

## 版本与兼容

| 项目 | 值 |
| --- | --- |
| versionName / versionCode | 1.1.0 / 2 |
| minSdkVersion | **21（Android 5.0）** |
| targetSdkVersion | 35 |
| ABI | `arm64-v8a`、`armeabi-v7a` |
| UI | Material Design 3（Material Components 1.12） |
| 语言 | 简体中文 / English / 日本語，可跟随系统或手动切换 |

## 功能

- **MD3 界面**：MaterialToolbar、Filled/Elevated Card、Outlined TextField、Exposed Dropdown、
  MaterialButton（Filled/Tonal/Text）、LinearProgressIndicator、Slider、MaterialSwitch；
  Android 12+ 自动启用 Material You 动态取色。
- **三语**：所有界面文案走资源（`values` 英文、`values-zh-rCN`、`values-ja`），
  通过 AppCompat per-app locale 切换；API 33+ 同时注册到系统「应用语言」设置。
- **音源管理**：
  - 列表自动发现（引擎支持根目录直放与「二重展开」一层嵌套）；
  - 详情弹窗（类型、OTO 文件数、音素数、别名条目数、路径）；
  - 从 **ZIP/UAR** 导入（Shift-JIS 文件名自动解码、ZipSlip 防护、跳过 `install.txt`）；
  - 从 **文件夹** 导入（SAF 目录树递归复制）；
  - 安装后自动补 `character.txt` / `character.yaml`，并热重载引擎，无需重启。
- **合成链路**：文本分析（读音 + モーラ数预览）→ 波形合成 → 自动播放 → 导出 WAV。
- **合成设置**（对应引擎 `settings` 表 9 个可见项）：
  - 时长：`mora_duration_ms`、`pause_duration_ms`、`leading_preutterance_ms`
  - 语调：`intonation_strength`、`boundary_tone`、`stretch_adapt`
  - 波形：`pause_context`、`timing_warp`、`microprosody`
  - 保存在 SharedPreferences，合成时作为 `settings` 映射下发。

## 架构

```
Java UI (MainActivity / SettingsActivity)
  └─ Engine.java ── JNI ──► libutautts.so            (Go c-shared)
                              ├─ internal/native      （JSON-RPC：voicebanks/analyze/synthesize/…）
                              ├─ internal/synth       （分析・韵律・渲染编排）
                              ├─ internal/worldrender ──dlopen──► libutautts-world-engine.so
                              ├─ internal/openjtalk   ──dlopen──► libutautts-openjtalk-engine.so
                              └─ internal/prosody     （纯 Go TCN）
```

- `libutautts*.so` 放在 `app/src/main/jniLibs/<abi>/`，由系统解压到 `nativeLibraryDir` 后 `dlopen`；
- 音源 / 韵律模型 / JTalk 词典打进 `assets/data.zip`，首启解压到 `files/data`；
- 合成输出 16-bit PCM WAV 到 `cacheDir`，`MediaPlayer` 播放，SAF 导出。

## 三语实现细节

1. 文案三份资源，英文为默认（`values/strings.xml`），中文 `values-zh-rCN`，日文 `values-ja`。
2. 手动切换：`AppCompatDelegate.setApplicationLocales(...)`（`LocaleUtil`）。
3. 自动识别：清空 locale list 即跟随系统；系统语言是 zh/ja 时自动命中对应资源。
4. 持久化：
   - API 33+ 由系统 per-app language 保存，并在 `AndroidManifest.xml` 里用 `android:localeConfig` 暴露可选语言；
   - API 21–32 由 AppCompat 的 `AppLocalesMetadataHolderService`（`autoStoreLocales=true`）保存。
5. 设置页与主界面语言项都提供「跟随系统 / 简体中文 / English / 日本語」。

## 声库安装：与 OpenUtau 的对应关系

| OpenUtau `VoicebankInstaller` | 本实现 |
| --- | --- |
| `AdjustBasePath`：根层有文件 → 以压缩包名建子目录 | Go `installVoicebank`：`findVoicebankRoot` 找到最浅的 `oto.ini`/`dsconfig.yaml`/`character.txt` 所在目录；根层散文件时回退到压缩包名 |
| 单一顶层目录 → 解到该目录 | `bankRoot = staging/<dir>`，重命名到 `voice/<dir>` |
| 跳过 `install.txt` | 引擎安装时不解压该文件 |
| 跳过含 `..` 的条目（ZipSlip） | `safeRelativePath` + `withinDirectory` 双重校验 |
| 无 UTF-8 标记时按 Shift-JIS 解码文件名 | `zipEntryName` 用 `japanese.ShiftJIS` 解码 `NonUTF8` 条目 |
| 缺 `character.txt` 时 touch 并生成 `character.yaml` | Java `VoicebankInstaller.postProcess`：写 `character.txt`（`name=` 取文件夹名）与 `character.yaml`（`text_encoding: UTF-8`、`singer_type: utau`） |
| 安装后刷新列表 | `reloadVoicebanks`，返回新列表直接刷新下拉框 |

文件夹导入没有压缩包，直接递归复制到 `voice/<名称>`（重名自动 `名称 (2)`），再做同一套后处理。

## 构建

前置：Android SDK 35 + Build-Tools 35、JDK 17、Go 1.27+、NDK r27、CMake/Ninja，
以及上游 UtauTTS 源码（本仓库只含 Android 客户端）。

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
# armeabi-v7a 同理（GOARCH=arm GOARM=7，CC=armv7a-linux-androideabi21-clang）

# 3) 资源包
cd android/data && zip -q -r -6 ../app/src/main/assets/data.zip voice models runtime

# 4) 出包
./build.sh                # = gradle :app:assembleRelease
```

签名：默认读取 `../utautts.keystore`（alias/password 均为 `utautts`）。
没有该文件时 release 变体不签名，可自行用 `keytool` 生成或改用 debug 签名。

`local.properties` 里的 `sdk.dir` 需按本机路径修改（仓库已忽略该文件）。

## 验证状态

已在构建机上完成：

- `:app:assembleRelease` 通过（AGP 8.7.3 / Gradle 8.10.2 / JDK 17）；
- `aapt2 dump badging`：minSdk 21、targetSdk 35、双 ABI、`zh-CN`/`ja` 资源存在；
- `aapt2 dump resources`：`demo_text` 在 en/zh-rCN/ja 三种配置下解析为不同文案；
- `AndroidManifest.xml` 含 `localeConfig` 与 `autoStoreLocales` 服务；
- `apksigner verify` 通过（v1+v2+v3），`zipalign -c -P 16` 通过；
- 引擎侧 `go test ./internal/native -run InstallVoicebank` 通过。

**未做**：真机/模拟器运行验证。构建机没有 `/dev/kvm`，无法启动 Android 模拟器；
因此「首启解压、播放、导入弹窗、语言切换的实际交互」尚未在设备上点过。
建议首次安装后按此顺序自检：启动 → 等解压完成 → 合成示例句 → 导入一个 `.zip` 音源 → 切语言。

## 已知限制

- `reference-matching`（Kokoro/WavLM）需要约 1 GB ONNX 模型与 ONNX Runtime，官方发行包本身是可选资源，本 APK 未内置。
- 仅 ARM ABI；x86_64 模拟器需自行补编译产物。
- `exportUstx` 需要完整的 UtauTTS 工程 JSON（`project.utterances`），不是「一段文本」能直接导出的，故未接入 UI。
- CLI / HTTP Server 属于桌面场景，未移植。
- 内置音源为足立レイ ver3.5.0，使用请遵循其原始条款。

## 目录

```
app/src/main/java/org/utautts/mobile/
  MainActivity.java        主界面：初始化、分析、合成、播放、导出、导入入口
  SettingsActivity.java    合成设置（Slider/Switch）
  SynthSettings.java       设置读写与 settings JSON
  LocaleUtil.java          per-app locale 切换
  VoicebankInstaller.java  SAF 复制、文件夹导入、character 文件补全
  Engine.java              JNI 封装
  UtauTTSApp.java          动态取色
app/src/main/res/          布局、三语文案、MD3 主题
docs/PORTING.md            上游源码改动与设计说明
```
