
#define WIN32_LEAN_AND_MEAN
#include <Windows.h>
#include <mmsystem.h>
#include <windowsx.h>
#include "WickedEngine.h"
#include <windowsx.h>
#include "Course.h"
#include "Expedition.h"
#include "Harbor.h"
#include "HudText.h"
#include "Adventure.h"
#include "QixinReading.h"
#include <array>
#include <random>
#include <map>
#include <chrono>
#include <thread>
#include <sstream>
#include <utility>

using namespace wi::scene;
using wi::ecs::Entity;
using namespace DirectX;
namespace {
bool qixinPanelActive=false;
struct TimeBar {
    bool dragging=false, toggle=false;
    std::optional<float> value;

    static float width(float available){return std::min(540.f,available-36.f);}

    static XMFLOAT2 mouse(HWND window,LPARAM point){
        const float scale=96.f/float(GetDpiForWindow(window));
        return {GET_X_LPARAM(point)*scale,GET_Y_LPARAM(point)*scale};
    }

    void scrub(HWND window,LPARAM point){
        RECT client{};
        GetClientRect(window,&client);
        const float available=float(client.right)*96.f/float(GetDpiForWindow(window));
        value=std::clamp((mouse(window,point).x-98.f)/std::max(1.f,width(available)-101.f),0.f,1.f);
    }

    bool begin(HWND window,LPARAM point){
        RECT client{};
        GetClientRect(window,&client);
        const float scale=96.f/float(GetDpiForWindow(window));
        const auto p=mouse(window,point);
        const float top=client.bottom*scale-60.f;
        if(p.y<top||p.y>top+43.f||p.x<18.f||p.x>18.f+width(client.right*scale))return false;
        if(p.x<60.f){toggle=true;return true;}
        dragging=true;
        scrub(window,point);
        SetCapture(window);
        return true;
    }
} timeBar;

struct CameraDrag {
    bool held=false;
    POINT last{};
    LONG dx=0, dy=0;

    void begin(HWND window, LPARAM point) {
        held=true;
        last={GET_X_LPARAM(point),GET_Y_LPARAM(point)};
        SetCapture(window);
    }
    void move(LPARAM point) {
        if(!held)return;
        const POINT next{GET_X_LPARAM(point),GET_Y_LPARAM(point)};
        dx+=next.x-last.x;
        dy+=next.y-last.y;
        last=next;
    }
    POINT take() {
        const POINT delta{dx,dy};
        dx=0;
        dy=0;
        return delta;
    }
} cameraDrag;

struct MovementKeys {
    std::array<bool, 256> down{};
    bool interact=false;
    bool doorPressed=false;
    std::array<bool,256> tapped{};

    bool set(WPARAM key, bool pressed) {
        switch(key) {
        case 'E': case 'F':
            if(pressed&&!down[key])(key=='E'?interact:doorPressed)=true;
            [[fallthrough]];
        case '0': case '1': case '2': case '3': case 'Q': case 'H': case 'R': case 'P': case 'M': case 'J': case 'N':
        case VK_F1: case VK_F2: case VK_TAB: case VK_SHIFT: case VK_RETURN: case VK_ESCAPE:
        case 'W': case 'A': case 'S': case 'D':
        case VK_LEFT: case VK_RIGHT: case VK_UP: case VK_DOWN: case VK_SPACE:
            if(pressed&&!down[key])tapped[key]=true;
            down[key]=pressed;
            return true;
        default:
            return false;
        }
    }

    bool takeInteraction(){
        const bool result=interact;
        interact=false;
        return result;
    }

    bool takeDoor(){return std::exchange(doorPressed,false);}
    bool take(WPARAM key){return std::exchange(tapped[key],false);}

    float axis(int positive, int negative) const {
        return float(down[positive])-float(down[negative]);
    }

    Drift::Course::Controls controls(float yaw, bool jumpLast) const {
        const bool jump=down[VK_SPACE];
        return {axis('W','S'),axis('D','A'),yaw,jump&&!jumpLast,jump};
    }
} movementKeys;
}

namespace Drift {
constexpr float Pi=3.14159265359f;
constexpr float CycleSeconds=kDaySeconds+kNightSeconds;
constexpr float RenderHeight=64.f;
constexpr float BridgeZ=-34.f, BridgeY=-24.16f;
constexpr float CastleLiftDepth=22.6f, CastleLookoutHeight=12.f;
constexpr float KeepLiftDepth=46.15f, KeepFloorStep=9.f;
constexpr unsigned KeepFloorCount=7;
constexpr float KeepRoof=CastleLookoutHeight+KeepFloorStep*(KeepFloorCount-1);
const std::array<float3,3> KeepRelics={float3(5.6f,21.f,55.f),float3(-5.6f,39.f,55.f),float3(5.6f,57.f,55.f)};
const std::array<float3,3> EastBeacons={float3(17.f,39.f,46.8f),float3(22.1f,39.f,51.5f),float3(17.f,39.f,56.3f)};
constexpr float CastleGateDepth=-24.18f;
constexpr float CastleX=205.f, CastleZ=98.f;
const std::array<float3,3> CastlePrismPositions={float3(-7.2f,0,-16.7f),float3(7.2f,0,-16.7f),float3(0,0,11.8f)};
const std::array<XMFLOAT3,3> CastleColors={XMFLOAT3(.22f,.67f,1),XMFLOAT3(1,.61f,.21f),XMFLOAT3(.68f,.40f,1)};
float bridgeRise(float x){return 1.43f*std::max(0.f,1.f-(x/9.16f)*(x/9.16f));}
XMFLOAT3 dx(float3 p){return {p.x,p.y,p.z};}
float riverX(float z){return 85+10*std::sin(z*.023f)+3*std::sin(z*.052f);}
float surface(float x,float z){
    const float across=std::abs(x-riverX(z));
    const float bank=std::min(1.f,across/10.f);
    const float rise=std::max(0.f,std::abs(x-101)-32)*.044f;
    const float t=across/7.7f;
    const float channel=std::max(0.f,1.f-t*t);
    const auto pool=[&](float center,float spread){
        const float d=(z-center)/spread;
        return std::exp(-d*d);
    };
    const float cut=.35f+.35f*std::sin(z*.08f)+2.03f*pool(17.f,14.f)+1.28f*pool(92.f,18.f);
    return -25.6f+bank*bank*(2.05f+rise+.66f*std::sin(x*.074f)*std::cos(z*.06f)+.38f*std::sin(z*.12f))
        -cut*channel*channel;
}
constexpr float RiverNorth=252.f;
constexpr float HeadwaterLevel=-.045f;
constexpr float HeadwaterStart=-16.f,HeadwaterEnd=18.1f;
float headwaterZ(float x){
    constexpr std::array<float,8> xs={HeadwaterStart,-11,-5,1,6,10,14.1f,HeadwaterEnd};
    constexpr std::array<float,8> zs={-4.1f,-3.7f,-.4f,.3f,1.8f,5.2f,6.5f,7.1f};
    const auto upper=std::upper_bound(xs.begin()+1,xs.end()-1,x);
    const auto i=size_t(upper-xs.begin()-1);
    const float t=std::clamp((x-xs[i])/(xs[i+1]-xs[i]),0.f,1.f);
    return zs[i]+(zs[i+1]-zs[i])*t;
}
float headwaterCut(float x,float z){
    const float across=(z-headwaterZ(x))/1.78f;
    const float crossSection=std::max(0.f,1.f-across*across);
    const float start=std::clamp((x-HeadwaterStart)/2.f,0.f,1.f);
    const float end=std::clamp((HeadwaterEnd+1.9f-x)/1.9f,0.f,1.f);
    return (.38f+.14f*std::sin(x*.35f))*crossSection*crossSection*start*end;
}
uint32_t waterTint(float depth,float seaBlend){
    const auto byte=[seaBlend](float freshwater,float ocean){
        return uint8_t(freshwater+(ocean-freshwater)*seaBlend);
    };
    const float s=std::exp(-depth*.23f),g=std::exp(-depth*.156f);
    return wi::Color(byte(8+40*s,7+38*std::exp(-depth*.31f)),
        byte(42+117*s,43+88*g),byte(68+62*std::exp(-depth*.19f),101+35*std::exp(-depth*.13f)),255).rgba;
}
XMFLOAT2 waterUV(float x,float z){return {x*.109f,z*.101f};}
bool isValley(float x,float z){return x>=-34 && x<=248 && z>=-114 && z<=252;}
const float3 valleySpawn(103,surface(103,-23),-23);
float harborFloor(float x,float z){return harborTerrain(x,z,surface(x,z),riverX(z));}
float3 onHarbor(float3 place){return {place.x,harborFloor(place.x,place.z),place.z};}
float hourAt(float phase){
    return std::fmod(phase<kDaySeconds?6.f+12.f*phase/kDaySeconds:
        18.f+12.f*(phase-kDaySeconds)/kNightSeconds,24.f);
}
float phaseAt(float hour){
    if(hour>=6.f&&hour<18.f)return (hour-6.f)*kDaySeconds/12.f;
    return kDaySeconds+(hour>=18.f?hour-18.f:hour+6.f)*kNightSeconds/12.f;
}

std::vector<float> harborAxis(float start,std::initializer_list<std::pair<float,float>> segments){
    std::vector<float> axis={start};
    for(const auto& [end,maxStep]:segments){
        const float begin=axis.back();
        const int count=int(std::ceil((end-begin)/maxStep));
        for(int i=1;i<=count;++i)axis.push_back(begin+(end-begin)*i/count);
        axis.back()=end;
    }
    return axis;
}
float3 onGround(float3 location){
    location.y=surface(location.x,location.z);
    return location;
}
float trailX(float z){return 109.5f+2.5f*std::sin(z*.056f)+1.15f*std::sin(z*.19f);}
bool clearedGround(float3 p){
    if(p.z>=-53.f&&p.z<=63.f&&std::abs(p.x-trailX(p.z))<.82f)return true;
    for(const auto pad:{kLaunch,kLanding})
        if(std::abs(p.x-pad.x)<2.2f&&std::abs(p.z-pad.z)<1.85f)return true;
    return std::abs(p.x-kCampGarden.x)<2.25f&&p.z>-42.5f&&p.z<-35.f;
}
bool castleClearing(float3 p){
    return std::abs(p.x-CastleX)<29.f && p.z>CastleZ-28.5f && p.z<CastleZ+44.f;
}
bool wardClearing(float3 p){
    const float x=p.x-CastleX,z=p.z-CastleZ;
    return (x>-100&&x<-36&&z>-80&&z<43)||(x>=-39&&x<-3&&z>-79&&z<-67);
}
bool crownwatchClearing(float3 p){return castleClearing(p)||wardClearing(p);}

struct Art {
    Scene& scene;
    std::map<std::string,Entity> materials;
    std::map<std::string,Entity> meshes;
    bool clearCastle=false,clearWard=false;
    Entity material(const std::string& name, XMFLOAT4 color, float rough=.8f,float metal=0, float emission=0){
        const auto old=materials.find(name);
        if(old!=materials.end())return old->second;
        Entity e=scene.Entity_CreateMaterial(name);
        auto& m=*scene.materials.GetComponent(e);
        m.SetBaseColor(color); m.SetRoughness(rough); m.SetMetalness(metal);
        if(emission>0)m.SetEmissiveColor(XMFLOAT4(color.x,color.y,color.z,emission));
        m.SetCastShadow(true);
        if(name=="Turf"||name=="Meadow"||name=="Moss"||name=="Valley turf") {
            if (configurePack(m,"grass_top",.55f)) {
                m.SetBaseColor({std::min(1.f,color.x*2.35f),std::min(1.f,color.y*2.1f),
                                std::min(1.f,color.z*2.55f),color.w});
            } else configure(m,"grass");
        }
        else if(name=="Sandstone"||name=="Strata") {
            if (!configurePack(m,"sandstone_normal",.48f)) configure(m,"stone");
        }
        else if(name=="RockLichen"||name=="Slate"||name=="Basalt"||name=="Alpine rock") {
            if (!configurePack(m,"stone_andesite",.63f)) configure(m,"stone");
        }
        else if(name=="Alpine snow") configureSurfaceMaps(m,"Assets/snow_color.png","Assets/snow_normal.png",.29f);
        else if(name=="Valley riverbank") configurePack(m,"dirt",.55f);
        else if(name=="Expedition soil") configurePack(m,"dirt",.40f);
        else if(name=="Expedition wood") configurePack(m,"planks_spruce",.53f);
        else if(name=="Expedition stone") configurePack(m,"stone_andesite",.58f);
        else if(name=="Harbor limestone"||name=="Harbor paving") configurePack(m,"stone_andesite",.52f);
        else if(name=="Harbor sand") configurePack(m,"sandstone_normal",.30f);
        else if(name=="River stone bed") configurePack(m,"stone_andesite",.42f);
        else if(name=="River shallows gravel") configurePack(m,"sandstone_normal",.36f);
        else if(name=="Harbor plaster") configurePack(m,"concrete_white",.34f);
        else if(name=="Harbor roof") configurePack(m,"red_sandstone_smooth",.53f);
        else if(name=="Harbor iron") configurePack(m,"iron_block",.40f);
        else if(name=="Harbor dark hull") configurePack(m,"planks_spruce",.44f);
        else if(name=="Harbor sails") configure(m,"fabric");
        else if(name.find("Creek stone")==0||name=="Creek mortar"||name.find("Creek roof")==0){
            if(configurePack(m,"stone_andesite",.55f)&&name.find("Creek stone")==0)
                m.SetBaseColor({color.x*1.42f,color.y*1.40f,color.z*1.35f,1.f});
        }
        else if(name=="Creek moss") configurePack(m,"grass_top",.46f);
        else if(name=="Creek oak beams"||name.find("Creek plank")==0) configurePack(m,"planks_spruce",.47f);
        else if(name=="Creek lime plaster") configurePack(m,"concrete_white",.30f);
        else if(name=="Creek wrought iron") configurePack(m,"iron_block",.25f);
        else if(name=="Creek window glass"){
            m.SetBaseColor({.72f,.86f,.89f,.31f});
            m.userBlendMode=wi::enums::BLENDMODE_ALPHA;
            m.SetTransmissionAmount(.76f);
            m.SetRefractionAmount(.025f);
            m.SetCastShadow(false);
        }
        else if(name.find("Castle limestone")==0||name=="Castle mortar"||name=="Castle slate"){
            if(configurePack(m,"stone_andesite",.46f)){
                m.SetBaseColor({std::min(1.f,color.x*1.42f),std::min(1.f,color.y*1.42f),
                                std::min(1.f,color.z*1.42f),1.f});
            }
        }
        else if(name=="Castle carved limestone") configurePack(m,"sandstone_normal",.32f);
        else if(name=="Castle oak") configurePack(m,"planks_spruce",.48f);
        else if(name=="Castle forged steel") configurePack(m,"iron_block",.28f);
        else if(name=="Castle polished marble") configurePack(m,"concrete_white",.18f);
        else if(name=="Castle dark marble") configurePack(m,"stone_andesite",.19f);
        else if(name.find("Ward stone")==0||name.find("Ward slate")==0||name=="Ward mortar")
            configurePack(m,"stone_andesite",.37f);
        else if(name=="Ward tracery") configurePack(m,"sandstone_normal",.30f);
        else if(name.find("Ward plaster")==0) configurePack(m,"concrete_white",.26f);
        else if(name=="Ward oak") configurePack(m,"planks_spruce",.44f);
        else if(name=="Ward iron") configurePack(m,"iron_block",.29f);
        else if(name.find("Skiff oak")==0) configurePack(m,"planks_spruce",.38f);
        else if(name=="Skiff canvas") configure(m,"fabric");
        else if(name.find("Castle mosaic")==0)
            m.SetEmissiveColor({color.x,color.y,color.z,.34f});
        else if(name.find("Castle cloth")==0) configure(m,"fabric");
        else if(name.find("Castle stained glass")==0){
            m.SetBaseColor({color.x,color.y,color.z,.68f});
            m.userBlendMode=wi::enums::BLENDMODE_ALPHA;
            m.SetTransmissionAmount(.57f);
            m.SetRefractionAmount(.012f);
            m.SetEmissiveColor({color.x,color.y,color.z,.11f});
            m.SetCastShadow(false);
        }
        else if(name.find("Creek leaves")==0||name=="Creek fern"){
            m.userdata.x=105;
            m.SetSubsurfaceScatteringColor({.28f,.44f,.16f});
            if(name=="Creek fern")m.SetBaseColor({color.x*.66f,color.y*.74f,color.z*.65f,1.f});
        }
        else if(name=="Naidan warm yellow") m.SetRoughness(std::max(rough,.69f));
        else if(name=="Harbor glass"){
            m.SetBaseColor({.42f,.53f,.59f,.21f});
            m.userBlendMode=wi::enums::BLENDMODE_ALPHA;
            m.SetCastShadow(false);
        }
        else if(name=="Water"){
            m.SetBaseColor({.37f,.52f,.55f,.43f});
            m.SetRoughness(.26f);m.SetMetalness(0);
            m.userBlendMode=wi::enums::BLENDMODE_ALPHA;
            m.SetCastShadow(false);
            waterNormal(m,.32f,{.013f,.08f});
        }
        else if(name=="Foam"){
            m.SetBaseColor({.56f,.68f,.70f,1});
            m.SetEmissiveColor({0,0,0,0});
            m.SetCastShadow(false);
        }
        else if(name.find("Bark")!=std::string::npos){
            // Retain sky irradiance on vegetation where the traced bounce is occluded.
            m.userdata.x=95;
            configure(m,"bark");
            m.SetNormalMapStrength(.74f);
            m.SetBaseColor({color.x*1.5f,color.y*1.45f,color.z*1.4f,color.w});
        }
        else if((name.find("Pilot")==0&&name!="PilotSkin")||name=="Canvas"||name=="Cloth")configure(m,"fabric");
        else if(name.find("Canopy")==0||name=="Spruce needle cards"){
            m.userdata.x=105;
            const bool spruce=name=="Spruce needle cards";
            if(configurePack(m,spruce?"spruce_needles":"ivy_leaves",spruce?.38f:.52f)){
                m.SetAlphaRef(.80f);
                const float gain=spruce?1.f:std::clamp(color.y*5.f,.55f,1.f);
                m.SetBaseColor(spruce?XMFLOAT4(.43f,.62f,.37f,1):XMFLOAT4(.81f*gain,gain,.83f*gain,1));
            }
            m.SetSubsurfaceScatteringColor(XMFLOAT3(.23f,.41f,.13f));
        }
        else if(name.find("Needles")!=std::string::npos||name.find("Grass")!=std::string::npos||name=="Flower") {
            if(name.find("Needles")!=std::string::npos)m.userdata.x=105;
            m.SetSubsurfaceScatteringColor(XMFLOAT3(.23f,.41f,.13f));
        }
        materials[name]=e;return e;
    }
    bool configurePack(MaterialComponent& m, const char* texture,float strength){
        const auto stem=std::string("Assets/UltimateImmersion/")+texture;
        return configureSurfaceMaps(m,stem+".png",stem+"_n.png",strength);
    }
    bool configureSurfaceMaps(MaterialComponent& m,const std::string& colorPath,const std::string& normalPath,float strength){
        using wi::resourcemanager::Flags;
        const auto color=wi::resourcemanager::Load(colorPath,Flags::IMPORT_BLOCK_COMPRESSED);
        const auto normal=wi::resourcemanager::Load(normalPath,Flags::IMPORT_BLOCK_COMPRESSED|Flags::IMPORT_NORMALMAP);
        if (!color.IsValid()||!color.GetTexture().IsValid()||
            !normal.IsValid()||!normal.GetTexture().IsValid()) return false;
        m.textures[MaterialComponent::BASECOLORMAP].name=colorPath;
        m.textures[MaterialComponent::BASECOLORMAP].resource=color;
        m.textures[MaterialComponent::NORMALMAP].name=normalPath;
        m.textures[MaterialComponent::NORMALMAP].resource=normal;
        m.SetNormalMapStrength(strength);
        return true;
    }
    void configure(MaterialComponent& m,const std::string& texture){
        const auto base="Assets/"+texture+"_color."+(texture=="grass"||texture=="stone"?"jpg":"png");
        const auto normal="Assets/"+texture+"_normal."+(texture=="grass"||texture=="stone"?"jpg":"png");
        m.textures[MaterialComponent::BASECOLORMAP].name=base;
        m.textures[MaterialComponent::BASECOLORMAP].resource=wi::resourcemanager::Load(base);
        m.textures[MaterialComponent::NORMALMAP].name=normal;
        m.textures[MaterialComponent::NORMALMAP].resource=wi::resourcemanager::Load(normal);
        m.SetNormalMapStrength(.47f);
    }
    void waterNormal(MaterialComponent& m,float strength,XMFLOAT2 flow,const char* path="Assets/water_normal.png"){
        auto& normal=m.textures[MaterialComponent::NORMALMAP];
        normal.name=path;
        normal.resource=wi::resourcemanager::Load(normal.name);
        m.SetNormalMapStrength(strength);
        m.texAnimDirection=flow;
        m.texAnimFrameRate=32;
    }
    void part(MeshComponent& m,Entity mat,const std::vector<XMFLOAT3>& pos,const std::vector<XMFLOAT3>& normal,
              const std::vector<uint32_t>& ids,const std::vector<XMFLOAT2>* uv=nullptr){
        MeshComponent::MeshSubset subset;
        subset.materialID=mat;
        subset.indexOffset=uint32_t(m.indices.size());subset.indexCount=uint32_t(ids.size());
        const uint32_t offset=uint32_t(m.vertex_positions.size());
        m.subsets.push_back(subset);
        m.vertex_positions.insert(m.vertex_positions.end(),pos.begin(),pos.end());
        m.vertex_normals.insert(m.vertex_normals.end(),normal.begin(),normal.end());
        for(size_t i=0;i<pos.size();++i){
            const auto p=pos[i]; const auto n=normal[i];
            if(uv)m.vertex_uvset_0.push_back((*uv)[i]);
            else if(std::abs(n.y)>.57f)m.vertex_uvset_0.emplace_back(p.x*.37f,p.z*.37f);
            else if(std::abs(n.x)>std::abs(n.z))m.vertex_uvset_0.emplace_back(p.z*.52f,p.y*.37f);
            else m.vertex_uvset_0.emplace_back(p.x*.52f,p.y*.37f);
        }
        for(auto i:ids)m.indices.push_back(offset+i);
    }
    void plantPart(MeshComponent& mesh,Entity original,const std::string& name,
                   const std::vector<XMFLOAT3>& positions,const std::vector<XMFLOAT3>& normals,
                   const std::vector<uint32_t>& indices){
        if(name.find("Canopy")==0){
            std::vector<XMFLOAT2> uv(positions.size(),{.5f,.5f});
            for(size_t i=0;i<indices.size();){
                const auto a=indices[i],b=indices[i+1],c=indices[i+2];
                if(i+5<indices.size()&&a==indices[i+3]&&c==indices[i+4]){
                    uv[a]={0,1};uv[b]={0,0};uv[c]={1,0};uv[indices[i+5]]={1,1};
                    i+=6;
                }else{
                    uv[a]={0,1};uv[b]={.5f,0};uv[c]={1,1};
                    i+=3;
                }
            }
            part(mesh,original,positions,normals,indices,&uv);
            return;
        }
        std::vector<uint32_t> uses(positions.size());
        for(auto index:indices)++uses[index];
        std::vector<XMFLOAT3> cardPositions,cardNormals;
        std::vector<XMFLOAT2> cardUV;
        std::vector<uint32_t> cardFaces,otherFaces;
        for(size_t i=0;i<indices.size();){
            // Each fan consists of two triangles with four vertices shared only by that fan.
            const auto a=indices[i],b=indices[i+1],c=indices[i+2];
            if(i+5<indices.size()&&b==indices[i+3]&&c==indices[i+5]&&
               uses[a]==1&&uses[b]==2&&uses[c]==2&&uses[indices[i+4]]==1){
                const auto first=uint32_t(cardPositions.size());
                for(auto index:{a,b,c,indices[i+4]}){
                    cardPositions.push_back(positions[index]);
                    cardNormals.push_back(normals[index]);
                }
                cardUV.insert(cardUV.end(),{{.5f,1},{0,.50f},{1,.50f},{.5f,0}});
                cardFaces.insert(cardFaces.end(),{first,first+1,first+2,first+1,first+3,first+2});
                i+=6;
            }else{
                otherFaces.insert(otherFaces.end(),{a,b,c});
                i+=3;
            }
        }
        if(!otherFaces.empty())part(mesh,original,positions,normals,otherFaces);
        if(!cardFaces.empty()){
            const auto needle=material("Spruce needle cards",{.11f,.19f,.07f,1},.82f);
            part(mesh,needle,cardPositions,cardNormals,cardFaces,&cardUV);
        }
    }
    void finish(MeshComponent& mesh){mesh.SetDoubleSided(true);mesh.SetDoubleSidedShadow(true);mesh.CreateRenderData();}
    Entity object(const std::string& name,Entity mesh,float3 p,float scale=1){
        const auto e=scene.Entity_CreateObject(name);
        scene.objects.GetComponent(e)->meshID=mesh;
        pose(e,p,0,scale);return e;
    }
    void pose(Entity e,float3 p,float yaw=0,float scale=1,float roll=0,float sway=0){
        auto& t=*scene.transforms.GetComponent(e);
        t.ClearTransform();
        t.scale_local={scale,scale,scale};
        XMStoreFloat4(&t.rotation_local,XMQuaternionRotationRollPitchYaw(sway,yaw,roll));
        t.translation_local=dx(p+float3(0,RenderHeight,0));t.SetDirty();
    }
    bool pack(const char* file){
        std::ifstream f(file,std::ios::binary);
        auto read=[&](auto& x){return bool(f.read(reinterpret_cast<char*>(&x),sizeof(x)));};
        auto str=[&](){uint32_t n;if(!read(n)||n>128)return std::string();std::string s(n,' ');f.read(s.data(),n);return s;};
        char signature[8];uint32_t count;
        if(!read(signature)||!read(count)||count>100)return false;
        const std::string_view version(signature,8);
        const bool compact=version=="QXDRIFT3";
        const bool hasUV=version=="QXDRIFT4";
        if(!compact&&!hasUV&&version!="QXDRIFT2")return false;
        for(uint32_t i=0;i<count;++i){
            const auto name=str();uint32_t subsets;if(name.empty()||!read(subsets)||subsets>300)return false;
            Entity entity=scene.Entity_CreateMesh(name);
            auto& mesh=*scene.meshes.GetComponent(entity);
            for(uint32_t j=0;j<subsets;++j){
                const auto mat=str();float p[6];uint32_t vs,is;
                if(mat.empty()||!read(p)||!read(vs)||!read(is)||vs>900000||is>3000000)return false;
                std::vector<XMFLOAT3> positions(vs),normals(vs);std::vector<uint32_t> indices(is);
                std::vector<XMFLOAT2> uv(hasUV?vs:0);
                if(compact){
                    float box[6];if(!read(box))return false;
                    for(auto& pos:positions){
                        uint16_t a[3];if(!read(a))return false;
                        pos={box[0]+box[3]*a[0]/65535.f,box[1]+box[4]*a[1]/65535.f,box[2]+box[5]*a[2]/65535.f};
                    }
                    for(auto& normal:normals){
                        uint32_t value;if(!read(value))return false;
                        normal=dx(normalize(float3((value&1023)*2.f/1023-1,((value>>10)&1023)*2.f/1023-1,((value>>20)&1023)*2.f/1023-1)));
                    }
                }else{
                    for(uint32_t v=0;v<vs;++v)
                        if(!read(positions[v])||!read(normals[v])||(hasUV&&!read(uv[v])))return false;
                }
                if(compact&&vs<=65536){
                    for(auto& index:indices){uint16_t v;if(!read(v))return false;index=v;}
                }else if(!f.read(reinterpret_cast<char*>(indices.data()),is*sizeof(uint32_t)))return false;
                if(indices.size()%3!=0||
                   std::any_of(indices.begin(),indices.end(),[vs](uint32_t index){return index>=vs;})) return false;
                if(name=="SM_Falls_Terrain"){
                    for(size_t i=0;i<positions.size();++i){
                        auto& p=positions[i];
                        if(std::abs(p.y)>.025f)continue;
                        const float cut=headwaterCut(p.x,p.z);
                        if(cut<=0)continue;
                        p.y-=cut;
                        normals[i]=dx(normalize(float3(
                            headwaterCut(p.x+.07f,p.z)-headwaterCut(p.x-.07f,p.z),.14f,
                            headwaterCut(p.x,p.z+.07f)-headwaterCut(p.x,p.z-.07f))));
                    }
                }
                const bool grass=mat.find("Grass")==0||mat=="Flower"||mat=="Alpine flower";
                if(name=="ValleyProps"&&(clearCastle||clearWard||grass)){
                    size_t out=0;
                    for(size_t i=0;i<indices.size();i+=3){
                        const auto a=positions[indices[i]],b=positions[indices[i+1]],c=positions[indices[i+2]];
                        const float3 center={(a.x+b.x+c.x)/3,0,(a.z+b.z+c.z)/3};
                        if((grass&&clearedGround(center))||(clearCastle&&castleClearing(center))||
                            (clearWard&&wardClearing(center)))continue;
                        for(size_t j=0;j<3;++j)indices[out++]=indices[i+j];
                    }
                    indices.resize(out);
                    if(indices.empty())continue;
                }
                const auto materialID=material(mat,{p[0],p[1],p[2],1},p[3],p[4],p[5]);
                if(mat.find("Canopy")==0||mat=="PineNeedlesLight")
                    plantPart(mesh,materialID,mat,positions,normals,indices);
                else part(mesh,materialID,positions,normals,indices,hasUV?&uv:nullptr);
            }
            finish(mesh);meshes[name]=entity;
        }
        return true;
    }
    Entity make(const std::string& name,Entity mat,const std::vector<XMFLOAT3>& p,const std::vector<XMFLOAT3>& n,
                const std::vector<uint32_t>& f,const std::vector<XMFLOAT2>* uv=nullptr){
        Entity id=scene.Entity_CreateMesh(name);auto& mesh=*scene.meshes.GetComponent(id);
        part(mesh,mat,p,n,f,uv);finish(mesh);return id;
    }
    void valleyFloor(Entity turf,Entity riverbank){
        constexpr int cols=238,rows=470;
        constexpr float minX=-34,maxX=248,minZ=HarborNorth,maxZ=RiverNorth;
        const std::string name="Walkable valley floor";
        std::vector<XMFLOAT3> p,n;std::vector<uint32_t> grass,soil,gravel,bedrock;
        for(int j=0;j<=rows;++j)for(int i=0;i<=cols;++i){
            constexpr int west=83, bed=44, east=cols-west-bed;
            const float z=minZ+(maxZ-minZ)*j/rows;
            const float bankWidth=7.6f+.44f*std::sin(z*.38f)+.22f*std::sin(z*.73f);
            const float left=riverX(z)-bankWidth,right=riverX(z)+bankWidth;
            const float x=i<west ? minX+(left-minX)*i/west :
                          i<west+bed ? left+(right-left)*(i-west)/bed :
                          right+(maxX-right)*(i-west-bed)/east;
            p.emplace_back(x,surface(x,z),z);
            n.push_back(dx(normalize(float3(surface(x-.4f,z)-surface(x+.4f,z),.8f,
                                           surface(x,z-.4f)-surface(x,z+.4f)))));
            if(i<cols && j<rows){
                const uint32_t a=j*(cols+1)+i,b=a+cols+1;
                auto& triangles=i<west||i>=west+bed?grass:p.back().y>=HarborWaterY+.13f?soil:
                    p.back().y<HarborWaterY-1.18f?bedrock:gravel;
                triangles.insert(triangles.end(),{a,a+1,b,a+1,b+1,b});
            }
        }
        const Entity id=scene.Entity_CreateMesh(name);
        auto& mesh=*scene.meshes.GetComponent(id);
        part(mesh,turf,p,n,grass);
        const auto subset=[&](Entity mat,const std::vector<uint32_t>& indices){
            MeshComponent::MeshSubset patch;
            patch.materialID=mat;
            patch.indexOffset=uint32_t(mesh.indices.size());patch.indexCount=uint32_t(indices.size());
            mesh.subsets.push_back(patch);
            mesh.indices.insert(mesh.indices.end(),indices.begin(),indices.end());
        };
        subset(riverbank,soil);
        subset(material("River shallows gravel",{.73f,.69f,.56f,1},.66f),gravel);
        subset(material("River stone bed",{.62f,.66f,.62f,1},.79f),bedrock);
        finish(mesh);
        object(name,id,{});
    }
    void walkingTrail(){
        const Entity dirt=material("Expedition soil",{.62f,.57f,.48f,1},.96f);
        std::vector<XMFLOAT3> p,n;
        std::vector<uint32_t> faces;
        for(int row=0;row<=290;++row){
            const float z=-53.f+row*.40f;
            const float center=trailX(z);
            const float width=1.04f+.14f*std::sin(z*.53f);
            for(int column=0;column<=8;++column){
                const float x=center+width*(column*.25f-1.f);
                p.emplace_back(x,surface(x,z)+.057f,z);
                n.push_back(dx(normalize(float3(surface(x-.25f,z)-surface(x+.25f,z),.5f,
                                               surface(x,z-.25f)-surface(x,z+.25f)))));
                if(row<290&&column<8){
                    const auto index=uint32_t(row*9+column);
                    faces.insert(faces.end(),{index,index+1,index+9,index+1,index+10,index+9});
                }
            }
        }
        const Entity path=object("Valley footpath",make("Valley footpath",dirt,p,n,faces),{});
        scene.objects.GetComponent(path)->SetCastShadow(false);
    }
    Entity harborCoast(){
        const auto xs=harborAxis(HarborWest,{{-300.f,160.f},{-68.f,8.f},{177.f,.80f},{445.f,7.f},{HarborEast,160.f}});
        const auto zs=harborAxis(HarborSouth,{{-580.f,150.f},{-320.f,6.f},{-151.f,.78f},{HarborNorth,4.f}});
        const int cols=int(xs.size())-1,rows=int(zs.size())-1;
        std::vector<XMFLOAT3> points,normals;
        std::vector<uint32_t> meadow,beach;
        points.reserve((cols+1)*(rows+1));normals.reserve(points.capacity());
        for(int row=0;row<=rows;++row){
            const float z=zs[row];
            for(int col=0;col<=cols;++col){
                const float x=xs[col];
                points.emplace_back(x,harborFloor(x,z),z);
                normals.push_back(dx(normalize(float3(harborFloor(x-.45f,z)-harborFloor(x+.45f,z),.90f,
                                                     harborFloor(x,z-.45f)-harborFloor(x,z+.45f)))));
                if(row==rows||col==cols)continue;
                auto& indices=harborFloor((x+xs[col+1])*.5f,(z+zs[row+1])*.5f)<HarborWaterY+.83f?beach:meadow;
                const uint32_t i=row*(cols+1)+col,j=i+cols+1;
                indices.insert(indices.end(),{i,i+1,j,i+1,j+1,j});
            }
        }
        const Entity coast=scene.Entity_CreateMesh("Harbor coast and sea floor");
        auto& mesh=*scene.meshes.GetComponent(coast);
        part(mesh,material("Valley turf",{.216f,.28f,.116f,1},.95f),points,normals,meadow);
        MeshComponent::MeshSubset sand;
        sand.materialID=material("Harbor sand",{.62f,.56f,.40f,1},.93f);
        sand.indexOffset=uint32_t(mesh.indices.size());sand.indexCount=uint32_t(beach.size());
        mesh.subsets.push_back(sand);
        mesh.indices.insert(mesh.indices.end(),beach.begin(),beach.end());
        finish(mesh);
        return object("Harbor coast and sea floor",coast,{});
    }

