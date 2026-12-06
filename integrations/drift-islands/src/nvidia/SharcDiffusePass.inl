namespace
{
constexpr uint32_t sharcEntryCount = 1u << 18;
bool verifyDiffuseReservoirs = false;

struct SharcDiffusePass
{
    Shader update, resolve, query;
    GPUBuffer keys, accumulation, resolved;
    GPUBuffer lightHistory[2];
    GPUBuffer reuseCounters;
    uint64_t historyPixels = 0;
    bool attempted = false;
    std::atomic_uint64_t dispatchCount{0};

    bool Initialize()
    {
        if (attempted)
            return keys.IsValid() && accumulation.IsValid() && resolved.IsValid();
        attempted = true;
        if (device->GetShaderFormat() != ShaderFormat::HLSL6 ||
            !LoadShader(ShaderStage::CS, update, "sharcDiffuseUpdateCS.cso", ShaderModel::SM_6_5) ||
            !LoadShader(ShaderStage::CS, resolve, "sharcDiffuseResolveCS.cso", ShaderModel::SM_6_5) ||
            !LoadShader(ShaderStage::CS, query, "sharcDiffuseQueryCS.cso", ShaderModel::SM_6_5))
            return false;

        GPUBufferDesc desc;
        desc.bind_flags = BindFlag::UNORDERED_ACCESS;
        desc.misc_flags = ResourceMiscFlag::BUFFER_STRUCTURED;
        desc.stride = sizeof(uint32_t);
        desc.size = sharcEntryCount * desc.stride;
        if (!device->CreateBuffer(&desc, nullptr, &keys))
            return false;
        desc.stride = 16;
        desc.size = sharcEntryCount * desc.stride;
        return device->CreateBuffer(&desc, nullptr, &accumulation) &&
            device->CreateBuffer(&desc, nullptr, &resolved);
    }

    bool ResizeLightHistory(uint64_t pixels)
    {
        if (historyPixels == pixels)
            return true;
        GPUBufferDesc desc{};
        desc.bind_flags = BindFlag::UNORDERED_ACCESS;
        desc.misc_flags = ResourceMiscFlag::BUFFER_STRUCTURED;
        desc.stride = 40; // DiffuseLightHistory in RtxdiDiffuseHit.hlsli
        desc.size = pixels * desc.stride;
        if (!device->CreateBuffer(&desc, nullptr, &lightHistory[0]) ||
            !device->CreateBuffer(&desc, nullptr, &lightHistory[1]))
            return false;
        historyPixels = pixels;
        return true;
    }

    bool Render(const PostProcess& constants, const Texture& output, int frame, CommandList cmd)
    {
        if (!Initialize() || !ResizeLightHistory(uint64_t(constants.resolution.x) * constants.resolution.y))
            return false;

        device->EventBegin("RTXGI SHaRC diffuse cache", cmd);
        const GPUResource* cacheUavs[] = { &keys, &accumulation, &resolved };
        const GPUBarrier barriers[] = {
            GPUBarrier::Memory(&keys),
            GPUBarrier::Memory(&accumulation),
            GPUBarrier::Memory(&resolved),
        };
        if (frame == 0 || dispatchCount.load(std::memory_order_relaxed) == 0)
        {
            for (const GPUResource* resource : cacheUavs)
                device->ClearUAV(resource, 0, cmd);
        }
        device->Barrier(barriers, arraysize(barriers), cmd);

        device->BindComputeShader(&update, cmd);
        device->BindUAVs(cacheUavs, 1, arraysize(cacheUavs), cmd);
        device->PushConstants(&constants, sizeof(constants), cmd);
        device->Dispatch((constants.resolution.x + 31) / 32, (constants.resolution.y + 15) / 16, 1, cmd);
        device->Barrier(barriers, arraysize(barriers), cmd);

        device->BindComputeShader(&resolve, cmd);
        device->BindUAVs(cacheUavs, 1, arraysize(cacheUavs), cmd);
        device->PushConstants(&constants, sizeof(constants), cmd);
        device->Dispatch(sharcEntryCount / 128, 1, 1, cmd);
        device->Barrier(barriers, arraysize(barriers), cmd);

        const uint32_t current = uint32_t(frame) % 2;
        const GPUResource* histories[] = { &lightHistory[1 - current], &lightHistory[current] };
        const GPUBarrier historyBarrier[] = {
            GPUBarrier::Memory(histories[0]),
            GPUBarrier::Memory(histories[1]),
        };
        device->Barrier(historyBarrier, arraysize(historyBarrier), cmd);
        PostProcess queryConstants = constants;
        queryConstants.params1.w = 0;
        if (verifyDiffuseReservoirs)
        {
            if (!reuseCounters.IsValid())
            {
                GPUBufferDesc desc{};
                desc.size = 2 * sizeof(uint32_t);
                desc.bind_flags = BindFlag::UNORDERED_ACCESS;
                desc.misc_flags = ResourceMiscFlag::BUFFER_RAW;
                if (device->CreateBuffer(&desc, nullptr, &reuseCounters))
                    device->ClearUAV(&reuseCounters, 0, cmd);
            }
            if (reuseCounters.IsValid())
            {
                const GPUBarrier countersReady = GPUBarrier::Memory(&reuseCounters);
                device->Barrier(&countersReady, 1, cmd);
                device->BindUAV(&reuseCounters, 6, cmd);
                queryConstants.params1.w = 1;
            }
        }
        device->BindComputeShader(&query, cmd);
        device->BindUAVs(histories, 4, arraysize(histories), cmd);
        device->BindUAV(&output, 0, cmd);
        device->BindUAVs(cacheUavs, 1, arraysize(cacheUavs), cmd);
        device->PushConstants(&queryConstants, sizeof(queryConstants), cmd);
        device->Dispatch((constants.resolution.x + 7) / 8, (constants.resolution.y + 3) / 4, 1, cmd);
        device->EventEnd(cmd);
        dispatchCount.fetch_add(1, std::memory_order_relaxed);
        return true;
    }
};

SharcDiffusePass sharcDiffusePass;
}

uint64_t DriftSharcDispatchCount()
{
    return sharcDiffusePass.dispatchCount.load(std::memory_order_relaxed);
}

void DriftEnableRtxdiVerification()
{
    verifyDiffuseReservoirs = true;
}
XMUINT2 DriftRtxdiReuseCounts()
{
    if (!sharcDiffusePass.reuseCounters.IsValid())
        return {};
    GPUBuffer readback;
    GPUBufferDesc desc{};
    desc.usage = Usage::READBACK;
    desc.size = 2 * sizeof(uint32_t);
    if (!device->CreateBuffer(&desc, nullptr, &readback))
        return {};
    CommandList cmd = device->BeginCommandList();
    device->CopyBuffer(&readback, 0, &sharcDiffusePass.reuseCounters, 0, desc.size, cmd);
    device->SubmitCommandLists();
    device->WaitForGPU();
    XMUINT2 counts{};
    std::memcpy(&counts, readback.mapped_data, sizeof(counts));
    return counts;
}