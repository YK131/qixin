
"""Build higher-resolution island props and the explorer, with matching collision volumes."""
from collections import defaultdict
from math import atan2, cos, hypot, pi, sin, sqrt, tau
from random import Random


ISLANDS = ("Pine", "Falls", "Ruins", "Summit")
RADII = ((24, 21), (23, 20), (26, 23), (20, 18))
RIVERS = (
    ((-17, 4.6), (-12, 3.2), (-6, 2.6), (-1, 3.8), (5, 3.9), (11, 2.3), (16, 0.2), (22.9, 1.6)),
    ((-16, -4.1), (-11, -3.7), (-5, -0.4), (1, 0.3), (6, 1.8), (10, 5.2), (14.1, 6.5), (18.06, 7.1)),
    ((-18, -6.7), (-12, -6.8), (-6, -4.3), (-1, -4.5), (4, -6.6), (10, -8.7), (18, -8.4), (22.6, -9.0)),
    (),
)
CLEAR = (
    ((-9, 0, 4.5), (5.4, 6.8, 2), (15, -2.6, 2)),
    ((-8.5, 0, 3), (-2.5, -6.2, 2), (11, 4.8, 2)),
    ((-9, 0, 3), (-2, 5.6, 2), (10, -2.9, 2), (3, 0, 6.2)),
    ((-8, 0, 3), (7, 0, 5.6)),
)
NEW_MATERIALS = {
    "PineNeedlesLight": ((.065, .147, .044), .82, 0, 0),
    "PineNeedlesShade": ((.028, .087, .046), .89, 0, 0),
    "PineNeedlesGold": ((.093, .155, .040), .87, 0, 0),
    "SpruceBark": ((.115, .072, .039), .87, 0, 0),
    "YoungBark": ((.169, .114, .066), .86, 0, 0),
    "GrassFresh": ((.168, .255, .068), .93, 0, 0),
    "GrassGold": ((.31, .273, .091), .94, 0, 0),
    "GrassShade": ((.076, .166, .070), .93, 0, 0),
    "TrailSoil": ((.277, .194, .110), .94, 0, 0),
    "RockLichen": ((.221, .243, .149), .88, 0, 0),
    "PilotJacket": ((.046, .143, .164), .76, 0, 0),
    "PilotLining": ((.52, .277, .075), .76, 0, 0),
    "PilotPants": ((.063, .075, .082), .88, 0, 0),
    "PilotCanvas": ((.262, .166, .092), .88, 0, 0),
    "PilotSkin": ((.45, .239, .141), .62, 0, 0),
    "PilotRubber": ((.023, .020, .018), .92, 0, 0),
    "PilotStitch": ((.62, .49, .28), .87, 0, 0),
}


def normalize(v):
    size = sqrt(sum(a*a for a in v))
    return tuple(a/size for a in v) if size > 1e-8 else (0, 1, 0)


def cross(a, b):
    return (a[1]*b[2] - a[2]*b[1], a[2]*b[0] - a[0]*b[2], a[0]*b[1] - a[1]*b[0])


def subtract(a, b):
    return tuple(x-y for x, y in zip(a, b))


