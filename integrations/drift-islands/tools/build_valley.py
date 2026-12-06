
"""Generate Wicked valley objects, their collision proxies and tileable texture images."""
from pathlib import Path
from math import sin,cos,tau
from random import Random
import struct
import json
import numpy as np
from PIL import Image
from refine_models import Geometry, grass, rock, flowers, NEW_MATERIALS

ASSETS=Path(__file__).resolve().parents[1]/"Assets"

def river(z):
    return 85+10*sin(z*.023)+3*sin(z*.052)

def ground(x,z):
    distance=min(1,abs(x-river(z))/10)
    slope=max(0,abs(x-101)-32)*.044
    return -25.6+distance**2*(2.05+slope+.66*sin(x*.074)*cos(z*.06)+.38*sin(z*.12))

def deciduous(mesh, x, z, height, rng):
    trunk = height * rng.uniform(.024, .034)
    lean_x, lean_z = rng.uniform(-.44, .44), rng.uniform(-.40,.40)
    mesh.branch("SpruceBark", (x,-.07,z), (x+lean_x,height*.83,z+lean_z), trunk,trunk*.27,15)
    mesh.branch("YoungBark", (x+lean_x,height*.77,z+lean_z), (x+lean_x*.8,height,z+lean_z*.9),trunk*.30,.015,10)
    for i in range(6):
        a = i*tau/6+rng.uniform(-.3,.3)
        mesh.branch("SpruceBark",(x,.19,z),(x+cos(a)*trunk*2.9,-.015,z+sin(a)*trunk*2.9),trunk*.51,.022,7)
    mats=("Canopy shade","Canopy green","Canopy sun")
    for i in range(22):
        a = i*2.398+rng.uniform(-.31,.31)
        level = .43+i*.024
        reach = height*(.29-.16*level)*rng.uniform(.76,1.31)
        dx,dz=cos(a),sin(a)
        start=(x+lean_x*level,height*level,z+lean_z*level)
        end=(start[0]+reach*dx,start[1]+reach*.29,start[2]+reach*dz)
        mesh.branch("YoungBark",start,end,trunk*(.22-.12*level),.008,7,a)
        for j in range(6):
            spread=a+(j-2.5)*.36
            fraction=.43+j*.10
            twig=(start[0]+reach*dx*fraction,start[1]+reach*.29*fraction,start[2]+reach*dz*fraction)
            spray=(twig[0]+reach*.34*cos(spread),twig[1]+reach*rng.uniform(.12,.34),twig[2]+reach*.34*sin(spread))
            mesh.branch("YoungBark",twig,spray,.018,.003,5,spread)
            for k in range(25):
                orient=rng.uniform(0,tau)
                px=spray[0]+rng.uniform(-.33,.33)*reach
                py=spray[1]+rng.uniform(-.21,.22)*reach
                pz=spray[2]+rng.uniform(-.33,.33)*reach
                size=rng.uniform(.075,.18)
                ux,uz=cos(orient)*size,sin(orient)*size
                vx,vz=-uz*.48,ux*.48
                blade=[(px-ux,py-.048,pz-uz),(px+vx,py+.018,pz+vz),
                       (px+ux,py+rng.uniform(-.07,.10),pz+uz),(px-vx,py+.018,pz-vz)]
                mesh.add(mats[rng.randrange(3)],blade,[0,1,2,0,2,3])
    return trunk


