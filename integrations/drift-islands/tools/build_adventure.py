"""Build the adventure equipment, creatures and editable Blender action clips."""
from math import cos, pi, sin
from pathlib import Path
import sys

import bpy
from mathutils import Vector

sys.path.insert(0, str(Path(__file__).resolve().parent))
from build_woodland import ASSETS, Geometry, export, material, pack_texture
from build_castle import solid

blue = material("Adventure moonsteel", (.52,.77,.90), .28, .92)
gold = material("Adventure bronze", (.86,.51,.20), .29, .90)
wood = material("Adventure plum leather", (.19,.072,.093), .64)
dark = material("Adventure blue enamel", (.068,.19,.27), .42)
mint = material("Adventure tide light", (.19,.92,.78), .30, emission=.8)
ivory = material("Adventure bone", (.82,.75,.58), .61)
purple = material("Adventure mist", (.38,.23,.69), .37)
green = material("Adventure kelp", (.16,.65,.36), .39)
orange = material("Adventure crab shell", (.74,.24,.075), .55)
pearl = material("Adventure fish silver", (.46,.70,.82), .34)
amber = material("Adventure fish amber", (.93,.43,.15), .44)
lilac = material("Adventure fish lilac", (.53,.38,.78), .4)
black = material("Adventure eyes", (.023,.025,.046), .31)
med = material("Adventure healing glaze", (.20,.68,.40), .34, emission=.18)
fur = material("Meadow chestnut", (.35,.155,.072), .74)
deer_fur = material("Meadow russet", (.49,.24,.10), .77)
cream = material("Meadow cream", (.77,.62,.43), .77)
mane = material("Meadow dark mane", (.078,.041,.027), .8)
berry = material("Meadow berries", (.54,.073,.19), .43)
skiff_blue = material("Skiff painted hull", (.067,.32,.36), .54)
skiff_cream = material("Skiff seafoam trim", (.71,.78,.65), .62)
skiff_keel = material("Skiff keel", (.15,.075,.055), .77)
skiff_oak = [material(f"Skiff oak {i}", c, .68, texture=pack_texture("planks_spruce"))
             for i,c in enumerate(((.46,.25,.12),(.58,.32,.154),(.67,.38,.194)))]
skiff_cloth = material("Skiff canvas", (.74,.62,.41), .86, texture="fabric_color.png")


def tube(g, mat, a, b, r1, r2, sides=12):
    g.branch(mat,a,b,r1,r2,sides)


def ellipsoid(g, mat, center, radii, rings=9, sides=20):
    cx,cy,cz=center
    rx,ry,rz=radii
    points=[(cx,cy,cz-rz)]
    for i in range(1,rings):
        a=pi*i/rings
        for j in range(sides):
            b=2*pi*j/sides
            points.append((cx+rx*sin(a)*cos(b),cy+ry*sin(a)*sin(b),cz-rz*cos(a)))
    points.append((cx,cy,cz+rz))
    faces=[]
    for j in range(sides):
        k=(j+1)%sides
        faces.append((0,1+k,1+j))
        for i in range(rings-2):
            a=1+i*sides
            b=a+sides
            faces.append((a+j,a+k,b+k,b+j))
        a=1+(rings-2)*sides
        faces.append((a+j,a+k,len(points)-1))
    g.shape(mat,points,faces,True)


def sword():
    g=Geometry("Tideglass Sword")
    tube(g,wood,(0,0,-.26),(0,0,.13),.074,.065)
    for z in (-.23,-.15,-.07,.01,.075):
        ellipsoid(g,gold,(0,0,z),(.079,.073,.011),4,12)
    ellipsoid(g,gold,(0,0,-.275),(.097,.083,.067))
    solid(g,gold,[(-.30,.15),(-.24,.23),(-.09,.20),(0,.24),(.09,.20),(.24,.23),
                  (.30,.15),(.12,.11),(-.12,.11)],-.045,.046)
    sections=((.195,.109,.031),(.33,.157,.040),(.64,.132,.034),(1.36,.086,.027),(1.59,.002,.002))
    pts=[(x*width,y*depth,z) for z,width,depth in sections for x,y in ((-1,0),(0,-1),(1,0),(0,1))]
    faces=[(3,2,1,0), (16,17,18,19)]
    for j in range(4):
        for i in range(4):
            k=(i+1)%4
            a=j*4
            faces.append((a+i,a+k,a+4+k,a+4+i))
    g.shape(blue,pts,faces)
    ellipsoid(g,mint,(0,-.042,.275),(.054,.020,.073),8,16)
    return g.build()


