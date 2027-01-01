; Built by .github/workflows/windows-installer.yml, which puts the launcher and Java in build\installer first.
#ifndef AppVersion
  #error Pass the version with /DAppVersion=1.2.3
#endif
#define Java "{app}\runtime\bin\java.exe"
#define Javaw "{app}\runtime\bin\javaw.exe"
; Quotes are doubled again because this is used inside quoted parameters
#define Classpath "-cp """"{app}\lib\*"""""

[Setup]
AppId=osrs-mcp
AppName=OSRS MCP
AppVersion={#AppVersion}
AppPublisher=OSRS MCP contributors
AppPublisherURL=https://github.com/jdawsondev/osrs-mcp
DefaultDirName={localappdata}\Programs\OSRS MCP
DisableDirPage=yes
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
LicenseFile=..\LICENSE
SetupIconFile=osrs-mcp.ico
UninstallDisplayIcon={app}\osrs-mcp.ico
WizardStyle=modern
Compression=lzma2
SolidCompression=yes
RestartApplications=no
OutputDir=..\build
OutputBaseFilename=OSRS-MCP-Setup

[Messages]
FinishedLabel=To finish:%n%n1. Fully quit Claude (from the system tray) or Codex, then reopen it.%n%n2. Start "RuneLite with OSRS MCP" and log in. For a Jagex account, use the Jagex Accounts button in RuneLite's sidebar.%n%n3. In RuneLite's OSRS MCP settings, turn on OSRS Wiki lookups, and Group member lookups for ironman groups.%n%n4. Open your bank once.

[Tasks]
Name: desktopicon; Description: "Create a desktop shortcut"
Name: desktop; Description: "Claude Desktop"; GroupDescription: "Connect to your account:"
Name: code; Description: "Claude Code"; GroupDescription: "Connect to your account:"
Name: codex; Description: "Codex"; GroupDescription: "Connect to your account:"

[InstallDelete]
Type: filesandordirs; Name: "{app}\runtime"
Type: filesandordirs; Name: "{app}\lib"

[Files]
Source: "..\build\installer\lib\*"; DestDir: "{app}\lib"; Flags: ignoreversion
Source: "..\build\installer\runtime\*"; DestDir: "{app}\runtime"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "..\LICENSE"; DestDir: "{app}"; DestName: "LICENSE.txt"
Source: "LICENSE-gson.txt"; DestDir: "{app}"
; The annotations that Gson needs have the same licence, Apache 2.0
Source: "LICENSE-gson.txt"; DestDir: "{app}"; DestName: "LICENSE-error-prone.txt"
Source: "osrs-mcp.ico"; DestDir: "{app}"

[Icons]
Name: "{userprograms}\OSRS MCP\RuneLite with OSRS MCP"; Filename: "{#Javaw}"; Parameters: "{#Classpath} com.osrsmcp.installer.Launcher"; WorkingDir: "{app}"; IconFilename: "{app}\osrs-mcp.ico"
Name: "{userprograms}\OSRS MCP\Connect Claude and Codex"; Filename: "{#Javaw}"; Parameters: "{#Classpath} com.osrsmcp.installer.Connector connect --show desktop code codex"; WorkingDir: "{app}"; IconFilename: "{app}\osrs-mcp.ico"
Name: "{userdesktop}\RuneLite with OSRS MCP"; Filename: "{#Javaw}"; Parameters: "{#Classpath} com.osrsmcp.installer.Launcher"; WorkingDir: "{app}"; IconFilename: "{app}\osrs-mcp.ico"; Tasks: desktopicon

[Run]
Filename: "{#Java}"; Parameters: "{#Classpath} com.osrsmcp.installer.Connector connect {code:ConnectorOptions}"; StatusMsg: "Connecting Claude and Codex..."; Flags: runhidden; Tasks: desktop code codex
Filename: "{#Javaw}"; Parameters: "{#Classpath} com.osrsmcp.installer.Launcher"; WorkingDir: "{app}"; Description: "Start RuneLite with OSRS MCP"; Flags: postinstall nowait skipifsilent
; After "Update now" in the launcher, which installs without the wizard
Filename: "{#Javaw}"; Parameters: "{#Classpath} com.osrsmcp.installer.Launcher"; WorkingDir: "{app}"; Flags: nowait; Check: StartRuneLite

[UninstallRun]
Filename: "{#Java}"; Parameters: "{#Classpath} com.osrsmcp.installer.Connector disconnect desktop code codex"; Flags: runhidden; RunOnceId: "Disconnect"

[UninstallDelete]
Type: filesandordirs; Name: "{app}\libraries"
Type: filesandordirs; Name: "{app}\update"

[Code]
function HasRuneLite(Root: Integer): Boolean;
var
  Folder: String;
begin
  Result := RegQueryStringValue(Root, 'Software\Microsoft\Windows\CurrentVersion\Uninstall\RuneLite Launcher_is1',
    'InstallLocation', Folder) and FileExists(AddBackslash(Folder) + 'RuneLite.exe');
end;

function InitializeSetup(): Boolean;
begin
  Result := HasRuneLite(HKCU) or HasRuneLite(HKLM32) or HasRuneLite(HKLM64)
    or FileExists(ExpandConstant('{localappdata}\RuneLite\RuneLite.exe'));
  if not Result then
    SuppressibleMsgBox('RuneLite is not installed.' + #13#10 + #13#10
      + 'Install it from https://runelite.net, then run this again. Nothing has been changed.', mbCriticalError, MB_OK, IDOK);
end;

function StartRuneLite(): Boolean;
begin
  Result := WizardSilent and (ExpandConstant('{param:startrunelite|0}') = '1');
end;

{ Only shows the summary window when someone is there to close it. }
function ConnectorOptions(Param: String): String;
begin
  Result := '';
  if not WizardSilent then
    Result := '--show';
  if WizardIsTaskSelected('desktop') then
    Result := Result + ' desktop';
  if WizardIsTaskSelected('code') then
    Result := Result + ' code';
  if WizardIsTaskSelected('codex') then
    Result := Result + ' codex';
end;