class Geometry:
    def __init__(self):
        self.parts = defaultdict(lambda: ([], []))

    def add(self, material, positions, indices, normals=None):
        vertices, faces = self.parts[material]
        offset = len(vertices)//6
        if normals is None:
            sums = [[0, 0, 0] for _ in positions]
            for a, b, c in zip(indices[::3], indices[1::3], indices[2::3]):
                n = cross(subtract(positions[b], positions[a]), subtract(positions[c], positions[a]))
                for index in (a, b, c):
                    for axis in range(3):
                        sums[index][axis] += n[axis]
            normals = [normalize(value) for value in sums]
        for position, normal in zip(positions, normals):
            vertices.extend(position)
            vertices.extend(normal)
        faces.extend(index + offset for index in indices)

    def strip(self, material, rings):
        count = len(rings[0])
        positions = [p for ring in rings for p in ring]
        indices = []
        for row in range(len(rings) - 1):
            for j in range(count):
                a = row*count + j
                b = row*count + (j+1) % count
                indices.extend((a, a+count, b, b, a+count, b+count))
        self.add(material, positions, indices)

    def shape(self, material, center, radii, sides=16, rows=10, turn=0, seed=0, angular=0):
        """A smooth, outlined rock, foliage cluster, or tailored clothing part."""
        cx, cy, cz = center
        rx, ry, rz = radii
        c, s = cos(turn), sin(turn)
        positions, indices = [], []
        for row in range(rows+1):
            lat = -pi/2 + pi*row/rows
            for side in range(sides):
                lon = side*tau/sides
                wave = 1 + angular*(.53*sin(3*lon + seed + 2*lat) + .34*cos(5*lon - 3*lat + seed)
                                    + .21*sin(9*lon + lat*5 + seed))
                lx, lz = rx*cos(lat)*cos(lon)*wave, rz*cos(lat)*sin(lon)*wave
                ly = ry*sin(lat)*(1 + angular*.2*cos(3*lon+seed)*cos(lat))
                positions.append((cx+c*lx-s*lz, cy+ly, cz+s*lx+c*lz))
        for row in range(rows):
            for side in range(sides):
                a, b = row*sides + side, row*sides + (side+1) % sides
                if row:
                    indices.extend((a, a+sides, b))
                if row < rows-1:
                    indices.extend((b, a+sides, b+sides))
        self.add(material, positions, indices)

    def branch(self, material, a, b, r0, r1, sides=8, seed=0):
        direction = normalize(subtract(b, a))
        u = normalize(cross(direction, (0, 0, 1) if abs(direction[2]) < .9 else (1, 0, 0)))
        v = cross(u, direction)
        rings = []
        for t, radius in ((0, r0), (.6, r0*.36+r1*.64), (1, r1)):
            rings.append([
                tuple(
                    a[k] + (b[k]-a[k])*t + radius*(1+.12*sin(j*2.6+seed))*
                    (u[k]*cos(j*tau/sides) + v[k]*sin(j*tau/sides))
                    for k in range(3)
                )
                for j in range(sides)
            ])
        self.strip(material, rings)

    def release(self):
        return [(name, vertices, indices) for name, (vertices, indices) in self.parts.items()]


def cliff_detail(parts):
    """Subdivide rock walls and add ledges while keeping the walkable rim intact."""
    for material, vertices, faces in parts:
        points = [tuple(vertices[i:i+3]) for i in range(0,len(vertices),6)]
        normals = [tuple(vertices[i+3:i+6]) for i in range(0,len(vertices),6)]
        if not any(point[1] < -.02 for point in points):
            yield material, vertices, faces
            continue
        output = []
        indices = []
        midpoints = {}

        def split(a,b):
            key = (min(a,b),max(a,b))
            if key not in midpoints:
                midpoints[key] = len(points)
                points.append(tuple((x+y)*.5 for x,y in zip(points[a],points[b])))
                normals.append(normalize(tuple(x+y for x,y in zip(normals[a],normals[b]))))
            return midpoints[key]

        for a,b,c in zip(faces[::3],faces[1::3],faces[2::3]):
            ab,bc,ca = split(a,b), split(b,c), split(c,a)
            indices.extend((a,ab,ca,ab,b,bc,ca,bc,c,ab,bc,ca))
        for point, normal in zip(points,normals):
            x,y,z = point
            angle = atan2(z,x)
            fade = min(1,max(0,(-y-.08)*.8))
            radial = .34*sin(y*2.6+sin(angle*7)*1.8) + .20*sin(angle*30+y*.77) + .13*cos(angle*61+y*2.9)
            x+=cos(angle)*radial*fade
            z+=sin(angle)*radial*fade
            y+=sin(angle*13+y*1.5)*fade*.13
            output.extend((x,y,z,*normal))
        yield material, output, indices


