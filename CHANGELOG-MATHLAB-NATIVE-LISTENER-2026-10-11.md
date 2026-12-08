# Single-path early MathView scroll (2026-10-11)

Observed: forcing MathView.scrollY throughout drag amplifies the motion. The
app's native onScroll callback was observed throughout the previous trace,
returning false; false does not establish that it had no side effects.

This build removes the source of double scrolling for an app-owned custom leaf
that owns a real framework GestureDetector. On the first MOVE, the detector
listener, associated with the actual touched leaf View, is identified by
capability and relationship (not a package-name special case). When present,
the view is NEVER additionally moved via scrollTo/scrollBy/translation.

Before native touch-slop crossing, each real MOVE is delivered to exactly the
same onScroll listener with its real incremental distanceX/distanceY. The
native detector's mLastFocus is advanced even when the listener returns false;
thus on the first threshold-crossing MOVE the framework calls onScroll only
for the remaining real delta. After crossing, native scroll is untouched.
The stock mAlwaysInTapRegion and touch-slop are never modified. A real tap's
small synthetic scroll is reversed via the SAME onScroll listener before UP.

A custom leaf without a matching framework detector retains the prior direct
scroll prefix. Chromium, Quickstep, other scrollers, slider handling and file
TXT diagnostics are unchanged from the last diagnostic baseline.

This is a diagnostic, device-untested release. The TXT log now includes LEAF
OWNER / LEAF EARLY / LEAF CROSS / LEAF TAP lines for verification.
