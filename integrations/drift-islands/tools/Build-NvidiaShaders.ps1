param(
    [string]$Engine = 'D:\APPS\WK\WickedEngine-0.72.139',
    [string]$RtxdiInclude,
    [string]$Dxc,
    [string]$SharcInclude,
    [string]$NrdShaders
)
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
if (!$RtxdiInclude) { $RtxdiInclude = Join-Path $project 'build\nvidia-sdk\RTXDI\Libraries\Rtxdi\Include' }
if (!$Dxc) { $Dxc = Join-Path $project 'build\nvidia-sdk\dxc-2026-09\bin\x64\dxc.exe' }

$engineShaders = Join-Path $Engine 'WickedEngine\shaders'
$customShaders = Join-Path $project 'shaders\nvidia'
$staging = Join-Path $project 'build\nvidia-shaders'
$null = New-Item -ItemType Directory -Force $staging
$shader = Get-Content -LiteralPath (Join-Path $engineShaders 'rtdiffuseCS.hlsl') -Raw
$tracePass = '(?s)// Light sampling:\s*(.*?surface\.update\(\);\s*Lighting lighting;\s*lighting\.create\(0, 0, 0, 0\);)\s*\[loop\].*?(?=\s*lighting\.indirect\.specular)'
if ([regex]::Matches($shader, $tracePass).Count -ne 1) {
    throw 'The Wicked RTDiffuse light loop changed. Update the RTXDI shader integration for this engine version.'
}
$shader = $shader.Replace('PUSHCONSTANT(postprocess, PostProcess);', "PUSHCONSTANT(postprocess, PostProcess);`n#include `"RtxdiDiffuseHit.hlsli`"")
$shader = [regex]::Replace($shader, $tracePass, {
    param($match)
    return "// Light sampling:`n" + $match.Groups[1].Value + "`n`t`t`t`tSampleDiffuseHitLights(surface, DTid, (uint)rtdiffuse_frame, i, lighting);"
})

$inputShader = Join-Path $staging 'rtdiffuseCS.hlsl'
$compiledShader = Join-Path $staging 'rtdiffuseCS.cso'
[IO.File]::WriteAllText($inputShader, $shader)
& $Dxc -T cs_6_5 -E main -Wno-conversion -rootsig-define WICKED_ENGINE_DEFAULT_ROOTSIGNATURE -I $engineShaders -I $customShaders -I $RtxdiInclude -Fo $compiledShader $inputShader
if ($LASTEXITCODE) { throw "DXC failed to compile the RTXDI diffuse pass ($LASTEXITCODE)" }

$gameShader = Join-Path $project 'shaders\hlsl6\rtdiffuseCS.cso'
Copy-Item -LiteralPath $compiledShader -Destination $gameShader -Force

if (!$SharcInclude) { $SharcInclude = Join-Path $project 'build\nvidia-sdk\RTXGI\Libraries\Sharc\include' }
$cacheShader = $shader.Replace('PUSHCONSTANT(postprocess, PostProcess);',
    "#include `"SharcDiffuseCache.hlsli`"`nPUSHCONSTANT(postprocess, PostProcess);")
$cacheShader = $cacheShader.Replace('const float2 uv =', @"
#if SHARC_UPDATE
    const uint phase = (uint)rtdiffuse_frame % 16;
    DTid = DTid * 4 + uint2(phase % 4, phase / 4);
#endif
    if (any(DTid >= postprocess.resolution))
        return;
#if SHARC_QUERY
    diffuseLightsCurrent[DiffuseHistoryIndex(DTid)] = (DiffuseLightHistory)0;
#endif
    const float2 uv =
"@)
$cacheShader = $cacheShader.Replace('float2 jitterUV = (screenJitter + DTid.xy + 0.5f) * postprocess.resolution_rcp;',
    'float2 jitterUV = (jitterPixel + 0.5f) / float2(GetInternalResolution());')
$cacheShader = $cacheShader.Replace('surface.update();', @"
surface.update();
                const SharcParameters cache = GetDiffuseCache();
                SharcHitData hit;
                hit.positionWorld = surface.P;
                hit.normalWorld = surface.facenormal;
                const uint level = HashGridGetLevel(hit.positionWorld, cache.hashGridParameters);
                const float voxelSize = HashGridGetVoxelSize(level, cache.hashGridParameters);
                const bool cacheable = surface.roughness >= 0.65 && surface.hit_depth > voxelSize * 1.5;
#if SHARC_QUERY
                float3 cachedRadiance;
                if (cacheable && SharcGetCachedRadiance(cache, hit, cachedRadiance, false))
                {
                    payload.data.xyz += cachedRadiance;
                    continue;
                }
#endif
"@)
$cacheShader = $cacheShader.Replace('payload.data.xyz += color.rgb;', @"
#if SHARC_UPDATE
                if (cacheable)
                {
                    SharcState state;
                    SharcInit(state);
                    SharcUpdateHit(cache, state, hit, clamp(color.rgb, 0.0, 32.0), 0.0);
                }
#else
                payload.data.xyz += color.rgb;
#endif
"@)
$cacheShader = $cacheShader.Replace('output_rayIndirectDiffuse[DTid.xy] =', "#if !SHARC_UPDATE`noutput_rayIndirectDiffuse[DTid.xy] =")
$cacheShader = $cacheShader -replace '(?m)(output_rayIndirectDiffuse\[DTid\.xy\] = .*;)', "`$1`n#endif"
$cacheInput = Join-Path $staging 'sharcDiffuseCS.hlsl'
[IO.File]::WriteAllText($cacheInput, $cacheShader)
$compileArgs = @('-T','cs_6_5','-E','main','-Wno-conversion','-enable-16bit-types','-rootsig-define','WICKED_ENGINE_DEFAULT_ROOTSIGNATURE',
    '-I',$engineShaders,'-I',$customShaders,'-I',$RtxdiInclude,'-I',$SharcInclude)
foreach ($variant in 'Update','Query','Resolve') {
    $name = "sharcDiffuse${variant}CS"
    $destination = Join-Path $staging "$name.cso"
    if ($variant -eq 'Resolve') {
        & $Dxc @compileArgs -Fo $destination (Join-Path $customShaders "$name.hlsl")
    } else {
        & $Dxc @compileArgs -D ("SHARC_" + $variant.ToUpperInvariant() + "=1") -Fo $destination $cacheInput
    }
    if ($LASTEXITCODE) { throw "DXC failed to compile the SHaRC $variant pass ($LASTEXITCODE)" }
}
foreach ($variant in 'Update','Query','Resolve') {
    $name = "sharcDiffuse${variant}CS.cso"
    Copy-Item -LiteralPath (Join-Path $staging $name) -Destination (Join-Path $project "shaders\hlsl6\$name") -Force
}

if (!$NrdShaders) { $NrdShaders = Join-Path $project '..\NRD-master\NRD-master\Shaders' }
foreach ($variant in 'Pack','Unpack') {
    $name = "nrdReflection${variant}CS"
    $compiled = Join-Path $staging "$name.cso"
    & $Dxc -T cs_6_5 -E main -Wno-conversion -rootsig-define WICKED_ENGINE_DEFAULT_ROOTSIGNATURE -I $engineShaders -I $NrdShaders -Fo $compiled (Join-Path $customShaders "$name.hlsl")
    if ($LASTEXITCODE) { throw "DXC failed to compile the NRD $variant pass ($LASTEXITCODE)" }
    Copy-Item -LiteralPath $compiled -Destination (Join-Path $project "shaders\hlsl6\$name.cso") -Force
}
foreach ($variant in 'Prepare','Resolve') {
    $name = "kickstartAo${variant}CS"
    $compiled = Join-Path $staging "$name.cso"
    & $Dxc -T cs_6_5 -E main -Wno-conversion -rootsig-define WICKED_ENGINE_DEFAULT_ROOTSIGNATURE -I $engineShaders -Fo $compiled (Join-Path $customShaders "$name.hlsl")
    if ($LASTEXITCODE) { throw "DXC failed to compile the KickstartRT $variant pass ($LASTEXITCODE)" }
    Copy-Item -LiteralPath $compiled -Destination (Join-Path $project "shaders\hlsl6\$name.cso") -Force
}
# Only the opaque PBR material permutation uses this vegetation lighting option.
$objectStage = Join-Path $staging 'vegetation'
$null = New-Item -ItemType Directory -Force $objectStage
Copy-Item -LiteralPath (Join-Path $engineShaders 'objectPS.hlsl') -Destination $objectStage -Force
$objectSource = [IO.File]::ReadAllText((Join-Path $engineShaders 'objectHF.hlsli'))
$lightingCall = 'ApplyLighting(surface, lighting, color);'
if ([regex]::Matches($objectSource, [regex]::Escape($lightingCall)).Count -ne 1) {
    throw 'The Wicked forward material lighting call changed.'
}
$objectSource = $objectSource.Replace($lightingCall, @"
[branch]
    if (camera.texture_rtdiffuse_index >= 0 && material.userdata.x != 0)
    {
        // Dense foliage would otherwise lose most of its diffuse lighting when
        // the traced bounce and near-field AO both see adjoining leaf geometry.
        const float3 diffuseWeight = (1 - surface.F) * GetGIBoost();
        const float3 bounce = lighting.indirect.diffuse * surface.occlusion * diffuseWeight + surface.ssgi;
        const float skyVisibility = lerp(0.60, 1.0, saturate(surface.occlusion));
        const float3 sky = max(ambient, GetAmbientColor()) *
            (material.userdata.x * 0.01) * skyVisibility * diffuseWeight;
        surface.ssgi += max(0, sky - bounce);
    }
    $lightingCall
"@)
[IO.File]::WriteAllText((Join-Path $objectStage 'objectHF.hlsli'), $objectSource)
$vegetationObjectShader = Join-Path $objectStage 'objectPS.cso'
& $Dxc -T ps_6_0 -E main -Wno-conversion -rootsig-define WICKED_ENGINE_DEFAULT_ROOTSIGNATURE -I $engineShaders -Fo $vegetationObjectShader (Join-Path $objectStage 'objectPS.hlsl')
if ($LASTEXITCODE) { throw "DXC failed to compile opaque PBR shading ($LASTEXITCODE)" }
Copy-Item -LiteralPath $vegetationObjectShader -Destination (Join-Path $project 'shaders\hlsl6\objectPS.cso') -Force