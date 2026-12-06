
#pragma once

#include "Collision.h"
#include "Math.h"
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <limits>
#include <optional>

namespace Drift
{


inline const std::array<float3, 4> kIslands = {
    float3(0, 0, 0), float3(59, 7, 8), float3(118, 15, -14), float3(174, 24, 0)
};
inline const std::array<float3, 4> kCamps = {
    float3(-9, 0, 0), float3(50.5f, 7, 8), float3(109, 15, -14), float3(166, 24, 0)
};
inline constexpr std::array<const char*, 4> kIslandNames = {"Pine Camp", "Azure Falls", "Echo Court", "Lantern Peak"};
inline const std::array<float3, 6> kBells = {
    float3(5.4f, 1.1f, 6.8f), float3(15, 1.1f, -2.6f),
    float3(56.5f, 8.1f, 1.8f), float3(70, 8.1f, 12.8f),
    float3(116, 16.1f, -8.4f), float3(128, 16.1f, -16.9f)
};
inline const std::array<float3, 3> kWinds = {
    float3(30.25f, -7.2f, 4.5f), float3(88.4f, -3.2f, -5.2f), float3(147.5f, 1.7f, -7)
};
inline const float3 kBeacon(181, 24, 0);
inline constexpr uint32_t kAllBells = (1u << kBells.size()) - 1;

inline float horizontalDistance(const float3& a, const float3& b)
{
    return std::hypot(a.x - b.x, a.z - b.z);
}

inline float3 heading(float yaw)
{
    return {std::cos(yaw), 0, std::sin(yaw)};
}

// Wicked uses a left-handed camera. Its screen-right axis is up cross forward.
inline float3 cameraRight(float yaw)
{
    const auto forward = heading(yaw);
    return {forward.z, 0, -forward.x};
}

struct Progress
{
    uint32_t camp = 0;
    uint32_t bells = 0;
    bool complete = false;

    static Progress read(const std::filesystem::path& path)
    {
        std::ifstream file(path);
        Progress result;
        int version = 0, complete = 0;
        if (!(file >> version >> result.camp >> result.bells >> complete) || version != 1 || result.camp >= kCamps.size())
            return {};
        result.bells &= kAllBells;
        result.complete = complete == 1 && result.bells == kAllBells;
        return result;
    }
};

class Course
{
public:
    struct Controls
    {
        float forward = 0;
        float right = 0;
        float yaw = 0;
        bool jump = false;
        bool holdGlider = false;
    };

    void respawn()
    {
        feet = kCamps[progress.camp];
        velocity = float3(0);
        grounded = true;
        gliding = false;
        yaw = 0;
    }

    bool inWind() const
    {
        if (horizontalDistance(feet, float3(103, 0, -12)) < 27.0f && feet.y >= -25.f && feet.y < 11.f)
            return true;
        for (const auto& wind : kWinds)
            if (horizontalDistance(feet, wind) < 15.0f && feet.y >= wind.y && feet.y <= wind.y + 48)
                return true;
        return false;
    }

    float3 bellPosition(size_t i) const
    {
        return kBells[i] + float3(0, 0.23f * std::sin(time * 1.9f + float(i)), 0);
    }

    int bellCount() const
    {
        int count = 0;
        for (size_t i = 0; i < kBells.size(); ++i)
            count += int((progress.bells >> i) & 1);
        return count;
    }

    float3 objective() const
    {
        float closest = std::numeric_limits<float>::max();
        float3 goal = kBeacon;
        for (size_t i = 0; i < kBells.size(); ++i)
        {
            float distance = length(kBells[i] - feet);
            if (!(progress.bells & (1u << i)) && distance < closest)
            {
                closest = distance;
                goal = kBells[i];
            }
        }
        return goal;
    }

    template <typename Ground>
    bool tick(float dt, const Controls& input, Ground groundAt, const CollisionWorld& collision, float movementScale=1.f)
    {
        time += dt;
        if (input.jump && grounded)
        {
            grounded = false;
            velocity.y = 8.2f;
        }
        const bool wind = inWind();
        gliding = input.holdGlider && !grounded && (gliding || wind || velocity.y < 1.2f);
        float3 move = heading(input.yaw) * input.forward + cameraRight(input.yaw) * input.right;
        if (gliding)
        {
            yaw = input.yaw - 0.36f * input.right;
            float cruise = std::clamp(11.8f + 4.1f * input.forward, 6.5f, 16.0f);
            move = heading(yaw) * cruise;
            velocity.y = wind && feet.y < 70 ? velocity.y + (12.5f - velocity.y) * std::min(4.4f * dt, 1.0f)
                                               : std::max(-3.3f, velocity.y - 1.85f * dt);
        }
        else
        {
            float speed = length(move);
            if (speed > 0)
            {
                yaw = std::atan2(move.z, move.x);
                move *= 6.8f * movementScale / std::max(speed, 1.0f);
            }
            velocity.y = grounded ? 0.0f : velocity.y - 10.4f * dt;
        }
        float steering = grounded ? 15.0f : gliding ? 5.0f : 2.4f;
        velocity.x += (move.x - velocity.x) * std::min(steering * dt, 1.0f);
        velocity.z += (move.z - velocity.z) * std::min(steering * dt, 1.0f);
        grounded = collision.movePlayer(feet, velocity, dt, groundAt, grounded);
        if (grounded)
            gliding = false;
        if (feet.y < -38)
        {
            respawn();
            return false;
        }

        const Progress before = progress;
        if (grounded)
            for (uint32_t i = 0; i < kIslands.size(); ++i)
                if (horizontalDistance(feet, kIslands[i]) < 18 && std::abs(feet.y - kIslands[i].y) < 0.95f)
                    progress.camp = i;

        for (size_t i = 0; i < kBells.size(); ++i)
            if (length(feet + float3(0, 1, 0) - bellPosition(i)) < 2.4f)
                progress.bells |= 1u << i;

        if (grounded && progress.bells == kAllBells && horizontalDistance(feet, kBeacon) < 6.5f &&
            std::abs(feet.y - kBeacon.y) < 1.1f)
            progress.complete = true;

        return before.camp != progress.camp || before.bells != progress.bells || before.complete != progress.complete;
    }

    Progress progress;
    float3 feet = kCamps[0];
    float3 velocity = float3(0);
    bool grounded = true;
    bool gliding = false;
    float yaw = 0;
    float time = 0;
};
}
