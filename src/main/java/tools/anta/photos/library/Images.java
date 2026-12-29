package tools.anta.photos.library;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.iptc.IptcDirectory;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** Reads picture files. */
public final class Images {
    /** File extensions the library understands, with their media types. */
    static final Map<String, String> TYPES = Map.of("jpg", "image/jpeg", "jpeg", "image/jpeg", "jfif", "image/jpeg",
            "png", "image/png", "gif", "image/gif", "bmp", "image/bmp", "webp", "image/webp",
            "tif", "image/tiff", "tiff", "image/tiff");
    private static final DateTimeFormatter EXIF_DATE = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss");
    private static final long MAX_PIXELS = 400_000_000;
    private static final long MAX_COMPARED_PIXELS = 60_000_000;

    static {
        ImageIO.setUseCache(false); // small reads, so skip the temporary files
    }

    record Details(int width, int height, LocalDateTime taken, String camera, String author, List<String> keywords) {
    }

    /**
     * A whole picture, the right way up.
     *
     * @param lossy  whether the format throws detail away
     * @param turned whether it is stored in another orientation
     */
    public record Pixels(Path file, int width, int height, int[] argb, boolean lossy, boolean turned) {
    }

    /** Thrown for pictures that only an identical file can match. */
    public static class NotComparable extends IOException {
        NotComparable(String message) {
            super(message);
        }
    }

    private Images() {
    }

    public static Pixels pixels(Path file) throws IOException {
        int orientation = orientation(metadata(file));
        try (Source source = Source.open(file)) {
            ImageReader reader = source.reader;
            if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_COMPARED_PIXELS) {
                throw new NotComparable("The picture is too large to compare");
            }
            BufferedImage in = reader.read(0);
            if (Arrays.stream(in.getColorModel().getComponentSize()).anyMatch(bits -> bits > 8)) {
                throw new NotComparable("Converting deep color would hide differences");
            }
            if (reader.getFormatName().matches("(?i)gif|webp") && isAnimated(file)) {
                throw new NotComparable("The picture is animated");
            }
            boolean sideways = orientation >= 5;
            BufferedImage out = new BufferedImage(sideways ? in.getHeight() : in.getWidth(),
                    sideways ? in.getWidth() : in.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.setComposite(AlphaComposite.Src);
            g.drawImage(in, upright(orientation, in.getWidth(), in.getHeight()), null);
            g.dispose();
            int[] argb = ((DataBufferInt) out.getRaster().getDataBuffer()).getData();
            boolean lossy = !reader.getFormatName().matches("(?i)png|bmp|gif|tiff?");
            return new Pixels(file, out.getWidth(), out.getHeight(), argb, lossy, orientation != 1);
        }
    }

    private static boolean isAnimated(Path file) throws IOException {
        try (ImageInputStream stream = ImageIO.createImageInputStream(file.toFile())) {
            ImageReader reader = ImageIO.getImageReaders(stream).next();
            try {
                reader.setInput(stream); // counting needs to go back and forth, unlike reading
                return reader.getNumImages(true) > 1;
            } finally {
                reader.dispose();
            }
        }
    }

    /** Reads size, date, camera and keywords without decoding the picture. */
    static Details details(Path file) throws IOException {
        Metadata metadata = metadata(file);
        try (Source source = Source.open(file)) {
            int width = source.reader.getWidth(0);
            int height = source.reader.getHeight(0);
            boolean sideways = orientation(metadata) >= 5;
            return new Details(sideways ? height : width, sideways ? width : height,
                    taken(metadata), camera(metadata), author(metadata), keywords(metadata));
        }
    }

