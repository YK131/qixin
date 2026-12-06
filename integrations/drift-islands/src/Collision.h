
#pragma once

#include "Math.h"
#include <algorithm>
#include <array>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <optional>
#include <stdexcept>
#include <string>
#include <vector>

namespace Drift
{


class CollisionWorld
{
public:
    struct Solid
    {
        float2 center;
        float2 radius;
        float bottom;
        float top;
        bool box = false;
        bool floor = true;
        bool enabled = true;
    };

    size_t add(const float3& base, const float2& radius, float height, bool box = false, bool floor = true)
    {
        mSolids.push_back({float2(base.x, base.z), radius, base.y, base.y + height, box, floor});
        return mSolids.size() - 1;
    }

    void setEnabled(size_t index, bool enabled) { mSolids[index].enabled = enabled; }

    void load(const std::filesystem::path& path, const std::array<float3, 4>& islands,
              bool (*omit)(float3) = nullptr)
    {
        std::ifstream source(path);
        std::string magic;
        if (!(source >> magic) || magic != "QXCOLL1")
            throw std::runtime_error("Could not read the island collision asset.");
        size_t island;
        char kind;
        float x, y, z, rx, rz, top;
        while (source >> island >> kind >> x >> y >> z >> rx >> rz >> top)
        {
            if (island >= islands.size() || (kind != 'E' && kind != 'B') || rx <= 0 || rz <= 0 || top <= y)
                throw std::runtime_error("Invalid island collision volume.");
            const auto base = islands[island] + float3(x, y, z);
            if (!omit || !omit(base))
                add(base, float2(rx, rz), top - y, kind == 'B');
        }
        if (!source.eof() || mSolids.empty())
            throw std::runtime_error("Island collision data is incomplete.");
    }

    template<typename Ground>
    bool movePlayer(float3& feet, float3& velocity, float dt, Ground ground, bool wasGrounded = false) const
    {
        constexpr float radius = .31f;
        constexpr float height = 1.66f;
        const float oldY = feet.y;
        const float newY = oldY + velocity.y * dt;
        float2 point(feet.x, feet.z);
        float2 speed(velocity.x, velocity.z);
        float2 remaining = dt * speed;
        for (int contact = 0; contact < 3 && dot(remaining, remaining) > 1e-9f; ++contact)
        {
            const float bodyY = std::min(oldY, newY);
            const auto hit = horizontalHit(point, remaining, bodyY + .014f, bodyY + height, radius);
            if (!hit)
            {
                point += remaining;
                break;
            }
            const float fraction = std::max(0.0f, hit->time - .004f / std::max(length(remaining), .004f));
            point += remaining * fraction;
            remaining *= 1.0f - fraction;
            remaining -= hit->normal * std::min(0.f, dot(remaining, hit->normal));
            speed -= hit->normal * std::min(0.f, dot(speed, hit->normal));
        }

        feet = float3(point.x, newY, point.y);
        velocity.x = speed.x;
        velocity.z = speed.y;
        if (velocity.y <= 0)
        {
            auto support = ground(feet);
            // Follow smooth downhill terrain while walking. Airborne contacts must cross the surface.
            const float walkStep = wasGrounded ? .24f : .05f;
            const float followDown = wasGrounded ? .24f : .02f;
            if (support && (*support > oldY + walkStep || *support < newY - followDown))
                support.reset();
            for (const Solid& solid : mSolids)
                if (solid.enabled && solid.floor && solid.top <= oldY + .05f && solid.top >= newY - .001f &&
                    (!support || solid.top > *support) && contains(solid, point, radius * .65f))
                    support = solid.top;
            if (support)
            {
                feet.y = *support;
                velocity.y = 0;
                return true;
            }
        }
        else
        {
            for (const Solid& solid : mSolids)
                if (solid.enabled && solid.floor && solid.bottom >= oldY + height - .01f && solid.bottom < feet.y + height &&
                    contains(solid, point, radius * .85f))
                {
                    feet.y = solid.bottom - height - .015f;
                    velocity.y = 0;
                }
        }
        return false;
    }

