import hu.sziklai.zerodeadzone.Entry;
import java.lang.reflect.*;
import android.view.View;
import android.view.MotionEvent;
import android.content.Context;

public final class NativeLeafEarlyRuntimeTest {
    public static final class Leaf extends View {
        Leaf() { super(new Context()); }
        @Override public boolean canScrollVertically(int d) { return true; }
    }
    public static final class CanvasListener {
        public final View owner;
        public float drawnX, drawnY;
        public int callbacks;
        CanvasListener(View view) { owner=view; }
        // MathView log showed false even when onScroll was invoked. Simulate
        // a listener whose painting model is mutated despite returning false.
        public boolean onScroll(MotionEvent first, MotionEvent second, float dx, float dy) {
            drawnX-=dx;
            drawnY-=dy;
            callbacks++;
            return false;
        }
    }
    public static final class Detector {
        public Object mListener;
        public MotionEvent mCurrentDownEvent;
        public boolean mAlwaysInTapRegion=true;
        public float mLastFocusX,mLastFocusY,mDownFocusX,mDownFocusY;
        public int mTouchSlopSquare=324;
        Detector(CanvasListener l,float x,float y) {
            mListener=l;
            mCurrentDownEvent=new MotionEvent(MotionEvent.ACTION_DOWN,x,y,1000,1000);
            mLastFocusX=mDownFocusX=x;
            mLastFocusY=mDownFocusY=y;
        }
    }
    static void setStatic(String name, Object value) throws Exception {
        Field f=Entry.class.getDeclaredField(name);
        f.setAccessible(true); f.set(null,value);
    }
    static void setState(Object s, String name, Object value) throws Exception {
        Field f=s.getClass().getDeclaredField(name);f.setAccessible(true);f.set(s,value);
    }
    static Object getState(Object s, String name) throws Exception {
        Field f=s.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(s);
    }
    static void eq(float a,float b,String msg) {
        if (Math.abs(a-b)>0.0001f) throw new AssertionError(msg+" actual="+a+" expected="+b);
    }
    static void check(boolean b,String msg) {if(!b)throw new AssertionError(msg);}
    static MotionEvent move(float x,float y) {
        return new MotionEvent(MotionEvent.ACTION_MOVE,x,y,1000,1008);
    }
    static Object newState(Class<?> cls, View owner) throws Exception {
        Constructor<?> ct=cls.getDeclaredConstructor();ct.setAccessible(true);
        Object s=ct.newInstance();
        setState(s,"down",true);
        setState(s,"normalRollbackDirectPrefix",true);
        setState(s,"normalScrollHost",owner);
        return s;
    }
    public static void main(String[] args) throws Exception {
        setStatic("gdListenerField",Detector.class.getDeclaredField("mListener"));
        setStatic("gdCurrentDownField",Detector.class.getDeclaredField("mCurrentDownEvent"));
        setStatic("gdAlwaysInTapRegionField",Detector.class.getDeclaredField("mAlwaysInTapRegion"));
        setStatic("gdLastFocusXField",Detector.class.getDeclaredField("mLastFocusX"));
        setStatic("gdLastFocusYField",Detector.class.getDeclaredField("mLastFocusY"));
        setStatic("gdDownFocusXField",Detector.class.getDeclaredField("mDownFocusX"));
        setStatic("gdDownFocusYField",Detector.class.getDeclaredField("mDownFocusY"));
        setStatic("gdTouchSlopSquareField",Detector.class.getDeclaredField("mTouchSlopSquare"));
        setStatic("gdOnScrollMethod",CanvasListener.class.getMethod("onScroll",MotionEvent.class,MotionEvent.class,float.class,float.class));

        Class<?> st=Class.forName("hu.sziklai.zerodeadzone.Entry$State");
        Method pre=Entry.class.getDeclaredMethod("preScrollOwnedLeafDetector",Object.class,MotionEvent.class,st);
        pre.setAccessible(true);
        Method rollback=Entry.class.getDeclaredMethod("rollbackOwnedLeafTapScroll",st,MotionEvent.class);
        rollback.setAccessible(true);
        Leaf v=new Leaf();CanvasListener l=new CanvasListener(v);
        Detector gd=new Detector(l,500f,800f);
        Object s=newState(st,v);
        float[] preMoves={-0.1875f,-1.0f,-1.5f,-2.4990234f,-7.8115234f,-17.875f};
        for(float y:preMoves) {
            boolean handled=(Boolean)pre.invoke(null,gd,move(500f,800f+y),s);
            check(handled,"pre-scroll not recognized");
            eq(l.drawnY,y,"pre-slop content follows finger");
            eq(gd.mLastFocusY,800f+y,"focus progression when callback returns false");
            check(gd.mAlwaysInTapRegion,"tap tolerance was changed");
            check(v.getScrollY()==0 && v.getTranslationY()==0f,"view got duplicate scroll/translation");
        }
        check(((Integer)getState(s,"normalLeafRoute"))==1,"did not choose native route");
        int count=l.callbacks;
        float crossing=-20.625f;
        check((Boolean)pre.invoke(null,gd,move(500f,800f+crossing),s),"crossing not owned");
        check(l.callbacks==count,"double callback on the crossing frame");
        // Simulate exactly the one native onScroll Android dispatches on crossing.
        l.onScroll(gd.mCurrentDownEvent,move(500f,800f+crossing),
                0f,gd.mLastFocusY-(800f+crossing));
        gd.mLastFocusY=800f+crossing;gd.mAlwaysInTapRegion=false;
        eq(l.drawnY,crossing,"crossing lost or duplicated pixels");
        count=l.callbacks;
        float after=-70.43555f;
        check((Boolean)pre.invoke(null,gd,move(500f,800f+after),s),"post-crossing lost owner");
        check(l.callbacks==count,"synthetic callback continues after native takeover");
        l.onScroll(gd.mCurrentDownEvent,move(500f,800f+after),
                0f,gd.mLastFocusY-(800f+after));
        eq(l.drawnY,after,"post-crossing native scroll amplification");
        check(v.getScrollY()==0 && v.getTranslationY()==0f,"wrong View offset");

        Leaf v2=new Leaf(); CanvasListener l2=new CanvasListener(v2);
        Detector gd2=new Detector(l2,500f,800f);
        Object s2=newState(st,v2);
        for(float y:new float[]{0.125f,1.25f,3.5f,8.25f}) {
            check((Boolean)pre.invoke(null,gd2,move(500f,800f+y),s2),"tap prefix unrecognized");
        }
        eq(l2.drawnY,8.25f,"tap prefix did not appear");
        rollback.invoke(null,s2,new MotionEvent(MotionEvent.ACTION_UP,500f,808.25f,1000,1050));
        eq(l2.drawnY,0f,"native tap rollback failed");
        check(gd2.mAlwaysInTapRegion,"tap tolerance broken");

        // The corresponding listener is mandatory: never hijack an unrelated detector.
        Leaf unrelated=new Leaf();CanvasListener other=new CanvasListener(unrelated);
        check(!(Boolean)pre.invoke(null,new Detector(other,500f,800f),move(500f,790f),s2),
                "unrelated detector was hijacked");
        System.out.println("PASS: native MathView listener exact motion, false returns, slop transition, no double scroll, tap rollback, owner isolation");
    }
}
