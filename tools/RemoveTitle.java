import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import javax.imageio.ImageIO;

/**
 * Removes the handwritten "Down the Rabbit-Hole / July 20" title from the chapter card dayyk0720 (decoded to PNG)
 * for the repository artwork. Within the two title boxes, pixels much darker than their neighbourhood are the pen
 * strokes; they are widened a little and filled inward from the surrounding colours, then smoothed.
 *
 *   java RemoveTitle.java <dayyk0720.png> <out.png>
 */
public class RemoveTitle {
    static final int[][] BOXES = {{472, 450, 848, 492}, {588, 495, 708, 542}};   // x0, y0, x1, y1 (1280x960 source)

    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File(a[0]));
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        boolean[] mask = new boolean[w * h];
        for (int[] b : BOXES) for (int y = b[1]; y < b[3]; y++) for (int x = b[0]; x < b[2]; x++) {
            int[] around = new int[81];
            int n = 0;
            for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) around[n++] = lum(px[(y + dy) * w + x + dx]);
            Arrays.sort(around);
            if (lum(px[y * w + x]) < around[54] - 28) mask[y * w + x] = true;   // darker than the local light level
        }
        for (int grow = 0; grow < 2; grow++) {                                 // catch the strokes' soft edges
            boolean[] m2 = mask.clone();
            for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++)
                if (mask[y * w + x]) { m2[y * w + x - 1] = m2[y * w + x + 1] = m2[(y - 1) * w + x] = m2[(y + 1) * w + x] = true; }
            mask = m2;
        }
        boolean[] hole = mask.clone();
        boolean left = true;                                                    // fill from the outside in
        while (left) {
            left = false;
            int[] next = px.clone();
            boolean[] still = hole.clone();
            for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
                int i = y * w + x;
                if (!hole[i]) continue;
                int r = 0, g = 0, bl = 0, c = 0;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int j = i + dy * w + dx;
                    if (j == i || hole[j]) continue;
                    r += (px[j] >> 16) & 255; g += (px[j] >> 8) & 255; bl += px[j] & 255; c++;
                }
                if (c >= 2) { next[i] = 0xFF000000 | (r / c) << 16 | (g / c) << 8 | (bl / c); still[i] = false; }
                else left = true;
            }
            px = next;
            hole = still;
        }
        for (int pass = 0; pass < 6; pass++) {                                  // soften the filled patches
            int[] next = px.clone();
            for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
                int i = y * w + x;
                if (!mask[i]) continue;
                int r = 0, g = 0, bl = 0;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int j = i + dy * w + dx;
                    r += (px[j] >> 16) & 255; g += (px[j] >> 8) & 255; bl += px[j] & 255;
                }
                next[i] = 0xFF000000 | (r / 9) << 16 | (g / 9) << 8 | (bl / 9);
            }
            px = next;
        }
        img.setRGB(0, 0, w, h, px, 0, w);
        ImageIO.write(img, "png", new File(a[1]));
    }

    static int lum(int c) {
        return (299 * ((c >> 16) & 255) + 587 * ((c >> 8) & 255) + 114 * (c & 255)) / 1000;
    }
}
