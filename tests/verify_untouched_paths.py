#!/usr/bin/env python3
"""Check the Chromium + Launcher handler source against the last signed release."""
from pathlib import Path
import sys

now=Path('app/src/main/java/hu/sziklai/zerodeadzone/Entry.java').read_text()
old=Path(sys.argv[1]).read_text()
def method(src,marker):
 i=src.index(marker)
 a=src.index('{',i)
 depth=0
 for k in range(a,len(src)):
  if src[k]=='{':depth+=1
  if src[k]=='}':
   depth-=1
   if depth==0:return src[i:k+1]
 raise AssertionError(marker)
for marker in ('private static void handleBrowserBefore(',
               'private static void installBaseSwipeDetectorHandoffHook(',
               'private static void installChromiumMinScalingSpanHook(',
               'private static void handleCustomHorizontalPagerBefore('):
 assert method(now,marker)==method(old,marker),marker
print('PASS: Chromium touch, Chromium pinch, Quickstep swipe and native pager paths byte-identical to last release')
