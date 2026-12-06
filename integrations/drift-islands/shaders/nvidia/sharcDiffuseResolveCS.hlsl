#include "globals.hlsli"
#include "ShaderInterop_Postprocess.h"
#include "SharcDiffuseCache.hlsli"

PUSHCONSTANT(postprocess, PostProcess);

[numthreads(128, 1, 1)]
void main(uint index : SV_DispatchThreadID)
{
    const SharcParameters cache = GetDiffuseCache();
    if (index >= cache.hashGridData.capacity)
        return;
    SharcResolveParameters settings = (SharcResolveParameters)0;
    settings.cameraPositionPrev = GetCamera().position;
    settings.accumulationFrameNum = 8;
    settings.staleFrameNumMax = 24;
    settings.frameIndex = (uint)rtdiffuse_frame;
    SharcResolveEntry(index, cache, settings);
}
