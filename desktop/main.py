from __future__ import annotations
import sys, traceback, os
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent))
from PySide6.QtCore import Qt, QTimer, QLockFile, QProcess
from PySide6.QtGui import QPixmap, QPainter, QColor, QFont, QIcon
from PySide6.QtWidgets import QApplication, QSplashScreen, QMessageBox
from english_arena.ui.window import MainWindow


def _log_path() -> Path:
    root = Path(os.getenv('APPDATA') or Path.home() / '.local' / 'share') / 'EnglishArena'
    root.mkdir(parents=True, exist_ok=True)
    return root / 'startup.log'


def main():
    app = QApplication(sys.argv)
    app.setApplicationName('English Arena')
    app.setOrganizationName('Amin KarimPour')
    icon_path = Path(__file__).resolve().parent / 'english_arena' / 'assets' / 'english-arena.ico'
    if icon_path.exists():
        app.setWindowIcon(QIcon(str(icon_path)))

    lock = QLockFile(str(Path.home() / '.english-arena.lock'))
    if not lock.tryLock(100):
        QMessageBox.information(None, 'English Arena', 'English Arena is already running.')
        return 0

    splash = None
    try:
        splash_pix = QPixmap(640, 360)
        splash_pix.fill(QColor('#0b1020'))
        painter = QPainter(splash_pix)
        painter.setPen(QColor('#a895ff'))
        painter.setFont(QFont('Segoe UI', 26, QFont.Bold))
        painter.drawText(splash_pix.rect(), Qt.AlignCenter, '◈  ENGLISH ARENA\n\n')
        painter.setPen(QColor('#a7b1cc'))
        painter.setFont(QFont('Segoe UI', 11))
        painter.drawText(0, 250, 640, 32, Qt.AlignCenter, 'Preparing your classroom…')
        painter.end()
        splash = QSplashScreen(splash_pix)
        splash.show()
        app.processEvents()

        window = MainWindow()
        def controlled_restart():
            lock.unlock()
            QProcess.startDetached(sys.executable, sys.argv)
        window.restart_callback = controlled_restart
        QTimer.singleShot(550, lambda: (splash.finish(window), window.show()))
        # CI smoke mode exercises visible layouts at compact and standard sizes,
        # then visits every navigation page and all independently built game screens.
        if '--smoke-test' in sys.argv:
            from english_arena.games.catalog import GAMES
            def exercise_ui():
                try:
                    for width, height in ((900, 600), (1366, 768)):
                        print(f'SMOKE viewport: {width}x{height}', flush=True)
                        window.resize(width, height)
                        app.processEvents()
                        for row in range(window.nav.count()):
                            print(f'SMOKE navigation index: {row}', flush=True)
                            window.nav.setCurrentRow(row)
                            app.processEvents()
                        for game in GAMES:
                            print(f'SMOKE game screen: {game["id"]}', flush=True)
                            window.start_game(game['id'])
                            app.processEvents()
                    QTimer.singleShot(100, app.quit)
                except Exception:
                    details = traceback.format_exc()
                    print(details, file=sys.stderr, flush=True)
                    app.exit(1)
            QTimer.singleShot(650, exercise_ui)
        return app.exec()
    except Exception:
        details = traceback.format_exc()
        try:
            _log_path().write_text(details, encoding='utf-8')
        except Exception:
            pass
        if splash is not None:
            splash.close()
        lock.unlock()
        if '--smoke-test' in sys.argv:
            print(details, file=sys.stderr)
        else:
            QMessageBox.critical(None, 'ENGLISH ARENA could not start',
                'The application encountered a startup error.\n\n'
                f'Details were saved to:\n{_log_path()}\n\n'
                'Please share that log with support.')
        return 1
    finally:
        if lock.isLocked():
            lock.unlock()


if __name__ == '__main__':
    raise SystemExit(main())
