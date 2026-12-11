import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Repository artwork, toned in the loading bar's purple -> blue: the game's "Down the Rabbit-Hole / July 20" chapter card (dayyk0720 in data02940.arc,
 * decoded to PNG with tools/cbg.py, its handwritten title removed with tools/RemoveTitle.java) behind the RABBITHOLE wordmark layers from tools/make_graphics.py.
 *
 *   java RepoArt.java <dayyk0720-clean.png> <layer dir> <docs dir>
 */
public class RepoArt {
    public static void main(String[] a) throws Exception {
        BufferedImage cg = ImageIO.read(new File(a[0]));
        compose(cg, new File(a[1], "wordmark-banner.png"), 1500, 480, 360, 0.10f, new File(a[2], "banner.png"));
        compose(cg, new File(a[1], "wordmark-social-preview.png"), 1280, 640, 400, 0.10f, new File(a[2], "social-preview.png"));
    }

    /** The loading bar's look (as BannerView): brightness mapped black -> tint -> white, tint purple -> blue left to right. */
    static void gradientTone(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        for (int x = 0; x < w; x++) {
            double f = x / (double) (w - 1);
            double tr = 0xA4 + (0x0A - 0xA4) * f, tg = 0x5C + (0x86 - 0x5C) * f, tb = 0xB4 + (0xD0 - 0xB4) * f;
            for (int y = 0; y < h; y++) {
                int c = img.getRGB(x, y);
                double l = (0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255)) / 255;
                double r, g, b;
                if (l < 0.5) { double k = l * 2; r = tr * k; g = tg * k; b = tb * k; }
                else { double k = (l - 0.5) * 2; r = tr + (255 - tr) * k; g = tg + (255 - tg) * k; b = tb + (255 - tb) * k; }
                img.setRGB(x, y, (int) r << 16 | (int) g << 8 | (int) b);
            }
        }
    }

    /** Scale the CG to the full width, centre the crop on source row centreY, darken the bottom for the wordmark. */
    static void compose(BufferedImage cg, File layer, int w, int h, int centreY, float veil, File out) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        double k = (double) w / cg.getWidth();
        int sh = (int) Math.round(cg.getHeight() * k);
        int y = (int) Math.round(h / 2.0 - centreY * k);
        y = Math.max(h - sh, Math.min(0, y));
        g.drawImage(cg, 0, y, w, sh, null);
        gradientTone(img);
        if (veil > 0) {                                   // a light white wash over the picture (not the wordmark)
            g.setColor(new Color(1f, 1f, 1f, veil));
            g.fillRect(0, 0, w, h);
        }
        g.setPaint(new GradientPaint(0, h * 0.45f, new Color(0, 0, 0, 0), 0, h, new Color(0, 0, 0, 225)));
        g.fillRect(0, 0, w, h);
        g.drawImage(ImageIO.read(layer), 0, 0, null);
        g.dispose();
        ImageIO.write(img, "png", out);
    }
}
