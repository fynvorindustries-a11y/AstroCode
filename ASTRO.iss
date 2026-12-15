; ASTRO — Branded Windows Installer
; Place this script beside the ASTRO folder and installer-assets folder.
; ASTRO must contain ASTRO.exe, app\ and runtime\.
;
; Keep AppId, PrivilegesRequired and DefaultDirName unchanged:
; they preserve upgrade identity and per-user installation behavior.

#define MyAppName ""
#define MyAppVersion "5.1.0"
#define MyAppPublisher "Fynvor Industries"
#define MyAppExe "ASTRO.exe"

[Setup]
AppId={{4B18AB8D-A8AE-4D5D-9847-8C27C0AB5E04}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName={localappdata}\ASTRO
DefaultGroupName=ASTRO
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64

OutputDir=installer-out
OutputBaseFilename=ASTRO-Setup

; ASTRO visual branding
SetupIconFile=installer-assets\app-icon.ico
UninstallDisplayIcon={app}\{#MyAppExe}
WizardStyle=modern
WizardImageFile=installer-assets\wizard-banner.bmp
WizardSmallImageFile=installer-assets\wizard-logo.bmp

; Installer polish
Compression=lzma2
SolidCompression=yes
LZMAUseSeparateProcess=yes
DisableWelcomePage=no
DisableDirPage=no
CloseApplications=yes
RestartApplications=no
SetupLogging=yes

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Shortcuts:"; Flags: unchecked

[Files]
Source: "ASTRO\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
Name: "{autoprograms}\ASTRO"; Filename: "{app}\{#MyAppExe}"
Name: "{autodesktop}\ASTRO"; Filename: "{app}\{#MyAppExe}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#MyAppExe}"; Description: "Launch ASTRO"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; Removes app files, but does not touch user data in %APPDATA%.
Type: filesandordirs; Name: "{app}"
