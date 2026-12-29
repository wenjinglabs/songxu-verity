"""Build VDP1 deltas against previous signed APKs. Standard library only."""
from pathlib import Path
import gzip
import hashlib
import json
import re
import struct
import sys


def digest(data):
    return hashlib.sha256(data).hexdigest()


def encode(old, new):
    # Index sparse anchors in the old signed byte stream. A moved ZIP member
    # can be copied at its new offset without recompressing any APK contents.
    anchor = 16
    index = {old[i:i+anchor]: i for i in range(0, len(old)-anchor+1, 128)}
    stream = bytearray(struct.pack(">4sI", b"VDP1", len(new)))
    start = pos = 0
    while pos+anchor <= len(new):
        match = index.get(new[pos:pos+anchor])
        if match is None:
            pos += 1
            continue
        a, b = pos, match
        while a > start and b > 0 and new[a-1] == old[b-1]:
            a -= 1
            b -= 1
        length = pos + anchor - a
        limit = min(len(new)-a, len(old)-b)
        for step in (65536, 1024, 32, 1):
            while length+step <= limit and new[a+length:a+length+step] == old[b+length:b+length+step]:
                length += step
        if length < 32:
            pos += 1
            continue
        if a > start:
            stream += struct.pack(">i", a-start) + new[start:a]
        stream += struct.pack(">ii", -length, b)
        start = pos = a+length
    if start < len(new):
        stream += struct.pack(">i", len(new)-start) + new[start:]
    return gzip.compress(bytes(stream), compresslevel=6, mtime=0)


def make(directory, kind, target, bases):
    directory.mkdir(parents=True, exist_ok=True)
    new = target.read_bytes()
    assert 0 < len(new) <= 300_000_000
    result = {}
    for path in sorted(bases, reverse=True):
        version = re.fullmatch(re.escape(kind)+r"-(\d{1,5}\.\d{1,5}\.\d{1,5})\.apk", path.name)[1]
        old = path.read_bytes()
        assert version not in result and 0 < len(old) <= 300_000_000
        patch = encode(old, new)
        if len(patch) >= len(new):
            continue
        sha = digest(patch)
        (directory / f"{kind}-{sha}.vdp").write_bytes(patch)
        result[version] = dict(baseSha256=digest(old),baseSize=len(old),size=len(patch),sha256=sha)
        print(f"{kind} from {version}: {len(patch)} / {len(new)} bytes",flush=True)
    (directory / f"{kind}.json").write_text(json.dumps(result, indent=2)+"\n")
    return result


if __name__ == "__main__":
    dest, apk, *previous = map(Path,sys.argv[1:])
    deltas=make(dest,"Verity",apk,previous)
    metadata=dict(targetSha256=digest(apk.read_bytes()),starterDeltas=deltas)
    apk.with_name(apk.stem+"-deltas.json").write_text(json.dumps(metadata,indent=2)+"\n")
