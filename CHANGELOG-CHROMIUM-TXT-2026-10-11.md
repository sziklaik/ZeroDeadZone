# Chromium rolling TXT diagnostic (2026-10-11)

- Mathlab, Chromium and Quickstep gesture-handling logic unchanged compared with `ZeroDeadZone-v1.0-mathlab-single-native-scroll`.
- Added a dedicated Chromium/WebView rolling diagnostic capturing DOWN, MOVE (first 48 and every 12th), UP/CANCEL, dispatch returns, tap radius, editor/native/bypass states, synthetic wheel acceptance and changes.
- Includes stale/orphan touch stream detection and Chromium-process Activity lifecycle records.
- Writes asynchronously to `Android/data/<actual application package>/files/ZeroDeadZone-chromium-trace.txt`, retaining the previous segment as `ZeroDeadZone-chromium-trace-previous.txt`. Each segment is at most ~5 MiB.
- No LSPosed or logcat output is required. Logs never include URL or web-page text.
- The diagnostic does **not** fix the intermittent Chromium failure or the Mathlab pre-slop issue.
