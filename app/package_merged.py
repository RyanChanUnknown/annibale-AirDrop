import os
import sys
import zipfile

base, out, our_dex, mia_dex, so_path, meta_dir, annibale_license, mia_license = sys.argv[1:9]

with zipfile.ZipFile(base, "r") as zin, zipfile.ZipFile(out, "w") as zout:
    for zi in zin.infolist():
        data = zin.read(zi.filename)
        zout.writestr(zi, data)

    def add_file(path, arcname, compression=zipfile.ZIP_DEFLATED):
        with open(path, "rb") as f:
            data = f.read()
        zi = zipfile.ZipInfo(arcname, date_time=(2026, 12, 17, 0, 0, 0))
        zi.compress_type = compression
        zi.external_attr = 0o644 << 16
        zout.writestr(zi, data)

    add_file(our_dex, "classes.dex")
    add_file(mia_dex, "classes2.dex")
    add_file(so_path, "lib/arm64-v8a/libdexkit.so", zipfile.ZIP_STORED)
    for name in ("java_init.list", "module.prop", "scope.list"):
        add_file(os.path.join(meta_dir, "META-INF", "xposed", name),
                 "META-INF/xposed/" + name)
    add_file(annibale_license, "META-INF/licenses/annibale-AirDrop-GPL-2.0.txt")
    add_file(mia_license, "META-INF/licenses/MiAirDrop-GPL-3.0.txt")

print("packaged", out, os.path.getsize(out))
