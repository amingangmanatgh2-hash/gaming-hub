# PyInstaller one-folder build; Inno Setup produces the distributable installer.
from PyInstaller.utils.hooks import collect_all
from pathlib import Path
root=Path(SPECPATH)
qt_datas,qt_bins,qt_hidden=collect_all('PySide6')
icon_path=root/'english_arena'/'assets'/'english-arena.ico'
qt_datas.append((str(icon_path),'english_arena/assets'))
a=Analysis([str(root/'main.py')], pathex=[str(root)], binaries=qt_bins, datas=qt_datas, hiddenimports=qt_hidden, hookspath=[], hooksconfig={}, runtime_hooks=[], excludes=['tkinter'], noarchive=False)
pyz=PYZ(a.pure)
exe=EXE(pyz,a.scripts,a.binaries,a.datas,[],name='EnglishArena',debug=False,bootloader_ignore_signals=False,strip=False,upx=True,console=False,disable_windowed_traceback=False,argv_emulation=False,target_arch=None,codesign_identity=None,entitlements_file=None,icon=str(root/'english_arena'/'assets'/'english-arena.ico'))
