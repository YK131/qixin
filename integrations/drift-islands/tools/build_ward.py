"""Build Crownwatch's lower ward and export its geometry and gameplay volumes."""
from math import ceil, cos, pi, sin
from pathlib import Path
from random import Random
import sys

import bpy

sys.path.insert(0, str(Path(__file__).resolve().parent))
from build_castle import arch_curve, beam, box, lead, solid
from build_woodland import ASSETS, Geometry, export, material, pack_texture

rng = Random(9517)
floor_y = -2.55
deck = (-96, -39, -76, 39)
data = []
models = []
stone = [material(f"Ward stone {i}", tint, .85, texture=pack_texture("stone_andesite"))
         for i, tint in enumerate(((.57,.55,.49),(.64,.61,.54),(.51,.49,.44),(.68,.64,.56)))]
mortar = material("Ward mortar", (.40,.38,.33), .95, texture=pack_texture("stone_andesite"))
trim = material("Ward tracery", (.69,.63,.49), .75, texture=pack_texture("sandstone_normal"))
slate = [material(f"Ward slate {i}", tint, .72, texture=pack_texture("stone_andesite"))
         for i, tint in enumerate(((.23,.37,.39),(.34,.23,.26),(.28,.31,.43)))]
plaster = [material(f"Ward plaster {i}", tint, .88, texture=pack_texture("concrete_white"))
           for i, tint in enumerate(((.57,.35,.27),(.44,.52,.40),(.68,.52,.32)))]
wood = material("Ward oak", (.29,.18,.10), .66, texture=pack_texture("planks_spruce"))
gold = material("Ward brass", (.72,.43,.17), .28, .72)
iron = material("Ward iron", (.20,.22,.24), .40, .71, texture=pack_texture("iron_block"))
lamp = material("Ward amber flame", (1,.61,.25), .46, emission=3)
colors = ((.30,.70,1), (1,.57,.19), (.76,.37,1), (.24,.83,.55), (1,.74,.37))
glass = [material(f"Ward glass {i}", tint, .29, emission=.72)
         for i, tint in enumerate(colors)]
seals = [material(f"Ward signal {i}", tint, .32, emission=.2)
         for i, tint in enumerate(colors)]


def record(kind, *numbers):
    data.append(kind + " " + " ".join(format(n, ".6g") for n in numbers))


def volume(x, d, bottom, w, depth, h, support=False):
    record("B", x, bottom, d, w / 2, depth / 2, h, int(support))


def surface(x0, x1, d0, d1, y0, y1):
    record("S", x0, x1, d0, d1, y0, y1)


def light(x, y, d, rgb, day, night, radius, shadow=False):
    record("L", x, y, d, *rgb, day, night, radius, int(shadow))


def wash(x, y, d, target, rgb, day, night, radius, cone):
    record("K", x, y, d, *target, *rgb, day, night, radius, cone)


def slab(g, x0, x1, d0, d1, y, thickness, mat, collides=False):
    x, d = (x0 + x1) / 2, (d0 + d1) / 2
    box(g, mat, x, d, y-thickness/2, x1-x0, d1-d0, thickness)
    if collides and min(x1-x0,d1-d0)>.67:
        volume(x, d, y-thickness, x1-x0-.67, d1-d0-.67, thickness, True)


def masonry(g, x, d, width, depth, bottom, top, along_depth=False):
    height = top-bottom
    box(g, mortar, x, d, (bottom+top)/2, width, depth, height)
    span = depth if along_depth else width
    rows = max(1, round(height/.71))
    row_h = height/rows
    pitch = span/max(1, round(span/1.6))
    for row in range(rows):
        for i in range(round(span/pitch)+1):
            a = max(-span/2, i*pitch-span/2-(pitch/2 if row%2 else 0))
            b = min(span/2, i*pitch+pitch-span/2-(pitch/2 if row%2 else 0))
            if b-a < .13:
                continue
            center = (a+b)/2
            box(g, rng.choice(stone), x+(0 if along_depth else center),
                d+(center if along_depth else 0), bottom+(row+.5)*row_h,
                width+.06 if along_depth else b-a-.025,
                b-a-.025 if along_depth else depth+.06, row_h-.027)