def bow():
    g=Geometry("Moonvine Bow")
    ellipsoid(g,wood,(0,0,0),(.092,.081,.20))
    for sign in (-1,1):
        points=((.016,0,sign*.12),(.075,0,sign*.30),(.17,0,sign*.54),
                (.07,0,sign*.79),(-.21,0,sign*.98),(-.26,0,sign*1.09))
        for i,(a,b) in enumerate(zip(points,points[1:])):
            r=.079-i*.012
            direction=tuple((v-u) for u,v in zip(a,b))
            start=tuple(u-t*.052 for u,t in zip(a,direction))
            end=tuple(v+t*.042 for v,t in zip(b,direction))
            tube(g, gold if i%2==0 else dark,start,end,r,r-.011,10)
            ellipsoid(g,mint,(b[0],b[1]-.029,b[2]),(r*.72,r*.74,r*.79),5,10)
    return g.build()


def arc_gun():
    g=Geometry("Beacon Pulse Gun")
    solid(g,dark,[(-.21,.14),(-.30,-.23),(-.12,-.27),(.07,.035),(.64,.078),
                  (.70,.19),(.56,.34),(-.12,.32)],-.106,.106)
    ellipsoid(g,wood,(-.18,0,-.085),(.096,.117,.18))
    ellipsoid(g,blue,(.12,0,.21),(.32,.137,.14))
    for s in (-1,1):
        for x,z in ((-.02,.27),(.18,.29),(.36,.25)):
            ellipsoid(g,gold,(x,s*.118,z),(.118,.045,.048),7,16)
        tube(g,mint,(.21,s*.068,.232),(.86,s*.068,.188),.045,.045,10)
    ellipsoid(g,gold,(.61,0,.17),(.135,.155,.133))
    ellipsoid(g,mint,(.766,0,.19),(.19,.088,.076))
    return g.build()


def arrow():
    g=Geometry("Moonvine Arrow")
    tube(g,ivory,(-.33,0,0),(.29,0,0),.017,.017,8)
    tube(g,blue,(.27,0,0),(.41,0,0),.053,.002,6)
    for angle in (0,2*pi/3,4*pi/3):
        tip=(0,cos(angle)*.067,sin(angle)*.067)
        tube(g,mint,(-.29,tip[1],tip[2]),(-.15,0,0),.033,.016,6)
    return g.build()


def bowstring():
    g=Geometry("Moonvine String")
    tube(g,ivory,(0,0,0),(1,0,0),.010,.010,6)
    return g.build()


def fishing_rod():
    g=Geometry("Tidelight Fishing Rod")
    tube(g,wood,(-.19,0,-.055),(.26,0,.065),.047,.038)
    tube(g,gold,(.215,0,.050),(.47,0,.12),.044,.029)
    tube(g,dark,(.43,0,.111),(1.31,0,.335),.024,.006)
    ellipsoid(g,gold,(.06,0,-.085),(.104,.071,.078),9,18)
    return g.build()


def glow_ball():
    g=Geometry("Beacon Ray")
    ellipsoid(g,mint,(0,0,0),(.37,.11,.11),8,16)
    return g.build()


def potion():
    g=Geometry("Herbal Tonic")
    ellipsoid(g,med,(0,0,.25),(.17,.15,.25))
    tube(g,gold,(0,0,.42),(0,0,.558),.094,.08)
    tube(g,wood,(0,0,.53),(0,0,.615),.061,.059)
    g.box(ivory,(0,-.146,.26),(.17,.028,.103))
    return g.build()


def charge():
    g=Geometry("Tide Charge")
    tube(g,mint,(0,0,.018),(0,0,.33),.104,.13,8)
    tube(g,mint,(0,0,.323),(0,0,.49),.131,.008,8)
    return g.build()


def slime():
    g=Geometry("Mist Slime")
    ellipsoid(g,purple,(0,0,.445),(.72,.66,.48))
    for side in (-1,1):
        ellipsoid(g,black,(.632,side*.224,.62),(.070,.072,.10))
        ellipsoid(g,ivory,(.684,side*.231,.653),(.026,.034,.037))
        ellipsoid(g,mint,(.357,side*.487,.43),(.075,.095,.035))
    return g.build()


