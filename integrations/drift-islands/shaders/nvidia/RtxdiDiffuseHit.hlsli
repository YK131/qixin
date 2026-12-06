#include <Rtxdi/DI/Reservoir.hlsli>
#include <Rtxdi/Utils/RandomSamplerState.hlsli>

bool IsLocalDiffuseLight(ShaderEntity light)
{
    const uint type = light.GetType();
    return type == ENTITY_TYPE_POINTLIGHT || type == ENTITY_TYPE_RECTLIGHT || type == ENTITY_TYPE_SPOTLIGHT;
}

float DiffuseLightTarget(ShaderEntity light, Surface surface)
{
    const float3 offset = light.position - surface.P;
    const float distanceSquared = dot(offset, offset);
    const float cosine = saturate(dot(surface.N, offset) * rsqrt(max(distanceSquared, 0.0001)));
    const float rangeFalloff = saturate(1.0 - distanceSquared * light.GetRange2Rcp());
    const float luminance = dot(float3(light.GetColor().rgb), float3(0.2126, 0.7152, 0.0722));
    return max(luminance, 0) * max(cosine, 0.05) *
        max(rangeFalloff * rangeFalloff, 0.005) / max(distanceSquared, 0.25);
}

#if SHARC_QUERY
struct DiffuseLightHistory
{
    float3 position;
    float3 normal;
    uint lightData;
    float inversePdf;
    uint frame;
    uint lightKey;
};

RWStructuredBuffer<DiffuseLightHistory> diffuseLightsPrevious : register(u4);
RWStructuredBuffer<DiffuseLightHistory> diffuseLightsCurrent : register(u5);
RWByteAddressBuffer diffuseReuseCounters : register(u6);

uint DiffuseHistoryIndex(uint2 pixel)
{
    return pixel.y * postprocess.resolution.x + pixel.x;
}

uint DiffuseLightKey(ShaderEntity light)
{
    uint3 position = asuint(light.position);
    return RTXDI_JenkinsHash(position.x ^ RTXDI_JenkinsHash(position.y) ^ position.z ^ light.GetType() ^ light.layerMask);
}

bool ReuseDiffuseLight(int2 pixel, Surface surface, uint frame, inout RTXDI_RandomSamplerState random, inout RTXDI_DIReservoir combined)
{
    if (any(pixel < 0) || any(pixel >= int2(postprocess.resolution)))
        return false;

    const DiffuseLightHistory history = diffuseLightsPrevious[DiffuseHistoryIndex(pixel)];
    const float3 delta = history.position - surface.P;
    if (history.frame != frame || history.lightData == 0 || dot(delta, delta) > 0.36 ||
        dot(history.normal, surface.facenormal) < 0.9 || abs(dot(delta, surface.facenormal)) > 0.12)
        return false;
    RTXDI_DIReservoir previous = RTXDI_EmptyDIReservoir();
    previous.lightData = history.lightData;
    const uint index = RTXDI_GetDIReservoirLightIndex(previous);
    const uint first = lights().first_item();
    if (index < first || index >= first + lights().item_count())
        return false;

    const ShaderEntity light = load_entity(index);
    if (!IsLocalDiffuseLight(light) || light.IsStaticLight() ||
        (light.layerMask & surface.material.layerMask) == 0 || DiffuseLightKey(light) != history.lightKey)
        return false;

    previous.M = 1;
    previous.weightSum = history.inversePdf;
    RTXDI_CombineDIReservoirs(combined, previous, RTXDI_GetNextRandom(random), DiffuseLightTarget(light, surface));
    return true;
}

