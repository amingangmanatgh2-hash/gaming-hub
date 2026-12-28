"""SQLite persistence. Database lives in the user's persistent application-data directory."""
from __future__ import annotations
import csv, json, os, sqlite3
from pathlib import Path
from datetime import datetime, timezone

class Store:
    def __init__(self, path=None):
        if path is None:
            root=Path(os.getenv("APPDATA") or Path.home()/".local"/"share")/"EnglishArena"
            root.mkdir(parents=True, exist_ok=True); path=root/"arena.sqlite3"
        self.path=str(path); Path(self.path).parent.mkdir(parents=True,exist_ok=True)
        self.db=sqlite3.connect(self.path); self.db.row_factory=sqlite3.Row; self.migrate()
    def migrate(self):
        self.db.executescript('''PRAGMA foreign_keys=ON;
        CREATE TABLE IF NOT EXISTS classes(id INTEGER PRIMARY KEY, name TEXT UNIQUE NOT NULL, created_at TEXT DEFAULT CURRENT_TIMESTAMP);
        CREATE TABLE IF NOT EXISTS groups(id INTEGER PRIMARY KEY, name TEXT NOT NULL, class_id INTEGER REFERENCES classes(id) ON DELETE CASCADE);
        CREATE TABLE IF NOT EXISTS students(id INTEGER PRIMARY KEY, name TEXT NOT NULL, class_id INTEGER REFERENCES classes(id) ON DELETE SET NULL, group_name TEXT DEFAULT '', manual_amin INTEGER DEFAULT 0, UNIQUE(name,class_id));
        CREATE TABLE IF NOT EXISTS sessions(id INTEGER PRIMARY KEY, student_id INTEGER REFERENCES students(id) ON DELETE SET NULL, game_id TEXT NOT NULL, score INTEGER NOT NULL, difficulty TEXT NOT NULL, details TEXT DEFAULT '{}', created_at TEXT DEFAULT CURRENT_TIMESTAMP);
        CREATE TABLE IF NOT EXISTS positive_points(id INTEGER PRIMARY KEY, student_id INTEGER REFERENCES students(id) ON DELETE CASCADE, game TEXT, reason TEXT, created_at TEXT DEFAULT CURRENT_TIMESTAMP);
        CREATE TABLE IF NOT EXISTS content(id INTEGER PRIMARY KEY, kind TEXT, title TEXT, body TEXT, created_at TEXT DEFAULT CURRENT_TIMESTAMP);
        CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE IF NOT EXISTS app_state(key TEXT PRIMARY KEY, value TEXT);
        PRAGMA user_version=1;''');
        self.db.execute("INSERT INTO groups(name,class_id) SELECT DISTINCT group_name,class_id FROM students WHERE trim(group_name)<>'' AND NOT EXISTS(SELECT 1 FROM groups g WHERE g.name=students.group_name AND g.class_id IS students.class_id)")
        self.db.commit()
    def classes(self): return self.db.execute('SELECT * FROM classes ORDER BY name').fetchall()
    def add_class(self,name):
        name=name.strip();
        if not name: raise ValueError('Class name is required')
        self.db.execute('INSERT INTO classes(name) VALUES(?)',(name,)); self.db.commit()
    def rename_class(self,cid,name): self.db.execute('UPDATE classes SET name=? WHERE id=?',(name.strip(),cid)); self.db.commit()
    def delete_class(self,cid): self.db.execute('DELETE FROM classes WHERE id=?',(cid,)); self.db.commit()
    def add_student(self,name,class_id=None,group_name=''):
        name=name.strip()
        if not name: raise ValueError('Student name is required')
        duplicate=self.db.execute('SELECT 1 FROM students WHERE lower(name)=lower(?) AND class_id IS ?', (name,class_id)).fetchone()
        if duplicate: raise ValueError('That student is already in this class')
        group_name=group_name.strip()
        if group_name and not self.db.execute('SELECT 1 FROM groups WHERE lower(name)=lower(?) AND class_id IS ?',(group_name,class_id)).fetchone():self.db.execute('INSERT INTO groups(name,class_id) VALUES(?,?)',(group_name,class_id))
        try: cur=self.db.execute('INSERT INTO students(name,class_id,group_name) VALUES(?,?,?)',(name,class_id,group_name)); self.db.commit(); return cur.lastrowid
        except sqlite3.IntegrityError as e: raise ValueError('That student is already in this class') from e
    def students(self,class_id=None,query=''):
        sql='SELECT s.*,c.name class_name FROM students s LEFT JOIN classes c ON c.id=s.class_id WHERE s.name LIKE ?'; args=[f'%{query}%']
        if class_id is not None: sql+=' AND s.class_id=?'; args.append(class_id)
        return self.db.execute(sql+' ORDER BY s.name',args).fetchall()
    def update_student(self,sid,name,group_name=None,manual_amin=None):
        name=name.strip()
        if not name: raise ValueError('Student name is required')
        current=self.db.execute('SELECT class_id FROM students WHERE id=?',(sid,)).fetchone()
        if current and self.db.execute('SELECT 1 FROM students WHERE lower(name)=lower(?) AND class_id IS ? AND id<>?',(name,current['class_id'],sid)).fetchone(): raise ValueError('That student is already in this class')
        if group_name is not None and group_name.strip() and not self.db.execute('SELECT 1 FROM groups WHERE lower(name)=lower(?) AND class_id IS ?',(group_name.strip(),current['class_id'] if current else None)).fetchone():self.db.execute('INSERT INTO groups(name,class_id) VALUES(?,?)',(group_name.strip(),current['class_id'] if current else None))
        self.db.execute('UPDATE students SET name=?,group_name=COALESCE(?,group_name),manual_amin=COALESCE(?,manual_amin) WHERE id=?',(name,group_name,manual_amin,sid)); self.db.commit()
    def groups(self,class_id=None):
        if class_id is None:return [r['name'] for r in self.db.execute('SELECT name FROM groups ORDER BY name')]
        return [r['name'] for r in self.db.execute('SELECT name FROM groups WHERE class_id=? ORDER BY name',(class_id,))]
    def add_group(self,name,class_id=None):
        name=name.strip()
        if not name:raise ValueError('Group name is required')
        if self.db.execute('SELECT 1 FROM groups WHERE lower(name)=lower(?) AND class_id IS ?',(name,class_id)).fetchone():raise ValueError('That group already exists in this class')
        self.db.execute('INSERT INTO groups(name,class_id) VALUES(?,?)',(name,class_id));self.db.commit()
    def rename_group(self,old,new,class_id=None):
        new=new.strip()
        if not new:raise ValueError('Group name is required')
        if class_id is None:
            if self.db.execute('SELECT 1 FROM groups WHERE lower(name)=lower(?) AND name<>?',(new,old)).fetchone():raise ValueError('That group name already exists')
            self.db.execute('UPDATE groups SET name=? WHERE name=?',(new,old));self.db.execute('UPDATE students SET group_name=? WHERE group_name=?',(new,old))
        else:
            if self.db.execute('SELECT 1 FROM groups WHERE lower(name)=lower(?) AND class_id=? AND name<>?',(new,class_id,old)).fetchone():raise ValueError('That group name already exists')
            self.db.execute('UPDATE groups SET name=? WHERE name=? AND class_id=?',(new,old,class_id));self.db.execute('UPDATE students SET group_name=? WHERE group_name=? AND class_id=?',(new,old,class_id))
        self.db.commit()
    def delete_group(self,name,class_id=None):
        if class_id is None:self.db.execute('DELETE FROM groups WHERE name=?',(name,));self.db.execute("UPDATE students SET group_name='' WHERE group_name=?",(name,))
        else:self.db.execute('DELETE FROM groups WHERE name=? AND class_id=?',(name,class_id));self.db.execute("UPDATE students SET group_name='' WHERE group_name=? AND class_id=?",(name,class_id))
        self.db.commit()
    def remove_student(self,sid): self.db.execute('DELETE FROM students WHERE id=?',(sid,)); self.db.commit()
    def import_csv(self,path,class_id=None):
        added=0
        with open(path,encoding='utf-8-sig',newline='') as f:
            sample=f.read(2048); f.seek(0); dialect=csv.Sniffer().sniff(sample, delimiters=',;\t') if sample.strip() else csv.excel
            for row in csv.reader(f,dialect):
                if row and row[0].strip().casefold() not in {'name','student','student name'}:
                    try:self.add_student(row[0],class_id,row[1] if len(row)>1 else '');added+=1
                    except ValueError:pass
        return added
    def export_csv(self,path,class_id=None):
        with open(path,'w',encoding='utf-8-sig',newline='') as f:
            w=csv.writer(f);w.writerow(['Name','Class','Group','Amin Easy Practice'])
            for s in self.students(class_id):w.writerow([s['name'],s['class_name'] or '',s['group_name'],s['manual_amin']])
    def save_session(self,sid,game_id,score,difficulty,details=None):
        self.db.execute('INSERT INTO sessions(student_id,game_id,score,difficulty,details) VALUES(?,?,?,?,?)',(sid,game_id,int(score),difficulty,json.dumps(details or {}))); self.db.commit()
    def award_point(self,sid,game,reason): self.db.execute('INSERT INTO positive_points(student_id,game,reason) VALUES(?,?,?)',(sid,game,reason));self.db.commit()
    def leaderboard(self,period='all-time',class_id=None):
        period_sql={'daily':" AND date(g.created_at,'localtime')=date('now','localtime')",'weekly':" AND date(g.created_at,'localtime')>=date('now','-6 days','localtime')"}.get(period,'')
        point_period={'daily':" AND date(p.created_at,'localtime')=date('now','localtime')",'weekly':" AND date(p.created_at,'localtime')>=date('now','-6 days','localtime')"}.get(period,'')
        return self.db.execute(f'''SELECT s.id,s.name,COUNT(g.id) games,COALESCE(ROUND(AVG(g.score)),0) average,COALESCE(SUM(g.score),0) points,(SELECT COUNT(*) FROM positive_points p WHERE p.student_id=s.id{point_period}) positive FROM students s LEFT JOIN sessions g ON g.student_id=s.id{period_sql} WHERE (? IS NULL OR s.class_id=?) GROUP BY s.id ORDER BY points DESC,average DESC,s.name COLLATE NOCASE''',(class_id,class_id)).fetchall()
    def recent(self,limit=8): return self.db.execute('SELECT g.*,s.name student FROM sessions g LEFT JOIN students s ON s.id=g.student_id ORDER BY g.id DESC LIMIT ?',(limit,)).fetchall()
    def stats(self): return self.db.execute('SELECT COUNT(*) games,COALESCE(ROUND(AVG(score)),0) average FROM sessions').fetchone()
    def close(self): self.db.close()
