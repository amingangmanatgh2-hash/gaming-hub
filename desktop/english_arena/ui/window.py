from __future__ import annotations
import csv, math, random, sys, time
from pathlib import Path
from PySide6.QtCore import Qt, QTimer, QProcess, QObject, Signal, QRunnable, QThreadPool, QVariantAnimation, QEasingCurve
from PySide6.QtGui import QFont, QPainter, QPen, QBrush, QColor, QPainterPath
from PySide6.QtCore import QRectF
from PySide6.QtWidgets import *
from english_arena import __version__
from english_arena.games.catalog import GAMES, game_by_id, questions, check_answer
from english_arena.database.store import Store
from english_arena.services.identity import profile_for
from english_arena.services.scoring import evaluate_reading, evaluate_open_response
from english_arena.services.ai import AIProvider
from english_arena.services.audio import AudioRecorder

class TaskSignals(QObject):
 done=Signal(object); error=Signal(str)
class Task(QRunnable):
 def __init__(self,fn): super().__init__();self.fn=fn;self.signals=TaskSignals()
 def run(self):
  try:self.signals.done.emit(self.fn())
  except Exception as e:self.signals.error.emit(str(e))

class ScoreTrend(QWidget):
 def __init__(self, values, parent=None):
  super().__init__(parent);self.values=[max(0,min(100,int(v))) for v in values][-10:];self.setMinimumHeight(150);self.setMaximumHeight(190)
 def paintEvent(self,event):
  p=QPainter(self);p.setRenderHint(QPainter.Antialiasing);r=self.rect().adjusted(24,14,-20,-24)
  p.setPen(QPen(QColor('#273452'),1))
  for n in range(0,101,25):
   y=r.bottom()-r.height()*n/100;p.drawLine(r.left(),int(y),r.right(),int(y))
  p.setPen(QColor('#8290b0'));p.setFont(QFont('Segoe UI',8))
  for n in (0,50,100):p.drawText(0,int(r.bottom()-r.height()*n/100)-6,20,14,Qt.AlignRight,str(n))
  if not self.values:
   p.setPen(QColor('#91a0c0'));p.setFont(QFont('Segoe UI',10));p.drawText(r,Qt.AlignCenter,'Play a game to build your real score trend.');return
  points=[]
  for i,v in enumerate(self.values):
   x=r.left()+(r.width()/max(1,len(self.values)-1))*i;y=r.bottom()-r.height()*v/100;points.append((x,y))
  path=QPainterPath();path.moveTo(*points[0])
  for point in points[1:]:path.lineTo(*point)
  p.setPen(QPen(QColor('#a18aff'),3));p.drawPath(path)
  p.setPen(Qt.NoPen);p.setBrush(QBrush(QColor('#c2b5ff')))
  for x,y in points:p.drawEllipse(int(x-4),int(y-4),8,8)

class NameWheel(QWidget):
 selected=Signal(object)
 COLORS=['#7258dc','#287e83','#b66738','#3566a7','#a64d72','#638843','#a6872d','#5671a6']
 def __init__(self,parent=None):
  super().__init__(parent);self.entries=[];self.rotation=0.0;self.animation=None;self.setMinimumSize(220,220);self.setMaximumSize(320,320);self.setSizePolicy(QSizePolicy.Expanding,QSizePolicy.Expanding)
 def set_entries(self,entries):
  self.entries=list(entries);self.update()
 def spin(self):
  if not self.entries or (self.animation and self.animation.state()==QVariantAnimation.Running):return
  entries=list(self.entries);selected_index=random.randrange(len(entries));step=360/len(entries)
  target_mod=(-(selected_index+.5)*step)%360
  target=self.rotation+6*360+((target_mod-self.rotation)%360)
  self.animation=QVariantAnimation(self);self.animation.setDuration(3600);self.animation.setStartValue(self.rotation);self.animation.setEndValue(target);self.animation.setEasingCurve(QEasingCurve.OutCubic)
  self.animation.valueChanged.connect(self._set_rotation)
  self.animation.finished.connect(lambda:self.selected.emit(entries[selected_index]))
  self.animation.start()
 def _set_rotation(self,value):self.rotation=float(value);self.update()
 def paintEvent(self,event):
  p=QPainter(self);p.setRenderHint(QPainter.Antialiasing);side=min(self.width(),self.height());radius=side*.36;p.translate(self.width()/2,self.height()/2)
  p.setPen(QPen(QColor('#ddd6ff'),2));p.setBrush(QColor('#18223b'));p.drawEllipse(QRectF(-radius-4,-radius-4,2*radius+8,2*radius+8))
  if not self.entries:
   p.setPen(QColor('#aab4cc'));p.drawText(QRectF(-radius,-radius,2*radius,2*radius),Qt.AlignCenter,'Add learners to spin');return
  step=360/len(self.entries)
  for i,entry in enumerate(self.entries):
   start=-90+i*step+self.rotation;end=start+step
   path=QPainterPath();path.moveTo(0,0)
   for deg in range(int(start),int(end)+2,4):
    a=math.radians(deg);path.lineTo(radius*math.cos(a),radius*math.sin(a))
   a=math.radians(end);path.lineTo(radius*math.cos(a),radius*math.sin(a));path.closeSubpath()
   p.setPen(QPen(QColor('#11182a'),1));p.setBrush(QColor(self.COLORS[i%len(self.COLORS)]));p.drawPath(path)
   mid=math.radians(start+step/2);p.save();p.translate(radius*.59*math.cos(mid),radius*.59*math.sin(mid));p.rotate(start+step/2+90);p.setPen(Qt.white);p.setFont(QFont('Segoe UI',max(7,min(10,int(90/max(1,len(self.entries)) + 5))),QFont.Bold));name=str(entry[1])[:13];p.drawText(QRectF(-44,-9,88,18),Qt.AlignCenter,name);p.restore()
  p.setPen(QPen(QColor('#efeaff'),2));p.setBrush(QColor('#f2c35e'));p.drawEllipse(QRectF(-10,-10,20,20))
  pointer=QPainterPath();pointer.moveTo(0,-radius-13);pointer.lineTo(-12,-radius-34);pointer.lineTo(12,-radius-34);pointer.closeSubpath();p.setPen(Qt.NoPen);p.setBrush(QColor('#ffd274'));p.drawPath(pointer)