def crab():
    g=Geometry("Amber Crab")
    ellipsoid(g,orange,(0,0,.32),(.46,.58,.29))
    ellipsoid(g,gold,(-.13,0,.45),(.29,.43,.17))
    for s in (-1,1):
        tube(g,orange,(.28,s*.31,.43),(.45,s*.33,.63),.074,.052)
        ellipsoid(g,black,(.444,s*.33,.626),(.084,.074,.073))
        tube(g,orange,(.15,s*.37,.30),(.52,s*.64,.32),.113,.09)
        ellipsoid(g,orange,(.63,s*.69,.35),(.255,.17,.138))
        for off in (-.101,.102):
            tube(g,orange,(.71,s*.70+off*.49,.35),(.95,s*.69+off,.38),.093,.025,10)
        for x in (-.28,-.12,.04):
            tube(g,orange,(x,s*.43,.25),(x-.145,s*.81,.15),.066,.044,8)
            tube(g,orange,(x-.135,s*.789,.16),(x-.235,s*.93,.025),.049,.014,8)
    return g.build()


def fish(label, shell, fin, width, height):
    g=Geometry(label)
    ellipsoid(g,shell,(0,0,0),(.56,width,height))
    ellipsoid(g,fin,(-.05,0,height*.78),(.21,width*.34,height*.43),8,16)
    tube(g,fin,(-.44,0,0),(-.70,0,0),height*.43,height*.35,8)
    for sign in (-1,1):
        tube(g,fin,(-.637,sign*.015,sign*.017),(-.91,sign*.026,sign*height*1.13),height*.52,.019,8)
        ellipsoid(g,black,(.409,sign*width*.60,height*.24),(.059,.035,.055))
    return g.build()


def split_shape(g, points, faces, materials):
    by_material={}
    for face,mat in zip(faces,materials):
        by_material.setdefault(mat,[]).append(face)
    for mat,group in by_material.items():
        used=sorted({index for face in group for index in face})
        remap={old:new for new,old in enumerate(used)}
        g.shape(mat,[points[i] for i in used],[[remap[i] for i in face] for face in group])


def skiff():
    g=Geometry("Tidelight Skiff")
    sections=((.075,-3.48,.86),(.31,-3.12,.77),(.71,-2.56,.72),(1.16,-1.73,.66),
              (1.39,-.73,.64),(1.43,.29,.63),(1.33,1.29,.66),(1.09,2.23,.72),(.78,2.91,.78))
    outline=list(sections)+[(-x,y,z) for x,y,z in reversed(sections)]
    profiles=((.48,.73,-.54,0),(.75,.88,-.36,0),(.88,.95,-.13,0),
              (.95,.98,.11,0),(1,1,-.055,1),(1,1,0,1),(.916,.98,.012,1),
              (.82,.945,.34,0))
    vertices=[(x*sx,y*sy,z+h*sheer) for sx,sy,z,sheer in profiles for x,y,h in outline]
    n=len(outline)
    faces=[tuple(reversed(range(n)))]
    surfaces=[skiff_keel]
    rims=(skiff_keel,skiff_keel,skiff_blue,skiff_blue,skiff_cream,skiff_oak[2],skiff_oak[0])
    for layer,mat in enumerate(rims):
        for i in range(n):
            j=(i+1)%n
            a=layer*n
            b=a+n
            faces.append((a+i,a+j,b+j,b+i))
            surfaces.append(mat)
    faces.append(tuple(range((len(profiles)-1)*n,len(profiles)*n)))
    surfaces.append(skiff_oak[0])
    split_shape(g,vertices,faces,surfaces)
    for i,(half,y) in enumerate(((.42,-2.61),(.68,-2.21),(.91,-1.81),(1.03,-1.41),
                                  (1.08,-1.01),(1.11,-.61),(1.12,-.21),(1.12,.19),
                                  (1.08,.59),(1.05,.99),(.97,1.39),(.87,1.79),(.74,2.19),(.64,2.59))):
        g.box(skiff_oak[i%3],(0,y,.348),(2*half,.385,.062))
    for y,width in ((-1.51,1.98),(1.25,2.02)):
        g.box(skiff_oak[2],(0,y,.60),(width,.39,.092))
        for x in (-.71,.71):
            g.box(skiff_oak[0],(x,y,.462),(.14,.27,.237))
    # Short mast and folded canvas leave the casting side and the cockpit open.
    tube(g,skiff_oak[2],(0,-1.91,.37),(0,-1.91,3.05),.077,.047)
    tube(g,skiff_oak[1],(-.06,-1.94,2.69),(.87,-1.94,2.23),.045,.029)
    for i in range(3):
        x=.115+i*.20
        ellipsoid(g,skiff_cloth,(x,-1.94,2.66-x*.51),(.164,.096,.101),6,12)
    for side in (-1,1):
        for y in (-2.15,.93):
            x=side*(.59 if y<0 else 1.28)
            tube(g,gold,(x-.09,y,.69),(x+.09,y,.72),.037,.037,8)
            for off in (-.075,.075):
                tube(g,gold,(x+off,y,.555),(x+off,y,.733),.023,.026,8)
    tube(g,skiff_keel,(0,2.69,.48),(0,3.11,.78),.093,.087)
    tube(g,skiff_oak[2],(0,2.88,.69),(-.59,2.39,.82),.049,.042,10)
    g.box(skiff_keel,(0,2.89,-.13),(.125,.34,1.22))
    g.box(skiff_oak[0],(-.51,1.79,.575),(.68,.64,.41))
    for x in (-.74,-.28):
        g.box(skiff_oak[2],(x,1.80,.801),(.095,.644,.065))
    coil=[]
    coil_faces=[]
    for i in range(18):
        a=2*pi*i/18
        for j in range(8):
            b=pi*j/4
            rr=.042*cos(b)
            coil.append((.52+(.22+rr)*cos(a),-1.11+(.19+rr)*sin(a),.406+.042*sin(b)))
            k=(i+1)%18
            m=(j+1)%8
            coil_faces.append((i*8+j,k*8+j,k*8+m,i*8+m))
    g.shape(skiff_cloth,coil,coil_faces,True)
    tube(g,gold,(.28,-2.63,.374),(.28,-2.63,.77),.055,.052,10)
    ellipsoid(g,mint,(.28,-2.63,.86),(.102,.101,.143),8,16)
    ellipsoid(g,gold,(.28,-2.63,1.016),(.123,.121,.048),5,14)
    return g.build()


