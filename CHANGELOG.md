# Changelog

## v1.2 (unchanged versionCode 10002) – generic canvas test (2026-11-15)

- Detect strictly recognized native offset-driven leaf canvases even when `canScrollVertically()` and `canScrollHorizontally()` both return false.
- Leave standard Android scroll/tap handling intact; reuse the existing temporarily lowered app-local slop for native canvas MOVE.
- Cache stable native-canvas shape rejections to reduce repeated reflection on unrelated views.
- Package-independent; test build awaiting device-level validation.


## v1.2 (2026-11-10)

- Unified the horizontal Chromium wheel-prefix direction across engines with
  different physical-mouse wheel polarity. A finger-derived wheel event still
  uses the mouse source's pointer class for legacy Chromium compatibility,
  but no longer triggers the physical-mouse-only horizontal sign correction.
- No application names or package-name-based code paths.
- Preserved the v1.1 reversible pre-slop prefix (tap/long-press tolerance),
  instant pinch-to-zoom and non-browser gesture paths.
- Performance-only revision of v1.2: reduced reflection, temporary allocations
  and redundant state lookups on touch and synthetic-scroll hot paths.
- Version name 1.2, version code 10002, same AOSP testkey signing certificate.

## v1.1 (reference)

- Reversible early scrolling with the native tap and long-press tolerance intact.
- Chromium/WebView runtime recognition without package-dependent special cases.
- No launcher activity or icon.

## v1.2 MenuReturn TEST (2026-11-12)

- A LayeredSwipe a korabban szerkezetileg azonositott lapozok
  szulo- es oldaltipusat futasidoben megjegyzi.
- Menuvisszateres utan azonos oldaltipus eseten egyetlen lathato
  oldal vagy azonos translationX mellett is felismeri a lapozot.
- Az Opera/bongeszok es a korabbi gesztuskezeles valtozatlan.
