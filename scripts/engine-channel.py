"""Sign a component release. Keys are local only. No upload is performed here."""
from pathlib import Path
import base64,hashlib,json,re,subprocess,sys,zipfile

host,host_index,target,target_index,key,out=map(Path,sys.argv[1:7])
def delivery_blocks(base, data, folder):
    # The v1 client accepts any verified slice of the pinned APK. Recover ZIP
    # members even if their offsets changed or a 512 KiB boundary moved.
    import gzip,struct
    from verity_delta import encode
    stream=gzip.decompress(encode(base,data))
    assert struct.unpack_from(">4sI",stream)==(b"VDP1",len(data))
    folder.mkdir(parents=True,exist_ok=True)
    blocks=[]
    def emit(start,stop,source):
        for pos in range(start,stop,524288):
            part=data[pos:min(stop,pos+524288)]
            off=-1 if source<0 else source+pos-start
            digest=sha(part)
            if off<0:
                (folder/(digest+'.bin')).write_bytes(part)
            else:
                assert base[off:off+len(part)]==part
            blocks.append([len(part),digest,off])
    i=8
    start=pos=0
    while i<len(stream):
        n,=struct.unpack_from(">i",stream,i)
        i+=4
        if n>0:
            i+=n
        else:
            off,=struct.unpack_from(">i",stream,i)
            i+=4
            # Coalesce small runs to keep the number of requests bounded.
            if -n>=16384:
                emit(start,pos,-1)
                emit(pos,pos-n,off)
                start=pos-n
        pos+=abs(n)
    assert pos==len(data) and i==len(stream)
    emit(start,pos,-1)
    assert 0<len(blocks)<=512 and sum(row[0] for row in blocks)==len(data)
    return blocks
def run(*cmd,data=None):
    return subprocess.check_output(list(map(str,cmd)),input=data)
def sha(data):return hashlib.sha256(data).hexdigest()
def b64(data):return base64.b64encode(data).decode()
def inspect(apk,index):
    pkg=run('aapt','dump','badging',apk).decode()
    name,code,version=re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([0-9.]+)'",pkg,re.M).groups()
    assert name=='cn.songxu.verity.debug' and "native-code: 'arm64-v8a'" in pkg and 'application-debuggable' not in pkg
    cert=re.findall('certificate SHA-256 digest: ([0-9a-f]{64})',run('apksigner','verify','--print-certs',apk).decode())
    assert len(cert)==1
    raw=apk.read_bytes()
    text=index.read_text()
    assert 'VERSION = "'+version+'"' in text and 'DIGEST = "'+sha(raw)+'"' in text
    def rows(name):
        return re.findall(r'"(\S+) (\d+) ([0-9a-f]{64})"',text.split(name+' = {')[1].split('};')[0])
    offsets={}
    blocks=[]
    pos=0
    for label,n,digest in rows('PARTS'):
        n=int(n)
        assert 0<n<=524288 and sha(raw[pos:pos+n])==digest
        offsets[digest]=pos
        blocks.append([n,digest])
        pos+=n
    assert pos==len(raw)
    with zipfile.ZipFile(apk) as z:
        fixed=sha(z.read('lib/arm64-v8a/libunpack200.so'))
        libs=[]
        for file,n,digest in rows('LIBS'):
            buf=z.read('lib/arm64-v8a/'+file)
            assert len(buf)==int(n) and sha(buf)==digest
            libs.append([file,int(n),digest])
        assert len(libs)>10
    permission=set(l for l in run('aapt','dump','permissions',apk).decode().splitlines() if 'permission' in l)
    return dict(version=version,code=int(code),size=pos,digest=sha(raw),blocks=blocks,libs=libs),offsets,cert,fixed,permission

old,offsets,cert,fixed,permissions=inspect(host,host_index)
new,_,newcert,newfixed,newpermissions=inspect(target,target_index)
assert cert==newcert and fixed==newfixed and newpermissions<=permissions
assert (old==new or (new['code']>old['code'] and new['version']!=old['version']))
new.update(format=1,shell=old['version'],base=old['digest'],package='cn.songxu.verity.debug',abi='arm64-v8a')
for block in new['blocks']:block.append(offsets.get(block[1],-1))
if len(sys.argv)==8:
    new['blocks']=delivery_blocks(host.read_bytes(),target.read_bytes(),Path(sys.argv[7]))
body=json.dumps(new,separators=(',',':'),sort_keys=True).encode()
public=run('openssl','ec','-in',key,'-pubout','-outform','DER')
src=Path(__file__).resolve().parents[1]/'shared/src/main/kotlin/cn/songxu/download/EngineChannel.kt'
assert '"'+b64(public)+'"' in src.read_text()
sig=run('openssl','dgst','-sha256','-sign',key,data=body)
encoded=json.dumps(dict(body=b64(body),signature=b64(sig)),separators=(',',':')).encode()
assert len(encoded)<65536
out.write_bytes(encoded)
print('shell',old['version'],'engine',new['version'],'blocks',len(new['blocks']),'changed bytes',sum(b[0] for b in new['blocks'] if b[2]<0))