def near_river(index, x, z, margin):
    for a, b in zip(RIVERS[index], RIVERS[index][1:]):
        dx, dz = b[0]-a[0], b[1]-a[1]
        t = min(1, max(0, ((x-a[0])*dx+(z-a[1])*dz)/(dx*dx+dz*dz)))
        if hypot(x-a[0]-t*dx, z-a[1]-t*dz) < margin:
            return True
    return False


def make_pine(mesh, x, z, height, rng):
    turn = rng.random()*tau
    lean = rng.uniform(-.26, .26)
    trunk = height*rng.uniform(.038, .051)
    mesh.branch("SpruceBark", (x, -.08, z), (x+lean, height*.58, z), trunk, trunk*.53, 13, turn)
    mesh.branch("YoungBark", (x+lean, height*.58, z), (x+lean*.54, height*.96, z+.08),
                trunk*.55, .015, 9, turn)
    for i in range(6):
        a = turn+i*tau/6
        mesh.branch("SpruceBark", (x, .25, z), (x+cos(a)*trunk*2.7, .03, z+sin(a)*trunk*2.7),
                    trunk*.36, .025, 7, a)
    for layer in range(7):
        level = .32 + layer*.088
        radius = height*(.27*(1-level)+.05)*rng.uniform(.91, 1.12)
        branches = 7 if layer < 5 else 5
        for j in range(branches):
            yaw = turn + j*tau/branches + layer*.83 + rng.uniform(-.19, .19)
            dx, dz = cos(yaw), sin(yaw)
            yc = height*level + rng.uniform(-.15, .15)
            length = radius * rng.uniform(.72, 1.14)
            bx = x+lean*level
            tip = (bx+dx*length, yc-height*.034, z+dz*length)
            mesh.branch("YoungBark", (bx, yc+.04, z), tip, max(.018, trunk*.22*(1-level)), .008, 6, yaw)
            make_needle_fans(mesh, tip, yaw, height, length)
            for lobe in range(3):
                along = (.34 + .26*lobe)*length
                w = length*(.22 - .043*lobe)
                cy = yc+(.05-.064*lobe)*height + rng.uniform(-.02, .05)
                material = rng.choice(("PineNeedlesShade", "PineNeedlesLight", "PineNeedlesLight", "PineNeedlesGold"))
                mesh.shape(material, (bx+dx*along, cy, z+dz*along),
                           (length*(.36-.065*lobe), height*(.059-.011*lobe), w), 8, 4, yaw, yaw+lobe, .32)
    mesh.shape("PineNeedlesLight", (x+lean*.63, height*.94, z+.04),
               (height*.069, height*.135, height*.061), 16, 9, turn, turn, .28)
    return trunk


def make_needle_fans(mesh, origin, yaw, height, branch_length):
    points, faces = [], []
    x, y, z = origin
    for i in range(7):
        ray = yaw + (i-3)*.24
        side = 1 if i%2 else -1
        dx, dz = cos(ray), sin(ray)
        stem = (.22+.045*(3-abs(i-3))) * branch_length
        width = .023+.009*(1-abs(i-3)/3)
        end = (x+dx*stem, y+height*(.030*side-.012), z+dz*stem)
        start = (x-dx*stem*.23, y+height*.025, z-dz*stem*.23)
        mid = (x+dx*stem*.51, (start[1]+end[1])*.5+.012, z+dz*stem*.51)
        a = len(points)
        points.extend((start,(mid[0]-dz*width,mid[1],mid[2]+dx*width),
                        (mid[0]+dz*width,mid[1],mid[2]-dx*width), end))
        faces.extend((a,a+1,a+2,a+1,a+3,a+2))
    mesh.add("PineNeedlesLight",points,faces)


