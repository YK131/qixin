"""Build editable creek models with Blender and export Wicked's mesh pack.

Run with Blender in background mode: blender -b -t 2 -P tools/build_woodland.py
"""
from array import array
from collections import defaultdict
from math import atan, cos, pi, sin, sqrt
from pathlib import Path
from random import Random
from struct import pack

import bpy
from mathutils import Vector

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "Assets"
rng = Random(3479)
materials = {}
properties = {}


def material(name, color, roughness, metal=0, emission=0, texture=None):
    mat = bpy.data.materials.new(name)
    mat.diffuse_color = (*color, 1)
    mat.use_nodes = True
    nodes = mat.node_tree.nodes
    principled = nodes.get("Principled BSDF")
    principled.inputs["Base Color"].default_value = (*color, 1)
    principled.inputs["Roughness"].default_value = roughness
    principled.inputs["Metallic"].default_value = metal
    principled.inputs["Emission Color"].default_value = (*color, 1)
    principled.inputs["Emission Strength"].default_value = emission
    if texture:
        image = nodes.new("ShaderNodeTexImage")
        image.image = bpy.data.images.load(str(ASSETS / texture), check_existing=True)
        image.image.pack()
        tint = nodes.new("ShaderNodeMixRGB")
        tint.blend_type = "MULTIPLY"
        tint.inputs[0].default_value = 1
        tint.inputs[1].default_value = (*color, 1)
        mat.node_tree.links.new(image.outputs["Color"], tint.inputs[2])
        mat.node_tree.links.new(tint.outputs[0], principled.inputs["Base Color"])
    if name == "Creek window glass":
        principled.inputs["Transmission Weight"].default_value = .87
        principled.inputs["IOR"].default_value = 1.46
    materials[name] = mat
    properties[name] = (*color, roughness, metal, emission)
    return name


def pack_texture(name):
    return "UltimateImmersion/" + name + ".png"


bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
stone = [material(f"Creek stone {i + 1}", col, .86, texture=pack_texture("stone_andesite"))
         for i, col in enumerate(((.52,.48,.39),(.62,.56,.45),(.45,.47,.39),(.56,.52,.46)))]
mortar = material("Creek mortar", (.18,.17,.14), .93, texture=pack_texture("stone_andesite"))
moss = material("Creek moss", (.34,.43,.21), .98, texture=pack_texture("grass_top"))
wood = material("Creek oak beams", (.37,.25,.15), .78, texture=pack_texture("planks_spruce"))
boards = [material(f"Creek plank {i + 1}", col, .73, texture=pack_texture("planks_spruce"))
          for i,col in enumerate(((.63,.46,.29),(.71,.53,.36),(.54,.36,.22)))]
plaster = material("Creek lime plaster", (.76,.69,.53), .89, texture=pack_texture("concrete_white"))
shingles = [material(f"Creek roof {i + 1}", col,.82, texture=pack_texture("stone_andesite"))
            for i,col in enumerate(((.22,.35,.28),(.29,.40,.31),(.20,.31,.25)))]
iron = material("Creek wrought iron", (.34,.37,.43), .29, .95, texture=pack_texture("iron_block"))
brass = material("Creek polished brass", (.82,.50,.20), .17, .94)
glass = material("Creek window glass", (.72,.86,.89), .11)
window = material("Creek warm panes", (.96,.66,.29), .51, emission=1.8)
blue = material("Creek blue lamp", (.16,.64,1), .33, emission=1.6)
rose = material("Creek violet lamp", (.72,.35,1), .35, emission=1.30)
bark = material("Creek Bark", (.57,.49,.36), .89, texture="bark_color.png")
leaves = [material(f"Creek leaves {i + 1}", col,.88, texture=pack_texture("ivy_leaves"))
          for i,col in enumerate(((.36,.53,.23),(.45,.62,.28),(.57,.72,.34)))]
fern_green = material("Creek fern", (.31,.52,.22), .90, texture=pack_texture("ivy_leaves"))


