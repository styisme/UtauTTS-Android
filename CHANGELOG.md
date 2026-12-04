# Changelog

本文件记录 UtauTTS Android 的版本更新历史。

格式基于 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.0.0/)，
版本号遵循 [Semantic Versioning](https://semver.org/lang/zh-CN/)：
修 bug 升 PATCH，新增功能/文档升 MINOR，破坏兼容才升 MAJOR。
`versionCode = 主版本 × 10000 + 次版本 × 100 + 修订号`。

> **溯源**：本项目是 [yh2237/UtauTTS](https://github.com/yh2237/UtauTTS) 的 Android 客户端，
> 版本号从 `v1.0.0` 独立计算；Go 引擎、WORLD、Open JTalk 与内置音源均来自上游。

---

## [1.14.0] - 2026-12-04

中英训练语调模型：用 Kokoro 教师蒸馏轻量 TCN，替换纯规则轮廓。

### Added
- 新增 4 个 `version=8` 帧级 TCN 语调模型：`frame-intonation-tcn-zh-v1`、`frame-intonation-tcn-en-v1` 用于中英文本，`frame-intonation-tcn-ja-zh-v1`、`frame-intonation-tcn-en-ja-v1` 用于日语声库唱中英。
- 中文模型由 `Kokoro-82M-v1.1-zh`、英文模型由 `Kokoro-82M` 的 F0 作为教师信号训练；模型仅 0.4–0.5 MB，随 `data.zip` 内置。
- 运行时的中文、英文与 `ja-zh`/`en-ja` 交差语言路径优先使用模型曲线，模型缺失或推理失败时回退原规则轮廓。
- 新增 `tone=`、`stress=`、`mora_word_end` 特征；`mora_word_end` 避开 `word_` 前缀，不再误触 Open JTalk 外部特征要求。

### Changed
- 模型选择器新增 4 个模型；`ja-zh` 选择 `frame-intonation-tcn-ja-zh-v1`、`en-ja` 选择 `frame-intonation-tcn-en-ja-v1` 时启用训练曲线。

## [1.13.0] - 2026-12-04

跨语种自动语调：日语声库唱中文时保留四声，英语转日语时保留词重音。

### Added
- `ja-zh` 改为引擎原生解析：中文 G2P 先得到拼音与四声（含三声变调、不/一/连读变调），再逐音节转假名；每个音节的声调随 `WordIndex` 传入语调曲线。
- 新增 `en-ja` 音素器：引擎内用 `en-arpasing` 得到 ARPAbet，再用 en2ja 替换表转假名，并把第 1/第 2 重音与无重音保留到假名音节。
- 新增跨语种语调 profile：按音节分组展开轮廓，避免一个中文音节被拆成多个假名后重复套用同一四声。
- Android 的 `ja-zh`、`en-ja` 不再手工转假名或关闭 `apply_pitch`；主界面、对话页、批量导出与 USTX 导出统一走引擎原生解析。

### Changed
- 中文第三声轮廓调整为「中低—下降—回升」，更接近实际三声听感。

### Known limits
- 跨语种语调仍是规则轮廓，不是中英文训练模型；不同声库与语速下需要真机试听微调。
- 仍未真机验证。

---

## [1.12.0] - 2026-12-03

中文/英文自动语调、应用图标重绘，以及仓库公开前的签名密钥清理。

### Added
- 引擎新增中文、英文自动语调：中文按拼音四声生成高平/上升/降升/下降轮廓；英文按 ARPAbet 词重音生成重音高点、弱读低点和句末下降。`zh-cvvc` 与 `en-arpasing` 默认开启，`ja-zh` 仍关闭（转假名后已丢四声）。
- 重绘应用图标：深墨蓝底、米白 U 字标与珊瑚色波形，扁平几何、无渐变/发光；新增自适应图标、单色图标和全密度 mipmap。

### Changed
- 仓库准备公开：移除 `engine/release.keystore`，签名密钥改由 GitHub Actions secret `ANDROID_KEYSTORE_BASE64` 注入；缺 secret 时构建失败，不再生成临时密钥。
- 构建文档与 `.gitignore` 同步：本地构建需自备 `utautts.keystore`。

### Known limits
- 中文/英文自动语调是规则轮廓，不是训练模型；声调/重音的时长与音高细节仍需真机听感调整。
- 仍未真机验证。

---

## [1.11.0] - 2026-12-03

外部歌手文件夹：参考 OpenUtau 的 `Singers` 目录，选择一个包含多个歌手文件夹的根目录，批量导入为本机声库。

### Added
- 主界面与对话页溢出菜单新增「外部歌手文件夹」：通过系统目录选择器选择根目录，递归识别 `oto.ini` / `character.txt` / `dsconfig.yaml`，把每个歌手文件夹复制到内部 `files/data/voice`（与 OpenUtau 把 singer 安装进 `Singers` 的行为一致）。
- 记住所选目录的 SAF 持久授权；下次启动自动扫描，只补充新增歌手，同名歌手跳过，不重复复制。
- 选择根目录本身是歌手时按单个歌手导入；根目录下多层子文件夹中的歌手也能被识别。

### Fixed
- Android TTS 引擎的 `TTS_SERVICE` intent-filter 补上 `CATEGORY_DEFAULT`。系统 `TtsEngines` 用 `queryIntentServices` 枚举引擎，缺少该 category 时服务虽然已注册，却不会出现在“首选引擎”列表。

### Known limits
- Android 的 SAF `content://` 目录不能直接作为 Go 引擎路径，因此仍会复制到应用内部声库目录；这不是“零拷贝直读外部目录”。外部目录删除或授权撤销后，已复制声库仍保留。
- 未真机验证；不同文件管理器对 `ACTION_OPEN_DOCUMENT_TREE` 的实现差异需要实测。

---

## [1.10.0] - 2026-12-03

移动端体验补全：滚动兼容、Android TTS 修复、中文语调、OpenUtau ENtoJA、声库编码选择、USTX 导出与连续播放。

### Added
- 对话页溢出菜单新增「全部导出为 USTX」与「连续播放」。USTX 会为每张卡片生成 utterance、分析缓存、手动时长/音高；连续播放从第一张卡片开始，按队列依次合成并播放。
- 新增 OpenUtau「EN to JA」轻量移植：先用引擎 en-arpasing 得到 ARPAbet，再按 en2ja 替换表转成日语假名，交给 ja-kana 合成；该模式关闭自动语调，避免英文句子被日语 pitch 模型拉出怪声。
- 声库 ZIP 导入新增编码选择框：压缩包文件名编码、包内文本编码（自动 / UTF-8 / Shift-JIS）。ZIP 在 Java 侧解压，文本统一转 UTF-8，`character.yaml` 的 `text_encoding` 同步改为 UTF-8。
- 对话框内容统一放进 ScrollView，小屏/横屏可滚动；主界面、设置页、对话页与编辑页的滚动容器复核。

### Fixed
- Android TTS：补全 `onGetVoices` / `onGetDefaultVoiceNameFor` / `onLoadVoice` / `onIsValidVoiceName` 等系统 TTS 引擎必需接口；TTS 与界面共用 `EngineRuntime` 引擎，避免同进程双份模型 OOM。
- 中文语调：`ja-zh` / `zh-cvvc` 计划关闭引擎自动语调（`apply_pitch=false`），避免日语韵律模型把中文四声预测成明显错误的高低起伏。

### Known limits
- ENtoJA 是轻量移植，不包含 C# 版全部别名探测和词典；复杂英文单词的假名近似可能与桌面 OpenUtau 不完全一致。
- 仍未真机验证；TTS 在具体 ROM 的系统语音设置、连续播放长对话、USTX 在 OpenUtau 中打开需要实测。

---

## [1.9.0] - 2026-12-03

新增「导出全部音频」：把对话里的所有 utterance 按顺序批量合成，合并成一个 WAV 后导出。

### Added
- 对话页溢出菜单新增「导出全部音频」。按卡片顺序、每张卡自己的声库和语言设置逐段合成，句间插入 160 ms 留白，合并为单个 16-bit PCM WAV。
- 支持编辑过的卡片：存在 `mora_durations_ms` / `manual_pitch` 时整卡单次合成，保持手动时间点和音高不错位。
- 合并完成后通过系统文件选择器保存，文件名形如 `utautts_20261203_210000.wav`；显示合成进度，失败会回到可操作状态。
- 导出过程复用同一个共享引擎，避免再加载一份模型/词典。

### Known limits
- 各段必须同为 16-bit PCM 且采样率/声道一致；当前内置引擎输出满足，若换引擎输出格式变化会中止并提示。
- 仍未做真机验证；SAF 保存、长对话的内存/耗时需要实测。

---

## [1.8.0] - 2026-12-03

新增单句完整编辑页：从对话卡片左侧声库图标长按进入，改完回写这一句并整句合成。

### Added
- `UtteranceEditorActivity`：一句话的独立编辑页，包含正文与读音、钢琴卷帘、音素列表、参数信息、试听和保存。
- 钢琴卷帘 `PianoRollView`：横轴时间、纵轴相对自动音高的 ±800 cent；上下拖动改音高（10 cent 吸附），左右拖动改时长（音符 20–1000 ms、停顿 20–3000 ms）。
- 音素页按 `analyze` 返回的 `morae` 展示每个 mora 的 `consonant / vowel` 与时长；参数页显示声库、语言、音素器与音符数。
- 编辑结果通过 `reading`、`mora_durations_ms`、`manual_pitch`（version 1 / offset / points）回传；存在手动数据时对话页整卡单次合成，不再二次自动断句。
- 对话卡菜单新增「编辑句子」，与长按头像共用同一入口；卡片状态显示「已编辑 · 点朗读」。
- 手动改正文会使旧的读音、逐 mora 时长与音高点位失效，避免 `manual_pitch` 的 mora 文本与正文不匹配。

### Fixed
- 编辑页重新解析正文时清空手动音高与时长，避免把上一句的 `points` 套到新读音上。

### Known limits
- 音素页目前只读；上游 `PhonemeEditor` 的 `unit_overrides` / oto 轨道 / 表达式轨道尚未移植。
- 未接批量导出与 USTX 导出；编辑页等待后续版本。
- 构建机无 KVM，编辑页手势、引擎 `analyze` / `synthesize` 与回写链路未真机验证。

---

## [1.7.1] - 2026-12-03

### Fixed
- 对话页工具栏恢复二级菜单：改为直接 `Toolbar.inflateMenu`，不再被 `setSupportActionBar` 接管后吞掉溢出按钮。
- 设置入口改为工具栏常驻齿轮，不再只能从溢出菜单进入。
- 卡片左侧头像改用声库图标（`character.yaml image` / `character.txt image` / `icon.bmp` / 根目录小 BMP），不再把整张立绘缩成头像；没有图标时显示通用人物占位。

---

## [1.7.0] - 2026-12-03

新增 Android 系统 TTS 引擎支持：UtauTTS 可以被其它应用选中为文字转语音引擎。

### Added
- `TtsService`：实现 `TextToSpeechService`，把系统送来的文本按句切分（引擎单次上限 500 字符）后调用 Go 引擎合成，再把 WAV 的 `fmt `/`data` 块解析成 PCM 16-bit，经 `SynthesisCallback` 流式交给系统播放。
- Manifest 注册 `android.intent.action.TTS_SERVICE` 服务、`BIND_TTS_SERVICE` 权限与 `res/xml/tts_engine.xml`，系统「文字转语音」列表可直接看到 UtauTTS。
- 设置页新增「Android TTS」卡片：选择 TTS 声库、跳转系统 TTS 设置；声库切换即时生效，无需重启。
- `AppPrefs.ttsBankId` 持久化 TTS 声库；未设置时回退引擎返回的第一个声库。
- 首次绑定引擎时后台预热 `data.zip` 解压，避免第一次 `speak()` 长时间卡住。
- 语言按系统请求映射：`jpn→ja/ja-kana`、`zho→zh/zh-cvvc`、`eng→en/en-arpasing`，请求未带语言时按文字检测。
- 真机回归待办：系统 TTS 设置中启用、第三方应用 `speak()`、长文本切批、WAV 采样率/声道兼容性。

---

## [Unreleased]

### Planned
- 真机回归：首启解压、播放、导入、语言切换的实际交互
- `x86_64` ABI（供模拟器与部分平板）
- 可选下载 `reference-matching` 模型（约 1 GB，ONNX Runtime）
- 导入进度改为「解压阶段」的确定性百分比（当前只有文件复制阶段有进度）

---

## [1.6.0] - 2026-12-03

对话页按原版 UtauTTS 的 utterance 卡片重做，再套 Material 3。

### Added
- 每条消息 = 一张卡片：左侧声库头像、可编辑正文、卡片自己的声库下拉、右上角二级菜单（重读/上移/下移/删除）。
- 卡片正文修改或切换声库会作废旧合成结果（revision 校验），不会播出过期音频。
- 每张卡片仍按句自动断句、逐句合成；状态显示 `2/4 合成中…`、`2/4 朗读中…`。
- 新消息的默认声库由顶部下拉决定，创建后可在卡片头里单独换；背景立绘跟着朗读卡片走。

### Changed
- 对话区从「用户气泡 + 每句一个朗读气泡」改为原版风格的卡片列表，卡片用 Material3 Filled Card、圆角与 Outlined Dense 下拉。
- 旧的气泡布局与逐句气泡逻辑移除，`item_chat_bot.xml` / `item_chat_user.xml` 不再使用。

---

## [1.5.0] - 2026-12-03

主界面减负：语言与模型收进二级菜单，另一些开关收进设置页。

### Added
- 对话页二级菜单新增「合成语言」与「模型」，当前值直接显示在菜单标题里，点开单选即生效。
  模型按 id 记住，重启后自动找回；模型被删除时回落到默认。
- 设置页新增「对话与界面」卡片：默认合成语言、自动滚动到最新一句、朗读时提亮立绘。
- `AppPrefs` 独立保存界面偏好，与发给引擎的 `SynthSettings` 分开，避免 UI 开关进入合成请求。
- 单句模式的合成语言下拉也读写同一个默认值。

### Changed
- 对话页顶部只保留声库下拉（每条消息都要用）；语言/模型两个下拉从顶部移除。
- 自动滚动与立绘提亮改为可关闭，关闭后合成后续句子不会抢走阅读位置、立绘保持待机透明度。

---

## [1.4.0] - 2026-12-03

对话模式支持「每条消息一个声库」：一段话发给谁读，由发送那一刻的顶部下拉决定。

### Added
- 发送时锁定当前声库（id / 名称 / 序号）到这条消息的每个 `Line`，逐句合成使用该声库，
  之后在顶部切换声库不会影响已排队/已合成的句子。
- 用户气泡与朗读气泡底部显示本条使用的声库名，长对话滚动时也能分清哪段是谁读的。
- 朗读某句前，背景立绘切换到该句声库；队列结束或停止后回到顶部当前声库。
- 立绘按声库做 LRU 缓存（最多 2 个，淘汰且未显示时回收 Bitmap），多声库对话切句不重复解码大图。

### Changed
- 顶部声库下拉语义由「全局音源」改为「本条消息使用的声库」，三语文案同步。
- `item_chat_user.xml` 由单个 TextView 改为垂直 LinearLayout（正文 + 声库标签）。

---

## [1.3.1] - 2026-12-03

立绘读取改为对齐 OpenUtau 的 Classic 声库规则，不再靠文件名关键字猜测。

### Fixed
- 立绘解析顺序：`character.yaml` 的 `portrait` → `character.yaml` 的 `image` → `character.txt` 的 `image=`；
  三者都没有时才回落到 `character.png` / `char.png` / 最大图片（仅移动端兜底）。
- 读取 `portrait_opacity`（默认 0.67）与 `portrait_height`（0 表示 OpenUtau 的 800px 策略）；
  待机时压到不超过 0.42 保证文字可读，朗读时提亮到配置值。
- `character.txt` 按 UTAU 规范默认 Shift-JIS 读取（UTF-8 严格解码失败时回退），支持 `name` / `名前`。
- 路径按声库根目录解析，拒绝绝对路径与 `..` 越界；`character.yaml` 只取顶层字段。

---

## [1.3.0] - 2026-12-03

主界面从「表单 + 单句合成」改成对话式：输入一段话，自动断句、逐句换行演唱，
背景显示当前声库立绘（参考 OpenUtau 的角色呈现）。

### Added
- **对话界面**：用户气泡 + 每句一个朗读气泡；朗读气泡可点击重播，显示读音与状态。
- **自动断句换行**：换行、。！？!?；… 处断句；英文句点按空白判定；超过 48 字在顿号/逗号/空格处二次切分。
- **逐句合成播放**：一句话一次 `synthesize`，串行排队；通过 MediaPlayer 完成回调推进到下一句。
- **背景立绘**：从声库目录读取 character/立绘图片（优先文件名含 character、立、rei 等关键字，否则取最大图），
  半透明铺底；朗读时提亮到 0.78 并轻微放大，结束恢复 0.32；底部显示声库名。
- 顶部保留音源 / 合成语言 / 模型三个选择器；菜单新增「清空对话」。
- 单句模式保留为独立页面：对话页菜单「单句模式」进入，单句页菜单「对话模式」返回。

### Changed
- `versionCode` 10300，`versionName` 1.3.0；启动 Activity 改为 `ChatActivity`。
- 离开页面（onPause）会停止播放，但已合成的句子保留，回来可点气泡重播。

### Known limitations
- 逐句合成是串行的，长文首句出声前需要等第一句合成完成（后续句子边播边合成尚未做）。
- 立绘只读取声库根目录下的一层图片，不递归子目录。

---

## [1.2.0] - 2026-12-02

本次把「移植不够完整」的部分补齐：接入中文→日语音素器，加入合成语言与模型选择，
支持导出 USTX，并把构建迁到 GitHub Actions 自动出包。

### Added

#### 🈶 中文→日语音素器（`ja-zh`）
- 移植 [styisme/openutau-cn-to-ja](https://github.com/styisme/openutau-cn-to-ja) 的读音核心：
  汉字 → 拼音（`go-pinyin`）→ 日语音节，`天` 读 `tya+n`（ちゃん）、`花` 读 `ふぁ`。
- 移入 406 条全拼映射、20 条多音字表（由 C# 源码机械生成，避免手抄误差）。
- 数字恒按中文读法展开（`2024` → `にせんにじゅうし`）、百分比、千位逗号、小数、
  日期横线与时间冒号一并处理；中文标点转日文标点；英文单词按「字読み」逐个字母读。
- 注册音素器 `ja-zh`，日语分析器在无显式 reading 时自动走该读音。

#### 🎛 合成语言与模型选择
- 主界面新增「合成语言」下拉：自动 / 日语 / 中文→日语 / 英语 / 中文（`zh-cvvc`）。
  「自动」按字符判定：含假名→日语，含汉字→中文→日语，含拉丁字母→英语。
- 新增「模型」下拉，选项由引擎 `models` 动态填充，不再硬取第一个模型。

#### 💾 USTX 导出
- 菜单新增「导出 USTX」，走 SAF 选择保存位置，写出 `utautts-project`（format_version 8），
  含 text、voicebank_id、tone、language、phonemizer、model_id、mora/pause/intonation 等字段。

#### 🤖 GitHub Actions 自动编译
- `.github/workflows/android.yml`：检出上游固定 commit → 打 `engine/utautts-android.patch`
  → 交叉编译双 ABI 的 Go/WORLD/Open JTalk → 打包 `data.zip` → `assembleRelease`
  → 校验签名与对齐 → 上传 artifact；打 `v*` tag 时自动建 Release。
- `scripts/build-native-android.sh`、`scripts/build-assets.py` 可在本地与 CI 复用。
- 仓库内保留 `engine/release.keystore`，保证 CI 产物与历史版本同签名、可覆盖安装。

### Changed
- `versionCode` 10200，`versionName` 1.2.0。
- 引擎补丁 `engine/utautts-android.patch` 增加 `internal/zhja`、`ja-zh` 音素器与分析器接入。

### Known limitations
- 英文单词在中日混排中按字母读，尚未做英语音译。
- `zh-cvvc` 与 `es/pt` 依赖 reference-matching 模型，包内未附带。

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
