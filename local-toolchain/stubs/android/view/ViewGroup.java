package android.view;
public class ViewGroup extends View implements ViewParent {
 public ViewGroup(android.content.Context c){super(c);}
 protected final java.util.List<View> children = new java.util.ArrayList<View>();
 public int getChildCount(){return children.size();}
 public View getChildAt(int i){return children.get(i);}
 public void addView(View v){ if(v!=null){children.add(v);v.parent=this;} }
 public void removeView(View v){if(children.remove(v)){v.parent=null;}}
 public static class LayoutParams { public LayoutParams(int w,int h){} }
}
