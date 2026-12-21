package android.graphics;

public class LinearGradient extends java.awt.GradientPaint {
    public LinearGradient(float x,float y,float a,float b,int from,int to,Shader.TileMode mode) {
        super(x,y,new java.awt.Color(from,true),a,b,new java.awt.Color(to,true));
    }
}