    Entity levelWaterMaterial(const char* name,float roughness){
        const auto water=material(name,{1,1,1,.27f},roughness);
        auto& m=*scene.materials.GetComponent(water);
        m.shaderType=MaterialComponent::SHADERTYPE_WATER;
        m.SetCastShadow(false);
        m.SetUseVertexColors(true);
        // Wicked's water shader applies this spectral extinction to refracted seabed light.
        m.SetExtinctionColor({.04f,.77f,.923f,1.f});
        m.refraction=.036f;
        waterNormal(m,.62f,{.027f,.018f},"Assets/harbor_water_normal.png");
        return water;
    }

    Entity harborWater(){
        const auto xs=harborAxis(HarborWest,{{-300.f,200.f},{-68.f,12.f},{177.f,1.65f},{445.f,10.f},{HarborEast,200.f}});
        const auto zs=harborAxis(HarborSouth,{{-580.f,180.f},{-320.f,8.f},{-151.f,1.65f},{HarborNorth,5.f}});
        const int cols=int(xs.size())-1,rows=int(zs.size())-1;
        const auto water=levelWaterMaterial("Harbor sea",.073f);
        std::vector<XMFLOAT3> points,normals;
        std::vector<XMFLOAT2> uv;
        std::vector<uint32_t> indices;
        const Entity id=scene.Entity_CreateMesh("Depth-colored sea surface");
        auto& mesh=*scene.meshes.GetComponent(id);
        for(int row=0;row<=rows;++row){
            const float z=zs[row];
            for(int col=0;col<=cols;++col){
                const float x=xs[col];
                points.emplace_back(x,HarborWaterY,z);
                normals.emplace_back(0.f,1.f,0.f);
                uv.push_back(waterUV(x,z));
                const float depth=std::max(0.f,HarborWaterY-harborFloor(x,z));
                mesh.vertex_colors.push_back(waterTint(depth,1.f));
                if(row==rows||col==cols)continue;
                const uint32_t i=row*(cols+1)+col,j=i+cols+1;
                // Terrain occludes the water; omit tiles fully inland to avoid selecting a false reflection plane.
                const float corner=std::min({harborFloor(x,z),harborFloor(xs[col+1],z),
                    harborFloor(x,zs[row+1]),harborFloor(xs[col+1],zs[row+1])});
                if(corner<HarborWaterY+.26f)indices.insert(indices.end(),{i,i+1,j,i+1,j+1,j});
            }
        }
        part(mesh,water,points,normals,indices,&uv);
        finish(mesh);
        return object("Depth-colored sea surface",id,{});
    }

    Entity galaxy(){
        const Entity id=material("Milky Way",{1,1,1,0});
        auto& m=*scene.materials.GetComponent(id);
        m.shaderType=MaterialComponent::SHADERTYPE_UNLIT;
        m.userBlendMode=wi::enums::BLENDMODE_ADDITIVE;
        m.SetCastShadow(false);
        auto& map=m.textures[MaterialComponent::BASECOLORMAP];
        map.name="Assets/milky_way.png";
        map.resource=wi::resourcemanager::Load(map.name,wi::resourcemanager::Flags::IMPORT_BLOCK_COMPRESSED);
        constexpr int width=112,height=20;
        std::vector<XMFLOAT3> points,normals;
        std::vector<XMFLOAT2> uv;
        std::vector<uint32_t> faces;
        for(int y=0;y<=height;++y)
            for(int x=0;x<=width;++x){
                const float u=float(x)/width,v=float(y)/height;
                const float azimuth=-3.93f+3.45f*u;
                const float center=.13f+.22f*std::sin((azimuth+2.6f)*1.28f);
                const float altitude=center+(.5f-v)*.82f;
                const float3 normal(std::cos(azimuth)*std::cos(altitude),std::sin(altitude),
                                    std::sin(azimuth)*std::cos(altitude));
                points.push_back(dx(normal*830.f));
                normals.push_back(dx(normal*(-1.f)));
                uv.emplace_back(u,v);
                if(x<width&&y<height){
                    const uint32_t a=y*(width+1)+x,b=a+width+1;
                    faces.insert(faces.end(),{a,b,a+1,a+1,b,b+1});
                }
            }
        return object("Milky Way sky band",make("Milky Way sky band",id,points,normals,faces,&uv),{});
    }

    Entity lighthouseCone(float3 center){
        const auto mat=material("Lighthouse haze",{.86f,.73f,.54f,0});
        auto& color=*scene.materials.GetComponent(mat);
        color.shaderType=MaterialComponent::SHADERTYPE_UNLIT;
        color.userBlendMode=wi::enums::BLENDMODE_ADDITIVE;
        color.SetUseVertexColors(true);
        color.SetCastShadow(false);
        const auto id=scene.Entity_CreateMesh("Lighthouse beam haze");
        auto& mesh=*scene.meshes.GetComponent(id);
        std::vector<XMFLOAT3> points,normals;
        std::vector<uint32_t> faces;
        constexpr float samples[]={1.65f,8.f,23.f,48.f,83.f,124.f,158.f};
        constexpr uint8_t fade[]={31,24,17,12,7,3,0};
        constexpr int segments=26;
        for(size_t ring=0;ring<std::size(samples);++ring)
            for(int i=0;i<=segments;++i){
                const float a=i*2*Pi/segments,length=samples[ring],radius=.25f+length*.097f;
                points.emplace_back(length,std::sin(a)*radius-.042f*length,std::cos(a)*radius);
                normals.emplace_back(0.f,std::sin(a),std::cos(a));
                mesh.vertex_colors.push_back(wi::Color(255,255,255,fade[ring]).rgba);
                if(ring+1<std::size(samples)&&i<segments){
                    const auto a0=uint32_t(ring*(segments+1)+i),b=a0+segments+1;
                    faces.insert(faces.end(),{a0,a0+1,b,b,a0+1,b+1});
                }
            }
        part(mesh,mat,points,normals,faces);
        finish(mesh);
        return object("Lighthouse beam haze",id,center);
    }
    Entity river(){
        constexpr int columns=46,rows=470;
        constexpr float halfWidth=11.5f;
        const auto id=scene.Entity_CreateMesh("Glacial valley river");
        auto& mesh=*scene.meshes.GetComponent(id);
        const auto materialID=levelWaterMaterial("River depth water",.105f);
        std::vector<XMFLOAT3> points,normals;
        std::vector<XMFLOAT2> uv;
        std::vector<float> depths;
        std::vector<uint32_t> faces;
        for(int row=0;row<=rows;++row){
            const float z=HarborNorth+(RiverNorth-HarborNorth)*row/rows;
            const float mouth=std::clamp(1.f-(z-HarborNorth)/34.f,0.f,1.f);
            const float seaBlend=mouth*mouth*(3.f-2.f*mouth);
            for(int col=0;col<=columns;++col){
                const float x=riverX(z)+halfWidth*(2.f*col/columns-1.f);
                const float depth=HarborWaterY-surface(x,z);
                points.emplace_back(x,HarborWaterY,z);
                normals.emplace_back(0.f,1.f,0.f);
                uv.push_back(waterUV(x,z));
                depths.push_back(depth);
                mesh.vertex_colors.push_back(waterTint(std::max(0.f,depth),seaBlend));
            }
        }
        for(int row=0;row<rows;++row)
            for(int col=0;col<columns;++col){
                const uint32_t a=row*(columns+1)+col,b=a+columns+1;
                // Let the real riverbank occlude partially wet cells at the shoreline.
                if(std::max({depths[a],depths[a+1],depths[b],depths[b+1]})>-.14f)
                    faces.insert(faces.end(),{a,b,a+1,b,b+1,a+1});
            }
        part(mesh,materialID,points,normals,faces,&uv);
        finish(mesh);
        return object("Glacial valley river",id,{});
    }
    Entity headwater(){
        // An elevated stream cannot request the single planar reflection shared by the sea and floodplain.
        const auto materialID=material("Waterfall headwater",{.90f,1.f,.97f,1},.125f);
        auto& m=*scene.materials.GetComponent(materialID);
        m.userBlendMode=wi::enums::BLENDMODE_ALPHA;
        m.SetUseVertexColors(true);
        m.SetTransmissionAmount(.78f);
        m.SetCastShadow(false);
        m.refraction=.008f;
        waterNormal(m,.38f,{.044f,.010f},"Assets/harbor_water_normal.png");
        const auto id=scene.Entity_CreateMesh("Waterfall headwater");
        auto& mesh=*scene.meshes.GetComponent(id);
        std::vector<XMFLOAT3> points,normals;
        std::vector<XMFLOAT2> uv;
        std::vector<uint32_t> faces;
        constexpr int slices=148,width=18;
        for(int row=0;row<=slices;++row)
            for(int col=0;col<=width;++col){
                const float x=HeadwaterStart+(HeadwaterEnd-HeadwaterStart)*row/slices;
                const float z=headwaterZ(x)+1.78f*(2.f*col/width-1.f);
                const float depth=std::max(0.f,headwaterCut(x,z)+HeadwaterLevel);
                const float absorption=1.f-std::exp(-depth*2.15f);
                points.emplace_back(x,HeadwaterLevel,z);
                normals.emplace_back(0.f,1.f,0.f);
                uv.emplace_back(x*.41f,z*.37f);
                mesh.vertex_colors.push_back(wi::Color(uint8_t(248-100*absorption),
                    uint8_t(252-14*absorption),uint8_t(246-34*absorption),uint8_t(130*absorption)).rgba);
                if(row<slices&&col<width){
                    const uint32_t a=row*(width+1)+col,b=a+width+1;
                    faces.insert(faces.end(),{a,a+1,b,b,a+1,b+1});
                }
            }
        part(mesh,materialID,points,normals,faces,&uv);
        finish(mesh);
        return object("Waterfall headwater",id,kIslands[1]);
    }
    void mountains(){
        const Entity rock=material("Alpine rock",{.32f,.36f,.39f,1},.88f);
        const Entity snow=material("Alpine snow",{.78f,.85f,.92f,1},.83f);
        std::mt19937 rng(92837);
        const auto random=[&](){return std::generate_canonical<float,16>(rng);};
        for(int mountain=0;mountain<10;++mountain){
            const float cx=-238+mountain*69.f,cz=295+random()*165;
            const float height=78+random()*117,radius=65+random()*52;
            const float drift=(random()-.5f)*radius*.80f;
            const float phase=random()*2*Pi;
            constexpr int rings=54,sectors=152;
            const auto point=[&](float t,float a){
                const float ridge=.16f*std::cos(a*3+phase)+.12f*std::cos(a*7-phase+t*3.f)
                    +.068f*std::cos(a*13+t*5.f)+.032f*std::cos(a*29-t*7.f);
                const float shoulder=4*t*(1-t);
                const float reach=radius*std::max(.003f,t)*(1+.24f*std::cos(a*2+phase)+ridge*.30f);
                const float climb=std::pow(1-t,1.33f)+shoulder*(.12f+ridge*.65f);
                const float strata=1.30f*std::sin(t*78.f+a*9.f)*shoulder;
                return float3(cx+std::cos(a)*reach+drift*(1-t),
                              -41+height*climb+strata,cz+std::sin(a)*reach*.78f);
            };
            std::vector<XMFLOAT3> p,n;std::vector<uint32_t> lower,upper;
            for(int row=0;row<=rings;++row)for(int side=0;side<sectors;++side){
                const float t=float(row)/rings,a=2*Pi*side/sectors;
                p.push_back(dx(point(t,a)));
                const auto radial=dx(point(std::min(1.f,t+.005f),a)-point(std::max(.003f,t-.005f),a));
                const auto angular=dx(point(std::max(t,.01f),a+.009f)-point(std::max(t,.01f),a-.009f));
                XMFLOAT3 normal;
                XMStoreFloat3(&normal,XMVector3Normalize(XMVector3Cross(XMLoadFloat3(&angular),XMLoadFloat3(&radial))));
                n.push_back(normal);
            }
            for(int row=0;row<rings;++row)for(int side=0;side<sectors;++side){
                const uint32_t a=row*sectors+side,b=row*sectors+(side+1)%sectors;
                const float angle=2*Pi*(side+.5f)/sectors;
                const auto addFace=[&](uint32_t i,uint32_t j,uint32_t k){
                    const float altitude=((p[i].y+p[j].y+p[k].y)/3.f+41)/height;
                    const float slope=(n[i].y+n[j].y+n[k].y)/3.f;
                    const float snowline=.45f+.104f*std::sin(4*angle+phase)+.032f*std::sin(9*angle+row*.12f);
                    const float snowSlope=.53f-.40f*std::clamp((altitude-.35f)*2.1f,0.f,1.f);
                    auto& faces=altitude>snowline&&slope>snowSlope ? upper : lower;
                    faces.insert(faces.end(),{i,j,k});
                };
                addFace(a,b,a+sectors);
                addFace(b,b+sectors,a+sectors);
            }
            const Entity e=scene.Entity_CreateMesh("Layered snowy peak");
            auto& mesh=*scene.meshes.GetComponent(e);
            part(mesh,rock,p,n,lower);part(mesh,snow,p,n,upper);finish(mesh);object("Snow range",e,{});
        }
    }
};

struct RidgePath : wi::RenderPath3D {
    enum class RayMode { Off, Shadows, Balanced, Full };
    enum class Upscale { Off, Quality, Balanced, Performance };
    enum class Interaction { None, Launch, Garden, Altar, Chime1, Chime2, Chime3, Portal, Return, Seed1, Seed2, Seed3 };

    Scene world;
    CameraComponent eye;
    Art art{world};
    Course course;
    Expedition expedition;
    CollisionWorld bounds;
    Entity sun{},moon{},pilot{},glider{};
    std::vector<Entity> birds,rainbows,trailLights;
    std::array<Entity,6> bells{};
    std::array<Entity,3> seeds{},flowers{};
    std::array<Entity,kGlideGates.size()> glideRings{};
    Entity hiddenIsland{},hiddenGate{},hiddenMarker{},landingHalo{};
    std::array<Entity,2> guideWings{};
    struct HarborLamp { Entity entity; float nightIntensity; };
    std::vector<HarborLamp> harborLamps;
    std::vector<HarborLamp> creekLamps;
    Entity creekDoor{};
    float3 creekCottage{}, creekHinge{};
    size_t creekDoorSolid=0;
    bool creekDoorOpen=false;
    float creekDoorAngle=0;
    enum class CastleAction { None, Gate, Inscription, Blue, Gold, Violet, Lift, Bell,
        KeepLift, Seal1, Seal2, Seal3, Lens, East1, East2, East3, Crown };
    struct CastleLamp { Entity entity; float day; float night; };
    std::vector<CastleLamp> castleLamps;
    std::vector<CastleLamp> chapelLamps;
    Entity chapelDetail{},chapelDistant{};
    bool chapelNearby=true,forceChapelDetail=false;
    struct WardSurface {float left,right,front,back,nearY,farY;};
    struct WardSignal {float3 position; Entity lamp{},material{};};
    std::vector<WardSurface> wardSurfaces;
    std::array<WardSignal,5> wardSignals{};
    unsigned wardProgress=0;
    bool wardOverview=false;
    QixinReading qixin;
    std::string qixinStatus;
    std::array<Entity,3> castlePrisms{}, castlePrismLights{};
    std::array<float,3> castlePrismAngles{};
    Entity castleGate{}, castleLift{}, castleBeacon{};
    float3 castleBase{};
    size_t castleGateSolid=0;
    unsigned castleRelay=0;
    float castleGateHeight=0,castleLiftHeight=0,castleLiftGoal=0;
    bool castleGateOpen=false,castleRiding=false,castleBellRung=false;
    struct TowerGate { Entity object; size_t collider; };
    std::array<TowerGate,KeepFloorCount> keepGates{};
    std::array<Entity,3> keepSealLights{},eastLights{};
    Entity keepLift{},keepLens{},keepLensLight{},keepCrownLight{},keepCrownSignal{};
    unsigned keepSeals=0,eastStage=0,lensNotch=0;
    float keepLiftY=CastleLookoutHeight,keepGoal=CastleLookoutHeight,lensAngle=0,eastTime=0;
    bool keepRiding=false,keepCrowned=false,eastComplete=false,keepOverview=false,manualRayMode=false;
    wi::audio::Sound castleChime;
    wi::audio::SoundInstance castleChimePlayback;
    Entity beaconLight{},beaconHaze{},milkyWay{};
    float3 lighthouseLamp{};
    float beaconAngle=0;
    float yaw=1.86f,pitch=.14f,cycle=kDayPreview;
    float gait=0;
    bool jumpLast=false, ready=false, verification=false;
    Upscale upscale=Upscale::Off;
    float nativeMipBias=0, averageFrameTime=0;
    int displayFps=0;
    float fpsRefresh=0;
    bool timeRunning=true, harborOverview=false;
    RayMode rayMode=RayMode::Off;
    std::string message;
    std::string notice;
    float noticeTime=0;

