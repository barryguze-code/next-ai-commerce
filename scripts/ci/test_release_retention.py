import unittest,tempfile,zipfile,os,time,json,fcntl,subprocess,sys
from pathlib import Path
from unittest.mock import patch
import release_retention as r
class RetentionTest(unittest.TestCase):
 def setUp(self):
  self.tmp=tempfile.TemporaryDirectory();self.app=Path(self.tmp.name).resolve();(self.app/'releases').mkdir();self.live=self.jar('next-ai-commerce-1.18.0-new.jar','1.18.0');(self.app/'next-ai-commerce.jar').symlink_to(self.live);self.old=self.jar('staged-old/application.jar','1.16.0');self.p=patch.object(r,'open_paths',return_value=set());self.p.start()
 def tearDown(self):self.p.stop();self.tmp.cleanup()
 def jar(self,n,v):
  p=self.app/'releases'/n;p.parent.mkdir(parents=True,exist_ok=True)
  with zipfile.ZipFile(p,'w')as z:z.writestr('META-INF/MANIFEST.MF','Start-Class: com.nextaicommerce.platform.NextAiCommerceApplication\nImplementation-Version: '+v+'\n');z.writestr('BOOT-INF/classes/releases/history.json','{"version":"'+v+'"}')
  os.utime(p,(time.time()-172800,)*2);return p
 def test_latest_three_and_notes_preserved(self):
  prior=self.jar('next-ai-commerce-1.17.1-a.jar','1.17.1');third=self.jar('next-ai-commerce-1.17.0-a.jar','1.17.0');note=self.old.parent/'release-notes.html';note.write_text('KEEP');plan=r.make_plan(self.app);r.apply_plan(plan,self.app);self.assertFalse(self.old.exists());self.assertTrue(all(x.exists()for x in [self.live,prior,third,note]));self.assertTrue(list((self.app/'release-notes-archive').glob('*')))
 def test_notes_archive_failure_prevents_deletion(self):
  with patch.object(r,'archive_notes',side_effect=OSError('disk full')):
   with self.assertRaises(OSError):r.make_plan(self.app)
  self.assertTrue(self.old.exists())
 def test_missing_archive_prevents_deletion(self):
  plan=r.make_plan(self.app);Path(plan['notesArchives'][0]['path']).unlink()
  with self.assertRaises(FileNotFoundError):r.apply_plan(plan,self.app)
  self.assertTrue(self.old.exists())
 def test_symlink_escape_preserved(self):
  outside=self.app/'outside.class';outside.write_text('KEEP');(self.old.parent/'escape.class').symlink_to(outside);r.apply_plan(r.make_plan(self.app),self.app);self.assertEqual(outside.read_text(),'KEEP')
 def test_changed_candidate_fails_before_any_unlink(self):
  plan=r.make_plan(self.app);self.old.write_text('changed')
  with self.assertRaises(ValueError):r.apply_plan(plan,self.app)
 def test_open_and_recovery_dependencies_preserved(self):
  with patch.object(r,'open_paths',return_value={str(self.old)}):self.assertFalse(r.make_plan(self.app)['candidates'])
  b=self.app/'backups';b.mkdir();(b/'recovery.json').write_text(json.dumps({'rollback':str(self.old)}));self.assertFalse(r.make_plan(self.app)['candidates'])
 def test_hardlinks_account_and_delete_correctly(self):
  copy=self.old.parent/'candidate.jar';os.link(self.old,copy);plan=r.make_plan(self.app);self.assertEqual(plan['estimatedReclaimedPhysicalBytes'],self.old.stat().st_blocks*512);r.apply_plan(plan,self.app);self.assertFalse(copy.exists())
 def test_recent_and_future_unactivated_preserved(self):
  os.utime(self.old,None);future=self.jar('future/application.jar','1.19.0');self.assertFalse(r.make_plan(self.app)['candidates']);self.assertTrue(future.exists())
 def test_proven_hotfix_artifact_and_notes(self):
  d=self.app/'hotfixes/old';d.mkdir(parents=True);f=d/'application.jar'
  with zipfile.ZipFile(f,'w')as z:z.writestr('META-INF/MANIFEST.MF','Start-Class: com.nextaicommerce.platform.NextAiCommerceApplication\nImplementation-Version: 1.15.0\n');z.writestr('BOOT-INF/classes/templates/release-notes.html','KEEP NOTES')
  os.utime(f,(time.time()-172800,)*2);note=d/'notes.json';note.write_text('KEEP');r.apply_plan(r.make_plan(self.app),self.app);self.assertFalse(f.exists());self.assertTrue(note.exists());self.assertTrue(any(x.read_text()=='KEEP NOTES'for x in (self.app/'release-notes-archive').iterdir()))
 def test_inherited_release_lock_avoids_deadlock_and_other_caller_is_blocked(self):
  lock=(self.app/'.release.lock').open('a');fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
  code="import sys;from pathlib import Path;import release_retention as r;r.APP=Path(sys.argv[1]);r.open_paths=lambda:set();sys.argv=['retention','--plan',str(r.APP/'plan.json')]+sys.argv[2:];r.main()"
  env=dict(os.environ,PYTHONPATH=str(Path(r.__file__).parent))
  try:
   good=subprocess.run([sys.executable,'-c',code,str(self.app),'--release-lock-fd',str(lock.fileno())],pass_fds=(lock.fileno(),),env=env,capture_output=True,timeout=10)
   self.assertEqual(good.returncode,0,good.stderr)
   blocked=subprocess.run([sys.executable,'-c',code,str(self.app)],env=env,capture_output=True,timeout=10)
   self.assertNotEqual(blocked.returncode,0);self.assertTrue(self.old.exists())
  finally:lock.close()
 def test_forged_current_kept_notes_and_log_targets_all_rejected_before_unlink(self):
  kept=self.jar('next-ai-commerce-1.17.1-a.jar','1.17.1');note=self.old.parent/'release-notes.md';note.write_text('KEEP');log=self.old.parent/'runtime.log';log.write_text('KEEP')
  for target in [self.live,kept,note,log]:
   plan=r.make_plan(self.app);plan['candidates'].append({'path':str(target),'version':'1.0.0','identity':r.identity(target),'sha256':r.digest(target)})
   with self.assertRaises(ValueError):r.apply_plan(plan,self.app)
   self.assertTrue(self.old.exists());self.assertTrue(target.exists())
 def test_current_inode_hardlink_disguised_as_old_class_rejected(self):
  fake=self.old.parent/'old.class';os.link(self.live,fake);plan=r.make_plan(self.app)
  with self.assertRaises(ValueError):r.apply_plan(plan,self.app)
  self.assertTrue(self.live.exists());self.assertTrue(self.old.exists())
 def test_changed_cleanup_root_symlink_rejects_before_any_unlink(self):
  plan=r.make_plan(self.app);outside=self.app/'outside';outside.mkdir();(self.app/'hotfixes').symlink_to(outside)
  with self.assertRaises(ValueError):r.apply_plan(plan,self.app)
  self.assertTrue(self.old.exists())
 def test_omitted_or_forged_embedded_notes_receipts_rejected(self):
  for receipts in [[],[{'sourceJar':str(self.old),'asset':'fake','sha256':'0'*64,'path':'fake'}]]:
   plan=r.make_plan(self.app);plan['notesArchives']=receipts
   with self.assertRaises(ValueError):r.apply_plan(plan,self.app)
   self.assertTrue(self.old.exists())
 def test_recent_completed_old_canonical_jar_can_be_removed_but_staging_held(self):
  canonical=self.jar('next-ai-commerce-1.16.0-old.jar','1.16.0');os.utime(canonical,None);os.utime(self.old,None);plan=r.make_plan(self.app);self.assertIn(str(canonical),[x['path']for x in plan['candidates']]);r.apply_plan(plan,self.app);self.assertFalse(canonical.exists());self.assertTrue(self.old.exists())
if __name__=='__main__':unittest.main()
