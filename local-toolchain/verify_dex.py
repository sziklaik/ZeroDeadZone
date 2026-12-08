import sys,struct,hashlib,zlib,zipfile,json
from inspect_dex import Dex
from disasm import sizes

def check(path):
 b=zipfile.ZipFile(path).read('classes.dex') if str(path).endswith('.apk') else open(path,'rb').read();d=Dex(b);errors=[];calls=0
 if b[12:32]!=hashlib.sha1(b[32:]).digest():errors.append('sha1')
 if d.u32(8)!=zlib.adler32(b[12:])&0xffffffff:errors.append('adler32')
 for short,ret,args in d.protos:
  expected=''.join('L' if t.startswith(('L','[')) else t for t in [ret]+args)
  if short!=expected:errors.append('shorty '+short+' != '+expected)
 for c in d.classes:
  for m in c['methods']:
   if not m.get('code_off'):continue
   name=m['method'][0]+'->'+m['method'][1];a=m['insns'];i=0;starts=set();targets=[]
   expected=sum(2 if t in ('J','D') else 1 for t in m['method'][2][2])+(0 if m['access']&8 else 1)
   if m['ins']!=expected:errors.append(name+' ins_size mismatch')
   while i<len(a):
    starts.add(i);op=a[i]&255;n=sizes.get(op)
    if n is None:errors.append(name+' unknown '+hex(op));break
    if i+n>len(a):errors.append(name+' truncated opcode');break
    if 0x6e<=op<=0x72 or 0x74<=op<=0x78:
     target=d.methods[a[i+1]];static=op in (0x71,0x77);need=sum(2 if t in ('J','D') else 1 for t in target[2][2])+(0 if static else 1)
     if op<=0x72:
      count=a[i]>>12;regs=[(a[i+2]>>(4*j))&15 for j in range(4)]+[(a[i]>>8)&15];regs=regs[:count]
     else:count=a[i]>>8;regs=list(range(a[i+2],a[i+2]+count))
     calls+=1
     if count!=need:errors.append(name+' @'+str(i)+': invoke argument words '+str(count)+' != '+str(need)+' '+target[1])
     if regs and max(regs)>=m['regs']:errors.append(name+' bad argument register')
     if count>m['outs']:errors.append(name+' outs_size')
    if op in range(0x32,0x3e) or op==0x29:targets.append(i+struct.unpack('<h',struct.pack('<H',a[i+1]))[0])
    if op==0x28:targets.append(i+struct.unpack('<b',bytes([a[i]>>8]))[0])
    if op==0x2a:targets.append(i+struct.unpack('<i',struct.pack('<HH',a[i+1],a[i+2]))[0])
    if op in (0x0f,0x10,0x11):
     ret=m['method'][2][1];wanted=0x10 if ret in ('J','D') else 0x11 if ret.startswith(('L','[')) else 0xf
     if wanted!=op:errors.append(name+' bad return opcode')
    i+=n
   for t in targets:
    if t not in starts:errors.append(name+' branch not on instruction boundary '+str(t))
   if m['tries']:
    start=m['code_off']+16+len(a)*2;start=(start+3)&~3;handlers=start+8*m['tries']
    for j in range(m['tries']):
     s,count,off=struct.unpack_from('<IHH',b,start+8*j)
     if s not in starts or s+count not in starts|{len(a)}:errors.append(name+' bad try interval')
 print(path, 'calls=',calls,'classes=',len(d.classes),'errors=',len(errors))
 for e in errors:print(' ERROR',e)
 return errors
if __name__=='__main__':
 errors=[]
 for p in sys.argv[1:]:errors+=check(p)
 sys.exit(1 if errors else 0)