def moon_ray():
    g=Geometry("Moon Ray")
    ellipsoid(g,lilac,(0,0,.025),(.54,.366,.126),12,24)
    ellipsoid(g,pearl,(.21,0,-.047),(.32,.241,.076),10,20)
    for side in (-1,1):
        section=((.43,.16,.029),(-.06,.18,-.025),(-.52,.36,-.06),(-.48,.84,.015),
                 (-.30,1.06,.145),(.045,.74,.085),(.26,.39,.057))
        coords=[(x,side*y,z) for x,y,z in section]
        if side==1:
            coords.reverse()
        n=len(coords)
        points=[(x,y,z+gap) for gap in (-.037,.037) for x,y,z in coords]
        faces=[tuple(reversed(range(n))),tuple(range(n,2*n))]
        faces.extend((i,(i+1)%n,(i+1)%n+n,i+n) for i in range(n))
        g.shape(lilac,points,faces)
        ellipsoid(g,mint,(-.19,side*.56,.066),(.112,.083,.023),7,14)
        ellipsoid(g,black,(.342,side*.176,.097),(.047,.04,.028),8,16)
    tube(g,lilac,(-.41,0,-.022),(-.80,0,-.047),.044,.023,12)
    tube(g,mint,(-.78,0,-.045),(-1.10,0,-.003),.023,.007,10)
    return g.build()


