from pathlib import Path
import hashlib
base = Path('FCL')
assets = base/'src/main/assets'
root = assets/'app_runtime'
entries=[]
def register(file, target):
    entries.append(f"{target} {file.stat().st_size} {hashlib.sha512(file.read_bytes()).hexdigest()} {file.relative_to(base)}")
for j in ['jre8','jre17']:
    for name in ['universal.tar.xz','bin-arm64.tar.xz','version']:
        register(base/'src/main/jreAssets/app_runtime/java'/j/name, 'archives/'+j+'/'+name)
for folder in ['caciocavallo', 'caciocavallo17','lwjgl/3.3.3']:
    for file in sorted((root/folder).iterdir()):
        if file.is_file(): register(file, str(file.relative_to(root)))
register(root/'jna/5.13.0/natives/arm64-v8a/libjnidispatch.so','jna/5.13.0/libjnidispatch.so')
register(base/'libs/lwjgl-3.3.3-natives-release.aar','archives/lwjgl.aar')
(assets/'verity-runtime.txt').write_text('\n'.join(entries)+'\n')