class Geometry:
    def __init__(self, label):
        self.collection = bpy.data.collections.new(label)
        self.groups = defaultdict(lambda: ([], [], []))

    def shape(self, mat, points, faces, smooth=False):
        verts, polys, smooths = self.groups[mat]
        start = len(verts)
        verts.extend(points)
        polys.extend(tuple(start + i for i in face) for face in faces)
        smooths.extend([smooth] * len(faces))

    def box(self, mat, center, dims, angle=0, slope=0):
        x,y,z = center
        w,d,h = (v*.5 for v in dims)
        points = []
        for px,py,pz in ((-w,-d,-h),(w,-d,-h),(w,d,-h),(-w,d,-h),
                         (-w,-d,h),(w,-d,h),(w,d,h),(-w,d,h)):
            px,pz = px*cos(slope)+pz*sin(slope), -px*sin(slope)+pz*cos(slope)
            points.append((x+px*cos(angle)-py*sin(angle),y+px*sin(angle)+py*cos(angle),z+pz))
        self.shape(mat, points, ((3,2,1,0),(4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)))

    def branch(self, mat, a, b, r1, r2, n=8):
        front = (Vector(b)-Vector(a)).normalized()
        lateral = front.cross(Vector((0,1,0)))
        if lateral.length < .01:
            lateral = front.cross(Vector((1,0,0)))
        lateral.normalize()
        up = front.cross(lateral)
        points = []
        for tip, radius in ((a,r1),(b,r2)):
            for i in range(n):
                t = i*2*pi/n
                points.append(Vector(tip)+radius*(cos(t)*lateral+sin(t)*up))
        self.shape(mat, points, [tuple(range(n-1,-1,-1)), tuple(range(n,2*n))] +
                   [(i,(i+1)%n,n+(i+1)%n,n+i) for i in range(n)], True)

    def build(self):
        for mat,(verts,faces,smooths) in self.groups.items():
            mesh = bpy.data.meshes.new(mat)
            mesh.from_pydata(verts, [], faces)
            mesh.materials.append(materials[mat])
            mesh.update()
            uv = mesh.uv_layers.new()
            for poly in mesh.polygons:
                poly.use_smooth = smooths[poly.index]
                leaf = mat in leaves or mat == fern_green
                axis = max(range(3), key=lambda i: abs(poly.normal[i]))
                for order, loop in enumerate(poly.loop_indices):
                    x,y,z = mesh.vertices[mesh.loops[loop].vertex_index].co
                    if leaf and len(poly.loop_indices)==4:
                        uv.data[loop].uv = ((.07,.07),(.93,.07),(.93,.93),(.07,.93))[order]
                    else:
                        u,v = ((y,z),(x,z),(x,y))[axis]
                        uv.data[loop].uv = (u*.67,v*.67)
            obj = bpy.data.objects.new(mat, mesh)
            self.collection.objects.link(obj)
        return self.collection


def window_frame(g, x, z, width, height, y=-2.92, lit=True):
    for side in (-1,1):
        g.box(wood,(x+side*width/2,y,z),(.12,.22,height+.19))
        g.box(wood,(x,y,z+side*height/2),(width,.22,.11))
    g.box(wood,(x,y-.05,z),(.067,.19,height))
    g.box(wood,(x,y-.05,z),(width,.19,.067))
    g.box(boards[2],(x,y-.14,z-height/2-.11),(width+.35,.42,.13))
    g.box(glass,(x,y+.031,z),(width-.06,.023,height-.08))
    if lit:
        g.box(window,(x,y+.16,z),(width-.17,.04,height-.16))


