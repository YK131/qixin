namespace
{
thread_local struct NrdCameraState
{
    const CameraComponent* current = nullptr;
    const CameraComponent* previous = nullptr;
    void* command = nullptr;
} nrdCameraState;

class NrdReflectionPass
{
    static constexpr nrd::Identifier reflectionId = 1;
    nrd::Integration integration;
    Shader pack, unpack;
    Texture radiance, normal, depth, motion, denoised;
    uint32_t width = 0, height = 0;
    uint64_t previousFrame = ~0ull;
    bool initialized = false;

    bool Initialize(const DriftDx12Access& native, uint32_t newWidth, uint32_t newHeight)
    {
        if (initialized && width == newWidth && height == newHeight)
            return true;

        if (!pack.IsValid() && !LoadShader(ShaderStage::CS, pack, "nrdReflectionPackCS.cso", ShaderModel::SM_6_5))
            return false;
        if (!unpack.IsValid() && !LoadShader(ShaderStage::CS, unpack, "nrdReflectionUnpackCS.cso", ShaderModel::SM_6_5))
            return false;

        nrd::IntegrationCreationDesc setup{};
        std::memcpy(setup.name, "Drift reflections", sizeof("Drift reflections"));
        setup.resourceWidth = uint16_t(newWidth);
        setup.resourceHeight = uint16_t(newHeight);
        setup.queuedFrameNum = 3;
        const nrd::DenoiserDesc denoiser{reflectionId, nrd::Denoiser::REBLUR_SPECULAR};
        nrd::InstanceCreationDesc instance{};
        instance.denoisers = &denoiser;
        instance.denoisersNum = 1;
        ID3D12CommandQueue* queue = native.queue;
        const nri::QueueFamilyD3D12Desc family{&queue, 1, nri::QueueType::GRAPHICS};
        nri::DeviceCreationD3D12Desc nativeSetup{};
        nativeSetup.d3d12Device = native.device;
        nativeSetup.queueFamilies = &family;
        nativeSetup.queueFamilyNum = 1;
        nativeSetup.disableD3D12EnhancedBarriers = true;
        if (integration.RecreateD3D12(setup, instance, nativeSetup) != nrd::Result::SUCCESS)
            return false;

        nrd::ReblurSettings quality{};
        quality.enableAntiFirefly = true;
        quality.specularPrepassBlurRadius = 24.0f;
        if (integration.SetDenoiserSettings(reflectionId, &quality) != nrd::Result::SUCCESS)
            return false;

        TextureDesc desc{};
        desc.width = newWidth;
        desc.height = newHeight;
        desc.bind_flags = BindFlag::SHADER_RESOURCE | BindFlag::UNORDERED_ACCESS;
        desc.layout = ResourceState::SHADER_RESOURCE_COMPUTE;
        const nrd::LibraryDesc* library = nrd::GetLibraryDesc();
        if (library->normalEncoding != nrd::NormalEncoding::R10_G10_B10_A2_UNORM)
            return false;

        desc.format = Format::R16G16B16A16_FLOAT;
        initialized = device->CreateTexture(&desc, nullptr, &radiance) && device->CreateTexture(&desc, nullptr, &denoised);
        desc.format = Format::R10G10B10A2_UNORM;
        initialized = initialized && device->CreateTexture(&desc, nullptr, &normal);
        desc.format = Format::R32_FLOAT;
        initialized = initialized && device->CreateTexture(&desc, nullptr, &depth);
        desc.format = Format::R16G16_FLOAT;
        initialized = initialized && device->CreateTexture(&desc, nullptr, &motion);
        width = newWidth;
        height = newHeight;
        previousFrame = ~0ull;
        return initialized;
    }

    nrd::CommonSettings Settings(uint64_t frame) const
    {
        nrd::CommonSettings settings{};
        const auto setCamera = [this](const CameraComponent& cam, float* projection, float* view, float* jitter) {
            XMFLOAT4X4 unjittered;
            XMStoreFloat4x4(&unjittered, cam.GetProjection() * XMMatrixTranslation(-cam.jitter.x, -cam.jitter.y, 0));
            std::memcpy(projection, &unjittered, sizeof(unjittered));
            std::memcpy(view, &cam.View, sizeof(cam.View));
            jitter[0] = std::clamp(-cam.jitter.x * width * 0.5f, -0.5f, 0.5f);
            jitter[1] = std::clamp(cam.jitter.y * height * 0.5f, -0.5f, 0.5f);
        };
        setCamera(*nrdCameraState.current, settings.viewToClipMatrix, settings.worldToViewMatrix, settings.cameraJitter);
        setCamera(*nrdCameraState.previous, settings.viewToClipMatrixPrev, settings.worldToViewMatrixPrev, settings.cameraJitterPrev);
        settings.resourceSize[0] = settings.resourceSizePrev[0] = settings.rectSize[0] = settings.rectSizePrev[0] = uint16_t(width);
        settings.resourceSize[1] = settings.resourceSizePrev[1] = settings.rectSize[1] = settings.rectSizePrev[1] = uint16_t(height);
        settings.denoisingRange = 4096;
        settings.frameIndex = uint32_t(frame);
        if (frame == 0 || previousFrame == ~0ull || previousFrame + 1 != frame)
            settings.accumulationMode = nrd::AccumulationMode::CLEAR_AND_RESTART;
        return settings;
    }

public:
    std::atomic_uint64_t frames{0};

    bool Render(const RTReflectionResources& res, const PostProcess& constants, const Texture& output, CommandList cmd)
    {
        if (res.quality != PostProcessQuality::High || nrdCameraState.command != cmd.internal_state ||
            constants.resolution.x != output.desc.width || constants.resolution.y != output.desc.height)
            return false;
        const DriftDx12Access native = DriftDx12Access::Begin(cmd);
        if (!native.commands || !Initialize(native, output.desc.width, output.desc.height))
            return false;

        integration.NewFrame();
        if (integration.SetCommonSettings(Settings(res.frame)) != nrd::Result::SUCCESS)
            return false;

        device->EventBegin("NRD REBLUR specular", cmd);
        const GPUResource* inputs[] = {&res.texture_rayIndirectSpecular, &res.texture_rayLengths};
        const GPUResource* packed[] = {&radiance, &normal, &depth, &motion};
        GPUBarrier toWrite[] = {
            GPUBarrier::Image(&radiance, radiance.desc.layout, ResourceState::UNORDERED_ACCESS),
            GPUBarrier::Image(&normal, normal.desc.layout, ResourceState::UNORDERED_ACCESS),
            GPUBarrier::Image(&depth, depth.desc.layout, ResourceState::UNORDERED_ACCESS),
            GPUBarrier::Image(&motion, motion.desc.layout, ResourceState::UNORDERED_ACCESS),
        };
        device->Barrier(toWrite, arraysize(toWrite), cmd);
        device->BindComputeShader(&pack, cmd);
        device->BindResources(inputs, 0, arraysize(inputs), cmd);
        device->BindUAVs(packed, 0, arraysize(packed), cmd);
        device->PushConstants(&constants, sizeof(constants), cmd);
        device->Dispatch((width + 7) / 8, (height + 7) / 8, 1, cmd);

        GPUBarrier toRead[] = {
            GPUBarrier::Image(&radiance, ResourceState::UNORDERED_ACCESS, radiance.desc.layout),
            GPUBarrier::Image(&normal, ResourceState::UNORDERED_ACCESS, normal.desc.layout),
            GPUBarrier::Image(&depth, ResourceState::UNORDERED_ACCESS, depth.desc.layout),
            GPUBarrier::Image(&motion, ResourceState::UNORDERED_ACCESS, motion.desc.layout),
        };
        device->Barrier(toRead, arraysize(toRead), cmd);

        nrd::ResourceSnapshot resources;
        resources.restoreInitialState = true;
        const auto bind = [&resources](nrd::ResourceType slot, const Texture& tex) {
            nrd::Resource resource{};
            resource.d3d12 = {DriftDx12Access::Resource(tex), 0};
            resource.state = {nri::AccessBits::SHADER_RESOURCE, nri::Layout::SHADER_RESOURCE, nri::StageBits::COMPUTE_SHADER};
            resources.SetResource(slot, resource);
        };
        bind(nrd::ResourceType::IN_SPEC_RADIANCE_HITDIST, radiance);
        bind(nrd::ResourceType::IN_NORMAL_ROUGHNESS, normal);
        bind(nrd::ResourceType::IN_VIEWZ, depth);
        bind(nrd::ResourceType::IN_MV, motion);
        bind(nrd::ResourceType::OUT_SPEC_RADIANCE_HITDIST, denoised);
        const nri::CommandBufferD3D12Desc nrdCommands{native.commands, nullptr};
        integration.DenoiseD3D12(&reflectionId, 1, nrdCommands, resources);
        DriftDx12Access::Restore(cmd);

        const GPUBarrier clearDone = GPUBarrier::Memory(&output);
        device->Barrier(&clearDone, 1, cmd);
        device->BindComputeShader(&unpack, cmd);
        device->BindResource(&denoised, 0, cmd);
        device->BindUAV(&output, 0, cmd);
        device->PushConstants(&constants, sizeof(constants), cmd);
        device->Dispatch((width + 7) / 8, (height + 7) / 8, 1, cmd);
        const GPUBarrier ready = GPUBarrier::Image(&output, ResourceState::UNORDERED_ACCESS, output.desc.layout);
        device->Barrier(&ready, 1, cmd);
        device->EventEnd(cmd);
        previousFrame = res.frame;
        frames.fetch_add(1, std::memory_order_relaxed);
        return true;
    }

    void Shutdown()
    {
        integration.Destroy();
        initialized = false;
    }
};

NrdReflectionPass nrdReflection;
}

uint64_t DriftNrdFrameCount()
{
    return nrdReflection.frames.load(std::memory_order_relaxed);
}
void DriftShutdownNrd()
{
    nrdReflection.Shutdown();
}
