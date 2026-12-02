"""Scoped owner-approved Minor release; review exact plan before execution."""
import fcntl,hashlib,json,os,re,shutil,subprocess,sys,time,zipfile
from pathlib import Path
APP=Path('/opt/next-ai-commerce');RESERVE=1024**3;CAP=768*1024**2;SCRATCH=128*1024**2;WAL=128*1024**2

def sha(p):
 h=hashlib.sha256()
 with Path(p).open('rb') as f:
  while b:=f.read(1024**2):h.update(b)
 return h.hexdigest()
def read(a):return subprocess.check_output(a,text=True).strip()
def run(a,**kw):return subprocess.run(a,check=True,**kw)
def env(pid):return dict(v.split('=',1) for v in Path('/proc/'+pid+'/environ').read_text().split('\0') if '=' in v)
def policy(e):return hashlib.sha256(json.dumps({k:v for k,v in e.items() if k.startswith(('APP_','AMAZON_','SHOPIFY_','FBA_','FEDEX_','SPRING_','MAIL_','DB_')) and k not in ('APP_BUILD_VERSION','APP_ADMIN_PASSWORD')},sort_keys=True).encode()).hexdigest()
def q(s):return read(['sudo','-u','postgres','psql','-d','next_ai_commerce','-XAtq','-v','ON_ERROR_STOP=1','-c',"BEGIN READ ONLY;SET LOCAL statement_timeout='10s';"+s+';COMMIT;'])
def history():return json.loads(q("SELECT coalesce(json_agg(json_build_array(installed_rank,version,type,checksum,success) ORDER BY installed_rank),'[]'::json)::text FROM flyway_schema_history"))
def space(n):assert shutil.disk_usage(APP).free>=n,'Insufficient release space; no cleanup authorized'
def healthy():
 for _ in range(90):
  if read(['systemctl','is-active','next-ai-commerce'])=='active' and subprocess.run(['curl','-fsS','--max-time','3','http://127.0.0.1:8080/login'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode==0:return
  time.sleep(1)
 raise RuntimeError('Startup smoke failed')
def idle():
 assert q("SELECT count(*) FROM marketplace_sync_jobs WHERE lease_owner IS NOT NULL AND lease_expires_at>clock_timestamp()")=='0','Active marketplace lease; wait without cancelling'
 assert q("SELECT count(*) FROM marketplace_sync_jobs WHERE status='RUNNING'")=='0','Running marketplace work; wait without cancelling'
 assert q("SELECT count(*) FROM marketplace_sync_jobs j JOIN marketplace_sync_runs r ON r.tenant_id=j.tenant_id AND r.id=j.sync_run_id WHERE r.sync_profile='FBA_MANUAL' AND j.status IN ('QUEUED','WAITING','RUNNING')")=='0','Manual FBA work pending'
def backup(p):
 with (p/'database.dump').open('xb') as f,(p/'backup.log').open('xb') as err:
  proc=subprocess.Popen(['timeout','600','sudo','-u','postgres','pg_dump','--format=custom','--compress=zstd:6','--lock-wait-timeout=5s','next_ai_commerce'],stdout=subprocess.PIPE,stderr=err);size=0
  try:
   while b:=proc.stdout.read(1024**2):
    size+=len(b)
    if size>CAP:raise RuntimeError('Backup exceeded768MiB cap; runtime unchanged')
    space(RESERVE+SCRATCH+WAL);f.write(b)
   f.flush();os.fsync(f.fileno());assert proc.wait()==0 and size>0,'Fresh backup failed'
  except BaseException:
   if proc.poll() is None:proc.terminate();proc.wait(timeout=10)
   raise
 run(['pg_restore','--list',str(p/'database.dump')],stdout=subprocess.DEVNULL)
 return {'sha256':sha(p/'database.dump'),'bytes':size,'path':str(p/'database.dump')}
def main():
 os.umask(0o077)
 plan=json.loads(Path(sys.argv[1]).read_text());assert plan['type']==3 and plan['databaseBackup'] and plan['migration']
 assert sha(__file__)==plan['operationSha256'];assert sha(Path(__file__).with_name('ApplyMinorReleaseMigrations.java'))==plan['migrationHelperSha256']
 package=Path(plan['candidate']);assert sha(package)==plan['packageSha256'] and package.stat().st_size==plan['packageBytes']
 lock=(APP/'.release.lock').open('a');fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
 live=APP/'next-ai-commerce.jar';start=APP/'bin/start';pid=read(['systemctl','show','next-ai-commerce','-p','MainPID','--value']);before=env(pid)
 assert pid==plan['baselinePid'] and sha(live)==plan['baselineJarSha256'] and sha(start)==plan['baselineLauncherSha256'] and policy(before)==plan['policySha256']
 assert history()==plan['history'],'Flyway baseline changed'
 assert before.get('SPRING_FLYWAY_ENABLED')=='false' and before.get('AMAZON_BUY_SHIPPING_ENABLED')=='false' and before.get('APP_FBA_SHIPMENT_WRITE_ENABLED')=='false' and before.get('APP_FBA_CHARGE_WRITE_ENABLED')=='false'
 idle();space(CAP+RESERVE+SCRATCH+WAL)
 evidence=APP/'backups'/('v'+plan['version']+'-'+plan['revision'][:12]);evidence.mkdir(mode=0o700,exist_ok=False)
 rollback=live.resolve();assert rollback!=live and str(rollback).startswith(str(APP/'releases')+'/'),'Expected existing stable release symlink'
 os.link(rollback,evidence/'previous.jar');shutil.copy2(start,evidence/'start');(evidence/'start').chmod(0o600)
 dump=backup(evidence);(evidence/'backup-receipt.json').write_text(json.dumps(dump))
 libs=evidence/'libs';migrations=evidence/'migrations';libs.mkdir();migrations.mkdir()
 with zipfile.ZipFile(package) as z:
  selected=[i for i in z.infolist() if i.filename.startswith('BOOT-INF/lib/') and i.filename.endswith('.jar') or i.filename.startswith('BOOT-INF/classes/db/migration/') and i.filename.endswith('.sql')]
  assert sum(i.file_size for i in selected)<SCRATCH
  for i in selected:
   dest=(libs if i.filename.startswith('BOOT-INF/lib/') else migrations)/Path(i.filename).name;dest.write_bytes(z.read(i))
 for n,h in plan['migrations'].items():assert sha(migrations/n)==h
 migration_env=dict(os.environ);migration_env.update(RELEASE_DB_URL=before.get('SPRING_DATASOURCE_URL',before.get('DB_URL','')),RELEASE_DB_USER=before.get('SPRING_DATASOURCE_USERNAME',before.get('DB_USER',before.get('DB_USERNAME',''))),RELEASE_DB_PASSWORD=before.get('SPRING_DATASOURCE_PASSWORD',before.get('DB_PASSWORD','')))
 java=['java','-Xmx256m','-cp',str(libs/'*'),str(Path(__file__).with_name('ApplyMinorReleaseMigrations.java')),str(migrations)]
 with (evidence/'migration.log').open('ab') as log:run(java+['validate'],env=migration_env,stdout=log,stderr=subprocess.STDOUT)
 original=start.read_bytes();match=list(re.finditer(rb'(?<![A-Za-z0-9_])APP_BUILD_VERSION=1\.14\.37(?=\s|$)',original));assert len(match)==1
 updated=original[:match[0].start()]+b'APP_BUILD_VERSION='+plan['version'].encode()+original[match[0].end():]
 assert history()==plan['history'] and sha(live)==plan['baselineJarSha256'] and sha(start)==plan['baselineLauncherSha256'] and policy(env(pid))==plan['policySha256'];idle();space(RESERVE+WAL)
 stopped=False
 try:
  run(['systemctl','stop','next-ai-commerce'],timeout=120);stopped=True;assert not Path('/proc/'+pid).exists(),'Previous PID has not exited'
  with (evidence/'migration.log').open('ab') as log:run(java+['migrate'],env=migration_env,stdout=log,stderr=subprocess.STDOUT)
  after_history=history();assert len(after_history)==162 and all(r[4] for r in after_history) and after_history[:146]==plan['history']
  release=APP/'releases'/('next-ai-commerce-'+plan['version']+'-'+plan['revision'][:12]+'.jar');os.link(package,release);release.chmod(0o640);os.chown(release,int(read(['id','-u','nextaicommerce'])),int(read(['id','-g','nextaicommerce'])))
  tmp=APP/'next-ai-commerce.jar.minor-new';assert not tmp.exists();tmp.symlink_to(release);os.replace(tmp,live);start.write_bytes(updated)
  run(['systemctl','start','next-ai-commerce']);healthy();after_pid=read(['systemctl','show','next-ai-commerce','-p','MainPID','--value']);after=env(after_pid)
  assert sha(live)==plan['packageSha256'] and policy(after)==plan['policySha256'] and after.get('APP_BUILD_VERSION')==plan['version']
  run(['curl','-fsS','--max-time','15','https://app.nextaicommerce.com/login'],stdout=subprocess.DEVNULL)
  receipt={'version':plan['version'],'revision':plan['revision'],'jar':sha(live),'pid':after_pid,'schema':162,'policyPreserved':True,'backup':dump,'dataImported':False,'localUntouched':True}
  (evidence/'completion.json').write_text(json.dumps(receipt,indent=2));print(json.dumps(receipt))
 except BaseException:
  if stopped:
   run(['systemctl','stop','next-ai-commerce'],timeout=120);start.write_bytes(original);tmp=APP/'next-ai-commerce.jar.minor-rollback';assert not tmp.exists();tmp.symlink_to(rollback);os.replace(tmp,live);run(['systemctl','start','next-ai-commerce']);healthy();assert policy(env(read(['systemctl','show','next-ai-commerce','-p','MainPID','--value'])))==plan['policySha256']
   print('Previous compatible application restored; additive schema/backup retained; no database restore')
  raise
if __name__=='__main__':main()
