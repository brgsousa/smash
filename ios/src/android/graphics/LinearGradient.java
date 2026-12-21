package android.graphics;
public class LinearGradient {
    final int start,end;
    public LinearGradient(float x,float y,float a,float b,int from,int to,Shader.TileMode mode){
        start=from;end=to;
    }
}
