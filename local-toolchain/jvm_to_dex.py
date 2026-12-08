#!/usr/bin/env python3
"""Small deterministic Java-8 classfile -> DEX compiler for this project.
Rejects unsupported bytecodes; validates argument word counts and branch targets.
No patching or reuse of another application's executable code.
"""
import struct,sys,pathlib,hashlib,zlib,json
U16=lambda v:struct.pack('<H',v&65535)
U32=lambda v:struct.pack('<I',v&0xffffffff)
def uleb(x):
 out=bytearray()
 while x>=128: out.append((x&127)|128);x>>=7
 out.append(x);return bytes(out)
def sleb(x):
 out=bytearray()
 while True:
  b=x&127;x>>=7; done=(x==0 and not b&64) or (x==-1 and b&64)
  out.append(b if done else b|128)
  if done:return bytes(out)
def desc_name(n):return n if n.startswith('[') else 'L'+n+';'
def typelist(d):
 out=[];i=0
 while i<len(d):
  st=i
  while d[i]=='[':i+=1
  if d[i]=='L':i=d.index(';',i)+1
  else:i+=1
  out.append(d[st:i])
 return out
def proto(d):
 a,b=d[1:].split(')');return (b,tuple(typelist(a)))
def simple(t):return 'L' if t.startswith(('L','[')) else ('I' if t in ('Z','B','S','C') else t)
def width(t):return 2 if t in ('J','D') else 1
def shorts(p):return ''.join('L' if x.startswith(('L','[')) else x for x in (p[0],)+p[1])
class Reader:
 def __init__(self,b):self.b=b;self.i=0
 def n(self,k):r=self.b[self.i:self.i+k];self.i+=k;return r
 def u1(self):return self.n(1)[0]
 def u2(self):return struct.unpack('>H',self.n(2))[0]
 def u4(self):return struct.unpack('>I',self.n(4))[0]
class CF:
 def __init__(self,path):
  r=Reader(pathlib.Path(path).read_bytes());assert r.u4()==0xcafebabe;r.u2();self.version=r.u2();self.cp=[None];n=r.u2()
  while len(self.cp)<n:
   tag=r.u1()
   if tag==1:v=r.n(r.u2()).decode('utf-8','surrogatepass')
   elif tag in (3,4):v=r.n(4)
   elif tag in (5,6):v=r.n(8)
   elif tag in (7,8,16):v=r.u2()
   elif tag in (9,10,11,12,18):v=(r.u2(),r.u2())
   elif tag==15:v=(r.u1(),r.u2())
   else:raise ValueError(('CP tag',tag))
   self.cp.append((tag,v))
   if tag in (5,6):self.cp.append(None)
  self.access=r.u2();self.name=self.cn(r.u2());s=r.u2();self.super=self.cn(s) if s else None;self.interfaces=[self.cn(r.u2()) for _ in range(r.u2())]
  self.fields=[self.member(r) for _ in range(r.u2())];self.methods=[self.member(r) for _ in range(r.u2())];self.attrs=self.attrs_read(r)
  for m in self.methods:
   if 'Code' in m['attrs']:
    q=Reader(m['attrs']['Code']);m['stack']=q.u2();m['locals']=q.u2();m['code']=q.n(q.u4());m['exceptions']=[tuple(q.u2() for _ in range(4)) for i in range(q.u2())];self.attrs_read(q)
 def utf(self,i):return self.cp[i][1]
 def cn(self,i):return desc_name(self.utf(self.cp[i][1]))
 def ref(self,i):
  tag,(c,nt)=self.cp[i];n,d=self.cp[nt][1];return self.cn(c),self.utf(n),self.utf(d)
 def attrs_read(self,r):
  out={}
  for _ in range(r.u2()):name=self.utf(r.u2());out[name]=r.n(r.u4())
  return out
 def member(self,r):return {'access':r.u2(),'name':self.utf(r.u2()),'desc':self.utf(r.u2()),'attrs':self.attrs_read(r)}