def meadow_animal(horse):
    name="Meadow Horse" if horse else "Russet Deer"
    g=Geometry(name)
    body,accent=(fur,mane) if horse else (deer_fur,cream)
    scale=1 if horse else .81
    ellipsoid(g,body,(-.12,0,1.15*scale),(.81*scale,.355*scale,.437*scale),12,24)
    ellipsoid(g,body,(.43*scale,0,1.19*scale),(.39*scale,.31*scale,.46*scale))
    tube(g,body,(.387*scale,0,1.266*scale),(.73*scale,0,1.90*scale),.282*scale,.172*scale,16)
    ellipsoid(g,body,(.80*scale,0,1.91*scale),(.290*scale,.19*scale,.189*scale))
    ellipsoid(g,accent,(1.025*scale,0,1.82*scale),(.207*scale,.152*scale,.117*scale))
    for side in (-1,1):
        s=side*scale
        ellipsoid(g,black,(.885*scale,s*.160,1.965*scale),(.052*scale,.035*scale,.048*scale),7,16)
        ellipsoid(g,cream,(.902*scale,s*.183,1.985*scale),(.019*scale,.014*scale,.017*scale),6,12)
        tube(g,body,(.70*scale,s*.119,2.015*scale),(.636*scale,s*.253,2.28*scale),
             .079*scale,.017*scale,12)
        if horse:
            tube(g,wood,(.944,s*.145,1.82),(1.084,s*.122,1.91),.022,.022,8)
        else:
            root=(.68,s*.12,1.99*scale)
            middle=(.58,s*.243,2.41*scale)
            tube(g,ivory,root,middle,.044,.033,10)
            tube(g,ivory,(.595,s*.233,2.37*scale),(.42,s*.342,2.76*scale),.039,.009,10)
            tube(g,ivory,(.611,s*.213,2.31*scale),(.81,s*.349,2.57*scale),.031,.008,10)
            for x,z in ((-.59,1.29),(-.34,1.39),(-.21,1.48),(-.53,1.44),(-.70,1.35)):
                ellipsoid(g,cream,(x*scale,s*.252,z*scale),(.043,.032,.022),5,12)
    if horse:
        for a,b,r in (((.71,0,2.064),(.52,0,1.69),.134),((.54,0,1.75),(.27,0,1.48),.156)):
            tube(g,mane,a,b,r,r*.67,12)
        tube(g,mane,(-.82,0,1.22),(-1.14,0,.63),.112,.082,14)
        tube(g,mane,(-1.13,.004,.71),(-1.24,.15,.39),.094,.036,12)
        ellipsoid(g,wood,(-.14,0,1.531),(.46,.34,.09),8,20)
        for side in (-1,1):
            ellipsoid(g,dark,(-.12,side*.249,1.427),(.40,.116,.152),8,18)
    else:
        tube(g,cream,(-.75*scale,0,1.28*scale),(-1.0*scale,0,1.36*scale),.105,.028,12)
    return g.build()


def meadow_leg(horse):
    g=Geometry("Horse Leg" if horse else "Deer Leg")
    size=1 if horse else .81
    material=fur if horse else deer_fur
    tube(g,material,(0,0,.086*size),(.06*size,0,-.50*size),.145*size,.078*size,12)
    tube(g,material,(.055*size,.005,-.464*size),(-.024*size,0,-.96*size),.086*size,.054*size,12)
    ellipsoid(g,mane,(.009*size,0,-.955*size),(.122*size,.086*size,.069*size),7,16)
    return g.build()


def berries():
    g=Geometry("Trail Berries")
    for x,y,z in ((-.12,0,.15),(.10,0,.185),(0,-.13,.25),(.04,.082,.275)):
        ellipsoid(g,berry,(x,y,z),(.125,.109,.123),8,16)
    tube(g,green,(0,.023,.325),(-.105,.015,.492),.043,.019,8)
    ellipsoid(g,green,(-.10,.018,.436),(.109,.084,.024),7,16)
    return g.build()


def trail_bell():
    g=Geometry("Trail Bell")
    tube(g,gold,(0,0,.08),(0,0,.375),.14,.065,14)
    ellipsoid(g,wood,(0,0,.400),(.093,.082,.061),7,14)
    ellipsoid(g,gold,(0,0,.051),(.073,.068,.061),7,14)
    return g.build()


def hoofprints():
    g=Geometry("Deer Tracks")
    clay=material("Meadow track soil",(.32,.225,.128),.89)
    outline=[(.61*cos(i*pi/12),.105+.34*sin(i*pi/12)) for i in range(24)]
    points=[(x,y,z) for z in (-.052,.003) for x,y in outline]
    faces=[tuple(reversed(range(24))),tuple(range(24,48))]
    faces.extend((i,(i+1)%24,24+(i+1)%24,24+i) for i in range(24))
    g.shape(clay,points,faces)
    for i in range(3):
        for sign in (-1,1):
            ellipsoid(g,skiff_keel,((i-1)*.38+.07*sign,(i%2)*.29,.014),(.052,.105,.023),6,12)
    return g.build()


