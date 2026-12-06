    struct AdventureLoot {Entity model; float3 site; Item item; unsigned count;};
    struct ShoreCreature {Entity model; float3 home,position; float returnTime=0,hitTime=0; unsigned hp=0,maxHp=0;
        float yaw=0,step=0,pace=0;};
    struct WildlifeDrop {Entity model; Item item; unsigned count; float3 position{}; bool present=false;};
    struct MeadowSign {Entity model; float3 site;};
    struct Shoal {float3 center; Item species; std::array<Entity,3> fish; float rest=0;};
    struct AdventureShot {Entity model; float3 from{},to{}; float time=0,duration=0; int enemy=-1; unsigned damage=0;};

    AdventureProgress adventurer;
    std::array<AdventureLoot,PickupCount> adventureLoot{};
    std::array<ShoreCreature,WildlifeCount> shoreCreatures{};
    std::array<WildlifeDrop,WildlifeCount> wildlifeDrops{};
    std::array<std::array<Entity,4>,2> meadowLegs{};
    std::array<MeadowSign,3> deerTracks{};
    std::array<MeadowSign,2> berrySites{};
    std::array<float,2> berryTimers{};
    static constexpr unsigned DeerIndex=4,HorseIndex=5;
    unsigned meadow=0;
    bool horseMounted=false;
    float feedCalm=0;
    std::array<Shoal,3> shoals{};
    std::array<WeaponClip,WeaponCount> weaponMotion{};
    std::array<Entity,WeaponCount> weapons{};
    std::array<Entity,2> hands{},bowstring{};
    std::array<float3,2> handCenters{};
    AdventureShot adventureShot;
    Entity adventureBoat{}, fishingFloat{},fishingRod{},fishingLine{};
    std::array<Entity,2> shotMeshes{};
    bool adventureReady=false,adventureVerification=false,bagOpen=false,aboard=false,attackReleased=false;
    unsigned attackWeapon=NoWeapon;
    int fishingShoal=-1;
    float adventureTime=0,hurtTimer=0,attackTime=0,fishingTime=0,saveDelay=-1;
    float3 boatPosition{109.35f,HarborWaterY+.10f,-218.25f};
    float boatYaw=-Pi*.5f,boatSpeed=0,boatTurn=0;
    mutable std::array<HudText,11> adventureText;

    float3 pierSeat() const {return {106.5f,HarborWaterY+.67f,-217.85f};}
    float3 boatHome() const {return {109.35f,HarborWaterY+.10f,-218.25f};}
    float3 meadowEntry() const {return onGround({128.0f,0,-27.1f});}
    float3 weaponFrame(float3 p,float angle) const {
        return heading(angle)*p.x+float3(0,p.y,0)+cameraRight(angle)*p.z;
    }

    bool buildAdventure(){
        std::ifstream motion("Assets/Adventure.motion");
        std::string signature;
        if(!(motion>>signature)||signature!="DRIFTMOTION1")return false;
        for(auto& clip:weaponMotion)if(!clip.read(motion))return false;
        for(const char* name:{"Tideglass Sword","Moonvine Bow","Beacon Pulse Gun","Moonvine Arrow","Beacon Ray",
            "Herbal Tonic","Tide Charge","Mist Slime","Amber Crab","Silverfin","Amber Snapper","Moon Ray",
            "Moonvine String","Tidelight Fishing Rod","Naidan adventurer","Naidan Right hand","Naidan Left hand",
            "Tidelight Skiff","Russet Deer","Deer Leg","Meadow Horse","Horse Leg","Trail Berries","Trail Bell","Deer Tracks"})
            if(!art.meshes.count(name))return false;
        const auto model=[&](const char* name,float3 position,float scale=1.f){
            return art.object(name,art.meshes.at(name),position,scale);
        };
        const auto hidden=[&](const char* name,float scale=1.f){
            const auto id=model(name,{},scale);
            visible(id,false);
            return id;
        };
        const char* names[]={"Tideglass Sword","Moonvine Bow","Beacon Pulse Gun"};
        for(unsigned i=0;i<WeaponCount;++i)weapons[i]=hidden(names[i]);
        world.objects.GetComponent(pilot)->meshID=art.meshes.at("Naidan adventurer");
        for(unsigned i=0;i<hands.size();++i){
            const auto name=i==0?"Naidan Right hand":"Naidan Left hand";
            const auto mesh=art.meshes.at(name);
            const auto center=world.meshes.GetComponent(mesh)->aabb.getCenter();
            handCenters[i]={center.x,center.y,center.z};
            hands[i]=model(name,valleySpawn);
        }
        // Each half of the string is a unit beam. The hand changes its draw point in the bow action.
        const auto stringMesh=art.meshes.at("Moonvine String");
        for(auto& strand:bowstring){
            strand=art.object("Moonvine bowstring",stringMesh,{});
            reflectionEffects(strand);
            visible(strand,false);
        }
        const auto makeLoot=[&](const char* name,float3 p,Item item,unsigned count){
            return AdventureLoot{model(name,p, .72f),p,item,count};
        };
        const float3 pierPotion{104.75f,HarborWaterY+.67f,-211.7f};
        adventureLoot={
            makeLoot(names[0],onGround({100.6f,0,-25.5f}),Item::Sword,1),
            makeLoot("Herbal Tonic",onGround({102,0,-20.1f}),Item::Tonic,3),
            makeLoot(names[1],onGround({105.1f,0,-42.0f}),Item::Bow,1),
            makeLoot("Moonvine Arrow",onGround({105.9f,0,-42.0f}),Item::Arrow,16),
            makeLoot(names[2],{105.20f,HarborWaterY+.67f,-213.5f},Item::PulseGun,1),
            makeLoot("Tide Charge",{105.9f,HarborWaterY+.67f,-214.8f},Item::Charge,12),
            makeLoot("Herbal Tonic",pierPotion,Item::Tonic,2),
            makeLoot("Moonvine Arrow",{104.3f,HarborWaterY+.67f,-215.9f},Item::Arrow,16),
        };
        const auto enemy=[&](const char* name,float3 p,unsigned health){
            ShoreCreature e{model(name,p),p,p,0,0,health,health};
            return e;
        };
        shoreCreatures={
            enemy("Mist Slime",onGround({110.4f,0,-28.7f}),48),
            enemy("Mist Slime",onGround({112.4f,0,-43.8f}),48),
            enemy("Amber Crab",onHarbor({117.0f,0,-195.5f}),75),
            enemy("Amber Crab",onHarbor({131.5f,0,-199.2f}),75),
            enemy("Russet Deer",onGround({148,0,-22.5f}),85),
            enemy("Meadow Horse",onGround({142,0,-40.0f}),120),
        };
        const std::array<const char*,WildlifeCount> dropModels={
            "Moonvine Arrow","Moonvine Arrow","Tide Charge","Tide Charge","Trail Berries","Trail Bell"};
        const std::array<Item,WildlifeCount> dropItems={
            Item::Arrow,Item::Arrow,Item::Charge,Item::Charge,Item::Berries,Item::TrailBell};
        const unsigned dropCounts[]={4,4,3,3,3,1};
        for(unsigned i=0;i<WildlifeCount;++i)
            wildlifeDrops[i]={hidden(dropModels[i],.73f),dropItems[i],dropCounts[i]};
        for(unsigned i=0;i<meadowLegs.size();++i)
            for(auto& limb:meadowLegs[i])limb=hidden(i==0?"Deer Leg":"Horse Leg");
        const float3 trail[]={{131.4f,0,-26.1f},{137.1f,0,-22.5f},{143.4f,0,-19.7f}};
        for(unsigned i=0;i<deerTracks.size();++i){
            const auto p=onGround(trail[i]);
            deerTracks[i]={model("Deer Tracks",p+float3(0,.03f,0),1.42f),p};
        }
        const float3 shrubs[]={{132.7f,0,-28.8f},{141.f,0,-32.f}};
        for(unsigned i=0;i<berrySites.size();++i){
            const auto p=onGround(shrubs[i]);
            berrySites[i]={model("Trail Berries",p+float3(0,.20f,0),1.35f),p};
        }
        const char* fishNames[]={"Silverfin","Amber Snapper","Moon Ray"};
        const float3 sites[]={{102,HarborWaterY,-246},{137,HarborWaterY,-277},{75,HarborWaterY,-305}};
        for(unsigned i=0;i<shoals.size();++i){
            auto& school=shoals[i];
            school.center=sites[i];
            school.species=Item(unsigned(Item::Silverfin)+i);
            for(auto& fish:school.fish)fish=model(fishNames[i],sites[i],1.1f);
        }
        adventureBoat=model("Tidelight Skiff",boatHome());
        fishingFloat=hidden("Tide Charge",.68f);
        fishingRod=hidden("Tidelight Fishing Rod");
        fishingLine=hidden("Moonvine String");
        reflectionEffects(fishingFloat);
        reflectionEffects(fishingLine);
        shotMeshes={art.meshes.at("Moonvine Arrow"),art.meshes.at("Beacon Ray")};
        adventureShot.model=hidden("Moonvine Arrow");
        reflectionEffects(adventureShot.model);
        adventureReady=true;
        updateAdventureVisuals(0,0);
        return true;
    }

    int nearbyLoot() const {
        if(!adventureReady||aboard||harborOverview||!course.grounded)return -1;
        float best=2.1f;
        int result=-1;
        for(unsigned i=0;i<adventureLoot.size();++i){
            if(adventurer.collected&(1u<<i))continue;
            const auto& loot=adventureLoot[i];
            const float distance=horizontalDistance(course.feet,loot.site);
            if(distance<best&&std::abs(course.feet.y-loot.site.y)<1.18f){best=distance;result=int(i);}
        }
        return result;
    }

    bool atBoat() const {
        return adventureReady&&!harborOverview&&horizontalDistance(course.feet,pierSeat())<2.45f
            &&std::abs(course.feet.y-pierSeat().y)<1.10f&&horizontalDistance(boatPosition,boatHome())<3.5f;
    }

    void resetBoat(){
        aboard=false; boatPosition=boatHome(); boatYaw=-Pi*.5f; boatSpeed=boatTurn=0;
        fishingShoal=-1; fishingTime=0;
    }

    bool dockable() const {return horizontalDistance(boatPosition,boatHome())<4.3f&&std::abs(boatSpeed)<2.3f;}

    bool adventureInteract(){
        if(!adventureReady||harborOverview||(verification&&!adventureVerification))return false;
        if(aboard){
            if(dockable()){
                arrive(pierSeat(),Pi*.5f);
                requestAdventureSave();
                notify("Moored at Tidelight Pier.");
            }else notify("Slow down beside the pier to disembark with E.");
            return true;
        }
        if(horseMounted){
            horseMounted=false;
            auto& horse=shoreCreatures[HorseIndex];
            horse.home=horse.position;
            auto velocity=cameraRight(course.yaw)*1.24f;
            bounds.movePlayer(course.feet,velocity,1.f,[&](float3 p){return ground(p);},true);
            course.velocity={};
            notify("Dismounted. The horse will wait here.");
            requestAdventureSave();
            return true;
        }
        if(atBoat()){
            aboard=true;
            course.feet=boatPosition+float3(0,.41f,0);
            course.grounded=true;
            course.gliding=false;
            course.velocity={};
            yaw=course.yaw=boatYaw;
            pitch=.12f;
            attackWeapon=NoWeapon;
            notify("W / S sail or brake. A / D steer. Find fish, then F to cast.");
            resetHistory();
            return true;
        }
        if(const int drop=nearbyWildDrop();drop>=0){
            auto& item=wildlifeDrops[unsigned(drop)];
            if(adventurer.add(item.item,item.count)){
                item.present=false;
                notify("Picked up "+std::string(ItemNames[unsigned(item.item)])+".");
                requestAdventureSave();
            }else notify("That item stack is full.");
            return true;
        }
        if(useMeadow())return true;
        const int i=nearbyLoot();
        if(i<0)return false;
        const auto& loot=adventureLoot[i];
        if(adventurer.add(loot.item,loot.count)){
            adventurer.collected|=1u<<i;
            if(unsigned(loot.item)<WeaponCount&&adventurer.equipped==NoWeapon)
                adventurer.equipped=unsigned(loot.item);
            notify("Picked up "+std::string(ItemNames[unsigned(loot.item)])+".");
            requestAdventureSave();
        }else notify("That item stack is full.");
        return true;
    }

    int fishingSite() const {
        for(unsigned i=0;i<shoals.size();++i)
            if(shoals[i].rest<=0&&horizontalDistance(boatPosition,shoals[i].center)<11.f)return int(i);
        return -1;
    }

    void adventureFish(){
        if(fishingShoal>=0){
            if(fishingTime<1.65f){notify("Wait until the float dips.");return;}
            auto& school=shoals[unsigned(fishingShoal)];
            if(adventurer.add(school.species,1)){
                school.rest=9.f;
                notify("Caught a "+std::string(ItemNames[unsigned(school.species)])+"! Eat a fish with H.");
                requestAdventureSave();
            }else notify("The fish stack is full.");
            fishingShoal=-1;
            return;
        }
        if(std::abs(boatSpeed)>1.15f){notify("Slow down to fish.");return;}
        fishingShoal=fishingSite();
        if(fishingShoal<0){notify("Sail toward the fish circling offshore.");return;}
        fishingTime=0;
        notify("Line cast. Watch for the bite.");
    }

    bool navigable(float3 p) const {
        return p.x>20.f&&p.x<208.f&&p.z<-205.f&&p.z>-355.f&&
            harborFloor(p.x,p.z)<HarborWaterY-.57f&&
            !(std::abs(p.x-105.f)<3.75f&&p.z>-221.5f);
    }

    void sailAdventure(float dt,const Course::Controls& controls){
        const float desired=fishingShoal<0?(controls.forward>=0?13.f:4.8f)*controls.forward:0.f;
        boatSpeed+=std::clamp(desired-boatSpeed,-dt*9.5f,dt*8.4f);
        if(fishingShoal>=0&&std::abs(controls.forward)>.1f){
            fishingShoal=-1;
            notify("Line reeled in.");
        }
        boatTurn=controls.right*dt*(.88f+.55f*std::min(std::abs(boatSpeed)/6.f,1.f));
        boatYaw=std::remainder(boatYaw-boatTurn,2*Pi);
        const auto next=boatPosition+heading(boatYaw)*(boatSpeed*dt);
        if(navigable(next))boatPosition=next;
        else boatSpeed=0;
        if(fishingShoal>=0){
            const float previous=fishingTime;
            fishingTime+=dt;
            if(previous<1.65f&&fishingTime>=1.65f)notify("Bite! Press F to reel in.");
            if(fishingTime>4.05f){
                fishingShoal=-1;
                notify("The fish got away. Press F to cast again.");
            }
        }
        course.feet=boatPosition+float3(0,.41f+.06f*std::sin(adventureTime*2.8f),0);
        course.velocity={};
        course.grounded=true;
        course.gliding=false;
        course.yaw=boatYaw;
        if(std::abs(controls.forward)+std::abs(controls.right)>.05f&&!cameraDrag.held)
            yaw+=std::remainder(boatYaw-yaw,2*Pi)*std::min(dt*4.f,1.f);
    }

    void equipAdventure(unsigned weapon){
        if(!adventureReady||attackWeapon!=NoWeapon)return;
        if(weapon<WeaponCount&&!adventurer.bag[weapon]){
            notify("Find "+std::string(ItemNames[weapon])+" before equipping it.");
            return;
        }
        adventurer.equipped=weapon;
        requestAdventureSave();
        notify(weapon==NoWeapon?"Weapon stowed.":"Equipped "+std::string(ItemNames[weapon])+".");
    }

    void healAdventure(bool eatFish){
        if(adventurer.health==MaxHealth){notify("Health is already full.");return;}
        if(!eatFish){
            if(!adventurer.heal(Item::Tonic,38)){notify("No herbal tonics in the backpack.");return;}
            notify("Herbal tonic restored health.");
        }else{
            if(!adventurer.heal(Item::Silverfin,16)&&!adventurer.heal(Item::Snapper,25)&&
                !adventurer.heal(Item::MoonRay,32)){
                notify("Catch fish from the boat before eating one.");return;
            }
            notify("A fish restored health.");
        }
        requestAdventureSave();
    }

    bool closeAdventureSite(float3 p,float reach) const {
        return course.grounded&&std::abs(course.feet.y-p.y)<1.7f&&horizontalDistance(course.feet,p)<reach;
    }

    int nearbyWildDrop() const {
        if(aboard||horseMounted||harborOverview)return -1;
        for(unsigned i=0;i<wildlifeDrops.size();++i)
            if(wildlifeDrops[i].present&&closeAdventureSite(wildlifeDrops[i].position,2.25f))return int(i);
        return -1;
    }

    enum class MeadowAction {None,Berries1,Berries2,Track1,Track2,Track3,Deer,Horse};
    MeadowAction nearbyMeadow() const {
        if(aboard||horseMounted||harborOverview)return MeadowAction::None;
        if(shoreCreatures[HorseIndex].hp&&closeAdventureSite(shoreCreatures[HorseIndex].position,2.65f))
            return MeadowAction::Horse;
        if(shoreCreatures[DeerIndex].hp&&closeAdventureSite(shoreCreatures[DeerIndex].position,2.75f))
            return MeadowAction::Deer;
        for(unsigned i=0;i<berrySites.size();++i)
            if(berryTimers[i]<=0&&closeAdventureSite(berrySites[i].site,2.f))
                return MeadowAction(unsigned(MeadowAction::Berries1)+i);
        for(unsigned i=0;i<deerTracks.size();++i)
            if(!(meadow&(1u<<i))&&closeAdventureSite(deerTracks[i].site,2.25f))
                return MeadowAction(unsigned(MeadowAction::Track1)+i);
        return MeadowAction::None;
    }

    const char* meadowPrompt(MeadowAction action) const {
        switch(action){
        case MeadowAction::Berries1:case MeadowAction::Berries2:return "Gather trail berries";
        case MeadowAction::Track1:case MeadowAction::Track2:case MeadowAction::Track3:return "Inspect deer tracks";
        case MeadowAction::Deer:return meadow&8?"Greet the russet deer":"Offer berries to the russet deer";
        case MeadowAction::Horse:return meadow&16?"Mount the meadow horse":"Befriend the meadow horse";
        default:return "";
        }
    }

    bool useMeadow(){
        const auto action=nearbyMeadow();
        switch(action){
        case MeadowAction::None:return false;
        case MeadowAction::Berries1:case MeadowAction::Berries2:
            if(adventurer.add(Item::Berries,3)){
                berryTimers[unsigned(action)-unsigned(MeadowAction::Berries1)]=32.f;
                notify("Gathered trail berries.");
            }else notify("The berries stack is full.");
            break;
        case MeadowAction::Track1:case MeadowAction::Track2:case MeadowAction::Track3:
            meadow|=1u<<(unsigned(action)-unsigned(MeadowAction::Track1));
            notify((meadow&7)==7?"Trail complete. Approach the deer slowly while holding Shift.":"Deer tracks found. Follow the trail east.");
            break;
        case MeadowAction::Deer:
            if(meadow&8)notify("The russet deer recognizes you.");
            else if((meadow&7)!=7)notify("Inspect all three sets of tracks before feeding the deer.");
            else if(!adventurer.use(Item::Berries))notify("Gather trail berries near the meadow entrance first.");
            else {
                meadow|=8;
                feedCalm=10.f;
                adventurer.add(Item::Tonic,2);
                notify("The deer led you to medicinal herbs. Two tonics added.");
            }
            break;
        case MeadowAction::Horse:
            if(meadow&16){
                horseMounted=true;
                attackWeapon=NoWeapon;
                course.feet=shoreCreatures[HorseIndex].position;
                course.yaw=shoreCreatures[HorseIndex].yaw;
                course.velocity={};course.gliding=false;
                expedition.racing=false;
                refreshExpedition();
                notify("Mounted. WASD to ride; E to dismount.");
            }else if(adventurer.amount(Item::TrailBell)||adventurer.use(Item::Berries)){
                meadow|=16;
                notify("The horse trusts you. Press E again to mount.");
            }else notify("Offer a trail berry or bring a trail bell.");
            break;
        }
        requestAdventureSave();
        return true;
    }

    void damageAdventure(unsigned amount){
        if(hurtTimer>0)return;
        hurtTimer=1.2f;
        if(adventurer.health>amount){
            adventurer.health-=amount;
            notify("Naidan was hurt. Q drinks a tonic, H eats a fish.");
        }else{
            const bool harbor=inHarbor(course.feet.x,course.feet.z);
            arrive(harbor?pierSeat():valleySpawn+float3(0,.135f,0),harbor?-Pi*.5f:1.86f);
            adventurer.health=MaxHealth;
            expedition.racing=false;
            refreshExpedition();
            notify("Naidan recovered at a safe spot.");
        }
        requestAdventureSave();
    }

    void hitShoreCreature(unsigned index,unsigned damage){
        auto& e=shoreCreatures[index];
        if(!e.hp)return;
        e.hitTime=.24f;
        if(e.hp>damage){
            e.hp-=damage;
            return;
        }
        e.hp=0;
        e.returnTime=28.f;
        auto& drop=wildlifeDrops[index];
        drop.position=e.position;
        drop.present=true;
        if(index==HorseIndex)meadow&=~16u;
        notify("Dropped "+std::string(ItemNames[unsigned(drop.item)])+". Press E to pick up.");
        requestAdventureSave();
    }

    int adventureTarget(float reach,float cone) const {
        int target=-1;
        float best=reach;
        const auto from=course.feet+float3(0,.72f,0);
        for(unsigned i=0;i<shoreCreatures.size();++i){
            const auto& e=shoreCreatures[i];
            const auto delta=e.position-course.feet;
            const float distance=std::hypot(delta.x,delta.z);
            const auto toward=e.position+float3(0,.64f,0);
            if(e.hp&&distance<best&&std::abs(delta.y)<1.6f&&
                dot(heading(course.yaw),normalize(float3(delta.x,0,delta.z)))>cone&&
                length(bounds.avoidCamera(from,toward)-toward)<.23f){
                target=int(i);
                best=distance;
            }
        }
        return target;
    }

    void beginAdventureAttack(){
        if(aboard||horseMounted||harborOverview||bagOpen||course.gliding||attackWeapon<WeaponCount)return;
        if(adventurer.equipped>=WeaponCount){notify("Equip a weapon with 1, 2 or 3.");return;}
        const auto kind=adventurer.equipped;
        if((kind==1&&!adventurer.amount(Item::Arrow))||(kind==2&&!adventurer.amount(Item::Charge))){
            notify(kind==1?"The bow is out of arrows.":"The pulse gun is out of charges.");
            return;
        }
        attackWeapon=kind;
        attackTime=0;
        attackReleased=false;
        course.yaw=yaw;
    }

    void releaseAdventureAttack(){
        const unsigned kind=attackWeapon;
        const int target=adventureTarget(kind==0?2.45f:kind==1?28.f:36.f,kind==0?.02f:.89f);
        if(kind==0){
            if(target>=0)hitShoreCreature(unsigned(target),34);
            return;
        }
        if(!adventurer.use(kind==1?Item::Arrow:Item::Charge))return;
        requestAdventureSave();
        auto& shot=adventureShot;
        const auto pose=weaponMotion[kind].at(weaponMotion[kind].event);
        shot.from=course.feet+weaponFrame(pose.grip,course.yaw)+heading(course.yaw)*.62f;
        shot.to=target<0?shot.from+heading(course.yaw)*(kind==1?26.f:34.f)
            :shoreCreatures[unsigned(target)].position+float3(0,.60f,0);
        shot.to=bounds.avoidCamera(shot.from,shot.to);
        shot.time=0;
        shot.duration=std::max(.025f,length(shot.to-shot.from)/(kind==1?39.f:87.f));
        shot.enemy=target;
        shot.damage=kind==1?46:58;
        world.objects.GetComponent(shot.model)->meshID=shotMeshes[kind-1];
    }

    void updateAdventureCombat(float dt,bool paused){
        hurtTimer=std::max(0.f,hurtTimer-dt);
        if(paused)return;
        if(attackWeapon<WeaponCount){
            const auto& clip=weaponMotion[attackWeapon];
            attackTime+=dt;
            if(!attackReleased&&attackTime>=clip.event){
                attackReleased=true;
                releaseAdventureAttack();
            }
            if(attackTime>=clip.duration)attackWeapon=NoWeapon;
        }
        if(adventureShot.time<adventureShot.duration){
            adventureShot.time+=dt;
            if(adventureShot.time>=adventureShot.duration&&adventureShot.enemy>=0){
                const auto i=unsigned(adventureShot.enemy);
                if(horizontalDistance(adventureShot.to,shoreCreatures[i].position)<1.24f)
                    hitShoreCreature(i,adventureShot.damage);
                adventureShot.enemy=-1;
            }
        }
        for(unsigned i=0;i<shoreCreatures.size();++i){
            auto& enemy=shoreCreatures[i];
            if(!enemy.hp){
                enemy.returnTime-=dt;
                if(enemy.returnTime<=0&&!wildlifeDrops[i].present&&horizontalDistance(course.feet,enemy.home)>7.f){
                    enemy.hp=enemy.maxHp;
                    enemy.position=enemy.home;
                }
                continue;
            }
            enemy.hitTime=std::max(0.f,enemy.hitTime-dt);
            if(i>=DeerIndex){
                updateMeadowCreature(i,dt);
                continue;
            }
            const float distance=horizontalDistance(course.feet,enemy.position);
            if(distance>45.f)continue;
            const bool alerted=!aboard&&distance<(i<2?6.5f:8.5f)&&
                horizontalDistance(course.feet,enemy.home)<12.f&&std::abs(course.feet.y-enemy.position.y)<1.7f;
            const auto destination=alerted?course.feet:enemy.home;
            const auto delta=destination-enemy.position;
            const float remaining=std::hypot(delta.x,delta.z);
            if(remaining>.12f&&(!alerted||distance>1.04f)){
                auto speed=normalize(float3(delta.x,0,delta.z))*(alerted?(i<2?2.85f:3.15f):1.85f);
                bounds.movePlayer(enemy.position,speed,dt,[&](float3 p){return ground(p);},true);
            }else if(alerted&&distance<1.30f){
                damageAdventure(i<2?11:16);
            }
        }
        if(!aboard&&inHarbor(course.feet.x,course.feet.z)&&course.feet.y<HarborWaterY-.32f&&
            harborFloor(course.feet.x,course.feet.z)<HarborWaterY-.43f){
            arrive(pierSeat(),Pi*.5f);
            hurtTimer=0;
            damageAdventure(16);
        }
    }

    void updateMeadowCreature(unsigned index,float dt){
        auto& e=shoreCreatures[index];
        if(index==HorseIndex&&horseMounted){
            e.position=course.feet;
            e.yaw=course.yaw;
            e.pace=std::hypot(course.velocity.x,course.velocity.z);
        }else{
            const auto offset=course.feet-e.position;
            const float distance=std::hypot(offset.x,offset.z);
            const bool scared=index==DeerIndex&&feedCalm==0&&distance<7.f&&std::abs(offset.y)<2.1f&&
                (e.hitTime>0||std::hypot(course.velocity.x,course.velocity.z)>3.2f);
            const auto destination=scared?e.position+normalize(float3(-offset.x,0,-offset.z))*4.0f:e.home;
            const auto delta=destination-e.position;
            const auto before=e.position;
            if((scared||distance>8.f)&&horizontalDistance(e.position,destination)>.32f){
                const auto travel=normalize(float3(delta.x,0,delta.z));
                auto velocity=travel*(scared?6.6f:1.6f);
                bounds.movePlayer(e.position,velocity,dt,[&](float3 p){return ground(p);},true);
                if(horizontalDistance(e.position,e.home)>19.f)e.position=before;
                e.yaw=std::atan2(travel.z,travel.x);
            }
            e.pace=dt>0?horizontalDistance(e.position,before)/dt:0.f;
        }
        e.step+=e.pace*dt*4.1f;
    }

    void updateAdventureVisuals(float bob,float sway){
        const auto& feet=course.feet;
        const auto origin=feet+float3(0,bob,0);
        const auto yawAngle=course.yaw;
        const auto handPosition=[&](unsigned i,float3 desired){
            const auto scale=.98f;
            const auto center=handCenters[i];
            XMFLOAT3 transformed;
            const auto rotation=XMQuaternionRotationRollPitchYaw(sway,-yawAngle,0);
            XMStoreFloat3(&transformed,XMVector3Rotate(XMVectorSet(center.x,center.y,center.z,0),rotation));
            art.pose(hands[i],desired-float3(transformed.x,transformed.y,transformed.z)*scale,-yawAngle,scale,0,sway);
        };
        float3 right=origin+weaponFrame({-.006f,.527f,.635f},yawAngle);
        float3 left=origin+weaponFrame({-.006f,.527f,-.635f},yawAngle);
        const unsigned equipped=aboard||horseMounted||course.gliding?NoWeapon:adventurer.equipped;
        for(unsigned i=0;i<WeaponCount;++i)visible(weapons[i],i==equipped);
        for(const auto strand:bowstring)visible(strand,false);
        visible(fishingRod,false);
        visible(fishingLine,false);
        visible(fishingFloat,false);
        if(equipped<WeaponCount){
            const auto& clip=weaponMotion[equipped];
            const bool active=attackWeapon==equipped;
            const auto pose=clip.at(active?attackTime:0);
            const auto grip=origin+weaponFrame(pose.grip,yawAngle);
            const float y=yawAngle+pose.yaw;
            art.pose(weapons[equipped],grip,-y,.92f,-pose.pitch,pose.roll);
            if(equipped==1){
                const float draw=active&&!attackReleased?std::clamp(attackTime/clip.event,0.f,1.f):0.f;
                const auto frame=XMQuaternionRotationRollPitchYaw(pose.roll,-y,-pose.pitch);
                const auto local=[&](float x,float h){
                    XMFLOAT3 result;
                    XMStoreFloat3(&result,XMVector3Rotate(XMVectorSet(x*.92f,h*.92f,0,0),frame));
                    return grip+float3(result.x,result.y,result.z);
                };
                const auto drawPoint=local(-.26f-.45f*draw,.02f);
                if(active){
                    left=grip;
                    right=drawPoint;
                }else right=grip;
                for(unsigned i=0;i<bowstring.size();++i)
                    poseAdventureString(bowstring[i],local(-.26f,i==0?-1.09f:1.09f),drawPoint);
            }else{
                right=grip;
                if(equipped!=0&&active)
                    left=grip+heading(y)*.24f+cameraRight(y)*(-.19f)+float3(0,.12f,0);
            }
        }
        if(fishingShoal>=0){
            const auto direction=cameraRight(boatYaw);
            const float rodAngle=-std::atan2(direction.z,direction.x);
            right=origin+direction*.55f+float3(0,.81f,0);
            left=right-direction*.23f+float3(0,-.06f,0);
            auto p=boatPosition+direction*3.6f;
            p.y=HarborWaterY+(fishingTime>=1.65f?.01f:.18f)+.044f*std::sin(adventureTime*8.f);
            art.pose(fishingFloat,p,0,.68f);
            art.pose(fishingRod,right,rodAngle);
            poseAdventureString(fishingLine,right+direction*1.307f+float3(0,.334f,0),p+float3(0,.19f,0));
            visible(fishingFloat,true);
            visible(fishingRod,true);
        }
        handPosition(0,right);
        handPosition(1,left);
        for(unsigned i=0;i<adventureLoot.size();++i){
            const auto& loot=adventureLoot[i];
            const bool shown=!(adventurer.collected&(1u<<i));
            visible(loot.model,shown);
            if(shown&&horizontalDistance(feet,loot.site)<50.f)
                art.pose(loot.model,loot.site+float3(0,.24f+.09f*std::sin(adventureTime*2.4f+i),0),
                    adventureTime*.72f,.74f,loot.item==Item::PulseGun?-.22f:0.f);
        }
        for(unsigned i=0;i<shoreCreatures.size();++i){
            const auto& e=shoreCreatures[i];
            const float distance=horizontalDistance(feet,e.position);
            visible(e.model,e.hp&&distance<120.f);
            auto& drop=wildlifeDrops[i];
            visible(drop.model,drop.present&&horizontalDistance(feet,drop.position)<105.f);
            if(drop.present&&horizontalDistance(feet,drop.position)<105.f)
                art.pose(drop.model,drop.position+float3(0,.15f+.05f*std::sin(adventureTime*4.f),0),
                    adventureTime,1.08f);
            if(i>=DeerIndex){
                poseMeadowCreature(i,distance);
                continue;
            }
            if(e.hp&&distance<120.f){
                const auto offset=feet-e.position;
                const float look=distance<8.f?std::atan2(offset.z,offset.x):float(i)*1.4f;
                const float hop=i<2?.17f*std::abs(std::sin(adventureTime*5.4f+i)):0.f;
                art.pose(e.model,e.position+float3(0,hop,0),-look,1.f,
                    e.hitTime>0?.24f:.065f*std::sin(adventureTime*6.4f+i));
            }
        }
        for(auto& school:shoals)
            for(unsigned i=0;i<school.fish.size();++i){
                const bool show=school.rest<=0&&horizontalDistance(feet,school.center)<115.f;
                visible(school.fish[i],show);
                if(!show)continue;
                const float t=adventureTime*.9f+i*(2*Pi/3.f);
                const auto place=school.center+float3(3.55f*std::cos(t),.06f+.12f*std::sin(2.f*t),3.12f*std::sin(t));
                art.pose(school.fish[i],place,-(t+Pi*.5f),1.37f+.12f*i,.13f*std::sin(t*6.f));
            }
        const bool boatNear=horizontalDistance(feet,boatPosition)<220.f;
        if(boatNear)
            art.pose(adventureBoat,boatPosition+float3(0,.06f*std::sin(adventureTime*2.8f),0),
                Pi*.5f-boatYaw,1.f,boatTurn*5.f,.028f*std::sin(adventureTime*1.3f));
        visible(adventureBoat,boatNear);
        for(unsigned i=0;i<berrySites.size();++i)visible(berrySites[i].model,berryTimers[i]<=0);
        auto& shot=adventureShot;
        const bool inFlight=shot.time<shot.duration;
        visible(shot.model,inFlight);
        if(inFlight){
            const auto direction=shot.to-shot.from;
            const auto p=shot.from+direction*(shot.time/shot.duration);
            art.pose(shot.model,p,-std::atan2(direction.z,direction.x),1);
        }
    }

    void poseMeadowCreature(unsigned index,float distance){
        const auto& e=shoreCreatures[index];
        auto& limbs=meadowLegs[index-DeerIndex];
        const bool show=e.hp&&distance<120.f;
        for(const auto id:limbs)visible(id,show);
        if(!show)return;
        const float scale=index==DeerIndex?.81f:1.f;
        const float weight=std::min(1.f,e.pace*.29f);
        const float bob=.036f*std::abs(std::sin(e.step))*weight;
        const auto origin=e.position+float3(0,bob,0);
        art.pose(e.model,origin,-e.yaw,1.f,e.hitTime>0?.095f:.018f*std::sin(adventureTime*2.2f));
        for(unsigned i=0;i<limbs.size();++i){
            const float swing=.46f*weight*std::sin(e.step+((i==0||i==3)?0.f:Pi));
            const auto hip=weaponFrame(float3(i<2?-.57f:.41f,1.014f,i%2?.245f:-.245f)*scale,e.yaw);
            const auto across=cameraRight(e.yaw);
            const auto tilt=XMQuaternionRotationAxis(XMVectorSet(across.x,0,across.z,0),swing);
            auto& transform=*world.transforms.GetComponent(limbs[i]);
            transform.scale_local={1,1,1};
            transform.translation_local=dx(origin+hip+float3(0,RenderHeight,0));
            XMStoreFloat4(&transform.rotation_local,XMQuaternionMultiply(
                XMQuaternionRotationRollPitchYaw(0,-e.yaw,0),tilt));
            transform.SetDirty();
        }
    }

    void poseAdventureString(Entity id,float3 tip,float3 center){
        const auto d=center-tip;
        const float len=length(d);
        if(len<.001f){visible(id,false);return;}
        const auto towards=normalize(d);
        auto& transform=*world.transforms.GetComponent(id);
        transform.scale_local={len,1,1};
        transform.translation_local=dx(tip+float3(0,RenderHeight,0));
        const auto rotation=towards.x<-.9999f?XMQuaternionRotationAxis(XMVectorSet(0,1,0,0),Pi):
            XMQuaternionNormalize(XMVectorSet(0,-towards.z,towards.y,1+towards.x));
        XMStoreFloat4(&transform.rotation_local,rotation);
        transform.SetDirty();
        visible(id,true);
    }

    void requestAdventureSave(){if(!verification)saveDelay=.55f;}

    AdventureSave currentAdventureSave() const {
        AdventureSave state;
        state.actor=adventurer;
        state.winds=course.progress;
        state.expedition=expedition;
        state.feet=course.feet;
        state.yaw=yaw;
        state.cycle=cycle;
        state.docked=aboard||(!course.grounded&&inHarbor(course.feet.x,course.feet.z));
        state.ward=wardProgress;state.relay=castleRelay;state.seals=keepSeals;state.lens=lensNotch;
        state.meadow=meadow;
        state.horse=shoreCreatures[HorseIndex].position;
        for(unsigned i=0;i<wildlifeDrops.size();++i){
            if(wildlifeDrops[i].present)state.dropMask|=1u<<i;
            state.drops[i]=wildlifeDrops[i].position;
        }
        state.castleFlags=unsigned(castleGateOpen)|(unsigned(castleBellRung)<<1)|
            (unsigned(keepCrowned)<<2)|(unsigned(eastComplete)<<3);
        return state;
    }

    bool writeAdventureSave(const std::filesystem::path& path) const {
        const auto temp=std::filesystem::path(path.wstring()+L"."+std::to_wstring(GetCurrentProcessId())+L".tmp");
        std::ofstream stream(temp);
        currentAdventureSave().write(stream);
        stream.close();
        const bool saved=bool(stream)&&MoveFileExW(temp.c_str(),path.c_str(),MOVEFILE_REPLACE_EXISTING|MOVEFILE_WRITE_THROUGH);
        if(!saved)DeleteFileW(temp.c_str());
        return saved;
    }

    void saveAdventure(bool explicitSave=false){
        if(!adventureReady||verification)return;
        saveDelay=-1;
        const bool saved=writeAdventureSave(L"Adventure.save");
        if(!saved||explicitSave)notify(saved?"Adventure saved.":"Adventure could not be saved.");
    }

    bool restoreAdventure(const std::filesystem::path& path){
        std::ifstream stream(path);
        const auto state=AdventureSave::read(stream);
        if(!state)return false;
        adventurer=state->actor;
        course.progress=state->winds;
        expedition=state->expedition;
        harborOverview=false;
        expedition.racing=false;
        attackWeapon=NoWeapon;
        horseMounted=false;
        adventureShot.time=adventureShot.duration;
        hurtTimer=0;
        saveDelay=-1;
        resetBoat();
        for(auto& entity:shoreCreatures){entity.hp=entity.maxHp;entity.position=entity.home;entity.hitTime=0;}
        meadow=state->meadow;
        feedCalm=0;
        berryTimers.fill(0);
        const auto horseGround=ground(state->horse);
        if(horseGround&&std::abs(state->horse.y-*horseGround)<.7f&&isValley(state->horse.x,state->horse.z)&&
           horizontalDistance(state->horse,valleySpawn)<175.f){
            auto& horse=shoreCreatures[HorseIndex];
            horse.home=horse.position=state->horse;
        }
        for(unsigned i=0;i<WildlifeCount;++i){
            auto& drop=wildlifeDrops[i];
            const auto floor=ground(state->drops[i]);
            drop.present=(state->dropMask&(1u<<i))&&floor&&std::abs(state->drops[i].y-*floor)<.75f;
            if(drop.present){
                drop.position=state->drops[i];
                shoreCreatures[i].hp=0;
                shoreCreatures[i].returnTime=15.f;
            }
        }
        for(auto& school:shoals)school.rest=0;
        wardProgress=state->ward;
        if(art.clearWard)for(unsigned i=0;i<wardSignals.size();++i)refreshWardSignal(i);
        castleRelay=state->relay;
        castleGateOpen=(state->castleFlags&1)!=0;
        castleBellRung=(state->castleFlags&2)!=0;
        keepCrowned=(state->castleFlags&4)!=0;
        eastComplete=(state->castleFlags&8)!=0;
        keepSeals=state->seals;
        lensNotch=state->lens;
        eastTime=0;
        eastStage=eastComplete?3:0;
        if(castleGate!=wi::ecs::INVALID_ENTITY){
            castleGateHeight=castleGateOpen?3.8f:0.f;
            bounds.setEnabled(castleGateSolid,!castleGateOpen);
            art.pose(castleGate,castlePoint(0,castleGateHeight,CastleGateDepth));
        }
        cycle=std::clamp(state->cycle,0.f,CycleSeconds);
        const auto floor=ground(state->feet);
        float3 spawn=valleySpawn+float3(0,.135f,0);
        if(state->docked)spawn=pierSeat();
        else if(floor&&std::abs(state->feet.y-*floor)<.45f&&
            (!inHarbor(state->feet.x,state->feet.z)||*floor>HarborWaterY-.23f))
            spawn={state->feet.x,*floor,state->feet.z};
        else if(castleGate!=wi::ecs::INVALID_ENTITY&&horizontalDistance(state->feet,castleBase)<100.f)
            spawn=onGround(castlePoint(-5.7f,0,-65.f));
        arrive(spawn,std::remainder(state->yaw,2*Pi));
        refreshExpedition();
        return true;
    }

    void adventureTick(float dt,const Course::Controls& controls){
        if(!adventureReady||(verification&&!adventureVerification))return;
        adventureTime+=dt;
        for(auto& school:shoals)school.rest=std::max(0.f,school.rest-dt);
        for(auto& timer:berryTimers)timer=std::max(0.f,timer-dt);
        feedCalm=std::max(0.f,feedCalm-dt);
        if(aboard)sailAdventure(dt,bagOpen||harborOverview?Course::Controls{}:controls);
        updateAdventureCombat(dt,bagOpen||harborOverview);
        if(saveDelay>=0){
            saveDelay-=dt;
            if(saveDelay<=0)saveAdventure();
        }
    }

    void drawAdventure(wi::graphics::CommandList cmd) const {
        if(!adventureReady)return;
        const auto box=[&](float x,float y,float w,float h,XMFLOAT4 color){
            wi::image::Draw(wi::texturehelper::getWhite(),wi::image::Params(x,y,w,h,color),cmd);
        };
        const float x=std::max(22.f,GetLogicalWidth()-266.f),y=92;
        box(x,y,246,57,{.031f,.052f,.086f,.85f});
        box(x+11,y+32,224,8,{.18f,.19f,.23f,.95f});
        box(x+11,y+32,224*adventurer.health/MaxHealth,8,{.83f,.23f,.23f,1});
        const std::string item=adventurer.equipped<WeaponCount?ItemNames[adventurer.equipped]:"Unarmed";
        drawHudText(adventureText[0],"HP "+std::to_string(adventurer.health)+" / 100  |  "+item,x+11,y+9,14,cmd);
        drawHudText(adventureText[1],"TAB Bag  |  R Attack  |  P Pier  |  M Meadow",x+11,y+44,12,cmd);
        std::string hint;
        if(aboard){
            hint=dockable()?"[E] Moor and disembark":fishingShoal>=0?
                (fishingTime>=1.65f?"[F] Reel in":"Wait for the bite"):
                fishingSite()>=0?"[F] Cast fishing line":sailingHint();
        }else if(horseMounted)hint="Riding the meadow horse   |   [E] Dismount";
        else if(atBoat())hint="[E] Board the fishing boat";
        else if(const int drop=nearbyWildDrop();drop>=0)
            hint=std::string("[E] Pick up ")+ItemNames[unsigned(wildlifeDrops[unsigned(drop)].item)];
        else if(const auto action=nearbyMeadow();action!=MeadowAction::None)
            hint=std::string("[E] ")+meadowPrompt(action);
        else if(const int i=nearbyLoot();i>=0)
            hint=std::string("[E] Pick up ")+ItemNames[unsigned(adventureLoot[i].item)];
        if(!hint.empty())drawHudText(adventureText[2],hint,22,203,16,cmd);
        if(!bagOpen)return;
        const float bx=std::max(15.f,(GetLogicalWidth()-426.f)*.5f);
        const float by=std::max(159.f,(GetLogicalHeight()-250.f)*.43f);
        box(bx,by,426,248,{.027f,.048f,.072f,.97f});
        box(bx,by,426,3,{.30f,.75f,.64f,1});
        drawHudText(adventureText[3],"NAIDAN'S BACKPACK",bx+22,by+16,23,cmd);
        const auto amount=[&](Item item){return std::to_string(adventurer.amount(item));};
        const auto weapon=[&](unsigned i){
            return std::to_string(i+1)+" "+ItemNames[i]+(adventurer.bag[i]?(adventurer.equipped==i?" [equipped]":""):" [find in world]");
        };
        for(unsigned i=0;i<WeaponCount;++i)
            drawHudText(adventureText[4+i],weapon(i),bx+22,by+51+float(i)*20,16,cmd);
        drawHudText(adventureText[7],"Q Tonic "+amount(Item::Tonic)+"   |   Arrows "+amount(Item::Arrow)+
            "   |   Charges "+amount(Item::Charge),bx+22,by+120,15,cmd);
        drawHudText(adventureText[8],"H Eat fish   |   Silverfin "+amount(Item::Silverfin)+"   Snapper "+
            amount(Item::Snapper)+"   Moon Ray "+amount(Item::MoonRay),bx+22,by+151,15,cmd);
        drawHudText(adventureText[9],"Trail berries "+amount(Item::Berries)+"    |    Trail bell "+
            amount(Item::TrailBell),bx+22,by+179,15,cmd);
        drawHudText(adventureText[10],"0 Stow     F2 Save     F1 Load     Tab Close",bx+22,by+211,15,cmd);
    }

    std::string sailingHint() const {
        float best=1e5f;
        std::string hint="W/S sail or brake   A/D steer";
        for(const auto& school:shoals){
            if(school.rest>0)continue;
            const auto relative=school.center-boatPosition;
            const float distance=std::hypot(relative.x,relative.z);
            if(distance>=best)continue;
            best=distance;
            const auto direction=normalize(relative);
            const float side=dot(direction,cameraRight(boatYaw));
            const char* label=dot(direction,heading(boatYaw))>.72f?"ahead":side>.18f?"to starboard":
                side<-.18f?"to port":"astern";
            hint=std::string(ItemNames[unsigned(school.species)])+" "+label+"   "+std::to_string(int(distance))+" m";
        }
        return hint;
    }
