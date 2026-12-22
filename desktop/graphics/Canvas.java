package android.graphics;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;

/** Subconjunto de Canvas usado pelo jogo. Ângulos positivos giram no sentido horário. */
public class Canvas {
    private final Graphics2D g;
    private final ArrayDeque<AffineTransform> stack = new ArrayDeque<>();
    public Canvas(Graphics2D graphics) {
        g = graphics;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    }
    public void save() { stack.push(g.getTransform()); }
    public void restore() { g.setTransform(stack.pop()); }
    public void restoreToCount(int n) { while (stack.size() >= n) restore(); }
    public void translate(float x,float y) { g.translate(x,y); }
    public void scale(float x,float y) { g.scale(x,y); }
    public void rotate(float degrees) { g.rotate(Math.toRadians(degrees)); }
    public void rotate(float degrees,float x,float y) { g.rotate(Math.toRadians(degrees),x,y); }
    private void color(Paint p) {
        g.setPaint(p.gradient == null ? new java.awt.Color(p.color,true) : p.gradient);
    }
    private void shape(Shape s, Paint p) {
        color(p);
        if (p.style == Paint.Style.FILL) g.fill(s);
        else {
            g.setStroke(new BasicStroke(p.width,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER));
            g.draw(s);
        }
    }
    public void drawColor(int color) {
        g.setColor(new java.awt.Color(color,true));
        Rectangle clip = g.getClipBounds();
        g.fillRect(clip.x,clip.y,clip.width,clip.height);
    }
    public void drawText(String text,float x,float y,Paint p) {
        color(p);
        g.setFont(p.font);
        if (p.align != Paint.Align.LEFT) x -= p.measureText(text)*(p.align == Paint.Align.RIGHT ? 1 : .5f);
        g.drawString(text,x,y);
    }
    public void drawBitmap(Bitmap b,Object src,RectF r,Paint p) {
        var img = b.pixels(p.filter);
        int alpha = p.color >>> 24;
        if (alpha == 0) return;
        if (alpha == 255) {
            drawImage(b,img,r);
            return;
        }
        var old = g.getComposite();
        g.setComposite(AlphaComposite.SrcOver.derive(alpha/255f));
        try { drawImage(b,img,r); } finally { g.setComposite(old); }
    }
    private void drawImage(Bitmap b,BufferedImage img,RectF r) {
        if (img.getTransparency() == Transparency.OPAQUE) {
            // A trepidação só desloca a cópia em pixels físicos. Não refaz o piso.
            var t = g.getTransform();
            if (t.getShearX() == 0 && t.getShearY() == 0 && t.getScaleX() > 0 && t.getScaleY() > 0) {
                int w = (int)Math.round(r.width*t.getScaleX());
                int h = (int)Math.round(r.height*t.getScaleY());
                if (w <= 0 || h <= 0) return;
                int x = (int)Math.round(t.getTranslateX()+r.x*t.getScaleX());
                int y = (int)Math.round(t.getTranslateY()+r.y*t.getScaleY());
                var bg = b.background(w,h);
                g.setTransform(new AffineTransform());
                try { g.drawImage(bg,x,y,null); } finally { g.setTransform(t); }
                return;
            }
        }
        var tx = AffineTransform.getTranslateInstance(r.x,r.y);
        tx.scale(r.width/img.getWidth(),r.height/img.getHeight());
        g.drawImage(img,tx,null);
    }
    public void drawCircle(float x,float y,float r,Paint p) {
        shape(new Ellipse2D.Float(x-r,y-r,2*r,2*r),p);
    }
    public void drawOval(RectF r,Paint p) { shape(new Ellipse2D.Float(r.x,r.y,r.width,r.height),p); }
    public void drawLine(float x,float y,float a,float b,Paint p) {
        color(p);
        g.setStroke(new BasicStroke(p.width,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER));
        g.draw(new Line2D.Float(x,y,a,b));
    }
    public void drawPath(Path path,Paint p) { shape(path,p); }
    public void drawRect(float x,float y,float a,float b,Paint p) { shape(new RectF(x,y,a,b),p); }
    public void drawRoundRect(RectF r,float rx,float ry,Paint p) {
        shape(new RoundRectangle2D.Float(r.x,r.y,r.width,r.height,rx*2,ry*2),p);
    }
    public void drawRoundRect(float x,float y,float a,float b,float rx,float ry,Paint p) {
        drawRoundRect(new RectF(x,y,a,b),rx,ry,p);
    }
    public void drawArc(RectF r,float start,float sweep,boolean center,Paint p) {
        shape(new Arc2D.Float(r.x,r.y,r.width,r.height,-start,-sweep,center ? Arc2D.PIE : Arc2D.OPEN),p);
    }
    public void drawArc(float x,float y,float a,float b,float start,float sweep,boolean center,Paint p) {
        drawArc(new RectF(x,y,a,b),start,sweep,center,p);
    }
}
