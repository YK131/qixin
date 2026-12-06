#include "globals.hlsli"
#include "ShaderInterop_Postprocess.h"
#include "stochasticSSRHF.hlsli"
#include <NRD.hlsli>

PUSHCONSTANT(postprocess, PostProcess);

Texture2D<float4> reflectionRadiance : register(t0);
Texture2D<float> reflectionHitLength : register(t1);
RWTexture2D<float4> nrdSpecular : register(u0);
RWTexture2D<float4> nrdNormal : register(u1);
RWTexture2D<float> nrdViewZ : register(u2);
RWTexture2D<float2> nrdMotion : register(u3);

[numthreads(8, 8, 1)]
void main(uint2 pixel : SV_DispatchThreadID)
{
    if (any(pixel >= postprocess.resolution))
        return;
    const float2 uv = (pixel + 0.5) * postprocess.resolution_rcp;
    const float depth = texture_depth.SampleLevel(sampler_point_clamp, uv, 0);
    const float3 normalRoughness = texture_normal_roughness[pixel].rgb;
    const float roughness = normalRoughness.b;
    const bool valid = NeedReflection(roughness, depth, rtreflection_roughness_cutoff);
    const float3 world = valid ? reconstruct_position(uv, depth) : 0;
    const float viewZ = valid ? abs(mul(float4(world, 1), GetCamera().view).z) : 65504;
    const float hit = reflectionHitLength[pixel];
    const float normHit = REBLUR_FrontEnd_GetNormHitDist(hit > 0 && isfinite(hit) ? hit : rtreflection_range,
        viewZ, float3(3.0, 0.1, 20.0), roughness);
    nrdSpecular[pixel] = REBLUR_FrontEnd_PackRadianceAndNormHitDist(valid ? reflectionRadiance[pixel].rgb : 0, normHit, true);
    nrdNormal[pixel] = NRD_FrontEnd_PackNormalAndRoughness(decode_normal(normalRoughness.rg), roughness, 0);
    nrdViewZ[pixel] = viewZ;
    nrdMotion[pixel] = texture_velocity[pixel];
}
