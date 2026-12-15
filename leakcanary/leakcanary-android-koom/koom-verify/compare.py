"""Compares a published AAR with the one rebuilt from source.

    compare.py <published.aar> <rebuilt.aar> <label>

Exits 0 when every file is byte-identical, native libraries allowed to differ in their GNU build ID
only, and neither archive has entries that a reader could resolve differently from this script.
"""
import collections, struct, sys, zipfile

def zero_build_id(data):
    """Returns data with the NT_GNU_BUILD_ID descriptor zeroed, and how many notes were zeroed."""
    if data[:4] != b"\x7fELF":
        return data, 0
    is64 = data[4] == 2
    end = "<" if data[5] == 1 else ">"
    if is64:
        e_shoff, = struct.unpack_from(end + "Q", data, 0x28)
        e_shentsize, e_shnum, e_shstrndx = struct.unpack_from(end + "HHH", data, 0x3A)
    else:
        e_shoff, = struct.unpack_from(end + "I", data, 0x20)
        e_shentsize, e_shnum, e_shstrndx = struct.unpack_from(end + "HHH", data, 0x2E)
    out = bytearray(data)
    zeroed = 0
    for i in range(e_shnum):
        base = e_shoff + i * e_shentsize
        if is64:
            sh_type, = struct.unpack_from(end + "I", data, base + 4)
            sh_offset, sh_size = struct.unpack_from(end + "QQ", data, base + 0x18)
        else:
            sh_type, = struct.unpack_from(end + "I", data, base + 4)
            sh_offset, sh_size = struct.unpack_from(end + "II", data, base + 0x10)
        if sh_type != 7:  # SHT_NOTE
            continue
        pos = sh_offset
        while pos + 12 <= sh_offset + sh_size:
            namesz, descsz, ntype = struct.unpack_from(end + "III", data, pos)
            name_start = pos + 12
            desc_start = name_start + ((namesz + 3) & ~3)
            if ntype == 3 and data[name_start:name_start + namesz] == b"GNU\x00":
                out[desc_start:desc_start + descsz] = bytes(descsz)
                zeroed += 1
            pos = desc_start + ((descsz + 3) & ~3)
    return bytes(out), zeroed

def ambiguous_entries(z, side):
    """Entries a consumer could read differently from this script: repeated names, and directory
    entries that carry data. Reading by name only sees one of the repeated entries."""
    problems = []
    for name, count in sorted(collections.Counter(i.filename for i in z.infolist()).items()):
        if count > 1:
            problems.append(f"{name} appears {count} times in the {side} AAR")
    for info in z.infolist():
        if info.is_dir() and info.file_size:
            problems.append(f"directory entry {info.filename} in the {side} AAR has data")
    return problems

def main(published, rebuilt, label):
    ok = True
    with zipfile.ZipFile(published) as p, zipfile.ZipFile(rebuilt) as r:
        for problem in ambiguous_entries(p, "published") + ambiguous_entries(r, "rebuilt"):
            print(f"  FAIL {label}: {problem}"); ok = False
        p_names = {n for n in p.namelist() if not n.endswith("/")}
        r_names = {n for n in r.namelist() if not n.endswith("/")}
        for name in sorted(p_names - r_names):
            print(f"  FAIL {label}: {name} is published but not built from source"); ok = False
        for name in sorted(r_names - p_names):
            print(f"  FAIL {label}: {name} is built from source but not published"); ok = False
        for name in sorted(p_names & r_names):
            a, b = p.read(name), r.read(name)
            if a == b:
                print(f"  same      {label}: {name}")
                continue
            za, na = zero_build_id(a)
            zb, nb = zero_build_id(b)
            if na == 1 and nb == 1 and za == zb:
                print(f"  same*     {label}: {name}  (* except build ID)")
            else:
                print(f"  FAIL {label}: {name} differs"); ok = False
    return ok

if __name__ == "__main__":
    sys.exit(0 if main(*sys.argv[1:4]) else 1)
