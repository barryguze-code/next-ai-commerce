import importlib.util,unittest,tempfile,json,sys
from pathlib import Path
from unittest.mock import patch
spec=importlib.util.spec_from_file_location('release',Path(__file__).with_name('release-minor-1.15.0.py'));m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
class Guards(unittest.TestCase):
 def test_pending_only_validation_preserves_applied_checksum_checks(self):
  source=Path(__file__).with_name('ApplyMinorReleaseMigrations.java').read_text()
  self.assertIn('.ignoreMigrationPatterns("*:pending")',source)
  self.assertNotIn('*:missing',source);self.assertNotIn('*:future',source)
  self.assertIn('.target("162")',source)
  self.assertIn('rangeClosed(147,162)',source)
  self.assertLess(source.index('flyway.validate()'),source.index('flyway.migrate()'))
 def test_existing_credential_and_policy_changes_are_detected(self):
  a={'DB_PASSWORD':'private-a','AMAZON_WRITE_ENABLED':'true','APP_BUILD_VERSION':'1.14.37'}
  b=dict(a,APP_BUILD_VERSION='1.15.0');self.assertEqual(m.policy(a),m.policy(b))
  self.assertNotEqual(m.policy(a),m.policy(dict(a,DB_PASSWORD='private-b')))
  self.assertNotEqual(m.policy(a),m.policy(dict(a,AMAZON_WRITE_ENABLED='false')))
 def test_active_marketplace_lease_blocks_before_stop(self):
  with patch.object(m,'q',return_value='1'),self.assertRaisesRegex(AssertionError,'Active marketplace lease'):m.idle()
 def test_running_worker_blocks_even_without_lease(self):
  with patch.object(m,'q',side_effect=['0','1']),self.assertRaisesRegex(AssertionError,'Running marketplace work'):m.idle()
 def test_manual_queued_work_blocks(self):
  with patch.object(m,'q',side_effect=['0','0','1']),self.assertRaisesRegex(AssertionError,'Manual FBA work'):m.idle()
 def test_idle_checks_all_three_domains(self):
  with patch.object(m,'q',side_effect=['0','0','0']) as q:m.idle();self.assertEqual(q.call_count,3)
 def test_low_space_fails_without_cleanup(self):
  with patch.object(m.shutil,'disk_usage') as du:
   du.return_value.free=10
   with self.assertRaisesRegex(AssertionError,'Insufficient release space'):m.space(11)
 def test_hotfix_or_backup_waiver_is_rejected_before_service_access(self):
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/'plan.json';p.write_text(json.dumps({'type':1,'databaseBackup':False,'migration':False}))
   with patch.object(sys,'argv',['release',str(p)]),patch.object(m,'read') as read,self.assertRaises(AssertionError):m.main()
   read.assert_not_called()
if __name__=='__main__':unittest.main()
