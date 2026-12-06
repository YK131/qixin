#pragma once

#include "Math.h"
#include <algorithm>
#include <cmath>

namespace Drift {
inline constexpr float HarborWaterY=-24.55f;
inline constexpr float HarborNorth=-114.f;
inline constexpr float HarborSouth=-5700.f;
inline constexpr float HarborWest=-5600.f;
inline constexpr float HarborEast=5700.f;
inline const float3 HarborLookout(146,0,-179);
inline const float3 LighthouseSite(39,0,-233);

inline float coastDistance(float x,float z){
    const float bay=(x-87.f)/57.f;
    const float coast=-230.f+45.f*std::exp(-bay*bay)+5.0f*std::sin(x*.036f)+2.4f*std::sin(x*.11f);
    const auto island=[&](float cx,float cz,float radius,float stretch){
        return radius-std::hypot(x-cx,(z-cz)*stretch)
            +1.1f*std::sin(x*.39f+z*.23f);
    };
    return std::max({z-coast,island(39,-222,29,1.07f),
        island(65,-267,10.5f,1.14f),island(11,-281,14.f,1.15f)});
}

inline float harborTerrain(float x,float z,float valleyBed,float riverCenter){
    const float shore=coastDistance(x,z);
    float bottom;
    if(shore<0){
        const float seaDistance=-shore;
        const float ripple=(.032f*std::sin(x*.24f+z*.11f)+.023f*std::sin(z*.43f-x*.26f))
            *std::min(1.f,seaDistance*.13f);
        const float depth=seaDistance*(.063f+.0019f*seaDistance/(1.f+seaDistance*.009f));
        bottom=HarborWaterY-std::min(51.f,depth)+ripple;
    }else{
        const float eastRidge=(x-148.f)/32.f, northRidge=(z+171.f)/47.f;
        const float lookout=13.5f*std::exp(-eastRidge*eastRidge-northRidge*northRidge);
        const float dune=2.5f+.49f*std::sin(x*.074f)*std::cos(z*.083f);
        bottom=HarborWaterY+(dune+lookout)*std::tanh(shore*.082f);
    }
    const float blend=std::clamp((HarborNorth-z)/72.f,0.f,1.f);
    const float smooth=blend*blend*(3-2*blend);
    const float across=(x-riverCenter)/8.f;
    const float channel=HarborWaterY-.99f+1.60f*across*across;
    return valleyBed+(std::min(bottom,channel)-valleyBed)*smooth;
}

inline bool inHarbor(float x,float z){
    return x>=HarborWest&&x<=HarborEast&&z>=HarborSouth&&z<HarborNorth;
}
}
