import struct,zipfile,sys,json
class Dex:
 def __init__(self,b):
  self.b=b; h=struct.unpack_from('<20I',b,32); self.h=h
  sn,so,tn,to,pn,po,fn,fo,mn,mo,cn,co=h[6:18]
  self.strings=[]
  for i in range(sn):
   off=self.u32(so+4*i); _,off=self.uleb(off); self.strings.append(b[off:b.index(b'\0',off)].decode('utf-8','replace'))
  self.types=[self.strings[self.u32(to+4*i)] for i in range(tn)]
  self.protos=[]
  for i in range(pn):
   short,ret,par=struct.unpack_from('<3I',b,po+12*i); params=[]
   if par: params=[self.types[self.u16(par+4+2*j)] for j in range(self.u32(par))]
   self.protos.append((self.strings[short],self.types[ret],params))
  self.fields=[]
  for i in range(fn):
   c,t,n=struct.unpack_from('<HHI',b,fo+8*i); self.fields.append((self.types[c],self.strings[n],self.types[t]))
  self.methods=[]
  for i in range(mn):
   c,p,n=struct.unpack_from('<HHI',b,mo+8*i); self.methods.append((self.types[c],self.strings[n],self.protos[p]))
  self.classes=[]
  for i in range(cn):
   c,a,s,it,src,ann,dat,stat=struct.unpack_from('<8I',b,co+32*i)
   clazz={'class':self.types[c], 'access':a, 'super':self.types[s] if s!=0xffffffff else None,'methods':[]}
   if dat:
    sizes=[]
    for _ in range(4): x,dat=self.uleb(dat); sizes.append(x)
    for n in sizes[:2]:
     idx=0
     for j in range(n): di,dat=self.uleb(dat); ac,dat=self.uleb(dat); idx+=di
    for n in sizes[2:]:
     idx=0
     for j in range(n):
      di,dat=self.uleb(dat); ac,dat=self.uleb(dat); code,dat=self.uleb(dat); idx+=di
      ent={'index':idx,'method':self.methods[idx],'access':ac,'code_off':code}
      if code:
       regs,ins,outs,tries,dbg,nins=struct.unpack_from('<4H2I',b,code); insns=struct.unpack_from('<'+'H'*nins,b,code+16)
       ent.update(regs=regs,ins=ins,outs=outs,tries=tries,insns=insns)
      clazz['methods'].append(ent)
   self.classes.append(clazz)
 def u32(self,o):return struct.unpack_from('<I',self.b,o)[0]
 def u16(self,o):return struct.unpack_from('<H',self.b,o)[0]
 def uleb(self,o):
  v=0;s=0
  while True:
   c=self.b[o];o+=1;v|=(c&127)<<s;s+=7
   if c<128:return v,o
if __name__=='__main__':
 for p in sys.argv[1:]:
  b=zipfile.ZipFile(p).read('classes.dex'); d=Dex(b); print('\nFILE',p,'size',len(b)); print('STRINGS',len(d.strings)); print('\n'.join(f'{i:3}: {v}' for i,v in enumerate(d.strings))); print('METHODS'); print('\n'.join(f'{i:3}: {v}' for i,v in enumerate(d.methods))); print(json.dumps(d.classes,indent=2)); print('strings_sorted', d.strings==sorted(d.strings))
