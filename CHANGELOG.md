# 1.1 TapTolerance TEST (2026-10-31)

The original 1.1 Release APK remains the untouched baseline. This test build
restores native Chromium touch-slop tolerance to make taps and long presses
compatible with sensor jitter, while enabling the pre-existing reversible
wheel-prefix path for immediate scrolling. It retains package-independent
Chromium/WebView recognition and v1+v2+v3 AOSP testkey signing.
