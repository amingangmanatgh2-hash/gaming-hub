from __future__ import annotations
import csv, random, sys, time
from pathlib import Path
from PySide6.QtCore import Qt, QTimer, QProcess, QObject, Signal, QRunnable, QThreadPool
from PySide6.QtGui import QFont
from PySide6.QtWidgets import *
from english_arena.games.catalog import GAMES, game_by_id, questions, check_answer
from english_arena.database.store import Store
from english_arena.services.identity import profile_for
from english_arena.services.scoring import evaluate_reading
from english_arena.services.ai import AIProvider
from english_arena.services.audio import AudioRecorder

class TaskSignals(QObject):
 done=Signal(str); error=Signal(str)
class Task(QRunnable):
 def __init__(self,fn): super().__init__();self.fn=fn;self.signals=TaskSignals()
 def run(self):
  try:self.signals.done.emit(self.fn())
  except Exception as e:self.signals.error.emit(str(e))

NAV=[('Home','⌂'),('All Games','▦'),('Students','♙'),('Spin & Speak','◉'),('AI Studio','✦'),('Leaderboard','♜'),('Teacher Dashboard','▤'),('AI Models','⬡'),('Statistics','▥'),('Settings','⚙'),('About','ⓘ')]
STYLE='''QWidget{background:#0b1020;color:#edf1ff;font-family:"Segoe UI",sans-serif;font-size:14px} QLabel{background:transparent} QPushButton{background:#202a45;color:#f2f4ff;border:1px solid #313d60;border-radius:10px;padding:10px 15px;font-weight:600} QPushButton:hover{background:#394773;border-color:#8b75ff} QPushButton:pressed{background:#684cf0} QPushButton#primary{background:#7658ff;border:0} QPushButton#primary:hover{background:#917bff} QLineEdit,QTextEdit,QComboBox,QSpinBox{background:#121a2e;color:#f4f5ff;border:1px solid #303c5c;border-radius:8px;padding:9px;selection-background-color:#7658ff} QComboBox QAbstractItemView{background:#121a2e;color:white} QScrollArea{border:0} QFrame#card{background:#121a2e;border:1px solid #222e4b;border-radius:16px} QFrame#sidebar{background:#0e1527;border:0} QListWidget{background:#0e1527;border:0} QProgressBar{background:#19233b;border:0;border-radius:6px;height:10px;text-align:center} QProgressBar::chunk{background:#8b70ff;border-radius:6px} QCheckBox{spacing:8px}'''

