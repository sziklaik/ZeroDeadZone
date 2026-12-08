# ZeroDeadZone 1.2 (Mathlab equation workspace test)

An LSPosed module for immediate scrolling and pinch gestures while preserving
native tap and long-press movement tolerance.

- Package ID: `hu.sziklai.zerodeadzone`
- Version: `1.2` (`versionCode=10002`)
- Minimum Android API: 26
- Application-specific package-name rules: none
- Launcher activity / icon / runtime diagnostics: none
- Signing: public AOSP testkey, v1 + v2 + v3

The v1.2 horizontal Chromium wheel prefix uses `SOURCE_MOUSE` with a
`TOOL_TYPE_FINGER` pointer, avoiding the native physical-mouse-only HSCROLL
sign change introduced in Chromium while retaining legacy pointer-class
compatibility. This affects the synthetic browser pre-slop wheel only.
All real touch events, click/long-click tolerance, pinch acceleration and
non-browser scrolling retain the verified v1.1 implementation.

Build: put the public AOSP testkey (`testkey.pk8`, `testkey.x509.pem` and the
converted `aosp-testkey.p12`) into `signing/`, then run `sh build-v1v2v3.sh`.
Signing keys are not part of this source archive.

Run the included runtime checks with `sh tests/run_generic_chromium_runtime.sh`
and the remaining `tests/run_*.sh` scripts. Device-level visual testing is
still required for each Chromium engine.

Performance-optimized v1.2 build: same versionCode 10002, no functional changes; the test build retains the same version identifiers.

## Generic native canvas detection test (same v1.2 version metadata)

Native equation/workspace canvases identified by existing structural checks no longer need to report `canScrollVertically()` or `canScrollHorizontally()` as true before the per-canvas immediate-MOVE hook is installed. The real touch stream and GestureDetector tap/long-press threshold remain unmodified. Device testing in Mathlab is required; see `README-MATHLAB-TEST.hu.md`.
