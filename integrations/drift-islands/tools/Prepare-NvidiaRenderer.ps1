param([Parameter(Mandatory)][string]$Engine)
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$renderer = Get-Content -Raw -LiteralPath (Join-Path $Engine 'WickedEngine\wiRenderer.cpp')
$marker = 'void Postprocess_RTDiffuse('
$start = $renderer.IndexOf($marker, [StringComparison]::Ordinal)
if ($start -lt 0) { throw 'Could not locate Wicked RTDiffuse renderer.' }

$pass = $renderer.Substring($start)
$dispatch = '(?s)device->BindComputeShader\(&shaders\[CSTYPE_POSTPROCESS_RTDIFFUSE\], cmd\);.*?(?=\s*\{\s*GPUBarrier barriers\[\])'
if ([regex]::Matches($pass, $dispatch).Count -ne 1) { throw 'Wicked RTDiffuse dispatch changed.' }
$pass = [regex]::Replace($pass, $dispatch, {
    param($match)
    return "if (!sharcDiffusePass.Render(postprocess, res.texture_rayIndirectDiffuse, res.frame, cmd))`n`t`t{`n" +
        ($match.Value.TrimEnd() -replace '(?m)^', "`t") + "`n`t`t}"
})
$renderer = $renderer.Substring(0, $start) + "#include `"SharcDiffusePass.inl`"`n" + $pass
$nrdIncludes = @"
// Match the Windows SDK descriptor ABI used to build KickstartRT_D3D12.dll.
#include <d3d12.h>
#include "DriftDx12Access.h"
#include "NRD.h"
#include "NRI.h"
#include "Extensions/NRIDeviceCreation.h"
#include "Extensions/NRIHelper.h"
#include "Extensions/NRIWrapperD3D12.h"
#include "NRDIntegration.hpp"
#define KickstartRT_Graphics_API_D3D12
#include "KickstartRT.h"
"@
$renderer = $nrdIncludes + "`n" + $renderer
$cameraAnchor = "CameraCB cb = camera_cb_null;"
$cameraStart = $renderer.IndexOf('void BindCameraCB(', [StringComparison]::Ordinal)
$cameraBody = $renderer.IndexOf($cameraAnchor, $cameraStart, [StringComparison]::Ordinal)
if ($cameraStart -lt 0 -or $cameraBody -lt 0) { throw 'Wicked camera bindings changed.' }
$renderer = $renderer.Insert($cameraBody, "nrdCameraState = {&camera, &camera_previous, cmd.internal_state};`n`t")
$renderer = $renderer.Insert($cameraStart, "#include `"NrdReflectionPass.inl`"`n")
$reflectionStart = $renderer.IndexOf('void Postprocess_RTReflection(', [StringComparison]::Ordinal)
$reflectionResolve = $renderer.IndexOf('// Resolve pass:', $reflectionStart, [StringComparison]::Ordinal)
if ($reflectionStart -lt 0 -or $reflectionResolve -lt 0) { throw 'Wicked reflection resolve changed.' }
$renderer = $renderer.Insert($reflectionResolve, @"
if (nrdReflection.Render(res, postprocess, output, cmd))
    {
        res.frame++;
        wi::profiler::EndRange(profilerRange);
        device->EventEnd(cmd);
        return;
    }

"@)
$aoStart = $renderer.IndexOf('void Postprocess_RTAO(', [StringComparison]::Ordinal)
$aoEnd = $renderer.IndexOf('int temporal_output = res.frame % 2;', $aoStart, [StringComparison]::Ordinal)
if ($aoStart -lt 0 -or $aoEnd -lt 0) { throw 'Wicked RTAO tracing pass changed.' }
$ao = $renderer.Substring($aoStart, $aoEnd - $aoStart)
$aoDispatch = '(?s)(device->ClearUAV\(&output, 0, cmd\);\s*)(device->Dispatch\(.*?\);)'
if ([regex]::Matches($ao, $aoDispatch).Count -ne 1) { throw 'Wicked RTAO dispatch changed.' }
$ao = [regex]::Replace($ao, $aoDispatch, {
    param($match)
    return $match.Groups[1].Value + "if (!kickstartAo.Render(scene, res, postprocess, range, cmd))`n`t{`n" +
        "`t`tdevice->BindComputeShader(&shaders[CSTYPE_POSTPROCESS_RTAO], cmd);`n" +
        "`t`tdevice->BindUAVs(uavs, 0, arraysize(uavs), cmd);`n" +
        "`t`tdevice->PushConstants(&postprocess, sizeof(postprocess), cmd);`n`t`t" +
        $match.Groups[2].Value + "`n`t}"
})
$renderer = $renderer.Substring(0, $aoStart) + "#include `"KickstartAoPass.inl`"`n" + $ao + $renderer.Substring($aoEnd)
$out = Join-Path $project 'build\nvidia-shaders\wiRenderer.cpp'
$null = New-Item -ItemType Directory -Force (Split-Path -Parent $out)
[IO.File]::WriteAllText($out, $renderer)
Write-Output $out
