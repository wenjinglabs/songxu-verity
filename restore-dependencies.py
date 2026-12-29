"""python3 restore-dependencies.py /path/to/clean/FoldCraftLauncher"""
import hashlib,json,sys,shutil
from pathlib import Path
src=Path(sys.argv[1]).resolve()
dst=Path(__file__).resolve().parent
for name,sha in json.loads((dst/'upstream-files.json').read_text()).items():
    assert not Path(name).is_absolute() and '..' not in Path(name).parts
    original=src/name
    if hashlib.sha256(original.read_bytes()).hexdigest()!=sha:
        raise SystemExit('Wrong file '+name)
    (dst/name).parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(original,dst/name)
print("Dependencies restored")
