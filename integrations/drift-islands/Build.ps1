
param([string]$Engine='D:\APPS\WK\WickedEngine-0.72.139',[string]$Library,[switch]$DebugLink,[switch]$RebuildNvidiaShaders)
$ErrorActionPreference='Stop'
$base=$PSScriptRoot
$vcvars='D:\APPS\C++\VC\Auxiliary\Build\vcvars64.bat'
if (!(Test-Path $vcvars)) {
 $finder=Join-Path ([Environment]::GetEnvironmentVariable('ProgramFiles(x86)')) 'Microsoft Visual Studio\Installer\vswhere.exe'
 $vsroot=& $finder -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
 $vcvars=Join-Path $vsroot 'VC\Auxiliary\Build\vcvars64.bat'
}
if (!$Library) {
 $Library=Join-Path $base 'build\engine-release\WickedEngine_Windows.lib'
 if (!(Test-Path -LiteralPath $Library)) {$Library=Join-Path $Engine 'BUILD\x64\Release\WickedEngine_Windows.lib'}
}
$Library=(Resolve-Path -LiteralPath $Library).Path
$null=New-Item -ItemType Directory -Force "$base\out","$base\build"
$runtime=if($DebugLink){'/MDd /D_DEBUG'}else{'/MT /DNDEBUG'}
if ($RebuildNvidiaShaders) { & "$base\tools\Build-NvidiaShaders.ps1" -Engine $Engine }
$rendererSource = & "$base\tools\Prepare-NvidiaRenderer.ps1" -Engine $Engine
$dx12Source = & "$base\tools\Prepare-NvidiaDx12.ps1" -Engine $Engine
$dx12Object = Join-Path $base 'build\DriftDx12.obj'
$nrd = (Resolve-Path -LiteralPath (Join-Path $base '..\NRD-master\NRD-master')).Path
$ks = Join-Path $base 'build\nvidia-sdk\KickstartRT'
$ksBin = Join-Path $base 'build\nvidia-sdk\KickstartRT-ninja'
$nri = (Resolve-Path -LiteralPath (Join-Path $base 'build\nvidia-sdk\NRI')).Path
$rendererObject = Join-Path $base 'build\DriftRenderer.obj'
$script=Join-Path $base 'build\game.bat'
$stagedExe=Join-Path $base 'build\DriftIslandsWicked.exe'
[IO.File]::WriteAllLines($script,@(
 '@echo off',
 'set VSCMD_SKIP_SENDTELEMETRY=1',
 ('call "'+$vcvars+'"'),
 'if errorlevel 1 exit /b %errorlevel%',
 ('cl /nologo /std:c++17 /utf-8 /EHsc /O2 /bigobj /DNOMINMAX /D_HAS_EXCEPTIONS=0 /DWIN32 '+$runtime+' /I"'+$Engine+'\WickedEngine" /Fo"'+$base+'\build\Drift.obj" /c "'+$base+'\src\Game.cpp"'),
 'if errorlevel 1 exit /b %errorlevel%',
 ('cl /nologo /std:c++17 /utf-8 /EHsc /O2 /bigobj /DNOMINMAX /D_HAS_EXCEPTIONS=0 /DWIN32 '+$runtime+' /I"'+$Engine+'\WickedEngine" /I"'+$base+'\src\nvidia" /I"'+$nrd+'\Include" /I"'+$nrd+'\Integration" /I"'+$nri+'\Include" /I"'+$ks+'\include" /Fo"'+$rendererObject+'" /c "'+$rendererSource+'"'),
 'if errorlevel 1 exit /b %errorlevel%',
 ('cl /nologo /std:c++17 /utf-8 /EHsc /O2 /bigobj /DNOMINMAX /DUNICODE /D_UNICODE /D_HAS_EXCEPTIONS=0 /DWIN32 '+$runtime+' /I"'+$Engine+'\WickedEngine" /I"'+$base+'\src\nvidia" /Fo"'+$dx12Object+'" /c "'+$dx12Source+'"'),
 'if errorlevel 1 exit /b %errorlevel%',
 ('link /nologo /SUBSYSTEM:WINDOWS /OUT:"'+$stagedExe+'" "'+$base+'\build\Drift.obj" "'+$rendererObject+'" "'+$dx12Object+'" "'+$nrd+'\_Bin\NRD.lib" "'+$nrd+'\_Bin\NRI.lib" "'+$ksBin+'\KickstartRT_D3D12.lib" "'+$Library+'" d3d12.lib dxgi.lib dxguid.lib user32.lib gdi32.lib shell32.lib shlwapi.lib ole32.lib windowscodecs.lib Xinput.lib winmm.lib wbemuuid.lib advapi32.lib comdlg32.lib rpcrt4.lib bcrypt.lib version.lib')
),[Text.Encoding]::Default)
& $env:ComSpec /d /c $script
if ($LASTEXITCODE) {throw "Wicked game build failed ($LASTEXITCODE)"}

foreach ($name in 'NRD.dll', 'NRI.dll') { Copy-Item -LiteralPath (Join-Path $nrd "_Bin\$name") -Destination (Join-Path $base "out\$name") -Force }
Copy-Item -LiteralPath (Join-Path $ksBin 'KickstartRT_D3D12.dll') -Destination (Join-Path $base 'out\KickstartRT_D3D12.dll') -Force
Copy-Item -LiteralPath $stagedExe -Destination (Join-Path $base 'out\DriftIslandsWicked.exe') -Force
