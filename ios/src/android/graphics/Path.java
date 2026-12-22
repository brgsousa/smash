package android.graphics;

import java.util.Arrays;

/** Uma sequência de segmentos, aberta para raios ou fechada para polígonos. */
public class Path {
    float[] points = new float[8];
    int size;
    boolean closed;

    public void moveTo(float x, float y) {
        size = 0;
        closed = false;
        lineTo(x, y);
    }

    public void lineTo(float x, float y) {
        if (size == points.length) points = Arrays.copyOf(points, size * 2);
        points[size++] = x;
        points[size++] = y;
    }

    public void close() { closed = true; }
}
