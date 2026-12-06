"""Build the reusable expedition props in the game's mesh format."""
from array import array
from math import cos, exp, sin, tau
from pathlib import Path
from random import Random
from struct import pack
import wave

from refine_models import Geometry


MATERIALS = {
    "Expedition wood": ((.47, .37, .27), .87, 0, 0),
    "Expedition stone": ((.45, .46, .44), .91, 0, 0),
    "Expedition roof": ((.12, .25, .21), .87, 0, 0),
    "Expedition soil": ((.63, .56, .45), .96, 0, 0),
    "Expedition gold": ((.62, .38, .12), .38, .54, 0),
    "Expedition cloth": ((.16, .31, .43), .89, 0, 0),
    "Expedition portal": ((.16, .61, .86), .28, .17, .68),
    "Expedition ring": ((.24, .71, .81), .38, .24, .9),
    "Expedition stem": ((.16, .32, .06), .89, 0, 0),
    "Expedition amber": ((.94, .48, .09), .62, 0, .15),
    "Expedition violet": ((.53, .16, .73), .64, 0, .15),
    "Expedition ivory": ((.86, .87, .65), .63, 0, .15),
    "Expedition lantern glass": ((.89, .57, .22), .32, 0, 2.7),
}


def box(mesh, material, x, y, z, width, height, depth):
    a, b, c = width / 2, height / 2, depth / 2
    vertices = [(x + i*a, y + j*b, z + k*c)
                for k in (-1, 1) for j in (-1, 1) for i in (-1, 1)]
    for corners in ((0, 2, 3, 1), (4, 5, 7, 6), (0, 4, 6, 2),
                    (1, 3, 7, 5), (0, 1, 5, 4), (2, 6, 7, 3)):
        mesh.add(material, [vertices[i] for i in corners], [0, 1, 2, 0, 2, 3])


def shelter():
    mesh = Geometry()
    wood = "Expedition wood"
    for x in (-2.1, 2.1):
        for z in (-1.55, 1.55):
            box(mesh, wood, x, 1.30, z, .2, 2.6, .2)
    for i in range(13):
        z = (i - 6) * .30
        box(mesh, wood, 0, .05, z, 4.75, .24, .28)
    for x in (-1.32, 1.32):
        box(mesh, wood, x, .50, -.88, 1.35, .15, .34)
    for side in (-1, 1):
        vertices = [(0, 3.24, -2.08), (0, 3.24, 2.08),
                    (side*2.63, 2.31, 2.08), (side*2.63, 2.31, -2.08)]
        indices = [0, 2, 1, 0, 3, 2] if side > 0 else [0, 1, 2, 0, 2, 3]
        mesh.add("Expedition roof", vertices, indices)
        for j in range(15):
            z = (j-7)*.27
            mesh.branch(wood, (0,3.25,z), (side*2.65,2.32,z), .028,.025,6)
    return mesh


def planter():
    mesh = Geometry()
    box(mesh, "Expedition soil", 0, .28, 0, 1.65, .31, .94)
    for side in (-1, 1):
        box(mesh, "Expedition wood", 0, .27, side*.5, 1.86, .50, .13)
        box(mesh, "Expedition wood", side*.86, .27, 0, .13, .50, 1)
    return mesh


def plant(color, with_pedestal=False):
    mesh = Geometry()
    if with_pedestal:
        mesh.shape("Expedition stone", (0,.12,0), (.39,.24,.39), 11, 5)
    for i, (x,z) in enumerate(((-.27,.06),(.18,.13),(.03,-.22))):
        y=.67+.13*i
        mesh.branch("Expedition stem",(x,.08,z),(x+.10,y,z),.027,.018,7)
        for j in range(5):
            angle=j*tau/5
            mesh.shape(color,(x+.10+.10*cos(angle),y,z+.10*sin(angle)),(.071,.059,.071),9,5)
        mesh.shape("Expedition gold",(x+.10,y+.05,z),(.067,.07,.067),10,6)
    return mesh


def altar():
    mesh = Geometry()
    for i, (width, depth) in enumerate(((3.7,2.7),(2.9,2.0),(2.1,1.3))):
        box(mesh, "Expedition stone", 0, .13+i*.25,0,width,.26,depth)
    box(mesh, "Expedition soil", 0, .65, 0, 1.85, .18, 1.12)
    mesh.branch("Expedition gold", (0,.76,0), (0,1.91,0), .16,.045,9)
    return mesh


def chime(number):
    mesh = Geometry()
    box(mesh,"Expedition stone",0,.17,0,1.2,.36,.94)
    for side in (-1,1):
        box(mesh,"Expedition stone",side*.48,1.20,0,.25,2.35,.33)
    box(mesh,"Expedition stone",0,2.43,0,1.44,.29,.47)
    mesh.branch("Expedition gold",(0,1.36,0),(0,2.30,0),.22,.10,16)
    mesh.shape("Expedition gold",(0,1.31,0),(.10,.09,.10),10,6)
    for i in range(number):
        x=(i-(number-1)/2)*.19
        box(mesh,"Expedition gold",x,.68,-.18,.075,.38,.055)
    return mesh