    /** Writes a JPEG that fits in a square of the given size, the right way up. */
    static void thumbnail(Path file, Path target, int size) throws IOException {
        int orientation = orientation(metadata(file));
        BufferedImage picture;
        try (Source source = Source.open(file)) {
            int width = source.reader.getWidth(0);
            int height = source.reader.getHeight(0);
            if ((long) width * height > MAX_PIXELS) {
                throw new IOException("The picture is too large to open safely");
            }
            // Skipping pixels while decoding keeps memory small. Leave twice the detail for smooth scaling below.
            int skip = Math.max(1, Math.max(width, height) / (size * 2));
            ImageReadParam param = source.reader.getDefaultReadParam();
            param.setSourceSubsampling(skip, skip, 0, 0);
            picture = source.reader.read(0, param);
        }
        BufferedImage small = scale(picture, size, orientation);
        Files.createDirectories(target.getParent());
        Path part = Files.createTempFile(target.getParent(), "thumb", ".part");
        try {
            if (!ImageIO.write(small, "jpeg", part.toFile())) {
                throw new IOException("Could not write a thumbnail");
            }
            // Two requests can make the same thumbnail at once. Either result is good, and neither is seen half-written.
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static BufferedImage scale(BufferedImage in, int size, int orientation) {
        double scale = Math.min(1, (double) size / Math.max(in.getWidth(), in.getHeight()));
        int w = Math.max(1, (int) Math.round(in.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(in.getHeight() * scale));
        boolean sideways = orientation >= 5;
        BufferedImage out = new BufferedImage(sideways ? h : w, sideways ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE); // behind transparent pictures
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.transform(upright(orientation, w, h));
        g.drawImage(in, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /** The eight EXIF orientations, as a transform of a w by h picture. */
    private static AffineTransform upright(int orientation, int w, int h) {
        return switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
    }

    private static Metadata metadata(Path file) throws IOException {
        try {
            return ImageMetadataReader.readMetadata(file.toFile());
        } catch (ImageProcessingException | RuntimeException e) {
            return new Metadata(); // broken metadata does not mean a broken picture
        }
    }

    private static int orientation(Metadata metadata) {
        Directory exif = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        Integer value = exif == null ? null : exif.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
        return value == null || value < 1 || value > 8 ? 1 : value;
    }

    private static LocalDateTime taken(Metadata metadata) {
        for (ExifSubIFDDirectory exif : metadata.getDirectoriesOfType(ExifSubIFDDirectory.class)) {
            for (int tag : new int[] {ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL, ExifSubIFDDirectory.TAG_DATETIME_DIGITIZED}) {
                String text = exif.getString(tag);
                try {
                    LocalDateTime date = text == null ? null : LocalDateTime.parse(text.strip(), EXIF_DATE);
                    if (date != null && date.getYear() >= 1990) { // cameras with no clock set report older dates
                        return date;
                    }
                } catch (DateTimeException e) {
                    // not a date, so try the next
                }
            }
        }
        return null;
    }

    private static String camera(Metadata metadata) {
        Directory exif = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        if (exif == null) {
            return null;
        }
        String name = Stream.of(exif.getString(ExifIFD0Directory.TAG_MAKE), exif.getString(ExifIFD0Directory.TAG_MODEL))
                .filter(Objects::nonNull).map(Images::clean).filter(s -> !s.isEmpty()).collect(Collectors.joining(" "));
        return name.isEmpty() ? null : name;
    }

    private static String author(Metadata metadata) {
        IptcDirectory iptc = metadata.getFirstDirectoryOfType(IptcDirectory.class);
        String name = iptc == null ? null : iptc.getString(IptcDirectory.TAG_BY_LINE);
        return name == null || clean(name).isEmpty() ? null : clean(name);
    }

    private static List<String> keywords(Metadata metadata) {
        IptcDirectory iptc = metadata.getFirstDirectoryOfType(IptcDirectory.class);
        String[] words = iptc == null ? null : iptc.getStringArray(IptcDirectory.TAG_KEYWORDS);
        return words == null ? List.of() : Arrays.stream(words).map(Images::clean).filter(s -> !s.isEmpty()).toList();
    }

    /** PostgreSQL text cannot hold zero characters, which cameras use as padding. */
    private static String clean(String text) {
        return text.replace("\0", "").strip();
    }

    private record Source(ImageInputStream stream, ImageReader reader) implements AutoCloseable {
        static Source open(Path file) throws IOException {
            ImageInputStream stream = ImageIO.createImageInputStream(file.toFile());
            if (stream == null) {
                throw new IOException("The file could not be opened");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                stream.close();
                throw new IOException("Not a picture this program can read");
            }
            ImageReader reader = readers.next();
            reader.setInput(stream, true, true);
            return new Source(stream, reader);
        }

        @Override
        public void close() throws IOException {
            reader.dispose();
            stream.close();
        }
    }
}
