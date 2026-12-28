package tools.anta.photos.duplicates;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;

/**
 * The detail one particular JPEG file threw away. Applying the same loss to another picture shows whether compression
 * alone explains how the two differ.
 *
 * <p>JPEG splits each channel into 8 by 8 blocks, turns each into 64 frequencies (a cosine transform) and rounds those
 * to multiples of numbers in the file's quantization tables. That rounding is the loss, so it is repeated here without
 * writing a file. Color is usually stored at half size first, which is repeated too.
 *
 * @param bright rounding steps for brightness, in row order
 * @param color  rounding steps for the color channels, or null for a gray picture
 */
record JpegLoss(int[] bright, int[] color, int shrinkX, int shrinkY) {
    private static final int[] ZIGZAG = {0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33, 40, 48, 41,
        34, 27, 20, 13, 6, 7, 14, 21, 28, 35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51, 58, 59, 52, 45,
        38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63};
    /** The example tables printed in the JPEG standard, which most programs scale by a quality setting. */
    private static final int[] BRIGHT = {16, 11, 10, 16, 24, 40, 51, 61, 12, 12, 14, 19, 26, 58, 60, 55, 14, 13, 16, 24, 40,
        57, 69, 56, 14, 17, 22, 29, 51, 87, 80, 62, 18, 22, 37, 56, 68, 109, 103, 77, 24, 35, 55, 64, 81, 104, 113, 92, 49,
        64, 78, 87, 103, 121, 120, 101, 72, 92, 95, 98, 112, 100, 103, 99};
    private static final int[] COLOR = {17, 18, 24, 47, 99, 99, 99, 99, 18, 21, 26, 66, 99, 99, 99, 99, 24, 26, 56, 99, 99,
        99, 99, 99, 47, 66, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99,
        99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99};
    private static final float[][] COSINE = new float[8][8];

    static {
        for (int f = 0; f < 8; f++) {
            for (int x = 0; x < 8; x++) {
                COSINE[f][x] = (float) (Math.cos((2 * x + 1) * f * Math.PI / 16) * (f == 0 ? Math.sqrt(0.125) : 0.5));
            }
        }
    }

    /** A typical JPEG of the given quality, to stand in for other formats. */
    static JpegLoss typical(int quality) {
        int scale = quality < 50 ? 5000 / quality : 200 - quality * 2;
        return new JpegLoss(scaled(BRIGHT, scale), scaled(COLOR, scale), 2, 2);
    }

    private static int[] scaled(int[] table, int scale) {
        return IntStream.of(table).map(v -> Math.clamp((v * scale + 50) / 100, 1, 255)).toArray();
    }

