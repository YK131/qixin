namespace
{
namespace ks = KickstartRT;
namespace kdx = KickstartRT::D3D12;

class KickstartAoPass
{
    kdx::ExecuteContext* context = nullptr;
    Shader prepare, resolve;
    Texture positions, normals, traced;
    GPUBuffer vertices, indices;
    uint32_t vertexCount = 0, indexCount = 0;
    std::array<kdx::GPUTaskHandle, GraphicsDevice::GetBufferCount()> tasks{};
    bool attempted = false;
    bool registered = false;
    bool failed = false;

    bool UploadGeometry(const Scene& scene)
    {
        wi::vector<XMFLOAT3> worldVertices;
        wi::vector<uint32_t> worldIndices;
        for (size_t i = 0; i < scene.objects.GetCount(); ++i)
        {
            const ObjectComponent& object = scene.objects[i];
            if (!object.IsRenderable() || !(object.GetFilterMask() & FILTER_OPAQUE))
                continue;
            const auto* name = scene.names.GetComponent(scene.objects.GetEntity(i));
            if (name && name->name == "Naidan")
                continue;
            const auto* mesh = scene.meshes.GetComponent(object.meshID);
            if (!mesh || mesh->vertex_positions.empty() || i >= scene.matrix_objects.size())
                continue;
            uint32_t firstSubset, lastSubset;
            mesh->GetLODSubsetRange(0, firstSubset, lastSubset);
            const uint32_t base = uint32_t(worldVertices.size());
            const size_t before = worldIndices.size();
            for (uint32_t j = firstSubset; j < lastSubset; ++j)
            {
                const auto& subset = mesh->subsets[j];
                const auto* material = scene.materials.GetComponent(subset.materialID);
                if (!material || material->IsAlphaTestEnabled() || !(material->GetFilterMask() & FILTER_OPAQUE))
                    continue;
                for (uint32_t k = 0; k < subset.indexCount; ++k)
                    worldIndices.push_back(base + mesh->indices[subset.indexOffset + k]);
            }
            if (worldIndices.size() == before)
                continue;
            const XMMATRIX world = XMLoadFloat4x4(&scene.matrix_objects[i]);
            for (const XMFLOAT3& position : mesh->vertex_positions)
            {
                XMFLOAT3 worldPosition;
                XMStoreFloat3(&worldPosition, XMVector3TransformCoord(XMLoadFloat3(&position), world));
                worldVertices.push_back(worldPosition);
            }
        }
        if (worldIndices.empty())
            return false;
        vertexCount = uint32_t(worldVertices.size());
        indexCount = uint32_t(worldIndices.size());

        GPUBufferDesc desc{};
        desc.usage = Usage::UPLOAD;
        desc.bind_flags = BindFlag::SHADER_RESOURCE;
        desc.size = uint64_t(vertexCount) * sizeof(XMFLOAT3);
        if (!device->CreateBuffer(&desc, worldVertices.data(), &vertices))
            return false;
        desc.size = uint64_t(indexCount) * sizeof(uint32_t);
        return device->CreateBuffer(&desc, worldIndices.data(), &indices);
    }

    bool Initialize(const DriftDx12Access& native, const Scene& scene, XMUINT2 size)
    {
        if (!attempted)
        {
            attempted = true;
            kdx::Log::SetMinSeverity(kdx::Log::Severity::Warning);
            kdx::Log::SetCallback([](kdx::Log::Severity, const wchar_t* message, size_t length) {
                std::string diagnostic;
                wi::helper::StringConvert(std::wstring(message, length), diagnostic);
                wi::backlog::post("KickstartRT: " + diagnostic);
            });
            kdx::ExecuteContext_InitSettings settings{};
            settings.D3D12Device = native.device;
            settings.useShaderTableRaytracing = false;
            settings.supportedWorkingsets = GraphicsDevice::GetBufferCount() + 1;
            if (!LoadShader(ShaderStage::CS, prepare, "kickstartAoPrepareCS.cso", ShaderModel::SM_6_5) ||
                !LoadShader(ShaderStage::CS, resolve, "kickstartAoResolveCS.cso", ShaderModel::SM_6_5) ||
                !UploadGeometry(scene) || kdx::ExecuteContext::Init(&settings, &context) != ks::Status::OK)
                return false;
        }
        if (!context)
            return false;
        if (positions.IsValid() && normals.IsValid() && traced.IsValid() && positions.desc.width == size.x && positions.desc.height == size.y)
            return true;

        TextureDesc desc{};
        desc.width = size.x;
        desc.height = size.y;
        desc.layout = ResourceState::SHADER_RESOURCE_COMPUTE;
        desc.bind_flags = BindFlag::SHADER_RESOURCE | BindFlag::UNORDERED_ACCESS;
        desc.format = Format::R32G32B32A32_FLOAT;
        if (!device->CreateTexture(&desc, nullptr, &positions))
            return false;
        desc.format = Format::R16G16B16A16_FLOAT;
        return device->CreateTexture(&desc, nullptr, &normals) && device->CreateTexture(&desc, nullptr, &traced);
    }

    bool ScheduleGeometry(kdx::TaskContainer& container)
    {
        kdx::BVHTask::GeometryTask geometry;
        geometry.handle = context->CreateGeometryHandle();
        geometry.input.name = L"Drift static opaque geometry";
        geometry.input.forceDirectTileMapping = true;
        geometry.input.surfelType = kdx::BVHTask::GeometryInput::SurfelType::WarpedBarycentricStorage;
        kdx::BVHTask::GeometryInput::GeometryComponent mesh{};
        mesh.vertexBuffer.resource = DriftDx12Access::Resource(vertices);
        mesh.vertexBuffer.format = DXGI_FORMAT_R32G32B32_FLOAT;
        mesh.vertexBuffer.strideInBytes = sizeof(XMFLOAT3);
        mesh.vertexBuffer.count = vertexCount;
        mesh.indexBuffer.resource = DriftDx12Access::Resource(indices);
        mesh.indexBuffer.format = DXGI_FORMAT_R32_UINT;
        mesh.indexBuffer.count = indexCount;
        geometry.input.components.push_back(mesh);
        if (container.ScheduleBVHTask(&geometry) != ks::Status::OK)
            return false;

        kdx::BVHTask::InstanceTask instance;
        instance.handle = context->CreateInstanceHandle();
        instance.input.geomHandle = geometry.handle;
        instance.input.instanceInclusionMask = kdx::BVHTask::InstanceInclusionMask::VisibleInRT;
        if (container.ScheduleBVHTask(&instance) != ks::Status::OK)
            return false;

        const kdx::BVHTask::BVHBuildTask build;
        return container.ScheduleBVHTask(&build) == ks::Status::OK;
    }

public:
    std::atomic_uint64_t frames{0};

    bool Render(const Scene& scene, const RTAOResources& res, const PostProcess& constants, float radius, CommandList cmd)
    {
        if (failed || nrdCameraState.command != cmd.internal_state)
            return false;
        const DriftDx12Access native = DriftDx12Access::Begin(cmd);
        if (!native.commands || !Initialize(native, scene, constants.resolution))
            return false;

        // Wicked waits for all queues on this buffered frame slot before recording it again.
        auto& inFlight = tasks[device->GetBufferIndex()];
        if (inFlight != kdx::GPUTaskHandle::Null)
        {
            context->MarkGPUTaskAsCompleted(inFlight);
            inFlight = kdx::GPUTaskHandle::Null;
        }
        device->EventBegin("KickstartRT ray traced AO", cmd);
        GPUBarrier pre[] = {
            GPUBarrier::Image(&positions, positions.desc.layout, ResourceState::UNORDERED_ACCESS),
            GPUBarrier::Image(&normals, normals.desc.layout, ResourceState::UNORDERED_ACCESS),
            GPUBarrier::Image(&traced, traced.desc.layout, ResourceState::UNORDERED_ACCESS),
        };
        device->Barrier(pre, arraysize(pre), cmd);
        device->BindComputeShader(&prepare, cmd);
        const GPUResource* prepareOutput[] = { &positions, &normals };
        device->BindUAVs(prepareOutput, 0, arraysize(prepareOutput), cmd);
        device->PushConstants(&constants, sizeof(constants), cmd);
        device->Dispatch((positions.desc.width + 7) / 8, (positions.desc.height + 7) / 8, 1, cmd);
        std::swap(pre[0].image.layout_before, pre[0].image.layout_after);
        std::swap(pre[1].image.layout_before, pre[1].image.layout_after);
        device->Barrier(pre, 2, cmd);

        const CameraComponent& camera = *nrdCameraState.current;
        kdx::RenderTask::TraceAmbientOcclusionTask ao;
        ao.aoRadius = radius;
        ao.common.maxRayLength = radius;
        ao.common.useInlineRT = true;
        ao.common.viewport.width = positions.desc.width;
        ao.common.viewport.height = positions.desc.height;
        ao.common.rayOffset.type = kdx::RenderTask::RayOffset::Type::e_CamDistance;
        ao.common.rayOffset.camDistance = {0.01f, 0, 0};
        const auto matrix = [](XMMATRIX m) {
            XMFLOAT4X4 storage;
            XMStoreFloat4x4(&storage, m);
            ks::Math::Float_4x4 result;
            std::memcpy(&result, &storage, sizeof(result));
            return result;
        };
        ao.common.worldToViewMatrix = matrix(camera.GetView());
        ao.common.viewToWorldMatrix = matrix(XMMatrixInverse(nullptr, camera.GetView()));
        ao.common.viewToClipMatrix = matrix(camera.GetProjection());
        ao.common.clipToViewMatrix = matrix(XMMatrixInverse(nullptr, camera.GetProjection()));
        const auto srv = [](const Texture& texture, DXGI_FORMAT format) {
            kdx::RenderTask::ShaderResourceTex result{};
            result.resource = DriftDx12Access::Resource(texture);
            result.srvDesc.Format = format;
            result.srvDesc.ViewDimension = D3D12_SRV_DIMENSION_TEXTURE2D;
            result.srvDesc.Shader4ComponentMapping = D3D12_DEFAULT_SHADER_4_COMPONENT_MAPPING;
            result.srvDesc.Texture2D.MipLevels = 1;
            return result;
        };
        ao.common.depth.tex = srv(positions, DXGI_FORMAT_R32G32B32A32_FLOAT);
        ao.common.normal.tex = srv(normals, DXGI_FORMAT_R16G16B16A16_FLOAT);
        ao.out.resource = DriftDx12Access::Resource(traced);
        ao.out.uavDesc.Format = DXGI_FORMAT_R16G16B16A16_FLOAT;
        ao.out.uavDesc.ViewDimension = D3D12_UAV_DIMENSION_TEXTURE2D;
        kdx::TaskContainer* container = context->CreateTaskContainer();
        const bool scheduled = container && (registered || ScheduleGeometry(*container)) &&
            container->ScheduleRenderTask(&ao) == ks::Status::OK;
        kdx::BuildGPUTaskInput input{};
        input.commandList = native.commands;
        const auto result = scheduled ? context->BuildGPUTask(&inFlight, container, &input) : ks::Status::ERROR_INTERNAL;
        DriftDx12Access::Restore(cmd);
        std::swap(pre[2].image.layout_before, pre[2].image.layout_after);
        device->Barrier(&pre[2], 1, cmd);
        if (result != ks::Status::OK)
        {
            failed = true;
            wi::backlog::post("KickstartRT AO failed to build task: " + std::to_string(int(result)));
            device->EventEnd(cmd);
            return false;
        }
        registered = true;

        device->BindComputeShader(&resolve, cmd);
        const GPUResource* sources[] = {&traced, &normals};
        const GPUResource* targets[] = {&res.normals, &res.tiles};
        device->BindResources(sources, 0, arraysize(sources), cmd);
        device->BindUAVs(targets, 0, arraysize(targets), cmd);
        device->PushConstants(&constants, sizeof(constants), cmd);
        device->Dispatch((positions.desc.width + 7) / 8, (positions.desc.height + 3) / 4, 1, cmd);
        device->EventEnd(cmd);
        frames.fetch_add(1, std::memory_order_relaxed);
        return true;
    }

    void Shutdown()
    {
        if (!context)
            return;
        for (auto task : tasks)
            if (task != kdx::GPUTaskHandle::Null)
                context->MarkGPUTaskAsCompleted(task);
        context->ReleaseDeviceResourcesImmediately();
        kdx::ExecuteContext::Destruct(context);
        context = nullptr;
    }
};

KickstartAoPass kickstartAo;
}

uint64_t DriftKickstartFrameCount()
{
    return kickstartAo.frames.load(std::memory_order_relaxed);
}
void DriftShutdownKickstart()
{
    kickstartAo.Shutdown();
}