def arch(g,x,d,base,half,spring,rise,thickness,depth):
    inside=list(arch_curve(x,half,spring,rise,20))
    outside=list(arch_curve(x,half+thickness,spring,rise+thickness,20))
    inset=thickness*.92
    floor=base-.025
    solid(g,trim,[(x-half,floor)]+inside+[(x+half,floor),
          (x+half+inset,floor)]+outside[::-1]+[(x-half-inset,floor)],d-depth/2,d+depth/2)


def portal(g, x, d, half_width, bottom, top, half_open, spring, rise):
    width = half_width-half_open
    for sign in (-1, 1):
        xx = x+sign*(half_open+width/2)
        masonry(g, xx, d, width, .63, bottom, top)
        volume(xx, d, bottom, width, .63, top-bottom)
    curve = list(arch_curve(x, half_open, spring, rise, 12))
    solid(g, stone[1], curve+[(curve[-1][0],top),(curve[0][0],top)], d-.309,d+.307)
    arch(g, x, d-.22, bottom, half_open-.027, spring+.034, rise, .21, .81)
    volume(x, d, spring+rise, half_open*2, .62, top-spring-rise)


def lancet(g, x, d, y, half, shaft, peak, palette):
    profile = list(arch_curve(x, half, y+shaft, peak, 12))
    for i in range(0, 12, 2):
        a,b = profile[i],profile[i+2]
        solid(g, glass[(i//2+palette)%len(glass)],
              [(a[0]+.006,y),(b[0]-.006,y)]+profile[i:i+3][::-1], d-.024,d+.027)
        if i:
            box(g, lead, a[0], d-.051, (y+a[1])/2, .033, .031, a[1]-y)
    arch(g, x, d-.048, y, half, y+shaft, peak, .14, .22)
    box(g, trim, x, d, y-.12, 2*half+.46, .42, .23)
    box(g, lead, x, d-.062, y+shaft*.53, half*2-.03, .042, .045)


def rose(g, x, d, y, radius):
    def ring(r,a):
        return (x+r*cos(a),y+r*sin(a))
    for i in range(24):
        a,b=i*pi/12,(i+1)*pi/12
        solid(g, glass[(i//2)%5],
              [(x,y),ring(radius,a+.004),ring(radius,b-.004)],d-.027,d+.027)
        solid(g, trim, [ring(radius,a+.002),ring(radius+.22,a+.002),
                        ring(radius+.22,b-.002),ring(radius,b-.002)],d-.17,d+.17)
        if i%2==0:
            px,py=ring(radius,a)
            beam(g, lead, (x,d-.18,y), (px,d-.18,py), .048,.042,6)
    beam(g, gold, (x,d-.20,y), (x,d-.32,y), radius*.13,radius*.12,12)


def stairs(g, x, width, start, end, low, high):
    count = ceil((high-low)/.16)
    step = (end-start)/count
    for i in range(count):
        top=low+(i+1)*(high-low)/count
        box(g, wood, x, start+(i+.5)*step, top-.15, width, abs(step)-.013, .30)
    lo,hi=sorted((start,end))
    surface(x-width/2,x+width/2,lo,hi,low if start<end else high,high if start<end else low)
    for sign in (-1,1):
        side=x+sign*width*.48
        stringer=x+sign*width*.30
        beam(g,wood,(stringer,start,low-.19),(stringer,end,high-.19),.20,.20,8)
        for a in (.27,.63,.92):
            y=low+(high-low)*a
            d=start+(end-start)*a
            beam(g,wood,(stringer,d,low-.24),(stringer,d,y-.28),.138,.116,8)
        beam(g,wood,(side,start,low+.85),(side,end,high+.85),.068,.068,6)
        for i in range(7):
            a=i/6
            y=low+(high-low)*a
            d=start+(end-start)*a
            beam(g,iron,(side,d,y-.116),(side,d,y+.85),.043,.043,6)


def upper_floor(g, x, half, front, back, y, stair_x, stair_width, start, end, material=wood):
    lo,hi = sorted((start,end))
    left,right=x-half+.34,x+half-.34
    for a,b,c,d in ((left,stair_x-stair_width/2,lo,hi),
                    (stair_x+stair_width/2,right,lo,hi),
                    (left,right,front+.31,lo),(left,right,hi,back-.31)):
        slab(g,a,b,c,d,y,.29,material,True)
        surface(a,b,c,d,y,y)


def roof(g, x, half, front, back, eave, rise, palette):
    half+=.54
    d0,d1=front-.55,back+.55
    for side in (-1,1):
        outline=((x,eave+rise),(x+side*half,eave),
                 (x+side*half,eave-.28),(x,eave+rise-.28))
        solid(g, slate[palette], outline, d0,d1)
        for i in range(1,9):
            t=i/9
            xx=x+side*half*t
            y=eave+rise*(1-t)
            beam(g, slate[(palette+1)%3], (xx,d0-.02,y+.03),(xx,d1+.02,y+.03),.037,.037,6)
        for d in (d0-.02,d1+.02):
            beam(g, trim, (x,d,eave+rise+.05), (x+side*half,d,eave), .13,.09,6)
    beam(g,iron,(x,d0-.09,eave+rise+.043),(x,d1+.09,eave+rise+.043),.101,.10,8)


def fixture(g, x, d, y, high=False):
    if high:
        beam(g,iron,(x,d,floor_y+.13),(x,d,y+.44),.09,.07)
        box(g,trim,x,d,floor_y+.14,.54,.54,.37)
        volume(x,d,floor_y,.52,.52,.54)
    box(g,iron,x,d,y-.24,.41,.38,.10)
    box(g,lamp,x,d,y,.29,.27,.39)
    for sx in (-1,1):
        for sd in (-1,1):
            beam(g,iron,(x+sx*.15,d+sd*.14,y-.23),(x+sx*.17,d+sd*.15,y+.23),.022,.022,5)
    box(g,iron,x,d,y+.24,.43,.39,.12)
    beam(g, gold, (x,d,y+.30),(x,d,y+.46), .09,.024)


def signal(g, index, x, y, d):
    record("Q",index,x,y,d)
    box(g,trim,x,d,y+.20,.96,.80,.4)
    beam(g, gold, (x,d,y+.40),(x,d,y+1.08), .24,.13,8)
    box(g,iron,x,d,y+1.12,.68,.60,.13)
    beam(g,seals[index],(x,d,y+1.15),(x,d,y+1.57),.19,.24,8)
    beam(g,seals[index],(x,d,y+1.563),(x,d,y+1.94),.24,.012,8)
    volume(x,d,y,.94,.78,1.23)


def bench(g,x,d,y):
    box(g,wood,x,d,y+.54,3,.71,.13)
    box(g,wood,x,d+.28,y+.86,2.97,.13,.54)
    for sign in (-1,1):
        box(g,trim,x+sign*1.19,d,y+.25,.21,.58,.50)
    volume(x,d,y,3,.71,1.14)


def terrace():
    g=Geometry("Ward terrace")
    x0,x1,d0,d1=deck
    slab(g,x0,x1,d0,d1,floor_y-.095,5.5,mortar)
    surface(x0,x1,d0,d1,floor_y,floor_y)
    slab(g,-39.03,-3.95,-76,-69.25,floor_y-.14,3.0,mortar)
    surface(-39.03,-3.95,-76,-69.25,floor_y-.045,floor_y-.045)
    for a,b,c,d in ((x0,x1,d0,d1),(-39,-3.95,-76,-69.25)):
        nx,nz=ceil((b-a)/1.56),ceil((d-c)/1.34)
        wx,wz=(b-a)/nx,(d-c)/nz
        for j in range(nz):
            for i in range(nx):
                x,z=a+(i+.5)*wx,c+(j+.5)*wz
                inlay = -24<z<-14 and abs(x+68)<20 and (j%6==0 or i%4==0)
                mat=trim if inlay else rng.choice(stone)
                box(g,mat,x,z,floor_y-.057-(.045 if a==-39 else 0),
                    wx-.027,wz-.028,.114)
    for x in (-95.74,-39.26):
        a,b=(-75.9,38.9) if x<-90 else (-69.1,38.9)
        masonry(g,x,(a+b)/2,.46,b-a,floor_y,floor_y+.94,True)
        volume(x,(a+b)/2,floor_y,.46,b-a,.94)
        box(g,trim,x,(a+b)/2,floor_y+.99,.59,b-a-.045,.14)
    for d in (-75.74,38.74):
        masonry(g,-67.5,d,56,.46,floor_y,floor_y+.93)
        volume(-67.5,d,floor_y,56,.46,.93)
        box(g,trim,-67.5,d,floor_y+.99,56,.60,.14)
    for d in (-75.76,-69.48):
        box(g,trim,-23,d,floor_y+.42,31,.49,1.04)
        volume(-23,d,floor_y-.05,31,.49,1)
    for x,d in ((-42,-74.85),(-93,-62),(-42,-58),(-92,-20),(-43,-22),
                (-92,-1),(-43,-5),(-65,-4),(-62,31),(-91,36)):
        fixture(g,x,d,floor_y+3.16,True)
        light(x,floor_y+3.12,d,(1,.66,.35),14,37,12,True)
    # Inlaid compass and fountain at the meeting of the house lanes.
    for i in range(12):
        angle=i*pi/6
        xx,dd=cos(angle),sin(angle)
        beam(g,trim,(-68+2.1*xx,-11+2.1*dd,floor_y-.055),
             (-68+3.6*xx,-11+3.6*dd,floor_y-.055),.077,.053,6)
    beam(g,stone[2],(-68,-11,floor_y),(-68,-11,floor_y+.58),2.05,1.90,20)
    beam(g,trim,(-68,-11,floor_y+.58),(-68,-11,floor_y+.83),1.9,2.05,20)
    beam(g,glass[0],(-68,-11,floor_y+.831),(-68,-11,floor_y+.865),1.60,1.62,20)
    beam(g,gold,(-68,-11,floor_y+.60),(-68,-11,floor_y+2.09),.45,.19,12)
    volume(-68,-11,floor_y,3.82,3.82,1.1)
    for x in (-84,-52):
        bench(g,x,-16,floor_y)
    for x,d in ((-84,-59),(-66,-58),(-48,-61),(-77,-69),(-58,-68)):
        fixture(g,x,d,floor_y+3.16,True)
        light(x,floor_y+3.08,d,(1,.73,.45),27,63,14,True)
    for x,d in ((-84,-59),(-66,-58),(-48,-61)):
        bench(g,x-2.3,d+.54,floor_y)
    wash(-100,22,-56,(-68,5,-38),(1,.81,.61),1450,820,67,.78)
    wash(-55,26,-65,(-67,5,-36),(.71,.84,1),980,850,66,.73)
    wash(-70,29,-23,(-74,9,8),(1,.82,.62),1590,850,71,.72)
    wash(-105,30,7,(-78,12,12),(.60,.77,1),1090,840,63,.73)
    return g.build()


def house(index, label, x, half, front, back):
    g=Geometry(label)
    y=floor_y
    loft=y+4.65
    eave=y+9.4
    portal(g,x,front,half,y,loft+.02,1.06,y+2.02,1.02)
    box(g,plaster[index],x,front,(eave+loft)/2,half*2,.49,eave-loft-.025)
    volume(x,front,loft,half*2,.55,eave-loft)
    masonry(g,x,back,half*2,.56,y,eave)
    volume(x,back,y,half*2,.57,eave-y)
    for side in (-1,1):
        xx=x+side*(half-.31)
        masonry(g,xx,(front+back)/2,.56,back-front-.71,y,eave,True)
        volume(xx,(front+back)/2,y,.57,back-front-.68,eave-y)
        for d in (front+.26,back-.29):
            box(g,trim,xx,d,y+3.72,.78,.72,7.5)
        for delta in (2.15,4.1):
            lancet(g,x+side*delta,front-.31,loft+.85,.58,1.52,.76,index)
        beam(g,wood,(x+side*(half-.58),front-.31,loft+.15),
             (x+side*(half-.92),front-.33,eave-.04),.14,.14,6)
    box(g,wood,x,front-.30,loft+.32,2*half+.16,.23,.28)
    box(g,wood,x,front-.30,eave-.15,2*half+.36,.26,.27)
    rise=(6.1,8.1,6.65)[index]
    for d in (front,back):
        solid(g,plaster[index],[(x-half,eave),(x+half,eave),(x,eave+rise)],d-.215,d+.22)
    lancet(g,x,front-.31,eave+.96,.75,1.22,1,index+2)
    roof(g,x,half,front,back,eave,rise,index)
    xx=x+half-1.77
    stairs(g,xx,2.25,front+2.7,back-2.5,y,loft)
    upper_floor(g,x,half,front,back,loft,xx,2.25,front+2.7,back-2.5)
    for d in (front+4.1,back-3.3):
        bench(g,x-2.8,d,y)
    signal(g,index,x-1.5,loft,back-3.05)
    fixture(g,x-1.83,front-.58,y+2.59)
    light(x-1.83,y+2.63,front-1.08,(1,.67,.33),12,25,9,True)
    light(x,y+2.7,front+5.2,(1,.71,.44),35,33,13)
    light(x-.8,loft+2.41,back-4.8,colors[index],39,45,13,True)
    chimney=x-half+1.5
    masonry(g,chimney,back-2,1.1,1.16,eave-.65,eave+3.8,True)
    box(g,trim,chimney,back-2,eave+3.8,1.4,1.4,.22)
    return g.build()


def append_rotated(target, authored, x, d, side):
    for mat,(verts,polys,smooths) in authored.groups.items():
        dest_verts,dest_polys,dest_normals=target.groups[mat]
        start=len(dest_verts)
        dest_verts.extend((x-side*v,-d+side*u,h) for u,v,h in verts)
        dest_polys.extend(tuple(start+i for i in f) for f in polys)
        dest_normals.extend(smooths)
    bpy.data.collections.remove(authored.collection)


def chapel_window(g,x,d,y,eave,side):
    half,base,shaft,peak=1.16,y+4.7,4.05,2.35
    local=Geometry("Chapel window bay")
    masonry(local,0,0,2*half,.70,y+.022,base-.012)
    arc=list(arch_curve(0,half,base+shaft,peak,12))
    solid(local,stone[1],arc+[(half,eave),(-half,eave)],-.348,.353)
    lancet(local,0,-.306,base,half-.025,shaft-.033,peak,2 if side<0 else 0)
    arch(local,0,.36,base,half-.021,base+shaft-.03,peak,.14,.19)
    append_rotated(g,local,x,d,side)


def chapel():
    x,half,front,back=-79,10.6,1.5,29.8
    y=floor_y
    eave=y+14.1
    g=Geometry("Ward chapel")
    portal(g,x,front,half,y,eave,1.77,y+3.1,2.25)
    # Clear the front and rear glass silhouettes above the aisle.
    rose(g,x,front-.42,y+10.1,2.48)
    masonry(g,x,back,half*2,.70,y,eave)
    volume(x,back,y,half*2,.70,eave-y)
    rose(g,x,back-.43,y+9.9,2.55)
    roof(g,x,half,front,back,eave,11,2)
    for d in (front,back):
        solid(g,stone[1],[(x-half,eave),(x+half,eave),(x,eave+11)],d-.30,d+.31)
    for side in (-1,1):
        xx=x+side*(half-.36)
        bays=(front+5.8,front+12,front+18.2,front+24.4)
        a=front+.40
        for d in bays:
            b=d-1.166
            masonry(g,xx,(a+b)/2,.695,b-a,y,eave,True)
            chapel_window(g,xx,d,y,eave,side)
            a=d+1.166
        b=back-.40
        masonry(g,xx,(a+b)/2,.695,b-a,y,eave,True)
        volume(xx,(front+back)/2,y,.70,back-front-.74,eave-y)
        for d in (front+3.1,front+9.3,front+15.5,front+21.7):
            buttress=xx+side*.94
            solid(g,trim,[(buttress-1.08,y-.065),(buttress+1.08,y-.065),
                          (buttress+side*.28,y+12.2),(buttress-side*.25,y+12.2)],d-.48,d+.48)
            beam(g,stone[2],(buttress,d,y+12.15),(buttress,d,y+14.2),.47,.03,8)
            if side==1:
                continue
            arch(g,x,d,y,7.1,y+7.5,5.4,.39,.41)
            for sx in (-1,1):
                fixture(g,x+sx*6.78,d-.27,y+3.16)
                light(x+sx*6.40,y+3.36,d-.96,(1,.70,.38),12,21,10)
        for d in bays:
            wash(xx-side*.91,y+7.50,d,(x-side*2.6,y+.15,d+1.2),
                 colors[2 if side<0 else 0],95,39,17,.57)
            bench(g,x+side*4.97,d-1.11,y)
    for dx in (-2.55,2.55):
        lancet(g,x+dx,back-.43,y+1,1.01,4.0,1.71,3)
    signal(g,3,x,y,back-4.1)
    light(x,y+4.7,back-6.8,(.83,1,.70),68,33,18,True)
    for t in (-1,1):
        xx=x+t*7.97
        masonry(g,xx,front+.62,3.1,3.8,y-.079,y+20.8,True)
        beam(g,slate[2],(xx,front+.62,y+20.7),(xx,front+.62,y+30.0),2.24,.045,8)
        beam(g,gold,(xx,front+.62,y+29.8),(xx,front+.62,y+31),.12,.05,8)
        volume(xx,front+.62,y,3.1,3.8,20.8)
    return g.build()


def chapel_distance_mesh():
    """Keep the twin spires and stained glass readable from outside the ward."""
    g=Geometry("Ward chapel distant")
    x,half,front,back=-79,10.6,1.5,29.8
    y=floor_y
    eave=y+14.1
    box(g,stone[1],x,(front+back)/2,(y+eave)/2,2*half,back-front+.61,eave-y)
    solid(g,slate[2],[(x-half-.54,eave-.063),(x+half+.54,eave-.063),(x,eave+11)],
          front-.55,back+.55)
    for d in (front-.43,back+.43):
        for i in range(12):
            a,b=i*pi/6,(i+1)*pi/6
            radius=2.49
            def point(angle,r):
                return x+r*cos(angle),y+10.05+r*sin(angle)
            solid(g,glass[i%5],[point(a+.006,.15),point(a+.006,radius),
                  point(b-.006,radius),point(b-.006,.15)],d-.14,d+.14)
        beam(g,trim,(x,d-.16,y+10.05),(x,d+.132,y+10.05),.19,.19,10)
    for sign in (-1,1):
        xx=x+sign*7.97
        box(g,stone[2],xx,front+.62,y+10.37,3.1,3.8,20.89)
        beam(g,slate[2],(xx,front+.62,y+20.69),(xx,front+.62,y+30.0),2.24,.045,8)
        beam(g,gold,(xx,front+.62,y+29.82),(xx,front+.62,y+31),.12,.05,8)
        for d in (4.6,10.8,17,23.2):
            buttress=x+sign*(half+.38)
            solid(g,trim,[(buttress-1.01,y-.04),(buttress+1.01,y-.04),
                   (buttress+sign*.23,y+12.2),(buttress-sign*.24,y+12.2)],d-.46,d+.46)
        for d in (7.3,13.5,19.7,25.9):
            # Embed the coloured panes slightly in the side wall.
            center=x+sign*(half+.035)
            shift=.023*(d-7.3)
            g.box(glass[2 if sign<0 else 0],(center,-d,y+7.72+shift),(.14,1.97,5.6))
    return g.build()


def bastion():
    x,half,front,back=-51.5,10.1,1.5,31.8
    y=floor_y
    loft,top=y+6.4,y+12.8
    g=Geometry("Ward bastion")
    portal(g,x,front,half,y,top,1.63,y+2.86,1.72)
    masonry(g,x,back,half*2,.66,y,top)
    volume(x,back,y,half*2,.66,top-y)
    for side in (-1,1):
        xx=x+side*(half-.33)
        masonry(g,xx,(front+back)/2,.64,back-front-.69,y,top-.038,True)
        volume(xx,(front+back)/2,y,.65,back-front-.68,top-y)
        for z in (front+1.9,back-1.9):
            tx=xx+side*.22
            beam(g,stone[2],(tx,z,y-.063),(tx,z,top+6.8),1.78,1.66,12)
            beam(g,trim,(tx,z,top+6.8),(tx,z,top+7.32),1.67,2.12,12)
            beam(g,slate[0],(tx,z,top+7.3),(tx,z,top+14.5),2.14,.035,12)
            volume(tx,z,y,3.01,3.01,top-y+7.3)
        for z in (front,back):
            box(g,trim,x+side*5.3,z,loft,.3,.82,11.93)
        for d in (front+7,front+15,front+23):
            fixture(g,xx-side*.51,d,y+3.8)
            fixture(g,xx-side*.51,d,loft+3.8)
            light(xx-side*1.00,y+3.8,d,(1,.65,.34),24,29,13)
            light(xx-side*1.00,loft+3.8,d,colors[0],24,25,13)
    lancet(g,x,front-.38,loft+1,.88,2.89,1.24,0)
    for a,b in ((y,loft),(loft,top)):
        for xi in (-3.45,3.45):
            lancet(g,x+xi,front-.42,a+1.14,.62,2.05,.83,1)
    start,end=front+3.7,back-3.25
    for xx,lo,hi,d0,d1 in ((x+half-2.17,y,loft,start,end),
                              (x-half+2.17,loft,top,end,start)):
        stairs(g,xx,2.7,d0,d1,lo,hi)
        upper_floor(g,x,half,front,back,hi,xx,2.7,d0,d1,stone[0] if hi==top else wood)
    for d in (front+.33,back-.33):
        box(g,stone[1],x,d,top+.50,half*2,.59,1)
        volume(x,d,top,half*2,.59,1.3)
        for i in range(9):
            box(g,trim,x+(i-4)*1.91,d,top+1.27,.94,.73,.58)
    for side in (-1,1):
        xx=x+side*(half-.32)
        box(g,stone[1],xx,(front+back)/2,top+.50,.57,back-front-1.55,1)
        volume(xx,(front+back)/2,top,.57,back-front-1.55,1.3)
        for i in range(11):
            box(g,trim,xx,front+4+i*2.23,top+1.27,.71,1.01,.58)
    signal(g,4,x,top,back-6)
    light(x,top+4.4,back-8.7,(1,.74,.41),68,119,24,True)
    return g.build()


def entry():
    g=Geometry("Ward gate bridge")
    for x in (-40.5,-36,-29,-22,-15,-8.1):
        d=-72.6
        for edge in (-1,1):
            fixture(g,x,d+edge*2.82,floor_y+1.65)
        light(x,floor_y+2.6,d,(1,.64,.28),12,23,10)
    # Twin pointed portals mark the bridge in both directions.
    for x,d in ((-44,-72.58),(-6.8,-72.58)):
        local=Geometry("Portal construction")
        arch(local,0,0,floor_y-.065,2.55,floor_y+3.7,2.38,.42,.92)
        append_rotated(g,local,x,d,1)
    return g.build()


def main():
    models.extend((terrace(),entry(),
        house(0,"Ward dyers house",-86,7.5,-47,-26),
        house(1,"Ward cartographers house",-67.7,7.6,-47,-26.6),
        house(2,"Ward chandlers house",-49.6,7.6,-47,-24.7),
        chapel(),bastion()))
    scene=bpy.context.scene
    scene.unit_settings.system="METRIC"
    bpy.context.preferences.filepaths.save_version=0
    for group in models:
        scene.collection.children.link(group)
        for ob in group.objects:
            ob.name=group.name+" - "+ob.data.materials[0].name
    distant=chapel_distance_mesh()
    scene.collection.children.link(distant)
    distant.hide_render=True
    distant.hide_viewport=True
    for ob in distant.objects:
        ob.name=distant.name+" - "+ob.data.materials[0].name
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type=="VIEW_3D":
                view=area.spaces.active
                view.region_3d.view_location=(-68,16,7)
                view.region_3d.view_distance=132
                view.region_3d.view_rotation=(.81,.44,.17,.34)
                view.shading.color_type="MATERIAL"
    bpy.ops.wm.save_as_mainfile(filepath=str(ASSETS/"CrownwatchWard.blend"))
    export([*models,distant],ASSETS/"CrownwatchWard.mesh")
    (ASSETS/"CrownwatchWard.layout").write_text("QXWARD2\n"+"\n".join(data)+"\n",encoding="ascii")
    print("Exported", len(models)+1, "ward groups")


if __name__=="__main__":
    main()
