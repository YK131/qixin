#include "globals.hlsli"
#include "ShaderInterop_Postprocess.h"

PUSHCONSTANT(postprocess, PostProcess);

Texture2D<float4> tracedOcclusion : register(t0);
Texture2D<float4> worldNormals : register(t1);
RWTexture2D<float3> outputNormals : register(u0);
RWStructuredBuffer<uint> outputTiles : register(u1);

groupshared uint skyVisibility;

[numthreads(8, 4, 1)]
void main(uint2 pixel : SV_DispatchThreadID, uint2 group : SV_GroupID, uint lane : SV_GroupIndex)
{
    if (lane == 0)
        skyVisibility = 0;
    GroupMemoryBarrierWithGroupSync();

    if (all(pixel < postprocess.resolution))
    {
        const float4 normal = worldNormals[pixel];
        const float4 ao = tracedOcclusion[pixel];
        if (normal.w == 0 || ao.a < 0 || ao.x > 0.99)
            InterlockedOr(skyVisibility, 1u << lane);
        outputNormals[pixel] = normal.w > 0 ? saturate(normal.xyz * 0.5 + 0.5) : 0;
    }

    GroupMemoryBarrierWithGroupSync();
    if (lane == 0)
        outputTiles[group.y * ((postprocess.resolution.x + 7) / 8) + group.x] = skyVisibility;
}
