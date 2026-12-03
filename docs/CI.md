# 自动构建（GitHub Actions）

本仓库的 APK 全部由 CI 产出，不在本地手工打包。工作流文件：`.github/workflows/android.yml`。

## 触发方式

| 事件 | 行为 |
| --- | --- |
| push 到 `main` | 构建并上传 artifact（保留 90 天） |
| push `v*` tag（如 `v1.2.0`） | 构建 + 自动创建 GitHub Release，附 APK 与 `SHA256SUMS.txt` |
| Pull Request | 构建，验证补丁与源码没有编译问题 |
| 手动 `workflow_dispatch` | 同 push 到 main |

同一分支的旧任务会被新任务取消（`concurrency`），避免重复占用。

## 流水线步骤

1. **检出两个仓库**
   - 本仓库（Android 外壳、补丁、脚本）；
   - 上游 `yh2237/UtauTTS`，固定在 `UPSTREAM_REF` 指定的 commit。
     补丁是基于该提交生成的 diff，上游一旦前进，需要先 rebase 补丁再改这个 SHA。
2. **打引擎补丁**：`git -C upstream apply engine/utautts-android.patch`。
   补丁内容包含 `cmd/utautts-android`（c-shared 入口）、WORLD 与 Open JTalk 的
   `dlopen` 版本、`internal/native` 移动端路径，以及 `internal/zhja`（中文→日语读音）。
3. **交叉编译**：`scripts/build-native-android.sh`，ABI 为 `arm64-v8a`、`armeabi-v7a`；
   产出 `libutautts.so`、`libutautts-world-engine.so`、`libutautts-openjtalk-engine.so`，
   再 `llvm-strip` 瘦身。
4. **打包运行资源**：`scripts/build-assets.py`。
   音源 ZIP 内的文件名是 Shift-JIS，脚本按 `cp437 → cp932` 解码后落到 `voice/`；
   模型 JSON 放 `models/`；Open JTalk 词典从 `r9y9/open_jtalk` v1.11.1 发行包下载到 `runtime/`。
   最终压成 `app/src/main/assets/data.zip`（约 87 MiB），App 首启解压。
5. **签名**：只从仓库 secret `ANDROID_KEYSTORE_BASE64` 注入；仓库不保存 keystore。
   同时可设置 `UTAUTTS_STORE_PASSWORD` / `UTAUTTS_KEY_ALIAS` / `UTAUTTS_KEY_PASSWORD`。
   缺少 `ANDROID_KEYSTORE_BASE64` 时构建直接失败，避免临时密钥造成签名不一致。
   保持同一签名，用户才能覆盖安装升级。
6. **Gradle**：`./gradlew --no-daemon :app:assembleRelease`。
7. **校验**：`zipalign -c -P 16 4` 与 `apksigner verify --print-certs`，然后改名
   `UtauTTS-Android-v<version>.apk` 并生成 SHA-256。

## 本地复现同一套流程

```bash
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.2.12479018
export UPSTREAM=/path/to/UtauTTS   # 已 apply 补丁的上游源码

./scripts/build-native-android.sh "$UPSTREAM" app/src/main/jniLibs
python3 scripts/build-assets.py "$UPSTREAM" app/src/main/assets/data.zip
# 把维护者提供的 utautts.keystore 放到仓库根目录

./gradlew --no-daemon :app:assembleRelease
```

## 常见故障

- **补丁打不上**：上游 commit 变了。重新生成：
  `git -C upstream diff <base> -- . ':(exclude)android' > engine/utautts-android.patch`。
- **NDK 下载慢**：工作流对 `ndk;27.2.12479018` 做了缓存，首次仍会久一些。
- **签名不一致**：确认 `ANDROID_KEYSTORE_BASE64` secret 与历史版本使用同一份 keystore。
- **`data.zip` 缺失**：`app/src/main/assets/*.zip` 不入库，必须由第 4 步生成。
