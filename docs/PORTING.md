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
- `exportUstx`：入参是完整工程 JSON（`project.utterances`），单段文本无法构造；
- `writeExo` / `writeSidecars`：工程/批量导出用途；
- CLI / HTTP Server：桌面场景。

这些能力在引擎里仍然可用（`Engine.call` 直接可调），只是没有对应的移动端 UI。