    float3 avoidCamera(const float3& focus, const float3& target) const
    {
        constexpr float radius = .17f;
        const float3 travel = target - focus;
        const int steps = std::max(1, int(std::ceil(length(travel) / .12f)));
        for (int i = 1; i <= steps; ++i)
        {
            const float3 p = focus + travel * (float(i) / steps);
            for (const Solid& solid : mSolids)
                if (solid.enabled && p.y > solid.bottom - radius && p.y < solid.top + radius &&
                    contains(solid, float2(p.x,p.z), radius))
                    return focus + travel * std::max(.02f, float(i-2) / steps);
        }
        return target;
    }

private:
    struct Hit
    {
        float time;
        float2 normal;
    };

    static bool contains(const Solid& solid, const float2& point, float padding)
    {
        const float2 p = (point - solid.center) / (solid.radius + float2(padding));
        return solid.box ? (std::abs(p.x) < 1 && std::abs(p.y) < 1) : dot(p, p) < 1;
    }

    static std::optional<Hit> sweepEllipse(const float2& start, const float2& delta, const float2& radius)
    {
        const auto p = start / radius;
        const auto d = delta / radius;
        const float a = dot(d, d), b = dot(p, d), c = dot(p, p) - 1.f;
        if (a < 1e-10f || b >= 0)
            return std::nullopt;
        const float discriminant = b*b - a*c;
        if (discriminant < 0)
            return std::nullopt;
        const float time = c < 0 ? 0.f : (-b - std::sqrt(discriminant)) / a;
        if (time > 1)
            return std::nullopt;
        const auto gradient = (p + d*time) / radius;
        const auto normal = dot(gradient,gradient) > 1e-9f ? normalize(gradient) : -normalize(delta);
        return Hit{time, normal};
    }

    static std::optional<Hit> sweepBox(const float2& start, const float2& delta, const float2& radius)
    {
        float enter = -1e9f, exit = 1e9f;
        float2 normal(0);
        for (int axis = 0; axis < 2; ++axis)
        {
            if (std::abs(delta[axis]) < 1e-8f)
            {
                if (std::abs(start[axis]) >= radius[axis])
                    return std::nullopt;
                continue;
            }
            const float a = (-radius[axis] - start[axis]) / delta[axis];
            const float b = (radius[axis] - start[axis]) / delta[axis];
            if (std::min(a,b) > enter)
            {
                enter = std::min(a,b);
                normal = float2(0);
                normal[axis] = delta[axis] > 0 ? -1.f : 1.f;
            }
            exit = std::min(exit, std::max(a,b));
        }
        if (exit < 0.f || enter > exit || enter > 1.f)
            return std::nullopt;
        if (enter < 0)
        {
            const auto normalized = start / radius;
            const int axis = std::abs(normalized.x) > std::abs(normalized.y) ? 0 : 1;
            if (start[axis]*delta[axis] >= 0)
                return std::nullopt;
            normal = float2(0);
            normal[axis] = start[axis] < 0 ? -1.f : 1.f;
        }
        return Hit{std::max(0.f, enter), normal};
    }

    std::optional<Hit> horizontalHit(const float2& point, const float2& delta, float bottom, float top, float radius) const
    {
        std::optional<Hit> earliest;
        for (const Solid& solid : mSolids)
        {
            if (!solid.enabled) continue;
            const auto expanded = solid.radius + float2(radius);
            const auto offset = point - solid.center;
            if (top <= solid.bottom || bottom >= solid.top ||
                std::abs(offset.x) > expanded.x + std::abs(delta.x) ||
                std::abs(offset.y) > expanded.y + std::abs(delta.y))
                continue;
            const auto hit = solid.box ? sweepBox(offset, delta, expanded) : sweepEllipse(offset, delta, expanded);
            if (hit && (!earliest || hit->time < earliest->time))
                earliest = hit;
        }
        return earliest;
    }

    std::vector<Solid> mSolids;
};
}
