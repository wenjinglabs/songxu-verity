"""Build the immutable ARM64 download from the exact files in the launcher index."""
from pathlib import Path
import hashlib, zipfile, sys
root=Path(__file__).resolve().parents[1]/'FCL'
out=Path(sys.argv[1])
with zipfile.ZipFile(out,'w') as archive:
    for line in (root/'src/main/assets/verity-runtime.txt').read_text().splitlines():
        target,size,digest,name=line.split(' ')
        data=(root/name).read_bytes()
        assert len(data)==int(size) and hashlib.sha512(data).hexdigest()==digest
        archive.writestr(zipfile.ZipInfo(target),data)
    archive.writestr(zipfile.ZipInfo('LICENSE'),(root.parent/'LICENSE').read_bytes())
    archive.writestr(zipfile.ZipInfo('SOURCE.txt'),b'Fold Craft Launcher, FCL-Team\nhttps://github.com/FCL-Team/FoldCraftLauncher/tree/07e0ebffcbf06a9c59e70a775ef411c75b5f8ecd\nhttps://github.com/wenjinglabs/songxu-verity\n')
print(out.stat().st_size,hashlib.sha256(out.read_bytes()).hexdigest())
