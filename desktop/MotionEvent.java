package android.view;

/** Apenas o clique primário passa pelo teste de botões da interface. */
public record MotionEvent(float x,float y,int action,int pointerId) {
    public MotionEvent(float x,float y) { this(x,y,ACTION_DOWN,0); }
    public static final int ACTION_DOWN=0, ACTION_UP=1, ACTION_MOVE=2, ACTION_CANCEL=3,
        ACTION_POINTER_DOWN=5, ACTION_POINTER_UP=6;
    public int getActionMasked() { return action; }
    public int getActionIndex() { return 0; }
    public int getPointerId(int i) { return pointerId; }
    public int getPointerCount() { return 1; }
    public float getX(int i) { return x; }
    public float getY(int i) { return y; }
}
