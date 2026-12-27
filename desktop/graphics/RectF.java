package android.graphics;

public class RectF extends java.awt.geom.Rectangle2D.Float {
    public RectF() {}
    public RectF(float x,float y,float a,float b) { set(x,y,a,b); }
    public void set(float x,float y,float a,float b) { setRect(x,y,a-x,b-y); }
    public float centerX(){ return x+width*.5f; }
    public float centerY(){ return y+height*.5f; }
}
