package android.graphics;
public class RectF {
    float x,y,r,b;
    public RectF(){}
    public RectF(float x,float y,float r,float b){set(x,y,r,b);}
    public void set(float x,float y,float r,float b){this.x=x;this.y=y;this.r=r;this.b=b;}
    public boolean contains(float a,float c){return a>=x && a<r && c>=y && c<b;}
    public float centerX(){return (x+r)*.5f;}
    public float centerY(){return (y+b)*.5f;}
}