def decode(code):
 out={};i=0
 lens={16:2,17:3,18:2,19:3,20:3,132:3,169:2,185:5,186:5,187:3,188:2,189:3,192:3,193:3,197:4,198:3,199:3,200:5,201:5}
 for x in list(range(21,26))+list(range(54,59)):lens[x]=2
 for x in list(range(153,169))+list(range(178,185)):lens[x]=3
 while i<len(code):
  op=code[i];sz=lens.get(op,1)
  if op==196:
   inner=code[i+1];sz=6 if inner==132 else 4;args=(inner,int.from_bytes(code[i+2:i+4],'big'));args+=((int.from_bytes(code[i+4:i+6],'big',signed=True),) if inner==132 else ())
  elif op in (170,171):
   k=(i+4)&~3;default=int.from_bytes(code[k:k+4],'big',signed=True);k+=4
   if op==170:
    lo=int.from_bytes(code[k:k+4],'big',signed=True);hi=int.from_bytes(code[k+4:k+8],'big',signed=True);k+=8;pairs=[]
    for v in range(lo,hi+1):pairs.append((v,i+int.from_bytes(code[k:k+4],'big',signed=True)));k+=4
   else:
    count=int.from_bytes(code[k:k+4],'big');k+=4;pairs=[]
    for _ in range(count):pairs.append((int.from_bytes(code[k:k+4],'big',signed=True),i+int.from_bytes(code[k+4:k+8],'big',signed=True)));k+=8
   args=(i+default,pairs);sz=k-i
  else:args=tuple(code[i+1:i+sz])
  out[i]=(op,args,i+sz);i+=sz
 assert i==len(code);return out
