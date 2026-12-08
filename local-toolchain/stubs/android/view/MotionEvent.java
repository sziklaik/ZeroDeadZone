package android.view; public class MotionEvent {
 public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
 public int action,source=4098,count=1;public float x,y,rawX,rawY;public long down,time;public float[] histX=new float[0],histY=new float[0];public PointerCoords pc;
 public MotionEvent(int a,float x,float y,long d,long t){action=a;this.x=rawX=x;this.y=rawY=y;down=d;time=t;}
 public int getActionMasked(){return action;} public int getSource(){return source;} public int getPointerCount(){return count;}
 public float getX(){return x;} public float getY(){return y;} public float getX(int i){return x;} public float getY(int i){return y;} public float getRawX(){return rawX;} public float getRawY(){return rawY;}
 public long getEventTime(){return time;} public long getDownTime(){return down;} public int getHistorySize(){return histX.length;} public float getHistoricalX(int i){return histX[i];} public float getHistoricalY(int i){return histY[i];} public void recycle(){} public void setSource(int s){source=s;}
 public static MotionEvent obtain(long d,long t,int a,int count,PointerProperties[] pp,PointerCoords[] pc,int meta,int button,float xp,float yp,int device,int edge,int src,int flags){MotionEvent e=new MotionEvent(a,pc[0].x,pc[0].y,d,t);e.source=src;e.pc=pc[0];return e;} public static MotionEvent obtain(long d,long t,int a,float x,float y,int meta){return new MotionEvent(a,x,y,d,t);} public static MotionEvent obtain(MotionEvent src){MotionEvent e=new MotionEvent(src.action,src.x,src.y,src.down,src.time);e.source=src.source;e.count=src.count;e.rawX=src.rawX;e.rawY=src.rawY;return e;} public void setAction(int a){action=a;} public void offsetLocation(float dx,float dy){x+=dx;y+=dy;rawX+=dx;rawY+=dy;}
 public void transform(android.graphics.Matrix m){}
 public static class PointerProperties {public int id,toolType;}
 public static class PointerCoords {public float x,y; public java.util.HashMap<Integer,Float> axes=new java.util.HashMap<Integer,Float>();public void setAxisValue(int i,float f){axes.put(i,f);} }
}