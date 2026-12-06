#pragma once

#include "Expedition.h"
#include <iomanip>
#include <istream>
#include <ostream>
#include <string>
#include <vector>

namespace Drift
{
enum class Item : unsigned
{
    Sword, Bow, PulseGun, Tonic, Arrow, Charge, Silverfin, Snapper, MoonRay, Berries, TrailBell, Count,
};

inline constexpr std::array<const char*, unsigned(Item::Count)> ItemNames={
    "Tideglass Sword","Moonvine Bow","Beacon Pulse Gun","Herbal Tonic","Arrows",
    "Tide Charges","Silverfin","Amber Snapper","Moon Ray","Trail Berries","Trail Bell"
};

inline constexpr unsigned WeaponCount=3;
inline constexpr unsigned NoWeapon=WeaponCount;
inline constexpr unsigned MaxHealth=100;
inline constexpr unsigned PickupCount=8;
inline constexpr unsigned PickupMask=(1u<<PickupCount)-1;
inline constexpr unsigned WildlifeCount=6;

struct AdventureProgress
{
    std::array<unsigned,ItemNames.size()> bag{};
    unsigned health=MaxHealth, equipped=NoWeapon, collected=0;

    unsigned amount(Item item) const {return bag[unsigned(item)];}

    bool add(Item item,unsigned count)
    {
        auto& stock=bag[unsigned(item)];
        const unsigned limit=unsigned(item)<WeaponCount?1:99;
        if(stock>=limit)return false;
        stock+=std::min(count,limit-stock);
        return true;
    }

    bool use(Item item)
    {
        auto& stock=bag[unsigned(item)];
        if(!stock)return false;
        --stock;
        return true;
    }

    bool heal(Item item,unsigned amount)
    {
        if(health==MaxHealth||!use(item))return false;
        health=std::min(MaxHealth,health+amount);
        return true;
    }
};

struct AdventureSave
{
    AdventureProgress actor;
    Progress winds;
    Expedition expedition;
    float3 feet{};
    float yaw=0, cycle=0;
    unsigned ward=0, relay=0, castleFlags=0, seals=0, lens=0;
    unsigned meadow=0, dropMask=0;
    float3 horse{0,-1000.f,0};
    std::array<float3,WildlifeCount> drops{};
    bool docked=false;

    static std::optional<AdventureSave> read(std::istream& input)
    {
        AdventureSave state;
        std::string version;
        unsigned docks=0,complete=0;
        if(!(input>>version>>state.actor.health>>state.actor.equipped>>state.actor.collected
            >>state.feet.x>>state.feet.y>>state.feet.z>>state.yaw>>state.cycle
            >>docks>>state.winds.camp>>state.winds.bells>>complete
            >>state.ward>>state.relay>>state.castleFlags>>state.seals>>state.lens)||
            (version!="DRIFTADVENTURE2"&&version!="DRIFTADVENTURE3"))
            return {};
        const bool modern=version=="DRIFTADVENTURE3";
        const auto count=modern?state.actor.bag.size():unsigned(Item::Berries);
        for(size_t i=0;i<count;++i)
            if(!(input>>state.actor.bag[i]))return {};
        if(modern){
            if(!(input>>state.meadow>>state.dropMask>>state.horse.x>>state.horse.y>>state.horse.z)||
                state.meadow>31||state.dropMask>=(1u<<WildlifeCount))return {};
            for(auto& drop:state.drops)if(!(input>>drop.x>>drop.y>>drop.z))return {};
        }
        if(!(input>>version)||version!="EXPEDITION")return {};
        state.expedition=Expedition::read(input);
        if(!input||input>>version)return {};
        if(!std::isfinite(state.feet.x)||!std::isfinite(state.feet.y)||!std::isfinite(state.feet.z)
            ||!std::isfinite(state.yaw)||!std::isfinite(state.cycle)||state.actor.health==0||state.actor.health>MaxHealth
            ||state.actor.equipped>NoWeapon||state.actor.collected>PickupMask||state.winds.camp>=kCamps.size()
            ||state.winds.bells>kAllBells||complete>1||docks>1||state.relay>3||state.ward>31
            ||state.castleFlags>15||state.seals>7||state.lens>3)return {};
        for(unsigned i=0;i<state.actor.bag.size();++i)
            if(state.actor.bag[i]>(i<WeaponCount?1u:99u))return {};
        if(state.actor.equipped<WeaponCount&&!state.actor.bag[state.actor.equipped])return {};
        state.winds.complete=complete&&state.winds.bells==kAllBells;
        state.docked=docks==1;
        return state;
    }

    void write(std::ostream& out) const
    {
        out<<std::setprecision(9)<<"DRIFTADVENTURE3 "<<actor.health<<' '<<actor.equipped<<' '<<actor.collected<<' '
            <<feet.x<<' '<<feet.y<<' '<<feet.z<<' '<<yaw<<' '<<cycle<<' '<<docked<<' '
            <<winds.camp<<' '<<winds.bells<<' '<<winds.complete<<' '<<ward<<' '<<relay<<' '<<castleFlags<<' '
            <<seals<<' '<<lens<<'\n';
        for(const auto stock:actor.bag)out<<stock<<' ';
        out<<'\n'<<meadow<<' '<<dropMask<<' '<<horse.x<<' '<<horse.y<<' '<<horse.z<<' ';
        for(const auto& drop:drops)out<<drop.x<<' '<<drop.y<<' '<<drop.z<<' ';
        out<<"\nEXPEDITION ";
        expedition.write(out);
    }
};

struct WeaponPose {float3 grip{}; float yaw=0,pitch=0,roll=0;};
struct WeaponClip
{
    float duration=0,event=0;
    std::vector<WeaponPose> poses;

    WeaponPose at(float elapsed)const
    {
        const float index=std::clamp(elapsed/duration,0.f,1.f)*float(poses.size()-1);
        const auto a=size_t(index);
        const auto& x=poses[a];
        const auto& y=poses[std::min(a+1,poses.size()-1)];
        const float f=index-float(a);
        return {x.grip+(y.grip-x.grip)*f,x.yaw+(y.yaw-x.yaw)*f,x.pitch+(y.pitch-x.pitch)*f,x.roll+(y.roll-x.roll)*f};
    }

    bool read(std::istream& input)
    {
        size_t count;
        if(!(input>>duration>>event>>count)||duration<=0||duration>5||event<=0||event>=duration||count<2||count>300)
            return false;
        poses.resize(count);
        for(auto& p:poses)
            if(!(input>>p.grip.x>>p.grip.y>>p.grip.z>>p.yaw>>p.pitch>>p.roll))return false;
        return true;
    }
};
}
