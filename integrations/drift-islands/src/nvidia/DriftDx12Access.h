#pragma once
#include "wiGraphicsDevice.h"

struct ID3D12Device;
struct ID3D12CommandQueue;
struct ID3D12GraphicsCommandList;
struct ID3D12Resource;

namespace wi::graphics
{
struct DriftDx12Access
{
    ID3D12Device* device = nullptr;
    ID3D12CommandQueue* queue = nullptr;
    ID3D12GraphicsCommandList* commands = nullptr;
    static DriftDx12Access Begin(CommandList cmd);
    static ID3D12Resource* Resource(const GPUResource& resource);
    static void Restore(CommandList cmd);
};
}
