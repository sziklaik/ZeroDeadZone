#!/usr/bin/env python3
"""Validates the evidence used for the native Mathlab canvas patch.

Usage: python3 tests/verify_mathlab_apk_dex.py /path/to/base.apk
No app APK bytes are bundled with ZeroDeadZone.
"""
import sys,zipfile
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'local-toolchain'))
from inspect_dex import Dex
from disasm import sizes

assert len(sys.argv)==2, 'Pass the user-provided Mathlab base.apk as argument'
with zipfile.ZipFile(sys.argv[1]) as z:
    d=Dex(z.read('classes2.dex'))
classes={c['class']:c for c in d.classes}
view='Lus/mathlab/android/math/MathView;'
listener=view[:-1]+'$c;'
assert classes[view]['super']=='Landroid/view/View;'
assert classes[listener]['super']=='Landroid/view/GestureDetector$SimpleOnGestureListener;'
listener_methods={m['method'][1] for m in classes[listener]['methods']}
assert not 'onScroll' in listener_methods
assert {'onDown','onSingleTapUp','onDoubleTap'}<=listener_methods
methods={m['method'][1]:m for m in classes[view]['methods']}
assert {'onTouchEvent','getOffsetY','setOffsetY','computeScroll','computeVerticalScrollOffset','X'}<=methods.keys()
fields={(f[1],f[2]) for f in d.fields if f[0]==view}
assert {('T','I'),('D','Z'),('E','Z'),('w','F'),('J','Landroid/view/GestureDetector;'),('Q','Landroid/view/VelocityTracker;'),('V','Landroid/widget/OverScroller;'),('W','Landroid/widget/OverScroller;')}<=fields

def insns(m):
 a=m['insns'];i=0
 while i<len(a):
  op=a[i]&255
  yield i,op,a[i+1] if i+1<len(a) else None
  i+=sizes.get(op,1)

ctor=[m for m in classes[view]['methods'] if m['method'][1]=='<init>' and m.get('insns') and len(m['insns'])>100][0]
inst=list(insns(ctor)); captures=[]
for idx,(off,op,operand) in enumerate(inst):
 if op==0x6e and d.methods[operand][:2]==('Landroid/view/ViewConfiguration;','getScaledTouchSlop'):
  captures.append((idx,off))
assert captures
ci=captures[0][0]
assert any(op==0x59 and d.fields[f][:2]==(view,'T') for off,op,f in inst[ci+1:ci+5])
touch=list(insns(methods['onTouchEvent']))
reads={d.fields[f][1] for off,op,f in touch if op in range(0x52,0x59) and d.fields[f][0]==view}
writes={d.fields[f][1] for off,op,f in touch if op in range(0x59,0x60) and d.fields[f][0]==view}
assert 'T' in reads and {'D','E'}<=writes
assert any(op==0x70 and d.methods[m][:2]==(view,'X') for off,op,m in touch)
print('PASS: MathView caches ViewConfiguration.touchSlop in T; native drag threshold reads T; D/E flags, X native scrolling; MathView$c does not override onScroll')
