#!/usr/bin/env python3
"""把上游音源 / 模型 / Open JTalk 词典打包成 App 首启解压的 assets/data.zip。

用法: build-assets.py <upstream源码目录> <输出 data.zip>

包内布局（与 Java 侧 UtauTTSApp.extractAssets 的期望一致）:
  voice/<音源名>/...
  models/frame-intonation-tcn-v12.json
  runtime/open_jtalk_dic_utf_8-1.11/...
"""
import io
import os
import shutil
import sys
import tarfile
import tempfile
import urllib.request
import zipfile

DICT_URL = os.environ.get(
    "OPEN_JTALK_DICT_URL",
    "https://github.com/r9y9/open_jtalk/releases/download/v1.11.1/open_jtalk_dic_utf_8-1.11.tar.gz",
)
MODEL_NAME = "frame-intonation-tcn-v12.json"


def extract_voicebank(archive: str, destination: str) -> str:
    """UTAU 音源 ZIP のファイル名は Shift-JIS のことが多いので明示的に復号する。"""
    os.makedirs(destination, exist_ok=True)
    with zipfile.ZipFile(archive) as source:
        for info in source.infolist():
            name = info.filename
            if not (info.flag_bits & 0x800):
                try:
                    name = name.encode("cp437").decode("cp932")
                except UnicodeError:
                    pass
            if name.endswith("/"):
                continue
            target = os.path.join(destination, name)
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with source.open(info) as src, open(target, "wb") as dst:
                shutil.copyfileobj(src, dst)
    # 顶层目录名就是音源名
    entries = [entry for entry in os.listdir(destination) if os.path.isdir(os.path.join(destination, entry))]
    return entries[0] if entries else ""


def download_dictionary(destination: str) -> None:
    with urllib.request.urlopen(DICT_URL, timeout=600) as response:
        payload = response.read()
    with tarfile.open(fileobj=io.BytesIO(payload), mode="r:gz") as archive:
        for member in archive.getmembers():
            if member.name.startswith("/") or ".." in member.name.split("/"):
                continue
            archive.extract(member, destination)


def main() -> None:
    if len(sys.argv) != 3:
        raise SystemExit("usage: build-assets.py <upstream-dir> <out-data.zip>")
    upstream, output = sys.argv[1], sys.argv[2]

    with tempfile.TemporaryDirectory() as work:
        data = os.path.join(work, "data")
        voice_root = os.path.join(data, "voice")
        os.makedirs(voice_root, exist_ok=True)
        banks = [name for name in os.listdir(os.path.join(upstream, "voice")) if name.endswith(".zip")]
        if not banks:
            raise SystemExit("no voicebank zip found in upstream/voice")
        for bank in banks:
            name = extract_voicebank(os.path.join(upstream, "voice", bank), voice_root)
            print(f"voicebank: {name}")

        models = os.path.join(data, "models")
        os.makedirs(models, exist_ok=True)
        local_models = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "models")
        for name in ("frame-intonation-tcn-v12.json", "frame-intonation-tcn-zh-v1.json", "frame-intonation-tcn-en-v1.json", "frame-intonation-tcn-ja-zh-v1.json", "frame-intonation-tcn-en-ja-v1.json"):
            source = os.path.join(upstream, "models", name)
            if not os.path.exists(source):
                source = os.path.join(local_models, name)
            shutil.copy2(source, os.path.join(models, name))

        runtime = os.path.join(data, "runtime")
        os.makedirs(runtime, exist_ok=True)
        download_dictionary(runtime)
        print("dictionary: open_jtalk_dic_utf_8-1.11")

        os.makedirs(os.path.dirname(os.path.abspath(output)), exist_ok=True)
        with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
            for root, _, files in os.walk(data):
                for file in files:
                    path = os.path.join(root, file)
                    archive.write(path, os.path.relpath(path, data))
    size = os.path.getsize(output)
    print(f"assets: {output} ({size / 1024 / 1024:.1f} MiB)")


if __name__ == "__main__":
    main()
