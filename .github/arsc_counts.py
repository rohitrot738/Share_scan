"""Temporary: counts present entries per (type, config) in an APK resource table, for default, en, hi and hi-Latn."""
import struct, sys, zipfile
d = zipfile.ZipFile(sys.argv[1]).read('resources.arsc')
def u16(o): return struct.unpack_from('<H', d, o)[0]
def u32(o): return struct.unpack_from('<I', d, o)[0]
# Table header, then the global string pool, then packages.
pos = u16(2)  # table header size
pos += u32(pos + 4)  # skip global string pool
counts = {}
while pos < len(d):
    ctype, hsize, size = u16(pos), u16(pos + 2), u32(pos + 4)
    if ctype == 0x0200:  # package
        # typeStrings offset at +268
        type_strings = pos + u32(pos + 268)
        # parse type string pool names
        sc = u32(type_strings + 8); flags = u32(type_strings + 16); sstart = u32(type_strings + 20)
        utf8 = flags & (1 << 8)
        names = []
        for i in range(sc):
            off = type_strings + sstart + u32(type_strings + u16(type_strings + 2) + 4 * i)
            if utf8:
                n = d[off + 1]; off += 2
                if d[off - 1] & 0x80: off += 1
                n2 = d[off - 1] if not (d[off-1] & 0x80) else 0
                names.append(d[off:off + 40].split(b'\0')[0].decode('utf-8', 'replace'))
            else:
                n = u16(off); names.append(d[off + 2:off + 2 + 2 * n].decode('utf-16le'))
        p = pos + hsize
        end = pos + size
        while p < end:
            t, th, ts = u16(p), u16(p + 2), u32(p + 4)
            if t == 0x0201:
                tid = d[p + 8]; tflags = d[p + 9]; ecount = u32(p + 12)
                cfg = p + 20
                lang = d[cfg + 8:cfg + 10]; script = d[cfg + 36:cfg + 40]
                other = d[cfg + 10:cfg + 36] != bytes(26)
                key = (names[tid - 1], lang.decode('latin1').strip('\0') + ('-' + script.decode('latin1').strip('\0') if script.strip(b'\0') else ''), other)
                if tflags & 1:  # sparse: ecount entries present
                    present = ecount
                else:
                    offs = p + th
                    present = sum(1 for i in range(ecount) if u32(offs + 4 * i) != 0xFFFFFFFF)
                counts[key] = counts.get(key, 0) + present
            p += ts
    pos += size
for (tname, loc, other), n in sorted(counts.items()):
    if tname in ('string', 'plurals') and not other and loc in ('', 'en', 'hi', 'hi-Latn'):
        print(f'{tname:8} {loc or "default":8} {n}')
