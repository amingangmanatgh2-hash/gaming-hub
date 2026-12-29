import csv, tempfile, unittest, sys, os, subprocess, importlib.util, io, json
from unittest.mock import patch
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[2]/'desktop'))
from english_arena.database.store import Store
from english_arena.games.catalog import GAMES, questions, check_answer
from english_arena.services.identity import is_amin, profile_for, normalize_name
from english_arena.services.scoring import evaluate_reading, evaluate_open_response, align_words
from english_arena.services.ai import AIProvider

def qt_runtime_available():
 try:
  import PySide6.QtGui  # noqa: F401
  return True
 except Exception:
  return False

class StartupTests(unittest.TestCase):
 @unittest.skipUnless(qt_runtime_available(),'Qt runtime libraries are not available in this test environment')
 def test_real_qt_desktop_starts_and_enters_event_loop(self):
  # Native UI smoke test (runs on Windows CI and systems with Qt platform libraries).
  with tempfile.TemporaryDirectory() as home:
   env=os.environ.copy();env['QT_QPA_PLATFORM']='offscreen';env['APPDATA']=home;env['HOME']=home
   proc=subprocess.run([sys.executable,str(Path(__file__).resolve().parents[2]/'desktop'/'main.py'),'--smoke-test'],capture_output=True,text=True,env=env,timeout=30)
   details=' | '.join((proc.stdout+' '+proc.stderr).split())[:2500]
   if proc.returncode:print('::error title=English Arena packaged UI smoke failed::'+details.replace('%','%25').replace('\r','%0D').replace('\n','%0A'))
   self.assertEqual(proc.returncode,0,msg=details)

class IdentityTests(unittest.TestCase):
 def test_supported_aliases_and_unicode(self):
  for name in ['Amin','AMIN','amin','AMin','Amiin','Ameen','Amyn','امین','آمین','امین کریم پور','Amin KarimPour','Amin Karimpour']:
   with self.subTest(name=name): self.assertTrue(is_amin(name))
 def test_conservative_match_manual_override(self):
  self.assertFalse(is_amin('Amir'));self.assertFalse(is_amin('Benjamin'));self.assertTrue(is_amin('Amin Jr.',manual=True))
  self.assertEqual(profile_for('امین')['difficulty'],'A1')
 def test_normalization(self): self.assertEqual(normalize_name('  A-M-I-N! '),'amin')

class GameTests(unittest.TestCase):
 def test_twenty_distinct_playable_modes_have_scoring(self):
  self.assertGreaterEqual(len(GAMES),20);self.assertEqual(len({g['id'] for g in GAMES}),len(GAMES))
  for game in GAMES:
   q=questions(game['id'],'A2',1)[0]['item'];kind=game['kind']
   if kind=='choice': answer=q[2]
   elif kind in ('speak','creative'): answer='I like this topic because it is interesting.'
   elif kind=='text': answer=q[1]
   elif kind in ('reorder','correct','reading'): answer=q[1]
   else: answer=q[-1]
   with self.subTest(game=game['id']): self.assertTrue(check_answer(game['id'],q,answer))
 def test_all_games_reject_wrong_answers_where_closed(self):
  for g in GAMES:
   q=g['data'][0];kind=g['kind']
   if kind=='choice': wrong=next(x for x in q[1] if x!=q[2])
   elif kind in ('speak','creative'): continue
   else: wrong='definitely incorrect'
   with self.subTest(game=g['id']): self.assertFalse(check_answer(g['id'],q,wrong))

class ScoringTests(unittest.TestCase):
 def test_levenshtein_alignment_explicitly_marks_insert_delete_substitute(self):
  self.assertEqual(align_words(['we','read','books'],['we','read','old','books']),[('match','we','we'),('match','read','read'),('insert',None,'old'),('match','books','books')])
  self.assertIn(('substitute','cat','dog'),align_words(['the','cat'],['the','dog']))
 def test_open_response_rubric_is_explainable_and_evidence_based(self):
  empty=evaluate_open_response('Talk about sport','')
  developed=evaluate_open_response('Talk about sport','I enjoy playing football because it is exciting.')
  self.assertEqual(empty['score'],0);self.assertGreater(developed['score'],0);self.assertEqual(developed['score'],developed['development']+developed['vocabulary_variety']+developed['sentence_form']+developed['connectors'])
  self.assertIn('does not judge semantic relevance',developed['rubric_note'])
 def test_reading_perfect_evidence(self):
  result=evaluate_reading('The cat sat on the mat.','The cat sat on the mat.',60,6)
  self.assertEqual(result['overall'],100);self.assertEqual(result['missing'],[]);self.assertEqual(result['wpm'],6)
 def test_reading_alignment_and_speed(self):
  result=evaluate_reading('The cat sat on the mat.','The cat slept on mat today.',30,120)
  self.assertEqual(result['missing'],['the']);self.assertIn({'expected':'sat','heard':'slept'},result['incorrect']);self.assertIn('today',result['extra']);self.assertLessEqual(result['overall'],100)
 def test_scores_are_not_random_or_inflated(self):
  result=evaluate_reading('one two three four','one',60,100);self.assertLess(result['overall'],70)

