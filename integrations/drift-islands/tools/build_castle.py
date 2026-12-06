"""Author the Crownwatch castle assets in Blender and export them to the game."""
from array import array
from math import cos, exp, pi, sin, sqrt, tau
from pathlib import Path
from random import Random
import sys
import wave

import bpy
from mathutils import Vector

sys.path.insert(0, str(Path(__file__).resolve().parent))
from build_woodland import ASSETS, Geometry, export, material, pack_texture

rng = Random(214)
stone = [material(f"Castle limestone {i}", rgb, .81, texture=pack_texture("stone_andesite"))
         for i, rgb in enumerate(((.71,.69,.62),(.59,.58,.53),(.65,.63,.57),(.78,.75,.66)))]
trim = material("Castle carved limestone", (.75,.74,.66), .78, texture=pack_texture("sandstone_normal"))
mortar = material("Castle mortar", (.53,.51,.46), .95, texture=pack_texture("stone_andesite"))
slate = material("Castle slate", (.29,.35,.38), .68, texture=pack_texture("stone_andesite"))
wood = material("Castle oak", (.47,.31,.19), .60, texture=pack_texture("planks_spruce"))
steel = material("Castle forged steel", (.34,.40,.47), .26,.88, texture=pack_texture("iron_block"))
gold = material("Castle bronze", (.82,.51,.22), .23,.9)
marble = material("Castle polished marble", (.66,.69,.71), .27, texture=pack_texture("concrete_white"))
cloth = [material("Castle cloth "+name, rgb, .86, texture="fabric_color.png")
         for name,rgb in (("wine",(.57,.13,.14)),("navy",(.13,.25,.41)))]
colors = ((.22,.67,1.),(1.,.61,.21),(.68,.40,1.))
glass = [material(f"Castle stained glass {i}", rgb, .18) for i, rgb in enumerate(colors)]
glow = [material(f"Castle lantern glass {i}", rgb, .30, emission=1.6) for i, rgb in enumerate(colors)]
for name in glass:
    bpy.data.materials[name].node_tree.nodes["Principled BSDF"].inputs["Transmission Weight"].default_value = .65
backlit = [material(f"Castle backlit glass {i}", rgb, .35, emission=.4) for i,rgb in enumerate(colors)]
nave_glass = [material(f"Castle mosaic {i}", rgb, .34, emission=.65) for i,rgb in enumerate((
    (.25,.49,.66),(.55,.29,.43),(.68,.42,.20),(.34,.51,.36),(.49,.32,.58),(.77,.64,.37)))]
lead = material("Castle lead came", (.18,.14,.12), .54,.50)
wax = material("Castle beeswax", (.71,.54,.31), .78)
flame = material("Castle candle flame", (1.,.56,.22), .46, emission=2.75)
floor_inlay = material("Castle dark marble", (.24,.18,.15), .42, texture=pack_texture("stone_andesite"))
runner = material("Castle cloth nave runner", (.28,.095,.087), .85, texture="fabric_color.png")


def box(g, m, x, d, y, w, l, h, angle=0, slope=0):
    g.box(m, (x,-d,y), (w,l,h), angle=-angle, slope=slope)


def beam(g, m, a, b, r1, r2, sides=8):
    g.branch(m,(a[0],-a[1],a[2]),(b[0],-b[1],b[2]),r1,r2,sides)


def solid(g, m, outline, first, last):
    """Extrude an outline in the x/height plane along the castle's depth."""
    outline=list(outline)
    area=sum(a[0]*b[1]-b[0]*a[1] for a,b in zip(outline,outline[1:]+outline[:1]))
    if area<0:
        outline.reverse()
    vertices = [(x,-d,y) for d in (first,last) for x,y in outline]
    n = len(outline)
    faces = [tuple(reversed(range(n))), tuple(range(n,2*n))]
    faces.extend((i,(i+1)%n,(i+1)%n+n,i+n) for i in range(n))
    g.shape(m, vertices, faces)


def arch_curve(center, half, spring, rise, segments=16):
    shift = .55
    scale = sqrt((1+shift)**2-shift**2)
    for i in range(segments+1):
        u = 2*i/segments-1
        yield center+half*u, spring+rise*sqrt(max(0,(1+shift)**2-(abs(u)+shift)**2))/scale


def arch(g, x, d, base, half, spring, rise, thickness, depth):
    inside = list(arch_curve(x, half, spring, rise))
    outside = list(arch_curve(x, half+thickness, spring, rise+thickness))
    for i in range(len(inside)-1):
        solid(g, trim if i%3 else stone[i%4],
              (inside[i],inside[i+1],outside[i+1],outside[i]), d-depth/2,d+depth/2)
    for side in (-1,1):
        box(g, trim,x+side*(half+thickness/2),d,(spring+base)/2,thickness,depth,spring-base)
        box(g, stone[0],x+side*(half+thickness/2),d,base+.39,thickness+.35,depth+.23,.78)


