// Generates Android launcher PNGs for the Shpun Easy flavor from branding/source/icon-512.png.
// Run with JDK 21 single-file mode:  java tools/branding/GenerateIcons.java <repo-root>
// Raster source is temporary until a vector logo is provided (BLOCKERS B-003).
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.File;

public class GenerateIcons {
    public static void main(String[] args) throws Exception {
        File root = new File(args.length > 0 ? args[0] : ".");
        BufferedImage src = ImageIO.read(new File(root, "branding/source/icon-512.png"));
        File res = new File(root, "android/V2rayNG/app/src/shpun/res");
        // legacy icon sizes (48dp) and adaptive foreground sizes (108dp)
        String[] names = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
        double[] scale = {1, 1.5, 2, 3, 4};
        for (int i = 0; i < names.length; i++) {
            File dir = new File(res, "mipmap-" + names[i]);
            dir.mkdirs();
            int legacy = (int) Math.round(48 * scale[i]);
            int fg = (int) Math.round(108 * scale[i]);
            ImageIO.write(resize(src, legacy, false), "png", new File(dir, "ic_launcher.png"));
            ImageIO.write(resize(src, legacy, true), "png", new File(dir, "ic_launcher_round.png"));
            ImageIO.write(resize(src, fg, false), "png", new File(dir, "ic_launcher_foreground.png"));
        }
        File drawable = new File(res, "drawable-nodpi");
        drawable.mkdirs();
        ImageIO.write(resize(src, 512, false), "png", new File(drawable, "shpun_logo.png"));
        System.out.println("icons written to " + res);
    }

    static BufferedImage resize(BufferedImage src, int size, boolean round) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (round) g.setClip(new Ellipse2D.Double(0, 0, size, size));
        g.drawImage(src, 0, 0, size, size, null);
        g.dispose();
        return out;
    }
}
