#!/usr/bin/env python3
"""Verify the exact Chromium navigation-overlay structural findings against the user's Kiwi APK."""
import sys,zipfile
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'local-toolchain'))
from inspect_dex import Dex
from disasm import sizes
if len(sys.argv)!=2:raise SystemExit('Usage: verify_kiwi_navigation_overlay_dex.py <kiwi.apk>')
d=Dex(zipfile.ZipFile(sys.argv[1]).read('classes.dex'))
by_name={c['class']:c for c in d.classes}
wrapper=by_name['Lrs1;'];owner=by_name['Llg0;'];cleaner=by_name['Lkg0;']
assert wrapper['super']=='Landroid/view/ViewGroup;'
assert owner['super']=='Landroid/widget/FrameLayout;'
assert ('Lrs1;','u','Lorg/chromium/chrome/browser/gesturenav/NavigationBubble;') in d.fields
assert ('Llg0;','n','Lrs1;') in d.fields

def invocations(c,method):
 hits=[]
 for m in c['methods']:
  if m['method'][1]!=method:continue
  ins=m.get('insns',());i=0
  while i<len(ins):
   op=ins[i]&255;n=sizes.get(op,1)
   if 0x6e<=op<=0x78 and i+1<len(ins):hits.append(d.methods[ins[i+1]])
   i+=max(n,1)
 return hits
assert any(x[1]=='removeView' and x[0]=='Landroid/view/ViewGroup;'
           for x in invocations(cleaner,'run')), 'Kiwi native cleanup should remove overlay wrapper'
assert any(x[1]=='setVisibility' for x in invocations(owner,'onChildViewRemoved')), 'owner should hide itself when last child removed'
print('PASS: Kiwi 139 rs1 NavigationBubble wrapper, lg0 FrameLayout owner, native removal and owner hide')
