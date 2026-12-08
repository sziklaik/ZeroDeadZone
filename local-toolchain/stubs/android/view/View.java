package android.view;
public class View {
 public static final int VISIBLE=0, INVISIBLE=4, GONE=8; public int visibility=VISIBLE;
 public android.content.Context context; public ViewParent parent; public int sx,sy,left,top,w=1000,h=1000,id; public float z,tx,ty;
 public OnClickListener click; public OnLongClickListener longClick;
 public View(android.content.Context c){context=c;}
 public android.content.Context getContext(){return context;} public ViewParent getParent(){return parent;}
 public int getVisibility(){return visibility;} public void setVisibility(int v){visibility=v;} public android.view.animation.Animation getAnimation(){return null;} public int getWidth(){return w;} public int getHeight(){return h;}
 public int getLeft(){return left;} public int getTop(){return top;} public float getZ(){return z;} public float getTranslationX(){return tx;} public float getTranslationY(){return ty;} public void setTranslationX(float v){tx=v;} public void setTranslationY(float v){ty=v;}
 public int getScrollX(){return sx;} public int getScrollY(){return sy;} public void scrollBy(int x,int y){scrollTo(sx+x,sy+y);} public void scrollTo(int x,int y){sx=x;sy=y;}
 public boolean canScrollHorizontally(int d){return false;} public boolean canScrollVertically(int d){return false;}
 public boolean isClickable(){return click!=null;} public boolean isLongClickable(){return longClick!=null;} public boolean isEnabled(){return true;} public boolean isPressed(){return false;} public boolean performClick(){if(click!=null){click.onClick(this);return true;}return false;}
 public boolean isAttachedToWindow(){return true;}
 public void getLocationOnScreen(int[] a){a[0]=left;a[1]=top;if(parent instanceof View){View p=(View)parent;int[] b=new int[2];p.getLocationOnScreen(b);a[0]+=b[0]-p.sx;a[1]+=b[1]-p.sy;}}
 public android.graphics.Matrix getMatrix(){return new android.graphics.Matrix();}
 public boolean dispatchGenericMotionEvent(MotionEvent e){return false;}
 public boolean onTouchEvent(MotionEvent e){return true;} public boolean dispatchTouchEvent(MotionEvent e){return true;} public boolean performLongClick(){return false;} public boolean performLongClick(float x,float y){return performLongClick();} public boolean postDelayed(Runnable r,long d){return true;} public boolean removeCallbacks(Runnable r){return true;}
 public final boolean dispatchPointerEvent(MotionEvent e){return dispatchTouchEvent(e);}
 public void setPadding(int a,int b,int c,int d){} public void setId(int i){id=i;} public int getId(){return id;}
 public void setOnClickListener(OnClickListener l){click=l;} public void setOnLongClickListener(OnLongClickListener l){longClick=l;}
 public interface OnClickListener{void onClick(View v);} public interface OnLongClickListener{boolean onLongClick(View v);}
}