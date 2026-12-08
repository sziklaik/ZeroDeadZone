import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import hu.sziklai.zerodeadzone.Entry;
import java.lang.reflect.*;

/** Test view geometry, native gesture preservation and reversible visual prefix. */
public final class LayeredPagerRuntimeTest {
    private static void check(boolean pass, String msg) {
        if (!pass) throw new AssertionError(msg);
    }
    public static final class NativePageGroup extends ViewGroup {
        public boolean reportHorizontalScroll;
        public NativePageGroup(Context c){super(c);}
        @Override public boolean onTouchEvent(MotionEvent e){return true;}
        @Override public boolean canScrollHorizontally(int d){return reportHorizontalScroll;}
        public boolean onInterceptTouchEvent(MotionEvent e){return false;}
    }
    public static final class NativePage extends ViewGroup {
        public NativePage(Context c){super(c);}
        @Override public boolean onTouchEvent(MotionEvent e){return true;}
        public boolean onInterceptTouchEvent(MotionEvent e){return false;}
    }
    public static final class OtherPage extends ViewGroup {
        public OtherPage(Context c){super(c);}
        @Override public boolean onTouchEvent(MotionEvent e){return true;}
    }
    public static final class Overlay extends ViewGroup {
        public Overlay(Context c){super(c);}
    }
    private static Class<?> sc() throws Exception {
        return Class.forName("hu.sziklai.zerodeadzone.Entry$State");
    }
    private static Field field(String n) throws Exception {
        Field f=sc().getDeclaredField(n);f.setAccessible(true);return f;
    }
    private static Object call(String n,Class<?>[] types,Object... args) throws Exception {
        Method m=Entry.class.getDeclaredMethod(n,types);m.setAccessible(true);return m.invoke(null,args);
    }
    private static void set(Object s,String n,Object v)throws Exception{field(n).set(s,v);}
    private static ViewGroup setup(boolean shifted) {
        Context c=new Context();
        ViewGroup root = new ViewGroup(c);root.w=1116;root.h=2480;
        NativePageGroup host = new NativePageGroup(c);host.w=1116;host.h=2480;
        NativePage first = new NativePage(c);first.w=1116;first.h=1116;
        first.setOnClickListener(v->{});first.setTranslationX(shifted?-836:0);
        NativePage second = new NativePage(c);second.w=1116;second.h=1116;
        second.setOnClickListener(v->{});second.setTranslationX(0);
        host.addView(first);host.addView(second);root.addView(host);
        Overlay over=new Overlay(c);over.w=1116;over.h=2480;root.addView(over);
        return root;
    }
    private static Object makeState() throws Exception {
        Constructor<?> c=sc().getDeclaredConstructor(); c.setAccessible(true);return c.newInstance();
    }
    private static Object find(View root) throws Exception {
        return call("findLayeredHorizontalPagerAtPoint",
                new Class<?>[]{View.class,float.class,float.class,int.class},
                root,500f,500f,0);
    }
    public static void main(String[] args) throws Exception {
        // An unlearned overlapping pair with no horizontal offset is ambiguous
        // and must not be promoted to a pager by default.
        check(find(setup(false))==null,"ordinary overlapping controls must be excluded before learning");
        ViewGroup root=setup(true);
        Object host=find(root);
        check(host==root.getChildAt(0),"must find native pager beneath a full-screen overlay");
        ViewGroup returnedSamePages=setup(false);
        check(find(returnedSamePages)==returnedSamePages.getChildAt(0),
                "a proven pager must survive a menu return that resets page translations");
        ViewGroup returnedSinglePage=setup(true);
        ViewGroup returnedHost=(ViewGroup)returnedSinglePage.getChildAt(0);
        returnedHost.removeView(returnedHost.getChildAt(0));
        check(find(returnedSinglePage)==returnedHost,
                "a proven pager must survive a menu return that recycles one page");
        ViewGroup returnedUnderOtherOverlay=setup(false);
        ((ViewGroup)returnedUnderOtherOverlay.getChildAt(0)).getChildAt(0).setVisibility(View.INVISIBLE);
        check(find(returnedUnderOtherOverlay)==returnedUnderOtherOverlay.getChildAt(0),
                "one remaining visible page must still be recognized");
        NativePageGroup scrollerReturned=(NativePageGroup)returnedSamePages.getChildAt(0);
        scrollerReturned.reportHorizontalScroll=true;
        check(find(returnedSamePages)==scrollerReturned,
                "recycled pager must win even if its canScrollHorizontally status changes");
        ViewGroup unrelated=setup(false);
        NativePageGroup unrelatedHost=(NativePageGroup)unrelated.getChildAt(0);
        unrelatedHost.removeView(unrelatedHost.getChildAt(1));
        unrelatedHost.removeView(unrelatedHost.getChildAt(0));
        OtherPage other=new OtherPage(new Context());other.w=1116;other.h=1116;
        unrelatedHost.addView(other);
        check(find(unrelated)==null,
                "learned host class must not match unrelated page content");
        Object state=makeState();
        set(state,"normalPagerHost",host);set(state,"normalPagerSlopPx",18f);
        set(state,"layeredPagerPrefix",true);
        set(state,"normalPagerStartScrollX",0);
        set(state,"downRawX",500f);set(state,"downRawY",500f);
        Method before=Entry.class.getDeclaredMethod("handleCustomHorizontalPagerBefore",MotionEvent.class,sc());
        before.setAccessible(true);
        Method after=Entry.class.getDeclaredMethod("updateLayeredPagerAfterDispatch",sc(),MotionEvent.class);
        after.setAccessible(true);
        before.invoke(null,new MotionEvent(MotionEvent.ACTION_MOVE,492f,500f,1,2),state);
        check(((View)host).getScrollX()==8,"pre-slop visual movement from first pixels");
        check(!(Boolean)field("normalNativeStarted").get(state),"native stream must retain touch slop");
        before.invoke(null,new MotionEvent(MotionEvent.ACTION_MOVE,481f,500f,1,3),state);
        check((Boolean)field("normalNativeStarted").get(state),"native gesture begins at original slop");
        check(((View)host).getScrollX()>=18,"prefix retained across native intercept");
        after.invoke(null,state,new MotionEvent(MotionEvent.ACTION_MOVE,400f,500f,1,4));
        check(((View)host).getScrollX()>0&&((View)host).getScrollX()<18,
                "native handoff must fade prefix continuously");
        after.invoke(null,state,new MotionEvent(MotionEvent.ACTION_MOVE,300f,500f,1,5));
        check(((View)host).getScrollX()==0,"prefix must fade to zero on longer drags");
        after.invoke(null,state,new MotionEvent(MotionEvent.ACTION_UP,300f,500f,1,6));
        check(((View)host).getScrollX()==0,"no residual offset after gesture");
        Object tap=makeState();
        set(tap,"normalPagerHost",host);set(tap,"normalPagerSlopPx",18f);
        set(tap,"layeredPagerPrefix",true);set(tap,"downRawX",500f);set(tap,"downRawY",500f);
        before.invoke(null,new MotionEvent(MotionEvent.ACTION_MOVE,495f,500f,7,8),tap);
        check(((View)host).getScrollX()==5,"tap can show a small reversible preview");
        before.invoke(null,new MotionEvent(MotionEvent.ACTION_UP,495f,500f,7,9),tap);
        check(((View)host).getScrollX()==0,"tap must fully restore the native view");
        check(!(Boolean)field("normalNativeStarted").get(tap),"tap never starts native drag");
        System.out.println("PASS: package-independent overlapping pager detection, menu return with reset/removed pages, offset handoff, tap restoration");
    }
}