def rock(mesh, x, z, size, rng):
    sx, sz = size*rng.uniform(.78, 1.24), size*rng.uniform(.67, 1.13)
    height = size*rng.uniform(.55, 1.02)
    material = rng.choice(("Slate", "Basalt", "Strata", "RockLichen", "RockLichen"))
    mesh.shape(material, (x, height*.32, z), (sx, height*.68, sz),
               16, 8, 0, rng.random()*tau, .24)
    return sx, sz, height


def grass(mesh, x, z, size, rng, dry=False):
    material = "GrassGold" if dry else rng.choice(("GrassFresh", "GrassShade", "GrassFresh"))
    positions, triangles = [], []
    for _ in range(rng.randint(3, 6)):
        a = rng.random()*tau
        dx, dz = cos(a), sin(a)
        height = size*rng.uniform(.61, 1.10)
        width = rng.uniform(.014, .028)
        bx, bz = x+rng.uniform(-.085, .085), z+rng.uniform(-.085, .085)
        bend = rng.uniform(.03, .14)
        n = len(positions)
        positions.extend((
            (bx-dz*width, .005, bz+dx*width), (bx+dz*width, .005, bz-dx*width),
            (bx+dx*bend*.35-dz*width*.72, height*.58, bz+dz*bend*.35+dx*width*.72),
            (bx+dx*bend*.35+dz*width*.72, height*.58, bz+dz*bend*.35-dx*width*.72),
            (bx+dx*bend, height, bz+dz*bend),
        ))
        triangles.extend((n, n+1, n+2, n+1, n+3, n+2, n+2, n+3, n+4))
    mesh.add(material, positions, triangles)


def flowers(mesh, x, z, rng):
    for _ in range(2):
        bx, bz = x+rng.uniform(-.14, .14), z+rng.uniform(-.16, .16)
        height = rng.uniform(.19, .34)
        mesh.branch("GrassShade", (bx, .015, bz), (bx+.035, height, bz), .012, .007, 5)
        material = rng.choice(("Flower", "Ivory", "GrassGold"))
        for i in range(5):
            a = i*tau/5
            mesh.shape(material, (bx+.035+.042*cos(a), height, bz+.042*sin(a)),
                       (.049, .018, .023), 6, 3, a)
        mesh.shape("Gold", (bx+.035, height+.01, bz), (.029,.021,.029), 6, 3)


def landscape(index):
    rng = Random(93141+index)
    mesh, colliders = Geometry(), []
    tx, tz = RADII[index]
    used = []
    focal = [(-5.2, 7.4), (2.2, 8.1), (10, 7.0), (-8, -5.8)] if index == 0 else []

    def blocked(x, z, margin):
        return any(hypot(x-a, z-b) < r+margin for a, b, r in CLEAR[index])

    for i in range(400):
        theta = rng.random()*tau
        radius = sqrt(rng.random())*.87
        x, z = focal[i] if i < len(focal) else (tx*radius*cos(theta), tz*radius*sin(theta))
        if abs(z) < 4.25 or blocked(x, z, .42) or near_river(index, x, z, 2.8):
            continue
        if any(hypot(x-a,z-b) < 3.3 for a,b in used):
            continue
        used.append((x,z))
        height = rng.uniform(4.1, 7.1)
        trunk = make_pine(mesh, x, z, height, rng)
        colliders.append((index, "E", x, -.05, z, trunk*.98, trunk*.98, height*.88))
        colliders.append((index, "E", x, height*.37, z, height*.14, height*.14, height*.64))
        if len(used) == (34 if index != 3 else 22):
            break

    for i in range(118):
        theta = rng.random()*tau
        radius = sqrt(rng.random())*.91
        x,z = tx*radius*cos(theta), tz*radius*sin(theta)
        if blocked(x, z, .22) or near_river(index, x, z, 2.4):
            continue
        size = rng.uniform(.23,.98) if abs(z)>2.5 else rng.uniform(.12,.30)
        sx, sz, h = rock(mesh, x, z, size, rng)
        if h > .36:
            colliders.append((index, "E", x, -.07, z, sx*.80, sz*.80, h*.91))

    for i in range(3450):
        theta = rng.random()*tau
        radius = sqrt(rng.random())*.92
        x,z = tx*radius*cos(theta), tz*radius*sin(theta)
        if near_river(index, x, z, (2.55 if index==1 else 1.77)) or blocked(x, z, -.60):
            continue
        if abs(z + .70*sin(x*.32)) < .80 and rng.random() < .97:
            continue
        grass(mesh, x, z, rng.uniform(.12, .34), rng, dry=rng.random()<.16)
        if rng.random() < .023:
            flowers(mesh, x, z, rng)

    return mesh.release(), colliders


