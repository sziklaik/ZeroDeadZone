// Matches the obfuscated classname observed in Opera's real trace.
public class ia5 extends android.view.ViewGroup {
    public int scrollCalls;
    public int wheelCalls; public boolean wheelAccepted=true; public float wheelVertical, wheelHorizontal;
    public ia5(android.content.Context context) { super(context); }
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) { wheelCalls++; if (e.pc!=null) { Float v=e.pc.axes.get(Integer.valueOf(9)); Float h=e.pc.axes.get(Integer.valueOf(10)); wheelVertical=v==null?0f:v.floatValue(); wheelHorizontal=h==null?0f:h.floatValue(); } return wheelAccepted; }
    @Override public void scrollBy(int x,int y) { scrollCalls++; super.scrollBy(x,y); }
    @Override public void scrollTo(int x,int y) { super.scrollTo(x,y); }
    @Override public boolean performLongClick() { return true; }
    public int computeVerticalScrollOffset() { return 0; }
    public int computeVerticalScrollRange() { return 5000; }
    @Override public boolean canScrollVertically(int direction) { return true; }
    @Override public boolean canScrollHorizontally(int direction) { return true; }
}
