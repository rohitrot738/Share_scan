"""For each hi+Latn config in an APK's resources.arsc: its size and localeScriptWasComputed byte (config offset 52)."""
import struct, sys, zipfile
d = zipfile.ZipFile(sys.argv[1]).read('resources.arsc')
seen = set()
pos = d.find(b'Latn')
while pos != -1:
    cfg = pos - 36
    if d[cfg + 8:cfg + 10] == b'hi':
        size = struct.unpack_from('<I', d, cfg)[0]
        seen.add((size, d[cfg + 52] if size > 52 else None))
    pos = d.find(b'Latn', pos + 1)
print('hi-Latn configs (size, scriptWasComputed):', sorted(seen))
