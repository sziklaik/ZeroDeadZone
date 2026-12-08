#!/usr/bin/env python3
"""Small resource-free Android binary XML packer and separate decoder.
Used only for this project's manifest; refuses unknown framework attributes.
"""
import struct, pathlib, sys, json, xml.etree.ElementTree as ET
NS = 'http://schemas.android.com/apk/res/android'
IDS = {'label':0x01010001, 'name':0x01010003, 'exported':0x01010010, 'value':0x01010024,
       'minSdkVersion':0x0101020c, 'targetSdkVersion':0x01010270, 'versionCode':0x0101021b,
       'versionName':0x0101021c, 'allowBackup':0x01010280, 'supportsRtl':0x010103af}
INTS = {'minSdkVersion','targetSdkVersion','versionCode'}
BOOLS = {'exported','allowBackup','supportsRtl'}
NONE = 0xffffffff
P16=lambda x:struct.pack('<H',x)
P32=lambda x:struct.pack('<I',x & NONE)
def chunk(t,h,data): return struct.pack('<HHI',t,h,8+len(data))+data

def compile_xml(src):
 root=ET.fromstring(pathlib.Path(src).read_text())
 strings=[]
 def put(s):
  if s not in strings: strings.append(s)
  return strings.index(s)
 put('android');put(NS)
 for node in root.iter():
  put(node.tag)
  for k,v in node.attrib.items():
   name=k.split('}')[-1];put(name);put(v)
 si={s:i for i,s in enumerate(strings)}
 b=bytearray();off=[]
 for s in strings:
  off.append(len(b));data=s.encode('utf-16le');n=len(data)//2
  assert n<0x8000
  b+=P16(n)+data+b'\0\0'
 while len(b)%4:b.append(0)
 pool=chunk(1,28,struct.pack('<5I',len(strings),0,0,28+4*len(strings),0)+b''.join(P32(x) for x in off)+b)
 resources=[0]*len(strings)
 for k,v in IDS.items():
  if k in si:resources[si[k]]=v
 rmap=chunk(0x180,8,b''.join(P32(x) for x in resources))
 def node_chunk(t,ext):return chunk(t,16,P32(1)+P32(NONE)+ext)
 out=bytearray(pool+rmap+node_chunk(0x100,P32(si['android'])+P32(si[NS])))
 def emit(node):
  attrs=[]
  for key,value in node.attrib.items():
   namespaced=key.startswith('{'+NS+'}')
   name=key.split('}')[-1]
   if namespaced and name not in IDS:raise ValueError('Unknown resource ID: '+name)
   kind=3;data=si[value]
   if name in BOOLS or (node.tag=='meta-data' and name=='value' and value in ('true','false')):
    kind=0x12;data=NONE if value=='true' else 0
   elif name in INTS or (node.tag=='meta-data' and name=='value' and node.get('{'+NS+'}name')=='xposedminversion'):
    kind=0x10;data=int(value)
   attr=struct.pack('<IIIHBBI',si[NS] if namespaced else NONE,si[name],si[value],8,0,kind,data)
   attrs.append((IDS.get(name,0) if namespaced else 0,attr))
  attrs.sort(key=lambda a:a[0])
  ext=struct.pack('<II6H',NONE,si[node.tag],20,20,len(attrs),0,0,0)+b''.join(a for _,a in attrs)
  out.extend(node_chunk(0x102,ext))
  for child in node:emit(child)
  out.extend(node_chunk(0x103,P32(NONE)+P32(si[node.tag])))
 emit(root)
 out+=node_chunk(0x101,P32(si['android'])+P32(si[NS]))
 return chunk(3,8,out)

def decode(data):
 typ,hs,sz=struct.unpack_from('<HHI',data)
 assert (typ,hs,sz)==(3,8,len(data))
 p=8;strings=[];resource_ids=[];nodes=[];stack=[]
 def s(i): return None if i==NONE else strings[i]
 while p<len(data):
  t,h,n=struct.unpack_from('<HHI',data,p);assert n>=h>=8 and p+n<=len(data)
  if t==1:
   count,styles,flags,start,stystart=struct.unpack_from('<5I',data,p+8);assert styles==0
   for i in range(count):
    o=struct.unpack_from('<I',data,p+h+4*i)[0];a=p+start+o
    if flags&0x100:
     def readlen(a):
      x=data[a];return (((x&127)<<8)|data[a+1],a+2) if x&128 else (x,a+1)
     clen,a=readlen(a);blen,a=readlen(a);strings.append(data[a:a+blen].decode('utf-8'))
    else:
     ln=struct.unpack_from('<H',data,a)[0];a+=2
     if ln&0x8000:ln=((ln&0x7fff)<<16)|struct.unpack_from('<H',data,a)[0];a+=2
     strings.append(data[a:a+ln*2].decode('utf-16le'))
  elif t==0x180:resource_ids=list(struct.unpack_from('<'+'I'*((n-8)//4),data,p+8))
  elif t==0x102:
   ns,name,ast,asz,count,aid,aclass,astyle=struct.unpack_from('<II6H',data,p+16);assert asz==20
   node={'tag':s(name),'attributes':{},'types':{},'resources':{}}
   for i in range(count):
    ans,an,raw,vsz,res,vt,vd=struct.unpack_from('<IIIHBBI',data,p+16+ast+i*asz);assert vsz==8 and res==0
    key=('android:' if s(ans)==NS else '')+s(an)
    value=s(vd) if vt==3 else bool(vd) if vt==0x12 else vd
    node['attributes'][key]=value;node['types'][key]=vt;node['resources'][key]=resource_ids[an] if an<len(resource_ids) else 0
   nodes.append(node);stack.append(s(name))
  elif t==0x103:
   ns,name=struct.unpack_from('<II',data,p+16);assert stack.pop()==s(name)
  elif t not in (0x100,0x101):raise ValueError(hex(t))
  p+=n
 assert not stack and p==len(data)
 return nodes

if __name__=='__main__':
 if sys.argv[1]=='build':
  b=compile_xml(sys.argv[2]);pathlib.Path(sys.argv[3]).write_bytes(b);print(json.dumps(decode(b),ensure_ascii=False,indent=2))
 elif sys.argv[1]=='dump': print(json.dumps(decode(pathlib.Path(sys.argv[2]).read_bytes()),ensure_ascii=False,indent=2))
