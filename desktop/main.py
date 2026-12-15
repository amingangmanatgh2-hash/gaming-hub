from __future__ import annotations
import sys
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parent))
from PySide6.QtCore import Qt, QTimer
from PySide6.QtGui import QPixmap, QPainter, QColor, QFont, QIcon
from PySide6.QtWidgets import QApplication, QSplashScreen, QMessageBox
from PySide6.QtCore import QLockFile
from english_arena.ui.window import MainWindow

def main():
 app=QApplication(sys.argv);app.setApplicationName('English Arena');app.setOrganizationName('Amin KarimPour');app.setWindowIcon(QIcon(str(Path(__file__).resolve().parent/'english_arena'/'assets'/'english-arena.ico')))
 lock=QLockFile(str(Path.home()/'.english-arena.lock'))
 if not lock.tryLock(100):QMessageBox.information(None,'English Arena','English Arena is already running.');return 0
 splash_pix=QPixmap(640,360);splash_pix.fill(QColor('#0b1020'));p=QPainter(splash_pix);p.setPen(QColor('#a895ff'));p.setFont(QFont('Segoe UI',26,QFont.Bold));p.drawText(splash_pix.rect(),Qt.AlignCenter,'◈  ENGLISH ARENA\n\n');p.setPen(QColor('#a7b1cc'));p.setFont(QFont('Segoe UI',11));p.drawText(0,250,640,32,Qt.AlignCenter,'Preparing your classroom…');p.end()
 splash=QSplashScreen(splash_pix);splash.show();app.processEvents()
 window=MainWindow()
 def controlled_restart():
  lock.unlock();QProcess.startDetached(sys.executable,sys.argv)
 window.restart_callback=controlled_restart
 QTimer.singleShot(550,lambda:(splash.finish(window),window.show()));return app.exec()
if __name__=='__main__':raise SystemExit(main())
