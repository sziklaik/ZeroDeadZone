# ZeroDeadZone 1.0

Production release 1.0.

- package: `hu.sziklai.zerodeadzone.v100`
- versionCode: `10000`
- versionName: `1.0`
- minimum Android API: 26
- Xposed API: 82+

## Design

ZeroDeadZone is package-independent. Runtime behavior is selected from the UI and gesture capabilities actually present; target application package names are not used as behavior exceptions.

- Standard Android scrolling containers keep native tap/long-press touch slop. The otherwise-lost pre-slop displacement is rendered as a direct pixel prefix, then native scrolling/fling takes over. Direct prefixing is axis-aware: a one-axis host never receives synthetic displacement on its orthogonal axis, and an orthogonal gesture does not move a pager/carousel.
- Application-owned custom leaf canvases with an owning framework `GestureDetector` receive their own native `onScroll` listener callbacks from the very first MOVE. No independent `View.scrollY`/translation offset is applied in this case: such a second transform would amplify movement. Detector last-focus is updated for samples already sent, even if the listener returns false, avoiding double-delivery when crossing native touch-slop. Native tap tolerance is preserved. If no owning detector is present, the previous reversible direct-prefix fallback remains.
- Framework `GestureDetector` is the primary pre-slop path for unknown/custom content scrollers, including native regions inside hybrid processes that also contain Compose. Generic-wheel injection is deferred until after the real MOVE and is used only when no framework detector consumed the prefix, preventing double scrolling. Native tap/double-tap/long-press state is left intact.
- Framework `ScaleGestureDetector` gets immediate pinch recognition. Chromium/WebView uses its own separately detected pinch path.
- Chromium/WebView content keeps native touch slop and native text-editing gestures. Pre-slop scrolling uses an independent generic-scroll prefix outside active text editing; editable gestures remain native.
- Compose is detected through the stable `AndroidComposeView` boundary only. No private or obfuscated Compose foundation class names are required. Compose keeps native touch slop; the otherwise-lost pre-slop displacement is supplied as an independent generic-scroll prefix. While Compose reports an active text editor through `onCheckIsTextEditor()`, the complete touch gesture is kept native. Once Compose itself emits the first real `LONG_PRESS` haptic, the remainder of that gesture is also kept completely native and duplicate long-press haptics from re-entrant generic motion are suppressed.
- Native `SeekBar`/`AbsSeekBar` and Material Slider controls are intrinsic direct-drag controls. Custom direct-drag controls can receive zero ordinary touch slop only when their runtime structure and class semantics are consistent with a seek/wave/slider/scrub/knob-style control and they actually handle/intercept touch.
- Custom horizontal pagers retain native paging slop and the native touch stream. Their pre-slop visual displacement is mirrored through `scrollX`; synthetic `HSCROLL` page-step events are not used. A horizontal pager/carousel also acts as an ownership barrier for its own framework GestureDetector, so an orthogonal child gesture cannot move sibling pages/cards early; nested content detectors remain eligible. If the runtime provides the Launcher3/Quickstep `BaseSwipeDetector` capability, an orthogonal card-dismiss gesture gets a card-only `translationY` prefix from the first pixel; at the native drag transition that temporary translation is atomically replaced by the detector's full DOWN-to-MOVE displacement, leaving sibling cards stationary.

## Compatibility notes

The Compose path deliberately avoids private/obfuscated Compose internals. The trade-off is that an independent generic-scroll prefix can be interpreted by some Compose clickables as scroll activity after small finger movement. Active Compose text editing is protected through `onCheckIsTextEditor()`. For non-editable text selection, the first actual Compose long-press haptic freezes synthetic prefixing for the rest of that physical touch, preventing tiny sensor jitter from repeatedly retriggering long-press/selection haptics.

These are deliberate 1.0 compatibility choices rather than app-specific exceptions.

## Signing

Release APKs are signed with the public AOSP testkey. The signing key material is not included in the source archive. See `signing/README.txt`.
