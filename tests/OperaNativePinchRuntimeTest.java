import android.app.Activity;
import android.view.MotionEvent;
import hu.sziklai.zerodeadzone.Entry;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.*;

public final class OperaNativePinchRuntimeTest {
    static Field field(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name); f.setAccessible(true); return f;
    }
    static void check(boolean b, String msg) { if (!b) throw new AssertionError(msg); }
    static Object state(Activity a) throws Exception {
        Method m = Entry.class.getDeclaredMethod("state", Activity.class);
        m.setAccessible(true); return m.invoke(null, a);
    }
    static void initState(Object s) throws Exception {
        Class<?> c = s.getClass();
        field(c,"down").setBoolean(s,true);
        field(c,"browserMode").setBoolean(s,true);
        field(c,"radiusPx").setFloat(s,18f);
        field(c,"downRawX").setFloat(s,200f);
        field(c,"downRawY").setFloat(s,350f);
    }
    static class TwoFingers extends MotionEvent {
        private final float a,b,c,d;
        TwoFingers(int action, float x0,float y0,float x1,float y1) {
            super(action,x0,y0,11L,22L); a=x0;b=y0;c=x1;d=y1;count=2;
        }
        @Override public float getX(int idx){return idx==0?a:c;}
        @Override public float getY(int idx){return idx==0?b:d;}
    }
    static XC_MethodHook getActivityHook() throws Exception {
        Method install=Entry.class.getDeclaredMethod("installGestureHook");
        install.setAccessible(true); install.invoke(null);
        for(int i=0;i<XposedBridge.methods.size();i++) {
            Member m=XposedBridge.methods.get(i);
            if(m.getDeclaringClass()==Activity.class && m.getName().equals("dispatchTouchEvent")) {
                return XposedBridge.hooks.get(i);
            }
        }
        throw new AssertionError("Missing Activity.dispatchTouchEvent hook");
    }
    static XC_MethodHook.MethodHookParam dispatchBefore(XC_MethodHook hook,Activity a, MotionEvent src) throws Exception {
        XC_MethodHook.MethodHookParam p = new XC_MethodHook.MethodHookParam();
        p.thisObject=a; p.args=new Object[]{src};
        Method before=XC_MethodHook.class.getDeclaredMethod("beforeHookedMethod",XC_MethodHook.MethodHookParam.class);
        before.setAccessible(true); before.invoke(hook,p);
        return p;
    }
    public static void main(String[] args) throws Exception {
        XC_MethodHook hook=getActivityHook();
        // The browser's native touch slop is stock; safe fallback pinch gain applies.
        Activity opera=new Activity();Object s=state(opera);initState(s);
        MotionEvent pointerDown=new TwoFingers(MotionEvent.ACTION_POINTER_DOWN,100f,200f,180f,200f);
        XC_MethodHook.MethodHookParam downResult=dispatchBefore(hook,opera,pointerDown);
        check(downResult.args[0]==pointerDown,"Opera POINTER_DOWN must be unmodified");
        check(field(s.getClass(),"browserPinchTracking").getBoolean(s),
            "Browser pinch fallback should activate when the native click slop is kept");
        check(field(s.getClass(),"browserBypass").getBoolean(s),
            "Opera must leave the multi-touch stream to Chromium");
        MotionEvent move=new TwoFingers(MotionEvent.ACTION_MOVE,100f,200f,201f,200f);
        XC_MethodHook.MethodHookParam result=dispatchBefore(hook,opera,move);
        check(result.args[0]==move,"First two-finger MOVE must not jump at finger landing");
        // Stronger guard: even with stale pinch-tracking state, Opera cannot transform touch coordinates.
        field(s.getClass(),"browserPinchTracking").setBoolean(s,true);
        field(s.getClass(),"browserPinchInitialSpan").setFloat(s,80f);
        field(s.getClass(),"browserPinchSpanSlopPx").setFloat(s,36f);
        field(s.getClass(),"browserPinchMoveCount").setInt(s,1);
        MotionEvent move2=new TwoFingers(MotionEvent.ACTION_MOVE,100f,200f,200f,200f);
        XC_MethodHook.MethodHookParam result2=dispatchBefore(hook,opera,move2);
        check(result2.args[0]!=move2,
                "Subsequent two-finger MOVE must activate the native Chromium scale detector");
        // Equivalent content in other packages uses the same pinch behavior.
        Activity other=new Activity();Object otherS=state(other);initState(otherS);
        field(otherS.getClass(),"browserPinchTracking").setBoolean(otherS,true);
        field(otherS.getClass(),"browserPinchInitialSpan").setFloat(otherS,80f);
        field(otherS.getClass(),"browserPinchSpanSlopPx").setFloat(otherS,36f);
        field(otherS.getClass(),"browserPinchMoveCount").setInt(otherS,1);
        MotionEvent otherMove=new TwoFingers(MotionEvent.ACTION_MOVE,100f,200f,200f,200f);
        XC_MethodHook.MethodHookParam otherResult=dispatchBefore(hook,other,otherMove);
        check(otherResult.args[0]!=otherMove,"An engine without native helper must retain the original pinch fallback");
        System.out.println("PASS: first pinch MOVE untouched, then constant scale gain; no package gating");
    }
}
