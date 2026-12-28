package tools.anta.photos.duplicates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Random;
import java.util.function.Consumer;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PictureMatcherTest {
    @TempDir
    Path folder;

    /** Soft shading, hard edges and some grain, which compression treats differently. */
    static BufferedImage drawing(int seed) {
        BufferedImage image = new BufferedImage(900, 600, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(seed);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, color(random), 900, 600, color(random)));
        g.fillRect(0, 0, 900, 600);
        for (int i = 0; i < 25; i++) {
            g.setColor(color(random));
            double size = 20 + random.nextInt(150);
            g.fill(new Ellipse2D.Double(random.nextInt(850), random.nextInt(550), size, size));
        }
        g.dispose();
        for (int y = 0; y < 600; y++) {
            for (int x = 0; x < 900; x++) {
                Color c = new Color(image.getRGB(x, y));
                int grain = (int) (random.nextGaussian() * 4);
                image.setRGB(x, y, new Color(clamp(c.getRed() + grain), clamp(c.getGreen() + grain), clamp(c.getBlue() + grain)).getRGB());
            }
        }
        return image;
    }

    private static int clamp(int v) {
        return Math.clamp(v, 0, 255);
    }

    private static Color color(Random random) {
        return new Color(40 + random.nextInt(180), 40 + random.nextInt(180), 40 + random.nextInt(180));
    }

    private static BufferedImage changed(BufferedImage image, Consumer<Graphics2D> change) {
        BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(image, 0, 0, null);
        change.accept(g);
        g.dispose();
        return out;
    }

    private static BufferedImage resized(BufferedImage image, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(image, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private Path png(BufferedImage image, String name) throws IOException {
        Path file = folder.resolve(name + ".png");
        ImageIO.write(image, "png", file.toFile());
        return file;
    }

    private Path jpeg(BufferedImage image, String name, float quality) throws IOException {
        Path file = folder.resolve(name + ".jpg");
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(quality);
        try (ImageOutputStream out = ImageIO.createImageOutputStream(file.toFile())) {
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return file;
    }

    private static void assertSame(boolean expected, Path a, Path b) throws IOException {
        assertEquals(expected, PictureMatcher.same(a, b));
        assertEquals(expected, PictureMatcher.same(b, a), "the order should not matter");
    }

    @ParameterizedTest
    @ValueSource(floats = {0.95f, 0.75f, 0.5f, 0.3f})
    void qualityDoesNotMatter(float quality) throws IOException {
        BufferedImage image = drawing(1);
        assertSame(true, png(image, "a"), jpeg(image, "b", quality));
        assertSame(true, jpeg(image, "c", 0.9f), jpeg(image, "b", quality));
    }

    @Test
    void sizeDoesNotMatter() throws IOException {
        BufferedImage image = drawing(2);
        assertSame(true, png(image, "a"), png(resized(image, 600, 400), "b"));
        assertSame(true, png(image, "a"), jpeg(resized(image, 600, 400), "c", 0.8f));
    }

    @Test
    void smallEditsAlwaysMatter() throws IOException {
        BufferedImage image = drawing(3);
        BufferedImage dot = changed(image, g -> {
            g.setColor(Color.BLACK);
            g.fillOval(400, 300, 12, 12);
        });
        BufferedImage words = changed(image, g -> {
            g.setColor(Color.WHITE);
            g.drawString("hello", 700, 560);
        });
        BufferedImage tint = changed(image, g -> {
            g.setColor(new Color(255, 0, 0, 40));
            g.fillRect(200, 200, 60, 60);
        });
        for (BufferedImage edit : new BufferedImage[] {dot, words, tint}) {
            assertSame(false, png(image, "a"), png(edit, "b"));
            assertSame(false, png(image, "a"), jpeg(edit, "c", 0.85f));
            assertSame(false, jpeg(image, "d", 0.6f), jpeg(edit, "c", 0.85f));
        }
        assertSame(false, png(image, "a"), png(resized(dot, 600, 400), "e"));
    }

    @Test
    void editsAtTheEdgeMatterToo() throws IOException {
        BufferedImage image = drawing(4);
        BufferedImage edit = changed(image, g -> {
            g.setColor(Color.BLACK);
            g.fillRect(892, 594, 8, 6);
        });
        assertSame(false, png(image, "a"), jpeg(edit, "b", 0.9f));
    }

    @Test
    void slightBrighteningIsAnEdit() throws IOException {
        BufferedImage image = drawing(7);
        BufferedImage brighter = changed(image, g -> {
            g.setColor(new Color(255, 255, 255, 5));
            g.fillRect(0, 0, 900, 600);
        });
        assertSame(false, png(image, "a"), jpeg(brighter, "b", 0.9f));
    }

    @Test
    void cropsDoNotMatch() throws IOException {
        BufferedImage image = drawing(5);
        assertSame(false, png(image, "a"), png(image.getSubimage(0, 0, 900, 590), "b"));
        assertTrue(PictureMatcher.sameShape(4000, 3001, 1000, 750));
        assertFalse(PictureMatcher.sameShape(4000, 3000, 1000, 740));
    }

    /** The simulated loss should land close to what a real encoder produces from the same tables. */
    @Test
    void lossImitatesARealEncoder() throws IOException {
        BufferedImage image = drawing(6);
        Path saved = jpeg(image, "a", 0.4f);
        int[] before = image.getRGB(0, 0, 900, 600, null, 0, 900);
        int[] after = ImageIO.read(saved.toFile()).getRGB(0, 0, 900, 600, null, 0, 900);
        Planes original = Planes.of(900, 600, before);
        Planes real = Planes.of(900, 600, after);
        Planes imitated = JpegLoss.of(saved).apply(original);
        assertTrue(meanDifference(original.y(), real.y()) > 2.5);
        assertTrue(meanDifference(imitated.y(), real.y()) < 0.6, "was " + meanDifference(imitated.y(), real.y()));
    }

    private static double meanDifference(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += Math.abs(a[i] - b[i]);
        }
        return sum / a.length;
    }
}
