#!/usr/bin/env python3
"""Owner-authorized three-version deployment artifact retention; never touches backups/data/docs."""
import argparse,fcntl,hashlib,json,os,re,stat,time,zipfile
from pathlib import Path
APP=Path('/opt/next-ai-commerce')
KEEP_INITIAL=['1.18.0','1.17.1','1.17.0']

def digest(p):
 h=hashlib.sha256()
 with p.open('rb') as f:
  for b in iter(lambda:f.read(1024*1024),b''):h.update(b)
 return h.hexdigest()

def identity(p):
 s=p.lstat()
 if not stat.S_ISREG(s.st_mode):raise ValueError('Not a regular file: '+str(p))
 return dict(device=s.st_dev,inode=s.st_ino,size=s.st_size,mtimeNs=s.st_mtime_ns,uid=s.st_uid,links=s.st_nlink,blocks=s.st_blocks*512)

def version(p):
 try:
  with zipfile.ZipFile(p) as z:text=z.read('META-INF/MANIFEST.MF').decode()
  props=dict(x.split(': ',1)for x in text.splitlines()if ': 'in x)
  v=props.get('Implementation-Version','')
  if props.get('Start-Class')=='com.nextaicommerce.platform.NextAiCommerceApplication' and re.fullmatch(r'\d+\.\d+\.\d+',v):return v
 except (OSError,ValueError,KeyError,zipfile.BadZipFile):pass
 return None

def open_paths():
 out=set()
 for proc in Path('/proc').iterdir():
  if not proc.name.isdigit():continue
  for sub in ['fd','map_files']:
   try:
    for f in (proc/sub).iterdir():
     try:out.add(str(f.resolve(strict=True)))
     except OSError:pass
   except OSError:pass
 return out

def safe_path(root,p):
 # No symlink in any component; no escapes, notes, docs, data, or mixed-directory removal.
 rel=p.relative_to(root)
 for part in rel.parts:
  if part in ('.','..') or re.search(r'(release.?notes|readme|backup|recovery|customer|invoice|config|source)',part,re.I):return False
 cur=root
 for part in rel.parts:
  cur=cur/part
  if cur.is_symlink():return False
 return True

def recovery_refs(app):
 refs=set();base=app/'backups'
 if base.exists():
  for d,dirs,names in os.walk(base,followlinks=False):
   dirs[:]=[n for n in dirs if not(Path(d)/n).is_symlink()]
   for n in names:
    p=Path(d)/n
    if p.suffix!='.json' or p.is_symlink():continue
    try:
     if p.stat().st_size>2*1024**2:continue
     text=p.read_text()
     refs.update(re.findall(re.escape(str(app))+r'/(?:releases|hotfixes)/[^\s"\x27,}]+',text))
    except (OSError,UnicodeError):pass
 return refs

def note_assets(p):
 with zipfile.ZipFile(p) as z:
  for name in ('BOOT-INF/classes/releases/history.json','BOOT-INF/classes/templates/release-notes.html'):
   if name not in z.namelist():continue
   if z.getinfo(name).file_size>16*1024**2:raise ValueError('Unexpected notes asset size')
   data=z.read(name);h=hashlib.sha256(data).hexdigest()
   yield name,data,h,h+('-history.json' if name.endswith('.json')else'-release-notes.html')

def archive_notes(app,p):
 archive=app/'release-notes-archive';archive.mkdir(mode=0o700,exist_ok=True)
 if archive.is_symlink():raise ValueError('Notes archive must be a real directory')
 receipts=[]
 for name,data,h,filename in note_assets(p):
  target=archive/filename
  if target.exists():
   if target.is_symlink() or digest(target)!=h:raise ValueError('Notes archive collision')
  else:
   fd=os.open(target,os.O_WRONLY|os.O_CREAT|os.O_EXCL|os.O_NOFOLLOW,0o600)
   with os.fdopen(fd,'wb')as f:f.write(data);f.flush();os.fsync(f.fileno())
  receipts.append({'sourceJar':str(p),'asset':name,'path':str(target),'sha256':h,'bytes':len(data)})
 return receipts

def kept(app,current):
 f=app/'release-retention-history.json'
 history=json.loads(f.read_text()) if f.exists() else KEEP_INITIAL
 if not isinstance(history,list) or any(not re.fullmatch(r'\d+\.\d+\.\d+',x) for x in history):raise ValueError('Invalid activation history')
 return list(dict.fromkeys([current]+history))[:3]