def portal_wall(g, x, d, width, height, half, spring, rise, depth):
    flank=(width-2*half)/2
    for side in (-1,1):
        masonry(g,x+side*(half+flank/2),d,flank,height,depth)
    curve=list(arch_curve(x,half,spring,rise))
    for a,b in zip(curve,curve[1:]):
        solid(g,stone[1],(a,b,(b[0],height),(a[0],height)),d-depth/2,d+depth/2)
    arch(g,x,d-.54,0,half,spring,rise,.63,depth+.22)


def masonry(g, x, d, w, h, depth, bottom=0):
    box(g,mortar,x,d,bottom+h/2,w,depth-.10,h)
    columns=max(1,round(w/1.75))
    rows=max(1,round(h/.79))
    tile=w/columns
    layer=h/rows
    for row in range(rows):
        offset=tile*.5*(row%2)
        for i in range(columns+1):
            left=max(-w/2,-w/2+i*tile-offset)
            right=min(w/2,-w/2+(i+1)*tile-offset)
            if right-left>.10:
                box(g,rng.choice(stone),x+(left+right)/2,d,bottom+(row+.5)*layer,
                    right-left-.032,depth+rng.uniform(0,.07),layer-.035)


def window(g, x, d, base, half, spring, rise, palette, opaque=False):
    for j in range(5):
        a=x-half+2*half*j/5
        b=a+2*half/5
        curve=list(arch_curve(x,half,spring,rise,20))[j*4:j*4+5]
        solid(g,(backlit if opaque else glass)[(palette+j//2)%3],
              [(a,base),(b,base)]+curve[::-1],d-.032,d+.032)
    arch(g,x,d-.09,base,half,spring,rise,.16,.21)
    for fraction in (-.59,0,.59):
        y=spring+rise*(1-abs(fraction))*.94
        box(g,steel,x+half*fraction,d-.13,(base+y)/2,.07,.075,y-base)
    for y in (base+.42*(spring-base),spring):
        box(g,steel,x,d-.13,y,half*2,.07,.08)
    box(g,trim,x,d-.09,base-.07,half*2+.38,.48,.19)


def rose(g,x,d,y,radius):
    for i in range(16):
        a,b=i*pi/8,(i+1)*pi/8
        point=lambda t,r:(x+r*cos(t),y+r*sin(t))
        a0,b0=point(a,radius),point(b,radius)
        solid(g,glass[i%3],[(x,y),a0,b0],d-.025,d+.025)
        solid(g,trim,[a0,b0,point(b,radius+.22),point(a,radius+.22)],d-.20,d+.18)
        beam(g,steel,(x,d-.24,y),(a0[0],d-.24,a0[1]),.060,.060,5)
    beam(g,gold,(x,d-.33,y),(x,d-.48,y),.27,.21,12)


def base_and_ramp():
    g=Geometry("Castle plinth")
    box(g,mortar,0,5.5,-1.48,52,65,2.76)
    for d in (-26.96,37.97):
        masonry(g,0,d,52,2.77,.41,-2.86)
    for x in (-25.8,25.8):
        box(g,stone[1],x,5.5,-1.4,.68,64.9,2.80)
    for i in range(29):
        for j in range(36):
            x=-26+(i+.5)*52/29
            d=-27+(j+.5)*65/36
            paving=marble if abs(x)<3.57 and d>-15 else rng.choice(stone)
            box(g,paving,x,d,-.068,52/29-.034,65/36-.027,.124)
    for j in range(25):
        d=-64+(j+.5)*37/25
        y=3.10*(d+64)/37-3.10
        for i in range(6):
            box(g,stone[(i+j)%4],(i-2.5)*1.30,d,y-.11,1.286,1.489,.24)
        for x in (-4.18,4.18):
            box(g,trim,x,d,y-.26,.43,1.483,.73)
    return g.build()


def gatehouse():
    g=Geometry("Castle gatehouse")
    portal_wall(g,0,-24,50,8.5,3.55,3.75,2.58,1.24)
    for side in (-1,1):
        x=side*5.9
        masonry(g,x,-23.7,3.55,11.4,4.2)
        for y in (2.1,7.2,10.65):
            box(g,trim,x,-23.7,y,3.79,4.44,.28)
        for off in (-1.30,0,1.30):
            box(g,stone[2],x+off,-25.50,11.82,.72,.62,.87)
    for i in range(27):
        x=i*1.85-24.05
        if abs(abs(x)-5.9)>2:
            box(g,stone[i%4],x,-24,8.92,.90,1.36,.84)
    for i,x in enumerate((-10.7,10.7)):
        beam(g,gold,(x-1.15,-24.92,7.44),(x+1.15,-24.92,7.44),.076,.076,8)
        for panel in range(16):
            a,b=(panel-8)*.12,(panel-7)*.12
            p0,p1=-24.90-.075*cos(a*10),-24.90-.075*cos(b*10)
            tail=lambda u: 3.54+.76*abs(u)/.96
            g.shape(cloth[i],[(x+a,-p0,tail(a)),(x+b,-p1,tail(b)),
                              (x+b,-p1,7.35),(x+a,-p0,7.35)],[(0,1,2,3)])
        solid(g,gold,((x-.43,5.98),(x,5.25),(x+.43,5.98),(x,6.53)),-24.99,-24.97)
    for side in (-1,1):
        for i in range(37):
            d=-23.2+i*1.64
            box(g,stone[i%4],side*25,d,2.1,1.16,1.624,4.2)
            box(g,trim,side*25,d,4.27,1.47,1.634,.18)
            if i%2==0:
                box(g,stone[2],side*25,d,4.59,1.16,.88,.60)
    masonry(g,0,37.8,50,1.33,1.1)
    return g.build()


def gate():
    g=Geometry("Castle portcullis")
    for i in range(15):
        x=(i-7)*.474
        beam(g,steel,(x,0,.28),(x,0,4.34),.084,.069,4)
        beam(g,gold,(x,0,.32),(x,0,.045),.084,.018,4)
    for y in (.65,1.76,2.89,4.22):
        box(g,steel,0,0,y,7.04,.20,.17)
        for i in range(15):
            beam(g,gold,((i-7)*.474,-.18,y),((i-7)*.474,.18,y),.059,.059,8)
    return g.build()


def keep():
    g=Geometry("Castle great hall")
    portal_wall(g,0,-7,23,17.6,4.,5.5,3.15,1.10)
    rose(g,0,-7.64,12.54,2.46)
    for side in (-1,1):
        x=side*11.15
        for d in (-6.0,1.0,8.0,15.0,22.0,29.0):
            box(g,stone[1],x,d,8.45,1.22,1.46,16.90)
            box(g,trim,x+side*.65,d,3.15,2.0,1.56,6.3)
            beam(g,trim,(x+side*3.75,d,4.0),(x+side*.4,d,10.9),.52,.36,4)
            box(g,stone[2],x+side*3.7,d,2.15,1.05,1.55,4.3)
            beam(g,trim,(x+side*3.7,d,4.3),(x+side*3.7,d,5.86),.71,.06,4)
            for y in (1.3,5.1,11.8,16.5):
                box(g,trim,x,d,y,1.55,1.62,.23)
        for i in range(5):
            d=-2.5+i*7
            box(g,stone[1],x,d,.83,1.0,5.75,1.66)
            box(g,stone[1],x,d,14.75,1.0,5.75,4.25)
            # Ancillary side windows face away from the nave.
            frame=Geometry("side-window")
            portal_wall(frame,0,0,5.72,12.6,1.9,5.4,3.22,.70)
            mosaic(frame,0,0,1.64,1.70,5.39,3.13,i)
            for offset in (-1.26,1.26):
                mosaic(frame,offset,.61,9.8,.75,11.54,1.52,i+1)
            box(frame,stone[1],0,0,.73,3.8,.72,1.47)
            box(frame,trim,-2.42,0,4.65,.20,.22,8.7)
            box(frame,trim,2.42,0,4.65,.20,.22,8.7)
            for mat,(points,faces,smooth) in frame.groups.items():
                for face,is_smooth in zip(faces,smooth):
                    g.shape(mat,[(x+side*p[1],-d-side*p[0],p[2]+1.15) for p in (points[k] for k in face)],
                            [tuple(range(len(face)))],is_smooth)
            bpy.data.collections.remove(frame.collection)
        solid(g,slate,[(-.15,23.35),(side*11.8,16.82),(side*12.06,17.24),(0,23.75)],
              -8.0,30.4)
    beam(g,trim,(0,-8,23.63),(0,30.8,23.63),.26,.26,6)
    # A rear balcony, with an open central doorway at the upper landing.
    for side in (-1,1):
        box(g,stone[2],side*7.22,28.85,8.7,8.0,1.15,17.4)
        box(g,trim,side*4.95,34.60,12.63,.34,6.7,.95)
        box(g,trim,side*3.83,37.48,12.63,2.24,.32,.95)
    box(g,stone[2],0,29,5.96,6.50,1.03,11.92)
    box(g,trim,0,29,16.25,6.50,1.20,2.31)
    solid(g,stone[2],[(-10.9,17.36),(10.9,17.36),(0,23.30)],28.60,29.48)
    box(g,marble,0,31,11.78,10.0,13.2,.44)
    for side in (-1,1):
        box(g,trim,side*3.85,37.48,12.47,2.42,.31,.63)
    return g.build()


def sweep(g, mat, points, radius, sides=7):
    """Build a continuous molding with shared rings at bends."""
    points=[Vector((x,-d,y)) for x,d,y in points]
    vertices=[]
    for i, center in enumerate(points):
        tangent=(points[min(i+1,len(points)-1)]-points[max(0,i-1)]).normalized()
        normal=tangent.cross(Vector((0,1,0)))
        if normal.length<.01:
            normal=tangent.cross(Vector((1,0,0)))
        normal.normalize()
        binormal=tangent.cross(normal)
        vertices.extend(center+radius*(normal*cos(tau*j/sides)+binormal*sin(tau*j/sides)) for j in range(sides))
    faces=[(i*sides+j,i*sides+(j+1)%sides,(i+1)*sides+(j+1)%sides,(i+1)*sides+j)
           for i in range(len(points)-1) for j in range(sides)]
    g.shape(mat,vertices,faces,True)


def tracery_rosette(g,x,d,y,r):
    for radius in (r,r*.91,r*.23):
        sweep(g,lead,[(x+radius*cos(tau*i/36),d,y+radius*sin(tau*i/36)) for i in range(37)],.024,5)
    for i in range(8):
        a=i*tau/8
        sweep(g,lead,[(x+r*cos(t)*(cos(a)*cos(t)-.29*sin(a)*sin(t)),d,
                      y+r*cos(t)*(sin(a)*cos(t)+.29*cos(a)*sin(t)))
                     for t in (pi*(j/14-.5) for j in range(15))],.022,5)
    beam(g,gold,(x,d-.03,y),(x,d+.03,y),r*.12,r*.12,8)


def mosaic(g,x,d,base,half,spring,rise,seed):
    curve=list(arch_curve(x,half,spring,rise,16))
    def seam(a,b):
        # Thin lead seams read as flat strips at gameplay distance.
        dx,dy=b[0]-a[0],b[1]-a[1]
        width=.008/sqrt(dx*dx+dy*dy)
        u,v=-dy*width,dx*width
        g.shape(lead,[(a[0]+u,-d-.026,a[1]+v),(b[0]+u,-d-.026,b[1]+v),
                      (b[0]-u,-d-.026,b[1]-v),(a[0]-u,-d-.026,a[1]-v)],((0,1,2,3),))

    # The individual panes share the pointed perimeter and have a lead seam at each joint.
    for i, (a,b) in enumerate(zip(curve,curve[1:])):
        for j in range(15):
            t0,t1=j/15,(j+1)/15
            corners=[(a[0],base+(a[1]-base)*t0),(b[0],base+(b[1]-base)*t0),
                     (b[0],base+(b[1]-base)*t1),(a[0],base+(a[1]-base)*t1)]
            points=[(px,-d,py) for px,py in corners]
            faces=((0,1,2),(0,2,3))
            for k, face in enumerate(faces):
                tile=(seed+2*(i//4)+j//3+int((i+j+k)%7==0)*2)%len(nave_glass)
                g.shape(nave_glass[tile],points,(face,))
            if j%2==0:
                seam(corners[0],corners[1])
        if i%2==0:
            seam((a[0],base),a)
    for f in (-.53,0,.53):
        x1=x+f*half
        beam(g,lead,(x1,d+.047,base),(x1,d+.047,spring+rise*.56),.041,.041,6)
    arch(g,x,d+.07,base,half,spring,rise,.14,.19)
    tracery_rosette(g,x,d+.092,spring+rise*.17,half*.69)


def column(g,x,d):
    for y,w,h in ((.14,1.85,.28),(.36,1.62,.18),(.55,1.38,.21),(5.38,1.42,.19),(5.58,1.66,.22)):
        box(g,trim,x,d,y,w,w,h)
    beam(g,stone[1],(x,d,.60),(x,d,4.96),.54,.46,12)
    for i in range(8):
        a=i*tau/8
        u,v=cos(a),sin(a)
        beam(g,trim,(x+.51*u,d+.51*v,.61),(x+.43*u,d+.43*v,4.80),.117,.087,8)
        sweep(g,trim,[(x+.43*u,d+.43*v,4.67),(x+.52*u,d+.52*v,5.04),
                      (x+.69*u,d+.69*v,5.30)],.12)
    for y,lo,hi in ((.63,.73,.62),(.82,.61,.55),(2.59,.57,.57),(4.71,.62,.54),(5.20,.67,.72)):
        beam(g,trim,(x,d,y-.055),(x,d,y+.055),lo,hi,16)
    beam(g,trim,(x,d,5.69),(x,d,13.47),.22,.17)
    for sign in (-1,1):
        beam(g,trim,(x+sign*.20,d,5.69),(x+sign*.17,d,13.47),.073,.058)
    box(g,trim,x,d,13.48,.70,.70,.32)


def candle(g,x,d,base,height):
    beam(g,wax,(x,d,base),(x,d,base+height),.055,.048,7)
    beam(g,flame,(x,d,base+height+.018),(x,d,base+height+.15),.042,.006,6)


def nave_bay():
    g=Geometry("Castle nave bay")
    for side in (-1,1):
        x=side*6.65
        column(g,x,-3.5)
        for offset in (-.16,.03,.22):
            for y in (0,.22):
                curve=list(arch_curve(0,3.48+offset,5.54,3.55+offset,22))
                sweep(g,trim,[(x+side*y,d,h) for d,h in curve],.086 if y==0 else .055)
        inside=list(arch_curve(0,3.5,5.54,3.58,18))
        for i, (a,b) in enumerate(zip(inside,inside[1:])):
            points=[(d,h) for d,h in (a,b,(b[0],10.12),(a[0],10.12))]
            for shift in (-.24,.24):
                vertices=[(x+shift,-d,y) for d,y in points]
                g.shape(stone[i%4],vertices,((0,1,2,3),) if shift>0 else ((3,2,1,0),))
        for h in (9.98,10.15,13.57):
            box(g,trim,x,0,h,.68,7,.13)
        for d in (-1.96,0,1.96):
            path=list(arch_curve(d,.80,12.41,.94,16))
            sweep(g,trim,[(x-side*.12,p,h) for p,h in path],.085)
            for off in (-.80,0,.80):
                beam(g,trim,(x-side*.12,d+off,10.20),(x-side*.12,d+off,12.39),.081,.081,6)
        # Aisle furnishings remain outside the central puzzle route.
        beam(g,floor_inlay,(x+side*.42,-2.65,.015),(x+side*.42,-2.65,.085),.71,.68,16)
        for j in range(7):
            a=j*tau/7
            candle(g,x+side*.42+.47*cos(a),-2.65+.47*sin(a),.083,.15+.13*(j%3))
        x1=side*8.69
        beam(g,gold,(x1,1.72,.08),(x1,1.72,1.67),.067,.042,8)
        for j in range(4):
            a=j*tau/4
            tip=(x1+.28*cos(a),1.72+.28*sin(a),1.55)
            sweep(g,gold,[(x1,1.72,1.16),(tip[0],tip[1],1.36),tip],.034,6)
            candle(g,*tip,.15)

    arch_points=list(arch_curve(0,6.65,13.43,7.35,28))
    for off in (-.10,.11):
        sweep(g,trim,[(x,-3.5,h+off) for x,h in arch_points],.133 if off<0 else .065)
    for side in (-1,1):
        sweep(g,trim,[(x,side*x*3.5/6.65,y-.13) for x,y in arch_points],.12)
    # Four curved stone webs rise towards the transverse ridge and meet at the crossing.
    for i, ((x0,h0),(x1,h1)) in enumerate(zip(arch_points,arch_points[1:])):
        for zsign in (-1,1):
            for k in range(4):
                a,b=k/4,(k+1)/4
                points=[(x0,-zsign*a*3.5,h0+.34*(1-a*a)*(1-abs(x0)/6.65)),
                        (x1,-zsign*a*3.5,h1+.34*(1-a*a)*(1-abs(x1)/6.65)),
                        (x1,-zsign*b*3.5,h1+.34*(1-b*b)*(1-abs(x1)/6.65)),
                        (x0,-zsign*b*3.5,h0+.34*(1-b*b)*(1-abs(x0)/6.65))]
                g.shape(stone[1+i%2],points,((0,1,2,3),) if zsign<0 else ((3,2,1,0),),True)
    beam(g,trim,(0,0,20.47),(0,0,20.98),.34,.26,12)
    # Chain suspension and a ribbed bronze censer.
    for side in (-1,1):
        sweep(g,steel,[(side*(6.4*(1-t)), -1.05*(1-t),13.3-5.5*t**.73)
                      for t in (j/14 for j in range(15))],.031,6)
    beam(g,gold,(0,0,7.50),(0,0,7.89),.20,.53,16)
    beam(g,gold,(0,0,7.89),(0,0,7.96),.54,.50,16)
    beam(g,flame,(0,0,7.93),(0,0,8.18),.19,.04,12)
    return g.build()


def nave_ends():
    g=Geometry("Castle nave ends")
    for x,h,w in ((-3.67,15.2,1.34),(0,16.9,1.76),(3.67,15.2,1.34)):
        mosaic(g,x,28.02,12.12 if x else 15.13,w,h,2.28 if x else 2.68,int(abs(x)))
    for side in (-1,1):
        x=side*6.65
        column(g,x,25.55)
        box(g,trim,x,-5.1,.44,2.02,2.02,.24)
    for mat,offset,half,height in ((runner,0,1.30,.025),(gold,-1.15,.017,.029),(gold,1.15,.017,.029)):
        verts=[(.60*sin(d*.25)+offset+side*half,-d,height)
               for d in (-6.45+i*.49 for i in range(65)) for side in (-1,1)]
        g.shape(mat,verts,[(i+1,i,i+2,i+3) for i in range(0,len(verts)-2,2)])
    for d in (-2.,8.,18.):
        for side in (-1,1):
            box(g,floor_inlay,side*3.48,d,.008,2.20,1.95,.025,angle=pi*.25)
    return g.build()


def tower():
    g=Geometry("Castle spire tower")
    masonry(g,0,0,9.2,30.1,8.4)
    for x in (-4.24,4.24):
        for d in (-3.87,3.87):
            box(g,trim,x,d,15.8,.78,.86,31.6)
            beam(g,trim,(x,d,31.6),(x,d,34.25),.68,.04,4)
    for y in (.58,8.9,16.1,22.9,30.2):
        box(g,trim,0,0,y,9.70,8.87,.36)
    for y in (3.45,10.6,17.79,24.39):
        for x in (-1.85,1.85):
            window(g,x,-4.25,y,1.04,y+2.35,1.84,int(y)%3,True)
    for d in (-4.08,4.08):
        for x in (-4.25,-2.12,0,2.12,4.25):
            box(g,stone[2],x,d,30.78,.88,.69,.93)
    beam(g,slate,(0,0,30.25),(0,0,42.8),4.43,.045,8)
    beam(g,gold,(0,0,42.59),(0,0,44.1),.16,.035,8)
    return g.build()


def viaduct_bay():
    g=Geometry("Castle viaduct bay")
    portal_wall(g,0,0,10,9.0,3.65,3.6,3.45,1.58)
    box(g,trim,0,0,9.12,10.03,2.04,.35)
    for x in (-4.83,-2.43,0,2.43,4.83):
        box(g,stone[2],x,0,9.80,.47,1.14,1.03)
    for x in (-4.36,4.36):
        box(g,stone[1],x,0,-.61,1.30,1.69,1.24)
    return g.build()


def sentinel():
    g=Geometry("Castle stone sentinel")
    box(g,trim,0,0,.20,1.3,1.13,.40)
    beam(g,stone[0],(0,0,.35),(0,0,1.82),.52,.25,9)
    for i in range(8):
        a=i*pi/4
        beam(g,trim,(cos(a)*.43,sin(a)*.43,.4),(cos(a+.2)*.21,sin(a+.2)*.21,1.68),.085,.053,5)
    beam(g,trim,(0,0,1.78),(0,0,2.31),.32,.20,9)
    beam(g,trim,(0,0,2.24),(0,0,2.72),.20,.12,10)
    beam(g,stone[2],(-.14,0,2.23),(-.46,-.20,1.64),.14,.095)
    beam(g,stone[2],(.15,0,2.24),(.42,-.24,1.81),.14,.09)
    beam(g,steel,(.42,-.24,.30),(.42,-.24,2.37),.031,.026,6)
    return g.build()


def prism(index):
    g=Geometry(f"Castle prism {index}")
    beam(g,marble,(0,0,0),(0,0,.84),.70,.44,8)
    beam(g,gold,(0,0,.84),(0,0,1.02),.49,.44,8)
    beam(g,glow[index],(0,0,1.04),(0,0,1.54),.28,.39,6)
    beam(g,glow[index],(0,0,1.54),(0,0,2.04),.39,0,6)
    box(g,gold,0,-.41,1.21,.24,.47,.08)
    return g.build()


def lift():
    g=Geometry("Castle lift")
    beam(g,steel,(0,0,-.24),(0,0,-.045),2.24,2.24,12)
    beam(g,marble,(0,0,-.045),(0,0,.015),2.05,2.05,12)
    for i in range(12):
        a,b=i*pi/6,(i+1)*pi/6
        beam(g,glow[2],(2.14*cos(a),2.14*sin(a),.031),(2.14*cos(b),2.14*sin(b),.031),.040,.040,6)
    return g.build()


def bell():
    g=Geometry("Castle summit bell")
    for side in (-1,1):
        box(g,wood,side*1.2,0,1.55,.24,.24,3.1)
        beam(g,trim,(side*1.2,0,0),(side*1.2,0,.31),.31,.27,8)
    box(g,wood,0,0,2.98,2.82,.42,.33)
    for low,high,lo,hi in ((1.03,1.18,.81,.73),(1.18,1.65,.73,.49),(1.65,2.42,.49,.30),(2.42,2.69,.30,.11)):
        beam(g,gold,(0,0,low),(0,0,high),lo,hi,18)
    beam(g,steel,(0,0,.92),(0,0,1.24),.14,.12,12)
    return g.build()


def brazier():
    g=Geometry("Castle bronze brazier")
    beam(g,trim,(0,0,0),(0,0,.28),.55,.46,8)
    beam(g,steel,(0,0,.23),(0,0,1.3),.22,.17,10)
    beam(g,gold,(0,0,1.25),(0,0,1.62),.26,.51,12)
    beam(g,glow[1],(0,0,1.63),(0,0,1.81),.34,.19,9)
    return g.build()


def save_chime():
    rate=44100
    partials=((146.8,.32,1.47),(293.7,.33,1.08),(350.5,.23,.69),
              (441.9,.17,.75),(588.7,.11,.46),(929.9,.051,.21),(1275.,.018,.10))
    samples=array("h")
    for i in range(4*rate):
        t=i/rate
        decay=sum(gain*exp(-t/life)*sin(2*pi*freq*t) for freq,gain,life in partials)
        attack=min(t/.008,1)
        fade=min(1,(4-t)/.35)
        samples.append(int(20500*attack*fade*decay))
    with wave.open(str(ASSETS/"CrownwatchBell.wav"),"wb") as sound:
        sound.setparams((1,2,rate,0,"NONE","not compressed"))
        sound.writeframes(samples.tobytes())


def crown_roof(g,x,d,y,half,height):
    profile=((0,1.10),(.09,1.18),(.16,1.00),(.58,.56),(.62,.62),(.72,.43),(1,.025))
    for i,((a,r),(b,s)) in enumerate(zip(profile,profile[1:])):
        beam(g,trim if i==1 else slate,(x,d,y+a*height),(x,d,y+b*height),r*half,s*half,8)
    beam(g,gold,(x,d,y+height-.2),(x,d,y+height+2.1),.13,.026,8)


def deck(g,x,d,y,w,length):
    box(g,marble,x,d,y-.24,w,length,.48)
    for i in range(1,int(w)):
        box(g,floor_inlay,x-w/2+i,d,y+.008,.024,length,.02)
    for i in range(1,int(length)):
        box(g,floor_inlay,x,d-length/2+i,y+.008,w,.024,.02)


def parapet(g,x,d,y,width,along_depth=False):
    size=lambda a,b:(b,a) if along_depth else (a,b)
    box(g,trim,x,d,y+.39,*size(width,.42),.78)
    count=max(1,int(width/1.4))
    for i in range(count):
        shift=(i+.5)*width/count-width/2
        box(g,stone[i%4],x+(0 if along_depth else shift),d+(shift if along_depth else 0),
            y+1.0,*size(.62,.54),.49)


def high_keep():
    g=Geometry("Castle high keep")
    box(g,mortar,0,52,3.85,18.8,24,15.8)
    deck(g,0,39,12,5.1,6.4)
    for side in (-1,1):
        parapet(g,side*2.48,39.25,12,5.40,True)
    for i in range(7):
        y=12+9*i
        deck(g,0,41.76,y,18.8,4.12)
        deck(g,0,56.6,y,18.8,16.2)
        for side in (-1,1):
            deck(g,side*5.85,46.22,y,7.10,4.8)
            parapet(g,side*2.42,46.12,y,4.3,True)
        parapet(g,0,48.31,y,4.5)
        arch(g,0,43.91,y,2.30,y+2.53,1.14,.27,.38)
        if i==6:
            break
        for side in (-1,1):
            if i==3:
                for d in (44.72,58.28):
                    box(g,stone[i%4],side*9.32,d,y+4.49,.75,9.44,8.98)
                box(g,trim,side*9.32,51.5,y+6.74,.80,4.2,4.49)
            else:
                box(g,stone[i%4],side*9.32,52,y+4.49,.75,24,8.98)
            for d in (41.,47.,56.,63.):
                beam(g,trim,(side*9.66,d,y+.07),(side*9.66,d,y+8.42),.35,.24,8)
                box(g,trim,side*9.72,d,y+1.41,1.08,1.09,.31)
            box(g,trim,side*9.42,52,y+8.51,1.23,24.8,.46)
            if i%2==1:
                box(g,wood,side*6.15,60,y+.56,4.20,.65,1.12)
        for d in (40.03,63.97):
            if i==0 and d<50:
                for side in (-1,1):
                    box(g,stone[1],side*5.82,d,y+4.50,7.14,.76,9)
                box(g,stone[1],0,d,y+7.0,4.5,.76,4)
                arch(g,0,d-.32,y,2.24,y+2.60,2.43,.34,.90)
            else:
                box(g,stone[(i+1)%4],0,d,y+4.49,18.8,.72,8.98)
                for x in (-5.80,0.,5.80):
                    face=d+(-.42 if d<50 else .42)
                    window(g,x,face,y+1.58,.9,y+5.34,1.49,i%3,True)
                    box(g,trim,x,face,y+1.42,2.42,.72,.21)
            box(g,trim,0,d,y+8.51,19.7,1.20,.46)
            for x in (-8.9,8.9):
                box(g,trim,x,d,y+4.30,1.10,.98,8.59)
    for side in (-1,1):
        parapet(g,side*9.34,52,66,24,True)
        parapet(g,0,52+side*11.82,66,18.7)
        for d in (41.1,62.9):
            beam(g,trim,(side*8.19,d,62),(side*8.19,d,74.5),1.41,1.17,8)
            crown_roof(g,side*8.19,d,73.85,1.35,5.8)
        for d in (54,61):
            beam(g,trim,(side*3.8,d,66),(side*3.8,d,77),.56,.43,8)
        box(g,trim,side*3.7,57.5,77.15,.74,8.4,.67)
    for d in (54,61):
        arch(g,0,d,66,3.2,71.66,4.5,.41,.83)
        box(g,trim,0,d,77.25,8.5,1.26,.61)
    crown_roof(g,0,57.5,78.2,5.9,20)
    return g.build()


def side_keep():
    g=Geometry("Castle skybridge wings")
    for side in (-1,1):
        x=side*19.5
        box(g,mortar,x,51.5,19.15,10.4,13.5,38.3)
        for y in (7.,17.6,27.6,37.7,45.7):
            box(g,trim,x,51.5,y,11.4,14.4,.65)
        for y in (8.9,19.,29.7):
            for off in (-2.35,2.35):
                window(g,x+off,44.69,y,.70,y+3.95,1.24,int(y)%3,True)
        deck(g,x,51.5,39,11.7,14.7)
        for d in (44.50,58.50):
            box(g,stone[2],x,d,42.2,11.6,.59,6.4)
            for off in (-4.78,4.78):
                beam(g,trim,(x+off,d,31.2),(x+off,d,46.7),.46,.35,8)
                crown_roof(g,x+off,d,46.7,.74,3.8)
        box(g,stone[1],x+side*5.72,51.5,42.2,.66,14.5,6.4)
        for d in (47.00,55.99):
            box(g,stone[1],x-side*5.72,d,42.2,.63,5.25,6.4)
        box(g,stone[1],x-side*5.72,51.50,45.12,.71,4,.80)
        for d in (45.3,50.4,56.9):
            arch(g,x,d,39,4.73,43.0,3.26,.23,.34)
            for off in (-4.73,4.73):
                box(g,trim,x+off,d,42.92,.62,.58,.34)
                box(g,trim,x+off,d,39.31,.74,.74,.62)
        for off in (-2.69,0.,2.69):
            mosaic(g,x+off,58.09,39.78,1.07,43.12,1.86,int(abs(off))+int(side>0))
        for d in (46.8,56.2):
            box(g,wood,x+side*5.05,d,39.94,.63,3.65,1.87)
            for off in (-1.21,0,1.21):
                box(g,gold,x+side*4.71,d+off,40.62,.027,.53,.07)
        if side<0:
            for r in (1.10,1.94,2.08):
                sweep(g,gold,[(x+r*cos(tau*i/48),54.6+r*sin(tau*i/48),39.041) for i in range(49)],.021,5)
            for i in range(8):
                a=i*tau/8
                beam(g,gold,(x+1.64*cos(a),54.6+1.64*sin(a),39.05),
                     (x+1.92*cos(a),54.6+1.92*sin(a),39.05),.024,.048,6)
            beam(g,trim,(x+1.18,54.57,39),(x+1.18,54.57,41.6),.24,.17,8)
            beam(g,gold,(x+1.18,54.43,41.03),(x+1.18,54.43,41.59),.16,.02,6)
        crown_roof(g,x,51.5,47,6.65,13.1)
        deck(g,side*11.55,51.5,39,4.65,4.50)
        for d in (49.29,53.71):
            parapet(g,side*11.55,d,39,4.70)
            sweep(g,trim,[(side*(9.45+4.32*t),d,37.10+1.58*sin(pi*t))
                          for t in (i/14 for i in range(15))],.34)
    return g.build()


def lens():
    g=Geometry("Castle observatory lens")
    beam(g,trim,(0,0,0),(0,0,1.22),.64,.46,8)
    for r in (.75,.88):
        sweep(g,gold,[(r*cos(tau*i/28),0,2.06+r*sin(tau*i/28)) for i in range(29)],.045,7)
    g.shape(nave_glass[0],[(.72*cos(tau*i/28),0,2.06+.72*sin(tau*i/28)) for i in range(28)],
            (tuple(range(28)),))
    beam(g,gold,(0,-.03,1.86),(.51,-.03,2.43),.068,.035,7)
    return g.build()


def main():
    models=[base_and_ramp(),gatehouse(),gate(),keep(),tower(),viaduct_bay(),sentinel(),
            prism(0),prism(1),prism(2),lift(),bell(),brazier(),nave_bay(),nave_ends(),
            high_keep(),side_keep(),lens()]
    export(models, ASSETS/"CrownwatchCastle.mesh")
    scene=bpy.context.scene
    for obj in list(scene.objects):
        bpy.data.objects.remove(obj,do_unlink=True)
    layout=bpy.data.collections.new("Crownwatch Castle")
    scene.collection.children.link(layout)

    def place(group,x,d,y=0,rotation=0,scale=1):
        obj=bpy.data.objects.new(group.name,None)
        obj.instance_type="COLLECTION"
        obj.instance_collection=group
        obj.location=(x,-d,y)
        obj.rotation_euler.z=-rotation
        obj.scale=(scale,)*3
        layout.objects.link(obj)

    for i in (0,1,3):
        place(models[i],0,0)
    place(models[2],0,-24.18)
    for side in (-1,1):
        place(models[4],side*17.8,-3.7)
        place(models[4],side*20.7,28.6,0,0,.66)
    place(models[4],-8.5,29,0,0,.78)
    for i in range(10):
        place(models[5],-33,-63+i*10,-3.65,pi/2)
        place(models[6],-32.04,-68+i*10,.45,pi/2,1.32)
    for i,(x,d) in enumerate(((-7.2,-16.7),(7.2,-16.7),(0,11.8))):
        place(models[7+i],x,d)
    place(models[10],0,22.6)
    place(models[11],0,35.4,12)
    place(models[14],0,0)
    for i in range(4):
        place(models[13],0,-2.45+7*i)
    for i in (15,16):
        place(models[i],0,0)
    place(models[10],0,46.15,12)
    for i in (1,3,5):
        place(models[7+i//2],5.6 if i!=3 else -5.6,55,12+9*i)
    place(models[17],-19.5,54.6,39)
    for x,d in ((17,46.8),(22.1,51.5),(17,56.3)):
        place(models[9],x,d,39)
    place(models[11],0,60,66)
    for side in (-1,1):
        for depth in (-25.9,2,14.7):
            if depth<0:
                place(models[12],side*5.5,depth)
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type=="VIEW_3D":
                view=area.spaces.active
                view.region_3d.view_location=(0,-13,35)
                view.region_3d.view_distance=186
                view.region_3d.view_rotation=(.79,.56,.15,.18)
                view.shading.color_type="MATERIAL"
    bpy.ops.wm.save_as_mainfile(filepath=str(ASSETS/"CrownwatchCastle.blend"))
    save_chime()
    print("Exported",len(models),"Crownwatch meshes")


if __name__=="__main__":
    main()
