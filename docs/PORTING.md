# 移植与设计说明

## 为什么从「手工 aapt2」换成 Gradle

v1.0.0 的构建是 `aapt2 link + javac + d8 + apksigner` 串起来的，好处是没有 Gradle/网络依赖，
但只能使用 framework 控件。v1.1 要求真 MD3 组件（MaterialButton、MaterialCardView、
TextInputLayout、Slider、MaterialSwitch、LinearProgressIndicator）和 AppCompat 的
per-app locale，这些都以 AAR 形式带资源与主题，手工合并 AAR 资源不可行，
因此换成 AGP 8.7.3 + Gradle 8.10.2，`minSdk 21` / `targetSdk 35` 不变。

签名沿用 v1.0.0 的 keystore，所以 v1.1.0 可以直接覆盖安装。

## 上游（Go 引擎）改动

1. `internal/worldrender/world_engine_dlopen.go`、`internal/openjtalk/engine_dlopen.go`
   - 构建标签加入 `android`，补 `#cgo android LDFLAGS: -ldl`。
2. `internal/worldrender/resolve.go`
   - 新增 `SetEnginePath`：Android 无法按可执行文件位置找 `runtime/`，改用绝对路径。
3. `internal/native/engine.go`
   - `Config` 新增 `world_engine_path`、`temp_dir`、`cache_dir`。
   - `internal/native/paths_mobile.go` 把 `TMPDIR`/`XDG_CACHE_HOME`/`HOME` 指向应用可写目录。
4. `cmd/utautts-android/main.go`
   - JNI 导出 `nativeCreate` / `nativeCall` / `nativeDestroy`，复用桌面 `cmd/utautts-native`
     的 JSON-RPC 协议。
5. `internal/worldrender/world_engine_unsupported.go`、`internal/openjtalk/engine_unsupported.go`
   - 排除 `android && cgo`，避免重复定义。

## 声库导入的取舍

上游 `internal/native/voicebank_install.go` 已经有和 OpenUtau `VoicebankInstaller` 等价的核心：
单一根目录识别、Shift-JIS 文件名、ZipSlip 防护、跳过 `install.txt`、原子替换旧目录、装完重载。
因此 **ZIP 解压不在 Java 侧重复实现**，而是：

```
SAF Uri ──copyToCache──► cache/imports/<原文件名>.zip
                              │
                              └─ engine.installVoicebank(zip_path)
                                    ├─ staging 解压 + 根目录判定
                                    └─ rename 到 files/data/voice/<名称> + reload
                                          │
                                          └─ Java postProcess：补 character.txt / character.yaml
```

两个容易踩的点：

1. **缓存文件名必须保留原压缩包名**。引擎对「根层散文件」的声库会用压缩包名建目录；
   若统一命名为 `import.zip`，所有这类声库都会叫 “import”。
2. **`character.txt` 不能只 touch 空文件**。上游 OpenUtau 只保证文件存在，名字由
   `character.yaml`/目录名兜底；本 App 直接写入 `name=<目录名>`，让音源下拉框显示可读名称。

文件夹导入走 SAF `DocumentFile` 递归复制，随后执行同一套 `postProcess`。

## 三语与运行时切换

- 资源：默认英文、`values-zh-rCN`、`values-ja`；`locales_config.xml` 声明三种语言。
- 切换：`AppCompatDelegate.setApplicationLocales()`，传空 list 表示跟随系统；
  Activity 由 AppCompat 自动重建，`onCreate` 重新初始化引擎。
- 兼容：API 33+ 走系统 per-app language；API 21–32 依赖
  `AppLocalesMetadataHolderService` + `autoStoreLocales=true` 持久化。

## 设置项与引擎的映射

`SynthSettings` 的字段与 `internal/settings/settings.go` 的可见项一一对应，
合成时以 `settings: {id: value}` 下发（`entryinput.JSONRequest.Settings`）。
滑块范围与引擎 `Min/Max/Step` 对齐：20–1000 / 0–3000 / 0–300 / 0–8。

## 未接入的能力

- `reference-matching`：需要 ONNX Runtime 与约 1 GB 模型，官方包也是可选项；
- `writeExo` / `writeSidecars`：工程/批量导出用途；
- CLI / HTTP Server：桌面场景。

