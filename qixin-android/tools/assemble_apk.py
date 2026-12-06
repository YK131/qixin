"""Assemble the resource APK and Dalvik bytecode before zipalign and signing."""
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

resources, dex, output_path = map(Path, sys.argv[1:])
with ZipFile(resources) as source, ZipFile(output_path, "w") as output:
    for item in source.infolist():
        output.writestr(item.filename, source.read(item), compress_type=item.compress_type)
    output.write(dex, "classes.dex", compress_type=ZIP_DEFLATED)