class DexCode:
 def __init__(self,pool,cf,m):
  self.pool=pool;self.cf=cf;self.m=m;self.a=[];self.labels={};self.fix=[];self.outs=0
  self.lbase=8;self.sbase=8+m['locals'];self.ninput=sum(width(t) for t in proto(m['desc'])[1])+(0 if m['access']&8 else 1)
  self.rin=self.sbase+m['stack']+4;self.regs=self.rin+self.ninput;assert self.regs<256,(cf.name,m['name'],self.regs)
  self.ins=decode(m['code']);self.states={};self.handler={h for a,b,h,t in m['exceptions']};self.analyze()
 def emit(self,*xs):self.a.extend(x&65535 for x in xs)
 def mv(self,d,s,t):
  if d==s:return
  op=7 if t=='L' else 4 if t in ('J','D') else 1
  if d<16 and s<16:self.emit(op|(d<<8)|(s<<12))
  else:self.emit((op+1)|(d<<8),s)
 def con(self,d,x,wide=False):
  if wide:self.emit(0x18|(d<<8),x,x>>16,x>>32,x>>48)
  else:self.emit(0x14|(d<<8),x,x>>16)
 def branch(self,op,regs,target):
  p=len(self.a)
  if len(regs)==1:self.mv(0,regs[0],'I');p=len(self.a);self.emit(op,0)
  else:
   self.mv(0,regs[0],'L' if op in (0x32,0x33) else 'I');self.mv(1,regs[1],'L' if op in (0x32,0x33) else 'I');p=len(self.a);self.emit(op|0x1000,0)
  self.fix.append((p+1,p,target,16))
 def jump(self,target):p=len(self.a);self.emit(0x2a,0,0);self.fix.append((p+1,p,target,32))
 def mr(self,t,d):
  if t!='V':self.emit((0xc if t=='L' else 0xb if t in ('J','D') else 0xa)|(d<<8))
 def opref(self,op,args):return (args[0]<<8)|args[1] if op!=18 else args[0]
 def effect(self,pos,stack):
  op,args,nxt=self.ins[pos];s=list(stack);pop=lambda:s.pop();push=lambda t:s.append(simple(t));cp=self.cf.cp
  if op==196:
   op,args,nxt=args[0],(args[1],)+(args[2:]),nxt
  if op==0:pass
  elif op==1:push('L')
  elif 2<=op<=8 or op in (16,17):push('I')
  elif op in (9,10):push('J')
  elif 11<=op<=13:push('F')
  elif op in (14,15):push('D')
  elif op in (18,19,20):
   tag,v=cp[self.opref(op,args)];push({3:'I',4:'F',5:'J',6:'D',7:'L',8:'L'}[tag])
  elif 21<=op<=25:push(['I','J','F','D','L'][op-21])
  elif 26<=op<=45:push(['I','J','F','D','L'][(op-26)//4])
  elif 46<=op<=53:pop();pop();push(['I','J','F','D','L','I','I','I'][op-46])
  elif 54<=op<=78:pop()
  elif 79<=op<=86:pop();pop();pop()
  elif op==87:assert width(pop())==1
  elif op==88:
   if width(pop())==1:assert width(pop())==1
  elif op in (89,90,91,92,93,94,95):s=self.dup_stack(op,s)
  elif 96<=op<=115:pop();pop();push(['I','J','F','D'][(op-96)%4])
  elif 116<=op<=119:pass
  elif 120<=op<=131:pop();pop();push('I' if op%2==0 else 'J')
  elif op==132:pass
  elif 133<=op<=147:
   pop();push(['J','F','D','I','F','D','I','J','D','I','J','F','I','I','I'][op-133])
  elif 148<=op<=152:pop();pop();push('I')
  elif 153<=op<=158 or op in (198,199):pop()
  elif 159<=op<=166:pop();pop()
  elif op in (167,200):pass
  elif op in (170,171):pop()
  elif 172<=op<=176:pop()
  elif op==177:pass
  elif 178<=op<=181:
   owner,name,d=self.cf.ref(self.opref(op,args))
   if op in (179,181):pop()
   if op in (180,181):pop()
   if op in (178,180):push(d)
  elif op in (182,183,184,185):
   owner,name,d=self.cf.ref(self.opref(op,args));ret,par=proto(d)
   for t in reversed(par):assert simple(t)==pop(),(self.cf.name,self.m['name'],pos,t,stack)
   if op!=184:assert pop()=='L'
   if ret!='V':push(ret)
  elif op==187:push('L')
  elif op in (188,189):pop();push('L')
  elif op==190:pop();push('I')
  elif op==191:pop()
  elif op==192:pass
  elif op==193:pop();push('I')
  elif op in (194,195):pop()
  else:raise NotImplementedError((self.cf.name,self.m['name'],pos,hex(op)))
  return tuple(s)
 def dup_stack(self,op,s):
  a=s[-1]
  if op==89:assert width(a)==1;return s+[a]
  if op==90:return s[:-2]+[s[-1],s[-2],s[-1]]
  if op==91:
   return s[:-2]+[a,s[-2],a] if width(s[-2])==2 else s[:-3]+[a,s[-3],s[-2],a]
  if op==92:return s+[a] if width(a)==2 else s+s[-2:]
  if op==93:
   return s[:-2]+[a,s[-2],a] if width(a)==2 else s[:-3]+s[-2:]+[s[-3]]+s[-2:]
  if op==94:
   top=1 if width(a)==2 else 2;below=1 if width(s[-top-1])==2 else 2
   return s[:-(top+below)]+s[-top:]+s[-(top+below):-top]+s[-top:]
  if op==95:return s[:-2]+[s[-1],s[-2]]
 def analyze(self):
  todo=[(0,())]+[(h,('L',)) for h in self.handler]
  while todo:
   pos,s=todo.pop()
   if pos in self.states:assert self.states[pos]==s,(self.cf.name,self.m['name'],pos,self.states[pos],s);continue
   self.states[pos]=s;op,args,nxt=self.ins[pos];out=self.effect(pos,s)
   if (153<=op<=166) or op in (198,199):
    todo.append((pos+int.from_bytes(bytes(args),'big',signed=True),out));todo.append((nxt,out))
   elif op in (167,200):todo.append((pos+int.from_bytes(bytes(args),'big',signed=True),out))
   elif op in (170,171):
    todo.append((args[0],out));todo.extend((t,out) for v,t in args[1])
   elif op in (172,173,174,175,176,177,191):pass
   else:
    if nxt<len(self.m['code']):todo.append((nxt,out))
 def build(self):
  # All parameters occupy the final DEX registers; copy into JVM local slots.
  par=list(proto(self.m['desc'])[1]);par=par if self.m['access']&8 else ['L']+par;k=0
  for t in par:self.mv(self.lbase+k,self.rin+k,simple(t));k+=width(t)
  for pos,(orig,args,nxt) in self.ins.items():
   self.labels[pos]=len(self.a)
   if pos not in self.states:continue
   if pos in self.handler:self.emit(0x0d|(self.sbase<<8))
   op=orig;wide=False
   if op==196:wide=True;op=args[0];args=args[1:]
   s=list(self.states[pos]);sp=self.sbase+sum(width(t) for t in s)
   def r(i):return self.sbase+sum(width(t) for t in s[:i if i>=0 else len(s)+i])
   def idx():return args[0] if wide else args[0]
   def iref():return self.opref(op,args)
   if op==0:pass
   elif op==1:self.con(sp,0)
   elif 2<=op<=8:self.con(sp,op-3)
   elif op in (9,10):self.con(sp,op-9,True)
   elif 11<=op<=13:self.con(sp,struct.unpack('<I',struct.pack('<f',float(op-11)))[0])
   elif op in (14,15):self.con(sp,struct.unpack('<Q',struct.pack('<d',float(op-14)))[0],True)
   elif op in (16,17):self.con(sp,int.from_bytes(bytes(args),'big',signed=True))
   elif op in (18,19,20):
    tag,v=self.cf.cp[iref()]
    if tag in (3,4,5,6):self.con(sp,int.from_bytes(v,'big'),tag in (5,6))
    elif tag==8:self.emit(0x1a|(sp<<8),self.pool.si[self.cf.utf(v)])
    elif tag==7:self.emit(0x1c|(sp<<8),self.pool.ti[self.cf.cn(iref())])
   elif 21<=op<=25:self.mv(sp,self.lbase+idx(),['I','J','F','D','L'][op-21])
   elif 26<=op<=45:self.mv(sp,self.lbase+(op-26)%4,['I','J','F','D','L'][(op-26)//4])
   elif 46<=op<=53:
    dop=[0x44,0x45,0x44,0x45,0x46,0x48,0x49,0x4a][op-46];self.emit(dop|(r(-2)<<8),r(-2)|(r(-1)<<8))
   elif 54<=op<=58:self.mv(self.lbase+idx(),r(-1),['I','J','F','D','L'][op-54])
   elif 59<=op<=78:self.mv(self.lbase+(op-59)%4,r(-1),['I','J','F','D','L'][(op-59)//4])
   elif 79<=op<=86:
    dop=[0x4b,0x4c,0x4b,0x4c,0x4d,0x4f,0x50,0x51][op-79];self.emit(dop|(r(-1)<<8),r(-3)|(r(-2)<<8))
   elif op in (87,88):pass
   elif op in (89,90,91,92,93,94,95):
    # Copy the top at most six words to scratch, then apply permutation.
    items=[(i,t) for i,t in enumerate(s)];per=self.dup_items(op,items);start=0
    while start<min(len(items),len(per)) and items[start]==per[start]:start+=1
    needed=sorted(set(i for i,t in per[start:]));tmp={};j=0
    for i in needed:self.mv(j,r(i),s[i]);tmp[i]=j;j+=width(s[i])
    assert j<=8
    dest=self.sbase+sum(width(t) for t in s[:start])
    for i,t in per[start:]:self.mv(dest,tmp[i],t);dest+=width(t)
   elif 96<=op<=115:
    group=(op-96)//4;k=(op-96)%4;dop=[0x90,0x9b,0xa6,0xab][k]+group;self.emit(dop|(r(-2)<<8),r(-2)|(r(-1)<<8))
   elif 116<=op<=119:
    self.mv(0,r(-1),s[-1]);self.emit([0x7b,0x7d,0x7f,0x80][op-116]);self.mv(r(-1),0,s[-1])
   elif 120<=op<=131:
    dop={120:0x98,121:0xa3,122:0x99,123:0xa4,124:0x9a,125:0xa5,126:0x95,127:0xa0,128:0x96,129:0xa1,130:0x97,131:0xa2}[op];self.emit(dop|(r(-2)<<8),r(-2)|(r(-1)<<8))
   elif op==132:
    local=args[0];v=args[1] if wide else (args[1] if args[1]<128 else args[1]-256);self.con(0,v);reg=self.lbase+local;self.emit(0x90|(reg<<8),reg)
   elif 133<=op<=147:
    self.mv(0,r(-1),s[-1]);self.emit(0x81+op-133);self.mv(r(-1),0,self.effect(pos,s)[-1])
   elif 148<=op<=152:
    dop={148:0x31,149:0x2d,150:0x2e,151:0x2f,152:0x30}[op];self.emit(dop|(r(-2)<<8),r(-2)|(r(-1)<<8))
   elif 153<=op<=158 or op in (198,199):
    dest=pos+int.from_bytes(bytes(args),'big',signed=True);dop=0x38+op-153 if op<198 else 0x38+op-198
    self.mv(0,r(-1),s[-1]);p=len(self.a);self.emit(dop,0);self.fix.append((p+1,p,dest,16))
   elif 159<=op<=166:
    dest=pos+int.from_bytes(bytes(args),'big',signed=True);dop=0x32+(op-159 if op<165 else op-165)
    self.mv(0,r(-2),s[-2]);self.mv(1,r(-1),s[-1]);p=len(self.a);self.emit(dop|0x1000,0);self.fix.append((p+1,p,dest,16))
   elif op in (167,200):self.jump(pos+int.from_bytes(bytes(args),'big',signed=True))
   elif op in (170,171):
    self.mv(0,r(-1),'I')
    for v,dest in args[1]:
     self.con(1,v);p=len(self.a);self.emit(0x32|0x1000,0);self.fix.append((p+1,p,dest,16))
    self.jump(args[0])
   elif 172<=op<=176:self.emit(([0xf,0x10,0xf,0x10,0x11][op-172])|(r(-1)<<8))
   elif op==177:self.emit(0xe)
   elif 178<=op<=181:
    owner,name,d=self.cf.ref(iref());f=self.pool.fi[(owner,name,d)];t=simple(d);k=1 if t in ('J','D') else 2 if t=='L' else {'Z':3,'B':4,'C':5,'S':6}.get(d,0)
    if op==178:self.emit((0x60+k)|(sp<<8),f)
    elif op==179:self.emit((0x67+k)|(r(-1)<<8),f)
    elif op==180:
     self.mv(2,r(-1),'L');self.emit((0x52+k)|0x2000,f);self.mv(r(-1),0,t)
    else:
     self.mv(2,r(-2),'L');self.mv(0,r(-1),t);self.emit((0x59+k)|0x2000,f)
   elif op in (182,183,184,185):
    owner,name,d=self.cf.ref(iref());p=proto(d);count=sum(width(t) for t in p[1])+(0 if op==184 else 1);start=sp-count;mi=self.pool.mi[(owner,name,p)]
    self.outs=max(self.outs,count);dop={182:0x74,184:0x77,185:0x78}.get(op)
    if op==183:dop=0x76 if name=='<init>' or owner==self.cf.name else 0x75
    self.emit(dop|(count<<8),mi,start);self.mr(simple(p[0]),start)
   elif op==187:self.emit(0x22|(sp<<8),self.pool.ti[self.cf.cn(iref())])
   elif op in (188,189):
    d=('['+{4:'Z',5:'C',6:'F',7:'D',8:'B',9:'S',10:'I',11:'J'}[args[0]]) if op==188 else '['+self.cf.cn(iref())
    self.mv(1,r(-1),'I');self.emit(0x23|0x1000,self.pool.ti[d]);self.mv(r(-1),0,'L')
   elif op==190:self.mv(1,r(-1),'L');self.emit(0x21|0x1000);self.mv(r(-1),0,'I')
   elif op==191:self.emit(0x27|(r(-1)<<8))
   elif op==192:self.emit(0x1f|(r(-1)<<8),self.pool.ti[self.cf.cn(iref())])
   elif op==193:self.mv(1,r(-1),'L');self.emit(0x20|0x1000,self.pool.ti[self.cf.cn(iref())]);self.mv(r(-1),0,'I')
   elif op in (194,195):self.emit((0x1d+op-194)|(r(-1)<<8))
   else:raise NotImplementedError((self.cf.name,self.m['name'],pos,hex(op)))
  self.labels[len(self.m['code'])]=len(self.a)
  for at,base,target,bits in self.fix:
   assert target in self.labels;off=self.labels[target]-base
   if bits==16:assert -32768<=off<=32767;self.a[at]=off&65535
   else:self.a[at]=off&65535;self.a[at+1]=(off>>16)&65535
  # Partition overlapping JVM try ranges into non-overlapping DEX ranges.
  bounds=sorted(set(v for a,b,h,t in self.m['exceptions'] for v in (a,b)));ranges=[]
  for a,b in zip(bounds,bounds[1:]):
   hs=[]
   for x,y,h,t in self.m['exceptions']:
    if x<=a and b<=y:
     hs.append((self.pool.ti[self.cf.cn(t)] if t else None,self.labels[h]))
     if not t:break
   if hs and self.labels[b]>self.labels[a]:ranges.append((self.labels[a],self.labels[b]-self.labels[a],tuple(hs)))
  unique=list(dict.fromkeys(h for a,n,h in ranges));handlers=bytearray(uleb(len(unique)));ho={}
  for hs in unique:
   ho[hs]=len(handlers);catchall=hs[-1][0] is None;typed=hs[:-1] if catchall else hs;handlers+=sleb(-len(typed) if catchall else len(typed))
   for t,h in typed:handlers+=uleb(t)+uleb(h)
   if catchall:handlers+=uleb(hs[-1][1])
  blob=struct.pack('<4H2I',self.regs,self.ninput,self.outs,len(ranges),0,len(self.a))+b''.join(U16(v) for v in self.a)
  if ranges:
   if len(self.a)%2:blob+=b'\0\0'
   for a,n,hs in ranges:assert n<=65535;blob+=struct.pack('<IHH',a,n,ho[hs])
   blob+=handlers
  self.m['compiled']=self
  return blob
 def dup_items(self,op,items):
  # Reuse permutation routine with objects whose widths follow original types.
  if op==89:return items+[items[-1]]
  if op==90:return items[:-2]+[items[-1],items[-2],items[-1]]
  if op==91:
   a=items[-1];return items[:-2]+[a,items[-2],a] if width(items[-2][1])==2 else items[:-3]+[a,items[-3],items[-2],a]
  if op==92:return items+[items[-1]] if width(items[-1][1])==2 else items+items[-2:]
  if op==93:
   a=items[-1];return items[:-2]+[a,items[-2],a] if width(a[1])==2 else items[:-3]+items[-2:]+[items[-3]]+items[-2:]
  if op==94:
   top=1 if width(items[-1][1])==2 else 2;below=1 if width(items[-top-1][1])==2 else 2;return items[:-(top+below)]+items[-top:]+items[-(top+below):-top]+items[-top:]
  return items[:-2]+[items[-1],items[-2]]

class Pool:
 def __init__(self,classes):
  self.classes=classes;ss=set();ts=set();ps=set();fs=set();ms=set()
  for c in classes:
   ts.add(c.name);ts.add(c.super);ts.update(c.interfaces)
   for tagv in c.cp:
    if not tagv:continue
    tag,v=tagv
    if tag==7:ts.add(desc_name(c.utf(v)))
    if tag==8:ss.add(c.utf(v))
    if tag in (9,10,11):
     cc,nt=v;n,d=c.cp[nt][1];owner=c.cn(cc);name=c.utf(n);desc=c.utf(d)
     if tag==9:fs.add((owner,name,desc))
     else:ms.add((owner,name,proto(desc)))
   for f in c.fields:fs.add((c.name,f['name'],f['desc']))
   for m in c.methods:
    ms.add((c.name,m['name'],proto(m['desc'])))
    if 'code' in m:
     for pos,(op,args,nxt) in decode(m['code']).items():
      if op==188:ts.add('['+{4:'Z',5:'C',6:'F',7:'D',8:'B',9:'S',10:'I',11:'J'}[args[0]])
      elif op==189:ts.add('['+c.cn((args[0]<<8)|args[1]))
  for c,n,p in ms:ts.add(c);ss.add(n);ps.add(p)
  for c,n,t in fs:ts.add(c);ss.add(n);ts.add(t)
  for ret,par in ps:ts.add(ret);ts.update(par);ss.add(shorts((ret,par)))
  ts.discard(None);ss.update(ts)
  self.ss=sorted(ss,key=lambda x:x.encode('utf-16-be','surrogatepass'));self.si={v:i for i,v in enumerate(self.ss)}
  self.ts=sorted(ts,key=self.si.get);self.ti={v:i for i,v in enumerate(self.ts)}
  self.ps=sorted(ps,key=lambda p:(self.ti[p[0]],tuple(self.ti[t] for t in p[1])));self.pi={v:i for i,v in enumerate(self.ps)}
  self.fs=sorted(fs,key=lambda f:(self.ti[f[0]],self.si[f[1]],self.ti[f[2]]));self.fi={v:i for i,v in enumerate(self.fs)}
  self.ms=sorted(ms,key=lambda m:(self.ti[m[0]],self.si[m[1]],self.pi[m[2]]));self.mi={v:i for i,v in enumerate(self.ms)}
 def write(self,path):
  ns,nt,np,nf,nm,nc=map(len,(self.ss,self.ts,self.ps,self.fs,self.ms,self.classes));so=112;to=so+ns*4;po=to+nt*4;fo=po+np*12;mo=fo+nf*8;co=mo+nm*8;do=(co+nc*32+3)&~3
  b=bytearray(do);maps=[(0,1,0)];
  for t,n,o in [(1,ns,so),(2,nt,to),(3,np,po),(4,nf,fo),(5,nm,mo),(6,nc,co)]:
   if n:maps.append((t,n,o))
  def align():
   while len(b)%4:b.append(0)
  stringstart=len(b)
  for i,s in enumerate(self.ss):
   struct.pack_into('<I',b,so+4*i,len(b));u=s.encode('utf-16-be','surrogatepass');data=bytearray()
   for j in range(0,len(u),2):
    x=(u[j]<<8)|u[j+1]
    if 0<x<128:data.append(x)
    elif x<2048:data+=bytes([0xc0|(x>>6),0x80|(x&63)])
    else:data+=bytes([0xe0|(x>>12),0x80|((x>>6)&63),0x80|(x&63)])
   b+=uleb(len(u)//2)+data+b'\0'
  if ns:maps.append((0x2002,ns,stringstart))
  type_lists=list(dict.fromkeys([p[1] for p in self.ps if p[1]]+[tuple(c.interfaces) for c in self.classes if c.interfaces]));tls={}
  align();tlstart=len(b)
  for ts in type_lists:
   align();tls[ts]=len(b);b+=U32(len(ts))+b''.join(U16(self.ti[t]) for t in ts)
  if type_lists:maps.append((0x1001,len(type_lists),tlstart))
  align();codestart=len(b);ncode=0;codeoffs={}
  for c in self.classes:
   for m in c.methods:
    if 'code' in m:
     align();codeoffs[(c.name,m['name'],proto(m['desc']))]=len(b);b+=DexCode(self,c,m).build();ncode+=1
  if ncode:maps.append((0x2001,ncode,codestart))
  classoffs={};cdstart=len(b)
  for c in self.classes:
   classoffs[c.name]=len(b)
   sf=sorted([f for f in c.fields if f['access']&8],key=lambda f:self.fi[(c.name,f['name'],f['desc'])]);vf=sorted([f for f in c.fields if not f['access']&8],key=lambda f:self.fi[(c.name,f['name'],f['desc'])])
   direct=lambda m:(m['access']&(8|2)) or m['name'] in ('<init>','<clinit>')
   dm=sorted([m for m in c.methods if direct(m)],key=lambda m:self.mi[(c.name,m['name'],proto(m['desc']))]);vm=sorted([m for m in c.methods if not direct(m)],key=lambda m:self.mi[(c.name,m['name'],proto(m['desc']))])
   b+=uleb(len(sf))+uleb(len(vf))+uleb(len(dm))+uleb(len(vm))
   for group in (sf,vf):
    prev=0
    for f in group:
     idx=self.fi[(c.name,f['name'],f['desc'])];b+=uleb(idx-prev)+uleb(f['access']);prev=idx
   for group in (dm,vm):
    prev=0
    for m in group:
     key=(c.name,m['name'],proto(m['desc']));idx=self.mi[key];a=m['access']
     if m['name'] in ('<init>','<clinit>'):a|=0x10000
     if a&0x20:a=(a&~0x20)|0x20000
     b+=uleb(idx-prev)+uleb(a)+uleb(codeoffs.get(key,0));prev=idx
  if nc:maps.append((0x2000,nc,cdstart))
  for i,t in enumerate(self.ts):struct.pack_into('<I',b,to+4*i,self.si[t])
  for i,p in enumerate(self.ps):struct.pack_into('<3I',b,po+12*i,self.si[shorts(p)],self.ti[p[0]],tls.get(p[1],0))
  for i,(c,n,t) in enumerate(self.fs):struct.pack_into('<HHI',b,fo+8*i,self.ti[c],self.ti[t],self.si[n])
  for i,(c,n,p) in enumerate(self.ms):struct.pack_into('<HHI',b,mo+8*i,self.ti[c],self.pi[p],self.si[n])
  ordered=[];todo=list(self.classes);own={c.name for c in todo}
  while todo:
   available=[c for c in todo if c.super not in own and all(t not in own for t in c.interfaces)]
   assert available,'cyclic classes'
   for c in sorted(available,key=lambda x:self.ti[x.name]):ordered.append(c);todo.remove(c);own.remove(c.name)
  for i,c in enumerate(ordered):struct.pack_into('<8I',b,co+32*i,self.ti[c.name],c.access&~0x20,self.ti[c.super] if c.super else 0xffffffff,tls.get(tuple(c.interfaces),0),0xffffffff,0,classoffs[c.name],0)
  align();mapoff=len(b);maps.append((0x1000,1,mapoff));maps.sort(key=lambda v:v[2]);b+=U32(len(maps))
  for t,n,o in maps:b+=struct.pack('<HHII',t,0,n,o)
  b[:8]=b'dex\n035\0';struct.pack_into('<20I',b,32,len(b),112,0x12345678,0,0,mapoff,ns,so,nt,to,np,po,nf,fo if nf else 0,nm,mo,nc,co,len(b)-do,do);b[12:32]=hashlib.sha1(b[32:]).digest();struct.pack_into('<I',b,8,zlib.adler32(b[12:])&0xffffffff);pathlib.Path(path).write_bytes(b)
  print('DEX',len(b),'bytes;',nc,'classes;',ncode,'methods;',len(self.ms),'method references')
if __name__=='__main__':
 classes=[CF(p) for p in sorted(pathlib.Path(sys.argv[1]).rglob('*.class'))];Pool(classes).write(sys.argv[2])
