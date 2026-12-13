[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$BuildTools,
    [Parameter(Mandatory)][string]$AndroidJar,
    [Parameter(Mandatory)][string]$Python,
    [Parameter(Mandatory)][string]$WorkDir,
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$Keystore,
    [Parameter(Mandatory)][string]$PasswordFile,
    [string]$SyncUrl = ''
)
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = $Jdk
$env:Path = (Join-Path $Jdk 'bin') + ';' + $env:Path
$app = Join-Path $PSScriptRoot 'app\src\main'
$job = New-Item -ItemType Directory -Path (Join-Path $WorkDir ('android-build-' + [guid]::NewGuid().ToString('N')))
$classes = New-Item -ItemType Directory -Path (Join-Path $job.FullName 'classes')
$dex = New-Item -ItemType Directory -Path (Join-Path $job.FullName 'dex')
$res = New-Item -ItemType Directory -Path (Join-Path $job.FullName 'res')
Get-ChildItem -LiteralPath (Join-Path $app 'res') -Directory | Copy-Item -Destination $res.FullName -Recurse
$generated = New-Item -ItemType Directory -Path (Join-Path $job.FullName 'generated')
if ($SyncUrl) {
    $uri = [uri]$SyncUrl
    if ($uri.Scheme -ne 'https' -or $uri.AbsolutePath -ne '/' -or $uri.Query -or $uri.Fragment -or $uri.UserInfo) {
        throw 'SyncUrl must be an HTTPS origin.'
    }
    $escaped = [Security.SecurityElement]::Escape($SyncUrl.TrimEnd('/'))
    [IO.File]::WriteAllText((Join-Path $res.FullName 'values\strings.xml'),
        "<resources><string name=`"sync_url`">$escaped</string></resources>")
}
function Invoke-Step([string]$File, [string[]]$Arguments) {
    & $File @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$([IO.Path]::GetFileName($File)) failed ($LASTEXITCODE)" }
}
$tool = Join-Path $BuildTools 'aapt2.exe'
$compiled = Join-Path $job.FullName 'resources.zip'
$unsigned = Join-Path $job.FullName 'unsigned.apk'
$aligned = Join-Path $job.FullName 'aligned.apk'
$classJar = Join-Path $job.FullName 'classes.jar'
Invoke-Step $tool @('compile','--dir',$res.FullName,'-o',$compiled)
Invoke-Step $tool @('link','-o',$unsigned,'-I',$AndroidJar,'-A',(Join-Path $app 'assets'),'--java',$generated.FullName,'--custom-package','cn.qixin.sync','--manifest',(Join-Path $app 'AndroidManifest.xml'),$compiled)
$java = @(Get-ChildItem -LiteralPath (Join-Path $app 'java'),$generated.FullName -Recurse -File -Filter '*.java' |
    Select-Object -ExpandProperty FullName)
Invoke-Step (Join-Path $Jdk 'bin\javac.exe') (@('-encoding','UTF-8','--release','8','-classpath',$AndroidJar,'-d',$classes.FullName) + $java)
Invoke-Step (Join-Path $Jdk 'bin\jar.exe') @('--create','--file',$classJar,'-C',$classes.FullName,'.')
Invoke-Step (Join-Path $BuildTools 'd8.bat') @('--release','--min-api','26','--lib',$AndroidJar,'--output',$dex.FullName,$classJar)
$assembled = Join-Path $job.FullName 'assembled.apk'
Invoke-Step $Python @((Join-Path $PSScriptRoot 'tools\assemble_apk.py'),$unsigned,(Join-Path $dex.FullName 'classes.dex'),$assembled)
Invoke-Step (Join-Path $BuildTools 'zipalign.exe') @('-P','16','-f','4',$assembled,$aligned)
if (-not (Test-Path -LiteralPath $Keystore)) {
    Invoke-Step (Join-Path $Jdk 'bin\keytool.exe') @('-genkeypair','-keystore',$Keystore,'-storetype','PKCS12',
        '-storepass:file',$PasswordFile,'-alias','qixin','-keyalg','RSA','-keysize','3072','-validity','10000',
        '-dname','CN=Qixin Preview')
}
Invoke-Step (Join-Path $BuildTools 'apksigner.bat') @('sign','--v4-signing-enabled','false','--ks',$Keystore,'--ks-key-alias','qixin',
    '--ks-pass',("file:" + $PasswordFile),'--out',$Apk,$aligned)
Invoke-Step (Join-Path $BuildTools 'apksigner.bat') @('verify','--verbose',$Apk)
Invoke-Step (Join-Path $BuildTools 'zipalign.exe') @('-c','-P','16','4',$Apk)
Invoke-Step $tool @('dump','badging',$Apk)
