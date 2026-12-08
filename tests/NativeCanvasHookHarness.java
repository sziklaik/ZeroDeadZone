import android.content.Context;
import android.app.Activity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.View;
import android.view.MotionEvent;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import hu.sziklai.zerodeadzone.Entry;
import java.lang.reflect.*;

/** Desktop-state simulation; not a device test. */
public class NativeCanvasHookHarness {
    // Model the proven MathView instruction path: integer coordinates,
    // cache its own T from ViewConfiguration, D/E latched on first scroll.
    public static final class FakeCanvas extends View {
        public final android.view.GestureDetector J = new android.view.GestureDetector();
        public final android.view.VelocityTracker Q = android.view.VelocityTracker.obtain();
        public final android.widget.OverScroller V = new android.widget.OverScroller();
        public final android.widget.OverScroller W = new android.widget.OverScroller();
        public boolean D, E;
        public int T = 8;
        public float w;
        public int A;
        public FakeCanvas(Context ctx) { super(ctx); }
        public float getOffsetY() { return w; }
        public void setOffsetY(float y) { w=y; }
        public void computeScroll() { }
        public int computeVerticalScrollOffset() { return (int)w; }
        @Override public boolean onTouchEvent(MotionEvent event) {
            int y=(int)event.getY();
            if(event.getActionMasked()==MotionEvent.ACTION_DOWN) { A=y;return true; }
            if(event.getActionMasked()==MotionEvent.ACTION_MOVE) {
                int dy=A-y;
                if (!D && Math.abs(dy)>= 6*T/8) D=true;
                if (D) { w-=dy; A=y; }
                return true;
            }
            // Simulate the GestureDetector consuming a small tap's UP, so
            // the canvas misses its own UP drag-state cleanup.
            if(event.getActionMasked()==MotionEvent.ACTION_UP) return true;
            return true;
        }
    }
    public static final class PlainView extends View {
        public PlainView(Context ctx) { super(ctx); }
    }
    private static Field field(Class<?> cls,String name)throws Exception{
        Field f=cls.getDeclaredField(name); f.setAccessible(true);return f;
    }
    private static void assertTrue(boolean v,String label){if(!v)throw new AssertionError(label);}
    private static void step(XC_MethodHook hook, XC_MethodHook.MethodHookParam param,
                             Method before,Method after,FakeCanvas view,MotionEvent ev)throws Exception {
        param.args=new Object[] {ev};
        try {before.invoke(hook,param);}catch(InvocationTargetException e){throw new RuntimeException(e.getCause());}
        view.onTouchEvent(ev);
        try {after.invoke(hook,param);}catch(InvocationTargetException e){throw new RuntimeException(e.getCause());}
    }
    @SuppressWarnings("unchecked")
    public static void main(String[] args)throws Exception {
        FakeCanvas view=new FakeCanvas(new Context());
        Method install=Entry.class.getDeclaredMethod("installNativeCanvasImmediateTouch",View.class);
        install.setAccessible(true);
        assertTrue((Boolean)install.invoke(null,view),"capability signature accepted");
        assertTrue(XposedBridge.hooks.size()==1,"exactly one native touch hook");
        assertTrue(!(Boolean)install.invoke(null,new PlainView(new Context())),"plain View is rejected");
        XC_MethodHook hook=XposedBridge.hooks.get(0);
        Method before=hook.getClass().getDeclaredMethod("beforeHookedMethod",XC_MethodHook.MethodHookParam.class);
        Method after=hook.getClass().getDeclaredMethod("afterHookedMethod",XC_MethodHook.MethodHookParam.class);
        before.setAccessible(true);after.setAccessible(true);
        Class<?> stateClass=Class.forName("hu.sziklai.zerodeadzone.Entry$State");
        Constructor<?> ctor=stateClass.getDeclaredConstructor();ctor.setAccessible(true);
        Object state=ctor.newInstance();
        field(stateClass,"down").setBoolean(state,true);
        field(stateClass,"canvasNativeImmediate").setBoolean(state,true);
        field(stateClass,"target").set(state,view);
        field(stateClass,"downTime").setLong(state,42L);
        field(stateClass,"downRawY").setFloat(state,200f);
        field(stateClass,"downRawX").setFloat(state,200f);
        ThreadLocal<Object> thread=(ThreadLocal<Object>)field(Entry.class,"CANVAS_NATIVE_TOUCH_STATE").get(null);
        thread.set(state);
        XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.thisObject=view;
        MotionEvent down=new MotionEvent(MotionEvent.ACTION_DOWN,200f,200f,42L,42L);
        step(hook,p,before,after,view,down);
        MotionEvent m1=new MotionEvent(MotionEvent.ACTION_MOVE,200f,199f,42L,43L);
        step(hook,p,before,after,view,m1);
        assertTrue(view.w==-1f,"native content moves on first 1-pixel MOVE");
        assertTrue(view.T==8,"view touch slop restored after MOVE");
        assertTrue(view.D,"vertical drag flag engaged from first pixel");
        MotionEvent m2=new MotionEvent(MotionEvent.ACTION_MOVE,200f,197f,42L,44L);
        step(hook,p,before,after,view,m2);
        assertTrue(view.w==-3f,"exact native delta, no double counting");
        assertTrue(view.T==8,"slop restored on second MOVE");
        MotionEvent up=new MotionEvent(MotionEvent.ACTION_UP,200f,197f,42L,45L);
        step(hook,p,before,after,view,up);
        assertTrue(!view.D&&!view.E,"drag flags cleared even if tap consumed UP");
        assertTrue(view.T==8,"slop unchanged after UP");
        // The native canvas must not be touched on a two-finger MOVE.
        field(stateClass,"multiTouch").setBoolean(state,true);
        MotionEvent multi=new MotionEvent(MotionEvent.ACTION_MOVE,200f,193f,42L,46L);
        multi.count=2;
        p.args=new Object[]{multi};
        try {before.invoke(hook,p);}catch(InvocationTargetException e){throw new RuntimeException(e.getCause());}
        assertTrue(view.T==8,"pinch bypass keeps stock slop");
        try {after.invoke(hook,p);}catch(InvocationTargetException e){throw new RuntimeException(e.getCause());}
        thread.remove();

        // Regression: a Mathlab-style equation canvas can scroll with its
        // own getOffsetY()/setOffsetY() even while View.canScrollVertically()
        // and canScrollHorizontally() both return false. The old discovery
        // route rejected it before installNativeCanvasImmediateTouch() ran.
        final FakeCanvas equations = new FakeCanvas(new Context());
        assertTrue(!equations.canScrollVertically(1)
                && !equations.canScrollVertically(-1), "native canvas reports no View scrolling");
        Method legacy = Entry.class.getDeclaredMethod("findCustomLeafDirectScrollHost",View.class);
        legacy.setAccessible(true);
        assertTrue(legacy.invoke(null,equations)==null, "old View.canScroll gate rejects canvas");
        final ViewGroup decor = new ViewGroup(new Context());
        decor.addView(equations);
        Activity activity = new Activity() {
            private final Window window = new Window() {
                @Override public View getDecorView() {return decor;}
            };
            @Override public Window getWindow() {return window;}
        };
        Object gestureState = ctor.newInstance();
        XC_MethodHook.MethodHookParam activityParam = new XC_MethodHook.MethodHookParam();
        activityParam.thisObject = activity;
        Method onBefore = Entry.class.getDeclaredMethod("onBefore", Activity.class,
                MotionEvent.class, XC_MethodHook.MethodHookParam.class, stateClass);
        onBefore.setAccessible(true);
        MotionEvent inputDown = new MotionEvent(MotionEvent.ACTION_DOWN,200f,200f,75L,75L);
        onBefore.invoke(null,activity,inputDown,activityParam,gestureState);
        assertTrue(field(stateClass,"canvasNativeImmediate").getBoolean(gestureState),
                "DOWN routing selects Mathlab-style native canvas without canScroll*");
        assertTrue(field(stateClass,"normalBypass").getBoolean(gestureState),
                "DOWN routing bypasses generic wheel and direct prefixes");
        assertTrue(field(stateClass,"target").get(gestureState)==equations,
                "native touch owner is the equation canvas");
        System.out.println("PASS: native 1px scroll, stock slop restored, taps/pinch, routing with canScroll*=false");
    }
}