def cottage():
    g = Geometry("Creek cottage")
    g.box(mortar,(0,0,-.33),(7.10,6.10,.71))
    for side in (-1,1):
        for i in range(9):
            g.box(stone[i%4],(-3.21+i*.805,side*3.02,-.30),(.787,.21,.32))
        for i in range(7):
            g.box(stone[(i+2)%4],(side*3.51,-2.64+i*.88,-.30),(.21,.86,.32))
    for i in range(15):
        g.box(boards[i%3],(-3.36+i*.48,0,.051),(.477,5.94,.10))
    # Solid walls are assembled around separate door and window apertures.
    for x,w,y,depth in ((-2.16,2.63,-2.79,.24),(1.20,.73,-2.79,.24),(2.96,1.0,-2.79,.24)):
        g.box(plaster,(x,y,1.79),(w,depth,3.38))
    g.box(plaster,(0,-2.79,3.04),(1.71,.24,.88))
    g.box(wood,(0,-2.79,2.42),(1.71,.24,.38))
    g.box(plaster,(2.04,-2.79,.60),(1.05,.24,1.0))
    g.box(plaster,(2.04,-2.79,2.95),(1.05,.24,1.0))
    window_frame(g,2.03,1.79,1.11,1.38)
    for x in (-3.41,3.41):
        g.box(plaster,(x,.97,1.79),(.27,3.72,3.38))
        g.box(plaster,(x,-2.53,1.79),(.27,.63,3.38))
        g.box(plaster,(x,-1.24,.57),(.27,1.98,.94))
        g.box(plaster,(x,-1.24,2.91),(.27,1.98,1.14))
        for y in (-2.18,-1.24,-.30):
            g.box(wood,(x,y,1.67),(.22,.105,1.35))
        for z in (1.02,1.67,2.32):
            g.box(wood,(x,-1.24,z),(.22,1.88,.10))
        g.box(glass,(x,-1.24,1.67),(.021,1.84,1.20))
        g.box(window,(x-.16*(1 if x>0 else -1),-1.24,1.67),(.028,1.76,1.15))
    g.box(plaster,(0,2.80,1.79),(7,.26,3.38))
    for x in (-3.50,-.9,.90,3.5):
        g.box(wood,(x,-2.94,1.78),(.23,.26,3.43))
    for y in (-2.95,2.96):
        g.box(wood,(0,y,3.42),(7.22,.24,.24))
        g.shape(wood,((-3.47,y,3.52),(3.47,y,3.52),(0,y,5.42)),
                ((0,1,2),(2,1,0)))
        for side in (-1,1):
            g.branch(wood,(0,y-.02,5.42),(side*3.55,y-.02,3.47),.118,.118,4)
    window_frame(g,0,4.08,.86,.81,y=-3.16)
    for z in (2.23,.09):
        g.box(wood,(0,-2.92,z),(1.98,.23,.17))
    for side in (-1,1):
        g.box(wood,(side*.96,-2.93,1.18),(.22,.26,2.30))
        roof_angle = side*.49
        g.box(wood,(side*1.90,0,4.52),(4.35,6.71,.17),slope=roof_angle)
        for row in range(12):
            x = side*(.09+row*.316)
            for tile in range(12):
                y = -3.26+tile*.58+(row%2)*.18
                z = 5.62-abs(x)*.533
                g.box(shingles[rng.randrange(3)],(x,y,z),(.39,.57,.065),slope=roof_angle)
    g.box(wood,(0,.08,5.67),(.23,6.97,.19))
    g.box(stone[1],(-2.34,1.24,4.94),(.66,.77,2.67))
    g.box(stone[3],(-2.34,1.24,6.31),(.86,.97,.17))
    g.box(iron,(-2.34,1.24,6.44),(.6,.66,.11))
    for row in range(4):
        for col in range(2):
            g.box(mortar,(-2.54+col*.40,.837,5.16+row*.26),(.38,.026,.032))
    # A walkable porch, interior workbench, shelves, and metal stove.
    for i in range(9):
        g.box(boards[i%3],(-1.79+i*.447,-3.71,.028),(.442,1.73,.15))
    g.box(stone[2],(0,-4.63,-.15),(2.69,.48,.25))
    g.box(boards[1],(-1.93,.89,1.02),(1.97,1.07,.145))
    for x in (-2.74,-1.12):
        for y in (.49,1.29):
            g.box(wood,(x,y,.54),(.14,.14,.93))
    g.box(boards[1],(2.58,2.23,1.21),(1.39,.76,.12))
    g.box(boards[2],(2.58,2.23,.70),(1.39,.76,.12))
    for x in (2.02,3.15):
        g.box(wood,(x,2.23,.75),(.12,.83,1.45))
    g.box(iron,(-2.17,-.83,.66),(.81,.76,.93))
    g.box(iron,(-2.17,-.83,1.16),(.91,.87,.15))
    g.branch(iron,(-2.17,-.83,1.19),(-2.17,-.83,3.62),.11,.105,12)
    g.branch(brass,(-2.43,-1.23,.73),(-1.91,-1.23,.73),.025,.025,8)
    g.branch(brass,(-1.82,.86,1.09),(-1.82,.86,1.29),.12,.093,12)
    g.box(iron,(-1.81,.86,1.29),(.20,.19,.027))
    return g.build()


