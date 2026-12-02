# Contributing

感谢愿意花时间改进 UtauTTS Android。这个项目体量不大，但涉及「Java UI + Go c-shared + 两套 C++ 引擎」，
提交前请先读完这份约定，能省掉很多往返。

## 开发环境

| 组件 | 版本 |
| --- | --- |
| JDK | 17 |
| Gradle | 8.10.2（AGP 8.7.3） |
| Android SDK | 35（Build-Tools 35.0.0） |
| Go | 1.27+ |
| NDK | r27（27.2.12479018） |
| CMake / Ninja | 系统自带版本即可 |

`local.properties` 写 `sdk.dir`，已被 gitignore。

## 构建

完整步骤见 [README「构建」](README.md#-构建)。最短路径：

```bash
# jniLibs 与 assets 准备好之后
./build.sh                     # :app:assembleRelease
./build.sh :app:assembleDebug  # 调试包
```

仓库**不包含** `assets/data.zip`、`jniLibs/`、keystore 与 APK，请不要在 PR 里提交它们。

## 代码约定

- Java 8 源码级别（`sourceCompatibility 1.8`），不要用 API 21 不支持的平台 API；
- 所有用户可见文字必须进 `strings.xml`，三语（en / zh-rCN / ja）同步补齐，禁止硬编码；
- 引擎调用只能在 `MainActivity` 的单一 worker 线程上进行，UI 线程不得直接 `engine.call`；
- 新增引擎方法时，先确认 `internal/native/engine.go` 的 `Call` switch 已支持，再在 Java 侧封装；
- 布局优先用 Material 3 组件与主题属性（`?attr/colorSurface` 等），不要写死颜色；
- 注释用中文，解释「为什么」而不是复述「做了什么」。

## 提交信息

采用 Conventional Commits 前缀，正文写清动机与验证方式：

```
feat(ui): 音源详情增加别名条目统计
fix(import): 根层散文件 ZIP 保留原压缩包名
docs: 补充 OpenUtau 安装逻辑对照表
```

一个提交只做一件事；格式化/重排不要混在功能提交里。

## Pull Request

请附：

1. **改动动机**：解决什么问题，为什么选这个方案；
2. **影响面**：是否会改动引擎协议、是否需要重新编译 `.so`；
3. **验证**：跑了哪些命令、是否有真机截图/日志。没有真机验证请明确写「未验证」；
4. **三语检查**：新增文案是否 en/zh/ja 齐全。

## 关于 AI 生成代码

本项目大量使用 AI 辅助，这不禁止，但要求**披露与负责**：

- 在 PR 描述里说明哪些部分由 AI 生成、你是否逐行审阅；
- AI 生成的代码必须能通过构建，并且你理解它的行为；
- 不要提交「看起来能跑」但没验证过的原生/并发代码；
- 遵循 [AI 开发规范](https://github.com/styisme/ai-development-guidelines)。

## 报告问题

Issue 里请带上：设备型号 / Android 版本 / ABI、APK 版本（关于页可见）、复现步骤、
以及 `adb logcat` 中 `utautts` 或 `AndroidRuntime` 相关片段（如有）。
音源相关问题请注明声库名称与来源。
