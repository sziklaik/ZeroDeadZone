package android.view;
public class VelocityTracker {
 public static VelocityTracker obtain(){return new VelocityTracker();}
 public void addMovement(MotionEvent e){}
 public void computeCurrentVelocity(int units){}
 public void computeCurrentVelocity(int units,float maxVelocity){}
 public float getXVelocity(){return 0f;}
 public float getYVelocity(){return 0f;}
 public float getXVelocity(int id){return 0f;}
 public float getYVelocity(int id){return 0f;}
 public void clear(){}
 public void recycle(){}
}
