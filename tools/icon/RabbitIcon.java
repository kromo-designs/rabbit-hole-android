import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Draws the Rabbithole app icon: the round white outline of a rabbit on black, a square Japanese-style
 * eyepatch (gauze 眼帯 with an ear loop) over its right eye, a round left eye and an X for a mouth.
 *
 *   java RabbitIcon.java <res dir> <docs dir>
 *
 * Writes legacy icons (ic_launcher = black rounded square, ic_launcher_round = black circle) for every
 * density, the adaptive-icon foreground (white on transparent, inside the 66 % safe zone) and docs/icon.png.
 */
public class RabbitIcon {
    static final double CX = 0.5, CY = 0.60, R = 0.29;           // head
    static final double SW = 0.034;                               // main line width

    /** Draws the rabbit in white into the unit square mapped onto (x, y, size). */
    static void rabbit(Graphics2D g, double x, double y, double size) {
        AffineTransform keep = g.getTransform();
        g.translate(x, y);
        g.scale(size, size);
        g.setColor(Color.WHITE);
        BasicStroke line = new BasicStroke((float) SW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

        // head outline, then two big floppy ears in solid white, their bases sitting on the head
        g.setStroke(line);
        g.draw(new Ellipse2D.Double(CX - R, CY - R, 2 * R, 2 * R));
        double ri = R - SW / 2;                              // trim the ears along the head line
        Area inside = new Area(new Ellipse2D.Double(CX - ri, CY - ri, 2 * ri, 2 * ri));
        for (boolean right : new boolean[]{false, true}) {
            Area e = new Area(ear(right));
            e.subtract(inside);
            g.fill(e);
            if (right) {                                      // bandage wrapped round its left ear (viewer's right)
                Shape keepClip = g.getClip();
                g.clip(e);
                g.setColor(Color.BLACK);
                g.setStroke(new BasicStroke((float) (SW * 0.26), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                for (double by : new double[]{0.225, 0.262, 0.299})
                    g.draw(new Line2D.Double(0.47, by + 0.025, 0.73, by - 0.02));
                g.setClip(keepClip);
                g.setColor(Color.WHITE);
            }
        }

        // the rabbit's right eye (viewer's left): square gauze eyepatch, slightly tilted
        double px = 0.395, py = 0.585, ps = 0.15;
        AffineTransform t = g.getTransform();
        g.rotate(Math.toRadians(-6), px, py);
        RoundRectangle2D patch = new RoundRectangle2D.Double(px - ps / 2, py - ps / 2, ps, ps, 0.035, 0.035);
        Point2D tl = g.getTransform().transform(new Point2D.Double(px - ps / 2, py - ps / 2 + 0.02), null);
        Point2D bl = g.getTransform().transform(new Point2D.Double(px - ps / 2, py + ps / 2 - 0.02), null);
        g.fill(patch);
        g.setColor(Color.BLACK);                                   // stitched gauze border
        g.setStroke(new BasicStroke((float) (SW * 0.3), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f,
                new float[]{(float) (SW * 0.55), (float) (SW * 0.45)}, 0f));
        double in = 0.022;
        g.draw(new RoundRectangle2D.Double(px - ps / 2 + in, py - ps / 2 + in, ps - 2 * in, ps - 2 * in, 0.02, 0.02));
        g.setTransform(t);
        // strap: two lines from the patch's outer edge to the side of the head
        g.setColor(Color.WHITE);
        g.setStroke(line);
        try {
            AffineTransform inv = g.getTransform().createInverse();
            Point2D a = inv.transform(tl, null), b = inv.transform(bl, null);
            double a1 = Math.toRadians(194), a2 = Math.toRadians(174);   // a band running round the head
            g.draw(new Line2D.Double(a.getX(), a.getY(), CX + R * Math.cos(a1), CY + R * Math.sin(a1)));
            g.draw(new Line2D.Double(b.getX(), b.getY(), CX + R * Math.cos(a2), CY + R * Math.sin(a2)));
        } catch (NoninvertibleTransformException e) { throw new RuntimeException(e); }

                // left eye (viewer's right): a big oval button with a stitched spiral, like the plush in the game
        double ex = 0.62, ey = 0.585, erx = 0.088, ery = 0.064;    // wide oval
        g.fill(new Ellipse2D.Double(ex - erx, ey - ery, 2 * erx, 2 * ery));
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke((float) (SW * 0.3), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D spiral = new Path2D.Double();
        for (int i = 0; i <= 160; i++) {
            double st = i / 160.0, sa = st * Math.PI * 2 * 2.6, rr = 0.12 + 0.62 * st;
            double sx = ex + erx * rr * Math.cos(sa), sy = ey + ery * rr * Math.sin(sa);
            if (i == 0) spiral.moveTo(sx, sy); else spiral.lineTo(sx, sy);
        }
        g.draw(spiral);
        g.setColor(Color.WHITE);

        // X mouth
        double mx = 0.5, my = 0.74, mw = 0.048, mh = 0.026;   // wide, flat X like the rabbit in the game
        g.setStroke(line);
        g.draw(new Line2D.Double(mx - mw, my - mh, mx + mw, my + mh));
        g.draw(new Line2D.Double(mx - mw, my + mh, mx + mw, my - mh));
        g.setTransform(keep);
    }

    /** A floppy ear: rises from the top of the head, then bends outward with its rounded tip drooping. */
    static Shape ear(boolean right) {
        Path2D p = new Path2D.Double();
        p.moveTo(0.485, 0.39);                              // inner base
        p.curveTo(0.49, 0.27, 0.45, 0.15, 0.36, 0.14);      // a short rise to the fold
        p.curveTo(0.26, 0.13, 0.15, 0.21, 0.125, 0.34);     // over the fold, flopping down the side
        p.curveTo(0.11, 0.44, 0.195, 0.48, 0.22, 0.39);     // rounded tip hanging beside the head
        p.curveTo(0.24, 0.32, 0.27, 0.26, 0.30, 0.27);      // under the fold
        p.curveTo(0.325, 0.28, 0.325, 0.33, 0.325, 0.40);   // outer edge down to the head
        p.closePath();
        if (!right) return p;
        AffineTransform mirror = new AffineTransform(-1, 0, 0, 1, 1, 0);
        return mirror.createTransformedShape(p);
    }

    static Graphics2D smooth(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g;
    }

    /** Legacy icon: black tile (rounded square or circle) with the rabbit. */
    static BufferedImage legacy(int px, boolean round) {
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = smooth(img);
        g.setColor(Color.BLACK);
        double m = px * 0.04;
        if (round) g.fill(new Ellipse2D.Double(m, m, px - 2 * m, px - 2 * m));
        else g.fill(new RoundRectangle2D.Double(m, m, px - 2 * m, px - 2 * m, px * 0.36, px * 0.36));
        double s = px * (round ? 0.74 : 0.80);
        rabbit(g, (px - s) / 2, (px - s) / 2 - px * 0.035, s);
        g.dispose();
        return img;
    }

    /** Adaptive foreground (108 dp canvas): rabbit within the central safe zone, transparent elsewhere. */
    static BufferedImage foreground(int px) {
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = smooth(img);
        double s = px * 0.56;
        rabbit(g, (px - s) / 2, (px - s) / 2 - px * 0.025, s);
        g.dispose();
        return img;
    }

    public static void main(String[] a) throws Exception {
        File res = new File(a[0]), docs = new File(a[1]);
        String[] dens = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
        int[] legacyPx = {48, 72, 96, 144, 192}, fgPx = {108, 162, 216, 324, 432};
        for (int i = 0; i < dens.length; i++) {
            File d = new File(res, "mipmap-" + dens[i]);
            d.mkdirs();
            ImageIO.write(legacy(legacyPx[i], false), "png", new File(d, "ic_launcher.png"));
            ImageIO.write(legacy(legacyPx[i], true), "png", new File(d, "ic_launcher_round.png"));
            ImageIO.write(foreground(fgPx[i]), "png", new File(d, "ic_launcher_foreground.png"));
        }
        ImageIO.write(legacy(512, false), "png", new File(docs, "icon.png"));
    }
}
