# ZeroDeadZone 1.1 TapTolerance TEST

Same package (`hu.sziklai.zerodeadzone`), version (`1.1`, code `10001`),
AOSP testkey and v1+v2+v3 signature schemes as the reference release.

Preserves Chromium's native touch slop (tap and long-press tolerance) while
using its pre-existing reversible, synthetic wheel prefix for immediate
one-finger scroll. Includes native pinch fallback and framework scale detector.
No application-specific package name checks, launcher UI, icon, or diagnostics.

See `CHANGELOG-TAP-TOLERANCE-2026-10-31.hu.md`. Local runtime tests
cannot validate actual Chromium touch behavior on a physical device.