def explorer():
    mesh = Geometry()
    def shape(mat, center, radii):
        mesh.shape(mat, center, radii, 24, 14)
    shape("PilotJacket", (.005,.84,0), (.205,.318,.281))
    shape("PilotJacket", (.010,1.036,0), (.192,.105,.259))
    shape("PilotPants", (0,.54,0), (.173,.132,.229))
    shape("PilotLining", (.0,1.109,0), (.16,.080,.151))
    shape("PilotJacket", (-.02,1.142,0), (.221,.136,.194))
    shape("PilotSkin", (.065,1.409,0), (.153,.194,.154))
    shape("PilotSkin", (.211,1.385,0), (.035,.038,.035))
    shape("PilotCanvas", (.003,1.491,0), (.214,.151,.208))
    shape("PilotCanvas", (.065,1.516,0), (.218,.160,.188))
    shape("PilotLining", (.11,1.458,0), (.212,.026,.182))
    shape("PilotCanvas", (.164,1.475,0), (.172,.019,.166))
    shape("PilotCanvas", (-.220,.796,0), (.166,.283,.237))
    shape("PilotCanvas", (-.295,.774,0), (.111,.191,.195))
    shape("PilotLining", (-.29,.953,0), (.11,.068,.211))
    shape("PilotLining", (-.288,.557,0), (.117,.059,.221))
    for side in (-1,1):
        z = side*.121
        mesh.branch("PilotPants", (-.024,.62,z), (.010,.31,z*1.15), .121,.091,18)
        mesh.branch("PilotPants", (.010,.31,z*1.15), (.006,.131,z*1.2), .094,.068,18)
        shape("Leather", (.06,.111,z*1.235), (.168,.104,.092))
        shape("PilotRubber", (.061,.040,z*1.235), (.177,.037,.096))
        for toe in range(3):
            x = .070+toe*.027
            mesh.branch("PilotStitch", (x,.194,z*1.23-.041), (x+.010,.195,z*1.23+.041), .008,.008,5)
        shoulder = (0,1.001,.236*side)
        elbow = (.038,.805,.312*side)
        hand = (.093,.648,.306*side)
        shape("PilotJacket", shoulder, (.136,.135,.111))
        mesh.branch("PilotJacket", shoulder, elbow, .106,.076,16)
        mesh.branch("PilotJacket", elbow, hand, .079,.063,16)
        shape("PilotLining", (.087,.666,.307*side), (.062,.028,.066))
        shape("PilotSkin", (.101,.622,.306*side), (.061,.056,.058))
        mesh.branch("PilotLining", (-.247,1.021,.132*side), (.091,1.068,.168*side), .020,.021,8)
        mesh.branch("PilotLining", (.091,1.068,.168*side), (.175,.742,.153*side), .021,.017,8)
        mesh.branch("PilotRubber", (-.397,.653,.105*side), (-.406,.889,.12*side), .015,.019,8)
        shape("Gold", (-.419,.83,.12*side), (.013,.020,.018))
    mesh.branch("PilotStitch", (.190,.618,0), (.218,1.032,0), .006,.007,8)
    return mesh.release()