RTXDI_DIReservoir ResampleDiffuseLights(RTXDI_DIReservoir initial, Surface surface, uint2 pixel, uint frame, uint rayIndex,
    inout RTXDI_RandomSamplerState random)
{
    if (rayIndex == 0 && RTXDI_IsValidDIReservoir(initial))
    {
        DiffuseLightHistory current;
        current.position = surface.P;
        current.normal = surface.facenormal;
        current.lightData = initial.lightData;
        current.inversePdf = RTXDI_GetDIReservoirInvPdf(initial);
        current.frame = frame + 1;
        current.lightKey = DiffuseLightKey(load_entity(RTXDI_GetDIReservoirLightIndex(initial)));
        diffuseLightsCurrent[DiffuseHistoryIndex(pixel)] = current;
    }

    if (frame == 0)
        return initial;

    const uint scale = (uint)rtdiffuse_downscalefactor;
    const uint2 sampleOffset = floor(blue_noise(uint2(0, 0)).xy * scale);
    const uint2 fullPixel = pixel * scale + sampleOffset;
    const float2 uv = (fullPixel + 0.5) / float2(GetInternalResolution());
    const float2 previousUv = uv + texture_velocity[fullPixel];
    const int2 center = int2(floor(previousUv * postprocess.resolution));

    RTXDI_DIReservoir combined = RTXDI_EmptyDIReservoir();
    RTXDI_CombineDIReservoirs(combined, initial, RTXDI_GetNextRandom(random), initial.targetPdf);
    const bool reusedInTime = ReuseDiffuseLight(center, surface, frame, random, combined);

    // Fuse spatial reuse with reprojection using neighboring initial reservoirs.
    // Initial samples are stored separately to avoid counting feedback as new samples.
    const int direction = ((pixel.x ^ pixel.y ^ frame) & 1) ? 1 : -1;
    const bool reusedX = ReuseDiffuseLight(center + int2(2 * direction, 0), surface, frame, random, combined);
    const bool reusedY = ReuseDiffuseLight(center + int2(0, 2 * direction), surface, frame, random, combined);
    if (postprocess.params1.w != 0)
    {
        const uint temporal = WaveActiveCountBits(reusedInTime);
        const uint spatial = WaveActiveCountBits(reusedX) + WaveActiveCountBits(reusedY);
        if (WaveIsFirstLane())
        {
            if (temporal != 0)
                diffuseReuseCounters.InterlockedAdd(0, temporal);
            if (spatial != 0)
                diffuseReuseCounters.InterlockedAdd(4, spatial);
        }
    }
    RTXDI_FinalizeResampling(combined, 1.0, combined.M);
    return combined;
}
#endif

void SampleDiffuseHitLights(Surface surface, uint2 pixel, uint frame, uint rayIndex, inout Lighting lighting)
{
    RTXDI_DIReservoir reservoir = RTXDI_EmptyDIReservoir();
    RTXDI_RandomSamplerState random = RTXDI_InitRandomSampler(pixel, frame, rayIndex);
    const uint firstLight = lights().first_item();
    const uint lightCount = lights().item_count();
    for (uint i = 0; i < lightCount; ++i)
    {
        const uint index = firstLight + i;
        const ShaderEntity light = load_entity(index);
        if (light.IsStaticLight() || (light.layerMask & surface.material.layerMask) == 0)
            continue;
        if (light.GetType() == ENTITY_TYPE_DIRECTIONALLIGHT)
        {
            light_directional(light, surface, lighting);
            continue;
        }
        if (IsLocalDiffuseLight(light))
            RTXDI_StreamSample(reservoir, index, 0, RTXDI_GetNextRandom(random), DiffuseLightTarget(light, surface), 1.0);
    }

    if (!RTXDI_IsValidDIReservoir(reservoir))
        return;

    // This initial reservoir represents the sum over one deterministic sweep.
    RTXDI_FinalizeResampling(reservoir, 1.0, 1.0);
    reservoir.M = 1;
#if SHARC_QUERY
    reservoir = ResampleDiffuseLights(reservoir, surface, pixel, frame, rayIndex, random);
#endif
    const ShaderEntity light = load_entity(RTXDI_GetDIReservoirLightIndex(reservoir));
    Lighting sample;
    sample.create(0, 0, 0, 0);
    switch (light.GetType())
    {
    case ENTITY_TYPE_POINTLIGHT: light_point(light, surface, sample); break;
    case ENTITY_TYPE_RECTLIGHT: light_rect(light, surface, sample); break;
    case ENTITY_TYPE_SPOTLIGHT: light_spot(light, surface, sample); break;
    }
    const float inversePdf = RTXDI_GetDIReservoirInvPdf(reservoir);
    lighting.direct.diffuse += sample.direct.diffuse * inversePdf;
    lighting.direct.specular += sample.direct.specular * inversePdf;
}