def make_plan(app=APP,hash_files=True,now=None,cache=None):
 root=app/'releases';roots=[root,app/'hotfixes'];live=(app/'next-ai-commerce.jar').resolve(strict=True)
 if root.is_symlink() or not live.is_relative_to(root):raise ValueError('Unexpected release root/current target')
 current=version(live)
 if not current:raise ValueError('Current application version unavailable')
 keep=kept(app,current);opened=open_paths();refs=recovery_refs(app);now=time.time() if now is None else now;apps={};allfiles=[]
 for root in roots:
  if root.is_symlink():raise ValueError('Unexpected deployment root symlink')
  for d,dirs,names in os.walk(root,followlinks=False):
   dirs[:]=[x for x in dirs if not(Path(d)/x).is_symlink()]
   for n in names:
    p=Path(d)/n
    if not safe_path(root,p) or p.is_symlink() or not p.is_file():continue
    allfiles.append(p)
    if p.suffix=='.jar':
     v=version(p)
     if v:apps[p]=v
 protected_dirs={p.parent for p,v in apps.items()if v in keep and p.parent not in roots}
 candidates=[];preserved=[];notes=[]
 for p in allfiles:
  v=apps.get(p);anchor=None
  if v is None:
   anchors=[x for x in apps if x.parent not in roots and p.is_relative_to(x.parent)]
   if anchors:anchor=max(anchors,key=lambda x:len(x.parent.parts));v=apps[anchor]
  allowed=p.suffix in ('.jar','.class') or bool(re.fullmatch(r'recipe-\d+',p.name))
  if not allowed or not v or v in keep or tuple(map(int,v.split('.')))>=tuple(map(int,current.split('.'))):continue
  if any(p.is_relative_to(d)for d in protected_dirs) or str(p)in opened or str(p)in refs or p==live:
   preserved.append({'path':str(p),'reason':'retained version/open file/recovery dependency'});continue
  s=identity(p)
  canonical_old=p.parent==app/'releases' and p in apps and p.name.startswith('next-ai-commerce-')
  if s['mtimeNs']/1e9>now-24*3600 and not canonical_old:
   preserved.append({'path':str(p),'reason':'recent staging, possibly active'});continue
  row={'path':str(p),'version':v,'identity':s}
  if hash_files:
   if p in apps:notes.extend(archive_notes(app,p))
   cached=(cache or {}).get(str(p));row['sha256']=cached['sha256'] if cached and cached.get('identity')==s else digest(p)
   if identity(p)!=s:raise ValueError('Artifact changed during planning')
  candidates.append(row)
 groups={}
 for r in candidates:groups.setdefault((r['identity']['device'],r['identity']['inode']),[]).append(r)
 freed=sum(rs[0]['identity']['blocks']for rs in groups.values()if len(rs)==rs[0]['identity']['links'])
 return {'schema':1,'root':str(app/'releases'),'roots':[str(x)for x in roots],'current':str(live),'currentSha256':digest(live),'keepVersions':keep,'createdAt':now,'candidates':candidates,'estimatedReclaimedPhysicalBytes':freed,'preservedDependencies':preserved,'notesArchives':notes,'protectedArtifactInodes':list({(x.stat().st_dev,x.stat().st_ino)for x,v in apps.items()if v in keep}),'protectedPolicy':'All notes/docs/backups/data/config/source/logs; only proven old deployment jar/class/recipe files; no directory deletion'}

