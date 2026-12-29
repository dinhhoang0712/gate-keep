import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.FileImageOutputStream;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the externally generated banner images into the committed 1600x900 JPEG assets.
 * The N-th image (ordered by the trailing "-N" number of its file name) belongs to the N-th prompt of image-prompts.tsv.
 *
 * Usage: java IngestBanners.java assets/incoming image-prompts.tsv assets/banners
 */
public class IngestBanners {
    public static void main(String[] args) throws Exception {
        Path in = Path.of(args[0]), prompts = Path.of(args[1]), out = Path.of(args[2]);
        List<String> keys = new ArrayList<>();
        for (String line : Files.readAllLines(prompts, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            keys.add(line.split("\t")[0].replaceAll("\\.(jpg|png)$", ""));
        }
        Pattern number = Pattern.compile("-(\\d+)\\.(png|jpg|jpeg)$", Pattern.CASE_INSENSITIVE);
        List<File> files = new ArrayList<>();
        for (File f : in.toFile().listFiles()) if (number.matcher(f.getName()).find()) files.add(f);
        files.sort(Comparator.comparingInt(f -> { Matcher m = number.matcher(f.getName()); m.find(); return Integer.parseInt(m.group(1)); }));
        Files.createDirectories(out);
        int n = 0;
        for (File f : files) {
            Matcher m = number.matcher(f.getName()); m.find();
            int idx = Integer.parseInt(m.group(1)) - 1;
            if (idx < 0 || idx >= keys.size()) { System.out.println("SKIP (no prompt #" + (idx + 1) + "): " + f.getName()); continue; }
            BufferedImage src = ImageIO.read(f);
            if (src == null) { System.out.println("UNREADABLE: " + f.getName()); continue; }
            double ratio = (double) src.getWidth() / src.getHeight();
            if (Math.abs(ratio - 16.0 / 9) > 0.03 || src.getWidth() < 1600 * 0.95) System.out.println("WARN not 16:9 / too small: " + f.getName() + " " + src.getWidth() + "x" + src.getHeight());
            BufferedImage cur = src;
            // centre-crop to exactly 16:9 if slightly off, then resample in halving steps
            int cw = cur.getWidth(), ch = cur.getHeight();
            int tw = Math.min(cw, (int) Math.round(ch * 16.0 / 9)), th = Math.min(ch, (int) Math.round(cw * 9.0 / 16));
            cur = cur.getSubimage((cw - tw) / 2, (ch - th) / 2, tw, th);
            BufferedImage dst = new BufferedImage(1600, 900, BufferedImage.TYPE_INT_RGB);
            var g = dst.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(cur, 0, 0, 1600, 900, null);
            g.dispose();
            var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            var param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.90f);
            try (var os = new FileImageOutputStream(out.resolve(keys.get(idx) + ".jpg").toFile())) {
                writer.setOutput(os);
                writer.write(null, new IIOImage(dst, null, null), param);
            }
            writer.dispose();
            System.out.println(keys.get(idx) + "  <-  " + f.getName());
            n++;
        }
        System.out.println("ingested " + n + " of " + keys.size());
    }
}
