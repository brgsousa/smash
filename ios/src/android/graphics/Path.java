package android.graphics;
// As duas formas do míssil são triângulos.
public class Path {
    float x,y,a,b,c,d;
    int lines;
    public void moveTo(float x,float y){this.x=x;this.y=y;lines=0;}
    public void lineTo(float x,float y){if(lines++==0){a=x;b=y;}else{c=x;d=y;}}
    public void close(){}
}