def door():
    g = Geometry("Creek hinged door")
    for i in range(5):
        x=.175+i*.335
        g.box(boards[i%3],(x,0,1.075),(.329,.126,2.09))
    for z in (.34,1.76):
        g.box(wood,(.84,-.073,z),(1.62,.09,.145))
        for x in (.17,1.49):
            g.branch(iron,(x,-.127,z),(x,-.175,z),.048,.039,8)
    g.box(wood,(.86,-.085,1.02),(.10,.10,1.91),slope=-.61)
    g.box(iron,(1.45,-.087,1.05),(.19,.08,.32))
    for side in (-1,1):
        g.branch(brass,(1.45,side*.11,1.10),(1.45,side*.23,1.10),.055,.062,12)
        g.branch(brass,(1.29,side*.23,1.10),(1.53,side*.23,1.10),.036,.036,10)
    return g.build()


def arch():
    g = Geometry("Creek stone arch")
    # Match the walkable arch profile in Game.cpp and keep the foundations below the riverbed.
    def deck_rise(x):
        return 1.43*max(0,1-(x/9.16)**2)

    def deck_slope(x):
        return atan(2*1.43*x/9.16**2)

    def arch_point(t, thick):
        return ((6.70+thick)*cos(t), -2.02+(2.93+thick*.71)*sin(t))

    for i in range(24):
        start=i*pi/24+.007
        end=(i+1)*pi/24-.007
        cross=[arch_point(start,0),arch_point(end,0),arch_point(end,.58),arch_point(start,.58)]
        pts=[(x,y,z) for y in (-1.84,1.84) for x,z in cross]
        g.shape(stone[i%4], pts, ((0,1,2,3),(7,6,5,4),(0,4,5,1),(1,5,6,2),(2,6,7,3),(3,7,4,0)))
    for row in range(8):
        z=-1.92+row*.42
        for i in range(24):
            x=-8.9+.77*i-(row%2)*.25
            outer_edge=-2.02+3.34*sqrt(max(0,1-(x/7.28)**2))
            top=deck_rise(x)
            if z-.21>top or (abs(x)<7.17 and z-.21<outer_edge-.05):
                continue
            height=min(.416,top-z+.21)
            for side in (-1,1):
                g.box(stone[(i+2*row)%4],(x,1.80*side,z-.21+height/2),(.759,.34,height),
                      angle=rng.uniform(-.035,.035))
    for x in (-8.65,8.65):
        g.box(mortar,(x,0,-1.15),(1.42,3.75,2.0))
    for i in range(23):
        x=(i-11)*.805
        g.box(mortar,(x,0,deck_rise(x)-.07),(.826,3.81,.26),slope=deck_slope(x))
        for j in range(5):
            g.box(stone[(i+j)%4],(x,-1.50+j*.748,deck_rise(x)+.075+rng.uniform(-.014,.014)),
                  (.800,.735,.101),slope=deck_slope(x))
    for side in (-1,1):
        for i in range(18):
            x=(i-8.5)*1.009
            rise=deck_rise(x)
            g.box(stone[i%4],(x,side*1.82,rise+.32),(1.005,.34,.42),slope=deck_slope(x))
            g.box(stone[(i+1)%4],(x,side*1.82,rise+.58),(1.008,.47,.12),slope=deck_slope(x))
            if i%4==1:
                g.box(moss,(x-.14,side*1.82,rise+.65),(.48,.32,.025),slope=deck_slope(x))
        for x in (-8.8,8.8):
            g.box(stone[1],(x,side*1.83,.49),(.55,.60,.73))
            g.box(stone[3],(x,side*1.83,.91),(.68,.74,.17))
    return g.build()


def leaf(g, position, size, mat):
    heading=rng.uniform(0,2*pi)
    along=Vector((cos(heading),sin(heading),rng.uniform(-.6,.6))).normalized()
    across=along.cross(Vector((0,0,1))).normalized()
    across.z=rng.uniform(-.35,.35)
    c=Vector(position)
    g.shape(mat,[c-along*size,c-across*size*.52,c+along*size,c+across*size*.52],[(0,1,2,3)])


