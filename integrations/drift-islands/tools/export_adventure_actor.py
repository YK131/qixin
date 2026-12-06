"""Split the existing Naidan mesh into a body and independently animated hands."""
from pathlib import Path
from struct import pack, unpack
import numpy as np

assets=Path(__file__).resolve().parents[1]/"Assets"


def label(f):
    size=unpack("<I",f.read(4))[0]
    return f.read(size).decode("ascii")


def write_name(f,name):
    data=name.encode("ascii")
    f.write(pack("<I",len(data))+data)


def island_parts(vertices,indices):
    connected=np.arange(len(vertices),dtype=np.int32)

    def root(index):
        while index!=connected[index]:
            connected[index]=connected[connected[index]]
            index=connected[index]
        return index

    for a,b,c in indices:
        u,v,w=root(a),root(b),root(c)
        connected[v]=u
        connected[w]=u
    for i in range(len(connected)):
        connected[i]=root(i)
    return [indices[connected[indices[:,0]]==i] for i in np.unique(connected)]


def subset(vertices,indices):
    used,remap=np.unique(indices,return_inverse=True)
    return vertices[used],remap.astype("<u4").reshape(-1,3)


def main():
    body=[]
    hands=[]
    with (assets/"Naidan.mesh").open("rb") as f:
        if f.read(12)!=b"QXDRIFT2"+pack("<I",1) or label(f)!="Naidan original":
            raise ValueError("Expected the original Naidan mesh")
        for _ in range(unpack("<I",f.read(4))[0]):
            name=label(f)
            *surface,vertex_count,index_count=unpack("<6fII",f.read(32))
            vertices=np.frombuffer(f.read(vertex_count*24),"<f4").reshape(-1,6)
            indices=np.frombuffer(f.read(index_count*4),"<u4").reshape(-1,3)
            if name!="Naidan warm yellow":
                body.append((name,surface,vertices,indices))
                continue
            pieces=sorted(island_parts(vertices,indices),key=len,reverse=True)
            if len(pieces)!=3:
                raise ValueError(f"Expected the body and two hands, got {len(pieces)} parts")
            p,i=subset(vertices,pieces[0])
            body.append((name,surface,p,i))
            for p,i in (subset(vertices,piece) for piece in pieces[1:]):
                center=(p[:,:3].min(axis=0)+p[:,:3].max(axis=0))/2
                side="Right" if center[2]<0 else "Left"
                hands.append((f"Naidan {side} hand",[(name,surface,p,i)]))
                print(side,"hand center",center.tolist())
    if len({label for label,_ in hands})!=2:
        raise ValueError("Hand sides are ambiguous")
    with (assets/"AdventureActor.mesh").open("wb") as f:
        f.write(b"QXDRIFT2"+pack("<I",3))
        for name,pieces in [("Naidan adventurer",body),*hands]:
            write_name(f,name)
            f.write(pack("<I",len(pieces)))
            for mat,values,verts,indices in pieces:
                write_name(f,mat)
                f.write(pack("<6fII",*values,len(verts),indices.size))
                verts.tofile(f)
                indices.tofile(f)


if __name__=="__main__":
    main()