# Poses are expressed in the character's local forward, up and right axes.
# Each clip records its gameplay event at a keyed timeline frame.
clips=(
    ("Sword_Swing", "Tideglass Sword", 8, (
        (1,.33,.57,.71,-.12,0,.20),(5,-.04,.82,.76,-1.01,-.39,.47),
        (8,.66,.89,.43,.05,-.18,-.30),(12,.46,.59,-.35,1.03,.29,-.73),
        (19,.33,.57,.71,-.12,0,.20))),
    ("Bow_Draw_Release", "Moonvine Bow", 13, (
        (1,.39,.63,.69,0,-.11,.27),(6,.50,.81,.53,-.07,-.065,.10),
        (11,.66,.83,.47,0,0,.015),(13,.67,.85,.46,.02,-.06,-.05),
        (17,.58,.79,.50,0,.025,.17),(24,.39,.63,.69,0,-.11,.27))),
    ("Pulse_Fire", "Beacon Pulse Gun", 5, (
        (1,.38,.56,.69,0,0,.03),(4,.63,.78,.56,0,-.04,0),
        (5,.61,.82,.56,0,-.24,.045),(7,.34,.86,.56,-.09,-.48,.14),
        (12,.53,.75,.61,0,-.13,.03),(19,.38,.56,.69,0,0,.03))),
)


def main():
    models=[sword(),bow(),arc_gun(),arrow(),glow_ball(),potion(),charge(),slime(),crab(),
            fish("Silverfin",pearl,blue,.15,.22),fish("Amber Snapper",amber,gold,.19,.28),
            moon_ray(),bowstring(),fishing_rod(),berries(),trail_bell(),hoofprints(),skiff(),
            meadow_animal(False),meadow_leg(False),meadow_animal(True),meadow_leg(True)]
    export(models, ASSETS/"Adventure.mesh")
    scene=bpy.context.scene
    scene.unit_settings.system="METRIC"
    scene.render.fps=30
    scene.frame_end=24
    presentation=bpy.data.collections.new("Adventure equipment and wildlife")
    scene.collection.children.link(presentation)
    motions=ASSETS/"Adventure.motion"
    with motions.open("w",encoding="ascii") as out:
        out.write("DRIFTMOTION1\n")
        for idx,(label,group,event,keys) in enumerate(clips):
            pose=bpy.data.objects.new(label,None)
            pose.empty_display_size=.18
            pose.instance_type="COLLECTION"
            pose.instance_collection=bpy.data.collections[group]
            presentation.objects.link(pose)
            for frame,x,y,z,yaw,pitch,roll in keys:
                pose.location=(x+idx*3,-z,y)
                pose.rotation_euler=(roll,pitch,yaw)
                for channel in ("location","rotation_euler"):
                    pose.keyframe_insert(channel,frame=frame,group="Equipped item")
            pose.animation_data.action.name=label
            slot=pose.animation_data.action_slot
            channelbag=pose.animation_data.action.layers[0].strips[0].channelbag(slot)
            for curve in channelbag.fcurves:
                for key in curve.keyframe_points:
                    key.interpolation="LINEAR"
            out.write(f"{(keys[-1][0]-1)/30:.6f} {(event-1)/30:.6f} {keys[-1][0]}\n")
            for frame in range(1,keys[-1][0]+1):
                scene.frame_set(frame)
                x,depth,y=pose.location
                roll,pitch,yaw=pose.rotation_euler
                values=(x-idx*3,y,-depth,yaw,pitch,roll)
                out.write(" ".join(f"{value:.6f}" for value in values)+"\n")
            scene.timeline_markers.new(label,frame=event)
    for idx,group in enumerate(models[3:]):
        obj=bpy.data.objects.new(group.name,None)
        obj.instance_type="COLLECTION"
        obj.instance_collection=group
        obj.location=(idx%5*2.1,2.2+idx//5*2.2,.30)
        if group.name=="Tidelight Skiff":
            obj.location=(10.1,4.2,.54)
        if group.name in ("Meadow Horse","Russet Deer"):
            obj.location=(idx%5*2.1,12.2,.30)
            limb=bpy.data.collections["Horse Leg" if group.name=="Meadow Horse" else "Deer Leg"]
            scale=1 if group.name=="Meadow Horse" else .81
            for x in (-.57,.41):
                for side in (-1,1):
                    leg=bpy.data.objects.new(group.name+" Preview Leg",None)
                    leg.instance_type="COLLECTION"
                    leg.instance_collection=limb
                    leg.location=obj.location+Vector((x*scale,side*.24*scale,1.01*scale))
                    presentation.objects.link(leg)
        presentation.objects.link(obj)
    for group in models:
        for ob in group.objects:
            ob.name=group.name+" - "+ob.data.materials[0].name
    scene.frame_set(1)
    bpy.context.preferences.filepaths.save_version=0
    bpy.ops.wm.save_as_mainfile(filepath=str(ASSETS/"AdventureEquipment.blend"))
    print("Adventure mesh groups:",len(models)," actions:",len(clips))


if __name__=="__main__":
    main()
