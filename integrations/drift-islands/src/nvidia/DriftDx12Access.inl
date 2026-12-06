#include "DriftDx12Access.h"

namespace wi::graphics
{
DriftDx12Access DriftDx12Access::Begin(CommandList cmd)
{
    auto* dx12 = dynamic_cast<GraphicsDevice_DX12*>(GetDevice());
    if (!dx12)
        return {};
    auto& state = dx12->GetCommandList(cmd);
    return {dx12->device.Get(), dx12->queues[state.queue].queue.Get(), state.GetGraphicsCommandList()};
}

ID3D12Resource* DriftDx12Access::Resource(const GPUResource& resource)
{
    return resource.IsValid() ? dx12_internal::to_internal(&resource)->resource.Get() : nullptr;
}

void DriftDx12Access::Restore(CommandList cmd)
{
    auto* dx12 = static_cast<GraphicsDevice_DX12*>(GetDevice());
    auto& state = dx12->GetCommandList(cmd);
    ID3D12DescriptorHeap* heaps[] = {dx12->descriptorheap_res.heap_GPU.Get(), dx12->descriptorheap_sam.heap_GPU.Get()};
    state.GetGraphicsCommandList()->SetDescriptorHeaps(2, heaps);
    state.active_pso = nullptr;
    state.active_cs = nullptr;
    state.active_rt = nullptr;
    state.active_rootsig_compute = nullptr;
    state.active_rootsig_graphics = nullptr;
    state.prev_pipeline_hash = {};
    state.dirty_pso = true;
}
}
