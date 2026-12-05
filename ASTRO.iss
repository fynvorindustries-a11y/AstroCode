; Inno Setup script for ASTRO.   Open this file in Inno Setup (jrsoftware.org/isinfo.php) and press Compile.
;
; BEFORE compiling, put the app files next to this script in a folder called  ASTRO  that contains
; ASTRO.exe, app\ and runtime\ . Two easy ways to get that folder:
;   - run build-local.ps1 and copy  dist\ASTRO  here, or
;   - download ASTRO-<version>-win.zip from your AstroLauncher release and unzip it here (gives the ASTRO folder).
; The installer only wraps those files. The app updates ITSELF afterwards, so you do not need to rebuild this
; installer for every update - only when you want new people to start from a newer version.
;
; IMPORTANT (do not change these two lines or self-updating stops working):
;   PrivilegesRequired=lowest           -> per-user install, no admin prompt
;   DefaultDirName={localappdata}\ASTRO -> a folder under the user's profile that they can write to
;   (the updater refuses to touch Program Files)

#define MyAppName "ASTRO"
#define MyAppVersion "5.1.0"
#define MyAppPublisher "Fynvor Industries"
#define MyAppExe "ASTRO.exe"

[Setup]
; Never change AppId: it is how Windows knows a newer Setup is the same app (upgrade in place).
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
SetupIconFile=src\main\resources\icons\app-icon.ico
UninstallDisplayIcon={app}\{#MyAppExe}
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
CloseApplications=yes
RestartApplications=no

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Shortcuts:"

[Files]
; ignoreversion = always copy exactly what is in the folder. No "onlyifdoesntexist": a fresh Setup must be able to
; put every file back to the shipped state.
Source: "ASTRO\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
Name: "{autoprograms}\ASTRO"; Filename: "{app}\{#MyAppExe}"
Name: "{autodesktop}\ASTRO"; Filename: "{app}\{#MyAppExe}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#MyAppExe}"; Description: "Start ASTRO"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; Files added later by self-updates were not installed by Setup, so remove the whole install folder on uninstall.
; Player data (accounts, settings, Minecraft files) lives in %APPDATA%\.astrolauncher and is not touched.
Type: filesandordirs; Name: "{app}"