    void resetHistory(){
        temporalAAResources.frame=0;
        rtshadowResources.frame=0;
        rtaoResources.frame=0;
        rtdiffuseResources.frame=0;
        rtreflectionResources.frame=0;
        ssrResources.frame=0;
        fsr2Resources.fsr2_constants.frameIndex=0;
    }

    void DXR(RayMode mode) {
        const bool supported=wi::graphics::GetDevice()->CheckCapability(wi::graphics::GraphicsDeviceCapability::RAYTRACING);
        rayMode=supported?mode:RayMode::Off;
        const bool raytracedShadows=rayMode!=RayMode::Off;
        const bool full=rayMode==RayMode::Full;
        const bool reflections=full||rayMode==RayMode::Balanced;
        wi::renderer::SetShadowsEnabled(true);
        wi::renderer::SetScreenSpaceShadowsEnabled(false);
        wi::renderer::SetRaytracedShadowsEnabled(raytracedShadows);
        if(!raytracedShadows){
            rtShadow={};
            rtshadowResources={};
        }
        if(reflections){
            setRaytracedReflectionsQuality(full?wi::renderer::PostProcessQuality::High:
                wi::renderer::PostProcessQuality::Medium);
            setRaytracedReflectionsRange(full?585.f:140.f);
            setReflectionRoughnessCutoff(full?.72f:.52f);
            setSSREnabled(false);
            setRaytracedReflectionsEnabled(true);
        }else{
            setReflectionRoughnessCutoff(.6f);
            setRaytracedReflectionsEnabled(false);
            setSSREnabled(true);
        }
        setRaytracedDiffuseEnabled(false);
        setAORange(full?1.45f:1.f);
        setAOPower(full?.88f:1.f);
        setAO(full?AO_RTAO:AO_HBAO);
        const float planarResolution=full?.94f:reflections?.58f:.68f;
        if(getPlanarReflectionResolutionScale()!=planarResolution)
            setPlanarReflectionQuality(planarResolution,1);

        if(raytracedShadows)world.SetAccelerationStructureUpdateRequested(true);
        resetHistory();
    }

    void setUpscale(Upscale mode){
        upscale=mode;
        if(mode==Upscale::Off){
            setFSR2Enabled(false);
            resolutionScale=1.f;
            auto sampler=wi::renderer::GetSampler(wi::enums::SAMPLER_OBJECTSHADER)->GetDesc();
            sampler.mip_lod_bias=nativeMipBias;
            wi::renderer::ModifyObjectSampler(sampler);
        }else{
            setFSR2Preset(mode==Upscale::Quality?FSR2_Preset::Quality:
                mode==Upscale::Balanced?FSR2_Preset::Balanced:FSR2_Preset::Performance);
            setFSR2Enabled(true);
        }
        resetHistory();
    }

    bool verifyRasterShadows() const {
        return rayMode==RayMode::Off &&
            wi::renderer::IsShadowsEnabled() &&
            !wi::renderer::GetRaytracedShadowsEnabled() &&
            (frameCB.options&OPTION_BIT_RAYTRACED_SHADOWS)==0 &&
            (frameCB.options&OPTION_BIT_DISABLE_SHADOWMAPS)==0 &&
            frameCB.shadow_atlas_resolution.x>1 &&
            !rtShadow.IsValid() && rtshadowResources.frame==0 &&
            getAO()==AO_HBAO && getSSREnabled() &&
            !getRaytracedReflectionEnabled() && !getRaytracedDiffuseEnabled();
    }

    void visible(Entity entity,bool value){
        world.objects.GetComponent(entity)->SetRenderable(value);
    }

    void reflectionEffects(Entity entity){
        auto& object=*world.objects.GetComponent(entity);
        object.SetNotVisibleInReflections(true);
        object.SetCastShadow(false);
    }

    void saveExpedition(){
        if(verification)return;
        if(adventureReady)requestAdventureSave();
        const auto temp=std::filesystem::path(L"Expedition.save."+std::to_wstring(GetCurrentProcessId())+L".tmp");
        std::ofstream out(temp);
        expedition.write(out);
        out.close();
        if(!out||!MoveFileExW(temp.c_str(),L"Expedition.save",MOVEFILE_REPLACE_EXISTING|MOVEFILE_WRITE_THROUGH)){
            DeleteFileW(temp.c_str());
            notify("Progress could not be saved.");
        }
    }

    void notify(std::string text){
        notice=std::move(text);
        noticeTime=5.f;
    }

    bool atCreekDoor() const {
        const auto threshold=creekCottage+float3(0,.10f,2.85f);
        return creekDoor!=wi::ecs::INVALID_ENTITY &&
            horizontalDistance(course.feet,threshold)<2.45f && std::abs(course.feet.y-threshold.y)<1.25f;
    }

    void updateCreekDoor(float dt,bool toggle){
        if(creekDoor==wi::ecs::INVALID_ENTITY)return;
        if(toggle&&atCreekDoor()){
            if(creekDoorOpen&&horizontalDistance(course.feet,creekHinge)<2.05f)
                notify("Step back from the doorway to close it.");
            else creekDoorOpen=!creekDoorOpen;
        }
        const float target=creekDoorOpen?1.72f:0.f;
        if(creekDoorAngle==target)return;
        // Wait for the doorway to clear if the player walks into a closing door.
        if(!creekDoorOpen&&atCreekDoor()&&horizontalDistance(course.feet,creekHinge)<1.98f){
            creekDoorOpen=true;
            return;
        }
        creekDoorAngle+=std::clamp(target-creekDoorAngle,-dt*3.4f,dt*3.4f);
        art.pose(creekDoor,creekHinge,creekDoorAngle);
        bounds.setEnabled(creekDoorSolid,creekDoorAngle<1.04f);
    }

    void buildWoodland(){
        const auto place=[&](const char* label,float3 point,float scale=1.f,float rotation=0.f){
            const auto entity=art.object(label,art.meshes.at(label),point);
            art.pose(entity,point,rotation,scale);
            return entity;
        };
        const float3 bridge{riverX(BridgeZ),BridgeY,BridgeZ};
        place("Creek stone arch",bridge);
        for(const auto side:{-1.f,1.f})
            for(int i=-8;i<=8;++i){
                const float x=i*1.06f;
                bounds.add(bridge+float3(x,bridgeRise(x)-.08f,side*1.82f),{.54f,.21f},.81f,true,false);
            }

        creekCottage=onGround({88,0,-35});
        const auto cabin=[&](float3 offset){return creekCottage+offset;};
        place("Creek cottage",creekCottage);
        creekHinge=cabin({-.842f,0,2.91f});
        creekDoor=place("Creek hinged door",creekHinge);
        creekDoorSolid=bounds.add(cabin({0,.10f,2.91f}),{.80f,.09f},2.05f,true,false);
        for(const auto side:{-1.f,1.f}){
            bounds.add(cabin({side*3.41f,-.20f,0}),{.14f,2.89f},3.75f,true,false);
            bounds.add(cabin({side*2.23f,-.20f,2.79f}),{1.35f,.15f},3.75f,true,false);
        }
        bounds.add(cabin({0,-.20f,-2.8f}),{3.51f,.15f},3.75f,true,false);
        bounds.add(cabin({-1.93f,.10f,-.89f}),{1.f,.54f},.94f,true,false);
        bounds.add(cabin({-2.17f,.10f,.83f}),{.45f,.43f},1.16f,true,false);

        const auto addLamp=[&](const char* name,float3 position,XMFLOAT3 color,float night,float range,bool shadows){
            const auto entity=world.Entity_CreateLight(name,dx(position+float3(0,RenderHeight,0)),
                color,0.f,range,LightComponent::POINT);
            auto& light=*world.lights.GetComponent(entity);
            light.radius=.39f;
            light.SetCastShadow(shadows);
            creekLamps.push_back({entity,night});
        };
        for(const auto side:{-1.f,1.f}){
            const auto base=bridge+float3(side*8.8f,.86f,1.83f);
            const auto fixture=place("Creek arch lantern",base);
            world.objects.GetComponent(fixture)->SetCastShadow(false);
            addLamp("Creek blue bridge lantern",base+float3(-side*.37f,.43f,.48f),{.24f,.68f,1.f},25.f,11.f,true);
        }
        const auto porch=cabin({-1.57f,1.91f,3.10f});
        const auto porchFixture=place("Creek porch lantern",porch,.46f);
        world.objects.GetComponent(porchFixture)->SetCastShadow(false);
        addLamp("Creek amber porch light",porch+float3(0,.12f,.61f),{1.f,.68f,.39f},25.f,10.f,true);
        addLamp("Creek warm cottage interior",cabin({.30f,2.80f,.25f}),{1.f,.75f,.47f},37.f,8.f,true);
        const auto basin=onGround(cabin({5.0f,0,3.0f}));
        place("Creek metal basin",basin);
        bounds.add(basin,{.62f,.62f},.78f,true,false);
        addLamp("Creek violet basin light",basin+float3(.67f,1.04f,-.18f),{.66f,.36f,1.f},18.f,6.f,true);

        std::mt19937 rng(813);
        std::uniform_real_distribution<float> draw(0.f,1.f);
        const auto nearCottage=[&](float3 p){
            return std::abs(p.x-creekCottage.x)<6.5f && std::abs(p.z-creekCottage.z)<7.f;
        };
        for(const auto side:{-1.f,1.f}){
            for(int i=0;i<25;++i){
                const float z=BridgeZ-37.f+i*3.45f+draw(rng)*2.15f;
                const auto p=onGround({riverX(z)+side*(10.f+draw(rng)*18.f),0,z});
                if(nearCottage(p)||clearedGround(p)||std::abs(z-BridgeZ)<3.6f)continue;
                const float size=.72f+draw(rng)*.43f;
                place(i%2?"Creek alder A":"Creek alder B",p,size,draw(rng)*2*Pi);
                bounds.add(p,{.42f*size,.42f*size},5.3f*size,false,false);
            }
            for(int i=0;i<94;++i){
                const float z=BridgeZ-34.f+draw(rng)*72.f;
                const auto p=onGround({riverX(z)+side*(6.8f+draw(rng)*13.f),0,z});
                if(nearCottage(p)||clearedGround(p)||std::abs(z-BridgeZ)<2.6f||p.y<-24.52f)continue;
                const char* model=i%6==0?"Creek bank rock":i%3==0?"Creek cobbles":"Creek bank fern";
                place(model,p,.54f+draw(rng)*.65f,draw(rng)*2*Pi);
            }
        }
    }

    float3 castlePoint(float x,float y,float z) const {return castleBase+float3(x,y,z);}

#include "AdventureGameplay.inl"

    Entity wardLight(float3 position,XMFLOAT3 color,float intensity,float range,bool shadows){
        const auto id=world.Entity_CreateLight("Lower Ward lantern",dx(position+float3(0,RenderHeight,0)),
            color,intensity,range,LightComponent::POINT);
        auto& source=*world.lights.GetComponent(id);
        source.radius=.45f;
        source.SetCastShadow(shadows);
        return id;
    }

    Entity wardWash(float3 position,float3 target,XMFLOAT3 color,float intensity,float range,float cone){
        const auto id=world.Entity_CreateLight("Lower Ward facade wash",dx(position+float3(0,RenderHeight,0)),
            color,intensity,range,LightComponent::SPOT,cone,cone*.59f);
        const auto back=normalize(position-target);
        auto& transform=*world.transforms.GetComponent(id);
        XMStoreFloat4(&transform.rotation_local,XMQuaternionRotationAxis(
            XMVectorSet(back.z,0,-back.x,0),std::acos(std::clamp(back.y,-1.f,1.f))));
        transform.SetDirty();
        auto& source=*world.lights.GetComponent(id);
        source.radius=.63f;
        source.SetCastShadow(true);
        return id;
    }

    bool buildWard(){
        for(const char* name:{"Ward terrace","Ward gate bridge","Ward dyers house","Ward cartographers house",
                             "Ward chandlers house","Ward chapel","Ward bastion"}){
            const auto asset=art.meshes.find(name);
            if(asset==art.meshes.end())return false;
            const auto object=art.object(name,asset->second,castleBase);
            if(std::string_view(name)=="Ward chapel")chapelDetail=object;
        }
        const auto proxy=art.meshes.find("Ward chapel distant");
        if(proxy!=art.meshes.end()){
            chapelDistant=art.object(proxy->first,proxy->second,castleBase);
            visible(chapelDistant,false);
        }
        const auto addWardLamp=[&](Entity entity,float x,float z,float day,float night){
            auto& lamps=x>-90&&x<-68&&z>3&&z<28?chapelLamps:castleLamps;
            lamps.push_back({entity,day,night});
        };
        std::ifstream input("Assets/CrownwatchWard.layout");
        std::string header;
        if(!(input>>header)||header!="QXWARD2")return false;
        unsigned signals=0;
        char kind;
        while(input>>kind){
            if(kind=='S'){
                WardSurface s;
                if(!(input>>s.left>>s.right>>s.front>>s.back>>s.nearY>>s.farY)||
                    s.left>=s.right||s.front>=s.back)return false;
                wardSurfaces.push_back(s);
            }else if(kind=='B'){
                float x,y,z,rx,rz,height;
                bool support;
                if(!(input>>x>>y>>z>>rx>>rz>>height>>support)||rx<=0||rz<=0||height<=0)return false;
                bounds.add(castlePoint(x,y,z),{rx,rz},height,true,support);
            }else if(kind=='L'){
                float x,y,z,day,night,range;
                bool shadows;
                XMFLOAT3 rgb;
                if(!(input>>x>>y>>z>>rgb.x>>rgb.y>>rgb.z>>day>>night>>range>>shadows)||range<=0)return false;
                addWardLamp(wardLight(castlePoint(x,y,z),rgb,day,range,shadows),x,z,day,night);
            }else if(kind=='K'){
                float x,y,z,tx,ty,tz,day,night,range,cone;
                XMFLOAT3 rgb;
                if(!(input>>x>>y>>z>>tx>>ty>>tz>>rgb.x>>rgb.y>>rgb.z>>day>>night>>range>>cone)||
                    range<=0||cone<=0||cone>=Pi*.5f)return false;
                addWardLamp(wardWash(castlePoint(x,y,z),castlePoint(tx,ty,tz),rgb,day,range,cone),x,z,day,night);
            }else if(kind=='Q'){
                unsigned i;
                float x,y,z;
                if(!(input>>i>>x>>y>>z)||i>=wardSignals.size()||(signals&(1u<<i)))return false;
                const auto material=art.materials.find("Ward signal "+std::to_string(i));
                if(material==art.materials.end())return false;
                const auto position=castlePoint(x,y,z);
                const auto color=world.materials.GetComponent(material->second)->baseColor;
                wardSignals[i]={position,wardLight(position+float3(0,1.9f,-.26f),{color.x,color.y,color.z},
                    2.8f,i==4?28.f:10.f,true),material->second};
                signals|=1u<<i;
            }else return false;
        }
        return input.eof()&&!wardSurfaces.empty()&&signals==31;
    }

    void updateChapelDistance(){
        if(chapelDistant==wi::ecs::INVALID_ENTITY)return;
        const auto p=course.feet-castleBase;
        const float3 fromBounds(p.x-std::clamp(p.x,-91.f,-67.f),p.y-std::clamp(p.y,-3.f,28.5f),
            p.z-std::clamp(p.z,0.f,31.f));
        // Base the switch on the player's position so a camera turn cannot reload the chapel.
        const bool nearby=forceChapelDetail||length(fromBounds)<(chapelNearby?55.f:45.f);
        if(nearby==chapelNearby)return;
        chapelNearby=nearby;
        visible(chapelDetail,nearby);
        visible(chapelDistant,!nearby);
        refreshWardSignal(3);
        world.SetAccelerationStructureUpdateRequested(true);
    }

    int nearbyWard()const{
        if(!art.clearWard||harborOverview)return -1;
        for(unsigned i=0;i<wardSignals.size();++i){
            const auto p=wardSignals[i].position;
            if(std::abs(course.feet.y-p.y)<1.20f&&horizontalDistance(course.feet,p)<2.45f)return int(i);
        }
        return -1;
    }

    const char* wardPrompt(unsigned i)const{
        if(wardProgress&(1u<<i))return i<3?"House lantern lit":i==3?"Chapel altar awakened":"Bastion beacon lit";
        if(i<3)return "Light the house lantern";
        if(i==3)return (wardProgress&7)==7?"Awaken the chapel altar":"Read the chapel altar";
        return (wardProgress&8)?"Light the bastion beacon":"Inspect the bastion beacon";
    }

    void useWard(unsigned i){
        const unsigned bit=1u<<i;
        if(wardProgress&bit)return;
        if(i==3&&(wardProgress&7)!=7){
            notify("Three house lanterns feed this altar. Find one upstairs in each street house.");
            return;
        }
        if(i==4&&!(wardProgress&8)){
            notify("The beacon needs the chapel altar. Light the three house lanterns first.");
            return;
        }
        wardProgress|=bit;
        refreshWardSignal(i);
        requestAdventureSave();
        if(castleChimePlayback.IsValid()){
            wi::audio::Stop(&castleChimePlayback);
            wi::audio::Play(&castleChimePlayback);
        }
        notify(i==4?"The Lower Ward beacon is lit.":i==3?"The altar is awake. Climb the bastion and light its roof beacon.":
            (wardProgress&7)==7?"All three house lanterns are lit. Visit the chapel altar.":"House lantern lit. Search the other lofts.");
    }

    void refreshWardSignal(unsigned i){
        const bool lit=(wardProgress&(1u<<i))!=0;
        const auto& signal=wardSignals[i];
        auto* material=world.materials.GetComponent(signal.material);
        const auto color=material->baseColor;
        material->SetEmissiveColor({color.x,color.y,color.z,lit?(i==4?2.8f:1.8f):.2f});
        world.lights.GetComponent(signal.lamp)->intensity=i==3&&!chapelNearby?0.f:
            lit?(i==4?84.f:i==3?42.f:26.f):2.8f;
    }

    void buildCastle(){
        castleBase=onGround({CastleX,0,CastleZ})+float3(0,2.25f,0);
        const auto place=[&](const char* name,float3 p,float scale=1.f,float rotation=0.f){
            const auto id=art.object(name,art.meshes.at(name),p);
            art.pose(id,p,rotation,scale);
            return id;
        };
        const auto wall=[&](float x,float z,float w,float depth,float height,float y=0.f){
            bounds.add(castlePoint(x,y,z),{w,depth},height,true,false);
        };
        const auto light=[&](const char* name,float3 position,XMFLOAT3 color,float strength,float range,bool shadows){
            const auto id=world.Entity_CreateLight(name,dx(position+float3(0,RenderHeight,0)),
                color,strength,range,LightComponent::POINT);
            auto& source=*world.lights.GetComponent(id);
            source.radius=.48f;
            source.SetCastShadow(shadows);
            return id;
        };
        const auto spot=[&](const char* name,float3 position,float3 target,XMFLOAT3 color,float range,float cone){
            const auto id=world.Entity_CreateLight(name,dx(position+float3(0,RenderHeight,0)),
                color,0.f,range,LightComponent::SPOT,cone,cone*.60f);
            const auto back=normalize(position-target);
            auto& transform=*world.transforms.GetComponent(id);
            XMStoreFloat4(&transform.rotation_local,XMQuaternionRotationAxis(
                XMVectorSet(back.z,0,-back.x,0),std::acos(std::clamp(back.y,-1.f,1.f))));
            transform.SetDirty();
            auto& source=*world.lights.GetComponent(id);
            source.radius=.72f;
            source.SetCastShadow(true);
            return id;
        };
        place("Castle plinth",castleBase);
        place("Castle gatehouse",castleBase);
        place("Castle great hall",castleBase);
        const bool highKeep=art.meshes.count("Castle high keep")&&art.meshes.count("Castle skybridge wings")&&
            art.meshes.count("Castle observatory lens");
        if(highKeep){
            place("Castle high keep",castleBase);
            place("Castle skybridge wings",castleBase);
            keepLift=place("Castle lift",castlePoint(0,12,KeepLiftDepth));
            const auto floorGate=[&](float y){
                return TowerGate{place("Castle portcullis",castlePoint(0,y,43.91f),.61f),
                    bounds.add(castlePoint(0,y,43.91f),{2.31f,.16f},2.70f,true,false)};
            };
            for(unsigned i=0;i<KeepFloorCount;++i){
                const float y=CastleLookoutHeight+i*KeepFloorStep;
                keepGates[i]=floorGate(y);
                wall(0,48.31f,2.26f,.21f,1.24f,y);
                for(const float side:{-1.f,1.f})wall(side*2.42f,46.12f,.22f,2.15f,1.24f,y);
                const auto access=light("Crownwatch landing",castlePoint(-3.62f,y+2.9f,47.85f),
                    i%2?XMFLOAT3(.52f,.77f,1):XMFLOAT3(1,.66f,.35f),0,12.f,true);
                castleLamps.push_back({access,20.f,29.f});
            }
            wall(0,52,9.42f,12.35f,11.9f);
            wall(0,64,9.43f,.38f,55.f,12.f);
            for(float side:{-1.f,1.f}){
                wall(side*5.81f,40.03f,3.58f,.42f,9.f,12.f);
                wall(side*4.77f,40.03f,4.71f,.41f,45.f,21.f);
                wall(side*9.32f,52,.38f,12,27.f,12.f);
                wall(side*9.32f,52,.38f,12,27.f,48.f);
                for(float z:{44.72f,58.28f})wall(side*9.32f,z,.39f,4.72f,9.f,39.f);
                wall(side*2.48f,39.25f,.22f,2.70f,1.24f,12.f);
                for(float z:{49.29f,53.71f})wall(side*11.55f,z,2.35f,.22f,1.24f,39.f);
                wall(side*19.5f,51.5f,5.33f,6.83f,38.7f);
                for(float z:{44.5f,58.5f})wall(side*19.5f,z,5.83f,.32f,6.4f,39.f);
                wall(side*25.22f,51.5f,.34f,7.25f,6.4f,39.f);
                for(float z:{47.f,55.99f})wall(side*13.78f,z,.34f,2.625f,6.4f,39.f);
                const auto fill=spot("Crownwatch tower key",castlePoint(side*35,43,19),
                    castlePoint(side*4,58,52),side<0?XMFLOAT3(.61f,.76f,1):XMFLOAT3(1,.80f,.57f),100.f,.69f);
                castleLamps.push_back({fill,4200.f,5600.f});
                const auto bridgeFill=spot("Crownwatch bridge wash",castlePoint(side*14,43,45),
                    castlePoint(side*14,39,51.5f),{1,.78f,.52f},20.f,.86f);
                castleLamps.push_back({bridgeFill,165.f,235.f});
            }
            for(float z:{40.18f,63.82f})wall(0,z,9.38f,.24f,1.25f,66.f);
            for(float side:{-1.f,1.f}){
                wall(side*9.34f,52,.25f,12.f,1.25f,66.f);
                for(float z:{54.f,61.f})wall(side*3.8f,z,.58f,.58f,8.f,66.f);
            }
            for(unsigned i=0;i<KeepRelics.size();++i){
                const auto name="Castle prism "+std::to_string(i);
                const auto seal=castleBase+KeepRelics[i];
                place(name.c_str(),seal);
                bounds.add(seal,{.65f,.65f},.99f,false,false);
                keepSealLights[i]=light("Crownwatch seal",seal+float3(0,1.5f,-.40f),CastleColors[i],0,8,true);
                const auto east=castleBase+EastBeacons[i];
                place(name.c_str(),east);
                bounds.add(east,{.60f,.60f},.99f,false,false);
                eastLights[i]=light("Eastern beacon",east+float3(0,1.48f,-.43f),CastleColors[i],0,10.f,true);
            }
            keepLens=place("Castle observatory lens",castlePoint(-19.5f,39,54.6f));
            bounds.add(castlePoint(-19.5f,39,54.6f),{.68f,.65f},1.31f,false,false);
            const auto lensKey=spot("West observatory reflected light",castlePoint(-23.f,44.f,46.7f),
                castlePoint(-19.5f,40.5f,54.6f),{.56f,.79f,1.f},18.f,.73f);
            castleLamps.push_back({lensKey,105.f,145.f});
            keepLensLight=light("Aligned starlens",castlePoint(-19.5f,41.2f,54.25f),{.39f,.80f,1},0,15.f,true);
            castleLamps.push_back({light("Eastern gallery gold",castlePoint(19.5f,42.8f,50),{1,.72f,.41f},
                0,14.f,true),27.f,33.f});
            place("Castle summit bell",castlePoint(0,66,60));
            keepCrownLight=spot("Crown lantern",castlePoint(0,73.8f,56.6f),castlePoint(0,66.2f,60),{1,.75f,.40f},28,.62f);
            keepCrownSignal=light("Crown spire signal",castlePoint(0,83,56),{1,.63f,.28f},0,56,true);
            castleLamps.push_back({spot("Crownwatch spire rim",castlePoint(-23,85,32),
                castlePoint(0,89,57),{.72f,.84f,1.f},55,.55f),1760.f,2180.f});
        }
        const bool detailedNave=art.meshes.find("Castle nave bay")!=art.meshes.end()&&
            art.meshes.find("Castle nave ends")!=art.meshes.end();
        if(detailedNave){
            place("Castle nave ends",castleBase);
            for(int i=0;i<4;++i){
                const float z=-2.45f+7.f*i;
                place("Castle nave bay",castlePoint(0,0,z));
                for(float side:{-1.f,1.f}){
                    wall(side*6.65f,z-3.5f,.94f,.94f,5.7f);
                    bounds.add(castlePoint(side*8.69f,0,z+1.72f),{.25f,.25f},1.5f,false,false);
                }
                castleLamps.push_back({light("Castle censer light",castlePoint(0,7.52f,z),{1.f,.65f,.35f},
                    0,12.f,false),13.f,47.f});
            }
            for(float side:{-1.f,1.f})wall(side*6.65f,25.55f,.93f,.93f,5.7f);
            castleLamps.push_back({light("Castle vault reflected candlelight",castlePoint(0,16.4f,10.2f),
                {1.f,.77f,.51f},0,17.f,false),14.f,43.f});
            const auto sanctuary=spot("Castle sanctuary light",castlePoint(.31f,13.6f,27.2f),
                castlePoint(0,2.4f,13.7f),{1.f,.78f,.52f},29.f,.42f);
            world.lights.GetComponent(sanctuary)->SetVolumetricsEnabled(true);
            castleLamps.push_back({sanctuary,83.f,110.f});
        }
        castleGate=place("Castle portcullis",castlePoint(0,0,CastleGateDepth));
        castleGateSolid=bounds.add(castlePoint(0,0,CastleGateDepth),{3.50f,.25f},4.36f,true,false);
        castleLift=place("Castle lift",castlePoint(0,0,CastleLiftDepth));
        place("Castle summit bell",castlePoint(0,12.f,35.4f));
        place("Castle stone sentinel",castlePoint(-3.05f,0,-26.8f));
        bounds.add(castlePoint(-3.05f,0,-26.8f),{.65f,.53f},2.73f,false,false);

        for(float side:{-1.f,1.f}){
            place("Castle spire tower",castlePoint(side*17.8f,0,-3.7f));
            place("Castle spire tower",castlePoint(side*20.7f,0,28.6f),.66f);
            wall(side*14.29f,-24,10.71f,.63f,8.5f);
            wall(side*5.9f,-23.7f,1.78f,2.12f,11.4f);
            wall(side*25,7.25f,.58f,31.35f,7.0f,-2.8f);
            wall(side*14.95f,-26.97f,11.05f,.20f,2.78f,-2.8f);
            wall(side*7.75f,-7,3.75f,.59f,17.6f);
            wall(side*11.15f,11.5f,.6f,18.2f,17.f);
            wall(side*7.22f,28.85f,4.0f,.58f,17.4f);
            wall(side*17.8f,-3.7f,4.65f,4.25f,30.2f);
            wall(side*20.7f,28.6f,3.12f,2.81f,20.2f);
            wall(side*4.95f,34.6f,.18f,3.35f,.94f,12.15f);
            for(float z:{-25.9f,2.f,14.7f}){
                if(detailedNave&&z>=0)continue;
                const auto p=castlePoint(side*5.5f,0,z);
                auto fixture=place("Castle bronze brazier",p);
                world.objects.GetComponent(fixture)->SetCastShadow(false);
                bounds.add(p,{.51f,.51f},1.48f,false,false);
                castleLamps.push_back({light("Castle golden brazier",p+float3(0,2.05f,z<0?-.35f:.22f),
                    {1.f,.67f,.32f},0,14.f,true),z<0?12.f:20.f,45.f});
            }
        }
        wall(0,37.8f,25,.55f,4.14f,-2.8f);
        wall(0,29,3.25f,.515f,11.92f);
        wall(0,29,3.25f,.60f,2.31f,15.095f);
        if(!highKeep)wall(0,37.48f,5.f,.16f,.70f,12.1f);
        else for(float side:{-1.f,1.f})wall(side*3.85f,37.48f,1.22f,.16f,.70f,12.1f);
        wall(-8.5f,29,3.58f,3.28f,23.5f);
        place("Castle spire tower",castlePoint(-8.5f,0,29),.78f);

        for(int i=0;i<10;++i){
            const float z=-63.f+10.f*i;
            place("Castle viaduct bay",castlePoint(-33,-3.65f,z),1,Pi*.5f);
            place("Castle stone sentinel",castlePoint(-32.04f,.45f,z-4.96f),1.32f,Pi*.5f);
            wall(-33,z-4.95f,.79f,1.28f,10.4f,-4.85f);
        }
        if(art.meshes.find("Creek alder A")!=art.meshes.end()){
            for(int i=0;i<12;++i){
                const float x=(i%3==0?-41.f:i%3==1?29.f:-28.f)+(i%2)*1.6f;
                const float z=i<9?-66.f+i*4.65f:36.f+(i-8)*4.75f;
                const auto p=onGround(castlePoint(x,0,z));
                const float size=.85f+(i%3)*.15f;
                place(i%2?"Creek alder A":"Creek alder B",p,size,float(i)*1.1f);
                bounds.add(p,{.39f*size,.39f*size},5.f*size,false,false);
            }
        }
        for(unsigned i=0;i<CastlePrismPositions.size();++i){
            const auto p=castleBase+CastlePrismPositions[i];
            castlePrisms[i]=place(("Castle prism "+std::to_string(i)).c_str(),p);
            castlePrismLights[i]=light("Castle relay light",p+float3(0,1.62f,-.45f),CastleColors[i],0,10.f,true);
            bounds.add(p,{.68f,.68f},1.04f,false,false);
            const float z=1.4f+8.3f*i;
            for(float side:{-1.f,1.f})
                castleLamps.push_back({light("Castle stained glass spill",castlePoint(side*8.1f,5.9f,z),
                    CastleColors[i],0,14.5f,!detailedNave||i==1),detailedNave?17.f:40.f,detailedNave?9.f:18.f});
        }
        castleLamps.push_back({spot("Castle facade wash",castlePoint(-18,21,-39),castlePoint(1,16,-8),
            {.83f,.91f,1.f},63.f,.67f),760.f,120.f});
        castleLamps.push_back({spot("Castle tower fill",castlePoint(18,28,-34),castlePoint(12,17,-7),
            {1.f,.92f,.79f},64.f,.68f),590.f,95.f});
        castleLamps.push_back({spot("Castle viaduct wash",castlePoint(-23,6,-49),castlePoint(-33,5,-41),
            {.68f,.79f,1.f},32.f,.78f),128.f,58.f});
        castleBeacon=spot("Crownwatch bell beacon",castlePoint(0,17.f,36.2f),castlePoint(0,12.8f,34.1f),
            {1,.79f,.43f},26.f,.72f);
        if(wi::audio::CreateSound("Assets/CrownwatchBell.wav",&castleChime)&&
            wi::audio::CreateSoundInstance(&castleChime,&castleChimePlayback))
            wi::audio::SetVolume(.55f,&castleChimePlayback);
    }

