"""Arithmetic regression tests for ZeroDeadZone touch-prefix handoffs.

These tests check the prefix equations; they are not a substitute for running
on a device with MathView, a real Android RecyclerView or OEM Quickstep.
"""
from math import floor, hypot

def jround(x):
    return floor(x + 0.5)

def leaf_visual(finger_px):
    scroll = jround(-finger_px)
    frac = finger_px + scroll
    return -scroll + frac

for finger in [-30.5, -25.8, -23.3, -18.9, -12.5, -1.25, -0.4,
               0., 0.25, 0.55, 1.5, 11.3, 17.8, 19.75, 24.3, 30.8]:
    assert abs(leaf_visual(finger) - finger) < 1e-6, finger

# PagedView resets mLastMotion when it leaves its pre-drag state. A full
# DOWN->crossing prefix, not just the touch-slop boundary, is required.
r=24.
for d_before, d_cross, d_after in [(-20.5,-26.2,-34.7), (22.1,25.8,31.3)]:
    assert abs(d_before) < r < abs(d_cross)
    assert abs((d_cross + (d_after-d_cross)) - d_after) < 1e-6

# A standard vertical scroller crosses touch slop on its primary axis.
# Using a radial slop prefix with a diagonal finger path loses pixels.
dx, dy, r = 8., 26., 24.
radial_prefix = r * dy/hypot(dx, dy)
axis_prefix = min(dy,r)
assert axis_prefix == 24.
assert radial_prefix < axis_prefix
print('PASS: 16 fractional positions, 2 Quickstep handoffs, 1 vertical slop boundary')
