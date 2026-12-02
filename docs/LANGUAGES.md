# 多语言说明

App 界面支持 **简体中文 / English / 日本語**，默认跟随系统，也可以手动锁定。

## 资源分布

| 语言 | 目录 | 条目数 | 说明 |
| --- | --- | --- | --- |
| English（默认） | `app/src/main/res/values/strings.xml` | 83 | 系统语言不在下列两种时使用 |
| 简体中文 | `app/src/main/res/values-zh-rCN/strings.xml` | 83 | 也覆盖 `zh-Hans` 变体 |
| 日本語 | `app/src/main/res/values-ja/strings.xml` | 83 | — |

`values/colors.xml` 与 `values-night/colors.xml` 只管 MD3 配色，不含文案。
`res/xml/locales_config.xml` 声明可选语言，供 Android 13+ 的系统「应用语言」页读取。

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