    CastleAction nearbyCastle() const {
        if(castleGate==wi::ecs::INVALID_ENTITY||harborOverview)return CastleAction::None;
        const auto p=course.feet-castleBase;
        CastleAction action=CastleAction::None;
        float best=3.25f;
        const auto offer=[&](CastleAction candidate,float3 origin,float reach){
            const float distance=horizontalDistance(p,origin);
            if(std::abs(p.y-origin.y)<1.42f&&distance<reach&&distance<best){
                action=candidate;
                best=distance;
            }
        };
        offer(CastleAction::Gate,{0,0,CastleGateDepth},3.15f);
        offer(CastleAction::Inscription,{-3.05f,0,-26.8f},2.45f);
        for(unsigned i=0;i<CastlePrismPositions.size();++i)
            offer(CastleAction(unsigned(CastleAction::Blue)+i),CastlePrismPositions[i],2.60f);
        offer(CastleAction::Lift,{0,0,CastleLiftDepth},3.0f);
        offer(CastleAction::Lift,{0,CastleLookoutHeight,CastleLiftDepth},3.2f);
        offer(CastleAction::Bell,{0,CastleLookoutHeight,35.40f},2.7f);
        if(keepLift!=wi::ecs::INVALID_ENTITY){
            for(unsigned i=0;i<KeepFloorCount;++i){
                const float y=CastleLookoutHeight+i*KeepFloorStep;
                offer(CastleAction::KeepLift,{0,y,KeepLiftDepth},1.96f);
                offer(CastleAction::KeepLift,{0,y,42.95f},1.82f);
            }
            for(unsigned i=0;i<KeepRelics.size();++i){
                offer(CastleAction(unsigned(CastleAction::Seal1)+i),KeepRelics[i],2.35f);
                offer(CastleAction(unsigned(CastleAction::East1)+i),EastBeacons[i],2.48f);
            }
            offer(CastleAction::Lens,{-19.5f,39,54.6f},3.0f);
            offer(CastleAction::Crown,{0,KeepRoof,60},2.8f);
        }
        return action;
    }

    unsigned keepFloor(float y) const {
        return unsigned(std::clamp(int(std::lround((y-CastleLookoutHeight)/KeepFloorStep)),0,int(KeepFloorCount)-1));
    }

    void useKeepLift(bool down){
        if(!castleBellRung){notify("Ring the first bell to unlock the high keep lift.");return;}
        if(keepLiftY!=keepGoal)return;
        const auto p=course.feet-castleBase;
        const unsigned level=keepFloor(p.y);
        const float floor=CastleLookoutHeight+level*KeepFloorStep;
        const bool aboard=horizontalDistance(p,{0,floor,KeepLiftDepth})<1.94f;
        if(keepLiftY!=floor){
            keepGoal=floor;
            notify("Calling the high keep lift.");
        }else if(!aboard){
            notify("Step onto the lift. F goes up, E goes down.");
        }else if((down&&level>0)||(!down&&level+1<KeepFloorCount)){
            keepGoal=floor+(down?-KeepFloorStep:KeepFloorStep);
            keepRiding=true;
        }else notify(down?"This is the lowest landing.":"The crown terrace is the highest landing. E goes down.");
    }

    const char* castlePrompt(CastleAction action) const {
        switch(action){
        case CastleAction::Gate: return castleGateOpen?"Lower the portcullis":"Raise the portcullis";
        case CastleAction::Inscription: return "Read the sentinel inscription";
        case CastleAction::Blue: return "Turn the blue prism";
        case CastleAction::Gold: return "Turn the amber prism";
        case CastleAction::Violet: return "Turn the violet prism";
        case CastleAction::Lift: return "Operate the lookout lift";
        case CastleAction::Bell: return "Ring the Crownwatch bell";
        case CastleAction::KeepLift: return "Call lift / go up  |  [E] Go down";
        case CastleAction::Seal1: case CastleAction::Seal2: case CastleAction::Seal3: return "Restore the floor seal";
        case CastleAction::Lens: return "Rotate the starlens towards the gold mark";
        case CastleAction::East1: return "Start the eastern beacon sprint";
        case CastleAction::East2: case CastleAction::East3: return "Light the next eastern beacon";
        case CastleAction::Crown: return "Light the crown beacon";
        case CastleAction::None: return "";
        }
        return "";
    }

    void useCastle(CastleAction action){
        const auto p=course.feet-castleBase;
        switch(action){
        case CastleAction::None: break;
        case CastleAction::Gate:
            if(castleGateOpen&&std::abs(p.z-CastleGateDepth)<.87f){
                notify("Step out from beneath the portcullis.");
                break;
            }
            castleGateOpen=!castleGateOpen;
            break;
        case CastleAction::Inscription:
            notify("Sentinel's verse: Blue as dawn, amber as day, violet as night.");
            break;
        case CastleAction::Blue: case CastleAction::Gold: case CastleAction::Violet: {
            if(castleRelay==CastlePrismPositions.size())break;
            const unsigned chosen=unsigned(action)-unsigned(CastleAction::Blue);
            if(chosen==castleRelay){
                ++castleRelay;
                notify(castleRelay==CastlePrismPositions.size()?"The lookout lift is powered. Find it at the back of the hall.":
                    "The prism locks into place. Follow the sentinel's order.");
            }else{
                castleRelay=chosen==0?1:0;
                notify("The sequence reset. Read the sentinel by the entrance.");
            }
            break;
        }
        case CastleAction::Lift: {
            if(castleRelay!=CastlePrismPositions.size()){
                notify("The lift needs all three prisms. Ask the sentinel for the order.");
                break;
            }
            if(castleLiftHeight!=castleLiftGoal)break;
            const float landing=p.y>CastleLookoutHeight*.5f?CastleLookoutHeight:0.f;
            if(castleLiftHeight!=landing){
                castleLiftGoal=landing;
            }else if(horizontalDistance(p,{0,landing,CastleLiftDepth})<1.9f){
                castleRiding=true;
                castleLiftGoal=landing==0?CastleLookoutHeight:0.f;
            }else{
                notify("Step onto the lift platform and press F.");
            }
            break;
        }
        case CastleAction::Bell:
            if(castleRelay!=CastlePrismPositions.size()){
                notify("The bell mechanism needs power from the three prisms.");
                break;
            }
            castleBellRung=true;
            if(castleChimePlayback.IsValid()){
                wi::audio::Stop(&castleChimePlayback);
                wi::audio::Play(&castleChimePlayback);
            }
            notify(keepLift!=wi::ecs::INVALID_ENTITY?"The high keep lift is unlocked. Cross the bridge behind the bell.":
                "Crownwatch restored. The beacon is lit over the valley.");
            break;
        case CastleAction::KeepLift: useKeepLift(false); break;
        case CastleAction::Seal1: case CastleAction::Seal2: case CastleAction::Seal3:
            keepSeals|=1u<<(unsigned(action)-unsigned(CastleAction::Seal1));
            notify(keepSeals==7?"The three seals are restored. Visit the roof to light the crown.":
                "Floor seal restored. Find all three to light the crown.");
            break;
        case CastleAction::Lens:
            if(lensNotch<2)++lensNotch;
            notify(lensNotch==2?"Starlens aligned. The observatory is lit.":"The gold mark is one notch clockwise.");
            break;
        case CastleAction::East1:
            if(eastComplete){notify("The eastern beacons are already lit.");break;}
            eastStage=1;eastTime=14.f;
            notify("Light the gold and violet beacons in order before time runs out.");
            break;
        case CastleAction::East2: case CastleAction::East3:
            if(eastComplete)break;
            if(eastTime<=0||eastStage!=unsigned(action)-unsigned(CastleAction::East1)){
                notify("Start at the blue beacon, then follow gold and violet.");
                break;
            }
            if(++eastStage==3){eastComplete=true;eastTime=0;notify("Eastern beacon sprint complete.");}
            else notify("Gold lit. Reach the violet beacon.");
            break;
        case CastleAction::Crown:
            if(keepSeals!=7){notify("Restore all three floor seals to light the crown.");break;}
            keepCrowned=true;
            if(castleChimePlayback.IsValid()){
                wi::audio::Stop(&castleChimePlayback);
                wi::audio::Play(&castleChimePlayback);
            }
            notify("The Crownwatch spire is lit.");
            break;
        }
    }

    bool updateCastle(float dt,CastleAction action){
        if(castleGate==wi::ecs::INVALID_ENTITY)return false;
        useCastle(action);
        const auto p=course.feet-castleBase;
        if(!castleGateOpen&&castleGateHeight>1.65f&&std::abs(p.z-CastleGateDepth)<.70f&&
            std::abs(p.x)<3.78f&&p.y<1.8f&&p.y>-.5f)castleGateOpen=true;
        const float gateTarget=castleGateOpen?3.8f:0.f;
        if(castleGateHeight!=gateTarget){
            castleGateHeight+=std::clamp(gateTarget-castleGateHeight,-dt*2.9f,dt*2.9f);
            art.pose(castleGate,castlePoint(0,castleGateHeight,CastleGateDepth));
            bounds.setEnabled(castleGateSolid,castleGateHeight<1.78f);
        }
        for(unsigned i=0;i<CastlePrismPositions.size();++i){
            const float desired=i<castleRelay?.69f:0.f;
            auto& angle=castlePrismAngles[i];
            if(angle!=desired){
                angle+=std::clamp(desired-angle,-dt*2.4f,dt*2.4f);
                art.pose(castlePrisms[i],castleBase+CastlePrismPositions[i],angle);
            }
        }
        if(castleLiftHeight!=castleLiftGoal){
            castleLiftHeight+=std::clamp(castleLiftGoal-castleLiftHeight,-dt*3.2f,dt*3.2f);
            art.pose(castleLift,castlePoint(0,castleLiftHeight,CastleLiftDepth));
        }
        const bool carried=castleRiding;
        if(carried){
            course.feet=castlePoint(0,castleLiftHeight,CastleLiftDepth);
            course.velocity={};
            course.grounded=true;
            course.gliding=false;
            castleRiding=castleLiftHeight!=castleLiftGoal;
        }
        return carried;
    }

    bool updateKeep(float dt,float clockStep){
        if(keepLift==wi::ecs::INVALID_ENTITY)return false;
        if(eastTime>0){
            eastTime=std::max(0.f,eastTime-clockStep);
            if(eastTime==0){eastStage=0;notify("Time is up. Start again at the blue beacon.");}
        }
        const float lensTarget=lensNotch*.65f;
        if(lensAngle!=lensTarget){
            lensAngle+=std::clamp(lensTarget-lensAngle,-dt*2.3f,dt*2.3f);
            art.pose(keepLens,castlePoint(-19.5f,39,54.6f),lensAngle);
        }
        if(keepLiftY!=keepGoal){
            keepLiftY+=std::clamp(keepGoal-keepLiftY,-dt*5.15f,dt*5.15f);
            art.pose(keepLift,castlePoint(0,keepLiftY,KeepLiftDepth));
        }
        for(unsigned i=0;i<KeepFloorCount;++i){
            const float y=CastleLookoutHeight+i*KeepFloorStep;
            const bool clear=castleBellRung&&keepLiftY==y&&keepGoal==y;
            const float shown=y+(clear?3.05f:0.f);
            auto& transform=*world.transforms.GetComponent(keepGates[i].object);
            if(transform.translation_local.y!=shown+castleBase.y+RenderHeight){
                art.pose(keepGates[i].object,castlePoint(0,shown,43.91f),0,.61f);
                visible(keepGates[i].object,!clear);
            }
            bounds.setEnabled(keepGates[i].collider,!clear);
        }
        const bool carried=keepRiding;
        if(carried){
            course.feet=castlePoint(0,keepLiftY,KeepLiftDepth);
            course.velocity={}; course.grounded=true; course.gliding=false;
            keepRiding=keepLiftY!=keepGoal;
        }
        return carried;
    }

    void buildExpedition(){
        const auto place=[&](const std::string& name,float3 point,float scale=1.f){
            return art.object(name,art.meshes.at(name),point,scale);
        };
        place("Valley shelter",onGround(kCampGarden+float3(0,0,-3.7f)));
        for(const auto side:{-1.f,1.f})
            for(const auto depth:{-1.f,1.f}){
                const auto post=onGround(kCampGarden+float3(side*2.1f,0,-3.7f+depth*1.55f));
                bounds.add(post,float2(.13f),2.6f,true,false);
            }
        place("Clue altar",onGround(kRuinAltar));
        bounds.add(onGround(kRuinAltar),{1.35f,.8f},.65f,true,false);
        constexpr const char* chimeModels[]={"Chime I","Chime II","Chime III"};
        for(size_t i=0;i<kChimes.size();++i){
            place(chimeModels[i],onGround(kChimes[i]));
            bounds.add(onGround(kChimes[i]),{.54f,.30f},2.3f,true,false);
        }
        hiddenGate=place("Hidden portal",onGround(kRuinGate));
        hiddenIsland=place("Hidden island",kHiddenIsland);
        hiddenMarker=place("Hidden portal",kHiddenIsland+float3(0,0,-2.7f));
        reflectionEffects(hiddenGate);
        reflectionEffects(hiddenMarker);
        place("Glide pad",onGround(kLaunch));
        place("Glide pad",onGround(kLanding));
        for(int i=0;i<4&&creekDoor==wi::ecs::INVALID_ENTITY;++i)
            place("Glide pad",{riverX(BridgeZ)+(i-1.5f)*4.58f,BridgeY,BridgeZ});
        for(const auto marker:{float3(105,0,-25),float3(107,0,-38),float3(111,0,-8),float3(106,0,44),
                               float3(riverX(BridgeZ)-9,0,BridgeZ-2),float3(riverX(BridgeZ)+9,0,BridgeZ+2)})
            place("Trail marker",onGround(marker));
        for(const auto anchor:{float3(100.4f,0,-24.8f),float3(107,0,-39.3f),float3(112,0,-5),
                              float3(114.7f,0,6.8f),float3(107.4f,0,46.3f),float3(riverX(BridgeZ)+9,0,BridgeZ-2)}){
            const auto base=onGround(anchor);
            place("Trail lantern",base);
            trailLights.push_back(world.Entity_CreateLight("Trail lantern light",dx(base+float3(0,65.74f,0)),
                XMFLOAT3(1,.67f,.35f),0,10,LightComponent::POINT));
        }
        for(size_t i=0;i<seeds.size();++i){
            const auto planter=onGround(kCampGarden+float3((float(i)-1)*2.22f,0,1.f));
            place("Garden planter",planter);
            bounds.add(planter,{.86f,.5f},.46f,true,false);
            seeds[i]=place("Seed "+std::to_string(i),onGround(kSeeds[i]));
            flowers[i]=place("Flower "+std::to_string(i),planter+float3(0,.39f,0));
        }
        for(size_t i=0;i<glideRings.size();++i){
            glideRings[i]=place("Glide ring",kGlideGates[i],kGateRadius);
            reflectionEffects(glideRings[i]);
        }
        landingHalo=place("Glide ring",onGround(kLanding));
        art.pose(landingHalo,onGround(kLanding)+float3(0,.22f,0),0,4.85f,0,Pi*.5f);
        reflectionEffects(landingHalo);
        refreshExpedition();
    }

    void buildHarbor(){
        art.harborCoast();
        reflectionEffects(art.harborWater());
        const auto put=[&](const std::string& name,float3 position,float scale=1.f,float rotation=0.f){
            const auto object=art.object(name,art.meshes.at(name),position,scale);
            art.pose(object,position,rotation,scale);
            return object;
        };
        const auto lighthouse=onHarbor(LighthouseSite);
        put("Lighthouse",lighthouse);
        bounds.add(lighthouse,float2(2.6f),15.f,false,false);
        lighthouseLamp=lighthouse+float3(0,14.81f,0);
        beaconLight=world.Entity_CreateLight("Rotating lighthouse lamp",dx(lighthouseLamp+float3(0,RenderHeight,0)),
            {1.f,.84f,.56f},18000,175,LightComponent::SPOT,.122f,.061f);
        auto& beacon=*world.lights.GetComponent(beaconLight);
        beacon.SetVolumetricsEnabled(true);
        // The source sits inside the lantern. Its surrounding glass is not a beam blocker.
        beacon.SetCastShadow(false);
        beaconHaze=art.lighthouseCone(lighthouseLamp);
        reflectionEffects(beaconHaze);
        milkyWay=art.galaxy();
        reflectionEffects(milkyWay);

        for(const auto site:{float3(109,0,-178),float3(120,0,-186),float3(100,0,-180),float3(128,0,-174)}){
            auto base=onHarbor(site)-float3(0,.18f,0);
            const bool inn=site.x>116&&site.z<-180;
            put(inn?"Harbor inn":"Harbor cottage",base);
            bounds.add(base,{3.72f,3.02f},inn?5.2f:3.6f,true,false);
        }
        for(int section=0;section<5;++section)
            put("Harbor pier",{105,HarborWaterY+.52f,-190.5f-6.44f*section});
        put("Harbor quay",onHarbor({107,0,-188})+float3(0,.04f,0));
        put("Harbor cargo",{104.0f,HarborWaterY+.68f,-211});
        put("Harbor cargo",onHarbor({111,0,-185}));
        put("Harbor sailing boat",{75,HarborWaterY+.05f,-239},1.16f,.37f);
        put("Harbor sailing boat",{113,HarborWaterY+.02f,-212},.87f,.12f);
        for(const auto point:{float3(92,HarborWaterY,-232),float3(89,HarborWaterY,-248),
                              float3(109,HarborWaterY,-225),float3(63,HarborWaterY,-255)})
            put("Harbor buoy",point);

        std::mt19937 rng(6458);
        std::uniform_real_distribution<float> scatter(-1.f,1.f);
        for(const auto grove:{float3(28,0,-216),float3(132,0,-162),float3(154,0,-199),
                              float3(70,0,-165),float3(22,0,-182)}){
            for(int i=0;i<9;++i){
                const auto tree=onHarbor(grove+float3(13*scatter(rng),0,12*scatter(rng)));
                if(tree.y<HarborWaterY+1.2f||horizontalDistance(tree,lighthouse)<5.f||
                   horizontalDistance(tree,HarborLookout)<6.5f)continue;
                const float size=.79f+.22f*scatter(rng);
                put("Harbor pine",tree,size,3*scatter(rng));
                bounds.add(tree,float2(.32f*size),6.9f*size,false,false);
            }
        }
        for(const auto outcrop:{float3(58,0,-269),float3(65,0,-264),float3(70,0,-271),
                                float3(17,0,-279),float3(26,0,-241),float3(29,0,-244),
                                float3(127,0,-212),float3(125,0,-207),float3(141,0,-216),
                                float3(84,0,-189),float3(75,0,-187),float3(126,0,-201),
                                float3(54,0,-228),float3(47,0,-247)}){
            const auto base=onHarbor(outcrop);
            const float size=1.18f+.54f*scatter(rng);
            put("Harbor boulder",base,size,2*scatter(rng));
            bounds.add(base,{1.30f*size,1.03f*size},1.15f*size);
        }
        const auto addLamp=[&](const char* name,float3 position,XMFLOAT3 color,float intensity,float range,bool shadows){
            const auto light=world.Entity_CreateLight(name,dx(position+float3(0,RenderHeight,0)),
                color,0.f,range,LightComponent::POINT);
            auto& component=*world.lights.GetComponent(light);
            component.radius=shadows?.12f:.32f;
            component.SetCastShadow(shadows);
            harborLamps.push_back({light,intensity});
        };
        const XMFLOAT3 amber(1.f,.72f,.43f), navigation(.35f,.65f,1.f);
        const auto lantern=[&](float3 base,float offsetX,XMFLOAT3 color,float intensity,bool shadows){
            const auto fixture=put("Trail lantern",base);
            // Keep the fixture from occluding samples of its own emitter at close range.
            world.objects.GetComponent(fixture)->SetCastShadow(false);
            addLamp("Harbor lantern",base+float3(offsetX,1.76f,0),color,intensity,16.f,shadows);
        };
        for(const auto site:{float3(111,0,-184),float3(103,0,-187),
                             float3(115.5f,0,-183),float3(126.5f,0,-181)}){
            lantern(onHarbor(site),0.f,amber,136.f,false);
        }
        const float deck=HarborWaterY+.67f;
        lantern({106.85f,deck,-193.6f},-.46f,amber,124.f,true);
        lantern({103.2f,deck,-198.2f},.27f,amber,117.f,false);
        lantern({106.8f,deck,-201.f},-.46f,amber,123.f,true);
        lantern({103.2f,deck,-208.7f},.27f,amber,113.f,false);
        lantern({103.2f,deck,-216.9f},.46f,navigation,117.f,true);
        addLamp("Harbor facade fill",onHarbor({109,0,-191})+float3(0,4.1f,0),
            {1.f,.78f,.53f},182.f,23.f,false);
        addLamp("Harbor hillside fill",onHarbor({124,0,-190})+float3(0,4.9f,0),
            {.62f,.75f,1.f},213.f,24.f,false);
        addLamp("Harbor dock fill",{105.f,deck+4.6f,-204},
            {.70f,.82f,1.f},126.f,22.f,false);
        put("Trail marker",onHarbor({142,0,-179}));
    }
    void buildRiverStones(){
        std::mt19937 rng(5162);
        std::uniform_real_distribution<float> unit(0.f,1.f);
        for(int i=0;i<69;++i){
            const float z=-107.f+4.8f*i+1.3f*unit(rng);
            if(std::abs(z-BridgeZ)<4.5f)continue;
            for(const auto side:{-1.f,1.f}){
                const float x=riverX(z)+side*(3.85f+3.62f*unit(rng));
                const float bottom=surface(x,z),depth=HarborWaterY-bottom;
                if(depth<.24f||depth>1.85f)continue;
                art.object("Riverbed stone",art.meshes.at("Harbor boulder"),{x,bottom-.08f,z},
                    .14f+.23f*unit(rng));
            }
        }
    }

