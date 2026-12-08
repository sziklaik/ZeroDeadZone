from inspect_dex import Dex
import zipfile,sys
sizes={0x00:1,0x01:1,0x02:2,0x03:3,0x04:1,0x05:2,0x06:3,0x07:1,0x08:2,0x09:3,0x0a:1,0x0b:1,0x0c:1,0x0d:1,0x0e:1,0x0f:1,0x10:1,0x11:1,0x12:1,0x13:2,0x14:3,0x15:2,0x16:2,0x17:3,0x18:5,0x19:2,0x1a:2,0x1b:3,0x1c:2,0x1d:1,0x1e:1,0x1f:2,0x20:2,0x21:1,0x22:2,0x23:2,0x24:3,0x25:3,0x26:3,0x27:1,0x28:1,0x29:2,0x2a:3,0x2b:3,0x2c:3}
for x in range(0x2d,0x3e):sizes[x]=2
for x in range(0x44,0x6e):sizes[x]=2
for x in range(0x6e,0x79):sizes[x]=3
for x in range(0x7b,0x90):sizes[x]=1
for x in range(0x90,0xb0):sizes[x]=2
for x in range(0xb0,0xd0):sizes[x]=1
for x in range(0xd0,0xe3):sizes[x]=2
names={0:'nop',7:'move-object',10:'move-result',11:'move-result-wide',12:'move-result-object',14:'return-void',15:'return',16:'return-wide',17:'return-object',18:'const4',19:'const16',20:'const32',26:'const-string',28:'const-class',31:'check-cast',32:'instance-of',34:'new-instance',35:'new-array',40:'goto',41:'goto16',42:'goto32',50:'if-eq',51:'if-ne',52:'if-lt',53:'if-ge',54:'if-gt',55:'if-le',56:'if-eqz',57:'if-nez',58:'if-ltz',59:'if-gez',60:'if-gtz',61:'if-lez',70:'aget-object',77:'aput-object',84:'iget-object',96:'sget',98:'sget-object',103:'sput',105:'sput-object',110:'invoke-virtual',111:'invoke-super',112:'invoke-direct',113:'invoke-static',114:'invoke-interface',132:'long-to-int',135:'float-to-int',144:'add-int',145:'sub-int',146:'mul-int'}
for file in (sys.argv[1:] if __name__ == "__main__" else []):
 d=Dex(zipfile.ZipFile(file).read('classes.dex')); print('\nFILE',file);print('FIELDS',d.fields)
 for cls in d.classes:
  for m in cls['methods']:
   print('\nMETHOD',m['method'],'regs',m.get('regs'),'in',m.get('ins'),'access',m['access']);a=m.get('insns',[]);i=0
   while i<len(a):
    op=a[i]&255;n=sizes.get(op,1);text=''
    if op in (0x1a,):text=repr(d.strings[a[i+1]])
    if op in (0x1c,0x1f,0x20,0x22,0x23):text=d.types[a[i+1]]
    if op in range(0x52,0x6e):text=str(d.fields[a[i+1]])
    if op in range(0x6e,0x73):
     c=a[i]>>12;g=(a[i]>>8)&15;rs=[(a[i+2]>>(j*4))&15 for j in range(4)]+[g];text=str(d.methods[a[i+1]])+' ARGS '+str(rs[:c])
    if op in range(0x32,0x3e):text='TO '+str(i+(a[i+1] if a[i+1]<32768 else a[i+1]-65536))
    if op==0x28:text='TO '+str(i+((a[i]>>8) if a[i]>>8<128 else (a[i]>>8)-256))
    print('%04d'%i, names.get(op,'op%02x'%op), ' '.join('%04x'%v for v in a[i:i+n]),text);i+=n