def tree(label, variant):
    g=Geometry(label)
    center=Vector((0,0,-.24))
    segments=[]
    for i in range(8):
        t=i/7
        point=Vector((.64*sin(2.1*t+variant)*t,.43*sin(3*t)*t,t*10.5))
        if segments:
            g.branch(bark,center,point,.61*(1-(i-1)/8)**1.17,.61*(1-i/8)**1.17,12)
        segments.append(point)
        center=point
    for i in range(7):
        a=i*2*pi/7+variant
        edge=Vector((1.91*cos(a),1.91*sin(a),-.18))
        mid=edge*.48+Vector((0,0,.23))
        g.branch(bark,(0,0,.72),mid,.27,.14)
        g.branch(bark,mid,edge,.14,.036)
    for i in range(17):
        angle=2.40*i+variant
        t=i/16
        start=segments[3+int(t*4)]+Vector((0,0,.15))
        reach=(3.40-1.82*t)*rng.uniform(.81,1.17)
        end=start+Vector((reach*cos(angle),reach*sin(angle),1.3+.38*t))
        mid=start.lerp(end,.49)+Vector((.22,-.14,.28))
        g.branch(bark,start,mid,.18*(1-.42*t),.086)
        g.branch(bark,mid,end,.089,.023)
        for fan in range(5):
            theta=angle+(fan-2)*.54
            stem=mid.lerp(end,.27+.16*fan)
            tip=stem+Vector((1.20*cos(theta),1.20*sin(theta),rng.uniform(.2,1.16)))
            g.branch(bark,stem,tip,.037,.008,5)
            for _ in range(60):
                p=tip+Vector((rng.uniform(-1.13,1.13),rng.uniform(-1.07,1.07),rng.uniform(-.62,.82)))
                leaf(g,p,rng.uniform(.095,.235),leaves[rng.randrange(3)])
    return g.build()


def bank_rock(label, scale):
    g=Geometry(label)
    n=11
    points=[(0,0,-.13)]
    for row in range(4):
        for i in range(n):
            a=i*2*pi/n
            radius=(1.0 if row<2 else .74 if row==2 else .38)*rng.uniform(.78,1.19)
            points.append((scale*radius*cos(a),scale*.71*radius*sin(a),row*.22*scale+rng.uniform(-.14,.14)*scale))
    for row in range(3):
        for i in range(n):
            j=(i+1)%n
            g.shape(stone[rng.randrange(4)],[points[k] for k in (1+row*n+i,1+row*n+j,1+(row+1)*n+j,1+(row+1)*n+i)],[(0,1,2,3)])
    g.shape(moss,points[-n:], [tuple(range(n))])
    return g.build()


def fern():
    g=Geometry("Creek bank fern")
    for i in range(9):
        a=i*2*pi/9
        along=Vector((cos(a),sin(a),0))
        side=Vector((-sin(a),cos(a),0))
        for j in range(8):
            t=(j+1)/9
            root=along*t*.98+Vector((0,0,sin(pi*t*.73)*.56))
            for sign in (-1,1):
                tip=root+side*sign*(1-t)*.32+along*.25
                g.shape(fern_green,[root,root+along*.15-side*.02,tip,root+side*sign*.05],[(0,1,2,3)])
    return g.build()


def lantern(name, lens):
    g=Geometry(name)
    for z in (.02,.83):
        g.box(iron,(0,0,z),(.47,.47,.12))
    for x in (-.19,.19):
        for y in (-.19,.19):
            g.box(iron,(x,y,.43),(.045,.045,.78))
    g.box(lens,(0,0,.43),(.27,.27,.62))
    g.box(glass,(0,0,.43),(.36,.36,.70))
    g.branch(brass,(0,0,.84),(0,0,1.07),.067,.035,10)
    return g.build()


