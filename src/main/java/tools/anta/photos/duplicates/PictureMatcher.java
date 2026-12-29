package tools.anta.photos.duplicates;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import tools.anta.photos.duplicates.Planes.Filter;
import tools.anta.photos.library.Images;

/**
 * Decides whether two files show the same picture. A wrong yes costs someone a picture, so it looks for the largest
 * <em>local</em> difference: one small changed spot is enough for a no, however alike the rest is.
 */
final class PictureMatcher {
    /** Largest local difference, out of 255, still put down to resizing and compression. */
    private static final double LIMIT = 5.5;
    /** Beyond this, no amount of compression explains it. */
    private static final double HOPELESS = 26;
    /** How much more a difference counts when it covers the whole picture. */
    private static final double WHOLE_PICTURE = 4;
    /** The detail level pictures are compared at. */
    private static final int MAX_SIDE = 2048;
    /** Smaller copies hold too little detail to rule out an edit. */
    private static final int MIN_SIDE = 300;
    private static final int MAX_SHRINK = 4;
    /** Signatures are this many squares wide and high, with four numbers each. */
    static final int SQUARES = 16;

    private PictureMatcher() {
    }

    /** A tiny version of the picture. Copies have nearly equal signatures, though so can different pictures. */
    static byte[] signature(Path file) throws IOException {
        Images.Pixels in = Images.pixels(file);
        long[] sums = new long[SQUARES * SQUARES * 4];
        long[] counts = new long[SQUARES * SQUARES];
        for (int y = 0; y < in.height(); y++) {
            int row = (int) ((long) y * SQUARES / in.height()) * SQUARES;
            for (int x = 0; x < in.width(); x++) {
                int square = row + (int) ((long) x * SQUARES / in.width());
                int argb = in.argb()[y * in.width() + x];
                counts[square]++;
                for (int c = 0; c < 4; c++) {
                    sums[square * 4 + c] += argb >>> 8 * c & 255;
                }
            }
        }
        byte[] out = new byte[sums.length];
        for (int i = 0; i < out.length; i++) { // pictures under 16 pixels wide leave some squares empty
            out[i] = (byte) (sums[i] / Math.max(1, counts[i / 4]));
        }
        return out;
    }

    /** True if one size is the other scaled, give or take rounding. Rules out crops. */
    static boolean sameShape(int w1, int h1, int w2, int h2) {
        if ((long) w1 * h1 > (long) w2 * h2) {
            return sameShape(w2, h2, w1, h1);
        }
        return Math.abs(h1 - (double) h2 * w1 / w2) <= 1.01 || Math.abs(w1 - (double) w2 * h1 / h2) <= 1.01;
    }

    static boolean same(Path one, Path two) throws IOException {
        Images.Pixels small = Images.pixels(one);
        Images.Pixels large = Images.pixels(two);
        if ((long) small.width() * small.height() > (long) large.width() * large.height()) {
            Images.Pixels swap = small;
            small = large;
            large = swap;
        }
        int w = small.width();
        int h = small.height();
        boolean equalSize = w == large.width() && h == large.height();
        if (!sameShape(w, h, large.width(), large.height())
                || !equalSize && (Math.min(w, h) < MIN_SIDE || large.width() > w * MAX_SHRINK)) {
            return false;
        }
        if (equalSize && !small.lossy() && !large.lossy()) {
            return nearlyIdentical(small.argb(), large.argb()); // nothing excuses a difference
        }
        double scale = Math.min(1, (double) MAX_SIDE / Math.max(w, h));
        JpegLoss[] smallLoss = {};
        JpegLoss[] largeLoss = {};
        if (scale == 1) { // compression blocks only line up at the size they were made for
            smallLoss = losses(small);
            largeLoss = equalSize ? losses(large) : largeLoss;
        }
        int cw = Math.max(1, (int) Math.round(w * scale));
        int ch = Math.max(1, (int) Math.round(h * scale));
        Planes a = Planes.of(w, h, small.argb()).resize(cw, ch, Filter.LANCZOS);
        Planes b = Planes.of(large.width(), large.height(), large.argb());
        for (Filter filter : equalSize || scale < 1 ? new Filter[] {Filter.LANCZOS} : Filter.values()) {
            // Would shrinking the large one this way, then saving it like the small one, give the small one?
            Planes c = b.resize(cw, ch, filter);
            double difference = difference(a, c);
            if (difference <= LIMIT) {
                return true;
            }
            if (difference > HOPELESS) {
                return false;
            }
            for (JpegLoss loss : smallLoss) {
                if (difference(a, loss.apply(c)) <= LIMIT) {
                    return true;
                }
            }
            for (JpegLoss loss : largeLoss) {
                if (difference(c, loss.apply(a)) <= LIMIT) {
                    return true;
                }
            }
        }
        return false;
    }

    private static JpegLoss[] losses(Images.Pixels picture) throws IOException {
        if (!picture.lossy() || picture.turned()) { // blocks do not line up after turning
            return new JpegLoss[0];
        }
        JpegLoss own = JpegLoss.of(picture.file());
        return own != null ? new JpegLoss[] {own} : new JpegLoss[] {
            JpegLoss.typical(90), JpegLoss.typical(80), JpegLoss.typical(75), JpegLoss.typical(60)};
    }

    private static boolean nearlyIdentical(int[] a, int[] b) {
        for (int i = 0; i < a.length; i++) {
            for (int shift = 0; shift < 32; shift += 8) {
                if (Math.abs((a[i] >>> shift & 255) - (b[i] >>> shift & 255)) > 2) {
                    return false;
                }
            }
        }
        return true;
    }

    /** How visible the most visible local difference is. 0 means none. */
    private static double difference(Planes a, Planes b) {
        double worst = Math.max(worst(a.y(), b.y(), a.width(), a.height(), 8),
                worst(a.alpha(), b.alpha(), a.width(), a.height(), 8));
        // Color is stored more coarsely than brightness, so it is judged over larger patches.
        return worst > HOPELESS ? worst : Math.max(worst, Math.max(worst(a.cb(), b.cb(), a.width(), a.height(), 16),
                worst(a.cr(), b.cr(), a.width(), a.height(), 16)));
    }

    /** The largest average difference over any square patch. Patches overlap by half and reach every edge. */
    private static double worst(float[] a, float[] b, int w, int h, int patch) {
        int pw = Math.min(patch, w);
        int ph = Math.min(patch, h);
        double[] columns = new double[w];
        double total = 0;
        for (int i = 0; i < a.length; i++) {
            total += a[i] - b[i];
        }
        // Compression errors cancel out over a whole picture. A shift that does not is an edit, such as brightening.
        double worst = Math.abs(total / a.length) * WHOLE_PICTURE;
        for (int top = 0; ; top = Math.min(top + Math.max(1, ph / 2), h - ph)) {
            Arrays.fill(columns, 0);
            for (int y = top; y < top + ph; y++) {
                for (int x = 0; x < w; x++) {
                    columns[x] += a[y * w + x] - b[y * w + x];
                }
            }
            for (int left = 0; ; left = Math.min(left + Math.max(1, pw / 2), w - pw)) {
                double sum = 0;
                for (int x = left; x < left + pw; x++) {
                    sum += columns[x];
                }
                worst = Math.max(worst, Math.abs(sum) / (pw * ph));
                if (left == w - pw) {
                    break;
                }
            }
            if (top == h - ph) {
                return worst;
            }
        }
    }
}
