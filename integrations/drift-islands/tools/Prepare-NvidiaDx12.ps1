param([Parameter(Mandatory)][string]$Engine)
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$staging = Join-Path $project 'build\nvidia-shaders'
$null = New-Item -ItemType Directory -Force $staging
$engineSource = Join-Path $Engine 'WickedEngine'
$header = [IO.File]::ReadAllText((Join-Path $engineSource 'wiGraphicsDevice_DX12.h'))
$needle = 'class GraphicsDevice_DX12 final : public GraphicsDevice'
if (!$header.Contains($needle)) { throw 'The Wicked DX12 class declaration changed.' }
$header = [regex]::Replace($header, '(class GraphicsDevice_DX12 final : public GraphicsDevice\s*\{)', "`$1`n    friend struct DriftDx12Access;")
[IO.File]::WriteAllText((Join-Path $staging 'wiGraphicsDevice_DX12.h'), $header)
$cpp = [IO.File]::ReadAllText((Join-Path $engineSource 'wiGraphicsDevice_DX12.cpp'))
$needle = '#endif // WICKEDENGINE_BUILD_DX12'
if ([regex]::Matches($cpp, [regex]::Escape($needle)).Count -ne 1) { throw 'The Wicked DX12 source structure changed.' }
$cpp = $cpp.Replace($needle, "#include `"DriftDx12Access.inl`"`n`n$needle")
$output = Join-Path $staging 'wiGraphicsDevice_DX12.cpp'
[IO.File]::WriteAllText($output, $cpp)
Write-Output $output
