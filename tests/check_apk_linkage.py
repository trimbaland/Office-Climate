"""Static method-linkage check over the FINAL packaged APK (all classes*.dex).

For every method reference in the DEX whose owner class is packaged in the APK,
resolve it through the class, its superclasses and its interfaces, as ART does.
A reference that cannot be resolved would throw NoSuchMethodError at runtime.

Exit status 1 if any reference to kotlin/ or kotlinx/ classes is unresolved
(the class of failure seen with Google Home SDK 17.12.0 + coroutines 1.10.2).
Other unresolved references are printed for review (optional library paths).

Usage: check_apk_linkage.py app.apk [--expect-fail]   (--expect-fail inverts, for the negative control)
"""
import struct, sys, zipfile

NO_INDEX = 0xFFFFFFFF
OBJECT = 'Ljava/lang/Object;'
OBJECT_METHODS = {'<init>()V', 'equals(Ljava/lang/Object;)Z', 'hashCode()I', 'toString()Ljava/lang/String;',
                  'getClass()Ljava/lang/Class;', 'notify()V', 'notifyAll()V', 'wait()V', 'wait(J)V', 'wait(JI)V',
                  'clone()Ljava/lang/Object;', 'finalize()V'}
STRICT_PREFIXES = ('Lkotlin/', 'Lkotlinx/')


def uleb(d, o):
    r = s = 0
    while True:
        b = d[o]; o += 1; r |= (b & 0x7F) << s; s += 7
        if b < 0x80:
            return r, o


def parse(d):
    u = lambda o: struct.unpack_from('<I', d, o)[0]
    h = lambda o: struct.unpack_from('<H', d, o)[0]
    strings = []
    for i in range(u(56)):
        _, o = uleb(d, u(u(60) + 4 * i))
        strings.append(d[o:d.index(b'\0', o)].decode('utf-8', 'replace'))
    types = [strings[u(u(68) + 4 * i)] for i in range(u(64))]

    def tlist(off):
        return [types[h(off + 4 + 2 * k)] for k in range(u(off))] if off else []

    protos = []
    for i in range(u(72)):
        o = u(76) + 12 * i
        protos.append('(' + ''.join(tlist(u(o + 8))) + ')' + types[u(o + 4)])
    methods = []
    for i in range(u(88)):
        o = u(92) + 8 * i
        methods.append((types[h(o)], strings[u(o + 4)] + protos[h(o + 2)]))
    classes = {}
    for i in range(u(96)):
        o = u(100) + 32 * i
        name = types[u(o)]
        sup = u(o + 8)
        declared = set()
        data = u(o + 24)
        if data:
            p = data
            counts = []
            for _ in range(4):
                v, p = uleb(d, p); counts.append(v)
            for _ in range(counts[0] + counts[1]):
                _, p = uleb(d, p); _, p = uleb(d, p)
            for c in counts[2:]:
                idx = 0
                for _ in range(c):
                    v, p = uleb(d, p); idx += v
                    _, p = uleb(d, p); _, p = uleb(d, p)
                    declared.add(methods[idx][1])
        classes[name] = (None if sup == NO_INDEX else types[sup], tlist(u(o + 12)), declared)
    return methods, classes


def main(apk, expect_fail=False):
    refs, classes, dupes = set(), {}, []
    with zipfile.ZipFile(apk) as z:
        for name in sorted(n for n in z.namelist() if n.startswith('classes') and n.endswith('.dex')):
            methods, cls = parse(z.read(name))
            refs.update(methods)
            for k, v in cls.items():
                if k in classes:
                    dupes.append(k)
                classes[k] = v

    memo = {}

    def resolve(c, sig):
        """True found, False provably absent, None unknown (hits a framework class)."""
        key = (c, sig)
        if key in memo:
            return memo[key]
        memo[key] = None
        if c == OBJECT:
            r = sig in OBJECT_METHODS
        elif c not in classes:
            r = None
        else:
            sup, ifaces, declared = classes[c]
            if sig in declared:
                r = True
            else:
                results = [resolve(x, sig) for x in ([sup] if sup else []) + ifaces]
                r = True if True in results else (None if None in results else False)
        memo[key] = r
        return r

    unresolved = sorted((c, s) for c, s in refs if not c.startswith('[') and c in classes and resolve(c, s) is False)
    strict = [x for x in unresolved if x[0].startswith(STRICT_PREFIXES)]
    checked = sum(1 for c, _ in refs if c in classes)
    print(f'{len(classes)} classes, {len(refs)} method refs, {checked} owned by packaged classes, '
          f'{len(unresolved)} unresolved, {len(strict)} unresolved in kotlin/kotlinx, {len(dupes)} duplicate classes')
    for c, s in unresolved[:200]:
        print(('STRICT ' if (c, s) in strict else 'other  ') + c[1:-1].replace('/', '.') + '.' + s)
    for k in dupes[:50]:
        print('DUPLICATE', k)
    failed = bool(strict or dupes)
    if expect_fail:
        if not strict:
            sys.exit('Negative control did NOT detect any kotlin/kotlinx linkage error: checker is not sensitive')
        print('Negative control correctly detected the linkage error(s) above')
        return
    if failed:
        sys.exit('APK linkage check FAILED')
    print('APK linkage check passed')


if __name__ == '__main__':
    main(sys.argv[1], '--expect-fail' in sys.argv[2:])
