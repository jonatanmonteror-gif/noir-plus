; Instalador de Noir+ para Windows (Inno Setup 6.6 o posterior: tema oscuro)
; Se compila en GitHub con:  iscc /DAppVersion=2.0.x /DDisplayVersion=2.0.y /DSourceDir=<carpeta de la app> NoirPlus.iss

#ifndef AppVersion
  #define AppVersion "2.0.0"
#endif
#ifndef DisplayVersion
  #define DisplayVersion AppVersion
#endif
#ifndef SourceDir
  #define SourceDir "..\..\build\compose\binaries\main\app\NoirPlus"
#endif

[Setup]
AppId={{6F1D1C2E-8A43-4F6B-9A77-2C5E0B7D4E11}
AppName=Noir+
AppVersion={#AppVersion}
AppVerName=Noir+ {#DisplayVersion}
AppPublisher=Noir+
VersionInfoVersion={#AppVersion}
VersionInfoProductName=Noir+
DefaultDirName={localappdata}\NoirPlus
DefaultGroupName=Noir+
DisableProgramGroupPage=yes
DisableDirPage=yes
DisableReadyPage=yes
DisableWelcomePage=no
PrivilegesRequired=lowest
OutputDir=..\..\..
OutputBaseFilename=NoirPlus-Setup
SetupIconFile=..\icon.ico
UninstallDisplayIcon={app}\NoirPlus.exe
UninstallDisplayName=Noir+
Compression=lzma2/ultra64
SolidCompression=yes
CloseApplications=yes
RestartApplications=no
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
; Aspecto: oscuro como la app, sin líneas de separación
#if Ver >= EncodeVer(6,6,0)
WizardStyle=modern dark
#else
WizardStyle=modern
#endif
WizardSizePercent=110
WizardImageFile=panel-0.bmp,panel-1.bmp,panel-2.bmp,panel-3.bmp,panel-4.bmp
WizardSmallImageFile=logo-0.bmp,logo-1.bmp,logo-2.bmp,logo-3.bmp,logo-4.bmp
WizardImageStretch=yes
ShowLanguageDialog=no

[Languages]
Name: "es"; MessagesFile: "compiler:Languages\Spanish.isl"

[Messages]
es.WelcomeLabel1=Noir+ {#DisplayVersion}
es.WelcomeLabel2=Películas, series y canales en directo de tu lista, en la tele, el móvil y este PC.%n%nPulsa Instalar para empezar. Tarda unos segundos.
es.ButtonNext=&Instalar
es.FinishedHeadingLabel=Noir+ ya está listo
es.FinishedLabelNoIcons=Noir+ {#DisplayVersion} se ha instalado en este PC.
es.FinishedLabel=Noir+ {#DisplayVersion} se ha instalado. Tienes el acceso en el escritorio y en el menú Inicio.
es.ClickFinish=Pulsa Terminar para cerrar.
es.WizardInstalling=Instalando
es.InstallingLabel=Un momento, se está instalando Noir+…

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\Noir+"; Filename: "{app}\NoirPlus.exe"
Name: "{userdesktop}\Noir+"; Filename: "{app}\NoirPlus.exe"

[Run]
Filename: "{app}\NoirPlus.exe"; Description: "Abrir Noir+"; Flags: nowait postinstall

[UninstallDelete]
Type: filesandordirs; Name: "{app}"

[Code]
{ Antes de instalar: quita la versión antigua (instalador MSI), si está, para no tener dos Noir+ en el PC. }
procedure RemoveOldMsi();
var
  Keys: TArrayOfString;
  I, Code: Integer;
  Name, Uninst, Root: String;
begin
  Root := 'Software\Microsoft\Windows\CurrentVersion\Uninstall';
  if not RegGetSubkeyNames(HKCU, Root, Keys) then Exit;
  for I := 0 to GetArrayLength(Keys) - 1 do
  begin
    if RegQueryStringValue(HKCU, Root + '\' + Keys[I], 'DisplayName', Name) and (Name = 'NoirPlus') and
       RegQueryStringValue(HKCU, Root + '\' + Keys[I], 'UninstallString', Uninst) and (Pos('MsiExec', Uninst) > 0) then
      Exec('msiexec.exe', '/x ' + Keys[I] + ' /qn /norestart', '', SW_HIDE, ewWaitUntilTerminated, Code);
  end;
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  RemoveOldMsi();
  Result := '';
end;
