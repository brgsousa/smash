package android.graphics;

import java.awt.RenderingHints;
import java.awt.image.*;

public class Bitmap {
    private final BufferedImage image;
    private BufferedImage wreck, scaled;
    public Bitmap(BufferedImage src) {
        int type = src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB_PRE : BufferedImage.TYPE_INT_RGB;
        image = new BufferedImage(src.getWidth(),src.getHeight(),type);
        var g = image.createGraphics();
        g.drawImage(src,0,0,null);
        g.dispose();
    }
    // Só o menu e o piso são opacos. Guarde uma única resolução por fundo.
    BufferedImage background(int w, int h) {
        if (image.getWidth() == w && image.getHeight() == h) return image;
        if (scaled == null || scaled.getWidth() != w || scaled.getHeight() != h) {
            scaled = new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            var g = scaled.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image,0,0,w,h,null);
            } finally { g.dispose(); }
        }
        return scaled;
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