def forest():
    rng=Random(128931)
    landscape=Geometry()
    blockers=[]
    palette=json.loads((ASSETS/"materials.json").read_text())
    palette.update({key:dict(rgb=v[0],roughness=v[1],metallic=v[2],emissive=v[3]) for key,v in NEW_MATERIALS.items()})
    for x,z in [(110,-16),(92,-18),(118,1),(80,3),(128,15),(100,45),(69,47),(116,65),(147,40),
                (120,-39),(81,-33),(129,-16),(141,-4),(100,28),(116,104),(50,23),(69,-35)]+[
                    (rng.uniform(15,220),rng.uniform(-77,206)) for _ in range(88)]:
        if abs(x-river(z))<11 or (x-103)**2+(z+23)**2<36:
            continue
        local=Geometry()
        height=rng.uniform(4.9,10.9)
        trunk=deciduous(local,x,z,height*1.18,rng)
        y=ground(x,z)-.075
        merge(landscape,local,y)
        blockers.append((x,y,z,trunk,trunk,y+height*.82))
        blockers.append((x,y+height*.37,z,height*.15,height*.15,y+height*.66))
    for _ in range(95):
        x,z=rng.uniform(37,162),rng.uniform(-64,160)
        if abs(x-river(z))<9 or (x-103)**2+(z+23)**2<26:continue
        local=Geometry()
        sx,sz,height=rock(local,x,z,rng.uniform(.21,1.72),rng)
        y=ground(x,z)
        merge(landscape,local,y)
        if height>.42:blockers.append((x,y-.12,z,sx*.79,sz*.79,y+height*.89))
    for i in range(38500):
        x,z=(rng.uniform(72,130),rng.uniform(-51,77)) if i<34500 else (rng.uniform(-14,227),rng.uniform(-95,214))
        if abs(x-river(z))<7.5 or abs(x-(105+3*sin(z*.058)))<.78:continue
        local=Geometry()
        grass(local,x,z,rng.uniform(.13,.39),rng,rng.random()<.19)
        if i%22==0:flowers(local,x,z,rng)
        merge(landscape,local,ground(x,z))
    for i in range(65):
        x,z=110+rng.uniform(-6,12),-10+rng.uniform(-11,20)
        if abs(x-river(z))<8:continue
        local=Geometry()
        for j in range(3):
            px,pz=x+rng.uniform(-.24,.24),z+rng.uniform(-.24,.24)
            h=rng.uniform(.36,.84)
            local.branch("GrassShade",(px,0,pz),(px+.1,h,pz),.012,.009,6)
            for k in range(5):
                local.shape("Alpine flower",(px+.10+.047*cos(k*2),h-.048*k,pz+.04*sin(k*2)),(.068,.047,.053),8,5)
        merge(landscape,local,ground(x,z))
    palette["Alpine flower"]=dict(rgb=(.49,.15,.53),roughness=.69,metallic=0,emissive=0)
    palette.update({name:dict(rgb=rgb,roughness=rough,metallic=0,emissive=emit)
        for name,rgb,rough,emit in [
        ("Canopy shade",(.042,.094,.027),.79,0),("Canopy green",(.086,.161,.038),.81,0),
        ("Canopy sun",(.169,.226,.069),.76,0)]})
    write_models(ASSETS/"Valley.mesh", {"ValleyProps":landscape}, palette)
    with (ASSETS/"Valley.colliders").open("w") as f:
        f.write("QXCOLL1\n")
        for item in blockers:f.write("0 E "+" ".join(f"{v:.5f}" for v in item)+"\n")


def write_models(path, models, palette):
    def get_chunks(parts):
        for mat,vertices,indices in parts:
            for start in range(0,len(indices),129999):
                page=indices[start:start+129999]
                unique=list(dict.fromkeys(page))
                remap={v:i for i,v in enumerate(unique)}
                yield mat,[x for v in unique for x in vertices[v*6:v*6+6]],[remap[v] for v in page]
    with path.open("wb") as f:
        f.write(b"QXDRIFT2")
        f.write(struct.pack("<I",len(models)))
        for name, model in models.items():
            write_name(f,name)
            chunks=list(get_chunks(model.release()))
            f.write(struct.pack("<I",len(chunks)))
            for mat,vertices,indices in chunks:
                m=palette[mat]
                write_name(f,mat)
                f.write(struct.pack("<6fII",*m["rgb"],m["roughness"],m["metallic"],m["emissive"],len(vertices)//6,len(indices)))
                f.write(np.asarray(vertices,dtype="<f4").tobytes())
                f.write(np.asarray(indices,dtype="<u4").tobytes())


def write_name(f,name):
    b=name.encode("ascii")
    f.write(struct.pack("<I",len(b)))
    f.write(b)

def merge(all,local,y):
    for key,vertices,faces in local.release():
        vertices[1::6]=[h+y for h in vertices[1::6]]
        points,indices=all.parts[key]
        offset=len(points)//6
        points.extend(vertices)
        indices.extend(i+offset for i in faces)

def textures():
    path=ASSETS/"SurfaceMaps.rgba"
    data=path.read_bytes()
    _,size,count,levels=struct.unpack_from("<8sIII",data)
    stride=sum(4*(size>>m)**2 for m in range(levels))
    for index,name in enumerate(("grass","stone","bark","needle","fabric","riverbank")):
        pixels=np.frombuffer(data,dtype=np.uint8,count=4*size**2,offset=20+stride*index).reshape(size,size,4).astype(np.float32)
        tone=np.clip(0.47+pixels[:,:,0]*(.55/255)+pixels[:,:,3]*(.22/255),.08,1)
        colors=np.stack((tone*1.05,tone,tone*.92),-1)
        Image.fromarray((colors*255).clip(0,255).astype(np.uint8)).save(ASSETS/f"{name}_color.png")
        u=(pixels[:,:,1]/255-.5)*1.65;v=(pixels[:,:,2]/255-.5)*1.65
        normals=np.stack((u*.5+.5,v*.5+.5,np.sqrt(np.maximum(.05,1-u*u-v*v))*.5+.5),-1)
        Image.fromarray((normals*255).clip(0,255).astype(np.uint8)).save(ASSETS/f"{name}_normal.png")
    z,x=np.indices((512,512))*np.pi*2/512
    a=.085*np.sin(15*x+6*z+.65*np.sin(3*z))+.057*np.cos(18*z-5*x)
    b=.09*np.cos(13*z+7*x)+.058*np.sin(23*x-11*z)
    normal=np.stack((.5+a,.5+b,.5+.5*np.sqrt(1-a*a-b*b)),-1)
    Image.fromarray((normal*255).astype(np.uint8)).save(ASSETS/"water_normal.png")

if __name__=="__main__":
    import sys
    if '--textures' in sys.argv:
        textures()
    forest()