class PersistenceTests(unittest.TestCase):
 def setUp(self): self.tmp=tempfile.TemporaryDirectory();self.store=Store(Path(self.tmp.name)/'test.db')
 def tearDown(self):self.store.close();self.tmp.cleanup()
 def test_students_classes_groups_and_duplicates(self):
  self.store.add_class('Class 7/3');cid=self.store.classes()[0]['id'];sid=self.store.add_student('Amin',cid,'Blue');self.assertEqual(self.store.students(cid)[0]['group_name'],'Blue')
  with self.assertRaises(ValueError):self.store.add_student('amin',cid)
  self.store.update_student(sid,'Amin','Green',1);self.assertEqual(self.store.students(cid)[0]['manual_amin'],1)
 def test_group_lifecycle(self):
  self.store.add_group('Blue');self.store.add_student('Ari',group_name='Blue');self.assertIn('Blue',self.store.groups());self.store.rename_group('Blue','Violet');self.assertEqual(self.store.students()[0]['group_name'],'Violet');self.store.delete_group('Violet');self.assertEqual(self.store.students()[0]['group_name'],'')
 def test_leaderboard_time_and_class_filters_use_only_matching_sessions(self):
  import datetime
  self.store.add_class('Class A');cid=self.store.classes()[0]['id'];sid=self.store.add_student('Mina',cid);other=self.store.add_student('Nima')
  self.store.save_session(sid,'word_master',90,'A2');self.store.save_session(sid,'grammar_battle',40,'A2');self.store.save_session(other,'word_master',75,'A2')
  today=datetime.datetime.now().strftime('%Y-%m-%d %H:%M:%S');old=(datetime.datetime.now()-datetime.timedelta(days=10)).strftime('%Y-%m-%d %H:%M:%S')
  ids=[r['id'] for r in self.store.db.execute('SELECT id FROM sessions WHERE student_id=? ORDER BY id',(sid,))];self.store.db.execute('UPDATE sessions SET created_at=? WHERE id=?',(today,ids[0]));self.store.db.execute('UPDATE sessions SET created_at=? WHERE id=?',(old,ids[1]));self.store.db.commit()
  weekly=self.store.leaderboard('weekly',cid);self.assertEqual(len(weekly),1);self.assertEqual(weekly[0]['games'],1);self.assertEqual(weekly[0]['average'],90)
  self.assertEqual(self.store.leaderboard('all-time',cid)[0]['games'],2)
 def test_session_leaderboard_positive_and_export(self):
  cid=None;sid=self.store.add_student('Mina',cid);self.store.save_session(sid,'word_master',80,'A2');self.store.award_point(sid,'word_master','Helpful peer')
  row=self.store.leaderboard()[0];self.assertEqual(row['average'],80);self.assertEqual(row['positive'],1)
  out=Path(self.tmp.name)/'students.csv';self.store.export_csv(out);self.assertIn('Mina',out.read_text(encoding='utf-8-sig'))
 def test_csv_import_and_persistence(self):
  f=Path(self.tmp.name)/'class.csv';f.write_text('Name,Group\nAda,Red\nBo,Blue\n',encoding='utf-8');self.assertEqual(self.store.import_csv(f),2);self.assertEqual(len(self.store.students()),2)

class ProviderTests(unittest.TestCase):
 def test_offline_generation_is_explicit_and_local(self):
  p=AIProvider(provider='Offline Content Only');result=p.generate('reading','football','A1','Amin');self.assertEqual(result['provider'],'Offline Content');self.assertIn('football',result['text']);self.assertIn('Offline',p.status())
 def test_worker_health_requires_https_and_ai_binding(self):
  with self.assertRaisesRegex(RuntimeError,'HTTPS Worker address'):AIProvider().check_connection()
  p=AIProvider('https://unit.test')
  with patch('english_arena.services.ai.urllib.request.urlopen') as open_url:
   open_url.return_value.__enter__.return_value=io.BytesIO(json.dumps({'ok':True,'aiBinding':True}).encode())
   self.assertIn('Connected',p.check_connection())
  with patch('english_arena.services.ai.urllib.request.urlopen') as open_url:
   open_url.return_value.__enter__.return_value=io.BytesIO(json.dumps({'ok':True,'aiBinding':False}).encode())
   with self.assertRaisesRegex(RuntimeError,'AI binding is missing'):p.check_connection()
 def test_automatic_cloud_failure_is_disclosed_when_offline_template_used(self):
  p=AIProvider('https://unit.test','Automatic')
  with patch('english_arena.services.ai.urllib.request.urlopen',side_effect=OSError('connection refused')):
   result=p.generate('reading','football','A1')
  self.assertEqual(result['provider'],'Offline Content');self.assertIn('Cloud request failed',result['note'])
 def test_local_rubric_uses_response_not_random(self):
  p=AIProvider();self.assertLess(p.evaluate_text('','')['score'],p.evaluate_text('','one two three four five six seven eight nine ten')['score'])

if __name__=='__main__':unittest.main()
