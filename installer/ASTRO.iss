; Astro Launcher installer (Inno Setup 6). Built automatically by .github/workflows/release.yml on every release,
; or by hand:  ISCC installer\ASTRO.iss /DAppVersion=5.1.7 /DSourceDir=C:\path\to\dist\ASTRO
;
; Do not change these without reading RELEASING.md, or self-updating stops working:
;   PrivilegesRequired=lowest            -> per-user install, no admin prompt
;   DefaultDirName={localappdata}\ASTRO  -> a folder the updater is allowed to write to
;   AppId                                -> must never change (it is how Windows knows a new Setup is the same app)
;   The display name below is "Astro Launcher", but the exe and install folder keep the ASTRO name on
;   purpose: renaming them would break self-updates from older installs (the old launcher verifies
;   ASTRO.exe exists in its folder before applying an update).

#ifndef AppVersion
  #define AppVersion "5.1.0"
#endif
#ifndef SourceDir
  #define SourceDir "..\dist\ASTRO"
#endif
#define AppName "Astro Launcher"
#define AppExe  "ASTRO.exe"

[Setup]
AppId={{4B18AB8D-A8AE-4D5D-9847-8C27C0AB5E04}
AppName={#AppName}
AppVersion={#AppVersion}
AppVerName={#AppName} {#AppVersion}
AppPublisher=Fynvor Industries
VersionInfoVersion={#AppVersion}
VersionInfoCompany=Fynvor Industries
VersionInfoDescription=Astro Launcher Setup
VersionInfoProductName=Astro Launcher
DefaultDirName={localappdata}\ASTRO
DefaultGroupName=Astro Launcher
DisableDirPage=yes
DisableProgramGroupPage=yes
DisableReadyPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64
OutputDir=..\installer-out
OutputBaseFilename=AstroLauncher-Setup
SetupIconFile=..\src\main\resources\icons\app-icon.ico
UninstallDisplayIcon={app}\{#AppExe}
UninstallDisplayName={#AppName}
; Branded look: your violet flame, wordmark and character on the launcher's purple. Several sizes so it stays
; sharp at 100%, 125%, 150% and 200% display scaling.
WizardStyle=modern
WizardImageFile=wizard-164x314.bmp,wizard-192x386.bmp,wizard-246x459.bmp,wizard-328x628.bmp
WizardSmallImageFile=small-55x55.bmp,small-64x68.bmp,small-83x80.bmp,small-110x106.bmp
Compression=lzma2/max
SolidCompression=yes
CloseApplications=yes
RestartApplications=no
ShowLanguageDialog=no
SetupLogging=no

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Messages]
WelcomeLabel1=Welcome to Astro Launcher
WelcomeLabel2=Astro Launcher is a fast, good-looking Minecraft launcher.%n%nThis installs it for your account only, with no administrator rights. It keeps itself up to date, so you only ever need to run this once.%n%nClick Next to continue.
SelectTasksLabel2=Choose the shortcuts you would like.
FinishedHeadingLabel=You're all set
FinishedLabel=Astro Launcher has been installed on your computer. It will keep itself up to date from now on.

[Tasks]
Name: "desktopicon"; Description: "Create a &desktop shortcut"; GroupDescription: "Shortcuts:"

[Files]
; ignoreversion: always copy exactly what was shipped. No "onlyifdoesntexist".
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
Name: "{autoprograms}\Astro Launcher"; Filename: "{app}\{#AppExe}"
Name: "{autodesktop}\Astro Launcher"; Filename: "{app}\{#AppExe}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#AppExe}"; Description: "Launch Astro Launcher"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; Files added later by self-updates were not installed by Setup, so remove the whole install folder.
; Player data (accounts, settings, Minecraft files) lives in %APPDATA%\.astrolauncher and is not touched.
Type: filesandordirs; Name: "{app}"
