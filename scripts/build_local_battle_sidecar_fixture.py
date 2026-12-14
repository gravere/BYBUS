"""Isolate the qualified local Android 11009 QA fixture without editing its input.
Requires UnityPy, and the caller must provide the exact prequalified artifact.
The output is structurally checked only; never pass it to the catalog/cache path.
"""
from pathlib import Path
import gc, hashlib, sys, UnityPy
UnityPy.config.FALLBACK_UNITY_VERSION='6000.3.12f1'
sha=lambda b: hashlib.sha256(b).hexdigest()
if not __debug__:
    raise SystemExit("Validation requires Python assertions; do not use -O")
if len(sys.argv) != 3:
    raise SystemExit(f"Usage: {sys.argv[0]} QUALIFIED_ANDROID_BUNDLE NEW_SIDECAR_BUNDLE")
source,out=map(Path,sys.argv[1:])
assert not out.exists() and source.resolve()!=out.resolve()
def bundle(path):
 f=next(iter(UnityPy.load(path.read_bytes()).files.values()))
 cab,blob=next((k,v) for k,v in f.files.items() if hasattr(v,'objects'))
 return f,cab,blob
def manifest(blob):
 return next(x for x in blob.objects.values() if x.type.name=='AssetBundle')
def digest_stream(f):
 f.Position=0
 h=hashlib.sha256()
 while f.Position<f.Length:
  h.update(f.read(min(1048576, f.Length-f.Position)))
 return h.hexdigest()
def meta(blob):
 return [(x.path,str(x.guid),x.type) for x in blob.externals]
with source.open('rb') as fp:
 origin=hashlib.file_digest(fp,'sha256').hexdigest()
assert origin=='36a603fe52095a133cc8158853774abd90862980208adb2347b7a7bfeb42c8d0'
file,old,blob=bundle(source)
new='CAB-'+sha(('BYBUS isolated battle namespace 1:'+origin).encode())[:32]
names={k:new+k[len(old):] for k in file.files}
assert old!=new and all(k.startswith(old) for k in names) and len(names)==3
pre_hash={i:sha(o.get_raw_data()) for i,o in blob.objects.items()}
before_ext=meta(blob)
streams={names[k]:digest_stream(x) for k,x in file.files.items() if k!=old}
m=manifest(blob); man=m.read_typetree(check_read=True)
assert man['m_AssetBundleName']=='8a58254572d83d9e21a8458bba0b166f.bundle'
man['m_Name']=man['m_AssetBundleName']='bybus-'+new[4:]+'.bundle'
m.save_typetree(man)
changed={m.path_id}
old_path='archive:/'+old+'/'+old+'.bybus-rgba.resS'
new_path='archive:/'+new+'/'+new+'.bybus-rgba.resS'
for oid,o in blob.objects.items():
 if o.type.name!='Texture2D':continue
 d=o.read_typetree(check_read=True)
 st=d.get('m_StreamData',{})
 if st.get('size',0):
  assert st['path']==old_path
  st['path']=new_path
  o.save_typetree(d)
  changed.add(oid)
assert len(changed)==83
file.files={names[k]:v for k,v in file.files.items()}
blob.name=new
pending=out.with_suffix(out.suffix+'.pending')
with pending.open('xb') as fd:
 fd.write(file.save(packer='lz4'))
del file,blob
gc.collect()
f,c,b=bundle(pending)
assert c==new and set(f.files)==set(names.values()) and meta(b)==before_ext
assert set(pre_hash)==set(b.objects)
assert {i for i,o in b.objects.items() if pre_hash[i]!=sha(o.get_raw_data())}==changed
assert manifest(b).read_typetree(check_read=True)==man
assert all(digest_stream(f.files[name])==digest for name,digest in streams.items())
assert all(b.objects[i].read_typetree(check_read=True)['m_StreamData']['path']==new_path for i in changed if i!=m.path_id)
del f,b
gc.collect()
pending.rename(out)
with out.open('rb') as fp: print('private namespace artifact',out.stat().st_size,'SHA256',hashlib.file_digest(fp,'sha256').hexdigest())
print('objects',len(pre_hash),'modified',len(changed),'external references',len(before_ext))
