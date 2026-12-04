# 多语言说明

App 界面支持 **简体中文 / English / 日本語**，默认跟随系统，也可以手动锁定。

## 资源分布

| 语言 | 目录 | 条目数 | 说明 |
| --- | --- | --- | --- |
| English（默认） | `app/src/main/res/values/strings.xml` | 94 | 系统语言不在下列两种时使用 |
| 简体中文 | `app/src/main/res/values-zh-rCN/strings.xml` | 94 | 也覆盖 `zh-Hans` 变体 |
| 日本語 | `app/src/main/res/values-ja/strings.xml` | 94 | — |

`values/colors.xml` 与 `values-night/colors.xml` 只管 MD3 配色，不含文案。
`res/xml/locales_config.xml` 声明可选语言，供 Android 13+ 的系统「应用语言」页读取。

## 界面语言 ≠ 合成语言

两套概念分开，互不影响：

| | 作用 | 入口 |
| --- | --- | --- |
| **界面语言** | 菜单、按钮、提示的显示语言 | 右上角「语言」/ 系统「应用语言」 |
| **合成语言** | 送进引擎的 `language` + `phonemizer` | 主界面「合成语言」下拉 |

合成语言选项：

- **自动**：按输入字符判定——含假名 → 日语；含汉字 → 中文→日语（`ja-zh`）；含拉丁字母 → 英语；
- **日语** `ja/ja-kana`：日语音源唱日文；
- **中文 → 日语** `ja/ja-zh`：汉字转拼音再转日语音节，保留四声并按音节生成语调；
- **英语** `en/en-arpasing`；
- **英语 → 日语** `ja/en-ja`：英文 ARPAbet 转假名，并保留词重音生成语调；
- **中文** `zh/zh-cvvc`：波形合成路径需要 reference-matching 模型，包内未附带；内置的 `frame-intonation-tcn-zh-v1` 是语调 TCN，不负责波形合成。
- **中文（日语声库）** `ja-zh`：内置 `frame-intonation-tcn-ja-zh-v1` 语调模型，按假名音节使用四声；选择该模型后不再走纯规则轮廓。
- **英文（日语声库）** `en-ja`：内置 `frame-intonation-tcn-en-ja-v1` 语调模型，按假名音节使用词重音；选择该模型后不再走纯规则轮廓。

混排输入（如「你好、こんにちは world」）在「自动」下按整体判定走 `ja-zh`：
假名原样保留、汉字按中文读音、英文按字母读。要精确控制时直接手动选语言。

## 切换机制

```
应用内选择
   │
   ├─「跟随系统」→ AppCompatDelegate.setApplicationLocales(空 list)
   └─「简体中文」→ forLanguageTags("zh-CN") / "en" / "ja"
                       │
                       ├─ API 33+：系统 per-app language 持久化，并出现在系统设置
                       └─ API 21–32：AppCompat 通过 AppLocalesMetadataHolderService
                                      (autoStoreLocales=true) 写入本地并重建 Activity
```

代码位置：

- `LocaleUtil.java`：`apply(tag)` / `current()`
- `MainActivity.showLanguageDialog()`：菜单里的三项选择
- `AndroidManifest.xml`：`android:localeConfig` + `autoStoreLocales` 服务

## 新增一种语言

1. 复制 `values/strings.xml` 到 `values-<tag>/strings.xml`（如 `values-ko`），逐条翻译；
2. 在 `res/xml/locales_config.xml` 里加 `<locale android:name="ko" />`；
3. 在 `LocaleUtil` 的 `current()` 增加 `ko` 的映射，并在 `MainActivity` 的语言对话框加一项；
4. 跑一次 `./build.sh`，确认 `aapt2 dump resources` 里该语言的所有 key 都能解析；
5. 同步更新 README 顶部语言切换与 `docs/LANGUAGES.md` 表格。

## 约定

- 禁止在 Java/布局里硬编码用户可见文字，必须走 `@string/...`；
- 新增文案必须三语同时补齐，缺翻译时宁可用英文兜底，也不要留空；
- 中文与日文标点按各语言习惯（`，。` vs `、。`），不要直接机翻标点；
- 动态拼接优先用带参数的资源（`%1$s` / `%1$d`），不要用字符串相加。