    void refreshExpedition(){
        for(size_t i=0;i<seeds.size();++i){
            const unsigned bit=1u<<i;
            visible(seeds[i],((expedition.seeds|expedition.flowers)&bit)==0);
            visible(flowers[i],(expedition.flowers&bit)!=0);
        }
        visible(hiddenGate,expedition.ruinSolved);
        visible(hiddenIsland,expedition.ruinSolved);
        visible(hiddenMarker,expedition.ruinSolved);
        for(size_t i=0;i<glideRings.size();++i)
            visible(glideRings[i],expedition.racing&&i==expedition.nextGate);
        visible(landingHalo,expedition.racing&&expedition.nextGate==kGlideGates.size());
    }
    void Load() override {
        scene=&world;camera=&eye;
        nativeMipBias=wi::renderer::GetSampler(wi::enums::SAMPLER_OBJECTSHADER)->GetDesc().mip_lod_bias;
        art.clearCastle=std::filesystem::exists("Assets/CrownwatchCastle.mesh");
        art.clearWard=art.clearCastle&&std::filesystem::exists("Assets/CrownwatchWard.mesh");
        if(!art.pack("Assets/DriftIslands.mesh")||!art.pack("Assets/Valley.mesh")||
           !art.pack("Assets/Naidan.mesh")||!art.pack("Assets/Expedition.mesh")||!art.pack("Assets/Harbor.mesh")||
           art.meshes.find("Naidan original")==art.meshes.end()){
            message="Unable to load the game assets.";return;
        }
        const std::array<const char*,4> names={"Pine","Falls","Ruins","Summit"};
        for(size_t i=0;i<names.size();++i){
            std::string n="SM_"+std::string(names[i]);
            art.object(n,art.meshes.at(n+"_Terrain"),kIslands[i]);
            art.object(n+" props",art.meshes.at(n+"_Details"),kIslands[i]);
        }
        art.object("Echo Court pillars",art.meshes.at("SM_Arch"),{121,15,-14});
        art.object("Lantern peak",art.meshes.at("SM_Tower"),kBeacon);
        reflectionEffects(art.object("Azure falls",art.meshes.at("SM_Waterfall"),{77,7,15.1f},1.43f));
        for(auto p:kWinds)reflectionEffects(art.object("Wind current",art.meshes.at("SM_Updraft"),p));
        for(size_t i=0;i<bells.size();++i)bells[i]=art.object("Wind bell",art.meshes.at("SM_Bell"),kBells[i],.75f);
        pilot=art.object("Naidan",art.meshes.at("Naidan original"),valleySpawn);
        glider=art.object("Wind glider",art.meshes.at("SM_Glider"),{0,-650,0});
        bounds.load("Assets/DriftIslands.colliders",kIslands);
        bounds.load("Assets/Valley.colliders",std::array<float3,4>{},
            art.clearWard?crownwatchClearing:art.clearCastle?castleClearing:nullptr);
        bounds.add(kBeacon,float2(3.04f),.81f);
        bounds.add(kBeacon+float3(0,.81f,0),float2(1.66f),7.3f);
        for(int side:{-1,1})for(int i=0;i<4;++i)
            bounds.add({121+(i-1.5f)*2.45f,15.4f,-14+side*2.55f},float2(.57f),4.6f);

        const Entity turf=art.material("Valley turf",{.216f,.28f,.116f,1},.95f);
        const Entity riverbank=art.material("Valley riverbank",{.66f,.61f,.54f,1},.94f);
        art.valleyFloor(turf,riverbank);
        reflectionEffects(art.river());
        reflectionEffects(art.headwater());
        buildRiverStones();
        art.object("Valley trees, flowers and meadow",art.meshes.at("ValleyProps"),{});
        art.mountains();
        if(!verification){
            std::ifstream input("Expedition.save");
            expedition=Expedition::read(input);
        }
        art.walkingTrail();
        if(std::filesystem::exists("Assets/WoodlandCreek.mesh")){
            if(!art.pack("Assets/WoodlandCreek.mesh")){
                message="Unable to load the Woodland Creek models.";return;
            }
            buildWoodland();
        }
        if(art.clearCastle){
            if(!art.pack("Assets/CrownwatchCastle.mesh")){
                message="Unable to load the Crownwatch Castle models.";return;
            }
            buildCastle();
        }
        if(art.clearWard&&(!art.pack("Assets/CrownwatchWard.mesh")||!buildWard())){
            message="Unable to load the Crownwatch Lower Ward.";return;
        }
        buildExpedition();
        buildHarbor();
        if(std::filesystem::exists("Assets/Adventure.mesh")&&
           (!art.pack("Assets/Adventure.mesh")||!art.pack("Assets/AdventureActor.mesh")||!buildAdventure())){
            message="Unable to load the adventure equipment.";return;
        }
        rainbow();
        createBirds();

        sun=world.Entity_CreateLight("Sun",{},XMFLOAT3(1,.87f,.71f),4,2000,LightComponent::DIRECTIONAL);
        auto& sunlight=*world.lights.GetComponent(sun);
        sunlight.SetCastShadow(true);sunlight.SetVolumetricsEnabled(true);sunlight.SetVolumetricCloudsEnabled(true);
        moon=world.Entity_CreateLight("Moonlight fill",{},XMFLOAT3(.38f,.52f,.88f),.32f,2000,LightComponent::DIRECTIONAL);
        auto& moonTransform=*world.transforms.GetComponent(moon);
        XMStoreFloat4(&moonTransform.rotation_local,XMQuaternionRotationRollPitchYaw(.46f,0,.60f));
        moonTransform.SetDirty();
        auto& weather=world.weather;
        weather.SetRealisticSky(true);weather.SetRealisticSkyAerialPerspective(true);
        weather.skyExposure=3.4f; setExposure(1.5f);
        weather.SetVolumetricClouds(true);weather.SetVolumetricCloudsCastShadow(true);weather.SetVolumetricCloudsReceiveShadow(true);
        weather.SetHeightFog(false);
        weather.SetOverrideFogColor(false);
        weather.fogStart=42;
        weather.fogDensity=.00115f;
        weather.fogHeightStart=RenderHeight-27;weather.fogHeightEnd=RenderHeight-2;
        weather.horizon={.57f,.66f,.72f};weather.zenith={.15f,.28f,.44f};weather.ambient={.22f,.24f,.27f};
        weather.windDirection={.75f,0,.28f};
        setLightShaftsEnabled(true);setLightShaftsStrength(.16f);setBloomEnabled(true);
        setVolumeLightsEnabled(true);
        setReflectionsEnabled(true);
        wi::renderer::SetTemporalAAEnabled(true);
        setPlanarReflectionQuality(.68f,1);
        DXR(RayMode::Shadows);
        if(!verification)setUpscale(Upscale::Quality);
        course.feet=valleySpawn+float3(0,.135f,0);
        course.yaw=yaw+Pi;
        if(adventureReady&&!verification)restoreAdventure(L"Adventure.save");
        qixin.load();
        wi::RenderPath3D::Load();
        ready=true;
        updateChapelDistance();
        lighting();
    }
    void rainbow(){
        const XMFLOAT4 colors[]={{.88f,.19f,.13f,.24f},{1,.47f,.12f,.24f},{.96f,.83f,.21f,.23f},
            {.26f,.77f,.27f,.22f},{.13f,.66f,.86f,.21f},{.21f,.31f,.96f,.22f},{.65f,.22f,.86f,.22f}};
        for(int band=0;band<7;++band){
            Entity m=art.material("Mist spectrum "+std::to_string(band),colors[band],.8f);
            auto& mat=*world.materials.GetComponent(m);
            mat.shaderType=MaterialComponent::SHADERTYPE_UNLIT;mat.userBlendMode=wi::enums::BLENDMODE_ALPHA;mat.SetCastShadow(false);
            std::vector<XMFLOAT3> p,n;std::vector<uint32_t> faces;
            for(int i=0;i<=100;++i){
                const float a=.27f+(Pi-.54f)*i/100.f;
                for(int k=0;k<2;++k){
                    const float radius=13.8f-.34f*band-.355f*k;
                    p.emplace_back(std::cos(a)*radius,std::sin(a)*radius,0.f);n.emplace_back(0.f,0.f,-1.f);
                }
                uint32_t v=i*2;if(i<100)faces.insert(faces.end(),{v,v+1,v+2,v+1,v+3,v+2});
            }
            const auto mesh=art.make("Spectrum band",m,p,n,faces);
            rainbows.push_back(art.object("Waterfall rainbow",mesh,{77,-4.0f,9.0f}));
        }
    }
    void createBirds(){
        const auto shade=art.material("Bird dark wing tips",{.069f,.084f,.10f,1},.74f);
        const auto gold=art.material("Guide bird gold",{.69f,.37f,.083f,1},.67f,0,.4f);
        for(int wing=0;wing<2;++wing){
            const int side=2*wing-1;
            const std::vector<XMFLOAT3> vertices={{0,0,0},{.17f,0,side*.63f},{-.04f,-.02f,side*1.12f},
                {-.27f,0,side*.45f},{-.45f,0,side*.14f}};
            const std::vector<XMFLOAT3> normals(5,{0,1,0});
            const std::vector<uint32_t> triangles={0,1,3,1,2,3,0,3,4};
            const auto mesh=art.make("Banking wing",shade,vertices,normals,triangles);
            for(int i=0;i<7;++i)birds.push_back(art.object("Valley swallow",mesh,{}));
            guideWings[wing]=art.object("Golden guide",art.make("Golden wing",gold,vertices,normals,triangles),{});
            visible(guideWings[wing],false);
        }
    }
    void lighting(){
        const float a=cycle<kDaySeconds ? cycle*Pi/kDaySeconds : Pi+(cycle-kDaySeconds)*Pi/kNightSeconds;
        const float elevation=std::sin(a);
        const float sunlit=std::clamp(elevation*7+.1f,0.f,1.f);
        const float darkness=1.f-std::clamp((elevation+.18f)*4.f,0.f,1.f);
        for(const auto lantern:trailLights)world.lights.GetComponent(lantern)->intensity=.09f+7.2f*(1-sunlit);
        const float harborTwilight=1.f-std::clamp((elevation+.06f)*4.f,0.f,1.f);
        for(const auto& lamp:harborLamps)
            world.lights.GetComponent(lamp.entity)->intensity=3.f+lamp.nightIntensity*harborTwilight;
        for(const auto& lamp:creekLamps)
            world.lights.GetComponent(lamp.entity)->intensity=1.4f+lamp.nightIntensity*harborTwilight;
        for(const auto& lamp:castleLamps)
            world.lights.GetComponent(lamp.entity)->intensity=lamp.day+lamp.night*harborTwilight;
        for(const auto& lamp:chapelLamps)
            world.lights.GetComponent(lamp.entity)->intensity=chapelNearby?lamp.day+lamp.night*harborTwilight:0.f;
        if(keepLift!=wi::ecs::INVALID_ENTITY){
            for(unsigned i=0;i<keepSealLights.size();++i){
                world.lights.GetComponent(keepSealLights[i])->intensity=(keepSeals&(1u<<i))?54.f:10.f;
                world.lights.GetComponent(eastLights[i])->intensity=i<eastStage?34.f:8.f;
            }
            world.lights.GetComponent(keepLensLight)->intensity=lensNotch==2?37.f:0.f;
            world.lights.GetComponent(keepCrownLight)->intensity=keepCrowned?185.f:60.f;
            world.lights.GetComponent(keepCrownSignal)->intensity=keepCrowned?1120.f:90.f;
        }
        if(castleGate!=wi::ecs::INVALID_ENTITY){
            for(unsigned i=0;i<CastleColors.size();++i){
                const auto color=CastleColors[i];
                world.lights.GetComponent(castlePrismLights[i])->intensity=i<castleRelay?32.f:3.6f;
                world.materials.GetComponent(art.materials.at("Castle backlit glass "+std::to_string(i)))
                    ->SetEmissiveColor({color.x,color.y,color.z,.18f+harborTwilight*1.55f});
            }
            world.lights.GetComponent(castleBeacon)->intensity=castleBellRung?118.f:0.f;
        }
        if(creekDoor!=wi::ecs::INVALID_ENTITY){
            world.materials.GetComponent(art.materials.at("Creek warm panes"))
                ->SetEmissiveColor({1.f,.65f,.29f,.22f+2.4f*harborTwilight});
        }
        world.lights.GetComponent(beaconLight)->intensity=420.f+28600.f*darkness;
        auto& beam=*world.transforms.GetComponent(beaconLight);
        const auto back=normalize(float3(-std::cos(beaconAngle),.042f,-std::sin(beaconAngle)));
        XMStoreFloat4(&beam.rotation_local,XMQuaternionRotationAxis(XMVectorSet(back.z,0,-back.x,0),std::acos(back.y)));
        beam.SetDirty();
        art.pose(beaconHaze,lighthouseLamp,-beaconAngle);
        world.materials.GetComponent(art.materials.at("Lighthouse haze"))->SetBaseColor({.86f,.73f,.54f,.47f*darkness});
        visible(beaconHaze,darkness>.02f);
        auto& band=*world.materials.GetComponent(art.materials.at("Milky Way"));
        band.SetBaseColor({1.0f,1.06f,1.14f,darkness*.76f});
        visible(milkyWay,darkness>.02f);
        world.materials.GetComponent(art.materials.at("Harbor windows"))->SetEmissiveColor({1,.57f,.23f,2.55f*darkness});
        world.materials.GetComponent(art.materials.at("Harbor lens"))->SetEmissiveColor({1,.84f,.57f,2.90f*darkness});
        const float3 toward=normalize(float3(std::cos(a),elevation*.81f,.32f));
        auto& source=*world.transforms.GetComponent(sun);
        XMStoreFloat4(&source.rotation_local,XMQuaternionRotationRollPitchYaw(
            std::atan2(toward.z,toward.y),0,0));
        const auto axis=XMVectorSet(toward.z,0,-toward.x,0);
        XMStoreFloat4(&source.rotation_local,XMQuaternionRotationAxis(axis,std::acos(std::clamp(toward.y,-1.f,1.f))));
        source.SetDirty();
        auto& light=*world.lights.GetComponent(sun);
        light.intensity=2.85f*sunlit;
        auto& fill=*world.lights.GetComponent(moon);
        fill.intensity=.69f+.69f*sunlit;
        fill.color={.38f+.64f*sunlit,.52f+.44f*sunlit,.88f+.015f*sunlit};
        light.color={1,.52f+.42f*sunlit,.29f+.57f*sunlit};
        auto& sky=world.weather;
        const float woodlandFog=creekDoor==wi::ecs::INVALID_ENTITY||harborOverview?0.f:
            std::clamp((70.f-horizontalDistance(course.feet,creekCottage))/46.f,0.f,1.f)*
            std::clamp((creekCottage.y+14.f-course.feet.y)/8.f,0.f,1.f);
        sky.fogStart=42.f-26.f*woodlandFog;
        sky.fogDensity=.00115f+.0035f*woodlandFog;
        sky.skyExposure=.79f+1.08f*sunlit;
        setExposure(1.23f+.14f*sunlit);
        sky.stars=(1-std::clamp(elevation*9+.8f,0.f,1.f))*.85f;
        sky.ambient={.079f+.29f*sunlit,.096f+.31f*sunlit,.149f+.32f*sunlit};
        // A small, time-dependent skylight term keeps the meadow readable beneath the floating rock.
        for (const auto* name : {"Valley turf","Turf","Moss","Meadow","Alpine rock"})
        {
            const auto entry=art.materials.find(name);
            if(entry==art.materials.end()) continue;
            auto* surface=world.materials.GetComponent(entry->second);
            const auto tint=surface->baseColor;
            surface->SetEmissiveColor({tint.x*.69f,tint.y*.75f,tint.z*.71f,.039f+.15f*sunlit});
        }
        sky.horizon={.057f+.59f*sunlit,.072f+.62f*sunlit,.11f+.62f*sunlit};
        XMStoreFloat4(&sky.stars_rotation_quaternion,XMQuaternionRotationRollPitchYaw(.30f,a*.63f,0));
        for(size_t k=0;k<rainbows.size();++k){
            auto* m=world.materials.GetComponent(art.materials.at("Mist spectrum "+std::to_string(k)));
            m->baseColor.w=.26f*sunlit;m->SetDirty();
        }
    }

    struct Prompt {
        Interaction action=Interaction::None;
        const char* label="";
    };

    Prompt nearby() const {
        Prompt prompt;
        float best=3.15f;
        const auto offer=[&](Interaction action,const char* label,float3 position){
            const float distance=length(position-course.feet);
            if(distance<best){
                best=distance;
                prompt={action,label};
            }
        };
        offer(Interaction::Launch,expedition.racing?"Restart glide challenge":"Start glide challenge",onGround(kLaunch));
        offer(Interaction::Garden,"Plant a seed at camp",onGround(kCampGarden));
        offer(Interaction::Altar,"Read the ruin inscription",onGround(kRuinAltar));
        offer(Interaction::Chime1,"Ring chime I",onGround(kChimes[0]));
        offer(Interaction::Chime2,"Ring chime II",onGround(kChimes[1]));
        offer(Interaction::Chime3,"Ring chime III",onGround(kChimes[2]));
        if(expedition.ruinSolved){
            offer(Interaction::Portal,"Visit the hidden island",onGround(kRuinGate));
            offer(Interaction::Return,"Return to the valley",kHiddenIsland+float3(0,0,-2.7f));
        }
        for(unsigned i=0;i<kSeeds.size();++i)
            if(((expedition.seeds|expedition.flowers)&(1u<<i))==0)
                offer(Interaction(unsigned(Interaction::Seed1)+i),"Gather seed",onGround(kSeeds[i]));
        return prompt;
    }

    void arrive(float3 point, float look){
        if(aboard)resetBoat();
        if(horseMounted){
            auto& horse=shoreCreatures[HorseIndex];
            horse.home=horse.position;
            horseMounted=false;
        }
        attackWeapon=NoWeapon;
        castleRiding=false;
        keepRiding=false;
        keepOverview=false;
        wardOverview=false;
        course.feet=point;
        course.velocity={};
        course.grounded=true;
        course.gliding=false;
        course.yaw=look;
        yaw=look;
        resetHistory();
    }

    void arriveCreek(){
        harborOverview=false;
        expedition.racing=false;
        arrive(onGround({riverX(BridgeZ+12.f)+8.4f,0,BridgeZ+12.f}),-1.91f);
        pitch=.43f;
        refreshExpedition();
    }

    void arriveCastle(){
        harborOverview=false;
        expedition.racing=false;
        const auto spawn=castlePoint(-5.7f,0,-65.f);
        arrive(onGround(spawn),1.47f);
        pitch=-.24f;
        if(!verification&&!manualRayMode&&keepLift!=wi::ecs::INVALID_ENTITY)
            DXR(RayMode::Full);
        if(art.clearWard&&!verification)
            notify("Lower Ward: follow the lantern bridge behind you. The castle is ahead.");
        refreshExpedition();
    }

    void interact(Interaction action){
        using Strike=Expedition::Strike;
        switch(action){
        case Interaction::Launch:
            expedition.startRace();
            arrive(onGround(kLaunch)+float3(0,.14f,0),Pi*.5f);
            notify("Hold Space to rise through the wind. Follow the rings north.");
            break;
        case Interaction::Garden:
            if(!expedition.plantSeed()){
                notify("Find glowing seed plants along the trail and bring them here.");
                return;
            }
            notify("A flower bloomed. A golden bird now circles the launch trail.");
            saveExpedition();
            break;
        case Interaction::Altar:
            expedition.readClue(cycle>=kDaySeconds);
            notify(cycle>=kDaySeconds ? "Moon inscription: I follows the opening bell, III closes." :
                  "Sun inscription: the rite begins with the two-mark chime. Return at night (F9).");
            saveExpedition();
            break;
        case Interaction::Chime1:
        case Interaction::Chime2:
        case Interaction::Chime3:
            if(!verification){
                constexpr const wchar_t* tones[]={L"Assets/Chime1.wav",L"Assets/Chime2.wav",L"Assets/Chime3.wav"};
                PlaySoundW(tones[unsigned(action)-unsigned(Interaction::Chime1)],nullptr,SND_FILENAME|SND_ASYNC|SND_NODEFAULT);
            }
            switch(expedition.strike(unsigned(action)-unsigned(Interaction::Chime1))){
            case Strike::Unread: notify("Read the altar in daylight and at night (F8 / F9)."); break;
            case Strike::Wrong: notify("The sequence broke. Follow both inscriptions."); break;
            case Strike::Correct: notify("The ruins echo. Ring the next chime."); break;
            case Strike::Solved:
                notify("The gate has opened. Explore the hidden island.");
                saveExpedition();
                break;
            case Strike::AlreadySolved: notify("The gate is already open."); break;
            }
            break;
        case Interaction::Portal:
            expedition.racing=false;
            arrive(kHiddenIsland,1.86f);
            break;
        case Interaction::Return:
            arrive(onGround(kRuinGate)+float3(0,0,2.4f),Pi*.5f);
            course.feet=onGround(course.feet);
            break;
        case Interaction::Seed1:
        case Interaction::Seed2:
        case Interaction::Seed3:
            expedition.collectSeed(unsigned(action)-unsigned(Interaction::Seed1));
            notify("Seed collected. Take it to the camp planters.");
            saveExpedition();
            break;
        case Interaction::None:
            return;
        }
        refreshExpedition();
    }

