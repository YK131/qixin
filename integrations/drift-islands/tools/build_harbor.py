"""Build original harbor props in the game's QXDRIFT2 format."""
from array import array
from math import cos, hypot, pi, sin, sqrt, tau
from pathlib import Path
from random import Random
from struct import pack
import zlib

from build_expedition import box, MATERIALS as EXPEDITION
from refine_models import Geometry, make_pine, NEW_MATERIALS


MATERIALS = {
    **EXPEDITION,
    **NEW_MATERIALS,
    "Harbor limestone": ((.63, .63, .57), .88, 0, 0),
    "Harbor plaster": ((.82, .79, .68), .91, 0, 0),
    "Harbor roof": ((.46, .26, .16), .84, 0, 0),
    "Harbor iron": ((.44, .52, .57), .22, .86, 0),
    "Harbor glass": ((.64, .74, .78), .15, .24, 0),
    "Harbor windows": ((.88, .58, .24), .31, .03, 0),
    "Harbor lens": ((.96, .78, .49), .13, .25, 0),
    "Harbor dark hull": ((.27, .25, .22), .73, 0, 0),
    "Harbor sails": ((.84, .79, .63), .88, 0, 0),
    "Harbor red": ((.45, .074, .048), .65, .19, 0),
    "Harbor paving": ((.60, .61, .57), .30, .06, 0),
}


def tower():
    mesh=Geometry()
    for a,b,lo,hi,material in ((0,.48,3.05,3.02,"Harbor limestone"),
        (.48,4.6,2.45,2.26,"Harbor limestone"),(4.6,6.7,2.26,2.10,"Harbor red"),
        (6.7,11.5,2.10,1.78,"Harbor limestone"),(11.5,13.1,1.78,1.68,"Harbor red"),
        (13.1,13.65,1.68,2.15,"Harbor iron"),(13.65,16.0,1.4,1.4,"Harbor glass"),
        (16.0,16.3,1.71,1.69,"Harbor iron"),(16.3,17.8,1.72,.12,"Harbor red")):
        mesh.branch(material,(0,a,0),(0,b,0),lo,hi,34)
    mesh.shape("Harbor lens",(0,14.8,0),(1.44,.64,1.44),24,12)
    for index in range(12):
        angle=index*tau/12
        x,z=cos(angle)*1.47,sin(angle)*1.47
        mesh.branch("Harbor iron",(x,13.64,z),(x,16.04,z),.064,.058,8)
    box(mesh,"Expedition wood",0,1.17,2.41,.92,2.27,.20)
    for height in (4.1,8.0,10.7):
        box(mesh,"Harbor windows",0,height,2.01-(height-4.1)*.056,.41,.69,.17)
    return mesh


def cottage(tall=False):
    mesh=Geometry()
    h=5.25 if tall else 3.55
    box(mesh,"Harbor limestone",0,.42,0,7.8,.84,6.4)
    box(mesh,"Harbor plaster",0,(h+.74)/2,0,7.4,h-.74,6)
    for side in (-1,1):
        x=4.15*side
        mesh.add("Harbor roof",[(0,h+2.04,-3.53),(0,h+2.04,3.53),
                                (x,h-.04,3.53),(x,h-.04,-3.53)],[0,1,2,0,2,3])
        mesh.add("Harbor plaster",[(0,h+2,side*2.99),(-3.69,h,side*2.99),
                                   (3.69,h,side*2.99)],[0,1,2])
        for i in range(18):
            z=(i-8.5)*.404
            mesh.branch("Harbor roof",(0,h+2.07,z),(x,h-.012,z),.048,.047,6)
        for y in ([2.08,4.22] if tall else [2.08]):
            for window_x in (-2.28,2.28):
                box(mesh,"Expedition wood",window_x,y,side*3.015,1.35,1.35,.13)
                box(mesh,"Harbor windows",window_x,y,side*3.10,1.03,1.02,.13)
                box(mesh,"Expedition wood",window_x,y,side*3.18,.10,1.04,.09)
                box(mesh,"Expedition wood",window_x,y,side*3.18,1.03,.10,.09)
    box(mesh,"Expedition wood",0,1.33,-3.03,1.34,2.17,.15)
    box(mesh,"Harbor iron",.42,1.19,-3.17,.11,.12,.10)
    box(mesh,"Harbor limestone",2.14,h+1.67,.92,.66,1.76,.65)
    return mesh


def pier():
    mesh=Geometry()
    for i in range(18):
        z=(i-8.5)*.36
        box(mesh,"Expedition wood",0,.045,z,4.85,.21,.347)
    for x in (-2.02,2.02):
        for z in (-2.63,2.63):
            box(mesh,"Expedition wood",x,-1.75,z,.29,4.63,.29)
            box(mesh,"Harbor iron",x,.56,z,.34,.17,.35)
        box(mesh,"Expedition wood",x,-.27,0,.19,.30,6.57)
    return mesh


