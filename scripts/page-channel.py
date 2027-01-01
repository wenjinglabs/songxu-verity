"""Build a complete offline page release. Never uploads, never accepts external URLs."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("sources", type=Path, help="directory of all current Java modules")
parser.add_argument("serial", type=int, help="strictly increasing snapshot and changed page revision")
parser.add_argument("key", type=Path)
parser.add_argument("out", type=Path)
parser.add_argument("--previous", type=Path, help="previous signed catalog for this engine")
args = parser.parse_args()
sdk = Path(os.environ["ANDROID_HOME"])
gradle = (root / "FCL/build.gradle.kts").read_text()
version = re.search(r'versionName = "([0-9.]+)"', gradle)[1]
code = int(re.search(r'versionCode = (\d+)', gradle)[1])
api = root / "FCL/src/main/java/cn/songxu/pages/PageProgram.java"
routes = {"Home", "Help", "Mine", "Settings", "Roles", "Friends", "Feedback", "Tickets",
          "Updates", "Themes", "Chat", "Notices"}
meta = dict(kind="songxu.pages", format=1, package="cn.songxu.verity.debug",
            engine=version, engineCode=code)


def run(*cmd, data=None):
    return subprocess.run(cmd, input=data, stdout=subprocess.PIPE, check=True).stdout


def encode(b):
    return base64.b64encode(b).decode("ascii")


def package(tmp):
    public = run("openssl", "pkey", "-in", args.key, "-pubout", "-outform", "DER")
    src = root / "shared/src/main/kotlin/cn/songxu/download/EngineChannel.kt"
    if '"'+encode(public)+'"' not in src.read_text():
        raise ValueError("signing key mismatch")
    previous = {"serial": 0, "pages": {}}
    if args.previous:
        envelope = json.loads(args.previous.read_bytes())
        raw = base64.b64decode(envelope["body"], validate=True)
        (tmp/"sig").write_bytes(base64.b64decode(envelope["signature"], validate=True))
        (tmp/"pub").write_bytes(run("openssl", "pkey", "-in", args.key, "-pubout"))
        run("openssl", "dgst", "-sha256", "-verify", tmp/"pub", "-signature", tmp/"sig", data=raw)
        previous = json.loads(raw)
        if any(previous[k] != v for k, v in meta.items()):
            raise ValueError("wrong previous engine or channel")
    if not previous["serial"] < args.serial < 2**63:
        raise ValueError("serial must increase")
    pages = {}
    run("javac", "-proc:none", "--release", "8", "-d", tmp/"abi", api)
    files = args.out/"pages/v1"
    files.mkdir(parents=True, exist_ok=True)
    for source in sorted(args.sources.glob("*.java")):
        name = source.stem
        if name not in routes:
            raise ValueError(name)
        classes = tmp/name
        run("javac", "-g:none", "-proc:none", "--release", "8", "-encoding", "UTF-8",
            "-classpath", tmp/"abi", "-d", classes, source)
        entry = classes/f"cn/songxu/pages/live/{name}.class"
        if list(classes.rglob("*.class")) != [entry]:
            raise ValueError("expected one public class per module")
        run("d8", "--min-api", "29", "--lib", sdk/"platforms/android-37.0/android.jar",
            "--classpath", tmp/"abi", "--output", classes, entry)
        dex = (classes/"classes.dex").read_bytes()
        if not 0 < len(dex) <= 131072:
            raise ValueError("page too large")
        digest = hashlib.sha256(dex).hexdigest()
        (files/(digest+".dex")).write_bytes(dex)
        old = previous["pages"].get(name)
        pages[name] = old if old and old["digest"] == digest else dict(
            revision=args.serial, size=len(dex), digest=digest)
    if not pages or previous["pages"].keys() - pages.keys():
        raise ValueError("empty catalog or lost module")
    body = json.dumps(dict(meta, serial=args.serial, pages=pages),
                      separators=(",", ":"), sort_keys=True).encode()
    signature = run("openssl", "dgst", "-sha256", "-sign", args.key, data=body)
    envelope = json.dumps(dict(body=encode(body), signature=encode(signature))).encode()
    if len(envelope) > 65536:
        raise ValueError("catalog too large")
    (args.out/f"pages-{version}.json").write_bytes(envelope)
    print(version, code, args.serial, pages)


with tempfile.TemporaryDirectory() as tmp:
    package(Path(tmp))
