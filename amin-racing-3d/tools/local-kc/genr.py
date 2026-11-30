# Generates a stub R.java (ids are fake) from the res/ folder for local type-checking only.
import re,os,sys,glob
res=sys.argv[1]; out=sys.argv[2]
types={}
for f in glob.glob(res+'/values*/*.xml'):
    s=open(f,encoding='utf8').read()
    for t,n in re.findall(r'<(string|color|dimen|style|bool|integer|array|string-array|plurals)\s+name="([^"]+)"',s):
        t={'string-array':'array'}.get(t,t)
        types.setdefault(t,set()).add(n.replace('.','_'))
for d in os.listdir(res):
    base=d.split('-')[0]
    if base=='values':continue
    for fn in os.listdir(os.path.join(res,d)):
        types.setdefault(base,set()).add(fn.split('.')[0])
os.makedirs(out+'/com/amin/racing3d',exist_ok=True)
with open(out+'/com/amin/racing3d/R.java','w') as o:
    o.write('package com.amin.racing3d;\npublic final class R {\n')
    i=0x7f000000
    for t,ns in types.items():
        o.write(' public static final class %s {\n'%t)
        for n in sorted(ns):
            i+=1; o.write('  public static final int %s=0x%x;\n'%(n,i))
        o.write(' }\n')
    o.write(' public static final class id { }\n}\n')
