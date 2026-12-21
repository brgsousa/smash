package android.graphics;


public class Paint {
    public enum Style { FILL, STROKE }
    public enum Align { LEFT, CENTER, RIGHT }
    public static final int ANTI_ALIAS_FLAG = 1;
    int color = 0xff000000;
    float width = 1;
    Style style = Style.FILL;
    Align align = Align.LEFT;
    float size = 12;
    LinearGradient gradient;
    LightingColorFilter filter;
    public Paint(int flags) {}
    public void setColor(int c) { color = c; }
    public void setAlpha(int a) { color = (color & 0xffffff) | (Math.max(0, Math.min(255,a)) << 24); }
    public void setStyle(Style s) { style = s; }
    public void setStrokeWidth(float w) { width = w; }
    public void setShader(LinearGradient g) { gradient = g; }
    public void setColorFilter(LightingColorFilter f) { filter = f; }
    public void setTextAlign(Align a) { align = a; }
    public void setTypeface(int f) { }
    public void setTextSize(float size) { this.size = size; }
    public float measureText(String text) { return Canvas.measure(text,size); }
}
