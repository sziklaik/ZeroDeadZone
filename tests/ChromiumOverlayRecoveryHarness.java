import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import hu.sziklai.zerodeadzone.Entry;
import java.lang.reflect.*;
import org.chromium.chrome.browser.gesturenav.NavigationBubble;

/** Desktop simulation of Kiwi 139's documented View hierarchy / cleanup. */
public final class ChromiumOverlayRecoveryHarness {
    public static final class FakeContentView extends FrameLayout {
        public FakeContentView(Context c){super(c);}
        @Override public void scrollBy(int x,int y){}
        @Override public void scrollTo(int x,int y){}
        @Override public boolean performLongClick(){return true;}
        public int computeVerticalScrollOffset(){return 0;}
        public int computeVerticalScrollRange(){return 5000;}
    }
    public static final class NavOwner extends FrameLayout {
        public NavOwner(Context c){super(c);setVisibility(View.GONE);}
        @Override public void addView(View v){super.addView(v);setVisibility(View.VISIBLE);}
        @Override public void removeView(View v){super.removeView(v);if(getChildCount()==0)setVisibility(View.GONE);}
    }
    public static final class NavView extends ViewGroup {
        public NavView(Context c){super(c);}
    }
    public static class Case {
        final Context c = new Context();
        final ViewGroup root = new ViewGroup(c);
        final FakeContentView content = new FakeContentView(c);
        final NavOwner owner = new NavOwner(c);
        final NavView nav = new NavView(c);
        final NavigationBubble bubble = new NavigationBubble(c);
        Case(){
            root.addView(content);root.addView(owner);nav.addView(bubble);
            bubble.setVisibility(View.GONE);owner.addView(nav);
        }
    }
    private static final Method recover;
    static {
        try {
            recover = Entry.class.getDeclaredMethod("recoverStaleChromiumNavigationBubble",View.class,View.class,MotionEvent.class,long.class);
            recover.setAccessible(true);
        }catch(Exception e){throw new RuntimeException(e);}
    }
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    static View invoke(Case o,long eventTime,long lastEnd)throws Exception {
        MotionEvent down=new MotionEvent(MotionEvent.ACTION_DOWN,120f,220f,eventTime,eventTime);
        return (View)recover.invoke(null,o.root,o.nav,down,lastEnd);
    }
    public static void main(String[] args)throws Exception {
        Case a=new Case();
        check(invoke(a,1700L,1100L)==a.content,"stale navigation overlay returns real Chromium view");
        check(a.owner.getVisibility()==View.GONE,"owner hidden by stock child removal");
        check(a.nav.getParent()==null,"overlay detached by stock removeView");
        Case b=new Case();
        check(invoke(b,1400L,1100L)==b.nav,"allow animation grace before cleanup");
        check(b.nav.getParent()==b.owner,"do not remove a fresh navigation overlay");
        Case c=new Case();c.content.setVisibility(View.GONE);
        check(invoke(c,1700L,1100L)==c.nav,"reject cleanup without underlying web ContentView");
        check(c.nav.getParent()==c.owner,"restore parent visibility on rejected cleanup");
        Case d=new Case();d.nav.removeView(d.bubble);
        check(invoke(d,1700L,1100L)==d.nav,"reject unrelated overlay without NavigationBubble");
        Case e=new Case();
        check(invoke(e,1050L,1100L)==e.nav,"negative touch timestamps are never treated as stale");
        Case f=new Case();
        check(invoke(f,1450L,1100L)==f.content,"recover at exact minimum age");
        System.out.println("PASS: stale Kiwi navigation overlay cleanup + safeguards (6 cases)");
    }
}