def apply_plan(plan,app=APP):
 if plan['schema']!=1 or plan['root']!=str(app/'releases'):raise ValueError('Wrong plan target')
 if time.time()-plan['createdAt']>3600:raise ValueError('Plan expired')
 live=(app/'next-ai-commerce.jar').resolve(strict=True)
 if str(live)!=plan['current'] or digest(live)!=plan['currentSha256'] or kept(app,version(live))!=plan['keepVersions']:raise ValueError('Current/retention identity changed')
 fresh=make_plan(app,hash_files=False)
 allowed={r['path']:r for r in fresh['candidates']}
 protected_inodes={tuple(x)for x in fresh['protectedArtifactInodes']}
 for row in plan['candidates']:
  actual=allowed.get(row['path'])
  if actual is None or actual['version']!=row.get('version') or (row['identity']['device'],row['identity']['inode'])in protected_inodes:raise ValueError('Apply-time old-artifact allowlist rejected '+row['path'])
 # Derive required assets from actual candidate bytes; an omitted/forged receipt is never permission to discard notes.
 if (app/'release-notes-archive').is_symlink():raise ValueError('Notes archive root is a symlink')
 receipts={(x.get('sourceJar'),x.get('asset'),x.get('sha256'),x.get('path'))for x in plan.get('notesArchives',[])}
 for row in plan['candidates']:
  p=Path(row['path'])
  if version(p):
   for asset,data,h,filename in note_assets(p):
    target=app/'release-notes-archive'/filename
    if (str(p),asset,h,str(target))not in receipts:raise ValueError('Required embedded notes receipt missing')
    if target.is_symlink() or digest(target)!=h:raise ValueError('Required embedded notes archive missing or changed')
 roots=[app/'releases',app/'hotfixes'];opened=open_paths();refs=recovery_refs(app)
 if plan.get('roots')!=[str(x)for x in roots]:raise ValueError('Unexpected cleanup roots')
 for note in plan.get('notesArchives',[]):
  n=Path(note['path'])
  if n.parent!=app/'release-notes-archive' or n.is_symlink() or digest(n)!=note['sha256']:raise ValueError('Archived release notes unavailable')
 # Preflight every target before first unlink; per-file recheck closes subsequent drift.
 for r in plan['candidates']:
  p=Path(r['path']);root=next((x for x in roots if p.is_relative_to(x)),None)
  if root is None or not safe_path(root,p)or str(p)in opened or str(p)in refs or identity(p)!=r['identity'] or digest(p)!=r['sha256']:raise ValueError('Candidate identity/protection changed: '+str(p))
 removed=[];unlinked={}
 for index,r in enumerate(plan['candidates']):
  p=Path(r['path']);root=next((x for x in roots if p.is_relative_to(x)),None)
  if index%100==0 or p.suffix=='.jar':opened=open_paths()
  expected=dict(r['identity']);key=(expected['device'],expected['inode']);expected['links']-=unlinked.get(key,0)
  if root is None or not safe_path(root,p)or identity(p)!=expected or str(p)in opened:raise ValueError('Candidate changed before unlink: '+str(p))
  # Unlink one file, never recursively remove its mixed-content parent directory.
  p.unlink();removed.append(str(p));unlinked[key]=unlinked.get(key,0)+1
 return {'removedFiles':len(removed),'paths':removed,'keepVersions':plan['keepVersions'],'current':str(live)}

def main():
 a=argparse.ArgumentParser();a.add_argument('--plan',type=Path);a.add_argument('--apply',type=Path);a.add_argument('--complete',action='store_true');a.add_argument('--release-lock-fd',type=int);args=a.parse_args();os.umask(0o077)
 release=(APP/'.release.lock').open('a') if args.release_lock_fd is None else None
 release_fd=release.fileno() if release is not None else args.release_lock_fd
 expected=(APP/'.release.lock').stat();actual=os.fstat(release_fd)
 if (expected.st_dev,expected.st_ino)!=(actual.st_dev,actual.st_ino):raise ValueError('Inherited release lock target differs')
 fcntl.flock(release_fd,fcntl.LOCK_EX|fcntl.LOCK_NB)
 lock=(APP/'.retention.lock').open('a');fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
 if args.complete:
  v=version((APP/'next-ai-commerce.jar').resolve(strict=True));history=kept(APP,v);tmp=APP/'release-retention-history.json.tmp';tmp.write_text(json.dumps(history));os.replace(tmp,APP/'release-retention-history.json');p=make_plan(APP);result=apply_plan(p,APP);(APP/'release-retention-last.json').write_text(json.dumps(result));print(json.dumps({'removedFiles':result['removedFiles'],'keepVersions':history}));return
 if args.plan:
  cached=json.loads(args.plan.read_text()) if args.plan.exists() else {}
  cache={r['path']:r for r in cached.get('candidates',[])}
  args.plan.write_text(json.dumps(make_plan(APP,cache=cache),indent=2));print(str(args.plan));return
 if args.apply:
  result=apply_plan(json.loads(args.apply.read_text()),APP)
  tmp=APP/'release-retention-history.json.tmp';tmp.write_text(json.dumps(result['keepVersions']));os.replace(tmp,APP/'release-retention-history.json')
  (APP/'release-retention-last.json').write_text(json.dumps(result));print(json.dumps(result));return
 a.error('Choose --plan, --apply, or post-success --complete')
if __name__=='__main__':main()
