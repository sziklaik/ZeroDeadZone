import android.app.Activity;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AbsListView;
import hu.sziklai.zerodeadzone.Entry;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Semantics/allocations regression checks for v1.2 hot-path optimizations. */
public final class PerformanceHotPathTest {
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }
    private static Class<?> stateClass() throws Exception {
        return Class.forName("hu.sziklai.zerodeadzone.Entry$State");
    }
    private static Object state() throws Exception {
        Constructor<?> c = stateClass().getDeclaredConstructor();
        c.setAccessible(true);
        return c.newInstance();
    }
    private static Field field(Class<?> owner, String n) throws Exception {
        Field f=owner.getDeclaredField(n); f.setAccessible(true); return f;
    }
    private static Object call(String name, Class<?>[] types, Object... args) throws Exception {
        Method m=Entry.class.getDeclaredMethod(name, types);
        m.setAccessible(true);return m.invoke(null, args);
    }
    public static final class EditorView extends View {
        public boolean active;
        public EditorView(Context c) {super(c);}
        public boolean onCheckIsTextEditor() {return active;}
    }
    public static final class WheelView extends View {
        int count, source, toolType;
        float x, y;
        public WheelView(Context c) {super(c);}
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
            count++;source=e.getSource();toolType=e.getToolType(0);
            x=e.pc.axes.get(10); y=e.pc.axes.get(9);return true;
        }
    }
    public static final class ListView extends AbsListView {
        int pixels, count, direct;
        public ListView(Context c) {super(c);}
        @Override public void scrollListBy(int dy) {pixels+=dy;count++;}
        @Override public void scrollBy(int x,int y) {direct++;}
    }
    private static void editorCache() throws Exception {
        Object s=state();
        EditorView content=new EditorView(new Context());
        field(stateClass(),"browserContent").set(s,content);
        Class<?>[] args={stateClass()};
        check(!(Boolean)call("isBrowserTextEditor",args,s),"initial noneditable state");
        Object method=field(stateClass(),"browserTextEditorMethod").get(s);
        check(method!=null,"editor method must be cached");
        content.active=true;
        check((Boolean)call("isBrowserTextEditor",args,s),"editor state must remain live");
        check(field(stateClass(),"browserTextEditorMethod").get(s)==method,
                "lookup repeated on same gesture");
        call("resetForDown",args,s);
        check(field(stateClass(),"browserTextEditorMethod").get(s)==null,
                "editor lookup must reset on next DOWN");
        System.out.println("PASS: editable state dynamically reevaluated, Method cached and reset");
    }
    private static void wheelReuse() throws Exception {
        Activity a=new Activity(); WheelView host=new WheelView(new Context());
        MotionEvent touch=new MotionEvent(MotionEvent.ACTION_MOVE,155f,208f,1L,2L);
        Class<?>[] sig={Activity.class,View.class,MotionEvent.class,float.class,float.class,boolean.class};
        check((Boolean)call("sendWheelPreScroll",sig,a,host,touch,8f,10f,true),"first wheel");
        check(host.count==1 && host.x>0 && host.y>0 && host.toolType==1 && host.source==8194,
                "v1.2 finger-derived horizontal browser wheel");
        Field scratch=field(Entry.class,"WHEEL_SCRATCH");
        ThreadLocal<?> tls=(ThreadLocal<?>)scratch.get(null);
        Object original=tls.get();
        check(original!=null,"wheel scratch initialized");
        check((Boolean)call("sendWheelPreScroll",sig,a,host,touch,0f,12f,true),"second wheel");
        check(host.count==2 && host.x==0f && host.y>0 && host.toolType==3,
                "v1.2 pure vertical mouse-tool wheel");
        check(tls.get()==original,"wheel descriptor reallocated between MOVEs");
        int[] first=(int[])call("screenLocationBuffer",new Class<?>[0]);
        int[] second=(int[])call("screenLocationBuffer",new Class<?>[0]);
        check(first==second,"new screen coordinate array per event");
        System.out.println("PASS: wheel direction/source, reused pointer descriptors and coordinate array");
    }
    private static void listDirect() throws Exception {
        ListView list=new ListView(new Context());
        Object result=call("scrollStandardHostBy",new Class<?>[]{View.class,int.class,int.class},
                list,23,11);
        check((Boolean)result&&list.count==1&&list.pixels==11&&list.direct==0,
                "AbsListView must use public pixel-scrolling API");
        System.out.println("PASS: AbsListView direct scrollListBy without reflected method");
    }
    public static void main(String[] args) throws Exception {
        editorCache(); wheelReuse(); listDirect();
        System.out.println("PASS: performance hot-path regression tests");
    }
}
