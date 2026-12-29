import javax.imageio.*;import javax.imageio.stream.*;import java.awt.*;import java.awt.image.*;import java.io.*;import java.nio.file.*;import java.util.*;
/** Usage: java IngestBannersByMap.java <incomingDir> <map.tsv (seedKey TAB filename)> <outDir>. Center-crops to 16:9, 1600x900 JPEG q0.90. */
public class IngestBannersByMap {
  public static void main(String[] a) throws Exception {
    Path in = Paths.get(a[0]), out = Paths.get(a[2]); Files.createDirectories(out);
    int n = 0;
    for (String line : Files.readAllLines(Paths.get(a[1]), java.nio.charset.StandardCharsets.UTF_8)) {
      if (line.isBlank() || line.startsWith("#")) continue;
      String[] p = line.split("\t"); BufferedImage src = ImageIO.read(in.resolve(p[1]).toFile());
      int w = src.getWidth(), h = src.getHeight(); int cw = w, ch = w * 9 / 16; if (ch > h) { ch = h; cw = h * 16 / 9; }
      BufferedImage crop = src.getSubimage((w - cw) / 2, (h - ch) / 2, cw, ch);
      BufferedImage dst = new BufferedImage(1600, 900, BufferedImage.TYPE_INT_RGB); Graphics2D g = dst.createGraphics();
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC); g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.drawImage(crop, 0, 0, 1600, 900, null); g.dispose();
      ImageWriter wr = ImageIO.getImageWritersByFormatName("jpg").next(); ImageWriteParam pr = wr.getDefaultWriteParam(); pr.setCompressionMode(ImageWriteParam.MODE_EXPLICIT); pr.setCompressionQuality(0.90f);
      try (ImageOutputStream os = ImageIO.createImageOutputStream(out.resolve(p[0] + ".jpg").toFile())) { wr.setOutput(os); wr.write(null, new IIOImage(dst, null, null), pr); } wr.dispose();
      n++; System.out.println(p[0] + " <- " + p[1]);
    }
    System.out.println("ingested " + n);
  }
}
