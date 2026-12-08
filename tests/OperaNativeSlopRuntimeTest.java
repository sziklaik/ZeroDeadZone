import android.app.Activity;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import com.opera.android.browser.chromium.ChromiumContainerView;
import hu.sziklai.zerodeadzone.Entry;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.*;

public final class OperaNativeSlopRuntimeTest {
    static Field f(Class<?> c,String n)throws Exception {Field x=c.getDeclaredField(n);x.setAccessible(true);return x;}
    static void yes(boolean x,String message){if(!x)throw new AssertionError(message);}
    static Object invoke(Method m,Object...args)throws Exception {return m.invoke(null,args);}
    public static void main(String[] args)throws Exception {
        Context ctx=new Context();
        ViewGroup root=new ViewGroup(ctx);
        ChromiumContainerView chromium=new ChromiumContainerView(ctx);
        ia5 content=new ia5(ctx);
        chromium.addView(content);root.addView(chromium);
        ViewGroup fullWindowOverlay=new ViewGroup(ctx);
        root.addView(fullWindowOverlay); // topmost hit is not web content
        Method finder=Entry.class.getDeclaredMethod("findNativeWebContentAtPoint",View.class,float.class,float.class);
        finder.setAccessible(true);
        yes(invoke(finder,root,250f,300f)==content,"Chromium content must be recovered from beneath overlay");
        yes(invoke(finder,root,1500f,1500f)==null,"Offscreen view must not be chosen");
        ViewGroup other=new ViewGroup(ctx);other.addView(new ia5(ctx));
        yes(invoke(finder,other,250f,300f)!=null,
            "Equivalent web-content structure must be recognized without vendor class ancestry");
        ViewGroup onlyToolbar=new ViewGroup(ctx);
        onlyToolbar.addView(new android.view.ViewGroup(ctx) {
            @Override public void scrollBy(int x,int y) { }
        });
        yes(invoke(finder,onlyToolbar,250f,300f)==null,
            "A generic toolbar scroller must not qualify as native web content");
        Method helper=Entry.class.getDeclaredMethod("hasChromiumConfigurationHelper",ClassLoader.class);
        helper.setAccessible(true);
        yes(((Boolean)helper.invoke(null,Entry.class.getClassLoader())).booleanValue(),
                "Chromium configuration capability must be recognized");
        for (Member hooked:XposedBridge.methods) {
            yes(!("getTouchSlop".equals(hooked.getName())
                    && "org.chromium.ui.gfx.ViewConfigurationHelper".equals(
                    hooked.getDeclaringClass().getName())),
                    "Stock Chromium touch slop must be preserved for click and long-click");
        }
        Class<?> state=Class.forName("hu.sziklai.zerodeadzone.Entry$State");
        Constructor<?> ctor=state.getDeclaredConstructor();ctor.setAccessible(true);
        Object s=ctor.newInstance();
        f(state,"browserContent").set(s,content);
        f(state,"browserMode").setBoolean(s,true);
        f(state,"downRawX").setFloat(s,250f);
        f(state,"downRawY").setFloat(s,300f);
        f(state,"radiusPx").setFloat(s,18f);
        Method handler=Entry.class.getDeclaredMethod("handleBrowserBefore", Activity.class, MotionEvent.class, XC_MethodHook.MethodHookParam.class, state);
        handler.setAccessible(true);
        handler.invoke(null,new Activity(),new MotionEvent(MotionEvent.ACTION_MOVE,250.25f,299.875f,50L,51L),null,s);
        handler.invoke(null,new Activity(),new MotionEvent(MotionEvent.ACTION_MOVE,252f,298f,50L,55L),null,s);
        handler.invoke(null,new Activity(),new MotionEvent(MotionEvent.ACTION_UP,252f,298f,50L,60L),null,s);
        yes(content.wheelCalls>=2,"Visual pre-slop prefix and tap rollback must both occur");
        yes(content.scrollCalls==0,"Do not call direct scrollBy on native Chromium content");
        yes(Math.abs(f(state,"browserWheelY").getFloat(s))<0.0001f,
                "Tap candidate must restore the initial browser scroll position");
        yes(!f(state,"browserNativeStarted").getBoolean(s),
                "Sub-tolerance gesture must remain a native tap/long-press candidate");
        System.out.println("PASS: stock native click slop and reversible early wheel prefix");
    }
}
