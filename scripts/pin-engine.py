"""Generate build-only metadata. No remote manifests are allowed to select the code we run."""
import hashlib, re, sys, zipfile
from pathlib import Path
apk, gen=map(Path,sys.argv[1:])
def sha(data): return hashlib.sha256(data).hexdigest()
version=re.fullmatch('FCL-preview-([0-9.]+)-arm64-v8a.apk',apk.name)[1]
lines=['package cn.songxu.start;', 'final class EngineInfo {',
       '    static final String VERSION = "'+version+'";',
       '    static final long BYTES = '+str(apk.stat().st_size)+'L;',
       '    static final String DIGEST = "'+sha(apk.read_bytes())+'";',
       '    static final String[] LIBS = {']
with zipfile.ZipFile(apk) as z:
    for name in sorted(z.namelist()):
        if not name.startswith("lib/arm64-v8a/"):continue
        lib=name.split('/')[-1]
        assert re.fullmatch(r'lib[A-Za-z0-9_.+-]+\.so',lib)
        data=z.read(name)
        if lib=='libunpack200.so':
            # Android requires stand-alone executables to be installed by the system.
            dest=gen/'jni/arm64-v8a'/lib
            dest.parent.mkdir(parents=True,exist_ok=True)
            dest.write_bytes(data)
        else:
            lines.append('        "'+lib+' '+str(len(data))+' '+sha(data)+'",')
assert len(lines)>10 and (gen/'jni/arm64-v8a/libunpack200.so').is_file()
dest=gen/'java/cn/songxu/start/EngineInfo.java'
dest.parent.mkdir(parents=True,exist_ok=True)
dest.write_text('\n'.join(lines+['    };','}','']))