    std::optional<float> ground(float3 p)const{
        if(expedition.ruinSolved&&p.y>=kHiddenIsland.y-1.f&&horizontalDistance(p,kHiddenIsland)<5.65f)
            return kHiddenIsland.y;
        for(size_t i=0;i<kIslands.size();++i){
            const float2 radius[]={{24,21},{23,20},{26,23},{20,18}};
            const auto center=kIslands[i];
            const auto d=(float2(p.x-center.x,p.z-center.z))/radius[i];
            if(dot(d,d)<.944f&&p.y>=center.y-2.0f)
                return i==1?center.y-headwaterCut(p.x-center.x,p.z-center.z):center.y;
        }
        if(isValley(p.x,p.z)){
            const float height=surface(p.x,p.z);
            if(art.clearWard&&wardClearing(p)){
                const auto local=p-castleBase;
                float top=height;
                for(const auto& s:wardSurfaces){
                    if(local.x<s.left||local.x>s.right||local.z<s.front||local.z>s.back)continue;
                    const float t=(local.z-s.front)/(s.back-s.front);
                    const float y=s.nearY+(s.farY-s.nearY)*t;
                    if(y<=local.y+.22f)top=std::max(top,castleBase.y+y);
                }
                return top;
            }
            if(castleGate!=wi::ecs::INVALID_ENTITY){
                const auto local=p-castleBase;
                if(keepLift!=wi::ecs::INVALID_ENTITY){
                    if(std::abs(local.x)<2.55f&&local.z>=37.48f&&local.z<42.1f&&local.y>=11.70f)
                        return castleBase.y+12.f;
                    if(std::hypot(local.x,local.z-KeepLiftDepth)<2.17f&&local.y>=keepLiftY-.30f)
                        return castleBase.y+keepLiftY;
                    const unsigned level=keepFloor(local.y+.18f);
                    const float floor=CastleLookoutHeight+level*KeepFloorStep;
                    const bool wings=level==3&&std::abs(local.x)<25.36f&&std::abs(local.x)>9.22f&&
                        (std::abs(local.z-51.5f)<2.26f||
                            (std::abs(local.x)>13.66f&&std::abs(local.z-51.5f)<7.36f));
                    const bool main=std::abs(local.x)<9.41f&&local.z>=39.70f&&local.z<64.70f&&
                        (std::abs(local.x)>=2.30f||local.z<=43.86f||local.z>=48.49f||
                            (floor==keepLiftY&&local.z<44.24f));
                    if((main||wings)&&local.y>=floor-.27f)return castleBase.y+floor;
                    // Below a landing's snapping band, an airborne player may still land on the floor below.
                    if(main&&level>0&&local.y>=floor-KeepFloorStep)
                        return castleBase.y+floor-KeepFloorStep;
                }
                if(std::abs(local.x)<5.f&&local.z>24.4f&&local.z<37.65f&&local.y>11.65f)
                    return castleBase.y+CastleLookoutHeight;
                if(std::hypot(local.x,local.z-CastleLiftDepth)<2.16f&&
                    local.y>castleLiftHeight-.30f)
                    return castleBase.y+castleLiftHeight+.018f;
                if(std::abs(local.x)<26.f&&local.z>=-27.f&&local.z<38.f)
                    return std::max(height,castleBase.y);
                if(std::abs(local.x)<3.88f&&local.z>=-64.f&&local.z<-27.f)
                    return std::max(height,castleBase.y+3.10f*(local.z+27.f)/37.f);
            }
            if(creekDoor!=wi::ecs::INVALID_ENTITY){
                const auto local=p-creekCottage;
                if(std::abs(local.x)<3.55f&&std::abs(local.z)<2.96f)return creekCottage.y+.101f;
                if(std::abs(local.x)<2.01f&&local.z>=2.96f&&local.z<4.57f)
                    return std::max(height,creekCottage.y+.103f);
                if(std::abs(local.x)<1.35f&&local.z>=4.57f&&local.z<4.87f)
                    return std::max(height,creekCottage.y-.025f);
            }
            if(std::abs(p.z-BridgeZ)<1.96f&&std::abs(p.x-riverX(BridgeZ))<9.12f)
                return std::max(height,BridgeY+.135f+
                    (creekDoor!=wi::ecs::INVALID_ENTITY?bridgeRise(p.x-riverX(BridgeZ)):0.f));
            for(const auto pad:{kLaunch,kLanding}){
                if(std::abs(p.x-pad.x)<2.29f&&std::abs(p.z-pad.z)<1.98f)
                    return std::max(height,onGround(pad).y+.135f);
            }
            return height;
        }
        if(inHarbor(p.x,p.z)){
            const float floor=harborFloor(p.x,p.z);
            if(std::abs(p.x-105.f)<2.39f&&p.z>-219.5f&&p.z<-187.3f)
                return std::max(floor,HarborWaterY+.67f);
            return floor;
        }
        return {};
    }
    bool verifyMotion() const {
        auto getGround=[&](float3 p){return ground(p);};
        const auto floor=ground(valleySpawn);
        if(!floor||std::abs(*floor-valleySpawn.y-.135f)>.02f) return false;
        Course actor;
        actor.feet=valleySpawn+float3(0,.135f,0);
        for(int i=0;i<90;++i)actor.tick(1.f/165.f,{1,0,1.58f,false,false},getGround,bounds);
        if(horizontalDistance(actor.feet,valleySpawn)<1.1f || std::abs(actor.feet.y-surface(actor.feet.x,actor.feet.z))>.32f) return false;
        auto obstacle=bounds;
        obstacle.add({103,surface(103,-23)-.20f,-20},float2(.47f),3);
        float3 point=valleySpawn+float3(0,.135f,0),velocity(0,0,41);
        obstacle.movePlayer(point,velocity,.28f,getGround);
        if(point.z>=-20.65f) return false;
        point=float3(77,-15,15);velocity=float3(0,-12,0);
        for(int i=0;i<130;++i) obstacle.movePlayer(point,velocity,.016f,getGround);
        return std::abs(point.y-surface(point.x,point.z))<.13f;
    }
    bool verifyImportedArt() const {
        const auto* player=world.objects.GetComponent(pilot);
        if(!player||player->meshID!=art.meshes.at(adventureReady?"Naidan adventurer":"Naidan original"))return false;
        const auto* model=world.meshes.GetComponent(player->meshID);
        if(!model||model->indices.empty())return false;
        for(const auto* name:{"Naidan warm yellow","Naidan green iris","Naidan mouth interior"}){
            const auto part=art.materials.find(name);
            if(part==art.materials.end()||std::none_of(model->subsets.begin(),model->subsets.end(),
                [&](const auto& subset){return subset.materialID==part->second;}))return false;
        }
        for(const auto& [name,size]:{std::pair{"Canopy green",2048u},std::pair{"Spruce needle cards",2048u},
                                    std::pair{"Alpine snow",1024u}}){
            const auto entry=art.materials.find(name);
            if(entry==art.materials.end())return false;
            const auto* surface=world.materials.GetComponent(entry->second);
            if(!surface||(size==2048&&!surface->IsAlphaTestEnabled()))return false;
            for(auto slot:{MaterialComponent::BASECOLORMAP,MaterialComponent::NORMALMAP}){
                const auto& map=surface->textures[slot].resource;
                if(!map.IsValid()||!map.GetTexture().IsValid()||
                   map.GetTexture().desc.width!=size||map.GetTexture().desc.height!=size)return false;
            }
        }
        return true;
    }
    bool verifyHarbor() const {
        const auto sample=[](float x,float z){return HarborWaterY-harborFloor(x,z);};
        const float shallow=sample(105,-197),tide=sample(105,-212),deep=sample(105,-493);
        if(!(shallow>0&&shallow<1.f&&tide>shallow+1.f&&deep>tide+15.f))return false;
        if(std::abs(harborFloor(105,HarborNorth)-surface(105,HarborNorth))>.001f)return false;
        for(float z=HarborNorth;z>-202.f;z-=2.f)
            if(harborFloor(riverX(z),z)>=HarborWaterY-.60f)return false;
        const auto dock=ground({105,HarborWaterY,-206});
        if(!dock||*dock<HarborWaterY+.6f)return false;
        const auto* water=world.materials.GetComponent(art.materials.at("Harbor sea"));
        const auto* sky=world.materials.GetComponent(art.materials.at("Milky Way"));
        return water&&water->shaderType==MaterialComponent::SHADERTYPE_WATER&&
            water->extinctionColor.x<water->extinctionColor.y&&water->extinctionColor.y<water->extinctionColor.z&&
            water->textures[MaterialComponent::NORMALMAP].resource.IsValid()&&
            sky&&sky->textures[MaterialComponent::BASECOLORMAP].resource.IsValid()&&harborLamps.size()==12;
    }
    bool verifyRiver() const {
        const float z=17.f,center=riverX(z);
        const float pool=HarborWaterY-surface(center,z);
        const float shallow=HarborWaterY-surface(center+6.f,z);
        const float run=HarborWaterY-surface(riverX(-45.f),-45.f);
        if(pool<2.8f||shallow<=0||shallow>1.1f||pool<run+1.3f)return false;
        const auto poolTint=wi::Color(waterTint(pool,0.f));
        const auto bankTint=wi::Color(waterTint(shallow,0.f));
        if(poolTint.getG()>=bankTint.getG()||poolTint.getR()>=bankTint.getR())return false;
        const auto* river=world.materials.GetComponent(art.materials.at("River depth water"));
        const auto* sea=world.materials.GetComponent(art.materials.at("Harbor sea"));
        const auto* stream=world.materials.GetComponent(art.materials.at("Waterfall headwater"));
        const float depth=HarborWaterY-surface(riverX(HarborNorth),HarborNorth);
        const float estuaryDepth=HarborWaterY-harborFloor(riverX(HarborNorth),HarborNorth);
        return river&&sea&&stream&&river->shaderType==MaterialComponent::SHADERTYPE_WATER&&
            river->extinctionColor.x==sea->extinctionColor.x&&river->extinctionColor.y==sea->extinctionColor.y&&
            river->extinctionColor.z==sea->extinctionColor.z&&
            waterTint(depth,1.f)==waterTint(estuaryDepth,1.f)&&
            river->textures[MaterialComponent::NORMALMAP].name==sea->textures[MaterialComponent::NORMALMAP].name&&
            stream->transmission>0&&!stream->HasPlanarReflection()&&headwaterCut(5.f,headwaterZ(5.f))>.25f;
    }
    bool verifyExpedition() const {
        Expedition test;
        using Strike=Expedition::Strike;
        if(test.strike(1)!=Strike::Unread)return false;
        test.readClue(false);test.readClue(true);
        if(test.strike(0)!=Strike::Wrong||test.strike(1)!=Strike::Correct||
           test.strike(0)!=Strike::Correct||test.strike(2)!=Strike::Solved)return false;
        if(!test.collectSeed(1)||test.collectSeed(1)||!test.plantSeed()||test.plantSeed())return false;
        std::stringstream save;
        test.write(save);
        const auto restored=Expedition::read(save);
        if(restored.flowers!=2||!restored.ruinSolved||restored.racing)return false;

        Course flyer;
        flyer.feet=valleySpawn+float3(0,.135f,0);
        test.startRace();
        constexpr float step=1.f/120;
        for(int frame=0;frame<3600&&test.racing;++frame){
            const auto before=flyer.feet;
            const bool flying=test.nextGate<kGlideGates.size();
            const float remaining=kLanding.z-flyer.feet.z;
            const float move=flying?0.f:std::clamp(remaining*.22f-flyer.velocity.z*.19f,-1.f,1.f);
            const float steer=flying?Pi*.5f:std::atan2(1.f,(kLanding.x-flyer.feet.x)*.10f);
            flyer.tick(step,{move,0,steer,frame==0,flying},[&](float3 p){return ground(p);},bounds);
            test.advanceRace(before,flyer.feet,flyer.gliding,step);
            if(test.finishRace(flyer.feet,flyer.grounded))return test.bestTime>0;
        }
        std::ofstream("expedition-check.txt")<<"last gate "<<test.nextGate<<" at "
            <<flyer.feet.x<<' '<<flyer.feet.y<<' '<<flyer.feet.z<<'\n';
        return false;
    }
    bool verifyInteractions(){
        const auto use=[&](float3 location,Interaction expected){
            course.feet=location;
            const auto prompt=nearby();
            if(prompt.action!=expected)return false;
            interact(prompt.action);
            return true;
        };
        if(!use(onGround(kSeeds[0]),Interaction::Seed1)||expedition.seeds!=1||
           world.objects.GetComponent(seeds[0])->IsRenderable())return false;
        if(!use(onGround(kCampGarden),Interaction::Garden)||expedition.flowers!=1||
           !world.objects.GetComponent(flowers[0])->IsRenderable())return false;
        cycle=kDayPreview;
        if(!use(onGround(kRuinAltar),Interaction::Altar)||!expedition.foundDay)return false;
        cycle=kNightPreview;
        if(!use(onGround(kRuinAltar),Interaction::Altar)||!expedition.foundNight)return false;
        if(!use(onGround(kChimes[1]),Interaction::Chime2)||
           !use(onGround(kChimes[0]),Interaction::Chime1)||
           !use(onGround(kChimes[2]),Interaction::Chime3)||!expedition.ruinSolved||
           !world.objects.GetComponent(hiddenIsland)->IsRenderable())return false;
        if(!use(onGround(kRuinGate),Interaction::Portal)||course.feet.y!=kHiddenIsland.y||
           ground(course.feet)!=kHiddenIsland.y)return false;
        if(!use(kHiddenIsland+float3(0,0,-2.7f),Interaction::Return)||!isValley(course.feet.x,course.feet.z)||
           course.feet.y>=0)return false;
        if(!use(onGround(kLaunch),Interaction::Launch)||!expedition.racing||
           !world.objects.GetComponent(glideRings[0])->IsRenderable())return false;
        expedition={};
        refreshExpedition();
        arrive(valleySpawn+float3(0,.135f,0),1.86f);
        course.yaw+=Pi;
        cycle=kDayPreview;
        noticeTime=0;
        return true;
    }
    void Update(float dt) override {
        if(!ready)return;
        const bool wasReading=qixinPanelActive;
        if(movementKeys.take('J')&&qixin.available()){
            qixinPanelActive=!qixinPanelActive;
            if(qixinPanelActive){
                qixin.today();
                qixinStatus.clear();
                timeBar.dragging=false;
                cameraDrag.held=false;
                if(GetCapture())ReleaseCapture();
            }
        }
        if(qixinPanelActive&&movementKeys.take(VK_ESCAPE))qixinPanelActive=false;
        if(qixinPanelActive){
            if(movementKeys.take('N'))qixin.next();
            if(movementKeys.take(VK_RETURN)&&qixin.hasDesktop())qixinStatus=qixin.openDesktop();
        }
        if(wasReading||qixinPanelActive){
            movementKeys.tapped.fill(false);
            movementKeys.takeInteraction();
            movementKeys.takeDoor();
            cameraDrag.take();
            if(qixinPanelActive){
                wi::RenderPath3D::Update(dt);
                return;
            }
        }
        const float clockStep=std::max(0.f,dt); dt=std::clamp(dt,0.f,.06f);
        if(clockStep>0){
            if(averageFrameTime==0)averageFrameTime=clockStep;
            averageFrameTime+=(clockStep-averageFrameTime)*std::min(1.f,clockStep*4.f);
            fpsRefresh+=clockStep;
            if(fpsRefresh>=.5f){
                displayFps=int(std::lround(1.f/averageFrameTime));
                fpsRefresh=0;
            }
        }
        if(wi::input::Press(wi::input::KEYBOARD_BUTTON_F3)){
            manualRayMode=true;
            DXR(RayMode((unsigned(rayMode)+1)%4));
            if(rayMode==RayMode::Off&&!wi::graphics::GetDevice()->CheckCapability(wi::graphics::GraphicsDeviceCapability::RAYTRACING))
                notify("Hardware ray tracing is unavailable on this device.");
        }
        if(wi::input::Press(wi::input::KEYBOARD_BUTTON_F4)){
            setUpscale(Upscale((unsigned(upscale)+1)%4));
        }
        if(creekDoor!=wi::ecs::INVALID_ENTITY&&wi::input::Press(wi::input::KEYBOARD_BUTTON_F5)){
            arriveCreek();
        }
        if(wi::input::Press(wi::input::KEYBOARD_BUTTON_F6)){
            harborOverview=false;
            expedition.racing=false;
            arrive(valleySpawn+float3(0,.135f,0),1.86f);
            course.yaw+=Pi;
            refreshExpedition();
        }
        if(wi::input::Press(wi::input::KEYBOARD_BUTTON_F7)){
            if(aboard)resetBoat();
            if(horseMounted){
                shoreCreatures[HorseIndex].home=shoreCreatures[HorseIndex].position;
                horseMounted=false;
            }
            harborOverview=false;
            castleRiding=false;
            keepRiding=false;
            keepOverview=false;
            expedition.racing=false;course.respawn();yaw=0;resetHistory();refreshExpedition();
        }
        if(wi::input::Press(wi::input::KEYBOARD_BUTTON_F8)){cycle=kDayPreview;resetHistory();}
        if(wi::input::Press(wi::input::KEYBOARD_BUTTON_F9)){cycle=kNightPreview;resetHistory();}
        if(wi::input::Press(wi::input::KEYBOARD_BUTTON_F10)){
            harborOverview=false;
            expedition.racing=false;
            arrive(onHarbor(HarborLookout),-2.58f);
            pitch=.41f;
            refreshExpedition();
        }
        if(wi::input::Press(wi::input::KEYBOARD_BUTTON_F11)){
            harborOverview=!harborOverview;
            keepRiding=false;
            keepOverview=false;
            expedition.racing=false;
            refreshExpedition();
            resetHistory();
        }
        if(castleGate!=wi::ecs::INVALID_ENTITY&&wi::input::Press(wi::input::KEYBOARD_BUTTON_F12)){
            arriveCastle();
        }
        if(adventureReady){
            if(movementKeys.take(VK_TAB))bagOpen=!bagOpen;
            if(movementKeys.take(VK_F1)){
                const bool loaded=restoreAdventure(L"Adventure.save");
                notify(loaded?"Adventure loaded.":"No valid adventure save found.");
            }
            if(movementKeys.take(VK_F2))saveAdventure(true);
            if(movementKeys.take('P')){
                harborOverview=false;
                bagOpen=false;
                expedition.racing=false;
                arrive(pierSeat(),-Pi*.5f);
                pitch=.16f;
                refreshExpedition();
                notify("Tidelight Pier. E boards the fishing boat.");
            }
            if(movementKeys.take('M')){
                harborOverview=false;
                bagOpen=false;
                expedition.racing=false;
                arrive(meadowEntry(),0);
                pitch=.17f;
                refreshExpedition();
                notify("Russet Meadow. Follow the deer tracks or gather berries to befriend the horse.");
            }
            if(movementKeys.take('0'))equipAdventure(NoWeapon);
            for(unsigned i=0;i<WeaponCount;++i)if(movementKeys.take('1'+i))equipAdventure(i);
            if(movementKeys.take('Q'))healAdventure(false);
            if(movementKeys.take('H'))healAdventure(true);
            if(movementKeys.take('R'))beginAdventureAttack();
        }
        if(timeBar.toggle){
            timeRunning=!timeRunning;
            timeBar.toggle=false;
        }
        if(timeBar.value){
            cycle=phaseAt(std::min(23.999f,*timeBar.value*24.f));
            timeRunning=false;
            timeBar.value.reset();
            resetHistory();
        }
        yaw-=movementKeys.axis(VK_RIGHT,VK_LEFT)*dt*1.75f;
        pitch=std::clamp(pitch+movementKeys.axis(VK_UP,VK_DOWN)*dt*.85f,-.36f,.62f);
        const POINT drag=cameraDrag.take();
        yaw=std::remainder(yaw-float(drag.x)*.005f,2*Pi);
        pitch=std::clamp(pitch-float(drag.y)*.005f,-.36f,.62f);
        const auto nearbyCastleAction=nearbyCastle();
        const bool isRiding=keepRiding||castleRiding;
        const bool useInteraction=movementKeys.takeInteraction()&&!harborOverview&&!isRiding&&!bagOpen;
        if(useInteraction&&!adventureInteract()){
            if(nearbyCastleAction==CastleAction::KeepLift)useKeepLift(true);
            else interact(nearby().action);
        }
        const bool useDoor=movementKeys.takeDoor()&&!harborOverview&&!isRiding&&!bagOpen;
        if(useDoor&&aboard)adventureFish();
        const auto castleAction=useDoor&&!aboard?nearbyCastleAction:CastleAction::None;
        const int wardAction=useDoor&&!aboard?nearbyWard():-1;
        if(wardAction>=0)useWard(unsigned(wardAction));
        updateCreekDoor(dt,useDoor&&!aboard&&castleAction==CastleAction::None&&wardAction<0);
        if(harborOverview)castleRiding=false;
        const bool castleCarried=updateCastle(dt,castleAction);
        const bool keepCarried=updateKeep(dt,clockStep);
        auto controls=harborOverview||bagOpen?Course::Controls{}:movementKeys.controls(yaw,jumpLast);
        if(horseMounted){controls.jump=false;controls.holdGlider=false;}
        const auto previous=course.feet;
        const float movementScale=horseMounted?1.78f:movementKeys.down[VK_SHIFT]?.37f:1.f;
        if(!aboard&&!castleCarried&&!keepCarried)
            course.tick(dt,controls,[&](float3 p){return ground(p);},bounds,movementScale);
        adventureTick(dt,controls);
        jumpLast=controls.holdGlider;
        if(expedition.racing){
            if(length(previous-course.feet)>10.f){
                expedition.racing=false;
                notify("Challenge cancelled. Return to the launch pad to try again.");
                refreshExpedition();
            }else if(expedition.advanceRace(previous,course.feet,course.gliding,clockStep)){
                if(expedition.nextGate==kGlideGates.size())
                    notify("All rings cleared. Release Space and land on the north pad.");
                refreshExpedition();
            }else if(!expedition.racing){
                notify("Time is up. Return to the launch pad to try again.");
                refreshExpedition();
            }
            if(expedition.finishRace(course.feet,course.grounded)){
                notify("Glide challenge complete. Your best time is saved.");
                saveExpedition();
                refreshExpedition();
            }
        }
        noticeTime=std::max(0.f,noticeTime-clockStep);
        if(timeRunning)cycle=std::fmod(cycle+clockStep,CycleSeconds);
        beaconAngle=std::fmod(beaconAngle+clockStep*(2*Pi/15.f),2*Pi);
        updateChapelDistance();
        lighting();
        const float speed=std::hypot(course.velocity.x,course.velocity.z);
        const float weight=course.grounded ? std::min(speed/2.0f,1.0f) : 0.0f;
        gait+=speed*dt*2.8f;
        const float sway=weight*.16f*std::sin(gait);
        const float bob=weight*.035f*std::abs(std::sin(gait));
        const float rideHeight=horseMounted?1.61f:0.f;
        art.pose(pilot,course.feet+float3(0,bob+rideHeight,0),-course.yaw,.98f,0,sway);
        if(adventureReady)updateAdventureVisuals(bob+rideHeight,sway);
        art.pose(glider,course.gliding?course.feet+float3(0,2.2f,0):float3(0,-650,0),-course.yaw);
        for(int i=0;i<6;++i)art.pose(bells[i],(course.progress.bells&(1u<<i))?float3(0,-650,0):course.bellPosition(i),course.time*.76f,.75f);
        for(int i=0;i<7;++i){
            const float t=course.time*.45f+i*.41f;
            const float3 p(91+21*std::cos(t),-9+i*.52f+2.2f*std::sin(t*2+i),38+14*std::sin(t));
            const float angle=std::atan2(14*std::cos(t),-24*std::sin(t));
            const float wing=.58f*std::sin(course.time*12.f+i);
            art.pose(birds[i],p,-angle,.84f,wing);
            art.pose(birds[7+i],p,-angle,.84f,-wing);
        }
        if(expedition.flowers){
            const float t=course.time*.54f;
            const float3 p(105+3*std::cos(t),-18.f+.72f*std::sin(2*t),-30+8*std::sin(t));
            const float angle=std::atan2(8*std::cos(t),-3*std::sin(t));
            const float wing=.58f*std::sin(course.time*12.f);
            for(int i=0;i<2;++i){
                visible(guideWings[i],true);
                art.pose(guideWings[i],p,-angle,.69f,i==0?wing:-wing);
            }
        }
        const auto forward=heading(yaw);
        const auto head=course.feet+float3(0,1.58f+rideHeight,0);
        auto at=head-forward*6.1f+float3(0,1.53f+5*pitch,0);
        if(aboard)at=head-forward*12.8f+cameraRight(yaw)*3.f+float3(0,5.3f+5*pitch,0);
        if(horseMounted)at=head-forward*8.1f+cameraRight(yaw)*1.75f+float3(0,1.22f+5*pitch,0);
        if(auto floor=ground(at))at.y=std::max(at.y,*floor+.45f);
        at=bounds.avoidCamera(head,at);
        auto target=head+forward*10+float3(0,2.2f,0);
        if(horseMounted)target=head+forward*9.5f+float3(0,.28f,0);
        if(harborOverview){
            at={137,HarborWaterY+46,-157};
            target={80,HarborWaterY+15,-229};
        }
        if(keepOverview){
            at=castlePoint(-57.f,10.f,-53.f);
            target=castlePoint(-.25f,44.f,31.f);
        }
        if(wardOverview){
            at=castlePoint(-109,46,-94);
            target=castlePoint(-55,14,-6);
        }
        eye.fov=harborOverview?Pi*.390f:Pi*.405f;
        eye.width=float(GetPhysicalWidth());eye.height=float(GetPhysicalHeight());
        eye.Eye=dx(at+float3(0,RenderHeight,0));eye.At=dx(normalize(target-at));eye.Up=XMFLOAT3(0,1,0);eye.UpdateCamera();
        art.pose(milkyWay,at);
        wi::RenderPath3D::Update(dt);
    }
    mutable std::array<HudText,7> statusText;
    mutable std::array<HudText,7> timeText;

    void drawHudText(HudText& line,const std::string& text,float x,float y,int height,wi::graphics::CommandList cmd)const{
        line.draw(text,x,y,height,*this,colorspace!=wi::graphics::ColorSpace::SRGB,GetHDRScaling(),cmd);
    }

    void drawTimeBar(wi::graphics::CommandList cmd)const{
        constexpr float x=18.f,left=98.f;
        const float y=GetLogicalHeight()-60.f,w=TimeBar::width(GetLogicalWidth()),range=std::max(1.f,w-101.f);
        const auto box=[&](float bx,float by,float bw,float bh,const XMFLOAT4& color){
            wi::image::Draw(wi::texturehelper::getWhite(),wi::image::Params(bx,by,bw,bh,color),cmd);
        };
        box(x,y,w,43,{.039f,.060f,.084f,.89f});
        box(x+5,y+5,37,33,{.11f,.19f,.24f,.92f});
        box(left,y+21,range,3,{.31f,.40f,.45f,.90f});
        for(int i=1;i<4;++i)box(left+range*(i*.25f),y+16,1,13,{.60f,.74f,.76f,.7f});
        const auto hour=hourAt(cycle);
        box(left+range*(hour/24.f)-3,y+12,6,21,{1.f,.74f,.30f,1});
        drawHudText(timeText[0],timeRunning?"II":">",x+10,y+11,13,cmd);
        char clock[16];
        const auto minutes=int(hour*60.f);
        sprintf_s(clock,"%02d:%02d",minutes/60,minutes%60);
        drawHudText(timeText[1],clock,x+45,y+11,13,cmd);
        drawHudText(timeText[2],"00",left,y+30,10,cmd);
        drawHudText(timeText[3],"06",left+range*.25f-4,y+30,10,cmd);
        drawHudText(timeText[4],"12",left+range*.50f-4,y+30,10,cmd);
        drawHudText(timeText[5],"18",left+range*.75f-4,y+30,10,cmd);
        drawHudText(timeText[6],"24",left+range-12,y+30,10,cmd);
    }

