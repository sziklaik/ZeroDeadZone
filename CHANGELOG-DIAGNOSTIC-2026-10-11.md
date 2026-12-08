# ZeroDeadZone 1.0 – Chromium/Mathlab TXT diagnostic recovery

- Restored the pre-regression immediate-scroll implementation from the earlier Quickstep-pixel-fix source (proven immediate for Chromium and Mathlab in device feedback).
- Kept Quickstep/FallbackRecentsView treatment unchanged.
- Browser: stopped injecting extra wheel events on ACTION_UP; a sub-slop tap cancels its provisional wheel displacement before native UP. CANCEL also rolls back the pre-scroll when native drag has not started.
- Added per-target-app `ZeroDeadZone-trace.txt`, written asynchronously to `getExternalFilesDir(null)` so LSPosed logging is unnecessary. The file uses actual newline characters. Each process clears its trace on its first write and caps at 2,400 lines.
- Trace includes touch DOWN/MOVE/UP, view/class/hierarchy, native scroll view position, touch slop, native/early-scroll handoff, GestureDetector fields/listener, browser wheel acceptance, editor guard, click-within-slop, and output scroll.
- Remaining limitation: Mathlab's previously observed 1–2px anchor mismatch is NOT claimed solved. This version gathers the needed coordinate/gesture information while restoring immediacy.
- Do not infer a bug is fixed merely from a successful static build; runtime testing is required.