NAV=[('Home','⌂'),('All Games','▦'),('Students','♙'),('Settings','⚙')]
STYLE='''QWidget{background:#0b1020;color:#edf1ff;font-family:"Segoe UI",sans-serif;font-size:14px} QLabel{background:transparent} QPushButton{background:#202a45;color:#f2f4ff;border:1px solid #313d60;border-radius:10px;padding:10px 15px;font-weight:600} QPushButton:hover{background:#394773;border-color:#8b75ff} QPushButton:pressed{background:#684cf0} QPushButton#primary{background:qlineargradient(x1:0,y1:0,x2:1,y2:1,stop:0 #8a6dff,stop:1 #5a55df);border:0} QPushButton#primary:hover{background:#9b85ff} QLineEdit,QTextEdit,QComboBox,QSpinBox{background:#121a2e;color:#f4f5ff;border:1px solid #303c5c;border-radius:8px;padding:9px;selection-background-color:#7658ff} QComboBox QAbstractItemView{background:#121a2e;color:white} QScrollArea{border:0} QFrame#card{background:qlineargradient(x1:0,y1:0,x2:1,y2:1,stop:0 #151f36,stop:1 #10182a);border:1px solid #283653;border-radius:16px} QFrame#sidebar{background:#0e1527;border:0;border-right:1px solid #1e2942} QListWidget{background:#0e1527;border:0;outline:0} QListWidget::item{color:#a8b3ce;padding:12px 10px;border-radius:9px;margin:2px 0} QListWidget::item:hover{background:#18233b;color:#f3f3ff} QListWidget::item:selected{background:qlineargradient(x1:0,y1:0,x2:1,y2:0,stop:0 #433576,stop:1 #22294a);color:white;border-left:3px solid #a795ff} QProgressBar{background:#19233b;border:0;border-radius:6px;height:10px;text-align:center} QProgressBar::chunk{background:#8b70ff;border-radius:6px} QCheckBox{spacing:8px} QHeaderView::section{background:#18233b;color:#b9c3dc;border:0;padding:9px;font-weight:700} QTableWidget{background:#111a2d;alternate-background-color:#141e33;gridline-color:#25314c;border:1px solid #25314c;border-radius:10px} QTableWidget::item{padding:6px}'''

