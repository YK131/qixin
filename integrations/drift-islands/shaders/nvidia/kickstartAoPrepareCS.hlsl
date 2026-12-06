#define TEXTURE_SLOT_NONUNIFORM
#define RTAPI
#include "globals.hlsli"
#include "ShaderInterop_Postprocess.h"
#include "raytracingHF.hlsli"

PUSHCONSTANT(postprocess, PostProcess);

RWTexture2D<float4> worldPositions : register(u0);
RWTexture2D<float4> worldNormals : register(u1);

[numthreads(8, 8, 1)]
void main(uint2 pixel : SV_DispatchThreadID)
{
    if (any(pixel >= postprocess.resolution))
        return;
    const uint primitive = texture_primitiveID[pixel * 2];
    worldPositions[pixel] = 0;
    worldNormals[pixel] = 0;
    if (!primitive)
        return;

    const float2 uv = (pixel + 0.5) * postprocess.resolution_rcp;
    const RayDesc ray = CreateCameraRay((uv * 2 - 1) * float2(1, -1));
    PrimitiveID id;
    id.init();
    id.unpack(primitive);

    Surface surface;
    surface.init();
    if (!surface.load(id, ray.Origin, ray.Direction))
        return;
    worldPositions[pixel] = float4(surface.P, 1);
    worldNormals[pixel] = float4(surface.facenormal, 1);
}
