#include "globals.hlsli"
#include "ShaderInterop_Postprocess.h"
#include "stochasticSSRHF.hlsli"
#include <NRD.hlsli>

PUSHCONSTANT(postprocess, PostProcess);

Texture2D<float4> nrdSpecular : register(t0);
RWTexture2D<float4> reflection : register(u0);

[numthreads(8, 8, 1)]
void main(uint2 pixel : SV_DispatchThreadID)
{
    if (any(pixel >= postprocess.resolution))
        return;
    const float2 uv = (pixel + 0.5) * postprocess.resolution_rcp;
    const float depth = texture_depth.SampleLevel(sampler_point_clamp, uv, 0);
    const float roughness = texture_normal_roughness[pixel].b;
    reflection[pixel] = NeedReflection(roughness, depth, rtreflection_roughness_cutoff)
        ? float4(REBLUR_BackEnd_UnpackRadianceAndNormHitDist(nrdSpecular[pixel]).rgb, 1)
        : 0;
}
