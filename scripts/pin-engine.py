"""Pin the recovery engine and its independent 512 KiB delivery blocks."""
import hashlib, re, sys, zipfile
from pathlib import Path
from verity_delta import make
apk, gen, *bases=map(Path,sys.argv[1:])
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
# Partition at physical ZIP boundaries, preserving the original APK signature and alignment.
boundaries={
    'libEGL_angle.so':'画面显示', 'libSDL2.so':'触控和手柄',
    'libSimpleFPEWrapper.so':'设备兼容', 'libgl4es_114.so':'场景渲染',
    'libng_gl4es.so':'图形加速', 'libopenal.so':'声音与着色器',
    'libterracotta.so':'联机支持', 'libunpack200.so':'手机显卡驱动',
    'libzink_dri.so':'画面兼容',
}
parts=gen/'blocks'
parts.mkdir(parents=True,exist_ok=True)
cuts=[(0,'启动程序')]
with zipfile.ZipFile(apk) as z:
    for entry in sorted(z.infolist(),key=lambda e:e.header_offset):
        name=entry.filename
        label=None
        if name.startswith('lib/arm64-v8a/'):
            label=boundaries.get(name.split('/')[-1])
        elif name.startswith('assets/') and cuts[-1][1]=='画面兼容':
            label='模组支持'
        elif name=='AndroidManifest.xml':
            label='界面与资源索引'
        if label: cuts.append((entry.header_offset,label))
assert [label for _,label in cuts]==['启动程序',*boundaries.values(),'模组支持','界面与资源索引'], 'APK layout changed'
raw=apk.read_bytes()
lines.extend(['    };','    static final String[] PARTS = {'])
for (start,label),end in zip(cuts,[p for p,_ in cuts[1:]]+[len(raw)]):
    data=raw[start:end]
    for pos in range(0,len(data),512*1024):
        block=data[pos:pos+512*1024]
        digest=sha(block)
        (parts/(digest+'.bin')).write_bytes(block)
        lines.append('        "%s %d %s",'%(label,len(block),digest))
lines.extend(['    };','    static final String[] DELTAS = {'])
patches=make(gen/'deltas','engine',apk,bases)
for old,row in patches.items():
    lines.append('        "%s %d %s %d %s",'%(old,row['baseSize'],row['baseSha256'],row['size'],row['sha256']))
dest=gen/'java/cn/songxu/start/EngineInfo.java'
dest.parent.mkdir(parents=True,exist_ok=True)
dest.write_text('\n'.join(lines+['    };','}','']))
