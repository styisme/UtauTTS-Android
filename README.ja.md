[简体中文](README.md) | [English](README.en.md) | **日本語**

📖 **利用ガイド**：[中文](docs/USER_GUIDE_zh.md)

# UtauTTS Android

> [UtauTTS](https://github.com/yh2237/UtauTTS) の Go 合成エンジンを Android ネイティブアプリへ移植。
> Qt・Termux・外部ランタイム不要で、端末内だけでオフライン合成します。

[![Version](https://img.shields.io/badge/version-1.7.1-512BD4)](CHANGELOG.md)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Made with AI](https://img.shields.io/badge/made%20with-AI-FF6B6B)](docs/AI_DISCLOSURE.md)
[![Platform](https://img.shields.io/badge/platform-Android%205.0%2B-brightgreen)]()
[![UI](https://img.shields.io/badge/UI-Material%20Design%203-6750A4)]()

---

## ⚠️ AI 生成に関する開示

本プロジェクトは **AI 支援で生成** されています。Gradle 移行、Material 3 のレイアウト、
中・英・日のリソース、声庫インストーラのラッパー、本書は LLM が主に生成し、人間が要件・
設計判断・リリース判断を担当しました。ビルド機に `/dev/kvm` がないため、
**実機での動作確認は未実施**です（[docs/AI_DISCLOSURE.md](docs/AI_DISCLOSURE.md)）。

---

## 📦 バージョンと由来

現在：**v1.7.1**（`versionCode 10701`）。履歴は [CHANGELOG.md](CHANGELOG.md)。

- 上流：[yh2237/UtauTTS](https://github.com/yh2237/UtauTTS)（MIT）。
- v1.0.0 は手作業ビルド（`aapt2 + javac + d8 + apksigner`）の最小移植。
- v1.1.0 で Gradle/AGP へ移行し、UI を Material 3 に刷新、3 言語 UI と声庫取り込み、
  解析プレビュー・合成設定・声庫詳細を追加しました。

---

## ✨ 機能

- **Android TTS エンジン（v1.7.0）** — システムの「音声合成」で UtauTTS を選ぶと、他のアプリから
  `TextToSpeech.speak()` で読み上げできます。TTS 用声庫はアプリ設定で選択（再起動不要）。

- **Material Design 3**：Material3 DayNight テーマ、Android 12+ のダイナミックカラー、
  カード／Exposed Dropdown／TextField／Tonal・Filled ボタン／Slider・Switch。
- **中国語・英語・日本語 UI**：各 83 文字列。既定はシステム追従、アプリ内で手動切替。
  AppCompat の per-app locale で永続化（API 33+ はシステム設定にも表示）。
- **声庫の取り込み**：ZIP/UAR（Shift-JIS ファイル名・ZipSlip 対策・`install.txt` スキップ・
  単一ルート判定）、SAF フォルダー取り込み。`character.txt`/`character.yaml` を補完し、
  再起動なしでエンジンを再読み込み。
- **合成設定**：エンジンの可視 9 項目（モーラ長／ポーズ長／先頭無音／イントネーション／
  境界トーン／伸縮適応／ポーズ文脈／時間ワープ／ミクロ韻律）。
- **流れ**：解析（読み＋モーラ数）→ 波形合成 → 再生 → WAV 書き出し。

## 🆕 1.3.0 の主な変更

- **会話型メイン画面**：一文ごとに吹き出しを作り、順番に合成・再生。句読点と長い節で自動分割。
- **背景に声庫の立ち絵**を表示し、再生中は明るくする（OpenUtau 風）。
- 再生済みの吹き出しをタップするとその文だけ再生。単文モードはメニューから利用。

## 🆕 1.2.0 の主な変更

- **中国語→日本語音素器**（`ja-zh`、`styisme/openutau-cn-to-ja` 由来）：漢字→ピンイン→仮名。
  全拼マッピング 406 件・多音字 20 件、数字・日付・百分率は中国語読み、中国語句読点は日本語句読点へ。
- **合成言語・モデルの選択**：自動／日本語／中国語→日本語／英語／中国語（`zh-cvvc`）。
  自動判定は文字種で行う（仮名→日本語、漢字→ja-zh、ラテン文字→英語）。
- **USTX エクスポート**（SAF、`utautts-project`、format_version 8）。
- **CI**：GitHub Actions で APK を自動ビルド（ネイティブ 2 ABI・87 MiB の `data.zip`・Gradle release）。
  `v*` タグで Release を自動作成。[docs/CI.md](docs/CI.md) 参照。

## 🏗️ 構成

```
Java UI ── Engine.java ── JNI ──► libutautts.so（Go c-shared）
                                    ├─ internal/native
                                    ├─ internal/synth
                                    ├─ worldrender ──dlopen──► libutautts-world-engine.so
                                    └─ openjtalk   ──dlopen──► libutautts-openjtalk-engine.so
```

ネイティブライブラリは `jniLibs/<abi>/`、声庫・韻律モデル・JTalk 辞書は `assets/data.zip`
（初回起動で約 180 MB を展開）。

## 🔧 ビルド

Android SDK 35、JDK 17、Go 1.27+、NDK r27、CMake/Ninja、上流 UtauTTS のソースが必要です。
WORLD/Open JTalk をクロスコンパイルし、`-buildmode=c-shared` で `libutautts.so` を作り、
`assets/data.zip` を用意して `./build.sh` を実行します。署名は `../utautts.keystore` があれば
それを使い、無い場合は未署名になります。バイナリと keystore はリポジトリに含めません。

## ✅ 検証状況

リリースビルド成功、`aapt2` で minSdk 21 / target 35 / 両 ABI / zh-CN・ja を確認、
`apksigner`・`zipalign -P 16` 通過、エンジンの声庫インストールテスト通過。
**未検証**：実機・エミュレータでの操作（KVM なし）。

## ⚠️ 制限

- `reference-matching` は約 1 GB の ONNX モデルと ONNX Runtime が必要（上流でも任意）— 未同梱。
- ARM ABI のみ。x86_64 は別途ビルドが必要。
- `exportUstx` はプロジェクト JSON 全体が必要なため UI 未接続。
- CLI / HTTP Server はデスクトップ向けのため未移植。
- 同梱モデルは `frame-intonation-tcn-v12` のみのため、モデル選択 UI はありません。

## ライセンス

MIT（上流と同じ）。