这些能力在引擎里仍然可用（`Engine.call` 直接可调），只是没有对应的移动端 UI。

## 中文→日语音素器（`ja-zh`）

上游 [openutau-cn-to-ja](https://github.com/styisme/openutau-cn-to-ja) 是 OpenUtau 的 C# 插件，
用日语音源唱中文。移动端只需要「读音」这一层，因此没有复刻歌唱侧的时值分配与 VCV 逻辑：

| 插件原逻辑 | 本移植（`internal/zhja`） |
| --- | --- |
| `Zh2JaCore` 的汉字→拼音 | `go-pinyin`（Tone3），不另建字典 |
| `DefaultFullPinyinMap` 406 条 | `tables.go` 由 C# 源码机械生成 |
| `DefaultPolyphoneMap` 20 条 | 同上，命中时替换为两音节 |
| 数字 / 日期 / 时间 / 小数 / 百分比 | `expandNumbers`，恒按中文读法 |
| `RomajiToKana` | `toKana`，含促音、拗音、长音 |
| 标点归一 | 中文标点 → 日文标点 |
| 英文单词 | 未做音译，按「字読み」逐字母读 |

注册为 `ja-zh`：`internal/phonemizer/zhjapanese.go`，`Language` 与 `ja-kana` 同为 `ja`，
因此音源选择、歌词列表等日语路径都能复用；`g2p/ja/analyzer.go` 在 `phonemizer == ja-zh`
且没有显式 reading 时调用 `zhja.ToKana`。

## 对话界面与立绘

`ChatActivity` 取代 `MainActivity` 成为启动页，`MainActivity` 保留为「单句模式」。

| 部分 | 实现 |
| --- | --- |
| 断句 | `SentenceSplitter`：换行 / 句末标点 / 48 字二次切分，纯 Java、可单测 |
| 消息 | `item_chat_user.xml`（右对齐）、`item_chat_bot.xml`（左对齐，含读音与状态） |
| 播放 | 每句一次 `synthesize` → `cache/chat/line_<n>.wav`；`MediaPlayer` 完成回调推进队列 |
| 立绘 | 按 OpenUtau Classic 规则：`character.yaml` 的 `portrait` → `image` → `character.txt` 的 `image=` → 文件名兜底；`portrait_opacity` / `portrait_height` 生效 |
| 提亮 | 朗读时 `alpha 0.78 / scale 1.03`，结束回到 `0.32`，用 `ViewPropertyAnimator` |
| 生命周期 | `onPause` 停止播放；若合成结果在离开后才回来，只保留气泡与 wav，不自动外放 |

与 OpenUtau 的对应：OpenUtau 在编辑区显示角色立绘、播放时高亮当前音；本实现把「当前句」的
高亮放在气泡与立绘亮度上，避免在手机上做过重的逐音高亮。

立绘读取细节（`PortraitConfig`）：

| OpenUtau | 本实现 |
| --- | --- |
| `character.yaml` 的 `portrait`（相对声库目录） | 同名同义，支持子目录，拒绝 `..` |
| `character.yaml` 的 `image`（头像） | 没有 `portrait` 时作为立绘兜底 |
| `character.txt` 的 `image=` | 同上，按 Shift-JIS 优先解析 |
| `portrait_opacity` 默认 0.67 | 读取；待机压到 ≤0.42 保证文字可读，朗读时用配置值 |
| `portrait_height`，0 = 高于 800px 缩到 800 | 读取；0 时按屏幕高度采样，保证背景清晰 |
| 没有配置就不显示 | 额外加文件名兜底：`character.png` / `char.png` / 目录内最大图 |

## 自动构建

`.github/workflows/android.yml` 固定上游 commit、打 `engine/utautts-android.patch`、
交叉编译两套 ABI、打包 `data.zip`、Gradle 出包并校验签名。步骤与排障见 [CI.md](CI.md)。

## USTX 导出

`exportUstx` 需要 `output_path` 与 `project.utterances[]`。移动端只导出单条 utterance，
字段取 `voicebank_id / tone(C4) / language / phonemizer / model_id / mora / pause / intonation`，
因此导出的工程在桌面 OpenUtau/UtauTTS 中可直接打开再编辑。
