"""Reject APKs without the static interface method required by SDK 17.12.0."""
import sys, zipfile, struct
found=False
with zipfile.ZipFile(sys.argv[1]) as z:
    for name in z.namelist():
        if not name.endswith('.dex'): continue
        d=z.read(name)
        u=lambda o:struct.unpack_from('<I',d,o)[0]
        h=lambda o:struct.unpack_from('<H',d,o)[0]
        def leb(o):
            a=s=0
            while True:
                b=d[o];o+=1;a|=(b&127)<<s;s+=7
                if b<128:return a,o
        strings=[]
        for i in range(u(56)):
            _,o=leb(u(u(60)+4*i))
            strings.append(d[o:d.index(b'\0',o)].decode('utf8','replace'))
        types=[strings[u(u(68)+4*i)] for i in range(u(64))]
        mo=u(92)
        for i in range(u(96)):
            o=u(100)+32*i
            if types[u(o)]!='Lkotlinx/coroutines/sync/Mutex;':continue
            o=u(o+24)
            counts=[]
            for _ in range(4):v,o=leb(o);counts.append(v)
            for _ in range(sum(counts[:2])):v,o=leb(o);v,o=leb(o)
            for c in counts[2:]:
                j=0
                for _ in range(c):
                    v,o=leb(o);j+=v;flags,o=leb(o);code,o=leb(o)
                    m=mo+j*8
                    if strings[u(m+4)]!='unlock$default' or not flags&8:continue
                    proto=u(76)+12*h(m+2)
                    param=u(proto+8)
                    args=[types[h(param+4+2*k)] for k in range(u(param))] if param else []
                    if types[u(proto+4)]=='V' and args==['Lkotlinx/coroutines/sync/Mutex;','Ljava/lang/Object;','I','Ljava/lang/Object;'] and code:
                        found=True
                        print('Verified Mutex.unlock$default exact signature in',name)
if not found:sys.exit('SDK runtime linkage regression: Mutex.unlock$default missing on interface')
