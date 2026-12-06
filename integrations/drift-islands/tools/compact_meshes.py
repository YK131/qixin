
"""Compress model positions and normals for smaller Windows downloads."""
import struct
from pathlib import Path
import numpy as np

def convert(source: Path, dest: Path):
    with source.open("rb") as src, dest.open("wb") as out:
        assert src.read(8)==b"QXDRIFT2"
        out.write(b"QXDRIFT3")
        def unpack(fmt):
            chunk=src.read(struct.calcsize(fmt))
            return chunk,struct.unpack(fmt,chunk)
        def label():
            n=number()
            out.write(src.read(n))
        def number():
            blob,(n,)=unpack("<I")
            out.write(blob)
            return n
        for _ in range(number()):
            label()
            for _ in range(number()):
                label()
                header,(*_, vertices, index_count)=unpack("<6fII")
                out.write(header)
                old=np.frombuffer(src.read(vertices*24),dtype="<f4").reshape(-1,6)
                pos=old[:,:3]
                low=pos.min(axis=0)
                scale=np.maximum(pos.max(axis=0)-low,1e-5)
                out.write(struct.pack("<6f",*low,*scale))
                quant=np.round((pos-low)/scale*65535).clip(0,65535).astype("<u2")
                n=np.round((old[:,3:6]*.5+.5)*1023).clip(0,1023).astype("<u4")
                packed=n[:,0]|(n[:,1]<<10)|(n[:,2]<<20)
                out.write(quant.tobytes())
                out.write(packed.tobytes())
                raw=src.read(index_count*4)
                ids=np.frombuffer(raw,dtype="<u4")
                out.write(ids.astype("<u2").tobytes() if vertices<=65536 else raw)

if __name__=="__main__":
    from sys import argv
    convert(Path(argv[1]),Path(argv[2]))
