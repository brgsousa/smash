package android.graphics;

/** Adaptador para Core Graphics. Coordenadas em pontos lógicos do jogo. */
    /*-[
    #import <UIKit/UIKit.h>
    static UIColor *smashRGBA(jint c) {
        return [UIColor colorWithRed:((c>>16)&255)/255.0 green:((c>>8)&255)/255.0
            blue:(c&255)/255.0 alpha:((c>>24)&255)/255.0];
    }
    ]-*/

public class Canvas {

    private int depth=1;
    public void save(){depth++;push();}
    public void restore(){if(depth>1){depth--;pop();}}
    public void restoreToCount(int n){while(depth>n)restore();}
    private native void push() /*-[ CGContextSaveGState(UIGraphicsGetCurrentContext()); ]-*/;
    private native void pop() /*-[ CGContextRestoreGState(UIGraphicsGetCurrentContext()); ]-*/;
    public native void translate(float x,float y) /*-[ CGContextTranslateCTM(UIGraphicsGetCurrentContext(),x,y); ]-*/;
    public native void scale(float x,float y) /*-[ CGContextScaleCTM(UIGraphicsGetCurrentContext(),x,y); ]-*/;
    public native void rotate(float degrees) /*-[ CGContextRotateCTM(UIGraphicsGetCurrentContext(),degrees*M_PI/180); ]-*/;
    public void rotate(float deg,float x,float y){translate(x,y);rotate(deg);translate(-x,-y);}
    public native void drawColor(int argb) /*-[
        [smashRGBA(argb) setFill]; UIRectFill(CGContextGetClipBoundingBox(UIGraphicsGetCurrentContext()));
    ]-*/;
    static native float measure(String text,float size) /*-[
        return [text sizeWithAttributes:@{NSFontAttributeName:[UIFont boldSystemFontOfSize:size]}].width;
    ]-*/;
    public void drawText(String text,float x,float y,Paint p){
        if(p.align!=Paint.Align.LEFT)x-=measure(text,p.size)*(p.align==Paint.Align.CENTER?.5f:1f);
        label(text,x,y,p.size,p.gradient==null?p.color:p.gradient.start);
    }
    private native void label(String text,float x,float y,float size,int argb) /*-[
        UIFont *font=[UIFont boldSystemFontOfSize:size];
        [text drawAtPoint:CGPointMake(x,y-font.ascender) withAttributes:@{
            NSFontAttributeName:font, NSForegroundColorAttributeName:smashRGBA(argb)}];
    ]-*/;
    public void drawBitmap(Bitmap bmp,Object src,RectF r,Paint p){
        image(bmp.name,r.x,r.y,r.r-r.x,r.b-r.y,(p.color>>>24)/255f,p.filter!=null);
    }
    private native void image(String asset,float x,float y,float w,float h,float alpha,boolean wreck) /*-[
        UIImage *img=[UIImage imageNamed:asset];
        CGRect box=CGRectMake(x,y,w,h);
        [img drawInRect:box blendMode:kCGBlendModeNormal alpha:alpha];
        if(wreck) [[img imageWithTintColor:UIColor.blackColor] drawInRect:box blendMode:kCGBlendModeNormal alpha:alpha*.58];
    ]-*/;
    public void drawRect(float x,float y,float r,float b,Paint p){drawRoundRect(x,y,r,b,0,0,p);}
    public void drawRoundRect(RectF r,float rx,float ry,Paint p){drawRoundRect(r.x,r.y,r.r,r.b,rx,ry,p);}
    public void drawRoundRect(float x,float y,float r,float b,float rx,float ry,Paint p){
        box(x,y,r-x,b-y,rx,p.gradient==null?p.color:p.gradient.start,p.style==Paint.Style.FILL?0:p.width);
    }
    public void drawOval(RectF r,Paint p){drawRoundRect(r,-1,-1,p);}
    public void drawCircle(float x,float y,float radius,Paint p){
        drawRoundRect(x-radius,y-radius,x+radius,y+radius,-1,-1,p);
    }
    private native void box(float x,float y,float w,float h,float radius,int argb,float stroke) /*-[
        CGRect rect=CGRectMake(x,y,w,h);
        UIBezierPath *path=radius<0?[UIBezierPath bezierPathWithOvalInRect:rect]:
            [UIBezierPath bezierPathWithRoundedRect:rect cornerRadius:radius];
        [smashRGBA(argb) set];
        if(stroke>0){path.lineWidth=stroke;[path stroke];}else [path fill];
    ]-*/;
    public void drawArc(RectF r,float start,float sweep,boolean center,Paint p){
        drawArc(r.x,r.y,r.r,r.b,start,sweep,center,p);
    }
    public void drawArc(float x,float y,float a,float b,float start,float sweep,boolean center,Paint p){
        arc((x+a)/2,(y+b)/2,(a-x)/2,start,sweep,p.color,p.width);
    }
    private native void arc(float x,float y,float radius,float start,float sweep,int argb,float width) /*-[
        UIBezierPath *path=[UIBezierPath bezierPathWithArcCenter:CGPointMake(x,y) radius:radius
            startAngle:start*M_PI/180 endAngle:(start+sweep)*M_PI/180 clockwise:sweep>=0];
        [smashRGBA(argb) setStroke];path.lineWidth=width;[path stroke];
    ]-*/;
    public void drawLine(float x,float y,float a,float b,Paint p){
        beginPath(x,y);
        addPoint(a,b);
        paintPath(p.color,p.width,false);
    }

    public void drawPath(Path path,Paint p){
        if(path.size < 4) return;
        beginPath(path.points[0],path.points[1]);
        for(int i=2;i<path.size;i+=2) addPoint(path.points[i],path.points[i+1]);
        paintPath(p.color,p.style==Paint.Style.STROKE?p.width:0,path.closed);
    }

    private native void beginPath(float x,float y) /*-[
        CGContextRef ctx=UIGraphicsGetCurrentContext();
        CGContextBeginPath(ctx);
        CGContextMoveToPoint(ctx,x,y);
    ]-*/;
    private native void addPoint(float x,float y) /*-[
        CGContextAddLineToPoint(UIGraphicsGetCurrentContext(),x,y);
    ]-*/;
    private native void paintPath(int argb,float width,boolean closed) /*-[
        CGContextRef ctx=UIGraphicsGetCurrentContext();
        if(closed) CGContextClosePath(ctx);
        [smashRGBA(argb) set];
        if(width>0){
            CGContextSetLineWidth(ctx,width);
            CGContextSetLineJoin(ctx,kCGLineJoinRound);
            CGContextStrokePath(ctx);
        }else CGContextFillPath(ctx);
    ]-*/;
}