def metal_basin():
    g=Geometry("Creek metal basin")
    for i in range(24):
        a,b=i*2*pi/24,(i+1)*2*pi/24
        points=[(rad*cos(t),rad*sin(t),z) for rad,z,t in ((.40,.36,a),(.40,.36,b),(.66,.65,b),(.66,.65,a),(.59,.65,a),(.59,.65,b),(.35,.39,b),(.35,.39,a))]
        g.shape(brass,points,[(0,1,2,3),(3,2,5,4),(4,5,6,7)],True)
    g.branch(iron,(0,0,.02),(0,0,.38),.18,.17,16)
    g.box(rose,(0,0,.39),(.44,.44,.022))
    return g.build()


def export(models, path):
    def label(f,text):
        raw=text.encode("ascii")
        f.write(pack("<I",len(raw))+raw)

    def xyz(v):
        return v.x,v.z,-v.y

    with path.open("wb") as file:
        file.write(b"QXDRIFT4"+pack("<I",len(models)))
        for collection in models:
            label(file,collection.name)
            file.write(pack("<I",len(collection.objects)))
            for obj in collection.objects:
                mesh=obj.data
                mesh.calc_loop_triangles()
                mat=mesh.materials[0].name
                label(file,mat)
                vertices=array("f")
                indices=array("I")
                remap={}
                for tri in mesh.loop_triangles:
                    # Wicked's front faces use the opposite winding from Blender's.
                    a,b,c=tri.loops
                    for corner in (a,c,b):
                        normal=mesh.corner_normals[corner].vector
                        vert=mesh.vertices[mesh.loops[corner].vertex_index].co
                        u,v=mesh.uv_layers.active.data[corner].uv
                        key=(*xyz(vert),*xyz(normal),u,1-v)
                        index=remap.get(key)
                        if index is None:
                            index=len(remap)
                            remap[key]=index
                            vertices.extend(key)
                        indices.append(index)
                file.write(pack("<6fII",*properties[mat],len(vertices)//8,len(indices)))
                vertices.tofile(file)
                indices.tofile(file)


def main():
    models=[cottage(),door(),arch(),tree("Creek alder A",.4),tree("Creek alder B",2.8),
            bank_rock("Creek bank rock",1.4),bank_rock("Creek cobbles",.60),fern(),
            lantern("Creek arch lantern",blue),metal_basin(),lantern("Creek porch lantern",window)]
    export(models, ASSETS/"WoodlandCreek.mesh")
    preview=bpy.data.collections.new("Creek scene layout")
    scene.collection.children.link(preview)


    def instance(group, location, size=1, rotation=0):
        obj=bpy.data.objects.new(group.name,None)
        obj.instance_type="COLLECTION"
        obj.instance_collection=group
        obj.location=location
        obj.scale=(size,)*3
        obj.rotation_euler.z=rotation
        preview.objects.link(obj)


    instance(models[0],(13,5,.82))
    instance(models[1],(12.17,2.06,.82),rotation=.58)
    instance(models[2],(0,0,0))
    for i,(x,y) in enumerate(((-10,-12),(-13,2),(-9,11),(12,14),(14,-13),(17,0),(-15,16),(-16,-20),(10,21))):
        instance(models[3+i%2],(x,y,.12),.85+.27*rng.random(),rng.uniform(0,pi))
    for i in range(38):
        x=(-1 if i%2 else 1)*rng.uniform(5.8,12)
        y=rng.uniform(-19,19)
        instance(models[5+i%3],(x,y,.1),rng.uniform(.48,.95),rng.uniform(0,pi))
    instance(models[8],(-8.8,-1.83,1))
    instance(models[8],(8.8,-1.83,1))
    instance(models[9],(14.9,.39,.83))
    instance(models[10],(11.43,1.95,2.8),.46)
    for obj in bpy.context.view_layer.objects:
        obj.select_set(False)
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type=="VIEW_3D":
                area.spaces.active.region_3d.view_location=(2,0,2)
                area.spaces.active.region_3d.view_distance=32
                area.spaces.active.region_3d.view_rotation=(.84,.50,.10,.18)
                area.spaces.active.shading.color_type="MATERIAL"
    scene.world=bpy.data.worlds.new("Woodland skylight")
    bpy.ops.wm.save_as_mainfile(filepath=str(ASSETS/"WoodlandCreek.blend"))
    print("Saved Blender scene and exported",len(models),"mesh groups")


if __name__ == "__main__":
    main()
