#define HASH_GRID_COMPACT 1
#define SHARC_SAMPLE_NUM_THRESHOLD 4
#include <SharcCommon.h>

RWStructuredBuffer<HashGridKey> sharcHashEntries : register(u1);
RWStructuredBuffer<SharcAccumulationData> sharcAccumulation : register(u2);
RWStructuredBuffer<SharcPackedData> sharcResolved : register(u3);

SharcParameters GetDiffuseCache()
{
    SharcParameters cache;
    uint stride;
    sharcHashEntries.GetDimensions(cache.hashGridData.capacity, stride);
    cache.hashGridData.hashEntriesBuffer = sharcHashEntries;
    cache.hashGridParameters.cameraPosition = GetCamera().position;
    cache.hashGridParameters.logarithmBase = SHARC_GRID_LOGARITHM_BASE;
    cache.hashGridParameters.sceneScale = 16.0;
    cache.hashGridParameters.levelBias = SHARC_GRID_LEVEL_BIAS;
    cache.radianceScale = 1024.0;
    cache.accumulationBuffer = sharcAccumulation;
    cache.resolvedBuffer = sharcResolved;
    return cache;
}
