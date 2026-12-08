import hu.sziklai.zerodeadzone.Entry;
import android.view.MotionEvent;
import java.lang.reflect.*;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
public final class NativePinchThresholdRuntimeTest {
  static Field f(String n)throws Exception {Field f=Entry.class.getDeclaredField(n);f.setAccessible(true);return f;}
  static void ok(boolean b,String m){if(!b)throw new AssertionError(m);}
  public static void main(String[] z)throws Throwable {
    XC_LoadPackage.LoadPackageParam lp=new XC_LoadPackage.LoadPackageParam();
    lp.classLoader=Entry.class.getClassLoader(); lp.packageName="org.example.arbitrary";
    new Entry().handleLoadPackage(lp);
    ok(f("chromiumProcess").getBoolean(null),"Chromium capability recognized");
    ok(f("nativeSpanHookInstalled").getBoolean(null),"native span hook found");
    XC_MethodHook hook=null;
    for(int i=0;i<XposedBridge.methods.size();i++){
      Member m=XposedBridge.methods.get(i);
      if(m.getName().equals("onTouchEvent")&&m.getDeclaringClass().getName().equals("android.view.ScaleGestureDetector")){
        hook=XposedBridge.hooks.get(i);break;
      }
    }
    ok(hook!=null,"framework detector hook present in Chromium process");
    android.view.ScaleGestureDetector detector=new android.view.ScaleGestureDetector();
    MotionEvent e=new MotionEvent(MotionEvent.ACTION_MOVE,1,1,0,1);e.count=2;
    XC_MethodHook.MethodHookParam param=new XC_MethodHook.MethodHookParam();
    param.thisObject=detector;param.args=new Object[]{e};
    Method before=XC_MethodHook.class.getDeclaredMethod("beforeHookedMethod",XC_MethodHook.MethodHookParam.class);
    before.setAccessible(true);
    before.invoke(hook,param);
    Field span=detector.getClass().getDeclaredField("mSpanSlop");span.setAccessible(true);
    ok(span.getInt(detector)==0,"non-chromium fallback framework pinch is immediate");
    span.setInt(detector,32);
    before.invoke(hook,param);
    ok(span.getInt(detector)==0,"framework scale detector still removes pinch span slop");
    System.out.println("PASS: capability-based native & framework pinch verification");
  }
}