    void Compose(wi::graphics::CommandList cmd)const override{
        wi::RenderPath3D::Compose(cmd);
        // Draw the HUD at output resolution, independently of FSR and the scene render scale.
        wi::image::SetCanvas(*this);
        if(qixinPanelActive){
            qixin.draw(*this,cmd,colorspace!=wi::graphics::ColorSpace::SRGB,GetHDRScaling(),qixinStatus);
            return;
        }
        const bool inCastle=castleGate!=wi::ecs::INVALID_ENTITY&&
            horizontalDistance(course.feet,castleBase)<110.f&&course.feet.y<castleBase.y+103;
        const bool inWard=art.clearWard&&wardClearing(course.feet)&&course.feet.y<castleBase.y+32.f;
        drawHudText(statusText[0],message.empty()?(harborOverview||inHarbor(course.feet.x,course.feet.z)?
            "DRIFT ISLANDS  /  TIDELIGHT HARBOR":
            inWard?"DRIFT ISLANDS  /  CROWNWATCH LOWER WARD":
            inCastle?"DRIFT ISLANDS  /  CROWNWATCH CASTLE":
            creekDoor!=wi::ecs::INVALID_ENTITY&&horizontalDistance(course.feet,creekCottage)<38.f&&
            std::abs(course.feet.y-creekCottage.y)<10.f?"DRIFT ISLANDS  /  WOODLAND CREEK":
            "DRIFT ISLANDS  /  AZURE VALLEY"):message,22,20,19,cmd);
        const char* dxrLabels[]={"OFF","SHADOWS","BALANCED","FULL"};
        const char* fsrLabels[]={"OFF","QUALITY","BALANCED","PERFORMANCE"};
        const char* dxrLabel=dxrLabels[unsigned(rayMode)];
        drawHudText(statusText[1],std::string("WASD move  |  Space glide  |  E interact  |  F3 DXR ")+dxrLabel+
          "  |  F4 FSR 2 "+fsrLabels[unsigned(upscale)]+(creekDoor!=wi::ecs::INVALID_ENTITY?"  |  F5 Creek":"")+
          "  |  F6 Valley  |  F10 Harbor  |  F11 Overview"+(castleGate!=wi::ecs::INVALID_ENTITY?std::string("  |  F12 Castle"):"")+
          (qixin.available()?"  |  J Qixin":""),22,48,15,cmd);
        const float clockHour=hourAt(cycle);
        const auto minutes=int(clockHour*60.f)%1440;
        const auto count=[](unsigned bits){return int(bits&1)+int((bits>>1)&1)+int((bits>>2)&1);};
        char clock[160];
        sprintf_s(clock,"%02d:%02d   |   Wind bells %d / 6   |   Seeds %d   |   Garden %d / 3   |   Ruins %s   |   %d FPS",
            minutes/60,minutes%60,course.bellCount(),count(expedition.seeds),count(expedition.flowers),
            expedition.ruinSolved?"open":"sealed",displayFps);
        drawHudText(statusText[2],clock,22,70,15,cmd);
        const auto prompt=nearby();
        if(!harborOverview&&inWard){
            const auto objective=wardProgress&16?std::string("Lower Ward beacon lit"):
                wardProgress&8?std::string("Climb the bastion and light its roof beacon"):
                (wardProgress&7)==7?std::string("Awaken the chapel altar"):
                "House lanterns "+std::to_string(count(wardProgress))+" / 3  |  Search the three lofts";
            drawHudText(statusText[3],objective,22,98,15,cmd);
        }else if(!harborOverview&&inCastle){
            const auto objective=eastTime>0?"Eastern sprint  |  "+std::to_string(int(std::ceil(eastTime)))+" s  |  "+
                std::to_string(eastStage)+" / 3":
                castleBellRung&&keepLift!=wi::ecs::INVALID_ENTITY?
                    std::string(keepCrowned?"Crown lit":"High keep  |  Seals "+std::to_string(count(keepSeals))+" / 3")+
                    "  |  West "+(lensNotch==2?"aligned":"observatory")+"  |  East "+(eastComplete?"lit":"beacons"):
                castleBellRung?std::string("Crownwatch restored"):
                castleRelay<3?"Prisms "+std::to_string(castleRelay)+" / 3  |  Sentinel by the gate holds the clue":
                std::string("Lift powered  |  Ring the bell at the upper landing");
            drawHudText(statusText[3],objective,22,98,15,cmd);
        }else if(!harborOverview&&prompt.action!=Interaction::None){

            drawHudText(statusText[3],std::string("[E] ")+prompt.label,22,98,15,cmd);
        }
        const auto castleAction=nearbyCastle();
        const int wardAction=nearbyWard();
        if(wardAction>=0&&!castleRiding&&!keepRiding)
            drawHudText(statusText[6],std::string("[F] ")+wardPrompt(unsigned(wardAction)),22,177,15,cmd);
        else if(castleAction!=CastleAction::None&&!castleRiding&&!keepRiding)
            drawHudText(statusText[6],std::string("[F] ")+castlePrompt(castleAction),22,177,15,cmd);
        else if(!harborOverview&&atCreekDoor())
            drawHudText(statusText[6],creekDoorOpen?"[F] Close door":"[F] Open door",22,177,15,cmd);
        if(expedition.racing||expedition.bestTime>0){

            if(expedition.racing){
                sprintf_s(clock,"Glide %u / %zu   |   %.1f s left   |   %s",expedition.nextGate,kGlideGates.size(),
                          kRaceLimit-expedition.elapsed,expedition.nextGate==kGlideGates.size()?"Land on the north pad":"Fly through the lit ring");
            }else sprintf_s(clock,"Best glide time %.2f s",expedition.bestTime);
            drawHudText(statusText[4],clock,22,124,15,cmd);
        }

        if(noticeTime>0)drawHudText(statusText[5],notice,22,151,15,cmd);
        drawTimeBar(cmd);
        drawAdventure(cmd);
    }
};
}
wi::Application app;
LRESULT CALLBACK wnd(HWND hwnd,UINT msg,WPARAM wp,LPARAM lp){
    if(msg==WM_SIZE&&wp!=SIZE_MINIMIZED&&app.is_window_active){app.SetWindow(hwnd);return 0;}
    if(msg==WM_KEYDOWN&&wp==VK_ESCAPE&&!qixinPanelActive){
        if(!(lp&(1LL<<30)))PostQuitMessage(0);
        return 0;
    }
    if(qixinPanelActive&&(msg==WM_LBUTTONDOWN||msg==WM_MOUSEMOVE||msg==WM_LBUTTONUP))return 0;
    if(msg==WM_LBUTTONDOWN){if(!timeBar.begin(hwnd,lp))cameraDrag.begin(hwnd,lp);return 0;}
    if(msg==WM_MOUSEMOVE){
        if(timeBar.dragging)timeBar.scrub(hwnd,lp);
        else cameraDrag.move(lp);
        return 0;
    }
    if(msg==WM_LBUTTONUP){
        if(timeBar.dragging){timeBar.scrub(hwnd,lp);timeBar.dragging=false;}
        cameraDrag.held=false;
        if(GetCapture()==hwnd)ReleaseCapture();
        return 0;
    }
    if(msg==WM_CAPTURECHANGED){cameraDrag.held=false;timeBar.dragging=false;}
    if(msg==WM_KILLFOCUS){
        timeBar.dragging=false;
        cameraDrag.held=false;
        cameraDrag.take();
        movementKeys.down.fill(false);
        movementKeys.tapped.fill(false);
        movementKeys.interact=false;
        movementKeys.doorPressed=false;
        if(GetCapture()==hwnd)ReleaseCapture();
    }
    if((msg==WM_KEYDOWN||msg==WM_KEYUP)&&movementKeys.set(wp,msg==WM_KEYDOWN))return 0;
    if(msg==WM_INPUT){wi::input::rawinput::ParseMessage((void*)lp);return 0;}
    if(msg==WM_DESTROY){PostQuitMessage(0);return 0;}
    return DefWindowProcW(hwnd,msg,wp,lp);
}
bool verifyMovementKeys(HWND window){
    using namespace Drift;
    const auto floor=[](Drift::float3) -> std::optional<float> {return 0.f;};
    const CollisionWorld empty;
    const auto run=[&](float yaw){
        const auto forward=heading(yaw);
        const auto forwardDX=dx(forward);
        const auto cross=XMVector3Cross(XMVectorSet(0,1,0,0),XMLoadFloat3(&forwardDX));
        XMFLOAT3 screenRight;
        XMStoreFloat3(&screenRight,cross);
        const Drift::float3 right(screenRight.x,screenRight.y,screenRight.z);
        const std::pair<WPARAM,Drift::float3> expected[]={{'W',forward},{'S',-1.f*forward},{'D',right},{'A',-1.f*right}};
        for(const auto& [key,direction]:expected){
            SendMessageW(window,WM_KEYDOWN,key,0);
            const auto controls=movementKeys.controls(yaw,false);
            SendMessageW(window,WM_KEYUP,key,0);
            Course walker;
            walker.feet=Drift::float3(0);
            for(int i=0;i<55;++i)walker.tick(1.f/165.f,controls,floor,empty);
            if(dot(walker.feet,direction)<1.4f || length(walker.feet-direction*dot(walker.feet,direction))>.01f)
                return false;
        }
        SendMessageW(window,WM_KEYDOWN,'W',0);
        SendMessageW(window,WM_KEYDOWN,'D',0);
        const auto diagonal=movementKeys.controls(yaw,false);
        SendMessageW(window,WM_KILLFOCUS,0,0);
        if(movementKeys.axis('W','S')||movementKeys.axis('D','A'))return false;
        Course walker;
        walker.feet=Drift::float3(0);
        for(int i=0;i<55;++i)walker.tick(1.f/165.f,diagonal,floor,empty);
        if(dot(walker.feet,forward)<1.f || dot(walker.feet,right)<1.f || length(walker.feet)>2.3f)
            return false;
        Course glider;
        glider.feet=Drift::float3(0,9,0);
        glider.grounded=false;
        glider.gliding=true;
        for(int i=0;i<55;++i)glider.tick(1.f/165.f,{0,1,yaw,false,true},floor,empty);
        return dot(glider.feet,right)>0.1f;
    };
    if(!run(0)||!run(1.86f))return false;
    SendMessageW(window,WM_KEYDOWN,'E',0);
    SendMessageW(window,WM_KEYDOWN,'E',0);
    SendMessageW(window,WM_KEYUP,'E',0);
    if(!movementKeys.takeInteraction()||movementKeys.takeInteraction())return false;
    SendMessageW(window,WM_LBUTTONDOWN,MK_LBUTTON,MAKELPARAM(104,100));
    SendMessageW(window,WM_MOUSEMOVE,MK_LBUTTON,MAKELPARAM(184,105));
    SendMessageW(window,WM_LBUTTONUP,0,MAKELPARAM(184,105));
    const POINT delta=cameraDrag.take();
    return delta.x==80 && run(1.86f-float(delta.x)*.005f);
}

namespace wi::renderer { uint64_t DriftSharcDispatchCount(); uint64_t DriftNrdFrameCount(); void DriftShutdownNrd(); uint64_t DriftKickstartFrameCount(); void DriftShutdownKickstart(); DirectX::XMUINT2 DriftRtxdiReuseCounts(); }