def portal():
    mesh = Geometry()
    for side in (-1,1):
        for i in range(4):
            box(mesh,"Expedition stone",side*.99,i*.58+.31,0,.49,.55,.63)
    box(mesh,"Expedition stone",0,2.48,0,2.65,.45,.79)
    mesh.shape("Expedition portal",(0,2.55,-.43),(.263,.23,.11),14,8)
    return mesh


def pad():
    mesh = Geometry()
    for i in range(11):
        box(mesh, "Expedition wood", 0, .045, (i-5)*.37, 4.6, .18, .348)
    for x in (-1.93,1.93):
        box(mesh, "Expedition cloth", x, .15, 0, .19, .025, 3.9)
    return mesh


def marker():
    mesh = Geometry()
    box(mesh,"Expedition wood",0,.83,0,.16,1.72,.16)
    box(mesh,"Expedition cloth",0,1.61,0,.88,.31,.15)
    mesh.shape("Expedition gold",(0,1.61,-.095),(.114,.114,.05),9,6)
    return mesh


def lantern():
    mesh = Geometry()
    box(mesh,"Expedition stone",0,.12,0,.35,.26,.35)
    box(mesh,"Expedition wood",0,.88,0,.12,1.55,.12)
    box(mesh,"Expedition gold",0,1.57,0,.31,.12,.31)
    box(mesh,"Expedition lantern glass",0,1.75,0,.21,.29,.21)
    box(mesh,"Expedition gold",0,1.93,0,.34,.11,.34)
    return mesh


def island():
    mesh = Geometry()
    rng = Random(713)
    outline = [1+rng.uniform(-.10,.10) for _ in range(48)]
    rings=[]
    for level, radius in ((0,6.3),(-.34,6.45),(-2.4,5.35),(-5.3,3.5),(-7.7,.88),(-8.1,.05)):
        rings.append([(radius*outline[i]*cos(i*tau/48), level,
                       radius*outline[i]*sin(i*tau/48)) for i in range(48)])
    mesh.strip("Expedition stone", rings)
    mesh.add("Moss", [(0,0,0)]+rings[0],
             [i for index in range(48) for i in (0,index+1,(index+1)%48+1)])
    return mesh


def ring():
    mesh = Geometry()
    rings = []
    for i in range(68):
        a=i*tau/68
        rings.append([((1+.031*cos(b*tau/8))*cos(a),(1+.031*cos(b*tau/8))*sin(a),.031*sin(b*tau/8))
                      for b in range(8)])
    mesh.strip("Expedition ring",rings+[rings[0]])
    return mesh


def main():
    models = {
        "Valley shelter": shelter(), "Garden planter": planter(), "Clue altar": altar(),
        "Chime I": chime(1), "Chime II": chime(2), "Chime III": chime(3),
        "Hidden portal": portal(), "Hidden island": island(), "Glide pad": pad(),
        "Trail marker": marker(), "Trail lantern": lantern(), "Glide ring": ring(),
    }
    for i,color in enumerate(("Expedition amber","Expedition violet","Expedition ivory")):
        models[f"Seed {i}"]=plant(color,True)
        models[f"Flower {i}"]=plant(color)
    target=Path(__file__).resolve().parents[1]/"Assets"/"Expedition.mesh"
    with target.open("wb") as output:
        def name(value):
            label=value.encode("ascii")
            output.write(pack("<I",len(label))+label)
        output.write(b"QXDRIFT2"+pack("<I",len(models)))
        for label,mesh in models.items():
            name(label)
            output.write(pack("<I",len(mesh.parts)))
            for material,vertices,indices in mesh.release():
                name(material)
                rgb,roughness,metalness,emission=MATERIALS.get(material,((.18,.27,.11),.94,0,0))
                output.write(pack("<6fII",*rgb,roughness,metalness,emission,len(vertices)//6,len(indices)))
                array("f",vertices).tofile(output)
                array("I",indices).tofile(output)
    rate=24000
    for index,frequency in enumerate((294,392,494),1):
        samples=array("h")
        for frame in range(rate):
            t=frame/rate
            attack=min(1,t/.006)
            tone=sin(tau*frequency*t)+.42*sin(tau*frequency*2.37*t)*exp(-3*t)
            samples.append(int(10000*attack*exp(-4.6*t)*tone))
        with wave.open(str(target.with_name(f"Chime{index}.wav")),"wb") as output:
            output.setparams((1,2,rate,len(samples),"NONE","not compressed"))
            output.writeframes(samples.tobytes())


if __name__=="__main__":
    main()
