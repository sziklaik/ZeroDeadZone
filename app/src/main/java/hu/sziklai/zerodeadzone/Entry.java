package hu.sziklai.zerodeadzone;

import android.app.Activity;
import android.graphics.Matrix;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.AbsListView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * ZeroDeadZone v1.2.
 *
 * Package-independent capability architecture:
 *
 *  - Known Android scrolling containers receive only the otherwise-lost
 *    pre-touch-slop displacement as a direct pixel prefix.
 *  - Any framework GestureDetector may receive pre-slop onScroll callbacks
 *    while its native tap/double-tap/long-press state remains untouched.
 *  - Framework ScaleGestureDetector span/min-span thresholds are removed for
 *    real multi-pointer gestures.
 *  - Chromium/WebView behavior is detected solely from runtime classes and
 *    content capabilities. No target application's package name is consulted.
 *  - Custom controls are handled conservatively: zero touch slop is limited to
 *    semantically identifiable direct-drag controls, while custom scrollers use
 *    independent pre-slop visual prefixes and keep native click/long-click slop.
 *  - Compose is handled only through the stable AndroidComposeView boundary;
 *    no private/obfuscated Compose foundation class names are required.
 *
 * Preserve native Chromium touch slop for taps/long-presses. Chromium
 * scrolling uses the original, independent pre-slop wheel-prefix path.
 */
public final class Entry implements IXposedHookLoadPackage {
    private static final float FALLBACK_SLOP_DP = 8.0f;
    private static final String EXTRA_ACTUAL = "zdd32_actual";
    private static final String EXTRA_DISPATCH_PINCH = "zdd100_dispatch_pinch";
    private static final float CHROMIUM_PINCH_CROSS_EPS_PX = 1.0f;
    private static final long[] EDITABLE_RECHECK_DELAYS_MS =
            {0L, 16L, 48L, 96L, 180L, 320L};

    // Per-UI-thread scratch buffers; MotionEvent.obtain copies these pointers.
    private static final ThreadLocal<int[]> SCREEN_LOCATION = new ThreadLocal<int[]>();
    private static final ThreadLocal<WheelScratch> WHEEL_SCRATCH =
            new ThreadLocal<WheelScratch>();

    private static final class WheelScratch {
        final MotionEvent.PointerProperties property = new MotionEvent.PointerProperties();
        final MotionEvent.PointerCoords coord = new MotionEvent.PointerCoords();
        final MotionEvent.PointerProperties[] properties = {property};
        final MotionEvent.PointerCoords[] coords = {coord};
        WheelScratch() { property.id = 0; }
    }

    private static int[] screenLocationBuffer() {
        int[] loc = SCREEN_LOCATION.get();
        if (loc == null) {
            loc = new int[2];
            SCREEN_LOCATION.set(loc);
        }
        return loc;
    }

    private static WheelScratch wheelScratch() {
        WheelScratch scratch = WHEEL_SCRATCH.get();
        if (scratch == null) {
            scratch = new WheelScratch();
            WHEEL_SCRATCH.set(scratch);
        }
        return scratch;
    }
    // Allow the browser's legitimate navigation-bubble exit animation to finish.
    // A later DOWN cannot legitimately be owned by the old swipe overlay.
    private static final long CHROMIUM_NAV_STALE_AFTER_MS = 350L;
    private static final WeakHashMap<Activity, State> STATES = new WeakHashMap<Activity, State>();
    private static final WeakHashMap<View, State> CUSTOM_WHEEL_GUARDS =
            new WeakHashMap<View, State>();
    private static final WeakHashMap<Class<?>, Boolean> CUSTOM_INTERCEPT_HOOKED =
            new WeakHashMap<Class<?>, Boolean>();
    // Learn a pager's concrete host/page *types* from a verified, overlapping
    // translated-page layout. Navigation can temporarily recycle a second page
    // or reset translations; a subsequent DOWN should still find the same
    // page owner. This is learned at runtime, never from an app/package name.
    private static final WeakHashMap<Class<?>, Class<?>> LEARNED_LAYERED_PAGERS =
            new WeakHashMap<Class<?>, Class<?>>();
    private static final ThreadLocal<Boolean> COMPOSE_DISCOVERY_GUARD =
            new ThreadLocal<Boolean>();

    private static volatile boolean hooked;
    private static volatile boolean chromiumProcess;
    // Enabled only if the process actually contains Chromium's native helper.
    // The WebView provider may supply it through a separate classloader.
    private static final Set<Class<?>> NATIVE_SPAN_HOOKED = new HashSet<Class<?>>();
    private static volatile boolean nativeSpanHookInstalled;
    private static volatile ClassLoader appClassLoader;
    private static volatile int originalTouchSlopPx = -1;
    private static volatile int originalPagingTouchSlopPx = -1;
    // Classes which demonstrably request ViewConfiguration paging slop from
    // their own ViewGroup gesture code.  This is a runtime capability marker,
    // not a target-package or class-name allow-list.
    private static final Set<String> CUSTOM_PAGING_VIEWGROUP_CLASSES =
            new HashSet<String>();

    private static final ThreadLocal<Boolean> GESTURE_PREFIX_ALLOWED =
            new ThreadLocal<Boolean>();
    // True only when a framework GestureDetector listener actually consumed
    // the manual pre-slop onScroll callback during the current dispatch.
    // Custom generic-wheel fallback is deferred until after the real touch
    // dispatch and runs only when this stays false.
    private static final ThreadLocal<Boolean> GESTURE_PREFIX_HANDLED =
            new ThreadLocal<Boolean>();
    private static final ThreadLocal<View> GESTURE_HORIZONTAL_BARRIER =
            new ThreadLocal<View>();
    // When a reversible custom-leaf visual prefix is active, keep the owning
    // framework GestureDetector's mLastFocus aligned with that already-rendered
    // displacement.  This lets the native detector cross touch slop with only
    // the residual MOVE delta, avoiding a visible rollback/restart seam.
    private static final ThreadLocal<State> DIRECT_PREFIX_SYNC_STATE =
            new ThreadLocal<State>();
    // A horizontal pager/card stack can have an orthogonal swipe detector for
    // dismissing the touched card.  The card-only pre-slop translation is handed
    // to a runtime-detected Launcher3 BaseSwipeDetector on the same dispatch.
    private static final ThreadLocal<State> ORTHOGONAL_SWIPE_STATE =
            new ThreadLocal<State>();
    // True only while Activity.dispatchTouchEvent is delivering a touch whose
    // target is an AndroidComposeView.  Keep all ViewConfiguration slop values
    // stock in that synchronous path; Compose immediacy is supplied through an
    // independent generic-scroll prefix instead of by collapsing tap slop.
    private static final ThreadLocal<Boolean> COMPOSE_TOUCH_DISPATCH =
            new ThreadLocal<Boolean>();

    // Application-owned canvas scrollers may keep their *own* cached copy of
    // ViewConfiguration.touchSlop, independently from GestureDetector. When a
    // canvas exposes a native drawing offset, velocity tracking, a detector,
    // and two fling scrollers, hook its own onTouchEvent rather than moving the
    // View (or calling an inherited, inert onScroll callback). No package or
    // target class name is used in this capability check.
    private static final WeakHashMap<Class<?>, Field> CANVAS_NATIVE_SLOP_HOOKED =
            new WeakHashMap<Class<?>, Field>();
    // A class missing the required methods/drag flags cannot become eligible
    // in a later gesture. Cache that static rejection: do not throw the same
    // reflective lookup exception on every tap of an unrelated leaf View.
    private static final WeakHashMap<Class<?>, Boolean> CANVAS_NATIVE_SHAPE_REJECTED =
            new WeakHashMap<Class<?>, Boolean>();
    private static final ThreadLocal<State> CANVAS_NATIVE_TOUCH_STATE =
            new ThreadLocal<State>();
    private static final String EXTRA_CANVAS_STOCK_SLOP = "zdd_canvas_stock_slop";

    // Cached framework GestureDetector internals.  They are resolved once per
    // non-Chromium process so the hot MOVE path does not perform field lookup.
    private static volatile Field gdListenerField;
    private static volatile Field gdCurrentDownField;
    private static volatile Field gdAlwaysInTapRegionField;
    private static volatile Field gdIsDoubleTappingField;
    private static volatile Field gdInLongPressField;
    private static volatile Field gdInContextClickField;
    private static volatile Field gdLastFocusXField;
    private static volatile Field gdLastFocusYField;
    private static volatile Field gdDownFocusXField;
    private static volatile Field gdDownFocusYField;
    private static volatile Field gdTouchSlopSquareField;
    private static volatile Method gdOnScrollMethod;

    // Optional Launcher3/Quickstep swipe-detector capability.  No launcher
    // package name is consulted; these are installed only if the runtime class
    // and the expected displacement fields are actually present.
    private static volatile boolean baseSwipeHandoffAvailable;


    private static final class State {
        float downRawX, downRawY;
        float lastRawX, lastRawY;
        float radiusPx;
        long downTime;
        boolean down;
        boolean multiTouch;
        boolean canvasNativeImmediate;
        View target;
        // A horizontal pager/carousel ancestor owns directional arbitration.
        // Never call unrelated GestureDetector.onScroll listeners early while
        // such a parent is active; doing so can move sibling pages/cards on a
        // vertical child gesture (for example a dismiss swipe).
        View horizontalGestureBarrier;
        boolean gestureDetectorPrefixActive;

        boolean normalNativeStarted;
        boolean normalBypass;
        View normalScrollHost;
        int normalAppliedX;
        int normalAppliedY;
        // Plain custom leaf canvases can legitimately use View.scrollX/scrollY
        // as their visual pan state while keeping their own native GestureDetector
        // for tap/fling recognition. The prefix is reversible for taps; when the
        // leaf owns a framework GestureDetector, mLastFocus is synchronized so
        // the native crossing MOVE contains only the not-yet-rendered remainder.
        boolean normalRollbackDirectPrefix;
        // Custom app-owned leaf: the first real MOVE decides whether its own
        // framework GestureDetector owns scrolling (1), or the legacy direct
        // visual prefix is needed because there is no matching detector (2).
        // Zero means undecided. Once chosen, a gesture never mixes the paths.
        int normalLeafRoute;
        Object normalLeafDetector;
        float normalLeafManualScrollX;
        float normalLeafManualScrollY;
        boolean normalDirectFocusSynced;
        // The first native MOVE which crosses touch slop must include the
        // remaining raw displacement instead of losing the last 1-3 pixels.
        boolean normalDirectCrossing;
        int normalStartScrollX;
        int normalStartScrollY;
        // Integer View.scrollTo cannot represent fractional touch positions.
        // For an application-owned leaf canvas only, mirror the subpixel
        // remainder as a reversible fraction of its own translation.
        float normalFractionX;
        float normalFractionY;
        boolean normalFractionApplied;

        // In a horizontal pager/carousel, an orthogonal vertical gesture can
        // belong to only the touched page/card (for example swipe-to-dismiss).
        // Translate that single card before native drag starts rather than
        // scrolling the whole pager and moving all siblings.
        View orthogonalCardHost;
        float orthogonalCardStartTranslationY;
        float orthogonalCardAppliedY;
        boolean orthogonalCardNativeStarted;

        // Custom ViewGroup scrollers which expose canScroll*() but cannot be
        // moved safely with View.scrollBy(). Keep their native touch slop for
        // click/long-click ownership and render only the lost prefix through
        // an independent ACTION_SCROLL stream.
        View normalWheelHost;
        float normalWheelX;
        float normalWheelY;

        // Unknown/custom horizontal pagers are kept on their completely native
        // touch stream and stock paging slop.  Only their otherwise-lost visual
        // pre-slop displacement is mirrored through scrollX.
        View normalPagerHost;
        int normalPagerStartScrollX;
        int normalPagerAppliedFingerX;
        float normalPagerSlopPx;
        // Modern PagedView resets mLastMotion at native drag recognition;
        // its prefix must retain the entire DOWN-to-crossing displacement.
        boolean normalPagerFullCrossing;
        // Preview for non-reporting, overlapping-page custom ViewGroups.
        // This is a drawing offset only: touch dispatch and tap slop stay native.
        boolean layeredPagerPrefix;

        // Compose is a single AndroidComposeView at the View layer.  Its
        // canScroll* methods are semantics-aware, while View.scrollBy() would
        // incorrectly move the whole UI root.  Use independent ACTION_SCROLL
        // motion only for the otherwise-lost pre-slop prefix.
        View composeHost;
        float composeWheelX;
        float composeWheelY;
        boolean composeEditableGuard;
        // Armed by the first real Compose LONG_PRESS haptic. Once armed, the
        // current pointer gesture remains completely native: no more synthetic
        // generic-scroll prefix is injected and duplicate LONG_PRESS haptics
        // caused by re-entrant generic motion are suppressed.
        boolean composeLongPressGuard;

        // Monotonic MotionEvent event time of the previous completed gesture;
        // deliberately survives resetForDown/cleanupBrowserState.
        long lastChromiumTouchEndEventTime;
        boolean browserMode;
        // Once Chromium reports an active web text editor for this touch, never
        // inject synthetic wheel-prefix events for the remainder of the gesture.
        // This preserves the native insertion long-press / Paste popup path.
        boolean browserEditableGuard;
        boolean browserNativeStarted;
        boolean browserBypass;
        View browserContent;
        // Cache the method, not its live editable-state result.
        Method browserTextEditorMethod;
        boolean browserTextEditorMethodResolved;
        float browserWheelX;
        float browserWheelY;

        // Chromium has a separate native span-slop threshold (roughly
        // 2 * touchSlop).  Keep the real two-finger MotionEvent stream, but
        // temporarily scale pointer separation by one constant gain so native
        // recognition begins immediately while later scale ratios remain exact.
        boolean browserPinchTracking;
        boolean browserPinchTransformReady;
        int browserPinchMoveCount;
        float browserPinchInitialSpan;
        float browserPinchSpanSlopPx;
        float browserPinchTransformGain;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) throws Throwable {
        synchronized (Entry.class) {
            if (hooked) return;
            hooked = true;
        }
        appClassLoader = p.classLoader;
        chromiumProcess = isChromiumProcess(p);
        // WebView providers can have a different ClassLoader from the app and
        // can be initialized long after the process has loaded. Detect actual
        // provider creation, regardless of the application's package name.
        installWebViewProviderHook();
        installSlopObserverHook();
        installComposeLongPressHapticGuard();
        installGestureHook();
        // Install the framework GestureDetector hook everywhere.  Runtime
        // gating prevents it from running on known standard scroll containers
        // or web content, so selection is based on UI capability rather than app.
        installGestureDetectorPrefixHook();
        installBaseSwipeDetectorHandoffHook(p.classLoader);
        // Compose is handled package-independently at AndroidComposeView level
        // by the semantics-aware generic-scroll prefix below.  Do not also hook
        // private/obfuscated Compose gesture internals, which can vary by build.
        // Pinch detection has its own span dead zone, independent from the
        // one-finger scroll slop.  Remove it for framework ScaleGestureDetector
        // users without touching single-finger tap/scroll state. Chromium web
        // content uses its own native C++ scale detector, so do not also patch
        // the framework detector in Chromium processes: running both paths can
        // create a tiny scale response as soon as the second finger lands.
        // Framework scale thresholds are independent of single-finger touch slop.
        // Do not collapse the native Chromium touch slop: it also protects taps.
        installScaleGestureDetectorImmediateHook();
        if (chromiumProcess) {
            // Runtime-detected Chromium/WebView engines have a separate native
            // minimum scaling span. This is not an app-specific allow-list.
            installChromiumMinScalingSpanHook(p.classLoader);
        }
    }