    /** Reads the tables from a JPEG's header, or returns null if it is not a JPEG of a common kind. */
    static JpegLoss of(Path file) throws IOException {
        int[][] tables = new int[4][];
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readUnsignedShort() != 0xFFD8) {
                return null;
            }
            while (true) {
                int marker = in.readUnsignedByte();
                if (marker != 0xFF) {
                    return null;
                }
                while (marker == 0xFF) { // any number of fill bytes may come first
                    marker = in.readUnsignedByte();
                }
                int left = in.readUnsignedShort() - 2;
                if (marker == 0xDB) {
                    while (left > 0) {
                        int info = in.readUnsignedByte();
                        boolean wide = info >> 4 > 0;
                        int[] table = new int[64];
                        for (int i = 0; i < 64; i++) {
                            table[ZIGZAG[i]] = Math.max(1, wide ? in.readUnsignedShort() : in.readUnsignedByte());
                        }
                        tables[info & 3] = table;
                        left -= wide ? 129 : 65;
                    }
                } else if (marker >= 0xC0 && marker <= 0xC2) { // the frame header, which comes after the tables
                    in.skipNBytes(5);
                    int channels = in.readUnsignedByte();
                    if (channels != 1 && channels != 3) {
                        return null;
                    }
                    int[] sampling = new int[channels];
                    int[] table = new int[channels];
                    for (int i = 0; i < channels; i++) {
                        in.readUnsignedByte();
                        sampling[i] = in.readUnsignedByte();
                        table[i] = in.readUnsignedByte() & 3;
                    }
                    int[] color = channels == 1 ? null : tables[table[1]];
                    if (tables[table[0]] == null || channels == 3 && color == null) {
                        return null;
                    }
                    return new JpegLoss(tables[table[0]], color,
                            channels == 1 ? 1 : Math.max(1, (sampling[0] >> 4) / Math.max(1, sampling[1] >> 4)),
                            channels == 1 ? 1 : Math.max(1, (sampling[0] & 15) / Math.max(1, sampling[1] & 15)));
                } else if (marker == 0xD9 || marker == 0xDA) {
                    return null;
                } else {
                    in.skipNBytes(left);
                }
            }
        } catch (EOFException e) {
            return null;
        }
    }

    Planes apply(Planes p) {
        int w = p.width();
        int h = p.height();
        float[] y = round(p.y(), w, h, bright, 128);
        float[] cb = color == null ? p.cb() : roundColor(p.cb(), w, h);
        float[] cr = color == null ? p.cr() : roundColor(p.cr(), w, h);
        Planes out = new Planes(w, h, y, cb.clone(), cr.clone(), p.alpha());
        // A decoder can only show colors from 0 to 255, which changes very bright and dark areas again.
        for (int i = 0; i < y.length; i++) {
            float r = y[i] + cr[i] / 0.713f;
            float b = y[i] + cb[i] / 0.564f;
            float g = (y[i] - 0.299f * r - 0.114f * b) / 0.587f;
            out.set(i, Math.clamp(r, 0, 255), Math.clamp(g, 0, 255), Math.clamp(b, 0, 255));
        }
        return out;
    }

    private float[] roundColor(float[] in, int w, int h) {
        int sw = (w + shrinkX - 1) / shrinkX;
        int sh = (h + shrinkY - 1) / shrinkY;
        float[] small = new float[sw * sh];
        for (int y = 0; y < sh * shrinkY; y++) {
            for (int x = 0; x < sw * shrinkX; x++) {
                small[y / shrinkY * sw + x / shrinkX] += in[Math.min(y, h - 1) * w + Math.min(x, w - 1)] / (shrinkX * shrinkY);
            }
        }
        small = round(small, sw, sh, color, 0);
        float[] out = new float[in.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                out[y * w + x] = small[y / shrinkY * sw + x / shrinkX];
            }
        }
        return out;
    }

    private static float[] round(float[] in, int w, int h, int[] steps, float middle) {
        float[] out = new float[in.length];
        float[] block = new float[64];
        float[] half = new float[64];
        for (int by = 0; by < h; by += 8) {
            for (int bx = 0; bx < w; bx += 8) {
                for (int i = 0; i < 64; i++) { // blocks over the edge repeat the last row and column
                    block[i] = in[Math.min(by + (i >> 3), h - 1) * w + Math.min(bx + (i & 7), w - 1)] - middle;
                }
                transform(block, half, true);
                for (int i = 0; i < 64; i++) {
                    block[i] = Math.round(block[i] / steps[i]) * steps[i];
                }
                transform(block, half, false);
                for (int i = 0; i < 64; i++) {
                    if (by + (i >> 3) < h && bx + (i & 7) < w) {
                        out[(by + (i >> 3)) * w + bx + (i & 7)] = block[i] + middle;
                    }
                }
            }
        }
        return out;
    }

    /** The 8 by 8 cosine transform, or its inverse: rows into a scratch block, then columns back. */
    private static void transform(float[] block, float[] scratch, boolean forward) {
        for (int pass = 0; pass < 2; pass++) {
            float[] from = pass == 0 ? block : scratch;
            float[] to = pass == 0 ? scratch : block;
            for (int row = 0; row < 8; row++) {
                for (int i = 0; i < 8; i++) {
                    float sum = 0;
                    for (int j = 0; j < 8; j++) {
                        sum += from[row * 8 + j] * (forward ? COSINE[i][j] : COSINE[j][i]);
                    }
                    to[i * 8 + row] = sum; // turning the block means both passes can work on rows
                }
            }
        }
    }
}