int WINAPI wWinMain(HINSTANCE instance,HINSTANCE,LPWSTR arguments,int show){
    using Clock=std::chrono::steady_clock;
    const bool verify=std::wstring_view(arguments).find(L"--verify")!=std::wstring_view::npos;
    const bool verifyTrees=std::wstring_view(arguments).find(L"--verify-trees")!=std::wstring_view::npos;
    const bool verifyCreek=std::wstring_view(arguments).find(L"--verify-creek")!=std::wstring_view::npos;
    const bool verifyCastle=std::wstring_view(arguments).find(L"--verify-castle")!=std::wstring_view::npos;
    const bool verifyKeep=std::wstring_view(arguments).find(L"--verify-keep")!=std::wstring_view::npos;
    const bool verifyWard=std::wstring_view(arguments).find(L"--verify-ward")!=std::wstring_view::npos;
    const bool verifyPerf=std::wstring_view(arguments).find(L"--verify-perf")!=std::wstring_view::npos;
    const bool verifyAdventure=std::wstring_view(arguments).find(L"--verify-adventure")!=std::wstring_view::npos;
    const bool verifyChapel=std::wstring_view(arguments).find(L"--verify-chapel-distance")!=std::wstring_view::npos;
    const bool verifyQixin=std::wstring_view(arguments).find(L"--verify-qixin")!=std::wstring_view::npos;
    SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    WNDCLASSW wc{};wc.hInstance=instance;wc.lpfnWndProc=wnd;wc.lpszClassName=L"DriftIslandsWicked";wc.hCursor=LoadCursor(nullptr,IDC_ARROW);RegisterClassW(&wc);
    const int width=verifyChapel?1942:verify?1100:std::min(2560,GetSystemMetrics(SM_CXSCREEN)-72);
    const int height=verifyChapel?1136:verify?660:std::min(1440,GetSystemMetrics(SM_CYSCREEN)-95);
    HWND window=CreateWindowW(wc.lpszClassName,L"Drift Islands | Wicked Engine",WS_OVERLAPPEDWINDOW,CW_USEDEFAULT,0,width,height,nullptr,nullptr,instance,nullptr);
    if(!window)return 2;
    wi::arguments::Parse(arguments);
    if(const char* shaders=std::getenv("DRIFT_SHADER_SOURCE"))wi::renderer::SetShaderSourcePath(std::string(shaders)+"/");
    app.SetWindow(window);
    app.setTargetFrameRate(165);app.setFrameRateLock(true);app.setFrameSkip(true);
    Drift::RidgePath path;
    path.verification=verify;
    path.adventureVerification=verifyAdventure;
    auto init=Clock::now();
    if(!verify)ShowWindow(window,show);
    app.Initialize();
    int proofFrames=0;
    Drift::float3 verifyRideStart;
    Clock::time_point perfStart;
    std::ofstream perfOutput;
    std::vector<double> chapelFrameTimes;
    const auto proofTime=[&](float hour){
        RECT client{};
        GetClientRect(window,&client);
        const float scale=float(GetDpiForWindow(window))/96.f;
        const int x=int((98.f+(TimeBar::width(client.right/scale)-101.f)*hour/24.f)*scale+.5f);
        const int y=client.bottom-int(38.f*scale);
        SendMessageW(window,WM_LBUTTONDOWN,MK_LBUTTON,MAKELPARAM(x,y));
        SendMessageW(window,WM_LBUTTONUP,0,MAKELPARAM(x,y));
    };
    MSG msg{};
    while(msg.message!=WM_QUIT){
        while(PeekMessageW(&msg,nullptr,0,0,PM_REMOVE)){if(msg.message==WM_QUIT)break;TranslateMessage(&msg);DispatchMessageW(&msg);}
        if(msg.message==WM_QUIT)break;
        const auto start=Clock::now();
        wi::graphics::Texture hudFrame;
        if(verify&&path.ready&&proofFrames==31)
            hudFrame=wi::graphics::GetDevice()->GetBackBuffer(&app.swapChain);
        app.Run();
        if (!path.ready && wi::initializer::IsInitializeFinished()) {
            path.Load();
            if(!path.ready) return 5;
            app.ActivatePath(&path,0);
        }
        std::this_thread::sleep_until(start+std::chrono::duration_cast<Clock::duration>(std::chrono::duration<double>(1./165.)));
        if(verify&&std::chrono::duration<double>(Clock::now()-init).count()>160)break;
        if(verifyQixin&&path.ready){
            const auto press=[&](WPARAM key){
                SendMessageW(window,WM_KEYDOWN,key,0);
                SendMessageW(window,WM_KEYUP,key,0);
            };
            if(proofFrames==0){
                if(!path.qixin.available()||!path.qixin.hasDesktop())return 171;
                using RayMode=Drift::RidgePath::RayMode;
                for(const auto mode:{RayMode::Off,RayMode::Shadows,RayMode::Balanced,RayMode::Full}){
                    path.DXR(mode);
                    if(path.getRaytracedDiffuseEnabled())return 172;
                }
                path.arriveCastle();
                if(path.getRaytracedDiffuseEnabled())return 173;
                press('J');
            }
            if(++proofFrames==8){
                if(!qixinPanelActive)return 174;
                path.qixin.today();
                std::ofstream report("verified-qixin.txt");
                report<<"Qixin daily reading: "<<path.qixin.current().text<<"\n"
                    <<"All four DXR presets and the castle shortcut keep diffuse ray tracing off.\n";
                if(const auto frame=wi::graphics::GetDevice()->GetBackBuffer(&app.swapChain);frame.IsValid())
                    wi::helper::screenshot(frame,"qixin-game.png");
                press('N');
            }else if(proofFrames==10){
                const auto next=path.qixin.current().text;
                path.qixin.today();
                if(next==path.qixin.current().text)return 175;
                press(VK_ESCAPE);
            }else if(proofFrames==13){
                if(qixinPanelActive||path.getRaytracedDiffuseEnabled()||wi::renderer::DriftSharcDispatchCount()!=0)
                    return 176;
                break;
            }
            continue;
        }
        if(verifyChapel&&path.ready){
            using namespace Drift;
            constexpr int warmup=35,measured=150,total=warmup+measured;
            const int stage=proofFrames/total,frame=proofFrames%total;
            if(proofFrames==0){
                if(path.chapelDistant==wi::ecs::INVALID_ENTITY||path.chapelLamps.empty())return 151;
                const auto check=[&](float d,bool detailed){
                    path.arrive(path.castlePoint(-79,-2.55f,d),Pi*.5f);
                    path.updateChapelDistance();
                    path.lighting();
                    if(path.chapelNearby!=detailed||
                        path.world.objects.GetComponent(path.chapelDetail)->IsRenderable()!=detailed||
                        path.world.objects.GetComponent(path.chapelDistant)->IsRenderable()==detailed||
                        path.world.lights.GetComponent(path.wardSignals[3].lamp)->IsInactive()==detailed)return false;
                    for(const auto& lamp:path.chapelLamps)
                        if(path.world.lights.GetComponent(lamp.entity)->IsInactive()==detailed)return false;
                    return true;
                };
                if(!check(-62,false)||!check(-50,false)||!check(-44,true)||!check(-50,true)||
                   !check(-56,false)||!check(8,true))return 152;
                path.arrive(path.castlePoint(-49,-2.55f,-68),1.91f);
                path.pitch=-.12f;
                path.timeRunning=false;
                path.cycle=phaseAt(20.2f);
                path.DXR(RidgePath::RayMode::Full);
                path.setUpscale(RidgePath::Upscale::Off);
                if(path.rayMode!=RidgePath::RayMode::Full)return 153;
                perfOutput.open("verified-chapel-distance.txt");
                if(!perfOutput)return 154;
                perfOutput<<"Fixed position at ward bridge, repeating turns toward chapel | "
                    <<path.GetPhysicalWidth()<<"x"<<path.GetPhysicalHeight()<<" native | Full DXR\n";
            }
            if(frame==0){
                path.forceChapelDetail=stage==0||stage==3;
                chapelFrameTimes.clear();
            }
            if(frame==warmup-1){
                wi::graphics::GetDevice()->WaitForGPU();
                perfStart=Clock::now();
            }
            if(frame>=warmup){
                if(path.chapelNearby!=path.forceChapelDetail)return 155;
                chapelFrameTimes.push_back(std::chrono::duration<double,std::milli>(Clock::now()-start).count());
            }
            if(frame==total-1){
                wi::graphics::GetDevice()->WaitForGPU();
                const double fps=measured/std::chrono::duration<double>(Clock::now()-perfStart).count();
                std::sort(chapelFrameTimes.begin(),chapelFrameTimes.end());
                perfOutput<<(path.forceChapelDetail?"Full detail":"Distance limited")<<" | "<<fps<<" FPS"
                    <<" | frame-loop P95 "<<chapelFrameTimes[142]<<" ms | P99 "<<chapelFrameTimes[148]
                    <<" ms\n";
                if(stage==0||stage==2){
                    if(const auto* image=path.GetLastPostprocessRT())
                        wi::helper::screenshot(*image,stage==0?"chapel-turn-before.png":"chapel-turn-after.png");
                }
            }
            // Sweep past the chapel twice per measured segment from the same position.
            path.yaw=1.91f+1.32f*std::sin((float(frame)-float(warmup-1))*(4*Pi/measured));
            if(++proofFrames==4*total)break;
            continue;
        }
        if(verifyAdventure&&path.ready){
            if(!path.adventureReady)return 101;
            const auto press=[&](WPARAM key){
                SendMessageW(window,WM_KEYDOWN,key,0);
                SendMessageW(window,WM_KEYUP,key,0);
            };
            const auto capture=[&](const char* name){
                if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,name);
            };
            if(proofFrames==0){
                for(const auto& clip:path.weaponMotion)
                    if(clip.poses.size()<8||Drift::length(clip.poses.front().grip-clip.at(clip.event).grip)<.2f)return 102;
                if(path.world.objects.GetComponent(path.adventureBoat)->meshID!=path.art.meshes.at("Tidelight Skiff"))
                    return 131;
                std::istringstream legacy("DRIFTADVENTURE2 88 3 0 103 -23 -23 1 174 0 0 0 0 0 0 0 0 0 "
                                          "0 0 0 2 0 0 1 0 0 EXPEDITION 1 0 0 0 0 0 0");
                const auto old=Drift::AdventureSave::read(legacy);
                if(!old||old->actor.health!=88||old->actor.amount(Drift::Item::Tonic)!=2||
                    old->actor.amount(Drift::Item::Berries)!=0)return 132;
                path.arrive(path.adventureLoot[0].site,Drift::Pi*.5f);
                press('E');
            }
            if(++proofFrames==2){
                if(!path.adventurer.amount(Drift::Item::Sword)||path.adventurer.equipped!=0)return 103;
                for(unsigned i=1;i<path.adventureLoot.size();++i){
                    auto site=path.adventureLoot[i].site;
                    if(i>=4)site.x-=.15f;
                    path.arrive(site,Drift::Pi*.5f);
                    if(!path.adventureInteract()||!(path.adventurer.collected&(1u<<i)))return 104+i;
                }
                path.arrive(path.pierSeat()+Drift::float3(-.64f,0,20.4f),-Drift::Pi*.5f);
                press(VK_TAB);
            }else if(proofFrames==4){
                if(!path.bagOpen)return 112;
                press(VK_TAB);
                path.hurtTimer=0;
                path.damageAdventure(16);
                if(path.adventurer.health!=84)return 113;
                press('Q');
            }else if(proofFrames==6){
                if(path.bagOpen||path.adventurer.health!=100||path.adventurer.amount(Drift::Item::Tonic)!=4)return 114;
                auto from=path.pierSeat()+Drift::float3(-.64f,0,15.1f);
                path.arrive(from,-Drift::Pi*.5f);
                path.shoreCreatures[0].position=from+Drift::float3(0,0,-1.17f);
                path.shoreCreatures[0].home=path.shoreCreatures[0].position;
                press('R');
            }else if(proofFrames==8){
                if(path.attackWeapon!=0)return 115;
                for(int i=0;i<33;++i)path.updateAdventureCombat(.02f,false);
                if(path.shoreCreatures[0].hp!=14)return 116;
                const auto from=path.course.feet;
                for(unsigned i=1;i<3;++i){
                    auto& target=path.shoreCreatures[i];
                    target.position=from+Drift::float3(0,0,-5.1f);
                    target.home=target.position;
                    target.hp=target.maxHp=110;
                    path.shoreCreatures[i-1].hp=0;
                    const auto ammo=i==1?Drift::Item::Arrow:Drift::Item::Charge;
                    const auto before=path.adventurer.amount(ammo);
                    path.equipAdventure(i);
                    path.beginAdventureAttack();
                    for(int frame=0;frame<60;++frame)path.updateAdventureCombat(.02f,false);
                    if(path.adventurer.amount(ammo)+1!=before||target.hp!=(i==1?64u:52u))return 117+i;
                }
                path.arrive(path.pierSeat(),-Drift::Pi*.5f);
                path.cycle=Drift::phaseAt(14.5f);
                path.timeRunning=false;
                press('E');
            }else if(proofFrames==10){
                if(!path.aboard)return 120;
                for(int i=0;i<116;++i)path.sailAdventure(.02f,{1,0,-Drift::Pi*.5f,false,false});
                for(int i=0;i<85;++i)path.sailAdventure(.02f,{});
                if(path.boatPosition.z>-239.f||path.fishingSite()!=0)return 121;
                press('F');
            }else if(proofFrames==12){
                if(path.fishingShoal!=0)return 122;
                for(int i=0;i<90;++i)path.sailAdventure(.02f,{});
                press('F');
            }else if(proofFrames==14){
                if(path.adventurer.amount(Drift::Item::Silverfin)!=1||path.fishingShoal>=0)return 123;
                for(unsigned i=1;i<path.shoals.size();++i){
                    path.boatPosition=path.shoals[i].center;
                    path.adventureFish();
                    for(int j=0;j<91;++j)path.sailAdventure(.02f,{});
                    path.adventureFish();
                    if(path.adventurer.amount(path.shoals[i].species)!=1)return 124+i;
                }
                path.boatPosition=path.shoals[0].center;
                path.sailAdventure(.01f,{});
                path.shoals[0].rest=0;
                path.adventureFish();
            }else if(proofFrames==28){
                capture("adventure-fishing-boat.png");
                path.hurtTimer=0;
                path.damageAdventure(11);
                const auto pathName=std::filesystem::path(L"verified-adventure.save");
                if(!path.writeAdventureSave(pathName))return 127;
                path.adventurer={};
                path.arrive(Drift::valleySpawn,1.f);
                if(!path.restoreAdventure(pathName)||path.aboard||path.adventurer.health!=89||
                   path.adventurer.amount(Drift::Item::MoonRay)!=1||
                   path.adventurer.collected!=Drift::PickupMask||path.adventurer.equipped!=2||
                   Drift::horizontalDistance(path.course.feet,path.pierSeat())>.1f)return 128;
                path.healAdventure(true);
                if(path.adventurer.health!=100||path.adventurer.amount(Drift::Item::Silverfin)!=0)return 129;
                path.arrive(path.pierSeat()+Drift::float3(-.65f,0,13.f),-Drift::Pi*.5f);
                path.equipAdventure(0);
                path.beginAdventureAttack();
                path.attackTime=path.weaponMotion[0].event;
                path.attackReleased=true;
            }else if(proofFrames==29){
                capture("adventure-sword-swing.png");
            }else if(proofFrames==38){
                press('M');
            }else if(proofFrames==40){
                if(Drift::horizontalDistance(path.meadowEntry(),path.course.feet)>.3f)return 133;
                path.arrive(path.berrySites[0].site,0);
                press('E');
            }else if(proofFrames==42){
                if(path.adventurer.amount(Drift::Item::Berries)!=3)return 134;
                for(const auto& track:path.deerTracks){
                    path.arrive(track.site,0);
                    if(!path.adventureInteract())return 135;
                }
                if((path.meadow&7)!=7)return 136;
                const auto deer=path.shoreCreatures[path.DeerIndex].position;
                const auto site=Drift::onGround({deer.x+.63f,0,deer.z-2.05f});
                path.arrive(site,1.91f);
                path.pitch=-.1f;
                press('E');
            }else if(proofFrames==49){
                if((path.meadow&15)!=15||path.adventurer.amount(Drift::Item::Berries)!=2)return 137;
                capture("adventure-russet-deer.png");
                const auto horse=path.shoreCreatures[path.HorseIndex].position;
                const auto side=Drift::onGround({horse.x-1.62f,0,horse.z});
                path.arrive(side,0);
                press('E');
            }else if(proofFrames==51){
                if(!(path.meadow&16)||path.adventurer.amount(Drift::Item::Berries)!=1)return 138;
                press('E');
            }else if(proofFrames==54){
                if(!path.horseMounted)return 139;
                verifyRideStart=path.course.feet;
                SendMessageW(window,WM_KEYDOWN,'W',0);
            }else if(proofFrames==86){
                capture("adventure-meadow-horse.png");
                SendMessageW(window,WM_KEYUP,'W',0);
                if(!path.horseMounted||
                   Drift::horizontalDistance(path.shoreCreatures[path.HorseIndex].position,
                       verifyRideStart)<.7f)return 140;
                press('E');
            }else if(proofFrames==88){
                if(path.horseMounted)return 141;
                auto& deer=path.shoreCreatures[path.DeerIndex];
                auto& horse=path.shoreCreatures[path.HorseIndex];
                const auto berries=path.adventurer.amount(Drift::Item::Berries);
                path.hitShoreCreature(path.DeerIndex,deer.hp);
                if(!path.wildlifeDrops[path.DeerIndex].present||path.adventurer.amount(Drift::Item::Berries)!=berries)
                    return 142;
                path.arrive(deer.position,0);
                if(!path.adventureInteract()||path.wildlifeDrops[path.DeerIndex].present||
                   path.adventurer.amount(Drift::Item::Berries)!=berries+3)return 143;
                path.hitShoreCreature(path.HorseIndex,horse.hp);
                if(!path.wildlifeDrops[path.HorseIndex].present||path.adventurer.amount(Drift::Item::TrailBell))return 144;
                path.arrive(horse.position,0);
                const auto proof=std::filesystem::path(L"verified-adventure.save");
                if(!path.writeAdventureSave(proof))return 145;
                path.wildlifeDrops[path.HorseIndex].present=false;
                if(!path.restoreAdventure(proof)||!path.wildlifeDrops[path.HorseIndex].present||
                   path.shoreCreatures[path.HorseIndex].hp||!path.adventureInteract()||
                   path.adventurer.amount(Drift::Item::TrailBell)!=1)return 146;
            }else if(proofFrames==93){
                std::ofstream("verified-adventure.txt")<<"8 pickups, health damage and healing, inventory toggle, sword/bow/pulse "
                    <<"hit timing and ammunition, Blender skiff boarding and sailing, all three fish, deer tracking and feeding, "
                    <<"horse taming and riding, collectible wildlife drops, and compatible atomic save/restore passed\n";
                break;
            }
            continue;
        }
        if(verifyWard&&path.ready){
            using namespace Drift;
            if(!path.art.clearWard)return 80;
            const auto capture=[&](const char* name){
                if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,name);
            };
            const auto walk=[&](float x,float z){
                const auto target=path.castlePoint(x,0,z);
                for(int i=0;i<600;++i){
                    const auto delta=target-path.course.feet;
                    const float distance=std::hypot(delta.x,delta.z);
                    if(distance<.13f){
                        path.course.velocity={};
                        return true;
                    }
                    path.course.tick(.016f,{std::min(1.f,distance*2.f),0,std::atan2(delta.z,delta.x),false,false},
                        [&](Drift::float3 p){return path.ground(p);},path.bounds);
                }
                const auto actual=path.course.feet-path.castleBase;
                std::ofstream("verified-ward-failure.txt")<<x<<' '<<z<<" stopped at "
                    <<actual.x<<' '<<actual.y<<' '<<actual.z<<'\n';
                return false;
            };
            if(proofFrames==0){
                path.arriveCastle();
                if(!walk(-5.7f,-72.55f)||!walk(-45,-72.55f))return 81;
                path.wardOverview=true;
                path.timeRunning=false;
                path.cycle=phaseAt(17.55f);
                path.DXR(RidgePath::RayMode::Full);
                if(path.rayMode!=RidgePath::RayMode::Full)return 82;
            }
            if(++proofFrames==18){
                capture("crownwatch-lower-ward.png");
                const auto altar=path.wardSignals[3].position;
                path.arrive(altar+Drift::float3(0,0,-1.7f),Pi*.5f);
                if(path.nearbyWard()!=3)return 83;
                path.useWard(3);
                const auto beacon=path.wardSignals[4].position;
                path.arrive(beacon+Drift::float3(0,0,-1.7f),Pi*.5f);
                if(path.nearbyWard()!=4)return 84;
                path.useWard(4);
                if(path.wardProgress)return 85;
                const float centers[]={-86,-67.7f,-49.6f};
                const float backs[]={-26,-26.6f,-24.7f};
                for(unsigned i=0;i<3;++i){
                    const auto x=centers[i],end=backs[i];
                    const float stair=x+(i==0?7.5f:7.6f)-1.77f;
                    path.arrive(path.castlePoint(x,-2.55f,-50),Pi*.5f);
                    if(!walk(x,-45.05f)||!walk(stair,-45.05f)||!walk(stair,end-1.65f)
                        ||!walk(x-1.5f,end-1.65f)||path.nearbyWard()!=int(i))return 86;
                    path.useWard(i);
                    if(!walk(stair,end-1.65f)||!walk(stair,-45.05f)||!walk(x,-45.05f)||!walk(x,-50))return 87;
                }
                path.arrive(path.castlePoint(-79,-2.55f,-2.0f),Pi*.5f);
                if(!walk(-79,24.f)||path.nearbyWard()!=3||path.wardProgress!=7)return 88;
                path.useWard(3);
                path.arrive(path.castlePoint(-79,-2.55f,8.f),Pi*.5f);
                path.pitch=-.20f;
                path.cycle=phaseAt(20.2f);
            }else if(proofFrames==36){
                capture("crownwatch-ward-chapel.png");
                path.arrive(path.castlePoint(-51.5f,-2.55f,-2.5f),Pi*.5f);
                if(!walk(-51.5f,4.4f)||!walk(-43.57f,4.4f)||!walk(-43.57f,29.55f)||
                    !walk(-59.43f,29.55f)||!walk(-59.43f,4.42f)||!walk(-52.5f,4.42f)||
                    !walk(-51.5f,24.3f)||path.nearbyWard()!=4||path.wardProgress!=15)return 89;
                SendMessageW(window,WM_KEYDOWN,'F',0);
                SendMessageW(window,WM_KEYUP,'F',0);
                path.yaw=1.10f;
                path.pitch=-.21f;
            }else if(proofFrames==54){
                if(path.wardProgress!=31)return 90;
                capture("crownwatch-ward-beacon.png");
                std::ofstream("verified-ward.txt")<<"Lower Ward bridge, three house stairways and returns, chapel altar, "
                    <<"bastion stairs, locked objectives and F beacon activation passed | Hardware DXR Full\n";
                break;
            }
            continue;
        }
        if(verifyKeep&&path.ready){
            using namespace Drift;
            using Action=RidgePath::CastleAction;
            if(path.keepLift==wi::ecs::INVALID_ENTITY)return 61;
            const auto capture=[&](const char* name){
                if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,name);
            };
            const auto press=[&](WPARAM key){
                SendMessageW(window,WM_KEYDOWN,key,0);
                SendMessageW(window,WM_KEYUP,key,0);
            };
            const auto walk=[&](float direction,int steps){
                for(int i=0;i<steps;++i)
                    path.course.tick(.016f,{1,0,direction,false,false},[&](Drift::float3 p){return path.ground(p);},path.bounds);
            };
            const auto runLift=[&]{
                for(int i=0;i<45;++i)path.updateKeep(.05f,0);
                return path.keepLiftY==path.keepGoal&&!path.keepRiding;
            };
            if(proofFrames==0){
                path.arriveCastle();
                path.keepOverview=true;
                path.timeRunning=false;
                path.cycle=phaseAt(15.55f);
                path.DXR(RidgePath::RayMode::Full);
            }
            if(++proofFrames==20){
                capture("crownwatch-high-keep.png");
                path.arrive(path.castlePoint(0,12,36.1f),Pi*.5f);
                path.useKeepLift(false);
                if(path.keepGoal!=12||path.keepRiding)return 62;
                path.castleRelay=3;
                path.castleBellRung=true;
                path.updateKeep(.016f,0);
                walk(Pi*.5f,106);
                const auto p=path.course.feet-path.castleBase;
                if(p.z<43.0f||p.z>47.35f||std::abs(p.y-12.f)>.12f)return 63;
                if(path.nearbyCastle()!=Action::KeepLift)return 64;
                press('F');
            }else if(proofFrames==21){
                if(!path.keepRiding||!runLift()||path.keepLiftY!=21)return 65;
                for(unsigned i=1;i<KeepFloorCount;++i){
                    const float y=CastleLookoutHeight+i*KeepFloorStep;
                    if(path.ground(path.castlePoint(5,y,54))!=path.castleBase.y+y)return 66;
                    if(i==3){
                        for(float sign:{-1.f,1.f}){
                            path.arrive(path.castlePoint(sign*7.f,y,51.5f),sign>0?0:Pi);
                            walk(sign>0?0:Pi,140);
                            if(std::abs(path.course.feet.x-path.castleBase.x)<15.f||
                                std::abs(path.course.feet.y-(path.castleBase.y+39))>.10f)return 67;
                        }
                    }
                    if(i%2==1){
                        const auto pos=KeepRelics[i/2]+Drift::float3(0,0,-1.65f);
                        path.arrive(path.castleBase+pos,Pi*.5f);
                        const auto action=Action(unsigned(Action::Seal1)+i/2);
                        if(path.nearbyCastle()!=action)return 68;
                        path.useCastle(action);
                    }
                    if(i+1<KeepFloorCount){
                        path.arrive(path.castlePoint(0,y,KeepLiftDepth),Pi*.5f);
                        path.useKeepLift(false);
                        if(!runLift()||path.keepLiftY!=y+KeepFloorStep)return 69;
                    }
                }
                path.arrive(path.castlePoint(0,KeepRoof,58.4f),Pi*.5f);
                if(path.nearbyCastle()!=Action::Crown)return 70;
                press('F');
            }else if(proofFrames==22){
                if(!path.keepCrowned)return 71;
                path.arrive(path.castlePoint(2,KeepRoof,57.4f),-Pi*.5f);
                path.pitch=.36f;
                path.cycle=phaseAt(17.6f);
            }else if(proofFrames==39){
                capture("crownwatch-roof.png");
                path.arrive(path.castlePoint(-19.5f,39.f,52.85f),Pi*.5f);
                if(path.nearbyCastle()!=Action::Lens)return 72;
                path.useCastle(Action::Lens);
                press('F');
            }else if(proofFrames==40){
                if(path.lensNotch!=2)return 73;
                path.cycle=phaseAt(0);
            }else if(proofFrames==57){
                capture("crownwatch-west-observatory.png");
                path.useCastle(Action::East1);
                path.updateKeep(.016f,14.1f);
                if(path.eastStage||path.eastTime)return 74;
                for(unsigned i=0;i<EastBeacons.size();++i){
                    const auto pos=EastBeacons[i]+Drift::float3(0,0,-1.50f);
                    path.arrive(path.castleBase+pos,Pi*.5f);
                    const auto action=Action(unsigned(Action::East1)+i);
                    if(path.nearbyCastle()!=action)return 75;
                    path.useCastle(action);
                }
                path.arrive(path.castlePoint(18.9f,39,48.0f),.95f);
            }else if(proofFrames==74){
                capture("crownwatch-east-beacons.png");
                if(!path.eastComplete)return 76;
                path.arrive(path.castlePoint(0,KeepRoof,KeepLiftDepth),Pi*.5f);
                press('E');
            }else if(proofFrames==75){
                if(!path.keepRiding||!runLift()||path.keepLiftY!=KeepRoof-KeepFloorStep)return 77;
                std::ofstream("verified-keep.txt")<<"Seven playable levels, lift lock/ascent/descent, walkable skybridges, "
                    <<"crown seals and roof beacon, western observatory and eastern sprint/timeout passed | DXR hardware: "
                    <<(path.rayMode==RidgePath::RayMode::Full)<<"\n";
                break;
            }
            continue;
        }
        if(verifyPerf&&path.ready){
            using Ridge=Drift::RidgePath;
            struct Sample { const char* label; Ridge::RayMode ray; Ridge::Upscale upscale; };
            constexpr Sample samples[]={
                {"Full / native",Ridge::RayMode::Full,Ridge::Upscale::Off},
                {"Balanced / Quality",Ridge::RayMode::Balanced,Ridge::Upscale::Quality},
                {"Shadows / native",Ridge::RayMode::Shadows,Ridge::Upscale::Off},
                {"Shadows / Quality",Ridge::RayMode::Shadows,Ridge::Upscale::Quality},
            };
            constexpr int warmup=16, measured=40, frames=warmup+measured;
            const int stage=proofFrames/frames, frame=proofFrames%frames;
            const auto& sample=samples[stage];
            if(proofFrames==0){
                if(path.castleGate==wi::ecs::INVALID_ENTITY)return 51;
                path.arrive(path.castlePoint(0,0,1.3f),Drift::Pi*.43f);
                path.pitch=.10f;
                path.timeRunning=false;
                path.cycle=Drift::phaseAt(0.f);
                perfOutput.open("verified-performance.txt");
                if(!perfOutput)return 52;
                perfOutput<<"Crownwatch great hall, fixed view, DXR hardware: "
                    <<wi::graphics::GetDevice()->CheckCapability(wi::graphics::GraphicsDeviceCapability::RAYTRACING)<<"\n";
            }
            if(frame==0){
                path.DXR(sample.ray);
                path.setUpscale(sample.upscale);
            }
            if(frame==warmup-1){
                wi::graphics::GetDevice()->WaitForGPU();
                perfStart=Clock::now();
            }
            if(frame==frames-1){
                wi::graphics::GetDevice()->WaitForGPU();
                const float fps=measured/std::chrono::duration<float>(Clock::now()-perfStart).count();
                const auto size=path.GetInternalResolution();
                if(sample.ray==Ridge::RayMode::Balanced&&path.rayMode==Ridge::RayMode::Balanced&&
                    (!path.getRaytracedReflectionEnabled()||path.getRaytracedDiffuseEnabled()||path.getAO()!=Ridge::AO_HBAO))
                    return 53;
                if((size.x<path.GetPhysicalWidth())!=(sample.upscale!=Ridge::Upscale::Off))return 54;
                perfOutput<<sample.label<<" | "<<path.GetPhysicalWidth()<<"x"<<path.GetPhysicalHeight()
                    <<" output | "<<size.x<<"x"<<size.y<<" internal | "<<fps<<" FPS\n";
            }
            if(++proofFrames==int(std::size(samples))*frames)break;
            continue;
        }
        if(verifyCastle&&path.ready){
            using namespace Drift;
            using Action=RidgePath::CastleAction;
            if(path.castleGate==wi::ecs::INVALID_ENTITY)return 31;
            const auto capture=[&](const char* name){
                if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,name);
            };
            const auto pressF=[&]{
                SendMessageW(window,WM_KEYDOWN,'F',0);
                SendMessageW(window,WM_KEYUP,'F',0);
            };
            const auto approach=[&](Drift::float3 where,Action expected){
                path.arrive(path.castleBase+where,Pi*.5f);
                if(path.nearbyCastle()!=expected)return false;
                pressF();
                return true;
            };
            const auto passesGate=[&]{
                auto feet=path.castlePoint(0,0,-26.1f);
                Drift::float3 velocity{0,0,9};
                path.bounds.movePlayer(feet,velocity,.40f,[&](Drift::float3 p){return path.ground(p);},true);
                return feet.z>path.castleBase.z-23.8f;
            };
            if(proofFrames==0){
                path.arrive(onGround(path.castlePoint(-22.7f,0,-63.f)),1.14f);
                path.pitch=-.26f;
                path.timeRunning=false;
                path.cycle=phaseAt(13.5f);
                path.DXR(RidgePath::RayMode::Full);
            }
            if(++proofFrames==19){
                capture("crownwatch-exterior.png");
                if(passesGate()||!approach({0,0,-26.1f},Action::Gate))return 32;
            }else if(proofFrames==20){
                if(!path.castleGateOpen)return 33;
                for(int i=0;i<24;++i)path.updateCastle(.06f,Action::None);
                if(!passesGate()||!approach({0,0,CastleLiftDepth},Action::Lift))return 34;
            }else if(proofFrames==21){
                if(path.castleLiftGoal!=0.f||!approach({7.2f,0,-18.2f},Action::Gold))return 35;
            }else if(proofFrames==22){
                if(path.castleRelay!=0||!approach({-7.2f,0,-18.2f},Action::Blue))return 36;
            }else if(proofFrames==23){
                if(path.castleRelay!=1||!approach({7.2f,0,-18.2f},Action::Gold))return 37;
            }else if(proofFrames==24){
                if(path.castleRelay!=2||!approach({0,0,10.3f},Action::Violet))return 38;
            }else if(proofFrames==25){
                if(path.castleRelay!=3)return 39;
                path.arrive(path.castlePoint(.55f,0,-2.65f),Pi*.51f);
                path.pitch=-.33f;
                path.cycle=phaseAt(0.f);
            }else if(proofFrames==44){
                capture("crownwatch-hall.png");
                if(!approach({0,0,CastleLiftDepth},Action::Lift))return 40;
            }else if(proofFrames==45){
                if(!path.castleRiding)return 41;
                for(int i=0;i<65;++i)path.updateCastle(.06f,Action::None);
                if(path.castleRiding||path.castleLiftHeight!=CastleLookoutHeight||
                    path.course.feet.y!=path.castleBase.y+CastleLookoutHeight)return 42;
                // Walk from the platform onto the balcony and ring the bell there.
                for(int i=0;i<510&&path.nearbyCastle()!=Action::Bell;++i)
                    path.course.tick(1.f/165.f,{1,0,Pi*.5f,false,false},
                        [&](Drift::float3 p){return path.ground(p);},path.bounds);
                if(path.nearbyCastle()!=Action::Bell)return 43;
                pressF();
            }else if(proofFrames==46){
                if(!path.castleBellRung)return 44;
                path.arrive(path.castlePoint(-2.5f,CastleLookoutHeight,34.1f),.37f);
                path.pitch=.10f;
            }else if(proofFrames==65){
                capture("crownwatch-bell.png");
                if(!approach({0,CastleLookoutHeight,CastleLiftDepth},Action::Lift))return 45;
            }else if(proofFrames==66){
                if(!path.castleRiding||path.castleLiftGoal!=0.f)return 46;
                for(int i=0;i<65;++i)path.updateCastle(.06f,Action::None);
                if(path.castleRiding||path.castleLiftHeight!=0.f)return 47;
                std::ofstream("verified-castle.txt")
                    <<"Castle portcullis, collider, rejected prism order, correct sequence, lift ascent and descent, balcony traversal, and bell passed"
                    <<" | DXR hardware: "<<(path.rayMode==RidgePath::RayMode::Full)<<"\n";
                break;
            }
            continue;
        }
        if(verifyCreek&&path.ready){
            using namespace Drift;
            if(path.creekDoor==wi::ecs::INVALID_ENTITY)return 21;
            const auto capture=[&](const char* name){
                if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,name);
            };
            const auto pressDoor=[&]{
                SendMessageW(window,WM_KEYDOWN,'F',0);
                SendMessageW(window,WM_KEYUP,'F',0);
            };
            const auto crossesThreshold=[&]{
                auto feet=path.creekCottage+Drift::float3(.22f,.104f,3.93f);
                auto velocity=Drift::float3(0,0,-10);
                path.bounds.movePlayer(feet,velocity,.235f,[&](Drift::float3 p){return path.ground(p);},true);
                return feet.z<path.creekCottage.z+2.7f;
            };
            if(proofFrames==0){
                path.arriveCreek();
                path.timeRunning=false;
                path.cycle=phaseAt(12.f);
                path.DXR(RidgePath::RayMode::Full);
            }
            if(++proofFrames==19){
                capture("woodland-creek-day.png");
                path.cycle=phaseAt(17.91f);
                path.resetHistory();
            }else if(proofFrames==38){
                capture("woodland-creek-dusk.png");
                path.arrive(path.creekCottage+Drift::float3(.22f,.104f,4.45f),-Pi*.5f);
                path.pitch=.06f;
                if(crossesThreshold()||!path.atCreekDoor())return 22;
                pressDoor();
            }else if(proofFrames==39){
                if(!path.creekDoorOpen)return 23;
                for(int i=0;i<12;++i)path.updateCreekDoor(.05f,false);
                if(!crossesThreshold())return 24;
            }else if(proofFrames==57){
                capture("woodland-creek-open.png");
                path.arrive(path.creekCottage+Drift::float3(.22f,.101f,.56f),Pi*.5f);
                pressDoor();
            }else if(proofFrames==58){
                if(path.creekDoorOpen)return 25;
                for(int i=0;i<12;++i)path.updateCreekDoor(.05f,false);
                if(crossesThreshold())return 26;
                std::ofstream("verified-creek.txt")<<"Blender mesh pack, F key from both sides, hinged movement, and doorway collision passed"
                    <<" | DXR hardware: "<<(path.rayMode==RidgePath::RayMode::Full)<<"\n";
                break;
            }
            continue;
        }
        if(verifyTrees&&path.ready){
            if(proofFrames==0){
                path.arrive(Drift::onHarbor({132,0,-137}),-Drift::Pi*.5f);
                path.pitch=.18f;
                path.timeRunning=false;
                path.DXR(Drift::RidgePath::RayMode::Off);
                path.cycle=Drift::phaseAt(10.f+53.f/60.f);
            }
            const auto capture=[&](const char* name){
                if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,name);
            };
            if(++proofFrames==16){
                capture("harbor-trees-off.png");
                path.DXR(Drift::RidgePath::RayMode::Shadows);
            }else if(proofFrames==32){
                capture("harbor-trees-shadows.png");
                path.DXR(Drift::RidgePath::RayMode::Full);
            }else if(proofFrames==48){
                capture("harbor-trees-full.png");
                path.cycle=Drift::phaseAt(0);
                path.resetHistory();
            }else if(proofFrames==64){
                capture("harbor-trees-full-midnight.png");
                break;
            }
            continue;
        }
        if(verify&&path.ready&&++proofFrames==19){
            if (const auto* output=path.GetLastPostprocessRT())
                wi::helper::screenshot(*output,"wicked-day.png");
            if(!path.verifyMotion()) return 7;
            if(!verifyMovementKeys(window)) return 8;
            if(!path.verifyImportedArt()) return 9;
            if(!path.verifyExpedition()) return 10;
            if(!path.verifyInteractions()) return 14;
            path.DXR(Drift::RidgePath::RayMode::Off);
        }
        if(verify&&path.ready&&proofFrames==32){
            if(!path.verifyRasterShadows())return 11;
            if(hudFrame.IsValid())wi::helper::screenshot(hudFrame,"dxr-off-hud.png");
            path.DXR(Drift::RidgePath::RayMode::Full);
            path.setUpscale(Drift::RidgePath::Upscale::Quality);
            path.cycle=Drift::kNightPreview;
        }
        if(verify&&path.ready&&proofFrames==48){
            if(path.rayMode==Drift::RidgePath::RayMode::Full&&(!path.getRaytracedReflectionEnabled()||path.getSSREnabled()||
               path.getRaytracedDiffuseEnabled()||path.getAO()!=wi::RenderPath3D::AO_RTAO||
               path.getRaytracedReflectionsQuality()!=wi::renderer::PostProcessQuality::High||
               path.rtaoResources.frame==0||path.rtdiffuseResources.frame!=0||path.rtreflectionResources.frame==0))return 12;
            if (const auto* output=path.GetLastPostprocessRT())
                wi::helper::screenshot(*output,"wicked-night.png");
            path.setUpscale(Drift::RidgePath::Upscale::Off);
            path.DXR(Drift::RidgePath::RayMode::Off);
        }
        if(verify&&path.ready&&proofFrames==55){
            if(!path.verifyRasterShadows())return 20;
            path.DXR(Drift::RidgePath::RayMode::Shadows);
        }
        if(verify&&path.ready&&proofFrames==62){
            if(path.getRaytracedReflectionEnabled()||path.getRaytracedDiffuseEnabled()||!path.getSSREnabled()||
               wi::renderer::GetRaytracedShadowsEnabled()!=(path.rayMode==Drift::RidgePath::RayMode::Shadows))return 13;
            if(!path.verifyHarbor())return 15;
            if(!path.verifyRiver())return 18;
            path.harborOverview=true;
            path.resetHistory();
            proofTime(12.f);
        }
        if(verify&&path.ready&&proofFrames==77){
            if(path.timeRunning||std::abs(Drift::hourAt(path.cycle)-12.f)>.10f)return 16;
            if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,"harbor-day.png");
            path.DXR(Drift::RidgePath::RayMode::Full);
            path.beaconAngle=5.75f;
            proofTime(0.f);
        }
        if(verify&&path.ready&&proofFrames==95){
            const auto hour=Drift::hourAt(path.cycle);
            if(path.timeRunning||std::min(hour,24.f-hour)>.10f||
               !path.world.objects.GetComponent(path.milkyWay)->IsRenderable()||
               !path.world.objects.GetComponent(path.beaconHaze)->IsRenderable())return 17;
            if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,"harbor-night.png");
            path.harborOverview=false;
            path.arrive(Drift::onGround({88,0,-26}),2.05f);
            path.pitch=.50f;
            proofTime(12.f);
        }
        if(verify&&path.ready&&proofFrames==115){
            if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,"river-full.png");
            path.arrive({105.2f,Drift::HarborWaterY+.67f,-201.f},1.37f);
            path.course.yaw+=Drift::Pi;
            path.pitch=.31f;
            path.cycle=Drift::phaseAt(18.f+2.f/60.f);
        }
        if(verify&&path.ready&&proofFrames==137){
            for(const auto& lamp:path.harborLamps)
                if(path.world.lights.GetComponent(lamp.entity)->intensity<lamp.nightIntensity*.70f)return 19;
            if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,"harbor-dock-1802.png");
            proofTime(0.f);
        }
        if(verify&&path.ready&&proofFrames==159){
            if(path.getRaytracedDiffuseEnabled()||wi::renderer::DriftSharcDispatchCount()!=0)return 23;
            if(const auto* output=path.GetLastPostprocessRT())wi::helper::screenshot(*output,"harbor-dock-midnight.png");
            const auto reuse = wi::renderer::DriftRtxdiReuseCounts();
            std::ofstream("verified.txt")<<"Wicked Engine | frames: "<<proofFrames
                <<" | DXR hardware: "<<(path.rayMode!=Drift::RidgePath::RayMode::Off)
                <<" | RTXDI temporal/spatial reuse: "<<reuse.x<<"/"<<reuse.y
                <<" | KickstartRT AO frames: "<<wi::renderer::DriftKickstartFrameCount()
                <<" | NRD frames: "<<wi::renderer::DriftNrdFrameCount()
                <<" | SHaRC frames: "<<wi::renderer::DriftSharcDispatchCount()
                <<" | DXR OFF raster shadow maps verified"
                <<" | Diffuse ray tracing disabled | DXR reflections and occlusion, FSR2, gameplay, river and harbor lighting passed\n";
            break;
        }
    }
    if(path.ready&&!verify)path.saveAdventure();
    if (auto* device=wi::graphics::GetDevice()) device->WaitForGPU();
    wi::renderer::DriftShutdownKickstart();
    wi::renderer::DriftShutdownNrd();
    wi::jobsystem::ShutDown();
    return verify&&proofFrames<(verifyQixin?13:verifyChapel?740:verifyAdventure?93:verifyWard?54:verifyKeep?75:verifyPerf?224:verifyCastle?66:verifyCreek?58:verifyTrees?64:159)?3:0;
}
