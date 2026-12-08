"""Static smoke checks for the intentionally restored early scroll and TXT traces."""
from pathlib import Path
p = Path(__file__).resolve().parents[1]/'app/src/main/java/hu/sziklai/zerodeadzone/Entry.java'
s = p.read_text()
assert 'applyBrowserWheelVector(a, s, e, dx, dy);' in s
assert 's.browserNativeStarted = true;' in s
# Tap candidate: undo wheel rather than adding one last scrolling packet at UP.
i = s.index('if (!s.browserNativeStarted && d2 <= s.radiusPx * s.radiusPx)')
a = s[i:s.index('if (!s.browserNativeStarted) {', i+10)]
assert 'applyBrowserWheelVector(a, s, e, 0f, 0f);' in a
assert 'applyBrowserWheelVector(a, s, e, dx, dy);' not in a
assert 'findNativeWebContentSurface(s.target)' in s
assert 'DIRECT_PREFIX_SYNC_STATE' in s
assert 'preScrollOwnedLeafDetector' in s and 'rollbackOwnedLeafTapScroll' in s
assert 'normalLeafRoute == 0' in s and 'normalLeafRoute != 2' in s
assert 'applyNormalDirectVector(s, dx, dy)' in s
assert 'isNativePagedView' in s and 'BaseSwipeDetector' in s
assert 'new File(dir, "ZeroDeadZone-trace.txt")' in s
assert 'traceWriter.execute' in s
print('PASS: browser immediate prefix / click rollback / Mathlab native listener with fallback / Quickstep retained / TXT logger')