    /**
     * Recognize a canvas with an independently cached touch-slop threshold.
     * This is a structural check against the actual runtime class: the native
     * offset is exposed by getOffsetY()/setOffsetY(), while native drags and
     * flings run through its own touch handler and OverScroller instances.
     *
     * Do not change ViewConfiguration or the GestureDetector; a gesture stays
     * under the original tap/long-press policy. Only the single-pointer MOVE
     * path inside that canvas's *own* onTouchEvent sees the minimum positive
     * threshold 1, restored immediately in the corresponding after hook.
     */
    private static boolean installNativeCanvasImmediateTouch(final View leaf) {
        if (leaf == null || leaf instanceof ViewGroup) return false;
        final Class<?> cls = leaf.getClass();
        synchronized (CANVAS_NATIVE_SLOP_HOOKED) {
            if (CANVAS_NATIVE_SLOP_HOOKED.containsKey(cls)) return true;
            if (CANVAS_NATIVE_SHAPE_REJECTED.containsKey(cls)) return false;
            try {
                if (cls.getSuperclass() != View.class) return false;
                Method offsetGet = cls.getDeclaredMethod("getOffsetY");
                Method offsetSet = cls.getDeclaredMethod("setOffsetY", Float.TYPE);
                if (offsetGet.getReturnType() != Float.TYPE
                        || offsetSet.getReturnType() != Void.TYPE) return false;
                cls.getDeclaredMethod("computeVerticalScrollOffset");
                cls.getDeclaredMethod("computeScroll");
                final Method nativeTouch = cls.getDeclaredMethod(
                        "onTouchEvent", MotionEvent.class);

                int detectors = 0;
                int velocities = 0;
                int flings = 0;
                for (Field f : cls.getDeclaredFields()) {
                    Class<?> type = f.getType();
                    if ("android.view.GestureDetector".equals(type.getName())) detectors++;
                    if ("android.view.VelocityTracker".equals(type.getName())) velocities++;
                    if ("android.widget.OverScroller".equals(type.getName())) flings++;
                }
                if (detectors != 1 || velocities != 1 || flings < 2) return false;
                int stock = ViewConfiguration.get(leaf.getContext()).getScaledTouchSlop();
                if (stock < 2 || stock > 96) return false;

                // The cached touch slop is initialized from ViewConfiguration
                // during the canvas constructor. Identify it from its VALUE,
                // not an obfuscated/private field name. Ambiguous candidates
                // fail closed instead of changing an unrelated integer field.
                Field candidate = null;
                for (Field f : cls.getDeclaredFields()) {
                    if (f.getType() != Integer.TYPE) continue;
                    f.setAccessible(true);
                    if (f.getInt(leaf) != stock) continue;
                    if (candidate != null) {
                        return false;
                    }
                    candidate = f;
                }
                if (candidate == null) {
                    return false;
                }
                final Field slop = candidate;
                // In the verified canvas implementation, the two short-lived
                // native drag flags are D (vertical) and E (horizontal). Native
                // onTouchEvent normally resets them on UP, but a tolerated
                // single-tap can return from GestureDetector BEFORE that reset.
                // Require and validate both fields before enabling early drags.
                final Field verticalDrag = cls.getDeclaredField("D");
                final Field horizontalDrag = cls.getDeclaredField("E");
                if (verticalDrag.getType() != Boolean.TYPE
                        || horizontalDrag.getType() != Boolean.TYPE) return false;
                verticalDrag.setAccessible(true);
                horizontalDrag.setAccessible(true);

                XposedBridge.hookMethod(nativeTouch, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        Object arg = param.args == null || param.args.length == 0
                                ? null : param.args[0];
                        if (!(arg instanceof MotionEvent)) return;
                        MotionEvent e = (MotionEvent) arg;
                        State state = CANVAS_NATIVE_TOUCH_STATE.get();
                        if (state == null || !state.down || !state.canvasNativeImmediate
                                || state.target != param.thisObject
                                || e.getDownTime() != state.downTime) return;
                        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                            // An early drag inside the native tap radius can
                            // make GestureDetector consume UP before the app's
                            // original UP cleanup. Never leak D/E into the next
                            // touch sequence.
                            try {
                                verticalDrag.setBoolean(param.thisObject, false);
                                horizontalDrag.setBoolean(param.thisObject, false);
                            } catch (Throwable ignored) { }
                            return;
                        }
                        if (e.getActionMasked() != MotionEvent.ACTION_MOVE
                                || e.getPointerCount() != 1 || state.multiTouch) return;
                        try {
                            int original = slop.getInt(param.thisObject);
                            if (original <= 1 || original > 96) return;
                            param.setObjectExtra(EXTRA_CANVAS_STOCK_SLOP,
                                    Integer.valueOf(original));
                            slop.setInt(param.thisObject, 1);
                        } catch (Throwable ignored) { }
                    }
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        Object arg = param.args == null || param.args.length == 0
                                ? null : param.args[0];
                        if (arg instanceof MotionEvent) {
                            MotionEvent e = (MotionEvent)arg;
                            int action = e.getActionMasked();
                            if (action == MotionEvent.ACTION_UP
                                    || action == MotionEvent.ACTION_CANCEL) {
                                State state = CANVAS_NATIVE_TOUCH_STATE.get();
                                if (state != null && state.canvasNativeImmediate
                                        && state.target == param.thisObject) {
                                    try {
                                        verticalDrag.setBoolean(param.thisObject, false);
                                        horizontalDrag.setBoolean(param.thisObject, false);
                                    } catch (Throwable ignored) { }
                                }
                            }
                        }
                        Object previous = param.getObjectExtra(EXTRA_CANVAS_STOCK_SLOP);
                        if (!(previous instanceof Integer)) return;
                        try {
                            slop.setInt(param.thisObject, ((Integer)previous).intValue());
                        } catch (Throwable ignored) { }
                    }
                });
                CANVAS_NATIVE_SLOP_HOOKED.put(cls, slop);
                return true;
            } catch (NoSuchMethodException ex) {
                CANVAS_NATIVE_SHAPE_REJECTED.put(cls, Boolean.TRUE);
                return false;
            } catch (NoSuchFieldException ex) {
                CANVAS_NATIVE_SHAPE_REJECTED.put(cls, Boolean.TRUE);
                return false;
            } catch (Throwable ex) {
                return false;
            }
        }
    }

    private static boolean isChromiumProcess(XC_LoadPackage.LoadPackageParam p) {
        try {
            ClassLoader cl = p.classLoader;
            if (cl == null) return false;
            String[] probes = new String[] {
                    "org.chromium.ui.gfx.ViewConfigurationHelper",
                    "org.chromium.ui.base.EventForwarder",
                    "org.chromium.content.browser.ContentView",
                    "org.chromium.content_public.browser.WebContents",
                    "org.chromium.base.ApplicationStatus"
            };
            for (int i = 0; i < probes.length; i++) {
                try {
                    Class.forName(probes[i], false, cl);
                    return true;
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * Probe for a real Chromium WebView provider without modifying Chromium's
     * single-finger touch slop. Zeroing that value also cancels taps and long
     * presses on tiny finger movements: keep its original native tolerance.
     */
    private static boolean hasChromiumConfigurationHelper(ClassLoader cl) {
        if (cl == null) return false;
        try {
            Class.forName("org.chromium.ui.gfx.ViewConfigurationHelper", false, cl);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Observe WebView engine creation by capability rather than app identity. */
    private static void installWebViewProviderHook() {
        try {
            Class<?> factory = Class.forName("android.webkit.WebViewFactory");
            Method getProvider = factory.getDeclaredMethod("getProvider");
            getProvider.setAccessible(true);
            XposedBridge.hookMethod(getProvider, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    tryHookWebViewProvider(param.getResult());
                }
            });
        } catch (Throwable ignored) { }
        // Some Android builds create the provider through another factory path.
        try {
            final Class<?> webView = Class.forName("android.webkit.WebView");
            for (Constructor<?> constructor : webView.getDeclaredConstructors()) {
                XposedBridge.hookMethod(constructor, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Field providerField = webView.getDeclaredField("mProvider");
                            providerField.setAccessible(true);
                            tryHookWebViewProvider(providerField.get(param.thisObject));
                        } catch (Throwable ignored) { }
                    }
                });
            }
        } catch (Throwable ignored) { }
    }

    private static void tryHookWebViewProvider(Object provider) {
        if (provider == null) return;
        try {
            ClassLoader loader = provider.getClass().getClassLoader();
            if (hasChromiumConfigurationHelper(loader)) {
                installChromiumMinScalingSpanHook(loader);
                chromiumProcess = true;
            }
        } catch (Throwable ignored) { }
    }

    private static void installSlopObserverHook() throws Throwable {
        hookSlopGetter("getScaledTouchSlop", true, false);
        // Keep paging slop native.  We only observe which custom ViewGroup
        // actually asks for it so the runtime can recognize pager-like hosts.
        hookSlopGetter("getScaledPagingTouchSlop", false, true);
    }

    private static void hookSlopGetter(
            String name, final boolean captureOriginal, final boolean pagingSlop) {
        try {
            final Method slop = ViewConfiguration.class.getDeclaredMethod(name);
            XposedBridge.hookMethod(slop, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object r = param.getResult();
                        if (!(r instanceof Integer)) return;
                        int value = ((Integer) r).intValue();
                        if (captureOriginal && value > 0) originalTouchSlopPx = value;
                        if (pagingSlop && value > 0) {
                            originalPagingTouchSlopPx = value;
                            Class<?> pagerClass = findCustomPagingViewGroupCaller();
                            if (pagerClass != null) {
                                synchronized (CUSTOM_PAGING_VIEWGROUP_CLASSES) {
                                    CUSTOM_PAGING_VIEWGROUP_CLASSES.add(pagerClass.getName());
                                }
                            }
                        }
                        if (value <= 0) return;

                        // Restore the clickfix policy which was proven good for
                        // Compose text clicks: arbitrary custom ViewGroups never
                        // receive zero ordinary touch slop.  The only ViewGroup
                        // exception is a semantically identifiable composite
                        // direct-drag control (seek/wave/slider/scrubber), which
                        // preserves immediate waveform-style controls without
                        // opening the rule to toolkit/root dispatchers.
                        boolean zero = shouldZeroCustomSlopForCaller();
                        if (zero) param.setResult(Integer.valueOf(0));
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static boolean shouldZeroCustomSlopForCaller() {
        // Never collapse slop while a Compose touch is being dispatched.  Do
        // not, however, disable direct-drag controls process-wide merely because
        // some unrelated part of the process bundles Compose (SystemUI is a
        // common example).  The decision below is caller/capability based.
        Boolean composeDispatch = COMPOSE_TOUCH_DISPATCH.get();
        if (composeDispatch != null && composeDispatch.booleanValue()) return false;

        StackTraceElement[] stack;
        try { stack = Thread.currentThread().getStackTrace(); }
        catch (Throwable t) { return false; }
        if (stack == null) return false;

        Class<?> directDragView = null;
        int relevantFrames = 0;
        for (int i = 0; i < stack.length && relevantFrames < 48; i++) {
            StackTraceElement el = stack[i];
            String n = el.getClassName();
            if (n == null) continue;

            if (n.equals(Thread.class.getName())
                    || n.equals(ViewConfiguration.class.getName())
                    || n.equals(Entry.class.getName())
                    || n.startsWith("de.robv.android.xposed.")
                    || n.startsWith("org.lsposed.")
                    || n.startsWith("java.lang.reflect.")
                    || n.startsWith("java.lang.invoke.")
                    || n.startsWith("jdk.internal.reflect.")
                    || n.startsWith("sun.reflect.")) {
                continue;
            }
            if (n.equals("android.app.ActivityThread")
                    || n.equals("android.os.Looper")
                    || n.equals("android.os.Handler")
                    || n.equals("android.view.ViewRootImpl")
                    || n.equals("android.view.Choreographer")) {
                break;
            }
            relevantFrames++;

            // SeekBar/Material Slider are intrinsically direct-drag controls.
            // They are safe to make immediate even in a process which also uses
            // Compose elsewhere.  This also covers SystemUI brightness sliders
            // implemented with the standard Android control.
            if (isKnownDirectDragToolkitFrame(n)) return true;

            // Any other known gesture toolkit owns its own tap/slop semantics.
            if (isProtectedGestureToolkitFrame(n)) return false;
            if (n.startsWith("java.") || n.startsWith("javax.")
                    || n.startsWith("kotlin.") || n.startsWith("kotlinx.coroutines.")) {
                continue;
            }
            if (n.startsWith("android.")) continue;

            String method = el.getMethodName();
            if (!("<init>".equals(method) || "onTouchEvent".equals(method))) continue;

            Class<?> c = resolveAppClass(n);
            if (c == null) continue;
            try {
                if (View.class.isAssignableFrom(c) && isSemanticDirectDragView(c)) {
                    directDragView = c;
                }
            } catch (Throwable ignored) {
            }
        }
        return directDragView != null;
    }

    private static boolean isKnownDirectDragToolkitFrame(String n) {
        if (n == null) return false;
        return n.equals("android.widget.AbsSeekBar")
                || n.equals("android.widget.SeekBar")
                || n.startsWith("com.google.android.material.slider.BaseSlider")
                || n.equals("com.google.android.material.slider.Slider")
                || n.equals("com.google.android.material.slider.RangeSlider");
    }

    private static boolean isSemanticDirectDragView(Class<?> start) {
        if (start == null) return false;
        boolean semantic = false;
        Class<?> c = start;
        while (c != null && c != ViewGroup.class && c != View.class) {
            try {
                String n = c.getSimpleName();
                if (n != null) {
                    n = n.toLowerCase();
                    if (n.indexOf("seek") >= 0 || n.indexOf("wave") >= 0
                            || n.indexOf("slider") >= 0 || n.indexOf("scrub") >= 0
                            || n.indexOf("knob") >= 0) {
                        semantic = true;
                        break;
                    }
                }
            } catch (Throwable ignored) {
            }
            try { c = c.getSuperclass(); } catch (Throwable t) { c = null; }
        }
        if (!semantic) return false;

        try {
            if (ViewGroup.class.isAssignableFrom(start)) {
                // A semantically explicit slider/seek/scrub/knob/wave control
                // may legitimately own touch either in onTouchEvent() or by
                // intercepting for its thumb/track.  The semantic name gate is
                // what separates it from generic scrolling containers.
                return hasCustomTouchHandler(start) || hasCustomInterceptHandler(start);
            }
            // Leaf controls qualify only if their own hierarchy handles touch.
            // This removes the old over-broad rule where every app-owned leaf
            // View constructor received zero slop.
            return hasCustomTouchHandler(start);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Class<?> findCustomPagingViewGroupCaller() {
        StackTraceElement[] stack;
        try { stack = Thread.currentThread().getStackTrace(); }
        catch (Throwable t) { return null; }
        if (stack == null) return null;

        int relevantFrames = 0;
        for (int i = 0; i < stack.length && relevantFrames < 48; i++) {
            StackTraceElement el = stack[i];
            String n = el.getClassName();
            if (n == null) continue;
            if (n.equals(Thread.class.getName())
                    || n.equals(ViewConfiguration.class.getName())
                    || n.equals(Entry.class.getName())
                    || n.startsWith("de.robv.android.xposed.")
                    || n.startsWith("org.lsposed.")
                    || n.startsWith("java.lang.reflect.")
                    || n.startsWith("java.lang.invoke.")
                    || n.startsWith("jdk.internal.reflect.")
                    || n.startsWith("sun.reflect.")) {
                continue;
            }
            if (n.equals("android.app.ActivityThread")
                    || n.equals("android.os.Looper")
                    || n.equals("android.os.Handler")
                    || n.equals("android.view.ViewRootImpl")
                    || n.equals("android.view.Choreographer")) {
                break;
            }
            relevantFrames++;
            if (isProtectedGestureToolkitFrame(n)) return null;
            if (n.startsWith("java.") || n.startsWith("javax.")
                    || n.startsWith("kotlin.") || n.startsWith("kotlinx.coroutines.")
                    || n.startsWith("android.")) {
                continue;
            }

            String method = el.getMethodName();
            if (!("<init>".equals(method)
                    || "onInterceptTouchEvent".equals(method)
                    || "onTouchEvent".equals(method))) {
                continue;
            }
            Class<?> c = resolveAppClass(n);
            if (c == null) continue;
            try {
                if (ViewGroup.class.isAssignableFrom(c)
                        && hasCustomTouchHandler(c)
                        && hasCustomInterceptHandler(c)) {
                    return c;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static boolean hasCustomTouchHandler(Class<?> start) {
        Class<?> c = start;
        while (c != null && c != View.class && c != ViewGroup.class) {
            try {
                c.getDeclaredMethod("onTouchEvent", MotionEvent.class);
                return true;
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                return false;
            }
            try { c = c.getSuperclass(); } catch (Throwable t) { return false; }
        }
        return false;
    }

    private static boolean hasCustomInterceptHandler(Class<?> start) {
        Class<?> c = start;
        while (c != null && c != ViewGroup.class && c != View.class) {
            try {
                c.getDeclaredMethod("onInterceptTouchEvent", MotionEvent.class);
                return true;
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                return true;
            }
            try { c = c.getSuperclass(); } catch (Throwable t) { return true; }
        }
        return false;
    }

    private static boolean classHierarchyUsesPagingSlop(Class<?> start) {
        Class<?> c = start;
        synchronized (CUSTOM_PAGING_VIEWGROUP_CLASSES) {
            while (c != null && c != ViewGroup.class && c != View.class) {
                try {
                    if (CUSTOM_PAGING_VIEWGROUP_CLASSES.contains(c.getName())) return true;
                } catch (Throwable ignored) {
                }
                try { c = c.getSuperclass(); } catch (Throwable t) { c = null; }
            }
        }
        return false;
    }

    private static Class<?> resolveAppClass(String name) {
        ClassLoader cl = appClassLoader;
        if (name == null || cl == null) return null;
        try { return Class.forName(name, false, cl); }
        catch (Throwable ignored) { return null; }
    }

    private static boolean isProtectedGestureToolkitFrame(String n) {
        if (n == null) return false;
        return n.startsWith("androidx.compose.")
                || n.startsWith("org.jetbrains.compose.")
                || n.startsWith("com.facebook.react.")
                || n.startsWith("io.flutter.")
                || n.startsWith("org.chromium.")
                || n.startsWith("org.mozilla.")
                || n.startsWith("com.google.android.material.")
                || n.startsWith("androidx.recyclerview.")
                || n.startsWith("androidx.core.widget.")
                || n.startsWith("androidx.viewpager.")
                || n.startsWith("android.support.v7.widget.RecyclerView")
                || n.startsWith("android.support.v4.widget.NestedScrollView")
                || n.startsWith("android.support.v4.view.ViewPager")
                || n.equals("android.view.GestureDetector")
                || n.equals("android.view.ScaleGestureDetector")
                || n.startsWith("android.widget.ScrollView")
                || n.startsWith("android.widget.HorizontalScrollView")
                || n.startsWith("android.widget.AbsListView")
                || n.startsWith("android.widget.ListView")
                || n.startsWith("android.widget.GridView")
                || n.startsWith("android.webkit.WebView");
    }

    private static void installGestureDetectorPrefixHook() {
        try {
            final Class<?> gd = Class.forName("android.view.GestureDetector");
            final Class<?> listener = Class.forName("android.view.GestureDetector$OnGestureListener");

            gdListenerField = privateField(gd, "mListener");
            gdCurrentDownField = privateField(gd, "mCurrentDownEvent");
            gdAlwaysInTapRegionField = privateField(gd, "mAlwaysInTapRegion");
            gdIsDoubleTappingField = privateField(gd, "mIsDoubleTapping");
            gdInLongPressField = privateField(gd, "mInLongPress");
            gdInContextClickField = privateField(gd, "mInContextClick");
            gdLastFocusXField = privateField(gd, "mLastFocusX");
            gdLastFocusYField = privateField(gd, "mLastFocusY");
            gdDownFocusXField = privateField(gd, "mDownFocusX");
            gdDownFocusYField = privateField(gd, "mDownFocusY");
            gdTouchSlopSquareField = privateField(gd, "mTouchSlopSquare");
            gdOnScrollMethod = listener.getMethod(
                    "onScroll", MotionEvent.class, MotionEvent.class,
                    Float.TYPE, Float.TYPE);
            gdOnScrollMethod.setAccessible(true);

            Method onTouch = gd.getDeclaredMethod("onTouchEvent", MotionEvent.class);
            XposedBridge.hookMethod(onTouch, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    MotionEvent e = (MotionEvent) param.args[0];
                    if (e == null || e.getActionMasked() != MotionEvent.ACTION_MOVE
                            || e.getPointerCount() != 1) {
                        return;
                    }
                    State current = DIRECT_PREFIX_SYNC_STATE.get();
                    preScrollGestureDetector(param.thisObject, e);
                }
            });
        } catch (Throwable ignored) {
            // Some vendor builds may replace framework internals.  Failure here
            // must never disable the standard direct-prefix path.
        }
    }

    /**
     * Supplies only the sub-touch-slop part of GestureDetector scrolling while
     * deliberately leaving mAlwaysInTapRegion true.  Therefore an UP inside the
     * stock radius is still a native single/double tap and the normal long-press
     * timer stays armed.  mLastFocus is advanced only when the listener actually
     * consumes the manual onScroll callback; once R is crossed, the stock
     * GestureDetector continues with only the residual delta instead of
     * replaying the prefix.
     */
    private static void preScrollGestureDetector(Object detector, MotionEvent e) {
        try {
            State direct = DIRECT_PREFIX_SYNC_STATE.get();
            if (direct != null && direct.normalRollbackDirectPrefix
                    && direct.normalScrollHost != null && direct.normalLeafRoute != 2) {
                if (preScrollOwnedLeafDetector(detector, e, direct)) return;
            }
            if (direct != null && direct.normalLeafRoute == 2
                    && syncDirectPrefixGestureDetector(detector, e, direct)) {
                return;
            }

            Boolean allowed = GESTURE_PREFIX_ALLOWED.get();
            if (allowed == null || !allowed.booleanValue()) return;
            Boolean alreadyHandled = GESTURE_PREFIX_HANDLED.get();
            if (alreadyHandled != null && alreadyHandled.booleanValue()) return;
            if (gdListenerField == null || gdCurrentDownField == null
                    || gdAlwaysInTapRegionField == null || gdLastFocusXField == null
                    || gdLastFocusYField == null || gdDownFocusXField == null
                    || gdDownFocusYField == null || gdTouchSlopSquareField == null
                    || gdOnScrollMethod == null) {
                return;
            }
            if (!gdAlwaysInTapRegionField.getBoolean(detector)) return;
            if (gdIsDoubleTappingField != null && gdIsDoubleTappingField.getBoolean(detector)) {
                return;
            }
            if (gdInLongPressField != null && gdInLongPressField.getBoolean(detector)) return;
            if (gdInContextClickField != null && gdInContextClickField.getBoolean(detector)) return;

            float focusX = e.getX();
            float focusY = e.getY();
            float downX = gdDownFocusXField.getFloat(detector);
            float downY = gdDownFocusYField.getFloat(detector);
            float dxDown = focusX - downX;
            float dyDown = focusY - downY;
            float distance = dxDown * dxDown + dyDown * dyDown;
            int slopSquare = gdTouchSlopSquareField.getInt(detector);
            if (slopSquare <= 0 || distance <= 0.0001f || distance > (float) slopSquare) {
                return;
            }

            float lastX = gdLastFocusXField.getFloat(detector);
            float lastY = gdLastFocusYField.getFloat(detector);
            float scrollX = lastX - focusX;
            float scrollY = lastY - focusY;
            if (Math.abs(scrollX) < 0.01f && Math.abs(scrollY) < 0.01f) return;

            Object listener = gdListenerField.get(detector);
            MotionEvent down = (MotionEvent) gdCurrentDownField.get(detector);
            if (listener == null || down == null) return;
            View barrier = GESTURE_HORIZONTAL_BARRIER.get();
            if (barrier != null && listenerOwnedByHorizontalBarrier(listener, barrier)) {
                return;
            }
            Object handled = gdOnScrollMethod.invoke(
                    listener, down, e, Float.valueOf(scrollX), Float.valueOf(scrollY));
            if (handled instanceof Boolean && ((Boolean) handled).booleanValue()) {
                gdLastFocusXField.setFloat(detector, focusX);
                gdLastFocusYField.setFloat(detector, focusY);
                GESTURE_PREFIX_HANDLED.set(Boolean.TRUE);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * The return value of OnGestureListener.onScroll is NOT a reliable indication
     * of whether a custom canvas moved: listeners can mutate their rendering
     * model and still return false. Never combine native onScroll with the
     * view's own scrollY/translation. Deliver its lost, pre-slop samples to the
     * SAME native listener, then let GestureDetector own the crossing and all
     * subsequent samples. Keep its mAlwaysInTapRegion untouched for clicks.
     *
     * On every pre-slop MOVE, advance mLastFocus irrespective of onScroll's
     * Boolean result. Otherwise the threshold-crossing native onScroll replays
     * those same samples, doubling the apparent displacement.
     */
    private static boolean preScrollOwnedLeafDetector(
            Object detector, MotionEvent e, State s) {
        if (s == null || !s.down || s.normalBypass || s.multiTouch
                || s.normalLeafRoute == 2 || s.normalScrollHost == null
                || gdListenerField == null || gdCurrentDownField == null
                || gdAlwaysInTapRegionField == null || gdLastFocusXField == null
                || gdLastFocusYField == null || gdDownFocusXField == null
                || gdDownFocusYField == null || gdTouchSlopSquareField == null
                || gdOnScrollMethod == null) return false;
        try {
            if (s.normalLeafRoute == 1 && s.normalLeafDetector != detector) {
                return false;
            }
            Object listener = gdListenerField.get(detector);
            if (!listenerReferencesView(listener, s.normalScrollHost)) return false;
            if (gdIsDoubleTappingField != null && gdIsDoubleTappingField.getBoolean(detector)) {
                return false;
            }
            if (gdInLongPressField != null && gdInLongPressField.getBoolean(detector)) return false;
            if (gdInContextClickField != null && gdInContextClickField.getBoolean(detector)) {
                return false;
            }
            MotionEvent down = (MotionEvent) gdCurrentDownField.get(detector);
            if (down == null) return false;
            if (s.normalLeafRoute == 0) {
                s.normalLeafRoute = 1;
                s.normalLeafDetector = detector;
            }

            // The framework already calls its listener after the normal slop
            // transition. Do NOT synthesize another callback there.
            if (!gdAlwaysInTapRegionField.getBoolean(detector)) return true;
            float fx = e.getX();
            float fy = e.getY();
            float dx = fx - gdDownFocusXField.getFloat(detector);
            float dy = fy - gdDownFocusYField.getFloat(detector);
            int slop2 = gdTouchSlopSquareField.getInt(detector);
            if (slop2 <= 0 || dx * dx + dy * dy > slop2) {
                // Crossing is a real native onScroll with only the delta since
                // the previous pre-slop sample (mLastFocus updated below).
                return true;
            }
            float deltaX = gdLastFocusXField.getFloat(detector) - fx;
            float deltaY = gdLastFocusYField.getFloat(detector) - fy;
            if (Math.abs(deltaX) < 0.01f && Math.abs(deltaY) < 0.01f) return true;

            gdOnScrollMethod.invoke(listener, down, e,
                    Float.valueOf(deltaX), Float.valueOf(deltaY));
            // The listener may update the canvas while returning false.
            gdLastFocusXField.setFloat(detector, fx);
            gdLastFocusYField.setFloat(detector, fy);
            s.normalLeafManualScrollX += deltaX;
            s.normalLeafManualScrollY += deltaY;
            return true;
        } catch (Throwable ex) {
            return s.normalLeafRoute == 1;
        }
    }

    /**
     * A genuine tap must not leave the canvas displaced by a few pixels.
     * Undo exactly the callbacks previously delivered by this hook, through
     * that same listener (not via View.scrollY). Native tap recognition remains
     * wholly responsible for whether the click is accepted.
     */
    private static void rollbackOwnedLeafTapScroll(State s, MotionEvent e) {
        if (s == null || s.normalLeafRoute != 1 || s.normalLeafDetector == null
                || gdAlwaysInTapRegionField == null || gdListenerField == null
                || gdCurrentDownField == null || gdOnScrollMethod == null) return;
        try {
            Object detector = s.normalLeafDetector;
            if (!gdAlwaysInTapRegionField.getBoolean(detector)) return;
            float dx = s.normalLeafManualScrollX;
            float dy = s.normalLeafManualScrollY;
            if (Math.abs(dx) < 0.01f && Math.abs(dy) < 0.01f) return;
            Object listener = gdListenerField.get(detector);
            MotionEvent down = (MotionEvent) gdCurrentDownField.get(detector);
            if (listener == null || down == null) return;
            gdOnScrollMethod.invoke(listener, down, e,
                    Float.valueOf(-dx), Float.valueOf(-dy));
            s.normalLeafManualScrollX = 0f;
            s.normalLeafManualScrollY = 0f;
        } catch (Throwable ex) {
        }
    }

    /**
     * A custom leaf may render its otherwise-lost pre-slop motion directly in
     * View.scrollX/scrollY while its own GestureDetector still owns recognition.
     * Advance only that detector's mLastFocus to the real current focus.  The
     * stock down-focus and always-in-tap-region state remain untouched, so tap
     * and long-press tolerance stays native, but the first post-slop onScroll
     * contains only the delta not already rendered by the prefix.
     */
    private static boolean syncDirectPrefixGestureDetector(
            Object detector, MotionEvent e, State s) {
        if (detector == null || e == null || s == null || !s.down
                || !s.normalRollbackDirectPrefix || s.normalScrollHost == null
                || (s.normalNativeStarted && !s.normalDirectCrossing)) {
            return false;
        }
        if (gdListenerField == null || gdAlwaysInTapRegionField == null
                || gdLastFocusXField == null || gdLastFocusYField == null
                || gdDownFocusXField == null || gdDownFocusYField == null
                || gdTouchSlopSquareField == null) {
            return false;
        }
        try {
            if (!gdAlwaysInTapRegionField.getBoolean(detector)) return false;
            if (gdIsDoubleTappingField != null && gdIsDoubleTappingField.getBoolean(detector)) {
                return false;
            }
            if (gdInLongPressField != null && gdInLongPressField.getBoolean(detector)) return false;
            if (gdInContextClickField != null && gdInContextClickField.getBoolean(detector)) return false;

            Object listener = gdListenerField.get(detector);
            if (!listenerReferencesView(listener, s.normalScrollHost)) return false;

            float focusX = e.getX();
            float focusY = e.getY();
            float downX = gdDownFocusXField.getFloat(detector);
            float downY = gdDownFocusYField.getFloat(detector);
            float dx = focusX - downX;
            float dy = focusY - downY;
            float distance = dx * dx + dy * dy;
            int slopSquare = gdTouchSlopSquareField.getInt(detector);
            if (slopSquare <= 0 || distance <= 0.0001f
                    || (distance > (float)slopSquare && !s.normalDirectCrossing)) {
                return false;
            }

            // Do not consume the MOVE and do not invoke the listener early.
            // Only account for the visual displacement that has already been
            // supplied independently by the direct prefix.
            gdLastFocusXField.setFloat(detector, focusX);
            gdLastFocusYField.setFloat(detector, focusY);
            s.normalDirectFocusSynced = true;
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean listenerReferencesView(Object listener, View owner) {
        if (listener == null || owner == null) return false;
        if (listener == owner) return true;
        Class<?> c = listener.getClass();
        int classes = 0;
        while (c != null && c != Object.class && classes++ < 8) {
            Field[] fields = null;
            try { fields = c.getDeclaredFields(); } catch (Throwable ignored) {}
            if (fields != null) {
                int seen = 0;
                for (Field f : fields) {
                    if (seen++ >= 48) break;
                    try {
                        if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                        if (!View.class.isAssignableFrom(f.getType())) continue;
                        f.setAccessible(true);
                        if (f.get(listener) == owner) return true;
                    } catch (Throwable ignored) {
                    }
                }
            }
            try { c = c.getSuperclass(); } catch (Throwable t) { c = null; }
        }
        return false;
    }

    /**
     * A pager/carousel may have its own framework GestureDetector for page/card
     * manipulation.  Do not manually call that detector below slop: it can move
     * sibling pages during an orthogonal child gesture.  A nested content
     * detector remains eligible, so vertical content inside a horizontal pager
     * can still receive the immediate prefix.
     */
    private static boolean listenerOwnedByHorizontalBarrier(Object listener, View barrier) {
        if (listener == null || barrier == null) return false;
        if (listener == barrier) return true;
        if (listener instanceof View) {
            View lv = (View)listener;
            if (lv == barrier || isAncestorOrSelf(lv, barrier)) return true;
        }
        Class<?> c = listener.getClass();
        int classes = 0;
        while (c != null && c != Object.class && classes++ < 8) {
            Field[] fields = null;
            try { fields = c.getDeclaredFields(); } catch (Throwable ignored) {}
            if (fields != null) {
                int seen = 0;
                for (Field f : fields) {
                    if (seen++ >= 48) break;
                    try {
                        if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                        if (!View.class.isAssignableFrom(f.getType())) continue;
                        f.setAccessible(true);
                        Object value = f.get(listener);
                        if (!(value instanceof View)) continue;
                        View v = (View)value;
                        if (v == barrier || isAncestorOrSelf(v, barrier)) return true;
                    } catch (Throwable ignored) {
                    }
                }
            }
            try { c = c.getSuperclass(); } catch (Throwable t) { c = null; }
        }
        return false;
    }

    /**
     * Launcher3/Quickstep uses BaseSwipeDetector for native task-card swipes.
     * Keep its recognition threshold stock, but when a card-only visual prefix
     * is already visible, remove only the detector's subtract-displacement at
     * the exact IDLE -> DRAGGING transition.  The first native drag callback
     * then reports the full DOWN->MOVE displacement and replaces the temporary
     * card translation in the same input dispatch, with no dead zone or jump.
     */
    private static void installBaseSwipeDetectorHandoffHook(ClassLoader cl) {
        baseSwipeHandoffAvailable = false;
        if (cl == null) return;
        try {
            final Class<?> base = Class.forName(
                    "com.android.launcher3.touch.BaseSwipeDetector", false, cl);
            final Field subtract = privateField(base, "mSubtractDisplacement");
            final Field displacement = privateField(base, "mDisplacement");
            Method initialize = base.getDeclaredMethod("initializeDragging");
            initialize.setAccessible(true);
            XposedBridge.hookMethod(initialize, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    State s = ORTHOGONAL_SWIPE_STATE.get();
                    if (s == null || !s.down || s.orthogonalCardHost == null
                            || s.orthogonalCardNativeStarted
                            || Math.abs(s.orthogonalCardAppliedY) < 0.01f) {
                        return;
                    }
                    try {
                        Object d = displacement.get(param.thisObject);
                        if (d == null) return;
                        Field dxf = d.getClass().getField("x");
                        Field dyf = d.getClass().getField("y");
                        float dispX = ((Number)dxf.get(d)).floatValue();
                        float dispY = ((Number)dyf.get(d)).floatValue();
                        // Only hand off the orthogonal/vertical card gesture.
                        // A horizontal pager drag must retain Launcher3's native
                        // slop subtraction and its own page prefix path.
                        if (Math.abs(dispY) <= Math.abs(dispX)) return;

                        restoreOrthogonalCardPrefix(s);
                        Object sub = subtract.get(param.thisObject);
                        if (sub != null) {
                            Field sxf = sub.getClass().getField("x");
                            Field syf = sub.getClass().getField("y");
                            sxf.setFloat(sub, 0f);
                            syf.setFloat(sub, 0f);
                        }
                        s.orthogonalCardNativeStarted = true;
                        s.normalNativeStarted = true;
                    } catch (Throwable ignored) {
                    }
                }
            });
            baseSwipeHandoffAvailable = true;
        } catch (Throwable ignored) {
            baseSwipeHandoffAvailable = false;
        }
    }

    /**
     * Android's ScaleGestureDetector keeps two independent thresholds:
     * mSpanSlop (normally 2 * touchSlop) and mMinSpan.  They are unrelated to
     * GestureDetector's single-finger tap/scroll state, so zeroing them only for
     * a detector that is actually seeing 2+ pointers removes pinch dead zone
     * without reviving the old click/long-click regressions.
     */
    private static void installScaleGestureDetectorImmediateHook() {
        try {
            final Class<?> scale = Class.forName("android.view.ScaleGestureDetector");
            final Field spanSlop = privateField(scale, "mSpanSlop");
            final Field minSpan = privateField(scale, "mMinSpan");
            Method onTouch = scale.getDeclaredMethod("onTouchEvent", MotionEvent.class);
            onTouch.setAccessible(true);
            XposedBridge.hookMethod(onTouch, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    MotionEvent e = (MotionEvent) param.args[0];
                    if (e == null || e.getPointerCount() < 2) return;
                    try { spanSlop.setInt(param.thisObject, 0); } catch (Throwable ignored) {}
                    try { minSpan.setInt(param.thisObject, 0); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {
            // Vendor frameworks may change private field names.
        }
    }

    private static void installChromiumMinScalingSpanHook(ClassLoader cl) {
        if (cl == null) return;
        try {
            Class<?> helper = Class.forName(
                    "org.chromium.ui.gfx.ViewConfigurationHelper", false, cl);
            synchronized (NATIVE_SPAN_HOOKED) {
                if (NATIVE_SPAN_HOOKED.contains(helper)) return;
                Method m = helper.getDeclaredMethod("getMinScalingSpan");
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(Float.valueOf(0f));
                    }
                });
                NATIVE_SPAN_HOOKED.add(helper);
                nativeSpanHookInstalled = true;
            }
        } catch (Throwable ignored) {
            // Custom Chromium builds may not expose this helper.
        }
    }

    private static MotionEvent biasChromiumPinchMove(State s, MotionEvent src) {
        if (s == null || src == null || src.getPointerCount() != 2
                || !s.browserPinchTracking || s.browserPinchInitialSpan <= 0.01f) {
            return null;
        }
        float span = pointerSpan(src);
        if (span <= 0.01f) return null;

        // Do not amplify the very first MOVE after POINTER_DOWN. Finger landing
        // itself often produces one tiny settling sample; treating that sample
        // as an immediate pinch makes the page visibly zoom a fraction even when
        // the user has only placed two fingers. One real MOVE is used purely to
        // arm the detector. This adds one sampling interval, not a spatial dead
        // zone: the next non-zero MOVE crosses Chromium's span slop immediately.
        if (s.browserPinchMoveCount++ == 0) return null;

        if (!s.browserPinchTransformReady) {
            float delta = span - s.browserPinchInitialSpan;
            if (Math.abs(delta) <= 0.01f) return null;
            float direction = delta > 0f ? 1f : -1f;
            float targetSpan = s.browserPinchInitialSpan
                    + direction * (s.browserPinchSpanSlopPx + CHROMIUM_PINCH_CROSS_EPS_PX);
            if (targetSpan <= 1.0f) return null;
            float gain = targetSpan / span;
            // A pathological very-small initial finger separation would require
            // a huge transform. Refuse that rather than recreating the old jump.
            if (!(gain > 0.50f && gain < 1.50f)) return null;
            s.browserPinchTransformGain = gain;
            s.browserPinchTransformReady = true;
        }
        return scaleTwoPointerSpanAroundFocus(src, s.browserPinchTransformGain);
    }

    private static MotionEvent scaleTwoPointerSpanAroundFocus(MotionEvent src, float gain) {
        if (src == null || src.getPointerCount() != 2 || !(gain > 0f)
                || Math.abs(gain - 1f) < 0.00001f) return null;
        MotionEvent out = null;
        try {
            float cx = (src.getX(0) + src.getX(1)) * 0.5f;
            float cy = (src.getY(0) + src.getY(1)) * 0.5f;
            out = MotionEvent.obtain(src);
            Matrix matrix = new Matrix();
            matrix.setScale(gain, gain);
            out.transform(matrix);
            float ncx = (out.getX(0) + out.getX(1)) * 0.5f;
            float ncy = (out.getY(0) + out.getY(1)) * 0.5f;
            out.offsetLocation(cx - ncx, cy - ncy);
            return out;
        } catch (Throwable t) {
            if (out != null) {
                try { out.recycle(); } catch (Throwable ignored) {}
            }
            return null;
        }
    }

    private static Field privateField(Class<?> c, String name) throws Throwable {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /**
     * Compose long-press selection and the independent ACTION_SCROLL prefix use
     * separate input streams.  Once Compose itself reports a real LONG_PRESS
     * haptic, keep the remainder of that touch completely native.  Otherwise
     * sensor jitter can keep emitting generic scroll events while selection is
     * active, repeatedly retriggering haptics on some Compose builds.
     */
    private static void installComposeLongPressHapticGuard() {
        try {
            Method haptic = View.class.getMethod(
                    "performHapticFeedback", Integer.TYPE, Integer.TYPE);
            XposedBridge.hookMethod(haptic, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args == null || param.args.length < 1
                                || !(param.args[0] instanceof Integer)) return;
                        // android.view.HapticFeedbackConstants.LONG_PRESS
                        if (((Integer)param.args[0]).intValue() != 0) return;
                        if (!(param.thisObject instanceof View)) return;
                        State s = activeComposeStateForHaptic((View)param.thisObject);
                        if (s == null) return;
                        if (s.composeLongPressGuard) {
                            // A single physical long press should not emit a
                            // train of LONG_PRESS haptics.  Keep the first one.
                            param.setResult(Boolean.FALSE);
                            return;
                        }
                        s.composeLongPressGuard = true;
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
            // Haptics are optional. Failure to install this safety hook must not
            // affect any scrolling path.
        }
    }

    private static State activeComposeStateForHaptic(View hapticView) {
        if (hapticView == null) return null;
        View compose = findAndroidComposeView(hapticView);
        synchronized (STATES) {
            for (State s : STATES.values()) {
                if (s != null && s.down && s.composeHost != null
                        && (hapticView == s.composeHost || compose == s.composeHost
                        || isAncestorOrSelf(hapticView, s.composeHost))) {
                    return s;
                }
            }
        }
        return null;
    }

    private static boolean isAncestorOrSelf(View ancestor, View child) {
        if (ancestor == null || child == null) return false;
        View v = child;
        while (v != null) {
            if (v == ancestor) return true;
            try {
                ViewParent p = v.getParent();
                v = p instanceof View ? (View)p : null;
            } catch (Throwable t) {
                return false;
            }
        }
        return false;
    }

    private static void installGestureHook() throws Throwable {
        Method dispatch = Activity.class.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
        XposedBridge.hookMethod(dispatch, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Activity a = (Activity) param.thisObject;
                MotionEvent actual = (MotionEvent) param.args[0];
                param.setObjectExtra(EXTRA_ACTUAL, actual);
                State s = state(a);
                onBefore(a, actual, param, s);

                // Chromium's native scale detector has a separate span-slop.
                // On the first real two-finger MOVE, derive the *smallest constant*
                // span gain that just crosses that slop. Keep that same gain for
                // the rest of the gesture. The first transformed MOVE starts the
                // native scale stream with scale factor 1; all later ratios remain
                // exact because K*S2 / K*S1 == S2/S1. This avoids the enormous
                // coordinate discontinuity caused by the older fixed 64x gain.
                // Chromium now keeps stock native touch slop to preserve taps;
                // the existing native-span acceleration remains conditional
                // on the touched web-content surface, not on app/package IDs.
                if (s.browserMode && actual != null
                        && actual.getPointerCount() == 2
                        && actual.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    MotionEvent amplified = biasChromiumPinchMove(s, actual);
                    if (amplified != null) {
                        param.args[0] = amplified;
                        param.setObjectExtra(EXTRA_DISPATCH_PINCH, amplified);
                    }
                }

                // Prefer the framework GestureDetector path for unknown/custom
                // content scrollers (including hybrid processes which merely
                // contain Compose elsewhere).  The decision is per touched
                // gesture, never process-wide. Horizontal pager/carousel
                // ownership is filtered per listener inside preScrollGestureDetector
                // so nested vertical content can still remain immediate.
                GESTURE_PREFIX_HANDLED.set(Boolean.FALSE);
                GESTURE_HORIZONTAL_BARRIER.set(s.horizontalGestureBarrier);
                GESTURE_PREFIX_ALLOWED.set(Boolean.valueOf(
                        !s.browserMode && !s.normalBypass
                                && s.normalScrollHost == null
                                && s.normalPagerHost == null
                                && s.composeHost == null));
                DIRECT_PREFIX_SYNC_STATE.set(
                        s.normalRollbackDirectPrefix
                                && (!s.normalNativeStarted || s.normalDirectCrossing)
                                ? s : null);
                CANVAS_NATIVE_TOUCH_STATE.set(
                        s.canvasNativeImmediate && s.down ? s : null);
                ORTHOGONAL_SWIPE_STATE.set(
                        s.orthogonalCardHost != null && !s.orthogonalCardNativeStarted ? s : null);
                COMPOSE_TOUCH_DISPATCH.set(Boolean.valueOf(s.composeHost != null));
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity a = (Activity) param.thisObject;
                Object o = param.getObjectExtra(EXTRA_ACTUAL);
                MotionEvent actual = o instanceof MotionEvent ? (MotionEvent) o : (MotionEvent) param.args[0];
                State s = state(a);
                // DOWN has now traversed the real app/Chromium event path. If it
                // focused an editable web node, arm the no-wheel guard immediately.
                if (actual != null && actual.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    if (s.down && s.browserMode && isBrowserTextEditor(s)) {
                        s.browserEditableGuard = true;
                    }
                    if (s.down && s.browserMode) {
                        scheduleEditableRechecks(s);
                    }
                    if (s.down && s.composeHost != null) {
                        // Do not traverse Compose accessibility/semantics here.
                        // The real DOWN has already armed Compose's long-press timer;
                        // expensive synchronous semantics reflection can delay the UI
                        // thread long enough for a short physical tap to age into a
                        // long press before UP is processed.  onCheckIsTextEditor() is
                        // a cheap platform signal and is sufficient to keep the whole
                        // editing gesture native.
                        s.composeEditableGuard = isComposeTextEditorActive(s.composeHost);
                    }
                }
                finishDeferredCustomWheelPrefix(a, actual, s);
                updateLayeredPagerAfterDispatch(s, actual);
                if (actual != null && actual.getActionMasked() == MotionEvent.ACTION_MOVE
                        && s.down && !s.normalBypass
                        && !s.multiTouch && !s.browserMode
                        && s.normalRollbackDirectPrefix
                        && s.normalScrollHost != null
                        && s.normalLeafRoute == 0) {
                    // No owner GestureDetector was seen during the first real
                    // MOVE. Keep the original direct-prefix fallback for views
                    // that genuinely lack a framework gesture listener.
                    s.normalLeafRoute = 2;
                    applyNormalDirectVector(s,
                            actual.getRawX() - s.downRawX,
                            actual.getRawY() - s.downRawY);
                }
                s.normalDirectCrossing = false;
                onAfter(a, actual, s);
                Object amplifiedObj = param.getObjectExtra(EXTRA_DISPATCH_PINCH);
                if (amplifiedObj instanceof MotionEvent) {
                    param.args[0] = actual;
                    try { ((MotionEvent) amplifiedObj).recycle(); } catch (Throwable ignored) {}
                }
                GESTURE_PREFIX_ALLOWED.remove();
                GESTURE_PREFIX_HANDLED.remove();
                GESTURE_HORIZONTAL_BARRIER.remove();
                DIRECT_PREFIX_SYNC_STATE.remove();
                CANVAS_NATIVE_TOUCH_STATE.remove();
                ORTHOGONAL_SWIPE_STATE.remove();
                COMPOSE_TOUCH_DISPATCH.remove();
            }
        });
    }

    private static void onBefore(Activity a, MotionEvent e,
            XC_MethodHook.MethodHookParam param, State s) {
        int action = e.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            resetForDown(s);
            s.down = true;
            s.downRawX = e.getRawX();
            s.downRawY = e.getRawY();
            s.lastRawX = s.downRawX;
            s.lastRawY = s.downRawY;
            s.downTime = e.getDownTime();
            s.radiusPx = originalRadiusPx(a);
            View decor = a.getWindow().getDecorView();
            // Chromium's gesture-navigation bubble is a full-window ViewGroup
            // (obfuscated in Kiwi 139 as rs1). If the swipe controller left it
            // attached beyond its animation, new taps/drags hit the bubble
            // rather than ContentView. Only repair a *new* touch with a genuinely
            // visible underlying Chromium content view. This uses the stable
            // NavigationBubble class, not the obfuscated wrapper names.
            View initialHit = findDeepest(decor, s.downRawX, s.downRawY);
            s.target = chromiumProcess
                    ? recoverStaleChromiumNavigationBubble(decor, initialHit, e,
                            s.lastChromiumTouchEndEventTime)
                    : initialHit;
            s.horizontalGestureBarrier = findHorizontalGestureBarrier(s.target);
            if (baseSwipeHandoffAvailable && s.horizontalGestureBarrier != null) {
                View card = findDirectChildUnderAncestor(
                        s.target, s.horizontalGestureBarrier);
                if (card != null && card != s.horizontalGestureBarrier && card.isClickable()) {
                    s.orthogonalCardHost = card;
                    try {
                        s.orthogonalCardStartTranslationY = card.getTranslationY();
                    } catch (Throwable ignored) {
                        s.orthogonalCardStartTranslationY = 0f;
                    }
                }
            }
            s.browserContent = findNativeWebContentSurface(s.target);
            if (s.browserContent == null && chromiumProcess) {
                // Full-screen overlays may conceal the underlying web surface.
                // Search only for structurally recognizable native web content;
                // ignore toolbars and ordinary Android scrolling containers.
                s.browserContent = findNativeWebContentAtPoint(
                        decor, s.downRawX, s.downRawY);
            }
            s.browserMode = s.browserContent != null;

            // Web content keeps the proven Chromium path. For every other UI
            // pre-identify standard scroll containers already on DOWN, before
            // any child can reinterpret the first tiny MOVE.  This now includes
            // AbsListView/ListView/GridView used by older file managers.
            if (!s.browserMode) {
                s.normalScrollHost = findKnownScrollContainerAtPoint(
                        decor, s.downRawX, s.downRawY);
                if (s.normalScrollHost != null
                        && s.normalScrollHost == s.horizontalGestureBarrier
                        && isNativePagedView(s.normalScrollHost)) {
                    prepareNativePagedView(s, s.normalScrollHost);
                    s.normalScrollHost = null;
                }
                if (s.normalPagerHost != null) {
                    restoreTouchSlopOnHostChain(s.normalPagerHost, s.radiusPx);
                } else if (s.normalScrollHost != null) {
                    restoreTouchSlopOnHostChain(s.normalScrollHost, s.radiusPx);
                } else if (s.normalPagerHost == null) {
                    s.composeHost = findAndroidComposeView(s.target);
                    if (s.composeHost != null) {
                        // Latch Compose immediately, but do not inspect accessibility
                        // before the real DOWN is dispatched.  MotionEvent.downTime is
                        // already running; a reflective semantics walk here can make a
                        // short tap arrive old enough to look like a long press.
                        s.composeEditableGuard = false;
                        restoreTouchSlopOnHostChain(s.composeHost, s.radiusPx);
                    } else {
                        // A custom leaf first gets a chance to scroll through
                        // its own GestureDetector.onScroll callback. That callback
                        // may mutate internal drawing state even when returning
                        // false. Do NOT also change View.scrollY in that case.
                        // Only leaves without an owning framework detector get
                        // the former reversible visual direct-prefix fallback.
                        View leafDirect = findCustomLeafDirectScrollHost(s.target);
                        // A native equation/workspace canvas may scroll using
                        // its OWN offset (getOffsetY/setOffsetY) while leaving
                        // View.canScrollVertically() false. The previous path
                        // rejected such canvases before the native capability
                        // check could run. Probe the touched leaf independently
                        // of View.canScroll*; the strict structural and slop
                        // field checks in installNativeCanvasImmediateTouch()
                        // still fail closed for unrelated views.
                        if (installNativeCanvasImmediateTouch(s.target)) {
                            // One native owner from DOWN to UP. Bypass every
                            // generic leaf prefix, direct View.scrollBy() and
                            // framework onScroll injection in this gesture.
                            s.canvasNativeImmediate = true;
                            s.normalBypass = true;
                        } else if (leafDirect != null) {
                            s.normalScrollHost = leafDirect;
                            s.normalRollbackDirectPrefix = true;
                            try {
                                s.normalStartScrollX = leafDirect.getScrollX();
                                s.normalStartScrollY = leafDirect.getScrollY();
                            } catch (Throwable ignored) {
                                s.normalStartScrollX = 0;
                                s.normalStartScrollY = 0;
                            }
                            restoreTouchSlopOnHostChain(s.normalScrollHost, s.radiusPx);
                        } else {
                            // The touch is not inside AndroidComposeView, so native/custom
                            // View capability detection is safe even in a hybrid process
                            // that happens to contain Compose elsewhere.
                            s.normalWheelHost = findCustomWheelScrollHostAtPoint(
                                    decor, s.downRawX, s.downRawY);
                            // A previously identified layered pager can return
                            // with one child recycled, or with equal page
                            // translations. Recheck its learned structure even
                            // when another custom wheel candidate is present.
                            View layered = findLayeredHorizontalPagerAtPoint(
                                    decor, s.downRawX, s.downRawY, 0);
                            if (layered != null) {
                                s.normalWheelHost = null;
                                s.normalPagerHost = layered;
                                s.layeredPagerPrefix = true;
                                s.normalPagerStartScrollX = layered.getScrollX();
                                int threshold = originalTouchSlopPx;
                                s.normalPagerSlopPx = threshold > 0
                                        ? (float) threshold : Math.max(1f, s.radiusPx);
                            }
                            if (s.normalWheelHost != null) {
                                if (isCustomHorizontalPagerHost(s.normalWheelHost)) {
                                    s.normalPagerHost = s.normalWheelHost;
                                    s.normalWheelHost = null;
                                    try {
                                        s.normalPagerStartScrollX = s.normalPagerHost.getScrollX();
                                    } catch (Throwable ignored) {
                                        s.normalPagerStartScrollX = 0;
                                    }
                                    int paging = originalPagingTouchSlopPx;
                                    s.normalPagerSlopPx = paging > 0
                                            ? (float)paging : Math.max(1f, s.radiusPx * 2f);
                                } else {
                                    bindCustomInterceptGuard(s.normalWheelHost, s);
                                }
                            }
                        }
                    }
                }
            }
            return;
        }

        if (!s.down) return;


        if (s.browserMode) {
            handleBrowserBefore(a, e, param, s);
            return;
        }

        handleNormalBefore(a, e, s);
    }

    private static void handleNormalBefore(Activity a, MotionEvent e, State s) {
        int action = e.getActionMasked();

        if (action == MotionEvent.ACTION_POINTER_DOWN || e.getPointerCount() > 1) {
            // Do not synthesize wheel motion during multitouch. Let the app own
            // the complete gesture from the same real touch stream.
            if (!s.orthogonalCardNativeStarted) restoreOrthogonalCardPrefix(s);
            if (s.layeredPagerPrefix) restoreNormalPagerPrefix(s);
            s.multiTouch = true;
            s.normalBypass = true;
            return;
        }

        if (s.normalBypass) return;

        if (s.normalPagerHost != null) {
            if (action == MotionEvent.ACTION_MOVE && !s.orthogonalCardNativeStarted
                    && !s.normalNativeStarted && s.orthogonalCardHost != null) {
                float dx = e.getRawX() - s.downRawX;
                float dy = e.getRawY() - s.downRawY;
                if (Math.abs(dy) > Math.abs(dx)) {
                    applyOrthogonalCardPrefix(s, dy);
                    return;
                }
                restoreOrthogonalCardPrefix(s);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                    || action == MotionEvent.ACTION_POINTER_DOWN) {
                if (!s.orthogonalCardNativeStarted) restoreOrthogonalCardPrefix(s);
            }
            if (!s.orthogonalCardNativeStarted) handleCustomHorizontalPagerBefore(e, s);
            return;
        }

        if (s.composeHost != null) {
            handleComposeRootBefore(a, e, s);
            return;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            s.lastRawX = e.getRawX();
            s.lastRawY = e.getRawY();
            float dx = s.lastRawX - s.downRawX;
            float dy = s.lastRawY - s.downRawY;
            float d2 = dx * dx + dy * dy;

            if (s.orthogonalCardHost != null && !s.orthogonalCardNativeStarted
                    && !s.normalNativeStarted) {
                if (Math.abs(dy) > Math.abs(dx)) {
                    // A vertical gesture inside a horizontal pager belongs only
                    // to the touched card.  Follow it from the first pixel; the
                    // runtime BaseSwipeDetector hook performs an atomic handoff
                    // when native drag recognition actually starts.
                    applyOrthogonalCardPrefix(s, dy);
                    return;
                } else if (Math.abs(s.orthogonalCardAppliedY) > 0.01f) {
                    // Direction changed to the pager's own horizontal axis before
                    // native vertical drag started. Remove the card-only visual
                    // prefix and let the existing horizontal pager path arbitrate.
                    restoreOrthogonalCardPrefix(s);
                }
            }

            if (s.normalRollbackDirectPrefix && s.normalScrollHost != null
                    && s.normalLeafRoute != 2) {
                // Native canvas scrolling is independent from View.scrollY.
                // On first MOVE the detector hook chooses a single owner.
                // If it finds no owning detector, the post-dispatch fallback
                // below restores the older direct-prefix behaviour.
                return;
            }
            if (!s.normalNativeStarted) {
                if (s.normalScrollHost == null) {
                    s.normalScrollHost = findScrollableHost(s.target, dx, dy);
                    if (s.normalScrollHost == null && chromiumProcess) {
                        View decor = a.getWindow().getDecorView();
                        s.normalScrollHost = findKnownScrollContainerAtPoint(
                                decor, e.getRawX(), e.getRawY());
                    }
                    if (s.normalScrollHost != null) {
                        restoreTouchSlopOnHostChain(s.normalScrollHost, s.radiusPx);
                    }
                }

                if (!isNormalHostNativeSlopCrossed(s, dx, dy)) {
                    // Known Android scroll widgets get exact pixel scrolling.
                    // Unknown/custom containers are never moved with base
                    // View.scrollBy(). Their framework GestureDetector gets first
                    // chance during the real dispatch; generic-wheel is only a
                    // post-dispatch fallback when no detector consumes the prefix.
                    if (s.normalScrollHost != null) {
                        applyNormalDirectVector(s, dx, dy);
                    }
                    // Custom generic-wheel fallback is intentionally deferred
                    // until after the real MOVE is dispatched.  If the content's
                    // own framework GestureDetector consumed our manual onScroll
                    // prefix, no wheel event is sent and there is no double scroll.
                    return;
                }

                // The first real MOVE outside R is still delivered unchanged.
                // Fill the known-host prefix to R. For custom toolkits keep only
                // the small generic prefix already accepted on earlier MOVE
                // events, then hand the real stream back to the app.
                if (s.normalScrollHost != null) {
                    if (s.normalRollbackDirectPrefix) {
                        // If the owning GestureDetector's mLastFocus was kept in
                        // sync with the already-rendered prefix, leave the prefix
                        // in place. The stock detector will now deliver only the
                        // residual crossing-MOVE delta. Without that proof, fall
                        // back to the old conservative rollback.
                        if (!s.normalDirectFocusSynced) {
                            restoreNormalDirectPrefix(s);
                        } else {
                            // On crossing, GestureDetector reports an onScroll
                            // on this MOVE. Render the entire current displacement
                            // and synchronize its mLastFocus before the callback.
                            applyNormalDirectVector(s, dx, dy);
                            s.normalDirectCrossing = true;
                        }
                    } else {
                        applyNormalDirectToSlopBoundary(s, dx, dy);
                    }
                } else if (s.normalWheelHost != null) {
                    // The independent wheel prefix was needed only while the
                    // native custom scroller was still inside its stock slop.
                    // Some custom lists apply the complete DOWN->MOVE distance
                    // on their first native drag frame instead of subtracting R.
                    // Leaving the prefix in place would therefore double-count
                    // the first ~R pixels and produce a visible jump. Roll the
                    // prefix back synchronously before the real crossing MOVE
                    // reaches the app; the native scroller then owns the whole
                    // displacement from this frame onward.
                    applyNormalWheelVector(a, s, e, 0f, 0f);
                }
                s.normalNativeStarted = true;
                return;
            }
            return;
        }

        if (action == MotionEvent.ACTION_UP) {
            s.lastRawX = e.getRawX();
            s.lastRawY = e.getRawY();
            if (s.normalLeafRoute == 1) {
                rollbackOwnedLeafTapScroll(s, e);
                return;
            }
            if (s.orthogonalCardHost != null && !s.orthogonalCardNativeStarted) {
                restoreOrthogonalCardPrefix(s);
            }
            if (!s.normalNativeStarted) {
                float dx = s.lastRawX - s.downRawX;
                float dy = s.lastRawY - s.downRawY;
                float d2 = dx * dx + dy * dy;
                if (s.normalScrollHost == null) {
                    s.normalScrollHost = findScrollableHost(s.target, dx, dy);
                    if (s.normalScrollHost == null && chromiumProcess) {
                        View decor = a.getWindow().getDecorView();
                        s.normalScrollHost = findKnownScrollContainerAtPoint(
                                decor, e.getRawX(), e.getRawY());
                    }
                    if (s.normalScrollHost != null) {
                        restoreTouchSlopOnHostChain(s.normalScrollHost, s.radiusPx);
                    }
                }
                // Account for motion that occurred between the last MOVE and UP.
                // Keep the real UP untouched so native click/long-click remains
                // the only source of activation. If R was crossed only here,
                // fill only the prefix up to R rather than the full displacement.
                if (!isNormalHostNativeSlopCrossed(s, dx, dy)) {
                    if (s.normalScrollHost != null) {
                        if (s.normalRollbackDirectPrefix) {
                            restoreNormalDirectPrefix(s);
                        } else {
                            applyNormalDirectVector(s, dx, dy);
                        }
                    } else if (s.normalWheelHost != null) {
                        // The native recognizer still classifies this as a tap.
                        // Roll the independent visual prefix back before the real
                        // UP so the child can click without leaving content shifted.
                        applyNormalWheelVector(a, s, e, 0f, 0f);
                    }
                } else {
                    if (s.normalScrollHost != null) {
                        if (s.normalRollbackDirectPrefix) {
                            restoreNormalDirectPrefix(s);
                        } else {
                            applyNormalDirectToSlopBoundary(s, dx, dy);
                        }
                    } else if (s.normalWheelHost != null) {
                        applyNormalWheelToSlopBoundary(a, s, e, dx, dy);
                    }
                    s.normalNativeStarted = true;
                }
            }
            return;
        }

        if (action == MotionEvent.ACTION_CANCEL) {
            if (s.normalLeafRoute == 1) {
                rollbackOwnedLeafTapScroll(s, e);
                return;
            }
            if (!s.orthogonalCardNativeStarted) restoreOrthogonalCardPrefix(s);
            if (!s.normalNativeStarted && s.normalRollbackDirectPrefix) {
                restoreNormalDirectPrefix(s);
            }
            if (!s.normalNativeStarted && s.normalWheelHost != null) {
                applyNormalWheelVector(a, s, e, 0f, 0f);
            }
        }
    }

    private static void handleBrowserBefore(
            Activity a, MotionEvent e, XC_MethodHook.MethodHookParam param, State s) {
        int action = e.getActionMasked();

        // Chromium pinch is handled in EventForwarder.onTouchEvent() by the
        // real native touch stream with span amplification.  Do not inject any
        // synthetic PINCH_BEGIN/BY/END events here; those were visually committed
        // only when the gesture ended on some Chromium builds.
        if (action == MotionEvent.ACTION_POINTER_DOWN || e.getPointerCount() > 1) {
            if (action == MotionEvent.ACTION_POINTER_DOWN
                    && e.getPointerCount() == 2) {
                beginBrowserPinchTracking(s, e);
            }
            s.multiTouch = true;
            s.browserBypass = true;
            return;
        }

        if (s.browserBypass) return;

        // Chromium's ContentView exposes the active IME/text-editor state via
        // View.onCheckIsTextEditor(). Once an editable node is active, keep this
        // gesture completely free of synthetic ACTION_SCROLL events. A wheel event
        // during an insertion long-press can dismiss/suppress the Paste popup.
        if (!s.browserEditableGuard && isBrowserTextEditor(s)) {
            s.browserEditableGuard = true;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            s.lastRawX = e.getRawX();
            s.lastRawY = e.getRawY();
            float dx = s.lastRawX - s.downRawX;
            float dy = s.lastRawY - s.downRawY;
            float d2 = dx * dx + dy * dy;

            if (!s.browserNativeStarted) {
                if (s.browserEditableGuard) {
                    // No pre-slop wheel in text editors. The real MOVE is still
                    // delivered unchanged. If R is crossed, Chromium starts its
                    // own native scroll from the stock threshold and owns fling.
                    if (d2 > s.radiusPx * s.radiusPx) {
                        s.browserNativeStarted = true;
                    }
                    return;
                }
                if (d2 <= s.radiusPx * s.radiusPx) {
                    // While Chromium still treats the gesture as a tap/long-press
                    // candidate, keep its real MOVE untouched and add only the
                    // otherwise missing visual prefix through the independent
                    // generic-wheel path.
                    applyBrowserWheelVector(a, s, e, dx, dy);
                    return;
                }

                // The first real MOVE outside R is still delivered unchanged.
                // Top the independent wheel prefix up to exactly R so Chromium's
                // native first scroll update (which removes touch slop) continues
                // seamlessly from the already visible prefix. From this point on
                // Chromium owns the complete scroll and therefore also the native
                // release velocity / fling state.
                applyBrowserWheelToSlopBoundary(a, s, e, dx, dy);
                s.browserNativeStarted = true; // here: native scroll has started
                return;
            }

            // Native scrolling is already active. Do not inject any more wheel
            // motion and do not consume/modify the MOVE event.
            return;
        }

        if (action == MotionEvent.ACTION_UP) {
            s.lastRawX = e.getRawX();
            s.lastRawY = e.getRawY();
            float dx = s.lastRawX - s.downRawX;
            float dy = s.lastRawY - s.downRawY;
            float d2 = dx * dx + dy * dy;

            if (s.browserEditableGuard) {
                // Critical v1.0 fix: do not inject a final wheel event at UP after
                // a long-press in an editable node. The real UP goes to Chromium
                // untouched, preserving GestureLongTap/insertion Paste UI.
                return;
            }

            if (!s.browserNativeStarted && d2 <= s.radiusPx * s.radiusPx) {
                // A sub-slop gesture is a native tap candidate. Roll back the
                // provisional early scroll before the native UP so the clicked
                // DOM target remains at its DOWN position. Do not add a new
                // synthetic wheel on UP, which previously caused stale scroll
                // state and broken click handling on some Chromium builds.
                if (s.browserWheelX != 0f || s.browserWheelY != 0f) {
                    applyBrowserWheelVector(a, s, e, 0f, 0f);
                }
                return;
            }

            if (!s.browserNativeStarted) {
                // Rare case: R is crossed only between the last MOVE and UP.
                // Keep the stream untouched and fill only the slop prefix.
                applyBrowserWheelToSlopBoundary(a, s, e, dx, dy);
                s.browserNativeStarted = true;
            }

            // Crucial v0.33 change: never consume or replace ACTION_UP. Chromium
            // receives it and generates its own GestureFlingStart using the same
            // velocity tracker and gesture stream as stock scrolling.
            return;
        }

        if (action == MotionEvent.ACTION_CANCEL) {
            if (!s.browserNativeStarted && !s.browserEditableGuard
                    && (s.browserWheelX != 0f || s.browserWheelY != 0f)) {
                applyBrowserWheelVector(a, s, e, 0f, 0f);
            }
        }
    }

    /**
     * Returns Chromium's current web-text-editor state. ContentView overrides
     * View.onCheckIsTextEditor() and delegates to ImeAdapter.hasTextInputType(),
     * so this works across old ContentViewCore-based and newer WebContents-based
     * Chromium implementations without depending on private selection classes.
     */
    private static void beginBrowserPinchTracking(State s, MotionEvent e) {
        if (s == null || e == null || e.getPointerCount() < 2) return;
        float span = pointerSpan(e);
        if (span <= 0.01f) return;
        s.browserPinchTracking = true;
        s.browserPinchTransformReady = false;
        s.browserPinchMoveCount = 0;
        s.browserPinchTransformGain = 1.0f;
        s.browserPinchInitialSpan = span;
        // Chromium's native ScaleGestureDetector derives span_slop as
        // 2 * touch_slop. Android touch slop is stored here in physical pixels;
        // Chromium converts both the MotionEvent and the configuration to DIPs,
        // so the same factor in pixels is the correct hand-off boundary.
        float r = s.radiusPx > 0f ? s.radiusPx
                : (originalTouchSlopPx > 0 ? (float) originalTouchSlopPx : 8f);
        s.browserPinchSpanSlopPx = Math.max(1f, r * 2f);
    }

    private static float pointerSpan(MotionEvent e) {
        if (e == null || e.getPointerCount() < 2) return 0f;
        try {
            float dx = e.getX(1) - e.getX(0);
            float dy = e.getY(1) - e.getY(0);
            return (float) Math.sqrt((double) (dx * dx + dy * dy));
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    private static boolean isBrowserTextEditor(State s) {
        if (s == null || s.browserContent == null) return false;
        if (!s.browserTextEditorMethodResolved) {
            s.browserTextEditorMethodResolved = true;
            try {
                // Same public lookup as v1.2, once per gesture instead of MOVE.
                s.browserTextEditorMethod =
                        s.browserContent.getClass().getMethod("onCheckIsTextEditor");
            } catch (Throwable ignored) {
                s.browserTextEditorMethod = null;
            }
        }
        if (s.browserTextEditorMethod == null) return false;
        try {
            Object r = s.browserTextEditorMethod.invoke(s.browserContent);
            return r instanceof Boolean && ((Boolean) r).booleanValue();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * A newly pressed, previously unfocused HTML input can become editable only
     * after the real DOWN has crossed the Chromium/native boundary. Recheck a few
     * times on the UI queue so tiny long-press jitter cannot sneak a wheel prefix
     * in before the IME state catches up. These checks never delay real scrolling.
     */
    private static void scheduleEditableRechecks(final State s) {
        final View content = s.browserContent;
        if (content == null) return;
        final long token = s.downTime;
        for (int i = 0; i < EDITABLE_RECHECK_DELAYS_MS.length; i++) {
            try {
                content.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!s.down || !s.browserMode || s.downTime != token
                                || s.browserContent != content || s.browserEditableGuard) {
                            return;
                        }
                        if (isBrowserTextEditor(s)) s.browserEditableGuard = true;
                    }
                }, EDITABLE_RECHECK_DELAYS_MS[i]);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void applyBrowserWheelToSlopBoundary(
            Activity a, State s, MotionEvent touch, float dx, float dy) {
        float len2 = dx * dx + dy * dy;
        if (len2 <= 0.0001f) return;
        float len = (float) Math.sqrt((double) len2);
        float r = s.radiusPx;
        if (r <= 0f || len <= r) {
            applyBrowserWheelVector(a, s, touch, dx, dy);
            return;
        }
        float scale = r / len;
        applyBrowserWheelVector(a, s, touch, dx * scale, dy * scale);
    }

    private static void updateLayeredPagerAfterDispatch(State s, MotionEvent actual) {
        if (actual == null || !s.layeredPagerPrefix || s.normalPagerHost == null) return;
        int action = actual.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE && s.normalNativeStarted) {
            float dx = actual.getRawX() - s.downRawX;
            float dy = actual.getRawY() - s.downRawY;
            float r = Math.max(1f, s.normalPagerSlopPx);
            if (Math.abs(dx) > Math.abs(dy) * 2f) {
                // Native drag deliberately discards its first r px.
                // Fade the independent drawing prefix over 8r, avoiding
                // a snap when the native owner intercepts the gesture.
                float remaining = Math.max(0f,
                        1f - (Math.abs(dx) - r) / (8f * r));
                applyNormalPagerPrefix(s, Math.signum(dx) * r * remaining);
            } else {
                restoreNormalPagerPrefix(s);
            }
        } else if (action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            restoreNormalPagerPrefix(s);
        }
    }

    private static void onAfter(Activity a, MotionEvent e, State s) {
        int action = e.getActionMasked();

        if (chromiumProcess && (action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_UP)) {
            s.lastChromiumTouchEndEventTime = e.getEventTime();
        }
        if ((action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) && s.down) {
            if (s.browserMode) {
                cleanupBrowserState(s);
            } else {
                cleanupNormalState(s);
            }
        }
    }

    private static void resetForDown(State s) {
        if (s.layeredPagerPrefix) restoreNormalPagerPrefix(s);
        restoreDirectFraction(s);
        s.down = false;
        s.multiTouch = false;
        s.target = null;
        s.horizontalGestureBarrier = null;
        s.gestureDetectorPrefixActive = false;
        s.normalNativeStarted = false;
        s.normalBypass = false;
        s.canvasNativeImmediate = false;
        s.normalScrollHost = null;
        s.normalAppliedX = 0;
        s.normalAppliedY = 0;
        s.normalRollbackDirectPrefix = false;
        s.normalLeafRoute = 0;
        s.normalLeafDetector = null;
        s.normalLeafManualScrollX = 0f;
        s.normalLeafManualScrollY = 0f;
        s.normalDirectFocusSynced = false;
        s.normalDirectCrossing = false;
        s.normalStartScrollX = 0;
        s.normalStartScrollY = 0;
        s.normalFractionX = 0f;
        s.normalFractionY = 0f;
        s.normalFractionApplied = false;
        s.orthogonalCardHost = null;
        s.orthogonalCardStartTranslationY = 0f;
        s.orthogonalCardAppliedY = 0f;
        s.orthogonalCardNativeStarted = false;
        if (s.normalWheelHost != null) {
            synchronized (CUSTOM_WHEEL_GUARDS) { CUSTOM_WHEEL_GUARDS.remove(s.normalWheelHost); }
        }
        s.normalWheelHost = null;
        s.normalWheelX = 0f;
        s.normalWheelY = 0f;
        s.normalPagerHost = null;
        s.normalPagerStartScrollX = 0;
        s.normalPagerAppliedFingerX = 0;
        s.normalPagerSlopPx = 0f;
        s.normalPagerFullCrossing = false;
        s.layeredPagerPrefix = false;
        s.composeHost = null;
        s.composeWheelX = 0f;
        s.composeWheelY = 0f;
        s.composeEditableGuard = false;
        s.composeLongPressGuard = false;
        s.browserMode = false;
        s.browserEditableGuard = false;
        s.browserNativeStarted = false;
        s.browserBypass = false;
        s.browserContent = null;
        s.browserTextEditorMethod = null;
        s.browserTextEditorMethodResolved = false;
        s.browserWheelX = 0f;
        s.browserWheelY = 0f;
        s.browserPinchTracking = false;
        s.browserPinchTransformReady = false;
        s.browserPinchMoveCount = 0;
        s.browserPinchTransformGain = 1.0f;
        s.browserPinchInitialSpan = 0f;
        s.browserPinchSpanSlopPx = 0f;
    }

    private static void cleanupNormalState(State s) {
        if (s.layeredPagerPrefix) restoreNormalPagerPrefix(s);
        restoreDirectFraction(s);
        s.down = false;
        s.horizontalGestureBarrier = null;
        s.gestureDetectorPrefixActive = false;
        s.normalNativeStarted = false;
        s.normalBypass = false;
        s.canvasNativeImmediate = false;
        s.normalScrollHost = null;
        s.normalAppliedX = 0;
        s.normalAppliedY = 0;
        s.normalRollbackDirectPrefix = false;
        s.normalLeafRoute = 0;
        s.normalLeafDetector = null;
        s.normalLeafManualScrollX = 0f;
        s.normalLeafManualScrollY = 0f;
        s.normalDirectFocusSynced = false;
        s.normalDirectCrossing = false;
        s.normalStartScrollX = 0;
        s.normalStartScrollY = 0;
        s.normalFractionX = 0f;
        s.normalFractionY = 0f;
        s.normalFractionApplied = false;
        s.orthogonalCardHost = null;
        s.orthogonalCardStartTranslationY = 0f;
        s.orthogonalCardAppliedY = 0f;
        s.orthogonalCardNativeStarted = false;
        if (s.normalWheelHost != null) {
            synchronized (CUSTOM_WHEEL_GUARDS) { CUSTOM_WHEEL_GUARDS.remove(s.normalWheelHost); }
        }
        s.normalWheelHost = null;
        s.normalWheelX = 0f;
        s.normalWheelY = 0f;
        s.normalPagerHost = null;
        s.normalPagerStartScrollX = 0;
        s.normalPagerAppliedFingerX = 0;
        s.normalPagerSlopPx = 0f;
        s.normalPagerFullCrossing = false;
        s.layeredPagerPrefix = false;
        s.composeHost = null;
        s.composeWheelX = 0f;
        s.composeWheelY = 0f;
        s.composeEditableGuard = false;
        s.composeLongPressGuard = false;
    }

    private static void cleanupBrowserState(State s) {
        s.down = false;
        s.browserMode = false;
        s.browserEditableGuard = false;
        s.browserNativeStarted = false;
        s.browserBypass = false;
        s.browserContent = null;
        s.browserTextEditorMethod = null;
        s.browserTextEditorMethodResolved = false;
        s.browserWheelX = 0f;
        s.browserWheelY = 0f;
        s.browserPinchTracking = false;
        s.browserPinchTransformReady = false;
        s.browserPinchMoveCount = 0;
        s.browserPinchTransformGain = 1.0f;
        s.browserPinchInitialSpan = 0f;
        s.browserPinchSpanSlopPx = 0f;
    }


    /**
     * Return the AndroidComposeView ancestor for this touch, if any.  This uses
     * the stable public platform class name, not the target application's
     * package, and therefore applies to any Compose application.
     */
    private static View findAndroidComposeView(View leaf) {
        View v = leaf;
        while (v != null) {
            try {
                String n = v.getClass().getName();
                if ("androidx.compose.ui.platform.AndroidComposeView".equals(n)
                        || (n != null && n.endsWith(".AndroidComposeView"))) {
                    return v;
                }
                ViewParent p = v.getParent();
                v = p instanceof View ? (View) p : null;
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    /**
     * Compose exposes the actual scrollability below the touch point through
     * AndroidComposeView.canScrollHorizontally/Vertically(), but direct
     * View.scrollBy() on that root would shift the entire UI.  Send only the
     * pre-touch-slop displacement as a separate mouse-wheel ACTION_SCROLL.
     * The real touch stream stays unmodified, so Compose's native tap,
     * long-press, drag velocity and fling recognizers remain authoritative.
     */
    private static void handleComposeRootBefore(Activity a, MotionEvent e, State s) {
        int action = e.getActionMasked();

        // Once the real Compose long press has fired, never inject another
        // generic-scroll event into this gesture.  Native text selection/handle
        // movement then owns the remainder of the pointer stream.
        if (s.composeLongPressGuard) return;
        if (action == MotionEvent.ACTION_POINTER_DOWN || e.getPointerCount() > 1) {
            s.multiTouch = true;
            s.normalBypass = true;
            return;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            // Re-check only the cheap editor-state flag.  Never walk the Compose
            // accessibility tree synchronously during a pointer gesture.
            if (!s.composeEditableGuard) {
                s.composeEditableGuard = isComposeTextEditorActive(s.composeHost);
            }
            s.lastRawX = e.getRawX();
            s.lastRawY = e.getRawY();
            float dx = s.lastRawX - s.downRawX;
            float dy = s.lastRawY - s.downRawY;
            float d2 = dx * dx + dy * dy;

            if (!s.normalNativeStarted) {
                if (s.composeEditableGuard) return;
                if (d2 <= s.radiusPx * s.radiusPx) {
                    applyComposeWheelVector(a, s, e, dx, dy);
                    return;
                }
                applyComposeWheelToSlopBoundary(a, s, e, dx, dy);
                s.normalNativeStarted = true;
            }
            return;
        }
        if (action == MotionEvent.ACTION_UP) {
            s.lastRawX = e.getRawX();
            s.lastRawY = e.getRawY();
            float dx = s.lastRawX - s.downRawX;
            float dy = s.lastRawY - s.downRawY;
            float d2 = dx * dx + dy * dy;
            if (!s.normalNativeStarted && d2 <= s.radiusPx * s.radiusPx) {
                // This gesture remained a native tap/long-press candidate. Undo
                // only the visual pre-scroll before the real UP is dispatched.
                if (!s.composeEditableGuard) applyComposeWheelVector(a, s, e, 0f, 0f);
                return;
            }
            if (!s.normalNativeStarted) {
                applyComposeWheelToSlopBoundary(a, s, e, dx, dy);
                s.normalNativeStarted = true;
            }
            return;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            if (!s.normalNativeStarted) {
                applyComposeWheelVector(a, s, e, 0f, 0f);
            }
        }
    }

    private static void applyComposeWheelToSlopBoundary(
            Activity a, State s, MotionEvent touch, float dx, float dy) {
        float len2 = dx * dx + dy * dy;
        if (len2 <= 0.0001f) return;
        float len = (float) Math.sqrt((double) len2);
        float r = s.radiusPx;
        if (r <= 0f || len <= r) {
            applyComposeWheelVector(a, s, touch, dx, dy);
            return;
        }
        float scale = r / len;
        applyComposeWheelVector(a, s, touch, dx * scale, dy * scale);
    }

    private static void applyComposeWheelVector(
            Activity a, State s, MotionEvent touch, float wantedX, float wantedY) {
        View host = s.composeHost;
        if (host == null) return;

        // AndroidComposeView's canScroll* checks the semantics node below the
        // recorded DOWN position, so this filters out non-scrollable Compose
        // regions without knowing anything about the application.
        float incX = wantedX - s.composeWheelX;
        float incY = wantedY - s.composeWheelY;
        if (Math.abs(incX) < 0.0001f && Math.abs(incY) < 0.0001f) return;
        try {
            boolean horizontal = Math.abs(incX) > Math.abs(incY);
            boolean can = false;
            if (horizontal && Math.abs(incX) > 0.0001f) {
                int dir = incX < 0f ? 1 : -1; // content direction is opposite finger
                can = host.canScrollHorizontally(dir);
            } else if (Math.abs(incY) > 0.0001f) {
                int dir = incY < 0f ? 1 : -1;
                can = host.canScrollVertically(dir);
            }
            if (!can) return;
        } catch (Throwable ignored) {
            return;
        }

        if (sendWheelPreScroll(a, host, touch, incX, incY)) {
            s.composeWheelX = wantedX;
            s.composeWheelY = wantedY;
        }
    }

    private static void bindCustomInterceptGuard(View host, State s) {
        if (host == null || s == null) return;
        synchronized (CUSTOM_WHEEL_GUARDS) { CUSTOM_WHEEL_GUARDS.put(host, s); }
        installCustomInterceptGuard(host.getClass());
    }

    private static void installCustomInterceptGuard(Class<?> start) {
        Class<?> c = start;
        while (c != null && c != ViewGroup.class && c != View.class) {
            final Class<?> owner = c;
            boolean already;
            synchronized (CUSTOM_INTERCEPT_HOOKED) {
                already = CUSTOM_INTERCEPT_HOOKED.containsKey(owner);
                if (!already) CUSTOM_INTERCEPT_HOOKED.put(owner, Boolean.TRUE);
            }
            if (!already) {
                try {
                    final Method m = owner.getDeclaredMethod(
                            "onInterceptTouchEvent", MotionEvent.class);
                    m.setAccessible(true);
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            if (!(param.thisObject instanceof View)) return;
                            State s;
                            synchronized (CUSTOM_WHEEL_GUARDS) {
                                s = CUSTOM_WHEEL_GUARDS.get((View)param.thisObject);
                            }
                            if (s == null || !s.down || s.normalNativeStarted
                                    || s.multiTouch || s.normalBypass) return;
                            MotionEvent e = null;
                            try { e = (MotionEvent)param.args[0]; } catch (Throwable ignored) {}
                            if (e == null || e.getPointerCount() != 1
                                    || e.getActionMasked() != MotionEvent.ACTION_MOVE) return;
                            float dx = e.getRawX() - s.downRawX;
                            float dy = e.getRawY() - s.downRawY;
                            if (dx * dx + dy * dy <= s.radiusPx * s.radiusPx) {
                                Object r = param.getResult();
                                if (Boolean.TRUE.equals(r)) {
                                    param.setResult(Boolean.FALSE);
                                }
                            }
                        }
                    });
                } catch (Throwable ignored) {
                }
            }
            try { c = c.getSuperclass(); } catch (Throwable t) { c = null; }
        }
    }

    /**
     * Detect a horizontally paging/carousel-like ancestor before any MOVE is
     * delivered.  Such parents must keep their own directional arbitration:
     * manually calling a parent GestureDetector.onScroll below touch slop can
     * translate sibling pages/cards even when the user's intent is a vertical
     * child action.  Detection is capability based and contains no app/package
     * names.
     */
    private static View findHorizontalGestureBarrier(View leaf) {
        View v = leaf;
        int depth = 0;
        while (v != null && depth++ < 40) {
            try {
                if (v instanceof ViewGroup && isHorizontalGestureBarrier(v)) return v;
                ViewParent p = v.getParent();
                v = p instanceof View ? (View)p : null;
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    private static boolean isHorizontalGestureBarrier(View host) {
        if (host == null || !(host instanceof ViewGroup)) return false;
        try {
            if (isHorizontalOnlyScrollHost(host)) return true;
        } catch (Throwable ignored) {
        }
        try {
            if (classHierarchyUsesPagingSlop(host.getClass())) return true;
        } catch (Throwable ignored) {
        }
        // Stable toolkit pager classes are a capability/type check, not a target
        // application exception.  This also covers an edge page where
        // canScrollHorizontally() may temporarily return false in one direction.
        Class<?> c = host.getClass();
        while (c != null && c != ViewGroup.class && c != View.class) {
            try {
                String n = c.getName();
                if ("androidx.viewpager.widget.ViewPager".equals(n)
                        || "android.support.v4.view.ViewPager".equals(n)
                        || "androidx.viewpager2.widget.ViewPager2".equals(n)) {
                    return true;
                }
                String simple = c.getSimpleName();
                if (simple != null) {
                    simple = simple.toLowerCase();
                    if (simple.indexOf("pager") >= 0 || simple.indexOf("carousel") >= 0) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {
            }
            try { c = c.getSuperclass(); } catch (Throwable t) { c = null; }
        }
        return false;
    }

    /**
     * Unknown/custom scrollers get a generic-wheel prefix only as a fallback.
     * The real MOVE is dispatched first so a framework GestureDetector owned by
     * the content can claim the same pre-slop delta.  This restores immediate
     * GestureDetector-driven canvases/lists without double-scrolling wheel-aware
     * custom containers.
     */
    private static void finishDeferredCustomWheelPrefix(
            Activity a, MotionEvent e, State s) {
        if (a == null || e == null || s == null || !s.down || s.browserMode
                || s.normalBypass || s.multiTouch
                || s.normalPagerHost != null || s.composeHost != null
                || s.horizontalGestureBarrier != null
                || s.normalWheelHost == null || s.normalNativeStarted
                || e.getPointerCount() != 1
                || e.getActionMasked() != MotionEvent.ACTION_MOVE) {
            return;
        }
        float dx = e.getRawX() - s.downRawX;
        float dy = e.getRawY() - s.downRawY;
        float d2 = dx * dx + dy * dy;
        if (d2 <= 0.0001f || d2 > s.radiusPx * s.radiusPx) return;

        Boolean handled = GESTURE_PREFIX_HANDLED.get();
        if (handled != null && handled.booleanValue()) {
            s.gestureDetectorPrefixActive = true;
            // If an earlier MOVE used the fallback before a detector became
            // active, remove that independent prefix immediately to avoid
            // counting the same displacement twice.
            if (Math.abs(s.normalWheelX) > 0.0001f
                    || Math.abs(s.normalWheelY) > 0.0001f) {
                applyNormalWheelVector(a, s, e, 0f, 0f);
            }
            return;
        }
        if (!s.gestureDetectorPrefixActive) {
            applyNormalWheelVector(a, s, e, dx, dy);
        }
    }

    private static View findCustomWheelScrollHostAtPoint(
            View root, float rawX, float rawY) {
        if (root == null || root.getVisibility() != 0 || !contains(root, rawX, rawY)) {
            return null;
        }
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View hit = findCustomWheelScrollHostAtPoint(g.getChildAt(i), rawX, rawY);
                if (hit != null) return hit;
            }
        }
        if (!(root instanceof ViewGroup)) return null;
        if (isSafeDirectScrollHostClass(root.getClass())) return null;
        try {
            String n = root.getClass().getName();
            if (n != null && (n.indexOf("AndroidComposeView") >= 0
                    || n.startsWith("android.webkit."))) return null;
            if (root.canScrollVertically(1) || root.canScrollVertically(-1)
                    || root.canScrollHorizontally(1) || root.canScrollHorizontally(-1)) {
                return root;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean isNativePagedView(View host) {
        if (host == null || !(host instanceof ViewGroup)) return false;
        Class<?> c = host.getClass();
        while (c != null && c != View.class && c != ViewGroup.class) {
            String name = c.getName();
            if (name != null && (name.endsWith(".PagedView")
                    || name.endsWith(".RecentsView"))) {
                try {
                    Method pc = host.getClass().getMethod("getPageCount");
                    Method cp = host.getClass().getMethod("getCurrentPage");
                    Method sp = host.getClass().getMethod("getScrollForPage", Integer.TYPE);
                    Object pages = pc.invoke(host);
                    return pages instanceof Number && ((Number)pages).intValue() > 1
                            && cp != null && sp != null;
                } catch (Throwable ignored) {
                    return false;
                }
            }
            c = c.getSuperclass();
        }
        return false;
    }

    private static void prepareNativePagedView(State s, View host) {
        s.normalPagerHost = host;
        s.normalPagerFullCrossing = true;
        try { s.normalPagerStartScrollX = host.getScrollX(); }
        catch (Throwable ignored) { s.normalPagerStartScrollX = 0; }
        int touchSlop = readPositiveIntField(host, "mTouchSlop");
        s.normalPagerSlopPx = touchSlop > 0 ? (float)touchSlop : s.radiusPx;
        // If the pager was already dragging a running fling when touched,
        // allow its native MOVE handling to continue without a second prefix.
        s.normalNativeStarted = readBooleanField(host, "mIsBeingDragged");
    }

    private static boolean readBooleanField(Object object, String fieldName) {
        if (object == null) return false;
        Class<?> c = object.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                return f.getType() == Boolean.TYPE && f.getBoolean(object);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    private static int readPositiveIntField(Object object, String fieldName) {
        if (object == null) return -1;
        Class<?> c = object.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                return f.getType() == Integer.TYPE ? f.getInt(object) : -1;
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            } catch (Throwable ignored) {
                return -1;
            }
        }
        return -1;
    }

    private static boolean isHorizontalOnlyScrollHost(View host) {
        if (host == null) return false;
        try {
            boolean h = host.canScrollHorizontally(1) || host.canScrollHorizontally(-1);
            boolean v = host.canScrollVertically(1) || host.canScrollVertically(-1);
            return h && !v;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Locate a native swiping ViewGroup which reports no canScrollHorizontally()
     * but draws two same-type, large overlapping page views using translationX.
     * No package name or app class name participates in this decision.
     * The scan runs only on ACTION_DOWN and is capped in depth/child count.
     */
    private static View findLayeredHorizontalPagerAtPoint(
            View root, float rawX, float rawY, int depth) {
        if (root == null || depth > 12 || root.getVisibility() != View.VISIBLE
                || !contains(root, rawX, rawY) || !(root instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) root;
        int count = Math.min(group.getChildCount(), 40);
        for (int i = count - 1; i >= 0; --i) {
            View candidate = findLayeredHorizontalPagerAtPoint(
                    group.getChildAt(i), rawX, rawY, depth + 1);
            if (candidate != null) return candidate;
        }
        if (!hasCustomInterceptHandler(group.getClass())
                || !hasCustomTouchHandler(group.getClass())) {
            return null;
        }
        int minWidth = Math.max(1, group.getWidth() / 2);
        int minHeight = Math.max(1, group.getWidth() / 3);

        // Once a *strong* page pair was observed, accept its distinct page
        // class even after menu navigation leaves only one visible page or
        // resets both translations. Do not require clickable=true here: that
        // flag can change during temporary navigation/selection modes.
        Class<?> learnedPage;
        synchronized (LEARNED_LAYERED_PAGERS) {
            learnedPage = LEARNED_LAYERED_PAGERS.get(group.getClass());
        }
        if (learnedPage != null) {
            int[] loc = screenLocationBuffer();
            group.getLocationOnScreen(loc);
            float localY = rawY - loc[1] + group.getScrollY();
            for (int i = 0; i < count; ++i) {
                View page = group.getChildAt(i);
                if (page != null && page.getClass() == learnedPage
                        && page.getVisibility() == View.VISIBLE
                        && page.getWidth() >= minWidth
                        && page.getHeight() >= minHeight
                        && localY >= page.getTop()
                        && localY < page.getTop() + page.getHeight()) {
                    return group;
                }
            }
        }
        if (canScrollEitherHorizontal(group) || count < 2) return null;
        for (int i = 0; i < count; ++i) {
            View a = group.getChildAt(i);
            if (a == null || a.getVisibility() != View.VISIBLE
                    || a.getWidth() < minWidth || a.getHeight() < minHeight
                    || !a.isClickable() || !hasCustomTouchHandler(a.getClass())) {
                continue;
            }
            for (int j = i + 1; j < count; ++j) {
                View b = group.getChildAt(j);
                if (b == null || b.getVisibility() != View.VISIBLE
                        || a.getClass() != b.getClass()
                        || b.getWidth() < minWidth || b.getHeight() < minHeight
                        || !b.isClickable()) continue;
                int width = Math.min(a.getWidth(), b.getWidth());
                if (Math.abs(a.getLeft() - b.getLeft()) > width / 8
                        || Math.abs(a.getTop() - b.getTop()) > minHeight / 4) {
                    continue;
                }
                // One page is visibly offset: distinguish a true card
                // carousel from unrelated overlaid controls.
                if (Math.abs(a.getTranslationX() - b.getTranslationX())
                        < width * 0.20f) continue;
                // The finger is in the page band, not in unrelated controls
                // elsewhere in this full-window custom ViewGroup.
                int[] loc = screenLocationBuffer();
                group.getLocationOnScreen(loc);
                float localY = rawY - loc[1] + group.getScrollY();
                if (localY < Math.min(a.getTop(), b.getTop())
                        || localY >= Math.max(a.getTop() + a.getHeight(),
                                b.getTop() + b.getHeight())) continue;
                synchronized (LEARNED_LAYERED_PAGERS) {
                    LEARNED_LAYERED_PAGERS.put(group.getClass(), a.getClass());
                }
                return group;
            }
        }
        return null;
    }

    private static boolean isCustomHorizontalPagerHost(View host) {
        if (host == null || !(host instanceof ViewGroup)) return false;
        try {
            return isHorizontalOnlyScrollHost(host)
                    && classHierarchyUsesPagingSlop(host.getClass())
                    && hasCustomTouchHandler(host.getClass())
                    && hasCustomInterceptHandler(host.getClass());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Keep the pager's real DOWN/MOVE/UP stream completely native.  While its
     * stock paging slop has not been crossed, mirror only the visually missing
     * horizontal displacement through scrollX.  Legacy ViewPager deliberately
     * discards exactly mTouchSlop pixels when it begins a native drag; leaving
     * that same prefix in scrollX makes the hand-off continuous.  If the pager
     * never takes the gesture, restore scrollX before UP/CANCEL so child clicks
     * remain untouched.
     */
    private static void handleCustomHorizontalPagerBefore(MotionEvent e, State s) {
        if (e == null || s.normalPagerHost == null) return;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_POINTER_DOWN || e.getPointerCount() > 1) {
            if (!s.normalNativeStarted) restoreNormalPagerPrefix(s);
            s.multiTouch = true;
            s.normalBypass = true;
            return;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            s.lastRawX = e.getRawX();
            s.lastRawY = e.getRawY();
            float dx = s.lastRawX - s.downRawX;
            float dy = s.lastRawY - s.downRawY;
            if (s.normalNativeStarted) return;

            float ax = Math.abs(dx);
            float ay = Math.abs(dy);
            float r = Math.max(1f, s.normalPagerSlopPx);
            // Match the old ViewPager intent test: horizontal motion must be
            // more than twice the vertical component before native takeover.
            boolean nativeReady = s.normalPagerFullCrossing
                    ? ax > r : ax > r && ax > 2f * ay;
            if (nativeReady) {
                float prefix = s.normalPagerFullCrossing
                        ? dx : (dx < 0f ? -r : r);
                applyNormalPagerPrefix(s, prefix);
                s.normalNativeStarted = true;
                return;
            }

            // This is purely visual and does not affect interception.  Ignore a
            // vertically dominant start; if the cumulative gesture later turns
            // horizontal, catch up instantly to the current finger position.
            if (ax >= ay && ax > 0.01f) {
                float wanted = dx;
                if (wanted > r) wanted = r;
                else if (wanted < -r) wanted = -r;
                applyNormalPagerPrefix(s, wanted);
            } else if (s.normalPagerAppliedFingerX != 0) {
                applyNormalPagerPrefix(s, 0f);
            }
            return;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (!s.normalNativeStarted) restoreNormalPagerPrefix(s);
        }
    }

    private static void applyNormalPagerPrefix(State s, float fingerX) {
        View host = s.normalPagerHost;
        if (host == null) return;
        int targetFingerX = Math.round(fingerX);
        if (targetFingerX == s.normalPagerAppliedFingerX) return;
        if (targetFingerX != 0 && !s.normalPagerFullCrossing
                && !s.layeredPagerPrefix) {
            try {
                int dir = targetFingerX > 0 ? -1 : 1;
                if (!host.canScrollHorizontally(dir)) targetFingerX = 0;
            } catch (Throwable ignored) {
            }
        }
        try {
            host.scrollTo(s.normalPagerStartScrollX - targetFingerX, host.getScrollY());
            s.normalPagerAppliedFingerX = targetFingerX;
        } catch (Throwable ignored) {
        }
    }

    private static void restoreNormalPagerPrefix(State s) {
        View host = s.normalPagerHost;
        if (host == null || s.normalPagerAppliedFingerX == 0) return;
        try {
            host.scrollTo(s.normalPagerStartScrollX, host.getScrollY());
        } catch (Throwable ignored) {
        }
        s.normalPagerAppliedFingerX = 0;
    }

    private static void applyNormalWheelToSlopBoundary(
            Activity a, State s, MotionEvent touch, float dx, float dy) {
        float len2 = dx * dx + dy * dy;
        if (len2 <= 0.0001f) return;
        float len = (float) Math.sqrt((double) len2);
        float r = s.radiusPx;
        if (r <= 0f || len <= r) {
            applyNormalWheelVector(a, s, touch, dx, dy);
            return;
        }
        float scale = r / len;
        applyNormalWheelVector(a, s, touch, dx * scale, dy * scale);
    }

    private static void applyNormalWheelVector(
            Activity a, State s, MotionEvent touch, float wantedX, float wantedY) {
        View host = s.normalWheelHost;
        if (host == null) return;
        float incX = wantedX - s.normalWheelX;
        float incY = wantedY - s.normalWheelY;
        if (Math.abs(incX) < 0.0001f && Math.abs(incY) < 0.0001f) return;

        // Do not force an axis the host cannot actually scroll.  In addition,
        // never emulate a finger drag with repeated horizontal mouse-wheel
        // events on an otherwise-unknown horizontal-only ViewGroup.  Many
        // calendar/carousel/page surfaces interpret every non-zero HSCROLL as
        // one complete page step rather than as a pixel delta; sending one on
        // every tiny MOVE therefore races through pages during a slow swipe.
        // Known ViewPager/RecyclerView-style containers are handled by the
        // direct-pixel path above, so this safety rule is only for custom hosts.
        try {
            boolean horizontal = Math.abs(incX) > Math.abs(incY);
            boolean can = false;
            if (horizontal && Math.abs(incX) > 0.0001f) {
                int dir = incX < 0f ? 1 : -1;
                can = host.canScrollHorizontally(dir);
                if (can) {
                    boolean verticalCapable = host.canScrollVertically(1)
                            || host.canScrollVertically(-1);
                    if (!verticalCapable) {
                        return;
                    }
                }
            } else if (Math.abs(incY) > 0.0001f) {
                int dir = incY < 0f ? 1 : -1;
                can = host.canScrollVertically(dir);
            }
            if (!can) return;
        } catch (Throwable ignored) {
            return;
        }

        boolean accepted = sendWheelPreScroll(a, host, touch, incX, incY);
        if (accepted) {
            s.normalWheelX = wantedX;
            s.normalWheelY = wantedY;
        }
    }

    private static boolean isComposeTextEditorActive(View host) {
        if (host == null) return false;
        try {
            // AndroidComposeView overrides View.onCheckIsTextEditor() while an
            // active text-input session owns the root.  This does not enumerate
            // semantics nodes and therefore does not stall the pointer stream.
            Method m = host.getClass().getMethod("onCheckIsTextEditor");
            Object r = m.invoke(host);
            return r instanceof Boolean && ((Boolean) r).booleanValue();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void restoreTouchSlopOnHostChain(View host, float radiusPx) {
        if (host == null) return;
        int px = Math.max(1, Math.round(radiusPx));
        View v = host;
        while (v != null) {
            restoreExactTouchSlopField(v, px);
            try {
                ViewParent p = v.getParent();
                v = p instanceof View ? (View) p : null;
            } catch (Throwable t) {
                v = null;
            }
        }
    }

    private static void restoreExactTouchSlopField(View view, int px) {
        Class<?> c = view.getClass();
        while (c != null) {
            Field[] fields = null;
            try { fields = c.getDeclaredFields(); } catch (Throwable ignored) {}
            if (fields != null) {
                for (int i = 0; i < fields.length; i++) {
                    Field f = fields[i];
                    try {
                        if (f.getType() != Integer.TYPE) continue;
                        String n = f.getName();
                        if (!("mTouchSlop".equals(n) || "touchSlop".equals(n))) continue;
                        f.setAccessible(true);
                        if (f.getInt(view) <= 0) f.setInt(view, px);
                    } catch (Throwable ignored) {
                    }
                }
            }
            try { c = c.getSuperclass(); } catch (Throwable t) { c = null; }
        }
    }

    private static View findDirectChildUnderAncestor(View leaf, View ancestor) {
        if (leaf == null || ancestor == null || leaf == ancestor) return null;
        View v = leaf;
        View child = leaf;
        while (v != null && v != ancestor) {
            child = v;
            try {
                ViewParent p = v.getParent();
                v = p instanceof View ? (View)p : null;
            } catch (Throwable t) {
                return null;
            }
        }
        return v == ancestor ? child : null;
    }

    private static void applyOrthogonalCardPrefix(State s, float fingerY) {
        if (s == null || s.orthogonalCardHost == null || s.orthogonalCardNativeStarted) return;
        try {
            s.orthogonalCardHost.setTranslationY(
                    s.orthogonalCardStartTranslationY + fingerY);
            s.orthogonalCardAppliedY = fingerY;
        } catch (Throwable ignored) {
        }
    }

    private static void restoreOrthogonalCardPrefix(State s) {
        if (s == null || s.orthogonalCardHost == null) return;
        try {
            s.orthogonalCardHost.setTranslationY(s.orthogonalCardStartTranslationY);
        } catch (Throwable ignored) {
        }
        s.orthogonalCardAppliedY = 0f;
    }

    private static void applyNormalDirectVector(State s, float fingerX, float fingerY) {
        View host = s.normalScrollHost;
        if (host == null) return;

        // Page/content displacement is opposite to finger displacement. Use a
        // cumulative rounded target so sub-pixel MOVE events accumulate instead
        // of being lost independently at every sample.
        int targetX = Math.round(-fingerX);
        int targetY = Math.round(-fingerY);

        // Never inject motion on an axis which the host does not actually own.
        // This is essential for horizontal pagers/carousels such as Recents:
        // base View.scrollBy(x,y) accepts a non-zero y even when canScrollVertically
        // is false, which shifts the whole carousel and therefore every sibling card.
        boolean hCap = canScrollEitherHorizontal(host);
        boolean vCap = canScrollEitherVertical(host);
        if (hCap && !vCap) {
            targetY = 0;
            if (Math.abs(fingerY) > Math.abs(fingerX)) targetX = 0;
        } else if (vCap && !hCap) {
            targetX = 0;
            if (Math.abs(fingerX) > Math.abs(fingerY)) targetY = 0;
        } else if (!hCap && !vCap) {
            targetX = 0;
            targetY = 0;
        }

        int incX = targetX - s.normalAppliedX;
        int incY = targetY - s.normalAppliedY;
        if ((incX != 0 || incY != 0)
                && scrollStandardHostBy(host, incX, incY)) {
            s.normalAppliedX = targetX;
            s.normalAppliedY = targetY;
        }
        // scrollBy() / scrollTo() use integer pixels. Preserve the fractional
        // remainder with a reversible subpixel View translation on the actual
        // scroll host only (not on the window, pager, or Compose root). Apply
        // changes relatively, so an application's own translations are not lost.
        if (!s.normalNativeStarted) {
            float remainderX = (hCap && (vCap || Math.abs(fingerX) >= Math.abs(fingerY)))
                    ? fingerX + (float)targetX : 0f;
            float remainderY = (vCap && (hCap || Math.abs(fingerY) >= Math.abs(fingerX)))
                    ? fingerY + (float)targetY : 0f;
            try {
                host.setTranslationX(host.getTranslationX()
                        + remainderX - s.normalFractionX);
                host.setTranslationY(host.getTranslationY()
                        + remainderY - s.normalFractionY);
                s.normalFractionX = remainderX;
                s.normalFractionY = remainderY;
                s.normalFractionApplied = true;
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean canScrollEitherHorizontal(View host) {
        if (host == null) return false;
        try { return host.canScrollHorizontally(1) || host.canScrollHorizontally(-1); }
        catch (Throwable ignored) { return false; }
    }

    private static boolean canScrollEitherVertical(View host) {
        if (host == null) return false;
        try { return host.canScrollVertically(1) || host.canScrollVertically(-1); }
        catch (Throwable ignored) { return false; }
    }

    private static void restoreDirectFraction(State s) {
        if (s == null || !s.normalFractionApplied || s.normalScrollHost == null) return;
        try {
            s.normalScrollHost.setTranslationX(
                    s.normalScrollHost.getTranslationX() - s.normalFractionX);
            s.normalScrollHost.setTranslationY(
                    s.normalScrollHost.getTranslationY() - s.normalFractionY);
        } catch (Throwable ignored) {
        }
        s.normalFractionApplied = false;
        s.normalFractionX = 0f;
        s.normalFractionY = 0f;
    }

    private static void restoreNormalDirectPrefix(State s) {
        if (s == null || !s.normalRollbackDirectPrefix || s.normalScrollHost == null) return;
        restoreDirectFraction(s);
        try {
            s.normalScrollHost.scrollTo(s.normalStartScrollX, s.normalStartScrollY);
        } catch (Throwable ignored) {
        }
        s.normalAppliedX = 0;
        s.normalAppliedY = 0;
    }

    private static boolean scrollStandardHostBy(View host, int dx, int dy) {
        if (host == null) return false;
        // AbsListView/ListView/GridView do not scroll their adapter contents via
        // View.scrollBy(); that only changes the View's own scrollY.  Their
        // immediate pixel API is scrollListBy(int), available since API 19.
        if (host instanceof AbsListView) {
            try {
                ((AbsListView) host).scrollListBy(dy);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
        try {
            host.scrollBy(dx, dy);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isNormalHostNativeSlopCrossed(
            State s, float fingerX, float fingerY) {
        if (s == null) return false;
        float r = Math.max(1f, s.radiusPx);
        View host = s.normalScrollHost;
        if (host != null && !s.normalRollbackDirectPrefix) {
            boolean h = canScrollEitherHorizontal(host);
            boolean v = canScrollEitherVertical(host);
            // Standard Android scroll widgets arbitrate slop per owning axis.
            // A diagonal gesture must not prematurely end the visual prefix.
            if (v && !h) return Math.abs(fingerY) > r;
            if (h && !v) return Math.abs(fingerX) > r;
        }
        return fingerX * fingerX + fingerY * fingerY > r * r;
    }

    private static void applyNormalDirectToSlopBoundary(
            State s, float fingerX, float fingerY) {
        View host = s.normalScrollHost;
        if (host != null && !s.normalRollbackDirectPrefix) {
            boolean h = canScrollEitherHorizontal(host);
            boolean v = canScrollEitherVertical(host);
            if (v && !h) {
                float clampedY = Math.max(-s.radiusPx,
                        Math.min(s.radiusPx, fingerY));
                applyNormalDirectVector(s, 0f, clampedY);
                return;
            }
            if (h && !v) {
                float clampedX = Math.max(-s.radiusPx,
                        Math.min(s.radiusPx, fingerX));
                applyNormalDirectVector(s, clampedX, 0f);
                return;
            }
        }
        float len2 = fingerX * fingerX + fingerY * fingerY;
        if (len2 <= 0.0001f) return;
        float len = (float) Math.sqrt((double) len2);
        float r = s.radiusPx;
        if (r <= 0f || len <= r) {
            applyNormalDirectVector(s, fingerX, fingerY);
            return;
        }
        float scale = r / len;
        applyNormalDirectVector(s, fingerX * scale, fingerY * scale);
    }

    private static View findKnownScrollContainerAtPoint(
            View root, float rawX, float rawY) {
        if (root == null || root.getVisibility() != 0 || !contains(root, rawX, rawY)) {
            return null;
        }

        // Search every visible branch under the point, not just the topmost hit
        // branch. Overlays can sit above the real scrolling container; prefer a
        // deeper candidate so nested scrolling containers win over broad ones.
        View best = (isKnownScrollContainerClass(root.getClass())
                || (isSafeDirectScrollHostClass(root.getClass())
                        && (canScrollEitherHorizontal(root) || canScrollEitherVertical(root)
                                || isNativePagedView(root)))) ? root : null;
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View child = g.getChildAt(i);
                View hit = findKnownScrollContainerAtPoint(child, rawX, rawY);
                if (hit != null) return hit;
            }
        }
        return best;
    }

    /**
     * Find a structurally recognizable native web-content View even when a
     * full-screen overlay is hit first. This never tests a vendor package name
     * or an obfuscated browser class name. The search is restricted to processes
     * in which a Chromium engine has actually been detected.
     */
    private static View findNativeWebContentAtPoint(
            View root, float rawX, float rawY) {
        if (root == null || root.getVisibility() != View.VISIBLE
                || !contains(root, rawX, rawY)) return null;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View match = findNativeWebContentAtPoint(
                        group.getChildAt(i), rawX, rawY);
                if (match != null) return match;
            }
        }
        return isNativeWebContentClass(root.getClass()) ? root : null;
    }

    private static boolean isNativeWebContentClass(Class<?> c) {
        if (c == null) return false;
        if (hasNativeWebContentShape(c)) return true;
        // Android WebView is implemented by a separately loaded Chromium
        // provider on many devices; its Java surface does not need to expose
        // the five native ContentView shape methods itself.
        while (c != null) {
            if ("android.webkit.WebView".equals(c.getName())) return true;
            c = c.getSuperclass();
        }
        return false;
    }

    private static boolean isSafeDirectScrollHostClass(Class<?> start) {
        if (start == null) return false;
        if (isKnownScrollContainerClass(start)) return true;

        // Generic but safe capability test: View.scrollBy() is dangerous when a
        // custom root merely inherits View's implementation (it shifts the whole
        // rendered coordinate system).  If the class hierarchy actually overrides
        // scrollBy() or scrollTo(), however, it has supplied its own scrolling
        // semantics and can safely receive the pixel prefix.
        try {
            Method m = start.getMethod("scrollBy", Integer.TYPE, Integer.TYPE);
            Class<?> owner = m.getDeclaringClass();
            if (owner != View.class && owner != ViewGroup.class) return true;
        } catch (Throwable ignored) {
        }
        try {
            Method m = start.getMethod("scrollTo", Integer.TYPE, Integer.TYPE);
            Class<?> owner = m.getDeclaringClass();
            if (owner != View.class && owner != ViewGroup.class) return true;
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isKnownScrollContainerClass(Class<?> start) {
        Class<?> c = start;
        while (c != null) {
            String n = null;
            try { n = c.getName(); } catch (Throwable ignored) {}
            if (n != null) {
                if ("android.widget.ScrollView".equals(n)
                        || "android.widget.HorizontalScrollView".equals(n)
                        || "android.widget.AbsListView".equals(n)
                        || "android.widget.ListView".equals(n)
                        || "android.widget.GridView".equals(n)
                        || "android.widget.ExpandableListView".equals(n)
                        || "android.webkit.WebView".equals(n)
                        || "androidx.recyclerview.widget.RecyclerView".equals(n)
                        || "android.support.v7.widget.RecyclerView".equals(n)
                        || "androidx.core.widget.NestedScrollView".equals(n)
                        || "android.support.v4.widget.NestedScrollView".equals(n)
                        || "androidx.viewpager.widget.ViewPager".equals(n)
                        || "android.support.v4.view.ViewPager".equals(n)
                        || "androidx.viewpager2.widget.ViewPager2".equals(n)) {
                    return true;
                }
            }
            try { c = c.getSuperclass(); } catch (Throwable t) { c = null; }
        }
        return false;
    }

    private static View findCustomLeafDirectScrollHost(View leaf) {
        if (leaf == null || leaf instanceof ViewGroup) return null;
        Class<?> c = leaf.getClass();
        try {
            if (!View.class.isAssignableFrom(c) || !hasCustomTouchHandler(c)) return null;
        } catch (Throwable ignored) {
            return null;
        }

        // Keep framework/toolkit widgets on their dedicated paths.  This path is
        // only for a plain application-owned leaf canvas whose hierarchy reaches
        // android.view.View directly through app-owned classes.
        Class<?> k = c;
        while (k != null && k != View.class) {
            String n = null;
            try { n = k.getName(); } catch (Throwable ignored) {}
            if (n != null && (n.startsWith("android.") || n.startsWith("androidx.")
                    || n.startsWith("com.google.android.material.")
                    || n.startsWith("org.chromium.") || n.startsWith("org.mozilla.")
                    || n.startsWith("io.flutter.") || n.startsWith("com.facebook.react."))) {
                return null;
            }
            try { k = k.getSuperclass(); } catch (Throwable t) { return null; }
        }
        if (k != View.class) return null;

        if (!canScrollEitherHorizontal(leaf) && !canScrollEitherVertical(leaf)) return null;
        return leaf;
    }

    private static View findScrollableHost(View leaf, float fingerDx, float fingerDy) {
        View v = leaf;
        boolean verticalFirst = Math.abs(fingerDy) >= Math.abs(fingerDx);
        int vDir = fingerDy < 0f ? 1 : -1;
        int hDir = fingerDx < 0f ? 1 : -1;
        while (v != null) {
            // Direct View.scrollBy() is safe only for real scrolling widgets.
            // Custom/Compose root Views may report canScroll*() yet inherit the
            // base View.scrollBy(), which shifts the entire rendered UI instead
            // of scrolling logical content.  Leave those controls to their own
            // GestureDetector/pointer-input path.
            if (isSafeDirectScrollHostClass(v.getClass())) {
                try {
                    boolean vOk = Math.abs(fingerDy) > 0.01f && v.canScrollVertically(vDir);
                    boolean hOk = Math.abs(fingerDx) > 0.01f && v.canScrollHorizontally(hDir);
                    if ((verticalFirst && vOk) || (!verticalFirst && hOk)) {
                        return v;
                    }
                } catch (Throwable ignored) {
                }
            }
            try {
                ViewParent p = v.getParent();
                v = p instanceof View ? (View) p : null;
            } catch (Throwable t) {
                v = null;
            }
        }
        return null;
    }

    private static void applyBrowserWheelVector(
            Activity a, State s, MotionEvent touch, float wantedX, float wantedY) {
        float incX = wantedX - s.browserWheelX;
        float incY = wantedY - s.browserWheelY;
        if (Math.abs(incX) < 0.0001f && Math.abs(incY) < 0.0001f) return;
        // Chromium versions differ in whether they negate horizontal wheel
        // deltas from a physical mouse. Use a mouse-source, finger-tool wheel
        // for our finger-derived prefix: older engines retain their original
        // horizontal sign, while newer engines omit the mouse-only inversion.
        // SOURCE_MOUSE keeps ACTION_SCROLL compatible with older ContentView
        // implementations which require SOURCE_CLASS_POINTER.
        boolean wheelApplied = sendWheelPreScroll(a, s.browserContent, touch, incX, incY,
                true);
        if (wheelApplied) {
            s.browserWheelX = wantedX;
            s.browserWheelY = wantedY;
        }
    }

    private static boolean sendWheelPreScroll(
            Activity a, View host, MotionEvent touch, float pixelDx, float pixelDy) {
        return sendWheelPreScroll(a, host, touch, pixelDx, pixelDy, false);
    }

    private static boolean sendWheelPreScroll(
            Activity a, View host, MotionEvent touch, float pixelDx, float pixelDy,
            boolean fingerDerivedBrowserWheel) {
        if (host == null) return false;
        MotionEvent wheel = null;
        try {
            // Public API since 26 (the module's minimum SDK): no reflection.
            float fx = 64f, fy = 64f;
            try {
                ViewConfiguration vc = ViewConfiguration.get(a);
                float x = vc.getScaledHorizontalScrollFactor();
                float y = vc.getScaledVerticalScrollFactor();
                if (x > 0f) fx = x;
                if (y > 0f) fy = y;
            } catch (Throwable ignored) {
                // Preserve v1.2's 64px fallback.
            }

            int[] loc = screenLocationBuffer();
            host.getLocationOnScreen(loc);
            WheelScratch scratch = wheelScratch();
            MotionEvent.PointerProperties pp = scratch.property;
            // Only horizontal browser prefixes use the finger-derived wheel.
            // Keep pure vertical scrolling byte-for-byte equivalent to v1.1.
            pp.toolType = fingerDerivedBrowserWheel && Math.abs(pixelDx) > 0.0001f
                    ? 1 : 3; // TOOL_TYPE_FINGER / TOOL_TYPE_MOUSE
            MotionEvent.PointerCoords pc = scratch.coord;
            pc.x = touch.getRawX() - loc[0];
            pc.y = touch.getRawY() - loc[1];
            pc.setAxisValue(10, pixelDx / fx); // AXIS_HSCROLL, natural finger sign
            pc.setAxisValue(9, pixelDy / fy);  // AXIS_VSCROLL
            wheel = MotionEvent.obtain(
                    touch.getDownTime(), touch.getEventTime(), 8, 1,
                    scratch.properties, scratch.coords,
                    0, 0, 1f, 1f, 0, 0, 8194, 0); // ACTION_SCROLL, SOURCE_MOUSE
            return host.dispatchGenericMotionEvent(wheel);
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (wheel != null) wheel.recycle();
        }
    }

    private static View findNativeWebContentSurface(View leaf) {
        View v = leaf;
        while (v != null) {
            if (hasNativeWebContentShape(v.getClass())) return v;
            try {
                ViewParent p = v.getParent();
                v = p instanceof View ? (View) p : null;
            } catch (Throwable t) {
                v = null;
            }
        }
        return null;
    }

    /**
     * Repair Chromium's stalled swipe-navigation overlay without changing its
     * normal gesture handling. Verified against the supplied Kiwi 139 APK:
     * the full-window rs1 ViewGroup contains a stable NavigationBubble child;
     * its parent lg0 (FrameLayout) becomes GONE when its last child is removed.
     * The browser itself uses parent.removeView(rs1) for normal cleanup.
     *
     * Only perform this repair at a NEW DOWN, after the previous touch ended
     * sufficiently long ago, and only if hiding the owner temporarily reveals
     * an actual Chromium ContentView at this same screen coordinate.
     */
    private static View recoverStaleChromiumNavigationBubble(
            View decor, View hit, MotionEvent down, long lastEndUptime) {
        if (hit == null || down == null || down.getActionMasked() != MotionEvent.ACTION_DOWN) {
            return hit;
        }
        long age = lastEndUptime > 0L ? down.getEventTime() - lastEndUptime
                : CHROMIUM_NAV_STALE_AFTER_MS;
        View candidate = hit;
        while (candidate != null) {
            if (candidate instanceof ViewGroup) {
                ViewGroup overlay = (ViewGroup) candidate;
                if (isChromiumNavigationBubbleWrapper(overlay)) {
                    if (!isStaleNavigationAge(age, CHROMIUM_NAV_STALE_AFTER_MS)) {
                        return hit;
                    }
                    ViewParent ownerParent = overlay.getParent();
                    if (!(ownerParent instanceof ViewGroup)) return hit;
                    ViewGroup owner = (ViewGroup) ownerParent;
                    // The verified overlay owner is a dedicated FrameLayout with
                    // one wrapper child. Never manipulate arbitrary mixed UI.
                    if (!(owner instanceof android.widget.FrameLayout)
                            || owner.getChildCount() != 1 || owner.getChildAt(0) != overlay
                            || owner.getVisibility() != View.VISIBLE) {
                        return hit;
                    }
                    if (isUnfinishedViewAnimation(overlay)
                            || isUnfinishedViewAnimation(overlay.getChildAt(0))) {
                        return hit;
                    }
                    View beneath = null;
                    try {
                        owner.setVisibility(View.GONE);
                        beneath = findDeepest(decor, down.getRawX(), down.getRawY());
                    } catch (Throwable error) {
                        return hit;
                    } finally {
                        // Probe must not leave the native overlay hidden.
                        try { owner.setVisibility(View.VISIBLE); } catch (Throwable ignored) {}
                    }
                    if (beneath == null || findNativeWebContentSurface(beneath) == null) {
                        return hit;
                    }
                    // Exact normal Kiwi cleanup operation (lg0 removes rs1).
                    // The owner's onChildViewRemoved hides it when empty.
                    try {
                        owner.removeView(overlay);
                    } catch (Throwable error) {
                        return hit;
                    }
                    View restored = findDeepest(decor, down.getRawX(), down.getRawY());
                    if (restored != null && findNativeWebContentSurface(restored) != null) {
                        return restored;
                    }
                    return restored != null ? restored : hit;
                }
            }
            ViewParent parent = candidate.getParent();
            candidate = parent instanceof View ? (View) parent : null;
        }
        return hit;
    }

    // Package and wrapper-name independent; NavigationBubble is a preserved
    // Chromium public Java view in the supplied browser release.
    private static boolean isChromiumNavigationBubbleWrapper(ViewGroup wrapper) {
        try {
            if (wrapper.getChildCount() != 1) return false;
            View child = wrapper.getChildAt(0);
            return child != null && "org.chromium.chrome.browser.gesturenav.NavigationBubble"
                    .equals(child.getClass().getName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isUnfinishedViewAnimation(View v) {
        try {
            if (v == null) return false;
            android.view.animation.Animation a = v.getAnimation();
            return a != null && a.hasStarted() && !a.hasEnded();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isStaleNavigationAge(long elapsedMs, long minimumMs) {
        // Event times are uptime based: a negative delta can mean the clock
        // source changed, so never clear a browser overlay in that situation.
        return elapsedMs >= minimumMs;
    }

    private static boolean hasNativeWebContentShape(Class<?> start) {
        boolean scrollBy = false;
        boolean scrollTo = false;
        boolean longClick = false;
        boolean range = false;
        boolean offset = false;
        Class<?> c = start;
        while (c != null) {
            String name = null;
            try { name = c.getName(); } catch (Throwable ignored) {}
            if (name != null && name.startsWith("android.")) break;
            if (!scrollBy) scrollBy = declares(c, "scrollBy", Integer.TYPE, Integer.TYPE);
            if (!scrollTo) scrollTo = declares(c, "scrollTo", Integer.TYPE, Integer.TYPE);
            if (!longClick) longClick = declares(c, "performLongClick");
            if (!range) range = declares(c, "computeVerticalScrollRange");
            if (!offset) offset = declares(c, "computeVerticalScrollOffset");
            if (scrollBy && scrollTo && longClick && range && offset) return true;
            try { c = c.getSuperclass(); } catch (Throwable t) { c = null; }
        }
        return false;
    }

    private static boolean declares(Class<?> c, String name, Class<?>... args) {
        try {
            c.getDeclaredMethod(name, args);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static State state(Activity a) {
        synchronized (STATES) {
            State s = STATES.get(a);
            if (s == null) {
                s = new State();
                STATES.put(a, s);
            }
            return s;
        }
    }

    private static float originalRadiusPx(Activity a) {
        int px = originalTouchSlopPx;
        if (px > 0) return (float) px;
        try {
            // v0.39 never overrides this getter, so it returns the exact live
            // device value even if no earlier caller populated the cached value.
            int live = ViewConfiguration.get(a).getScaledTouchSlop();
            if (live > 0) return (float) live;
            px = originalTouchSlopPx;
            if (px > 0) return (float) px;
        } catch (Throwable ignored) {
        }
        try {
            Object res = a.getClass().getMethod("getResources").invoke(a);
            Object dm = res.getClass().getMethod("getDisplayMetrics").invoke(res);
            float density = dm.getClass().getField("density").getFloat(dm);
            if (density > 0f) return FALLBACK_SLOP_DP * density;
        } catch (Throwable ignored) {
        }
        return 24.0f;
    }

    private static View findDeepest(View root, float rawX, float rawY) {
        if (root == null || root.getVisibility() != 0 || !contains(root, rawX, rawY)) return null;
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View c = g.getChildAt(i);
                View hit = findDeepest(c, rawX, rawY);
                if (hit != null) return hit;
            }
        }
        return root;
    }

    private static boolean contains(View v, float rawX, float rawY) {
        try {
            int[] loc = screenLocationBuffer();
            v.getLocationOnScreen(loc);
            return rawX >= loc[0]
                    && rawY >= loc[1]
                    && rawX < loc[0] + v.getWidth()
                    && rawY < loc[1] + v.getHeight();
        } catch (Throwable t) {
            return false;
        }
    }

}
