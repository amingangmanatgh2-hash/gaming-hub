#define AppName "ENGLISH ARENA"
#ifndef AppVersion
  #define AppVersion "1.1.0"
#endif
#define AppPublisher "Amin KarimPour"
#define AppExeName "EnglishArena.exe"
[Setup]
AppId={{26A56C87-1728-48B0-98CE-C6F439D9B434}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher={#AppPublisher}
DefaultDirName={autopf}\English Arena
DefaultGroupName={#AppName}
DisableProgramGroupPage=yes
OutputDir=..\dist\installer
OutputBaseFilename=ENGLISH-ARENA-Setup
SetupIconFile=..\desktop\english_arena\assets\english-arena.ico
UninstallDisplayIcon={app}\{#AppExeName}
ArchitecturesInstallIn64BitMode=x64
PrivilegesRequired=admin
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"
[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Additional icons:"; Flags: unchecked
[Files]
Source: "..\dist\EnglishArena.exe"; DestDir: "{app}"; Flags: ignoreversion
[Icons]
Name: "{group}\ENGLISH ARENA"; Filename: "{app}\{#AppExeName}"
Name: "{autodesktop}\ENGLISH ARENA"; Filename: "{app}\{#AppExeName}"; Tasks: desktopicon
[Run]
Filename: "{app}\{#AppExeName}"; Description: "Launch ENGLISH ARENA"; Flags: postinstall nowait skipifsilent
[Code]
function InitializeSetup(): Boolean;
begin
  Result := True;
end;
