"""Compare DEX descriptors in trusted APKs offline. Does not run plugin code.

Scope: direct non-platform method and field references, plus class patterns
published by Mihon. Does not check reflection, visibility or runtime behavior.
"""
from fnmatch import fnmatchcase
from pathlib import Path
import zipfile, struct, sys, re

def dex(data):

    def read(at):
        return struct.unpack_from('<I', data, at)[0]

    def table(at, n):
        return (read(at + 4) + n * i for i in range(read(at)))

    def string(at):
        while data[at] > 127:
            at += 1
        return data[at + 1:data.index(b'\x00', at + 1)].decode('utf8', 'replace')
    strings = [string(read(i)) for i in table(56, 4)]
    types = [strings[read(i)] for i in table(64, 4)]

    def items(i):
        if not i:
            return ()
        return tuple((types[t] for t in struct.unpack_from('<' + 'H' * read(i), data, i + 4)))
    protos = [(''.join(items(read(i + 8))), types[read(i + 4)]) for i in table(72, 12)]
    fields = []
    for i in table(80, 8):
        cls, t, n = struct.unpack_from('<HHI', data, i)
        fields.append((types[cls], strings[n], ('FIELD', types[t])))
    signatures = []
    for i in table(88, 8):
        cls, p, s = struct.unpack_from('<HHI', data, i)
        signatures.append((types[cls], strings[s], protos[p]))

    def u(at):
        n = 0
        for b in range(5):
            val = data[at]
            at += 1
            n |= (val & 127) << 7 * b
            if val < 128:
                return (at, n)
    classes = {}
    for i in table(96, 32):
        name = types[read(i)]
        supers = list(items(read(i + 12)))
        if read(i + 8) != 4294967295:
            supers.append(types[read(i + 8)])
        at = read(i + 24)
        methods = set()
        if at:
            at, f = u(at)
            at, g = u(at)
            at, d = u(at)
            at, v = u(at)
            for count in (f, g):
                m = 0
                for _ in range(count):
                    at, k = u(at)
                    m += k
                    at, _ = u(at)
                    methods.add(fields[m][1:])
            for count in (d, v):
                m = 0
                for _ in range(count):
                    at, k = u(at)
                    m += k
                    at, _ = u(at)
                    at, _ = u(at)
                    methods.add(signatures[m][1:])
        classes[name] = (supers, methods)
    return (classes, signatures + fields)

def apk(path):
    c = {}
    refs = set()
    with zipfile.ZipFile(path) as z:
        for f in z.namelist():
            if re.fullmatch('classes[0-9]*.dex', f):
                x, y = dex(z.read(f))
                c.update(x)
                refs.update(y)
    return (c, refs)

PLATFORM = ("Landroid/", "Ljava/", "Ljavax/", "Ldalvik/", "Lorg/xml/", "Lorg/json/", "[")


def resolves(host, owner, signature):
    queue = [owner]
    visited = set()
    while queue:
        name = queue.pop()
        if name in visited or name not in host:
            continue
        visited.add(name)
        parents, declared = host[name]
        if signature in declared:
            return True
        if signature[0] != "<init>":
            queue.extend(parents)
    return False


def check(host_file, extensions):
    host, _ = apk(host_file)
    rules = Path(__file__).resolve().parents[1] / "app/src/test/resources/mihon-extension-api.pro"
    patterns = [line.split(" class ")[1].split()[0] for line in rules.read_text().splitlines()
                if line.startswith("-keep")]
    absent = [item for item in patterns if not any(
        fnmatchcase(name, "L" + item.replace(".", "/") + ";") for name in host
    )]
    print(Path(host_file).name, len(patterns), "Mihon rules, missing:", absent)
    failed = bool(absent) or not patterns
    for path in extensions:
        classes, refs = apk(path)
        external = [(owner, name, proto) for owner, name, proto in refs
                    if owner not in classes and not owner.startswith(PLATFORM)]
        missing = sorted((owner, name, proto) for owner, name, proto in external
                         if not resolves(host, owner, (name, proto)))
        print(Path(path).name, len(external), "external references,", len(missing), "unresolved")
        for item in missing[:25]:
            print("  ", item)
        failed |= bool(missing) or not classes
    return int(failed)


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("Usage: python3 check_extensions.py Kare.apk [extension.apk ...]")
    sys.exit(check(sys.argv[1], sys.argv[2:]))