class MainWindow(QMainWindow):
 def __init__(self, store=None):
  super().__init__(); self.store=store or Store(); self.ai=AIProvider(); saved={r['key']:r['value'] for r in self.store.db.execute('SELECT key,value FROM settings')}; self.ai.provider=saved.get('ai_provider','Automatic'); self.ai.base_url=saved.get('api_url',self.ai.base_url); self.active_game=None; self.rounds=[]; self.round_index=0; self.correct=0; self.started=time.monotonic(); self.allow_close=False; self.thread_pool=QThreadPool.globalInstance(); self.recorder=None; self.record_path=None; self.restart_callback=None
  self.setWindowTitle('ENGLISH ARENA | Amin KarimPour'); self.resize(1366,768); self.setMinimumSize(1000,640); self.setStyleSheet(STYLE)
  self.root=QWidget(); self.setCentralWidget(self.root); outer=QHBoxLayout(self.root); outer.setContentsMargins(0,0,0,0); outer.setSpacing(0)
  self.side=QFrame(objectName='sidebar'); self.side.setFixedWidth(226); sl=QVBoxLayout(self.side); sl.setContentsMargins(15,20,15,18)
  brand=QLabel('◈  ENGLISH\n     ARENA'); brand.setStyleSheet('font-size:21px;font-weight:900;color:#aa9bff;padding:10px 8px'); sl.addWidget(brand)
  owner=QLabel('CREATED BY AMIN KARIMPOUR'); owner.setStyleSheet('font-size:9px;color:#7481a1;letter-spacing:1px;padding:0 8px 15px'); sl.addWidget(owner)
  self.nav=QListWidget(); self.nav.setSpacing(4)
  for title,icon in NAV:self.nav.addItem(f'{icon}   {title}')
  self.nav.currentRowChanged.connect(self.navigate); sl.addWidget(self.nav,1)
  self.online=QLabel('●  OFFLINE CONTENT READY'); self.online.setStyleSheet('color:#66d6b0;font-size:10px;padding:8px'); sl.addWidget(self.online)
  footer=QLabel('ENGLISH ARENA  ·  v1.0');footer.setStyleSheet('color:#64708d;font-size:10px;padding:8px');sl.addWidget(footer)
  outer.addWidget(self.side); right=QVBoxLayout(); right.setContentsMargins(24,16,24,22); top=QHBoxLayout(); self.crumb=QLabel('HOME');self.crumb.setStyleSheet('font-size:11px;color:#8a97b9;font-weight:700;letter-spacing:1px');top.addWidget(self.crumb);top.addStretch(); self.online_badge=QLabel('AI PROVIDER  ·  OFFLINE CONTENT'); self.online_badge.setStyleSheet('background:#18263a;color:#82e3c1;border-radius:12px;padding:8px 12px;font-size:10px');top.addWidget(self.online_badge);right.addLayout(top)
  self.stack=QStackedWidget();right.addWidget(self.stack,1);outer.addLayout(right,1)
  self.pages={}; self.navigate(0); self.nav.setCurrentRow(0)
 def card(self,title,subtitle=''):
  box=QFrame(objectName='card'); lay=QVBoxLayout(box);lay.setContentsMargins(20,18,20,18)
  t=QLabel(title);t.setStyleSheet('font-size:18px;font-weight:750;color:#f4f5ff');lay.addWidget(t)
  if subtitle: s=QLabel(subtitle);s.setWordWrap(True);s.setStyleSheet('color:#99a6c5');lay.addWidget(s)
  return box,lay
 def header(self,title,sub):
  w=QWidget();l=QVBoxLayout(w);l.setContentsMargins(0,5,0,15);a=QLabel(title);a.setStyleSheet('font-size:29px;font-weight:800');b=QLabel(sub);b.setStyleSheet('color:#929fbd;font-size:13px');l.addWidget(a);l.addWidget(b);return w
 def page(self,title,sub):
  s=QScrollArea();s.setWidgetResizable(True);content=QWidget();l=QVBoxLayout(content);l.setContentsMargins(4,8,8,12);l.setSpacing(16);l.addWidget(self.header(title,sub));s.setWidget(content);self.stack.addWidget(s);return s,l
 def navigate(self,row):
  if row<0:return
  name=NAV[row][0]; self.crumb.setText(name.upper())
  if name in self.pages:
   old=self.pages.pop(name);self.stack.removeWidget(old);old.deleteLater()
  self.pages[name]=self.build_page(name)
  self.stack.setCurrentWidget(self.pages[name]); self.online.setText('●  '+self.ai.status().upper());self.online_badge.setText('AI PROVIDER  ·  '+self.ai.status().upper())
 def build_page(self,name):
  if name=='Home':return self.home()
  if name=='All Games':return self.games_page()
  if name=='Students':return self.students_page()
  if name=='Spin & Speak':return self.spin_page()
  if name=='AI Studio':return self.studio_page()
  if name=='Leaderboard':return self.leaderboard_page()
  if name=='Teacher Dashboard':return self.teacher_page()
  if name=='AI Models':return self.models_page()
  if name=='Statistics':return self.stats_page()
  if name=='Settings':return self.settings_page()
  return self.about_page()
 def home(self):
  w,l=self.page('Welcome to English Arena','A focused, friendly space for English practice and classroom play.')
  stats=self.store.stats(); students=self.store.students()
  row=QHBoxLayout()
  for title,val,sub in [('STUDENTS',str(len(students)),'in your local roster'),('GAMES','20','playable offline'),('SESSIONS',str(stats['games']),'saved on this device'),('AI STATUS','LOCAL','offline content ready')]:
   c,cl=self.card(title,sub);x=QLabel(val);x.setStyleSheet('font-size:30px;font-weight:800;color:#a795ff');cl.addWidget(x);row.addWidget(c)
  l.addLayout(row)
  c,cl=self.card('Quick launch','Start a classroom activity in one click.');grid=QGridLayout()
  for i,g in enumerate(GAMES[:8]):
   b=QPushButton(f"{g['icon']}  {g['name']}");b.clicked.connect(lambda _,gid=g['id']:self.start_game(gid));grid.addWidget(b,i//4,i%4)
  cl.addLayout(grid);l.addWidget(c)
  c,cl=self.card('Recent activity','Real saved game results from this device.');recent=self.store.recent(5)
  if not recent:cl.addWidget(QLabel('No sessions yet. Play a game to see class activity here.'))
  for x in recent:cl.addWidget(QLabel(f"{x['student'] or 'Practice'}  ·  {game_by_id(x['game_id'])['name'] if game_by_id(x['game_id']) else x['game_id']}  ·  {x['score']}/100  ·  {x['created_at']}"))
  l.addWidget(c);l.addStretch();return w
 def games_page(self):
  w,l=self.page('All Games','Twenty different classroom games. Each has its own prompt style and scoring.')
  for cat in dict.fromkeys(g['category'] for g in GAMES):
   h=QLabel(cat.upper());h.setStyleSheet('color:#a898ff;font-weight:800;letter-spacing:1px');l.addWidget(h);grid=QGridLayout()
   selected=[g for g in GAMES if g['category']==cat]
   for i,g in enumerate(selected):
    c,cl=self.card(f"{g['icon']}  {g['name']}",g['desc']);b=QPushButton('Play game');b.setObjectName('primary');b.clicked.connect(lambda _,gid=g['id']:self.start_game(gid));cl.addWidget(b);grid.addWidget(c,i//3,i%3)
   l.addLayout(grid)
  l.addStretch();return w
 def students_page(self):
  w,l=self.page('Students & Classes','Manage classes and learners locally. Duplicate names in the same class are prevented.')
  row=QHBoxLayout(); self.class_select=QComboBox();self.refresh_classes();row.addWidget(QLabel('Active class'));row.addWidget(self.class_select,1)
  for txt,fn in [('＋ New class',self.add_class_dialog),('Rename',self.rename_class_dialog),('Delete class',self.delete_class_dialog)]:
   b=QPushButton(txt);b.clicked.connect(fn);row.addWidget(b)
  l.addLayout(row);form=QHBoxLayout();self.student_name=QLineEdit();self.student_name.setPlaceholderText('Student name');self.group_input=QLineEdit();self.group_input.setPlaceholderText('Group (optional)');add=QPushButton('Add student');add.setObjectName('primary');add.clicked.connect(self.add_student);form.addWidget(self.student_name,2);form.addWidget(self.group_input,1);form.addWidget(add);l.addLayout(form)
  row=QHBoxLayout();self.search=QLineEdit();self.search.setPlaceholderText('Search students...');self.search.textChanged.connect(self.refresh_students);row.addWidget(self.search,1)
  for txt,fn in [('Manage groups',self.manage_groups),('Import CSV/TXT',self.import_students),('Export CSV',self.export_students)]:b=QPushButton(txt);b.clicked.connect(fn);row.addWidget(b)
  l.addLayout(row);self.student_table=QTableWidget(0,5);self.student_table.setHorizontalHeaderLabels(['Student','Group','Practice profile','Games','Actions']);self.student_table.horizontalHeader().setSectionResizeMode(0,QHeaderView.Stretch);self.student_table.horizontalHeader().setSectionResizeMode(1,QHeaderView.Stretch);l.addWidget(self.student_table);self.refresh_students();return w
 def refresh_classes(self):
  if not hasattr(self,'class_select'):return
  current=self.class_select.currentData();self.class_select.clear();self.class_select.addItem('All classes',None)
  for c in self.store.classes():self.class_select.addItem(c['name'],c['id'])
  idx=self.class_select.findData(current)
  if idx>=0:self.class_select.setCurrentIndex(idx)
  self.class_select.currentIndexChanged.connect(self.refresh_students)
 def selected_class(self):return self.class_select.currentData() if hasattr(self,'class_select') else None
 def add_class_dialog(self):
  n,ok=QInputDialog.getText(self,'New class','Class name:')
  if ok:
   try:self.store.add_class(n);self.refresh_classes()
   except Exception as e:QMessageBox.warning(self,'Class',str(e))
 def rename_class_dialog(self):
  cid=self.selected_class()
  if cid is None:return QMessageBox.information(self,'Select class','Choose a class first.')
  n,ok=QInputDialog.getText(self,'Rename class','New name:',text=self.class_select.currentText())
  if ok:self.store.rename_class(cid,n);self.refresh_classes()
 def delete_class_dialog(self):
  cid=self.selected_class()
  if cid is not None and QMessageBox.question(self,'Delete class','Delete this class? Students will remain in the roster.')==QMessageBox.Yes:self.store.delete_class(cid);self.refresh_classes();self.refresh_students()
 def add_student(self):
  try:self.store.add_student(self.student_name.text(),self.selected_class(),self.group_input.text());self.student_name.clear();self.group_input.clear();self.refresh_students()
  except Exception as e:QMessageBox.warning(self,'Student',str(e))
 def refresh_students(self):
  if not hasattr(self,'student_table'):return
  rows=self.store.students(self.selected_class(),self.search.text() if hasattr(self,'search') else '')
  self.student_table.setRowCount(len(rows))
  for r,s in enumerate(rows):
   profile=profile_for(s['name'],s['manual_amin']);self.student_table.setItem(r,0,QTableWidgetItem(s['name']));self.student_table.setItem(r,1,QTableWidgetItem(s['group_name'] or '—'));self.student_table.setItem(r,2,QTableWidgetItem(profile['label']+' · '+profile['difficulty']))
   cnt=self.store.db.execute('SELECT COUNT(*) FROM sessions WHERE student_id=?',(s['id'],)).fetchone()[0];self.student_table.setItem(r,3,QTableWidgetItem(str(cnt)))
   cell=QWidget();x=QHBoxLayout(cell);x.setContentsMargins(2,2,2,2);edit=QPushButton('Edit');edit.clicked.connect(lambda _,sid=s['id'],name=s['name'],group=s['group_name'],manual=s['manual_amin']:self.edit_student(sid,name,group,manual));history=QPushButton('History');history.clicked.connect(lambda _,sid=s['id'],name=s['name']:self.student_history(sid,name));remove=QPushButton('Remove');remove.clicked.connect(lambda _,sid=s['id']:self.remove_student(sid));x.addWidget(edit);x.addWidget(history);x.addWidget(remove);self.student_table.setCellWidget(r,4,cell)
 def edit_student(self,sid,name,group,manual):
  d=QDialog(self);d.setWindowTitle('Edit student');f=QFormLayout(d);n=QLineEdit(name);g=QLineEdit(group);m=QCheckBox('Manually activate Amin Easy Practice');m.setChecked(bool(manual));f.addRow('Name',n);f.addRow('Group',g);f.addRow('',m);buttons=QDialogButtonBox(QDialogButtonBox.Save|QDialogButtonBox.Cancel);buttons.accepted.connect(d.accept);buttons.rejected.connect(d.reject);f.addRow(buttons)
  if d.exec():
   try:self.store.update_student(sid,n.text(),g.text(),int(m.isChecked()));self.refresh_students()
   except Exception as e:QMessageBox.warning(self,'Student',str(e))
 def student_history(self,sid,name):
  dlg=QDialog(self);dlg.setWindowTitle(f'{name} · Learning history');dlg.resize(600,420);v=QVBoxLayout(dlg);stats=self.store.db.execute('SELECT COUNT(*) games,COALESCE(ROUND(AVG(score)),0) avg FROM sessions WHERE student_id=?',(sid,)).fetchone();v.addWidget(QLabel(f"{stats['games']} games played · {stats['avg']}/100 average"));table=QTableWidget(0,4);table.setHorizontalHeaderLabels(['Game','Score','Difficulty','Date']);table.horizontalHeader().setSectionResizeMode(0,QHeaderView.Stretch)
  for i,row in enumerate(self.store.db.execute('SELECT * FROM sessions WHERE student_id=? ORDER BY id DESC',(sid,))):
   g=game_by_id(row['game_id']);table.insertRow(i)
   for col,val in enumerate([g['name'] if g else row['game_id'],row['score'],row['difficulty'],row['created_at']]):table.setItem(i,col,QTableWidgetItem(str(val)))
  v.addWidget(table);close=QPushButton('Close');close.clicked.connect(dlg.accept);v.addWidget(close);dlg.exec()
 def remove_student(self,sid):
  if QMessageBox.question(self,'Remove student','Remove this student? Saved results remain anonymized.')==QMessageBox.Yes:self.store.remove_student(sid);self.refresh_students()
 def manage_groups(self):
  groups=self.store.groups(self.selected_class())
  if not groups:
   name,ok=QInputDialog.getText(self,'Create group','Enter a group name:')
   if ok and name.strip():
    try:self.store.add_group(name,self.selected_class())
    except Exception as e:QMessageBox.warning(self,'Group',str(e))
    self.refresh_students()
   return
  choice,ok=QInputDialog.getItem(self,'Manage groups','Choose a group to rename or delete:',groups,0,False)
  if not ok:return
  action,ok=QInputDialog.getItem(self,'Group action',f'Action for {choice}:',['Rename group','Delete group'],0,False)
  if not ok:return
  if action=='Rename group':
   new,ok=QInputDialog.getText(self,'Rename group','New group name:',text=choice)
   if ok:
    try:self.store.rename_group(choice,new,self.selected_class())
    except Exception as e:QMessageBox.warning(self,'Group',str(e))
  elif QMessageBox.question(self,'Delete group',f'Remove group label “{choice}” from its students?')==QMessageBox.Yes:self.store.delete_group(choice,self.selected_class())
  self.refresh_students()
 def import_students(self):
  path,_=QFileDialog.getOpenFileName(self,'Import student list','','Lists (*.csv *.txt)')
  if path:
   if path.lower().endswith('.txt'):
    count=0
    for line in Path(path).read_text(encoding='utf-8-sig').splitlines():
     try:self.store.add_student(line,self.selected_class());count+=1
     except ValueError:pass
   else:count=self.store.import_csv(path,self.selected_class())
   self.refresh_students();QMessageBox.information(self,'Import complete',f'Imported {count} student(s).')
 def export_students(self):
  path,_=QFileDialog.getSaveFileName(self,'Export student list','students.csv','CSV (*.csv)')
  if path:self.store.export_csv(path,self.selected_class());QMessageBox.information(self,'Export','Student list exported.')
 def spin_page(self):
  w,l=self.page('Spin & Speak','Fair random selection, with the selected learner and speaking prompt visible to the class.')
  c,cl=self.card('Classroom roulette','Selection is random from your local roster.');self.spin_result=QLabel('Ready to spin?');self.spin_result.setAlignment(Qt.AlignCenter);self.spin_result.setStyleSheet('font-size:30px;font-weight:800;color:#b3a5ff;padding:26px');cl.addWidget(self.spin_result);b=QPushButton('SPIN THE ARENA');b.setObjectName('primary');b.clicked.connect(self.spin);cl.addWidget(b);l.addWidget(c)
  c,cl=self.card('Speaking topic and AI reading passage','');self.spin_topic_choice=QComboBox();self.spin_topic_choice.addItems(['My favorite food','My morning routine','A place I want to visit','My favorite sport','Something I learned this week']);cl.addWidget(self.spin_topic_choice);self.spin_topic=QLabel('Your topic will appear here.');self.spin_topic.setWordWrap(True);self.spin_topic.setStyleSheet('font-size:19px;padding:12px');cl.addWidget(self.spin_topic);self.spin_passage_label=QLabel('Spin to select a student and prepare their passage.');self.spin_passage_label.setWordWrap(True);self.spin_passage_label.setStyleSheet('color:#c9d0e5;background:#19233b;border-radius:10px;padding:14px');cl.addWidget(self.spin_passage_label);launch=QPushButton('Start selected student’s Spin & Speak');launch.setObjectName('primary');launch.clicked.connect(lambda:self.start_game('spin_speak'));cl.addWidget(launch);l.addWidget(c);l.addStretch();return w
 def spin(self):
  students=self.store.students(self.selected_class() if hasattr(self,'class_select') else None)
  if not students:students=self.store.students()
  if not students:self.spin_result.setText('Add students to the roster first.');return
  ticks={'n':0}; timer=QTimer(self)
  def roll():
   ticks['n']+=1;shown=random.choice(students);self.spin_result.setText('◉  '+shown['name']);
   if ticks['n']>=24:
    timer.stop();chosen=random.choice(students);profile=profile_for(chosen['name'],chosen['manual_amin']);self._spin_student_id=chosen['id'];topic=self.spin_topic_choice.currentText();self.spin_result.setText(f"◉  {chosen['name']}  ·  {profile['label']}  ·  {profile['difficulty']}");self.spin_topic.setText(topic);self.spin_passage='';self.spin_passage_label.setText('Generating an offline-ready passage…')
    task=Task(lambda:self.ai.generate('reading',topic,profile['difficulty'],name=chosen['name'],length='Short')['text']);task.signals.done.connect(self.spin_passage_done);task.signals.error.connect(lambda e:self.spin_passage_label.setText('Passage unavailable: '+e));self.thread_pool.start(task)
  timer.timeout.connect(roll);timer.start(65)
 def spin_passage_done(self,text):
  self.spin_passage=text;self.spin_passage_label.setText(text)
 def start_game(self,gid):
  self.active_game=game_by_id(gid);single=self.active_game['kind'] in ('reading','speak','creative');self.rounds=questions(gid,'A1' if hasattr(self,'student_select') and self.selected_student_profile().get('active') else 'A2',1 if single else 5)
  if gid=='spin_speak' and getattr(self,'spin_passage',''):self.rounds[0]['item']=(f"Read the passage, then speak about {self.spin_topic_choice.currentText()}.",self.spin_passage)
  self.round_index=0;self.correct=0;self.started=time.monotonic();self.render_game()
 def selected_student_profile(self):
  if not hasattr(self,'student_select') or not self.student_select.currentData():return {'active':False,'difficulty':'A2'}
  s=self.store.db.execute('SELECT * FROM students WHERE id=?',(self.student_select.currentData(),)).fetchone();return profile_for(s['name'],s['manual_amin'])
 def game_page(self):
  if 'Game' in self.pages:self.stack.removeWidget(self.pages.pop('Game'))
  w,l=self.page(self.active_game['name'],self.active_game['desc']);self.pages['Game']=w
  c,cl=self.card('Session setup','Results are saved locally and linked to the selected learner.');row=QHBoxLayout();self.student_select=QComboBox();self.student_select.addItem('Practice without student',None)
  for s in self.store.students():self.student_select.addItem(s['name'],s['id'])
  if self.active_game['id']=='spin_speak' and getattr(self,'_spin_student_id',None):
   idx=self.student_select.findData(self._spin_student_id)
   if idx>=0:self.student_select.setCurrentIndex(idx)
  self.difficulty=QComboBox();self.difficulty.addItems(['A1','A2','B1','B2']);self.difficulty.setCurrentText(self.selected_student_profile()['difficulty']);self.student_select.currentIndexChanged.connect(lambda:self.difficulty.setCurrentText(self.selected_student_profile()['difficulty']))
  row.addWidget(QLabel('Student'));row.addWidget(self.student_select,2);row.addWidget(QLabel('Difficulty'));row.addWidget(self.difficulty,1)
  if self.active_game['id']=='speed_speaking':
   self.speak_duration=QComboBox();self.speak_duration.addItems(['15 seconds','30 seconds','45 seconds','60 seconds','Custom']);self.custom_duration=QSpinBox();self.custom_duration.setRange(5,300);self.custom_duration.setValue(30);row.addWidget(QLabel('Timer'));row.addWidget(self.speak_duration);row.addWidget(self.custom_duration)
  cl.addLayout(row)
  self.profile_note=QLabel('Amin Easy Practice uses A1-level defaults; teachers can change difficulty. Scores are never adjusted.');self.profile_note.setStyleSheet('color:#9c8aff');cl.addWidget(self.profile_note);l.addWidget(c)
  self.question_card,self.question_layout=self.card('Round 1 of 5');l.addWidget(self.question_card);l.addStretch()
  self.stack.setCurrentWidget(w);self.render_round()
 def render_game(self):self.game_page()
 def render_round(self):
  while self.question_layout.count()>1:
   item=self.question_layout.takeAt(1)
   if item.widget():item.widget().deleteLater()
  if self.round_index>=len(self.rounds):self.finish_game();return
  q=self.rounds[self.round_index];g=self.active_game;item=q['item'];kind=q['kind'];self.question_card.findChild(QLabel).setText(f"ROUND {self.round_index+1} OF {len(self.rounds)}  ·  {g['category'].upper()}")
  prompt=QLabel(str(item[0]));prompt.setWordWrap(True);prompt.setStyleSheet('font-size:21px;font-weight:700;padding:12px 0;color:#f6f4ff');self.question_layout.addWidget(prompt)
  if g['id']=='spin_speak' and getattr(self,'spin_passage',''):
   passage=QLabel(self.spin_passage);passage.setWordWrap(True);passage.setStyleSheet('color:#dce3f8;background:#19233b;border-radius:10px;padding:16px;font-size:17px');self.question_layout.addWidget(passage)
  if g['id']=='speed_speaking':
   timerow=QHBoxLayout();self.timer_label=QLabel('Ready when you are');self.timer_label.setStyleSheet('font-size:17px;color:#b2a3ff;font-weight:700');timerow.addWidget(self.timer_label);start_timer=QPushButton('Start speaking timer');start_timer.clicked.connect(self.begin_speaking_timer);timerow.addWidget(start_timer);timerow.addStretch();self.question_layout.addLayout(timerow)
  if kind in ('reading','speak','creative','dictation'):
   microw=QHBoxLayout();self.record_button=QPushButton('● Start microphone recording');self.record_button.clicked.connect(self.start_recording);self.stop_record_button=QPushButton('■ Stop & transcribe');self.stop_record_button.setEnabled(False);self.stop_record_button.clicked.connect(self.stop_recording);microw.addWidget(self.record_button);microw.addWidget(self.stop_record_button);microw.addStretch();self.question_layout.addLayout(microw)
  if kind=='choice':
   self.answer=QComboBox();self.answer.addItems(item[1]);self.question_layout.addWidget(self.answer)
  else:
   if kind in ('reading','dictation','listen'):self.question_layout.addWidget(QLabel('Read the passage/script aloud first. For genuine audio transcription, configure the Cloud AI endpoint or enter the transcript below.'))
   if kind=='reading':self.question_layout.addWidget(QLabel(item[0]));
   self.answer=QLineEdit();self.answer.setPlaceholderText('Type your response or transcript here…');self.question_layout.addWidget(self.answer)
  self.feedback=QLabel('');self.feedback.setStyleSheet('font-size:14px;padding:5px');self.question_layout.addWidget(self.feedback)
  controls=QHBoxLayout();self.progress=QProgressBar();self.progress.setRange(0,len(self.rounds));self.progress.setValue(self.round_index);controls.addWidget(self.progress,1);self.check_btn=QPushButton('Check answer');self.check_btn.setObjectName('primary');self.check_btn.clicked.connect(self.submit_answer);controls.addWidget(self.check_btn);self.question_layout.addLayout(controls)
  if isinstance(self.answer,QLineEdit):self.answer.returnPressed.connect(self.submit_answer);self.answer.setFocus()
 def begin_speaking_timer(self):
  if hasattr(self,'speak_timer') and self.speak_timer.isActive():self.speak_timer.stop()
  selection=self.speak_duration.currentText();self.speak_remaining=self.custom_duration.value() if selection=='Custom' else int(selection.split()[0]);self.timer_label.setText(f'{self.speak_remaining} seconds');self.speak_timer=QTimer(self);self.speak_timer.setInterval(1000)
  def tick():
   self.speak_remaining-=1;self.timer_label.setText(f'{self.speak_remaining} seconds')
   if self.speak_remaining<=0:self.speak_timer.stop();self.timer_label.setText('Time! Check your response.');self.answer.setEnabled(False)
  self.speak_timer.timeout.connect(tick);self.speak_timer.start()
 def start_recording(self):
  try:
   self.recorder=AudioRecorder();self.recorder.start();self.record_button.setEnabled(False);self.stop_record_button.setEnabled(True);self.feedback.setText('Recording… Microphone access follows Windows privacy settings.')
  except Exception as e:QMessageBox.warning(self,'Microphone unavailable',str(e))
 def stop_recording(self):
  try:
   path=self.recorder.stop();self.record_path=path;self.stop_record_button.setEnabled(False);self.feedback.setText('Transcribing with configured Cloud AI… Audio is sent only after you choose Stop & transcribe.')
   task=Task(lambda:self.ai.transcribe_file(path));task.signals.done.connect(self.transcription_done);task.signals.error.connect(self.transcription_error);self.thread_pool.start(task)
  except Exception as e:self.transcription_error(str(e))
 def transcription_done(self,text):
  if isinstance(self.answer,QLineEdit):self.answer.setText(text)
  self.feedback.setText('Transcript ready. Review it before checking; Whisper transcription is not a phoneme-level pronunciation score.')
  if self.record_path:
   try:self.record_path.unlink(missing_ok=True)
   except OSError:pass
  self.record_button.setEnabled(True)
 def transcription_error(self,message):
  self.feedback.setText(message+' You can type or correct the transcript above.');self.record_button.setEnabled(True);self.stop_record_button.setEnabled(False)
 def submit_answer(self):
  if self.check_btn.text()=='Next round':self.round_index+=1;self.render_round();return
  q=self.rounds[self.round_index];answer=self.answer.currentText() if isinstance(self.answer,QComboBox) else self.answer.text();ok=check_answer(self.active_game['id'],q['item'],answer)
  if ok:self.correct+=1;self.feedback.setText('✓  Correct — nice work!');self.feedback.setStyleSheet('color:#66dfb4;font-weight:700')
  else:
   expected=q['item'][-1] if q['kind']!='choice' else q['item'][2];self.feedback.setText('✗  Not quite. Answer: '+str(expected));self.feedback.setStyleSheet('color:#ff9b9b')
  self.answer.setEnabled(False);self.check_btn.setText('Next round')
 def finish_game(self):
  score=round(100*self.correct/max(1,len(self.rounds)));gid=self.active_game['id'];student_id=self.student_select.currentData();difficulty=self.difficulty.currentText();details={'correct':self.correct,'rounds':len(self.rounds)}
  self.store.save_session(student_id,gid,score,difficulty,details)
  if gid=='read_aloud' and self.rounds:
   transcript=self.answer.text() if isinstance(self.answer,QLineEdit) else '';metrics=evaluate_reading(self.rounds[0]['item'][1],transcript,time.monotonic()-self.started);score=metrics['overall'];self.store.db.execute('UPDATE sessions SET score=?,details=? WHERE id=(SELECT MAX(id) FROM sessions)',(score,__import__('json').dumps(metrics)));self.store.db.commit()
  dlg=QDialog(self);dlg.setWindowTitle('Session results');dlg.resize(520,430);v=QVBoxLayout(dlg);title=QLabel(f'{score} / 100');title.setAlignment(Qt.AlignCenter);title.setStyleSheet('font-size:44px;font-weight:900;color:#a896ff');v.addWidget(title);v.addWidget(QLabel(f"{self.correct} of {len(self.rounds)} rounds correct · {difficulty} difficulty"))
  if gid=='read_aloud':
   for k in ('accuracy','completeness','fluency','speed_score','wpm'):v.addWidget(QLabel(f'{k.replace("_"," ").title()}: {metrics[k]}'+(' WPM' if k=='wpm' else '')))
   v.addWidget(QLabel(metrics['pronunciation_note']));self.reading_feedback_label=QLabel('Local alignment feedback: '+metrics['feedback']);self.reading_feedback_label.setWordWrap(True);v.addWidget(self.reading_feedback_label)
   if self.ai.base_url and self.ai.provider in ('Automatic','Cloud AI'):
    passage=self.rounds[0]['item'][1];transcript=self.answer.text();task=Task(lambda:self.ai.evaluate_reading(passage,transcript));task.signals.done.connect(self.reading_feedback_done);task.signals.error.connect(self.reading_feedback_error);self.thread_pool.start(task)
  v.addWidget(QLabel('Assessment scores reflect the answers entered; practice difficulty does not change scoring.'))
  if score>=85 and student_id:
   v.addWidget(QLabel('Excellent performance! Would you like to award a positive point?'));award=QPushButton('Award Positive');award.setObjectName('primary');award.clicked.connect(lambda:self.award_point(student_id,gid,dlg));v.addWidget(award);later=QPushButton('Later');later.clicked.connect(dlg.accept);v.addWidget(later)
  b=QPushButton('Replay');b.clicked.connect(lambda:(dlg.accept(),self.start_game(gid)));v.addWidget(b);done=QPushButton('Done');done.clicked.connect(dlg.accept);v.addWidget(done);dlg.exec();self.navigate_refresh()
 def reading_feedback_done(self,text):
  self.reading_feedback_label.setText('Cloud AI suggestions (supplementary; local evidence scores unchanged): '+text)
 def reading_feedback_error(self,message):
  self.reading_feedback_label.setText(self.reading_feedback_label.text()+'\nCloud AI feedback unavailable: '+message)
 def award_point(self,sid,gid,dlg):
  reason,ok=QInputDialog.getText(dlg,'Positive point','Reason (teacher decision):')
  if ok:self.store.award_point(sid,gid,reason or 'Excellent performance');QMessageBox.information(dlg,'Awarded','Positive point recorded.');
 def navigate_refresh(self):
  for k in ['Home','Leaderboard','Teacher Dashboard','Statistics']:
   if k in self.pages:self.stack.removeWidget(self.pages.pop(k))
 def studio_page(self):
  w,l=self.page('AI Studio','Generate editable classroom materials with online AI when configured, or use transparent offline templates.')
  c,cl=self.card('Content generator','No student audio or personal information is sent by the template generator.');form=QFormLayout();self.ai_kind=QComboBox();self.ai_kind.addItems(['reading','speaking','vocabulary','grammar','listening','story','dialogue','questions','dictation','definition','example','exercise','hint','explanation']);self.ai_topic=QLineEdit('My Favorite Sport');self.ai_level=QComboBox();self.ai_level.addItems(['A1','A2','B1','B2']);self.ai_length=QComboBox();self.ai_length.addItems(['Very Short','Short','Medium','Long']);self.ai_instructions=QLineEdit();self.ai_instructions.setPlaceholderText('Grammar or vocabulary focus (optional)');form.addRow('Content type',self.ai_kind);form.addRow('Topic',self.ai_topic);form.addRow('CEFR level',self.ai_level);form.addRow('Length',self.ai_length);form.addRow('Teacher focus',self.ai_instructions);cl.addLayout(form);gen=QPushButton('Generate content');gen.setObjectName('primary');gen.clicked.connect(self.generate_content);cl.addWidget(gen);self.content_output=QTextEdit();self.content_output.setMinimumHeight(190);self.content_output.setPlaceholderText('Generated text appears here. You can edit it.');cl.addWidget(self.content_output);self.content_provider=QLabel('');cl.addWidget(self.content_provider);save=QPushButton('Save reusable content locally');save.clicked.connect(self.save_content);cl.addWidget(save);l.addWidget(c);l.addStretch();return w
 def generate_content(self):
  try:
   result=self.ai.generate(self.ai_kind.currentText(),self.ai_topic.text(),self.ai_level.currentText(),instructions=self.ai_instructions.text(),length=self.ai_length.currentText());self.content_output.setPlainText(result['text']);self.content_provider.setText('Provider: '+result['provider']+' · '+self.ai.status())
  except Exception as e:QMessageBox.warning(self,'AI request failed',str(e))
 def save_content(self):
  text=self.content_output.toPlainText().strip()
  if text:self.store.db.execute('INSERT INTO content(kind,title,body) VALUES(?,?,?)',(self.ai_kind.currentText(),self.ai_topic.text(),text));self.store.db.commit();QMessageBox.information(self,'Saved','Content saved on this device.')
 def leaderboard_page(self):
  w,l=self.page('Leaderboard','Rankings use saved game scores and teacher-awarded positive points only.')
  c,cl=self.card('All-time class standings','');table=QTableWidget(0,5);table.setHorizontalHeaderLabels(['Rank','Student','Total score points','Average','Games · positives']);table.horizontalHeader().setSectionResizeMode(1,QHeaderView.Stretch)
  for i,s in enumerate(self.store.leaderboard()):table.insertRow(i);[table.setItem(i,j,QTableWidgetItem(str(v))) for j,v in enumerate([i+1,s['name'],s['points'],s['average'],f"{s['games']} · {s['positive']}"])]
  cl.addWidget(table);l.addWidget(c);l.addStretch();return w
 def teacher_page(self):
  w,l=self.page('Teacher Dashboard','Classroom tools and transparent learner profile settings.')
  c,cl=self.card('Student profiles','Amin recognition uses exact aliases and conservative fuzzy matching; teacher overrides are explicit.');table=QTableWidget(0,4);table.setHorizontalHeaderLabels(['Student','Profile','Difficulty default','Recent score']);table.horizontalHeader().setSectionResizeMode(0,QHeaderView.Stretch)
  for i,s in enumerate(self.store.students()):
   p=profile_for(s['name'],s['manual_amin']);rec=self.store.db.execute('SELECT score FROM sessions WHERE student_id=? ORDER BY id DESC LIMIT 1',(s['id'],)).fetchone();table.insertRow(i)
   for j,v in enumerate([s['name'],p['label'],'A1' if p['active'] else 'A2',str(rec['score']) if rec else '—']):table.setItem(i,j,QTableWidgetItem(v))
  cl.addWidget(table);l.addWidget(c);c2,cl2=self.card('Positive point history','Awards are always teacher-confirmed; assessment scores are never changed.')
  for p in self.store.db.execute('SELECT s.name,p.game,p.reason,p.created_at FROM positive_points p JOIN students s ON s.id=p.student_id ORDER BY p.id DESC LIMIT 12'):cl2.addWidget(QLabel(f"{p['name']} · {p['game']} · {p['reason']} · {p['created_at']}"))
  l.addWidget(c2);l.addStretch();return w
 def models_page(self):
  w,l=self.page('AI Models','Local models are optional. This build does not download or claim inference until a runtime and model are installed.')
  c,cl=self.card('Local AI availability','No model download starts automatically. Select and install a compatible llama.cpp runtime/model yourself.');cl.addWidget(QLabel('Local AI: not installed / not verified'));cl.addWidget(QLabel(f'Cloud AI: {self.ai.status()}'));cl.addWidget(QLabel('Recommended hardware checks: use a small quantized GGUF, verify available RAM and disk before downloading.'));cl.addWidget(QLabel('Model catalog and managed pause/resume download are not yet implemented.'));l.addWidget(c);l.addStretch();return w
 def stats_page(self):
  w,l=self.page('Statistics & Reports','Offline statistics from actual locally saved game sessions.')
  stats=self.store.stats();c,cl=self.card('Class overview',f"Total games played: {stats['games']} · Average score: {stats['average']}/100");table=QTableWidget(0,4);table.setHorizontalHeaderLabels(['Student','Games','Average score','Positive points']);table.horizontalHeader().setSectionResizeMode(0,QHeaderView.Stretch)
  for i,s in enumerate(self.store.leaderboard()):table.insertRow(i);[table.setItem(i,j,QTableWidgetItem(str(v))) for j,v in enumerate([s['name'],s['games'],s['average'],s['positive']])]
  cl.addWidget(table);l.addWidget(c);b=QPushButton('Export report CSV');b.clicked.connect(self.export_report);l.addWidget(b);l.addStretch();return w
 def export_report(self):
  path,_=QFileDialog.getSaveFileName(self,'Export report','english-arena-report.csv','CSV (*.csv)')
  if path:
   with open(path,'w',newline='',encoding='utf-8-sig') as f:
    w=csv.writer(f);w.writerow(['Student','Games','Average score','Total score points','Positive points']);[w.writerow([s['name'],s['games'],s['average'],s['points'],s['positive']]) for s in self.store.leaderboard()]
   QMessageBox.information(self,'Export','Report exported.')
 def settings_page(self):
  w,l=self.page('Settings','Choose how English Arena uses available content providers.')
  c,cl=self.card('AI Provider','Online mode requires a deployed Cloudflare Worker URL. Never embed Cloudflare API credentials in the desktop application.');form=QFormLayout();self.provider_select=QComboBox();self.provider_select.addItems(['Automatic','Cloud AI','Local AI','Offline Content Only']);self.provider_select.setCurrentText(self.ai.provider);self.api_url=QLineEdit(self.ai.base_url);self.api_url.setPlaceholderText('https://your-worker.example.workers.dev');form.addRow('AI Provider',self.provider_select);form.addRow('Cloud Worker URL',self.api_url);cl.addLayout(form);save=QPushButton('Save settings');save.setObjectName('primary');save.clicked.connect(self.save_settings);cl.addWidget(save);cl.addWidget(QLabel('Automatic uses configured Cloud AI, otherwise built-in offline content. Local AI is reported unavailable unless integrated and tested.'));l.addWidget(c);l.addStretch();return w
 def save_settings(self):
  self.ai.provider=self.provider_select.currentText();self.ai.base_url=self.api_url.text().strip().rstrip('/');self.store.db.executemany('INSERT OR REPLACE INTO settings(key,value) VALUES(?,?)',[('ai_provider',self.ai.provider),('api_url',self.ai.base_url)]);self.store.db.commit();self.online.setText('●  '+self.ai.status().upper());QMessageBox.information(self,'Settings','Provider settings saved locally.')
 def about_page(self):
  w,l=self.page('About English Arena','A classroom-first English learning platform created by Amin KarimPour.')
  c,cl=self.card('ENGLISH ARENA','');big=QLabel('◈  ENGLISH ARENA');big.setStyleSheet('font-size:34px;font-weight:900;color:#ac9aff');cl.addWidget(big);cl.addWidget(QLabel('Created by Amin KarimPour'));cl.addWidget(QLabel('Offline games and local student data are available without an account. Cloud AI is optional and must be configured by the teacher.'));cl.addWidget(QLabel('Assessment results are based on actual learner responses. Amin Easy Practice changes challenge difficulty only.'));l.addWidget(c);l.addStretch();return w
 def closeEvent(self,event):
  if self.allow_close:event.accept();return
  answer=QMessageBox.question(self,'Exit English Arena','Are you sure you want to exit ENGLISH ARENA?',QMessageBox.Yes|QMessageBox.No,QMessageBox.No)
  if answer!=QMessageBox.Yes:event.ignore();return
  first=self.store.db.execute("SELECT value FROM app_state WHERE key='first_exit_easter_egg'").fetchone()
  if not first:
   self.store.db.execute("INSERT OR REPLACE INTO app_state(key,value) VALUES('first_exit_easter_egg','done')");self.store.db.commit()
   egg=QDialog(self);egg.setWindowFlags(Qt.FramelessWindowHint|Qt.Dialog);egg.setStyleSheet('QDialog{background:#e41020;color:white} QLabel{color:white;font-size:48px;font-weight:1000;font-family:Segoe UI}');egg.setWindowState(Qt.WindowFullScreen);box=QVBoxLayout(egg);label=QLabel('HACKED BY AMIN');label.setAlignment(Qt.AlignCenter);box.addWidget(label);self.hide();egg.showFullScreen()
   def restart():
    egg.close()
    if self.restart_callback:self.restart_callback()
    self.allow_close=True;self.close()
   QTimer.singleShot(2000,restart);event.ignore();return
  self.allow_close=True;event.accept()
