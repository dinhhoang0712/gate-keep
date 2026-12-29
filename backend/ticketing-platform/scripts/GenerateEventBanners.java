import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.FileImageOutputStream;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Generates the original, license-free banner artwork of the Standard Dataset v2.0 (one 1600x900 JPEG per event).
 * Everything is drawn procedurally with Java2D: no photographs, no third-party assets, no network. The output is
 * deterministic for a given spec line (the random generator is seeded from the event key), so the committed images can
 * be regenerated bit-for-bit on the same JDK.
 *
 * Usage:  java GenerateEventBanners.java banner-specs.tsv assets/banners
 * Spec:   key TAB category TAB title TAB subtitle   (UTF-8)
 */
public class GenerateEventBanners {
    static final int W = 1600, H = 900;

    public static void main(String[] args) throws Exception {
        Path spec = Path.of(args[0]);
        Path out = Path.of(args[1]);
        Files.createDirectories(out);
        for (String line : Files.readAllLines(spec, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split("\t");
            BufferedImage img = render(f[0], f[1], f[2], f[3]);
            write(img, out.resolve(f[0] + ".jpg").toFile());
        }
    }

    static BufferedImage render(String key, String category, String title, String subtitle) {
        Random rnd = new Random(key.hashCode() * 2654435761L);
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        float shift = rnd.nextFloat() * 0.07f - 0.035f;
        switch (category) {
            case "MUSIC" -> music(g, rnd, shift);
            case "SPORTS" -> sports(g, rnd, shift);
            case "SEMINAR" -> seminar(g, rnd, shift);
            case "ARTS" -> arts(g, rnd, shift);
            case "COMMUNITY" -> community(g, rnd, shift);
            default -> other(g, rnd, shift);
        }
        overlay(g, category, title, subtitle);
        g.dispose();
        return img;
    }

    static Color hsb(float h, float s, float b, float a) {
        Color c = Color.getHSBColor(((h % 1f) + 1f) % 1f, s, b);
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) (a * 255));
    }

    static void gradient(Graphics2D g, Color top, Color bottom) {
        g.setPaint(new GradientPaint(0, 0, top, W * 0.35f, H, bottom));
        g.fillRect(0, 0, W, H);
    }

    static void music(Graphics2D g, Random r, float s) {
        gradient(g, hsb(0.74f + s, 0.75f, 0.28f, 1), hsb(0.93f + s, 0.8f, 0.55f, 1));
        for (int i = 0; i < 7; i++) { // stage light beams
            double x = 150 + i * 220 + r.nextInt(60), spread = 90 + r.nextInt(120);
            Path2D beam = new Path2D.Double();
            beam.moveTo(x, -20); beam.lineTo(x - spread, H * 0.8); beam.lineTo(x + spread, H * 0.8); beam.closePath();
            g.setPaint(new GradientPaint(0, 0, hsb(0.1f + i * 0.12f + s, 0.35f, 1f, 0.34f), 0, (float) (H * 0.8), hsb(0.1f + i * 0.12f, 0.5f, 1f, 0f)));
            g.fill(beam);
        }
        for (int i = 1; i <= 6; i++) { // sound rings
            double rad = 90 + i * 85;
            g.setStroke(new BasicStroke(5f - i * 0.4f));
            g.setColor(hsb(0.95f + s, 0.4f, 1f, 0.5f - i * 0.06f));
            g.draw(new Ellipse2D.Double(1180 - rad, 330 - rad, rad * 2, rad * 2));
        }
        int bars = 46;
        for (int i = 0; i < bars; i++) { // equaliser
            double bh = 70 + r.nextInt(330) * (0.45 + 0.55 * Math.sin(i / 6.5) * Math.sin(i / 6.5));
            g.setPaint(new GradientPaint(0, (float) (H - bh), hsb(0.55f + s, 0.45f, 1f, 0.85f), 0, H, hsb(0.9f + s, 0.7f, 0.95f, 0.8f)));
            g.fill(new RoundRectangle2D.Double(30 + i * 34, H - bh, 22, bh, 10, 10));
        }
    }

    static void sports(Graphics2D g, Random r, float s) {
        gradient(g, hsb(0.52f + s, 0.85f, 0.55f, 1), hsb(0.08f + s, 0.9f, 0.95f, 1));
        for (int i = 0; i < 14; i++) { // speed stripes
            double x = -300 + i * 160 + r.nextInt(40), w = 40 + r.nextInt(70);
            Path2D p = new Path2D.Double();
            p.moveTo(x, H); p.lineTo(x + w, H); p.lineTo(x + w + 520, 0); p.lineTo(x + 520, 0); p.closePath();
            g.setColor(hsb(0.12f + s + i * 0.01f, 0.2f, 1f, 0.10f + r.nextFloat() * 0.12f));
            g.fill(p);
        }
        g.setStroke(new BasicStroke(7f)); // track lanes
        for (int i = 0; i < 6; i++) {
            g.setColor(new Color(255, 255, 255, 120 - i * 14));
            g.draw(new Arc2D.Double(-500 + i * 70, 260 + i * 38, 2400 - i * 140, 1500 - i * 80, 0, 180, Arc2D.OPEN));
        }
        g.setPaint(new RadialGradientPaint(1270, 300, 150, new float[]{0f, 1f}, new Color[]{new Color(255, 255, 255, 235), hsb(0.1f + s, 0.7f, 1f, 0.9f)}));
        g.fill(new Ellipse2D.Double(1120, 150, 300, 300)); // ball
        g.setColor(new Color(0, 0, 0, 55)); g.setStroke(new BasicStroke(6f));
        g.draw(new Arc2D.Double(1150, 180, 240, 240, 20, 140, Arc2D.OPEN));
        g.draw(new Arc2D.Double(1150, 180, 240, 240, 200, 140, Arc2D.OPEN));
    }

    static void seminar(Graphics2D g, Random r, float s) {
        gradient(g, hsb(0.60f + s, 0.8f, 0.30f, 1), hsb(0.50f + s, 0.75f, 0.62f, 1));
        for (int i = 0; i < 5; i++) { // slides
            double w = 520 - i * 40, h = 300 - i * 24;
            g.setColor(new Color(255, 255, 255, 22 + i * 8));
            g.fill(new RoundRectangle2D.Double(820 + i * 70, 90 + i * 50, w, h, 28, 28));
        }
        List<Point2D> nodes = new ArrayList<>();
        for (int i = 0; i < 46; i++) nodes.add(new Point2D.Double(60 + r.nextInt(W - 120), 60 + r.nextInt(520)));
        g.setStroke(new BasicStroke(2f));
        for (Point2D a : nodes) for (Point2D b : nodes) {
            double d = a.distance(b);
            if (d < 190 && a.hashCode() < b.hashCode()) { g.setColor(new Color(255, 255, 255, (int) (95 * (1 - d / 190)))); g.draw(new Line2D.Double(a, b)); }
        }
        for (Point2D n : nodes) {
            double rad = 5 + r.nextInt(9);
            g.setColor(hsb(0.5f + s + r.nextFloat() * 0.12f, 0.35f, 1f, 0.9f));
            g.fill(new Ellipse2D.Double(n.getX() - rad, n.getY() - rad, rad * 2, rad * 2));
        }
    }

    static void arts(Graphics2D g, Random r, float s) {
        gradient(g, hsb(0.96f + s, 0.55f, 0.55f, 1), hsb(0.12f + s, 0.7f, 0.98f, 1));
        for (int i = 0; i < 11; i++) { // translucent colour fields
            double d = 220 + r.nextInt(380);
            g.setColor(hsb(r.nextFloat(), 0.55f + r.nextFloat() * 0.3f, 0.85f + r.nextFloat() * 0.15f, 0.28f));
            g.fill(new Ellipse2D.Double(r.nextInt(W) - d / 2, r.nextInt(560) - d / 4, d, d * (0.7 + r.nextFloat() * 0.5)));
        }
        g.setStroke(new BasicStroke(18f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = 0; i < 9; i++) { // brush strokes
            Path2D p = new Path2D.Double();
            double y = 80 + r.nextInt(520), x = r.nextInt(500);
            p.moveTo(x, y);
            p.curveTo(x + 300, y - 160 + r.nextInt(320), x + 600, y - 160 + r.nextInt(320), x + 900 + r.nextInt(500), y - 100 + r.nextInt(200));
            g.setColor(hsb(r.nextFloat(), 0.5f, 1f, 0.55f));
            g.draw(p);
        }
    }

    static void community(Graphics2D g, Random r, float s) {
        gradient(g, hsb(0.30f + s, 0.7f, 0.50f, 1), hsb(0.14f + s, 0.75f, 0.98f, 1));
        for (int i = 0; i < 18; i++) { // sun rays
            double a1 = Math.toRadians(i * 20), a2 = Math.toRadians(i * 20 + 9);
            Path2D p = new Path2D.Double();
            p.moveTo(1230, 230); p.lineTo(1230 + 1800 * Math.cos(a1), 230 + 1800 * Math.sin(a1)); p.lineTo(1230 + 1800 * Math.cos(a2), 230 + 1800 * Math.sin(a2)); p.closePath();
            g.setColor(new Color(255, 255, 255, 26)); g.fill(p);
        }
        g.setColor(hsb(0.13f + s, 0.5f, 1f, 0.95f)); g.fill(new Ellipse2D.Double(1130, 130, 200, 200));
        int people = 36; // ring of people
        for (int i = 0; i < people; i++) {
            double a = i * 2 * Math.PI / people, cx = 800 + 420 * Math.cos(a), cy = 440 + 120 * Math.sin(a);
            g.setColor(hsb(0.0f + (i % 6) * 0.14f + s, 0.55f, 1f, 0.9f));
            g.fill(new Ellipse2D.Double(cx - 17, cy - 52, 34, 34));
            g.fill(new RoundRectangle2D.Double(cx - 22, cy - 14, 44, 66, 22, 22));
        }
        for (int i = 0; i < 3; i++) { // hills
            Path2D p = new Path2D.Double();
            p.moveTo(0, H); p.lineTo(0, 700 + i * 55);
            p.curveTo(500, 560 + i * 55 + r.nextInt(70), 1100, 840 + i * 20 - r.nextInt(80), W, 690 + i * 50);
            p.lineTo(W, H); p.closePath();
            g.setColor(hsb(0.33f + s + i * 0.02f, 0.65f, 0.55f - i * 0.1f, 0.7f)); g.fill(p);
        }
    }

    static void other(Graphics2D g, Random r, float s) {
        gradient(g, hsb(0.68f + s, 0.7f, 0.30f, 1), hsb(0.11f + s, 0.7f, 0.85f, 1));
        double size = 70;
        for (int row = -1; row < 14; row++) for (int col = -1; col < 24; col++) {
            double cx = col * size * 1.5, cy = row * size * Math.sqrt(3) + (col % 2 == 0 ? 0 : size * Math.sqrt(3) / 2);
            if (r.nextInt(100) < 38) continue;
            Path2D hex = new Path2D.Double();
            for (int k = 0; k < 6; k++) {
                double a = Math.toRadians(60 * k);
                double x = cx + (size - 5) * Math.cos(a), y = cy + (size - 5) * Math.sin(a);
                if (k == 0) hex.moveTo(x, y); else hex.lineTo(x, y);
            }
            hex.closePath();
            g.setColor(hsb(0.1f + s + r.nextFloat() * 0.5f, 0.45f, 1f, 0.10f + r.nextFloat() * 0.26f));
            g.fill(hex);
        }
    }

    static void overlay(Graphics2D g, String category, String title, String subtitle) {
        g.setPaint(new GradientPaint(0, H * 0.52f, new Color(0, 0, 0, 0), 0, H, new Color(8, 10, 24, 215)));
        g.fillRect(0, (int) (H * 0.5), W, H);
        String chip = switch (category) {
            case "MUSIC" -> "\u00C2M NH\u1EA0C";
            case "SPORTS" -> "TH\u1EC2 THAO";
            case "SEMINAR" -> "H\u1ED8I TH\u1EA2O";
            case "ARTS" -> "NGH\u1EC6 THU\u1EACT";
            case "COMMUNITY" -> "C\u1ED8NG \u0110\u1ED2NG";
            default -> "S\u1EF0 KI\u1EC6N";
        };
        Font chipFont = new Font("Arial", Font.BOLD, 30);
        g.setFont(chipFont);
        int cw = g.getFontMetrics().stringWidth(chip) + 52;
        g.setColor(new Color(255, 255, 255, 225));
        g.fill(new RoundRectangle2D.Double(70, 64, cw, 58, 58, 58));
        g.setColor(new Color(20, 24, 48));
        g.drawString(chip, 96, 104);
        int size = 78;
        List<String> lines;
        while (true) {
            g.setFont(new Font("Arial", Font.BOLD, size));
            lines = wrap(g, title, W - 160);
            if (lines.size() <= 3 || size <= 44) break;
            size -= 4;
        }
        int lh = (int) (size * 1.16);
        int y = H - 150 - (lines.size() - 1) * lh;
        g.setColor(new Color(255, 255, 255));
        for (String l : lines) { g.drawString(l, 80, y); y += lh; }
        g.setFont(new Font("Arial", Font.PLAIN, 34));
        g.setColor(new Color(255, 255, 255, 215));
        g.drawString(subtitle, 82, H - 64);
    }

    static List<String> wrap(Graphics2D g, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            String tryLine = cur.length() == 0 ? word : cur + " " + word;
            if (g.getFontMetrics().stringWidth(tryLine) > maxWidth && cur.length() > 0) { lines.add(cur.toString()); cur = new StringBuilder(word); }
            else cur = new StringBuilder(tryLine);
        }
        if (cur.length() > 0) lines.add(cur.toString());
        return lines;
    }

    static void write(BufferedImage img, File file) throws Exception {
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam p = w.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(0.90f);
        try (var out = new FileImageOutputStream(file)) {
            w.setOutput(out);
            w.write(null, new IIOImage(img, null, null), p);
        }
        w.dispose();
    }
}
