"""Run from the Android source root after dialog/voice.sh (see dialog/README.md)."""
import gzip,hashlib,sys
from pathlib import Path
root=Path(sys.argv[1])
lib=root/'jniLibs/arm64-v8a'
model=root/'sherpa-onnx-streaming-zipformer-zh-14M-2023-02-23'
out=root/'voice'
out.mkdir(exist_ok=True)
def sha(data):return hashlib.sha256(data).hexdigest()
assets=Path('FCL/src/main/assets')
lines=[]
for label,files in [('语音引擎',[(lib/'libonnxruntime.so','libonnxruntime.so'),(lib/'libsherpa-onnx-c-api.so','libsherpa-onnx-c-api.so'),(root/'libsongxuvoice.so','libsongxuvoice.so')]),
                    ('普通话听写',[(model/(s+'-epoch-99-avg-1.int8.onnx'),s+'.onnx') for s in ('encoder','decoder','joiner')]+[(model/'tokens.txt','tokens.txt')])]:
    total=0
    for file,name in files:
        raw=file.read_bytes()
        packed=gzip.compress(raw,compresslevel=7,mtime=0)
        total+=len(packed)
        for i in range(0,len(packed),524288):
            block=packed[i:i+524288]
            digest=sha(block)
            (out/(digest+'.bin')).write_bytes(block)
            lines.append(f'{label} {len(block)} {digest} {name} {sha(raw)} {len(raw)}')
    print(label,total)
(assets/'voice-parts.txt').write_text('\n'.join(lines)+'\n')