class MainWindow(QMainWindow):
 def __init__(self, store=None):
  super().__init__(); self.store=store or Store(); self.ai=AIProvider(); saved={r['key']:r['value'] for r in self.store.db.execute('SELECT key,value FROM settings')}; self.ai.provider=saved.get('ai_provider','Automatic'); self.ai.base_url=saved.get('api_url',self.ai.base_url); self.target_wpm=int(saved.get('reading_target_wpm','110')); self.active_game=None; self.rounds=[]; self.round_index=0; self.correct=0; self.started=time.monotonic(); self.allow_close=False; self.thread_pool=QThreadPool.globalInstance(); self.recorder=None; self.record_path=None; self.restart_callback=None
  self.setWindowTitle(f'ENGLISH ARENA v{__version__} | Amin KarimPour'); self.resize(1366,768); self.setMinimumSize(900,600); self.setStyleSheet(STYLE)
  self.root=QWidget(); self.setCentralWidget(self.root); outer=QHBoxLayout(self.root); outer.setContentsMargins(0,0,0,0); outer.setSpacing(0)
  self.side=QFrame(objectName='sidebar'); self.side.setFixedWidth(226); sl=QVBoxLayout(self.side); sl.setContentsMargins(15,20,15,18)
  brand=QLabel('◈  ENGLISH\n     ARENA'); brand.setStyleSheet('font-size:21px;font-weight:900;color:#aa9bff;padding:10px 8px'); sl.addWidget(brand)
  owner=QLabel('CREATED BY AMIN KARIMPOUR'); owner.setStyleSheet('font-size:9px;color:#7481a1;letter-spacing:1px;padding:0 8px 15px'); sl.addWidget(owner)
  self.nav=QListWidget(); self.nav.setSpacing(4)
  for title,icon in NAV:self.nav.addItem(f'{icon}   {title}')
  self.nav.currentRowChanged.connect(self.navigate); sl.addWidget(self.nav,1)
  self.online=QLabel('●  OFFLINE CONTENT READY'); self.online.setStyleSheet('color:#66d6b0;font-size:10px;padding:8px'); sl.addWidget(self.online)
  footer=QLabel(f'ENGLISH ARENA  ·  v{__version__}');footer.setStyleSheet('color:#64708d;font-size:10px;padding:8px');sl.addWidget(footer)
  outer.addWidget(self.side); self.right_layout=QVBoxLayout(); self.right_layout.setContentsMargins(24,16,24,22); top=QHBoxLayout(); self.crumb=QLabel('HOME');self.crumb.setStyleSheet('font-size:11px;color:#8a97b9;font-weight:700;letter-spacing:1px');top.addWidget(self.crumb);top.addStretch(); self.online_badge=QLabel('AI PROVIDER  ·  OFFLINE CONTENT'); self.online_badge.setStyleSheet('background:#18263a;color:#82e3c1;border-radius:12px;padding:8px 12px;font-size:10px');top.addWidget(self.online_badge);self.right_layout.addLayout(top)
  self.stack=QStackedWidget();self.right_layout.addWidget(self.stack,1);outer.addLayout(self.right_layout,1)
  self.pages={}; self.current_page_name=None; self.class_select=None; self.student_select=None; self.navigate(0); self.nav.setCurrentRow(0)
 def resizeEvent(self,event):
  super().resizeEvent(event)
  width=event.size().width()
  if hasattr(self,'side'):
   self.side.setFixedWidth(190 if width<1120 else 226)
   margin=14 if width<1120 else 24
   self.right_layout.setContentsMargins(margin,12,margin,16)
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
  name=NAV[row][0]
  if self.current_page_name=='Students' and name!='Students':self.class_select=None;self.student_table=None;self.search=None
  if self.current_page_name=='Game' and name!='Game':self.student_select=None;self.game_class_select=None;self.difficulty=None
  self.current_page_name=name;self.crumb.setText(name.upper())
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
  w,l=self.page('Classroom','Choose a group and learners, prepare a short reading, then spin to pick who reads.')
  c,cl=self.card('1 · Choose learners','Students and groups stay on this computer. Select the learners who may be picked.')
  filters=QHBoxLayout();self.home_class=QComboBox();self.home_class.addItem('All classes',None)
  for klass in self.store.classes():self.home_class.addItem(klass['name'],klass['id'])
  self.home_group=QComboBox();self.home_group.addItem('All groups','')
  filters.addWidget(QLabel('Class'));filters.addWidget(self.home_class,2);filters.addWidget(QLabel('Group'));filters.addWidget(self.home_group,2)
  self.home_select_all=QPushButton('Select all');self.home_select_all.clicked.connect(lambda:self.set_home_checks(True));self.home_select_none=QPushButton('Clear');self.home_select_none.clicked.connect(lambda:self.set_home_checks(False));filters.addWidget(self.home_select_all);filters.addWidget(self.home_select_none);cl.addLayout(filters)
  self.home_students=QListWidget();self.home_students.setMaximumHeight(145);self.home_students.itemChanged.connect(lambda _:self.update_home_selection());self.home_class.currentIndexChanged.connect(self.refresh_home_students);self.home_group.currentIndexChanged.connect(self.refresh_home_students);cl.addWidget(self.home_students)
  student_actions=QHBoxLayout();manage=QPushButton('Manage names and groups');manage.clicked.connect(lambda:self.nav.setCurrentRow(2));student_actions.addWidget(manage);self.home_selection_note=QLabel('Select learners to enable the wheel.');student_actions.addWidget(self.home_selection_note,1);cl.addLayout(student_actions);l.addWidget(c)
  c,cl=self.card('2 · Teacher text or topic','Enter a subject and optional teacher notes. Online AI is used only when a Worker URL is configured; otherwise the app clearly uses its built-in offline templates.')
  prompt=QFormLayout();self.class_topic=QLineEdit();self.class_topic.setPlaceholderText('Example: a day at the beach');self.class_teacher_text=QTextEdit();self.class_teacher_text.setMaximumHeight(76);self.class_teacher_text.setPlaceholderText('Teacher text or instructions (optional)');self.class_level=QComboBox();self.class_level.addItems(['A1','A2','B1','B2']);prompt.addRow('Topic',self.class_topic);prompt.addRow('Teacher text',self.class_teacher_text);prompt.addRow('English level',self.class_level);cl.addLayout(prompt)
  self.class_generate=QPushButton('Create reading text');self.class_generate.setObjectName('primary');self.class_generate.clicked.connect(self.generate_classroom_text);cl.addWidget(self.class_generate)
  self.class_text=QTextEdit();self.class_text.setMinimumHeight(105);self.class_text.setPlaceholderText('The generated reading will appear here. You can edit it before class reads.');cl.addWidget(self.class_text)
  self.class_ai_status=QLabel(self.ai.status());self.class_ai_status.setWordWrap(True);self.class_ai_status.setStyleSheet('color:#aab4cc');cl.addWidget(self.class_ai_status);l.addWidget(c)
  c,cl=self.card('3 · Spin and read','Spin the wheel to choose one learner at random from your checked names.')
  wheelrow=QHBoxLayout();self.class_wheel=NameWheel();wheelrow.addWidget(self.class_wheel,1);side=QVBoxLayout();self.class_reader=QLabel('No reader selected');self.class_reader.setAlignment(Qt.AlignCenter);self.class_reader.setWordWrap(True);self.class_reader.setStyleSheet('font-size:23px;font-weight:800;color:#c4b6ff;padding:18px');side.addWidget(self.class_reader)
  self.class_spin=QPushButton('SPIN WHEEL');self.class_spin.setObjectName('primary');self.class_spin.clicked.connect(self.spin_classroom_wheel);side.addWidget(self.class_spin)
  self.class_read=QPushButton('Start read-aloud');self.class_read.clicked.connect(self.start_classroom_reading);side.addWidget(self.class_read)
  games=QPushButton('Explore diverse games');games.clicked.connect(lambda:self.nav.setCurrentRow(1));side.addWidget(games);side.addStretch();wheelrow.addLayout(side,2);cl.addLayout(wheelrow);l.addWidget(c)
  self.refresh_home_students();l.addStretch();return w
 def set_home_checks(self,checked):
  for i in range(self.home_students.count()):self.home_students.item(i).setCheckState(Qt.Checked if checked else Qt.Unchecked)
  self.update_home_selection()
 def refresh_home_students(self):
  if not hasattr(self,'home_students'):return
  selected={self.home_students.item(i).data(Qt.UserRole) for i in range(self.home_students.count()) if self.home_students.item(i).checkState()==Qt.Checked}
  class_id=self.home_class.currentData();group=self.home_group.currentData();groups=sorted({s['group_name'] for s in self.store.students(class_id) if s['group_name']})
  if [self.home_group.itemText(i) for i in range(self.home_group.count())][1:]!=groups:
   old=group;self.home_group.blockSignals(True);self.home_group.clear();self.home_group.addItem('All groups','')
   for name in groups:self.home_group.addItem(name,name)
   idx=self.home_group.findData(old);self.home_group.setCurrentIndex(max(0,idx));self.home_group.blockSignals(False);group=self.home_group.currentData()
  self.home_students.clear()
  for student in self.store.students(class_id):
   if group and student['group_name']!=group:continue
   label=student['name']+(f"  ·  {student['group_name']}" if student['group_name'] else '')
   item=QListWidgetItem(label);item.setData(Qt.UserRole,student['id']);item.setFlags(item.flags()|Qt.ItemIsUserCheckable);item.setCheckState(Qt.Checked if student['id'] in selected else Qt.Unchecked);self.home_students.addItem(item)
  self.update_home_selection()
 def update_home_selection(self):
  if not hasattr(self,'home_students'):return
  entries=[]
  for i in range(self.home_students.count()):
   item=self.home_students.item(i)
   if item.checkState()==Qt.Checked:
    sid=item.data(Qt.UserRole);row=self.store.db.execute('SELECT name FROM students WHERE id=?',(sid,)).fetchone()
    if row:entries.append((sid,row['name']))
  self.class_wheel.set_entries(entries);self.home_selection_note.setText(f'{len(entries)} learner(s) selected')
 def selected_classroom_learners(self):
  return [(self.home_students.item(i).data(Qt.UserRole),self.home_students.item(i).text().split('  ·  ')[0]) for i in range(self.home_students.count()) if self.home_students.item(i).checkState()==Qt.Checked]
 def spin_classroom_wheel(self):
  if not self.class_wheel.entries:self.class_reader.setText('Select at least one learner first.');return
  self.class_spin.setEnabled(False);self.home_students.setEnabled(False);self.home_class.setEnabled(False);self.home_group.setEnabled(False);self.class_reader.setText('The wheel is spinning…');self.class_wheel.spin()
  try:self.class_wheel.selected.disconnect(self.classroom_reader_selected)
  except (RuntimeError,TypeError):pass
  self.class_wheel.selected.connect(self.classroom_reader_selected)
 def classroom_reader_selected(self,entry):
  self._classroom_student_id,self._classroom_student_name=entry;self.class_reader.setText(f'Your reader: {entry[1]}');self.class_spin.setEnabled(True);self.home_students.setEnabled(True);self.home_class.setEnabled(True);self.home_group.setEnabled(True)
 def generate_classroom_text(self):
  topic=self.class_topic.text().strip() or 'everyday life';teacher_text=self.class_teacher_text.toPlainText().strip()[:300];level=self.class_level.currentText()
  self.class_generate.setEnabled(False);self.class_ai_status.setText('Preparing reading text…')
  task=Task(lambda:self.ai.generate('reading',topic,level,name='our class',instructions=teacher_text,length='Short'));task.signals.done.connect(self.classroom_text_done);task.signals.error.connect(self.classroom_text_error);self.thread_pool.start(task)
 def classroom_text_done(self,result):
  self.class_text.setPlainText(result['text']);self.class_generate.setEnabled(True);provider=result.get('provider','Offline Content');note=result.get('note','');self.class_ai_status.setText('Created with '+provider+' · You can edit this text before reading.'+((' '+note) if note else ''))
 def classroom_text_error(self,message):
  self.class_generate.setEnabled(True);self.class_ai_status.setText('AI could not create text: '+message)
 def start_classroom_reading(self):
  text=self.class_text.toPlainText().strip();sid=getattr(self,'_classroom_student_id',None)
  if not text:self.class_ai_status.setText('Create or paste the reading text first.');return
  if not sid:self.class_ai_status.setText('Spin the wheel first to pick a reader.');return
  if sid not in {student_id for student_id,_ in self.selected_classroom_learners()}:self.class_ai_status.setText('The selected learner is no longer in the checked list. Spin again.');return
  self._classroom_reading_text=text;self.start_game('read_aloud')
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
 def selected_class(self):return self.class_select.currentData() if getattr(self,'class_select',None) is not None else None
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
  if getattr(self,'student_table',None) is None:return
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
  c,cl=self.card('Classroom roulette','Selection is random from the chosen class roster.');self.spin_class_select=QComboBox();self.spin_class_select.addItem('All classes',None)
  for klass in self.store.classes():self.spin_class_select.addItem(klass['name'],klass['id'])
  cl.addWidget(self.spin_class_select);self.spin_result=QLabel('Ready to spin?');self.spin_result.setAlignment(Qt.AlignCenter);self.spin_result.setStyleSheet('font-size:30px;font-weight:800;color:#b3a5ff;padding:26px');cl.addWidget(self.spin_result);b=QPushButton('SPIN THE ARENA');b.setObjectName('primary');b.clicked.connect(self.spin);cl.addWidget(b);l.addWidget(c)
  c,cl=self.card('Speaking topic and AI reading passage','');self.spin_topic_choice=QComboBox();self.spin_topic_choice.addItems(['My favorite food','My morning routine','A place I want to visit','My favorite sport','Something I learned this week']);cl.addWidget(self.spin_topic_choice);self.spin_topic=QLabel('Your topic will appear here.');self.spin_topic.setWordWrap(True);self.spin_topic.setStyleSheet('font-size:19px;padding:12px');cl.addWidget(self.spin_topic);self.spin_passage_label=QLabel('Spin to select a student and prepare their passage.');self.spin_passage_label.setWordWrap(True);self.spin_passage_label.setStyleSheet('color:#c9d0e5;background:#19233b;border-radius:10px;padding:14px');cl.addWidget(self.spin_passage_label);launch=QPushButton('Start selected student’s Spin & Speak');launch.setObjectName('primary');launch.clicked.connect(lambda:self.start_game('spin_speak'));cl.addWidget(launch);l.addWidget(c);l.addStretch();return w
 def spin(self):
  class_id=self.spin_class_select.currentData();students=self.store.students(class_id)
  if not students:self.spin_result.setText('No students in this selection. Add learners or choose another class.');return
  ticks={'n':0}; timer=QTimer(self)
  def roll():
   ticks['n']+=1;shown=random.choice(students);self.spin_result.setText('◉  '+shown['name']);
   if ticks['n']>=24:
    timer.stop();chosen=random.choice(students);profile=profile_for(chosen['name'],chosen['manual_amin']);self._spin_student_id=chosen['id'];self._spin_class_id=class_id;topic=self.spin_topic_choice.currentText();self.spin_result.setText(f"◉  {chosen['name']}  ·  {profile['label']}  ·  {profile['difficulty']}");self.spin_topic.setText(topic);self.spin_passage='';self.spin_passage_label.setText('Generating an offline-ready passage…')
    task=Task(lambda:self.ai.generate('reading',topic,profile['difficulty'],name=chosen['name'],length='Short')['text']);task.signals.done.connect(self.spin_passage_done);task.signals.error.connect(lambda e:self.spin_passage_label.setText('Passage unavailable: '+e));self.thread_pool.start(task)
  timer.timeout.connect(roll);timer.start(65)
 def spin_passage_done(self,text):
  self.spin_passage=text;self.spin_passage_label.setText(text)
 def start_game(self,gid):
  self.active_game=game_by_id(gid);single=self.active_game['kind'] in ('reading','speak','creative');sid=getattr(self,'_classroom_student_id',None) or getattr(self,'_spin_student_id',None);learner=self.store.db.execute('SELECT name,manual_amin FROM students WHERE id=?',(sid,)).fetchone() if sid else None;profile=profile_for(learner['name'],learner['manual_amin']) if learner else {'active':False};self.rounds=questions(gid,'A1' if profile.get('active') else 'A2',1 if single else 5)
  if gid=='spin_speak' and getattr(self,'spin_passage',''):self.rounds[0]['item']=(f"Read the passage, then speak about {self.spin_topic_choice.currentText()}.",self.spin_passage)
  if gid=='read_aloud' and getattr(self,'_classroom_reading_text',''):self.rounds[0]['item']=(self._classroom_reading_text,self._classroom_reading_text)
  self.round_index=0;self.correct=0;self.round_scores=[];self.open_rubrics=[];self.started=time.monotonic();self.render_game()
 def refresh_game_student_picker(self):
  if getattr(self,'student_select',None) is None:return
  current=self.student_select.currentData();class_id=self.game_class_select.currentData() if getattr(self,'game_class_select',None) is not None else None
  self.student_select.blockSignals(True);self.student_select.clear();self.student_select.addItem('Practice without student',None)
  for student in self.store.students(class_id):
   label=student['name'] if class_id is not None else f"{student['name']} · {student['class_name'] or 'No class'}"
   self.student_select.addItem(label,student['id'])
  target=getattr(self,'_classroom_student_id',None) if self.active_game and self.active_game['id']=='read_aloud' else current
  idx=self.student_select.findData(target)
  if idx>=0:self.student_select.setCurrentIndex(idx)
  self.student_select.blockSignals(False)
  if getattr(self,'difficulty',None) is not None:self.difficulty.setCurrentText(self.selected_student_profile()['difficulty'])
 def selected_student_profile(self):
  if getattr(self,'student_select',None) is None or not self.student_select.currentData():return {'active':False,'difficulty':'A2'}
  s=self.store.db.execute('SELECT * FROM students WHERE id=?',(self.student_select.currentData(),)).fetchone();return profile_for(s['name'],s['manual_amin'])
 def game_page(self):
  self.current_page_name='Game'
  # Drop Python references before Qt destroys the previous game page and its child widgets.
  self.student_select=None;self.game_class_select=None;self.difficulty=None
  if 'Game' in self.pages:self.stack.removeWidget(self.pages.pop('Game'))
  w,l=self.page(self.active_game['name'],self.active_game['desc']);self.pages['Game']=w
  c,cl=self.card('Session setup','Choose a class and student. Scores are saved against that learner and class.');form=QGridLayout();form.setHorizontalSpacing(12);form.setVerticalSpacing(10);self.game_class_select=QComboBox();self.game_class_select.addItem('All classes',None)
  for klass in self.store.classes():self.game_class_select.addItem(klass['name'],klass['id'])
  if self.active_game['id']=='spin_speak' and getattr(self,'_spin_class_id',None) is not None:
   idx=self.game_class_select.findData(self._spin_class_id)
   if idx>=0:self.game_class_select.setCurrentIndex(idx)
  class_label=QLabel('Class');class_label.setMinimumWidth(44);form.addWidget(class_label,0,0);form.addWidget(self.game_class_select,0,1);self.student_select=QComboBox();self.refresh_game_student_picker()
  self.game_class_select.currentIndexChanged.connect(self.refresh_game_student_picker)
  if self.active_game['id']=='spin_speak' and getattr(self,'_spin_student_id',None):
   idx=self.student_select.findData(self._spin_student_id)
   if idx>=0:self.student_select.setCurrentIndex(idx)
  student_label=QLabel('Student');student_label.setMinimumWidth(54);form.addWidget(student_label,0,2);form.addWidget(self.student_select,0,3);difficulty_label=QLabel('Difficulty');difficulty_label.setMinimumWidth(72);form.addWidget(difficulty_label,1,0);self.difficulty=QComboBox();self.difficulty.addItems(['A1','A2','B1','B2']);self.difficulty.setCurrentText(self.selected_student_profile()['difficulty']);self.student_select.currentIndexChanged.connect(lambda:self.difficulty.setCurrentText(self.selected_student_profile()['difficulty']));form.addWidget(self.difficulty,1,1)
  form.setColumnStretch(1,1);form.setColumnStretch(3,2)
  if self.active_game['id']=='speed_speaking':
   timer_label=QLabel('Speaking timer');form.addWidget(timer_label,1,2);self.speak_duration=QComboBox();self.speak_duration.addItems(['15 seconds','30 seconds','45 seconds','60 seconds','Custom']);self.custom_duration=QSpinBox();self.custom_duration.setRange(5,300);self.custom_duration.setValue(30);timer_box=QHBoxLayout();timer_box.addWidget(self.speak_duration,1);timer_box.addWidget(self.custom_duration);form.addLayout(timer_box,1,3)
  cl.addLayout(form)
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
  prompt=QLabel('Read this passage aloud:' if kind=='reading' else str(item[0]));prompt.setWordWrap(True);prompt.setStyleSheet('font-size:21px;font-weight:700;padding:12px 0;color:#f6f4ff');self.question_layout.addWidget(prompt)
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
   if kind=='reading':
    passage=QLabel(item[0]);passage.setWordWrap(True);passage.setStyleSheet('font-size:18px;color:#e3e8f7;background:#19233b;border-radius:10px;padding:14px');self.question_layout.addWidget(passage)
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
  q=self.rounds[self.round_index];answer=self.answer.currentText() if isinstance(self.answer,QComboBox) else self.answer.text()
  if q['kind'] in ('speak','creative'):
   rubric=evaluate_open_response(str(q['item'][0]),answer);self.open_rubrics.append(rubric);round_score=rubric['score'];self.round_scores.append(round_score)
   if round_score>=70:self.correct+=1
   self.feedback.setText(f"Practice indicators: {round_score}/100. {rubric['feedback']}\n{rubric['rubric_note']}");self.feedback.setWordWrap(True);self.feedback.setStyleSheet('color:#c3b7ff;font-weight:600')
  else:
   ok=check_answer(self.active_game['id'],q['item'],answer);round_score=100 if ok else 0;self.round_scores.append(round_score)
   if ok:self.correct+=1;self.feedback.setText('✓  Correct — nice work!');self.feedback.setStyleSheet('color:#66dfb4;font-weight:700')
   else:
    expected=q['item'][-1] if q['kind']!='choice' else q['item'][2];self.feedback.setText('✗  Not quite. Answer: '+str(expected));self.feedback.setStyleSheet('color:#ff9b9b')
  self.answer.setEnabled(False);self.check_btn.setText('Next round')
 def finish_game(self):
  score=round(sum(getattr(self,'round_scores',[]))/max(1,len(self.round_scores)));gid=self.active_game['id'];student_id=self.student_select.currentData();difficulty=self.difficulty.currentText();details={'round_scores':getattr(self,'round_scores',[]),'open_response_rubrics':getattr(self,'open_rubrics',[]),'rounds':len(self.rounds)}
  self.store.save_session(student_id,gid,score,difficulty,details)
  if gid=='read_aloud' and self.rounds:
   transcript=self.answer.text() if isinstance(self.answer,QLineEdit) else '';metrics=evaluate_reading(self.rounds[0]['item'][1],transcript,time.monotonic()-self.started,self.target_wpm);score=metrics['overall'];self.store.db.execute('UPDATE sessions SET score=?,details=? WHERE id=(SELECT MAX(id) FROM sessions)',(score,__import__('json').dumps(metrics)));self.store.db.commit()
  dlg=QDialog(self);dlg.setWindowTitle('Session results');dlg.resize(620,620);v=QVBoxLayout(dlg);title=QLabel(f'{score} / 100');title.setAlignment(Qt.AlignCenter);title.setStyleSheet('font-size:44px;font-weight:900;color:#a896ff');v.addWidget(title)
  if self.active_game['kind'] in ('speak','creative'):summary=f"{self.correct} response(s) met the 70-point practice indicator · {difficulty} difficulty"
  else:summary=f"{self.correct} of {len(self.rounds)} rounds correct · {difficulty} difficulty"
  v.addWidget(QLabel(summary))
  if self.active_game['kind'] in ('speak','creative') and getattr(self,'open_rubrics',[]):
   rubric=self.open_rubrics[-1]
   for label,key,maxval in [('Response development','development',40),('Vocabulary variety','vocabulary_variety',25),('Sentence form','sentence_form',15),('Linking words','connectors',20)]:
    roww=QHBoxLayout();roww.addWidget(QLabel(label));bar=QProgressBar();bar.setRange(0,maxval);bar.setValue(rubric[key]);bar.setFormat(f"{rubric[key]} / {maxval}");roww.addWidget(bar,1);v.addLayout(roww)
   note=QLabel(rubric['rubric_note']);note.setWordWrap(True);note.setStyleSheet('color:#9ca8c5;font-size:11px');v.addWidget(note)
  if gid=='read_aloud':
   for k,label,maximum in [('accuracy','Reading accuracy',60),('completeness','Completeness',10),('fluency','Fluency estimate',15),('speed_score','Target speed',15)]:
    roww=QHBoxLayout();roww.addWidget(QLabel(label));bar=QProgressBar();bar.setRange(0,maximum);bar.setValue(metrics[k]);bar.setFormat(f"{metrics[k]} / {maximum}");roww.addWidget(bar,1);v.addLayout(roww)
   v.addWidget(QLabel(f"Correct words: {metrics['correct_words']} / {metrics['expected_words']}   ·   Speed: {metrics['wpm']} WPM (class target {metrics['target_wpm']} WPM)"))
   missing=', '.join(metrics['missing']) or 'None';extras=', '.join(metrics['extra']) or 'None';wrong=', '.join(f"{x['heard']} → {x['expected']}" for x in metrics['incorrect']) or 'None'
   for label,text in [('Missing words',missing),('Incorrect words',wrong),('Extra words',extras)]:
    line=QLabel(f'{label}: {text}');line.setWordWrap(True);v.addWidget(line)
   v.addWidget(QLabel(metrics['pronunciation_note']));v.addWidget(QLabel(metrics['fluency_note']));self.reading_feedback_label=QLabel('Local alignment feedback: '+metrics['feedback']);self.reading_feedback_label.setWordWrap(True);v.addWidget(self.reading_feedback_label)
   if self.ai.base_url and self.ai.provider in ('Automatic','Cloud AI'):
    passage=self.rounds[0]['item'][1];transcript=self.answer.text();task=Task(lambda:self.ai.evaluate_reading(passage,transcript));task.signals.done.connect(self.reading_feedback_done);task.signals.error.connect(self.reading_feedback_error);self.thread_pool.start(task)
  v.addWidget(QLabel('Assessment scores reflect the answers entered; practice difficulty does not change scoring.'))
  if score>=85 and student_id and self.active_game['kind'] not in ('speak','creative'):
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
  w,l=self.page('Leaderboard','Live rankings from saved game results. Choose the time window and class to compare like with like.')
  c,cl=self.card('Class standings','Only recorded sessions in the selected period are included.');filters=QHBoxLayout();self.board_period=QComboBox()
  for label,value in [('All time','all-time'),('Today','daily'),('Last 7 days','weekly')]:self.board_period.addItem(label,value)
  self.board_class=QComboBox();self.board_class.addItem('All classes',None)
  for klass in self.store.classes():self.board_class.addItem(klass['name'],klass['id'])
  filters.addWidget(QLabel('Period'));filters.addWidget(self.board_period);filters.addSpacing(16);filters.addWidget(QLabel('Class'));filters.addWidget(self.board_class);filters.addStretch();cl.addLayout(filters)
  self.board_table=QTableWidget(0,5);self.board_table.setHorizontalHeaderLabels(['Rank','Student','Total score points','Average score','Games · positive points']);self.board_table.horizontalHeader().setSectionResizeMode(1,QHeaderView.Stretch);cl.addWidget(self.board_table)
  self.board_period.currentIndexChanged.connect(self.refresh_leaderboard);self.board_class.currentIndexChanged.connect(self.refresh_leaderboard);self.refresh_leaderboard();l.addWidget(c);l.addStretch();return w
 def refresh_leaderboard(self):
  if getattr(self,'board_table',None) is None or getattr(self,'board_period',None) is None:return
  rows=self.store.leaderboard(self.board_period.currentData(),self.board_class.currentData());self.board_table.setRowCount(len(rows))
  for i,s in enumerate(rows):
   values=[i+1,s['name'],s['points'],f"{s['average']} / 100",f"{s['games']} · {s['positive']}"]
   for j,value in enumerate(values):self.board_table.setItem(i,j,QTableWidgetItem(str(value)))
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
  w,l=self.page('Settings','Connect the classroom AI, or keep using the built-in offline content.')
  c,cl=self.card('AI connection','Paste the public HTTPS address of the deployed English Arena Worker, save it, then test the connection. Cloudflare credentials must never be entered here.')
  form=QFormLayout();self.provider_select=QComboBox();self.provider_select.addItems(['Automatic','Cloud AI','Offline Content Only']);self.provider_select.setCurrentText(self.ai.provider if self.ai.provider!='Local AI' else 'Automatic');self.api_url=QLineEdit(self.ai.base_url);self.api_url.setPlaceholderText('https://your-worker.workers.dev');self.target_wpm_spin=QSpinBox();self.target_wpm_spin.setRange(40,220);self.target_wpm_spin.setSuffix(' WPM');self.target_wpm_spin.setValue(self.target_wpm);form.addRow('AI mode',self.provider_select);form.addRow('Worker address',self.api_url);form.addRow('Reading target',self.target_wpm_spin);cl.addLayout(form)
  actions=QHBoxLayout();save=QPushButton('Save');save.setObjectName('primary');save.clicked.connect(self.save_settings);actions.addWidget(save);test=QPushButton('Test AI connection');test.clicked.connect(self.test_ai_connection);actions.addWidget(test);cl.addLayout(actions);self.ai_connection_status=QLabel(self.ai.status());self.ai_connection_status.setWordWrap(True);self.ai_connection_status.setStyleSheet('color:#abb6d0;padding:5px');cl.addWidget(self.ai_connection_status);cl.addWidget(QLabel('Without a Worker address the application makes no network request and uses offline templates.'));l.addWidget(c);l.addStretch();return w
 def save_settings(self):
  self.ai.provider=self.provider_select.currentText();self.ai.base_url=self.api_url.text().strip().rstrip('/');self.target_wpm=self.target_wpm_spin.value();self.store.db.executemany('INSERT OR REPLACE INTO settings(key,value) VALUES(?,?)',[('ai_provider',self.ai.provider),('api_url',self.ai.base_url),('reading_target_wpm',str(self.target_wpm))]);self.store.db.commit();self.online.setText('●  '+self.ai.status().upper());self.online_badge.setText('AI PROVIDER  ·  '+self.ai.status().upper());self.ai_connection_status.setText('Settings saved. '+self.ai.status());QMessageBox.information(self,'Settings','Settings saved on this computer.')
 def test_ai_connection(self):
  self.ai.base_url=self.api_url.text().strip().rstrip('/');self.ai_connection_status.setText('Checking the Worker health endpoint…');self.ai_connection_status.setStyleSheet('color:#c7baff;padding:5px');task=Task(self.ai.check_connection);task.signals.done.connect(self.ai_connection_test_done);task.signals.error.connect(self.ai_connection_test_error);self.thread_pool.start(task)
 def ai_connection_test_done(self,message):
  self.ai_connection_status.setText(message);self.ai_connection_status.setStyleSheet('color:#75dfb8;padding:5px')
 def ai_connection_test_error(self,message):
  self.ai_connection_status.setText('Not connected: '+message);self.ai_connection_status.setStyleSheet('color:#ffaaa8;padding:5px')
 def about_page(self):
  w,l=self.page('About English Arena','A classroom-first English learning platform created by Amin KarimPour.')
  c,cl=self.card('ENGLISH ARENA','');big=QLabel(f'◈  ENGLISH ARENA  ·  v{__version__}');big.setStyleSheet('font-size:30px;font-weight:900;color:#ac9aff');cl.addWidget(big);cl.addWidget(QLabel('Created by Amin KarimPour'));cl.addWidget(QLabel('Offline games and local student data are available without an account. Cloud AI is optional and must be configured by the teacher.'));cl.addWidget(QLabel('Assessment results are based on actual learner responses. Amin Easy Practice changes challenge difficulty only.'));l.addWidget(c);l.addStretch();return w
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