def boat():
    mesh=Geometry()
    rows=[]
    for i in range(29):
        t=i/28
        z=-6.0+12.5*t
        span=(.19+sin(pi*t)**.68)*2.05*(1.1-.20*t)
        sheer=.44+1.13*(abs(t-.47)*2)**2
        rows.append([(span*cos(a),sheer-1.61*sin(a),z)
                     for a in [pi*j/24 for j in range(25)]])
        for sign in (-1,1):
            if i>0:
                old=rows[-2][0 if sign>0 else -1]
                pos=rows[-1][0 if sign>0 else -1]
                mesh.branch("Harbor iron",old,pos,.061,.061,6)
    # This open cross-section has a separate deck, so join only adjacent hull edges.
    points=[p for row in rows for p in row]
    indices=[]
    for i in range(28):
        for j in range(24):
            a=i*25+j
            indices.extend((a,a+25,a+1,a+1,a+25,a+26))
        left=i*25
        right=left+24
        mesh.add("Expedition wood",[points[left],points[right],points[right+25],points[left+25]],
                 [0,1,2,0,2,3])
    mesh.add("Harbor dark hull",points,indices)
    for z,height in ((-1.5,8.45),(2.32,7.35)):
        mesh.branch("Expedition wood",(0,.2,z),(0,height,z),.13,.067,12)
        widths=(2.18,1.78)
        for level,half in enumerate(widths):
            top=height-.25-2.65*level
            span=half*2
            mesh.branch("Expedition wood",(-half,top,z),(half,top,z),.061,.061,8)
            vertices=[]; faces=[]
            for r in range(9):
                for c in range(15):
                    u=c/14
                    v=r/8
                    vertices.append(((u-.5)*span*(1+.13*v),top-2.2*v+.16*sin(u*pi)*v,
                                     z+.84*sin(pi*v)*sin(pi*u)+.13*v))
                    if r<8 and c<14:
                        a=r*15+c
                        faces.extend((a,a+1,a+15,a+1,a+16,a+15))
            mesh.add("Harbor sails",vertices,faces)
        for side in (-1,1):
            mesh.branch("Harbor iron",(side*1.58,1.21,z-.24),(0,height-.61,z),.017,.018,5)
    return mesh


def buoy():
    mesh=Geometry()
    mesh.shape("Harbor red",(0,.03,0),(.49,.37,.49),20,9)
    mesh.branch("Harbor iron",(0,.20,0),(0,1.23,0),.10,.055,10)
    mesh.shape("Harbor lens",(0,1.21,0),(.19,.17,.19),12,7)
    return mesh


def cargo():
    mesh=Geometry()
    rng=Random(284)
    for x,z in ((-.68,.43),(.63,.39),(.07,-.57)):
        h=rng.uniform(.57,1.06)
        mesh.branch("Expedition wood",(x,0,z),(x,h,z),.30,.29,15)
        for y in (h*.24,h*.79):
            mesh.branch("Harbor iron",(x,y,z),(x,y+.062,z),.318,.318,15)
    return mesh


def write_water_normals(path):
    """Add directional, periodically tiling wave slopes at several scales."""
    waves=((1,3,.082),(4,-1,.063),(3,7,.061),(8,4,.052),(-4,9,.046),
           (11,7,.034),(5,-14,.030),(-17,9,.027),(21,13,.020),(29,-19,.015))
    rng=Random(1503)
    size=512
    # Precompute each phase as a sum of independent horizontal and vertical rotations.
    components=[]
    for kx,ky,amp in waves:
        phase=rng.uniform(0,tau)
        turn_x=[(cos(tau*kx*x/size),sin(tau*kx*x/size)) for x in range(size)]
        turn_y=[(cos(tau*ky*y/size+phase),sin(tau*ky*y/size+phase)) for y in range(size)]
        length=hypot(kx,ky)
        components.append((turn_x,turn_y,amp*kx/length,amp*ky/length))
    data=bytearray()
    for y in range(size):
        data.append(0)
        for x in range(size):
            dx=dy=0
            for horizontal,vertical,slope_x,slope_y in components:
                cx,sx=horizontal[x]
                cy,sy=vertical[y]
                slope=cx*cy-sx*sy
                dx+=slope*slope_x
                dy+=slope*slope_y
            scale=127.5/sqrt(1+dx*dx+dy*dy)
            data.extend((round(127.5-dx*scale),round(127.5-dy*scale),round(127.5+scale)))
    def chunk(tag,body):
        return pack(">I",len(body))+tag+body+pack(">I",zlib.crc32(tag+body))
    path.write_bytes(b"\x89PNG\r\n\x1a\n"+
        chunk(b"IHDR",pack(">IIBBBBB",size,size,8,2,0,0,0))+
        chunk(b"IDAT",zlib.compress(data,8))+chunk(b"IEND",b""))


def main():
    tree=Geometry()
    make_pine(tree,0,0,10.9,Random(871))
    rock=Geometry()
    rock.shape("Harbor limestone",(0,.24,0),(1.7,1.07,1.31),20,11,.23,.47,.18)
    panel=Geometry()
    box(panel,"Harbor paving",0,.07,0,10,.16,6)
    for x in (-3.2,0,3.2):
        box(panel,"Harbor iron",x,.34,-2.30,.36,.51,.35)
    models={"Lighthouse":tower(),"Harbor cottage":cottage(),"Harbor inn":cottage(True),
            "Harbor pier":pier(),"Harbor sailing boat":boat(),"Harbor buoy":buoy(),
            "Harbor cargo":cargo(),"Harbor pine":tree,"Harbor boulder":rock,"Harbor quay":panel}
    path=Path(__file__).resolve().parents[1]/"Assets"/"Harbor.mesh"
    with path.open("wb") as output:
        def name(value):
            raw=value.encode("ascii")
            output.write(pack("<I",len(raw))+raw)
        output.write(b"QXDRIFT2"+pack("<I",len(models)))
        for label,model in models.items():
            name(label)
            output.write(pack("<I",len(model.parts)))
            for material,vertices,indices in model.release():
                name(material)
                rgb,roughness,metal,emission=MATERIALS[material]
                output.write(pack("<6fII",*rgb,roughness,metal,emission,len(vertices)//6,len(indices)))
                array("f",vertices).tofile(output)
                array("I",indices).tofile(output)
    write_water_normals(path.with_name("harbor_water_normal.png"))


if __name__=="__main__":
    main()
