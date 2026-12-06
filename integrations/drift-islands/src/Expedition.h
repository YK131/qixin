#pragma once

#include "Course.h"

namespace Drift
{
inline constexpr float kDaySeconds=720.f, kNightSeconds=360.f;
inline constexpr float kDayPreview=174.f, kNightPreview=890.f;
inline const float3 kLaunch(103,0,-23), kLanding(105,0,48), kCampGarden(110,0,-37);
inline const float3 kRuinAltar(113,0,1), kRuinGate(119,0,7), kHiddenIsland(125,34,24);
inline const std::array<float3,3> kChimes={float3(109,0,5),float3(113,0,8),float3(117,0,4)};
inline const std::array<float3,3> kSeeds={float3(100,0,-11),float3(125,0,-28),float3(109,0,39)};

inline const std::array<float3,4> kGlideGates={
    float3(103,-9,-11),float3(103,2.5f,0),float3(103,15,12),float3(103,28,26)
};
inline constexpr float kGateRadius=5.f;
inline constexpr float kRaceLimit=90.f;

struct Expedition
{
    enum class Strike { Unread, Wrong, Correct, Solved, AlreadySolved };

    unsigned seeds=0;
    unsigned flowers=0;
    bool foundDay=false, foundNight=false, ruinSolved=false;
    float bestTime=0;
    unsigned nextGate=0;
    float elapsed=0;
    bool racing=false;

    void startRace()
    {
        nextGate=0;
        elapsed=0;
        racing=true;
    }

    bool advanceRace(float3 before, float3 now, bool gliding, float dt)
    {
        if(!racing)return false;
        elapsed+=dt;
        if(elapsed>=kRaceLimit){
            racing=false;
            return false;
        }
        if(!gliding||nextGate>=kGlideGates.size())return false;
        const auto center=kGlideGates[nextGate];
        if(before.z>=center.z||now.z<center.z)return false;
        const float fraction=(center.z-before.z)/(now.z-before.z);
        const auto hit=before+(now-before)*fraction;
        if(std::hypot(hit.x-center.x,hit.y-center.y)>kGateRadius)return false;
        ++nextGate;
        return true;
    }

    bool finishRace(float3 feet, bool grounded)
    {
        if(!racing||nextGate!=kGlideGates.size()||!grounded||
           horizontalDistance(feet,kLanding)>5.0f||feet.y>-18.f)return false;
        racing=false;
        if(bestTime<=0||elapsed<bestTime)bestTime=elapsed;
        return true;
    }

    bool collectSeed(unsigned index)
    {
        const unsigned bit=1u<<index;
        if((seeds|flowers)&bit)return false;
        seeds|=bit;
        return true;
    }

    bool plantSeed()
    {
        if(!seeds)return false;
        const unsigned bit=seeds & (~seeds+1u);
        seeds&=~bit;
        flowers|=bit;
        return true;
    }

    void readClue(bool night)
    {
        if(night)foundNight=true;
        else foundDay=true;
    }

    Strike strike(unsigned chime)
    {
        constexpr std::array<unsigned,3> order={1,0,2};
        if(ruinSolved)return Strike::AlreadySolved;
        if(!foundDay||!foundNight)return Strike::Unread;
        if(chime!=order[sequence]){
            sequence=chime==order.front()?1:0;
            return Strike::Wrong;
        }
        if(++sequence<order.size())return Strike::Correct;
        ruinSolved=true;
        return Strike::Solved;
    }

    static Expedition read(std::istream& input)
    {
        Expedition state;
        unsigned version,day,night,solved;
        if(!(input>>version>>state.seeds>>state.flowers>>day>>night>>solved>>state.bestTime)||version!=1)
            return {};
        state.flowers&=7u;
        state.seeds&=7u&~state.flowers;
        state.foundDay=day==1;
        state.foundNight=night==1;
        state.ruinSolved=solved==1&&state.foundDay&&state.foundNight;
        if(!std::isfinite(state.bestTime)||state.bestTime<0||state.bestTime>kRaceLimit)state.bestTime=0;
        return state;
    }

    void write(std::ostream& output) const
    {
        output<<1<<' '<<seeds<<' '<<flowers<<' '<<foundDay<<' '<<foundNight<<' '<<ruinSolved<<' '<<bestTime<<'\n';
    }

private:
    unsigned sequence=0;
};
}
