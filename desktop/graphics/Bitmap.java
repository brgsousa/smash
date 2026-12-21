package android.graphics;

import java.awt.image.*;

public class Bitmap {
    private final BufferedImage image;
    private BufferedImage wreck;
    public Bitmap(BufferedImage src) {
        image = new BufferedImage(src.getWidth(),src.getHeight(),BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        g.drawImage(src,0,0,null);
        g.dispose();
    }
    BufferedImage pixels(LightingColorFilter filter) {
        if (filter == null) return image;
        if (wreck == null) {
            float f = (filter.multiply() & 255)/255f;
            wreck = new RescaleOp(new float[]{f,f,f,1},new float[4],null).filter(image,null);
        }
        return wreck;
    }
}
