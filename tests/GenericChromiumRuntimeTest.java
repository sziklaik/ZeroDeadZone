import android.app.Activity;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import hu.sziklai.zerodeadzone.Entry;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.*;

/** Package-independent browser behavior, same decisions for arbitrary IDs. */
public final class GenericChromiumRuntimeTest {
    private static void yes(boolean v,String why) { if(!v)throw new AssertionError(why); }
    private static Field field(Class<?> c,String n)throws Exception {Field f=c.getDeclaredField(n);f.setAccessible(true);return f;}
    private static Object invoke(String name,Class<?>[] types,Object...args)throws Exception {
        Method m=Entry.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(null,args);
    }
    private static XC_MethodHook hook(String cl,String name){
        XC_MethodHook found=null;
        for(int i=0;i<XposedBridge.methods.size();i++){
            Member m=XposedBridge.methods.get(i);
            if(m.getDeclaringClass().getName().equals(cl)&&m.getName().equals(name))found=XposedBridge.hooks.get(i);
        }
        return found;
    }
    private static int countHooks(String cl,String name){
        int n=0;
        for(Member m:XposedBridge.methods)if(m.getDeclaringClass().getName().equals(cl)&&m.getName().equals(name))n++;
        return n;
    }
    private static void callHook(XC_MethodHook h, String stage, XC_MethodHook.MethodHookParam p)throws Exception{
        Method m=XC_MethodHook.class.getDeclaredMethod(stage+"HookedMethod",XC_MethodHook.MethodHookParam.class);
        m.setAccessible(true);m.invoke(h,p);
    }
    public static class NativeWebView extends ViewGroup {
        int wheels, direct;
        float hx,vy; int source, toolType;
        NativeWebView(Context context){super(context);}
        @Override public void scrollBy(int x,int y){direct++;}
        @Override public void scrollTo(int x,int y){}
        @Override public boolean performLongClick(){return true;}
        public int computeVerticalScrollOffset(){return 0;}
        public int computeVerticalScrollRange(){return 1024;}
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e){
            wheels++;
            hx=e.pc.axes.get(10).floatValue();vy=e.pc.axes.get(9).floatValue();
            source=e.getSource();toolType=e.getToolType(0);return true;
        }
    }
    public static class OrdinaryScrollView extends ViewGroup {
        OrdinaryScrollView(Context ctx){super(ctx);}
        @Override public void scrollBy(int x,int y){}
    }
    public static class FakePointer extends MotionEvent {
        float x0,y0,x1,y1;
        FakePointer(int action,float x0,float y0,float x1,float y1){
            super(action,x0,y0,1L,2L);this.x0=x0;this.y0=y0;this.x1=x1;this.y1=y1;count=2;
        }
        @Override public float getX(int i){return i==0?x0:x1;}
        @Override public float getY(int i){return i==0?y0:y1;}
    }
    private static void clear()throws Exception {
        XposedBridge.methods.clear();XposedBridge.hooks.clear();
        field(Entry.class,"hooked").setBoolean(null,false);
        field(Entry.class,"chromiumProcess").setBoolean(null,false);
        ((java.util.Set)field(Entry.class,"NATIVE_SPAN_HOOKED").get(null)).clear();
    }
    private static void load(String pkg,ClassLoader loader)throws Throwable{
        XC_LoadPackage.LoadPackageParam p=new XC_LoadPackage.LoadPackageParam();
        p.packageName=pkg;p.classLoader=loader;
        new Entry().handleLoadPackage(p);
    }
    private static void testAnyPackage(String pkg)throws Throwable {
        clear();load(pkg, Entry.class.getClassLoader());
        yes(field(Entry.class,"chromiumProcess").getBoolean(null),"native Chromium recognized for "+pkg);
        yes(countHooks("org.chromium.ui.gfx.ViewConfigurationHelper","getTouchSlop")==0,
                "native click/long-click touch slop must not be modified");
        yes(countHooks("org.chromium.ui.gfx.ViewConfigurationHelper","getMinScalingSpan")==1,"native scale threshold hook once");
        XC_MethodHook.MethodHookParam span=new XC_MethodHook.MethodHookParam();span.setResult(Float.valueOf(32f));
        callHook(hook("org.chromium.ui.gfx.ViewConfigurationHelper","getMinScalingSpan"),"after",span);
        yes(((Float)span.getResult()).floatValue()==0f,"native pinch min span must be zero");
        // Ordinary Java Activity -> real touch unchanged; reversible wheel prefix.
        Class<?> st=Class.forName("hu.sziklai.zerodeadzone.Entry$State");
        Constructor<?> ctor=st.getDeclaredConstructor();ctor.setAccessible(true);Object s=ctor.newInstance();
        NativeWebView content=new NativeWebView(new Context());
        field(st,"browserContent").set(s,content);field(st,"browserMode").setBoolean(s,true);
        field(st,"downRawX").setFloat(s,10f);
        field(st,"downRawY").setFloat(s,10f);
        field(st,"radiusPx").setFloat(s,18f);
        invoke("handleBrowserBefore",new Class<?>[]{Activity.class,MotionEvent.class,XC_MethodHook.MethodHookParam.class,st},
            new Activity(),new MotionEvent(MotionEvent.ACTION_MOVE,10.02f,10f,1L,2L),null,s);
        yes(content.wheels==1&&content.direct==0,"sub-slop browser motion must use independent wheel prefix");
        invoke("handleBrowserBefore",new Class<?>[]{Activity.class,MotionEvent.class,XC_MethodHook.MethodHookParam.class,st},
            new Activity(),new MotionEvent(MotionEvent.ACTION_UP,10.02f,10f,1L,4L),null,s);
        yes(content.wheels==2,"click-candidate prefix must be reversed before native UP");
        // A native two-pointer stream retains the original fallback geometry.
        field(st,"browserPinchTracking").setBoolean(s,true);
        field(st,"browserPinchInitialSpan").setFloat(s,80f);
        field(st,"browserPinchSpanSlopPx").setFloat(s,36f);
        field(st,"browserPinchMoveCount").setInt(s,1);
        Method state=Entry.class.getDeclaredMethod("state",Activity.class);state.setAccessible(true);
        Activity a=new Activity();Object sa=state.invoke(null,a);
        field(st,"browserMode").setBoolean(sa,true);field(st,"down").setBoolean(sa,true);
        field(st,"browserPinchTracking").setBoolean(sa,true);
        field(st,"browserPinchInitialSpan").setFloat(sa,80f);
        field(st,"browserPinchSpanSlopPx").setFloat(sa,36f);
        field(st,"browserPinchMoveCount").setInt(sa,1);
        XC_MethodHook h=hook("android.app.Activity","dispatchTouchEvent");
        FakePointer pinch=new FakePointer(MotionEvent.ACTION_MOVE,100f,100f,201f,100f);
        XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.thisObject=a;p.args=new Object[]{pinch};
        callHook(h,"before",p);
        yes(p.args[0]!=pinch,"fallback pinch must cross Chromium's own span slop");
        System.out.println("PASS: "+pkg+" Chromium identified without package name, stock slop kept");
    }
    private static void testProviderFallback()throws Throwable {
        clear();
        ClassLoader inaccessible=new ClassLoader(Entry.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException{
                if(name.startsWith("org.chromium."))throw new ClassNotFoundException(name);
                return super.loadClass(name,resolve);
            }
        };
        load("org.example.unsupported-name.browser",inaccessible);
        yes(!field(Entry.class,"chromiumProcess").getBoolean(null),"provider must not activate before load");
        XC_MethodHook h=hook("android.webkit.WebViewFactory","getProvider");
        yes(h!=null,"generic provider hook missing");
        XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();
        p.setResult(android.webkit.WebViewFactory.getProvider());
        callHook(h,"after",p);
        yes(field(Entry.class,"chromiumProcess").getBoolean(null),"unknown package must recognize native WebView helper");
        yes(countHooks("org.chromium.ui.gfx.ViewConfigurationHelper","getTouchSlop")==0,
                "provider must not change native click/long-click slop");
        yes(countHooks("org.chromium.ui.gfx.ViewConfigurationHelper","getMinScalingSpan")==1,"provider pinch hooked once");
        callHook(h,"after",p);
        yes(countHooks("org.chromium.ui.gfx.ViewConfigurationHelper","getMinScalingSpan")==1,"no double provider scaling hook");
        System.out.println("PASS: independent WebView provider recognized in unrelated app");
    }
    private static void testWebViewAndOverlay()throws Exception {
        Context c=new Context();ViewGroup root=new ViewGroup(c);
        NativeWebView content=new NativeWebView(c);
        root.addView(content);root.addView(new ViewGroup(c));
        View hit=(View)invoke("findNativeWebContentAtPoint",new Class<?>[]{View.class,float.class,float.class},root,100f,100f);
        yes(hit==content,"obfuscated web content must be found under overlay by structure");
        ViewGroup other=new ViewGroup(c);other.addView(new OrdinaryScrollView(c));
        yes(invoke("findNativeWebContentAtPoint",new Class<?>[]{View.class,float.class,float.class},other,100f,100f)==null,
            "ordinary scrollBy should not count as native web content");
        ViewGroup webroot=new ViewGroup(c);android.webkit.WebView providerView=new android.webkit.WebView(c);
        webroot.addView(providerView);webroot.addView(new ViewGroup(c));
        yes(invoke("findNativeWebContentAtPoint",new Class<?>[]{View.class,float.class,float.class},webroot,100f,100f)==providerView,
            "WebView surface must be discovered under overlay without vendor name");
        System.out.println("PASS: overlay and WebView detected without vendor classes or package IDs");
    }
    private static void testWheelFallback()throws Exception {
        Class<?> st=Class.forName("hu.sziklai.zerodeadzone.Entry$State");
        Constructor<?> ctor=st.getDeclaredConstructor();ctor.setAccessible(true);
        Object s=ctor.newInstance();NativeWebView content=new NativeWebView(new Context());
        field(st,"browserContent").set(s,content);
        invoke("applyBrowserWheelVector",new Class<?>[]{Activity.class,st,MotionEvent.class,float.class,float.class},
                new Activity(),s,new MotionEvent(MotionEvent.ACTION_MOVE,150f,200f,1L,2L),8f,10f);
        yes(content.wheels==1,"fallback must send one browser wheel");
        yes(content.hx>0f&&content.vy>0f,"finger-derived browser wheel must retain natural horizontal sign");
        yes(content.source==8194&&content.toolType==1,
                "browser wheel must keep SOURCE_MOUSE pointer class but use TOOL_TYPE_FINGER");
        // Engines before/after the Chromium mouse-HSCROLL sign change must
        // now interpret the same prefix in the same direction.
        float older = content.hx;
        float newer = content.toolType==3 ? -content.hx : content.hx;
        yes(older>0f&&newer>0f&&older==newer,
                "old and new Chromium wheel direction must be identical");
        NativeWebView compose=new NativeWebView(new Context());
        invoke("sendWheelPreScroll",new Class<?>[]{Activity.class,View.class,MotionEvent.class,float.class,float.class},
                new Activity(),compose,new MotionEvent(MotionEvent.ACTION_MOVE,150f,200f,1L,2L),8f,10f);
        yes(compose.hx>0f&&compose.toolType==3,
                "non-browser generic wheel must retain the original mouse behavior");
        // Browser wheel with no horizontal component must keep the old mouse
        // tool type, so vertical scrolling has no v1.2 behavioral change.
        Object verticalState=ctor.newInstance();
        NativeWebView verticalWeb=new NativeWebView(new Context());
        field(st,"browserContent").set(verticalState,verticalWeb);
        invoke("applyBrowserWheelVector",new Class<?>[]{Activity.class,st,MotionEvent.class,float.class,float.class},
                new Activity(),verticalState,new MotionEvent(MotionEvent.ACTION_MOVE,150f,200f,1L,3L),0f,10f);
        yes(verticalWeb.wheels==1&&verticalWeb.toolType==3&&verticalWeb.hx==0f&&verticalWeb.vy>0f,
                "pure vertical web scroll must preserve 1.1 mouse event semantics");
        System.out.println("PASS: generic browser horizontal sign, other wheel paths unchanged");
    }
    public static void main(String[] args)throws Throwable {
        testAnyPackage("com.fictional.a");
        testAnyPackage("org.fictional.b");
        testProviderFallback();
        testWebViewAndOverlay();
        testWheelFallback();
        System.out.println("PASS: ZeroDeadZone v1.2 Chromium capability test");
    }
}
