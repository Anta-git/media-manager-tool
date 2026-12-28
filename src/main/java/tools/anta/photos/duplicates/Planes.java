package tools.anta.photos.duplicates;

import java.util.function.DoubleUnaryOperator;

/** A picture as brightness, two color channels and transparency, each a row-by-row array from 0 to 255. */
record Planes(int width, int height, float[] y, float[] cb, float[] cr, float[] alpha) {

    /** Ways to shrink a picture. Programs differ, so a comparison tries each. */
    enum Filter {
        BOX(0.5, x -> x > -0.5 && x <= 0.5 ? 1 : 0),
        BICUBIC(2, x -> {
            double t = Math.abs(x);
            return t < 1 ? (1.5 * t - 2.5) * t * t + 1 : t < 2 ? ((-0.5 * t + 2.5) * t - 4) * t + 2 : 0;
        }),
        LANCZOS(3, x -> Math.abs(x) < 3 ? sinc(x) * sinc(x / 3) : 0);

        final double reach;
        final DoubleUnaryOperator weight;

        Filter(double reach, DoubleUnaryOperator weight) {
            this.reach = reach;
            this.weight = weight;
        }

        private static double sinc(double x) {
            return x == 0 ? 1 : Math.sin(Math.PI * x) / (Math.PI * x);
        }
    }

    static Planes of(int width, int height, int[] argb) {
        Planes p = new Planes(width, height, new float[argb.length], new float[argb.length], new float[argb.length],
                new float[argb.length]);
        for (int i = 0; i < argb.length; i++) {
            p.set(i, argb[i] >> 16 & 255, argb[i] >> 8 & 255, argb[i] & 255);
            p.alpha[i] = argb[i] >>> 24;
        }
        return p;
    }

    void set(int i, float r, float g, float b) {
        float bright = 0.299f * r + 0.587f * g + 0.114f * b;
        y[i] = bright;
        cb[i] = (b - bright) * 0.564f;
        cr[i] = (r - bright) * 0.713f;
    }

    Planes resize(int w, int h, Filter filter) {
        return w == width && h == height ? this : new Planes(w, h, resize(y, w, h, filter), resize(cb, w, h, filter),
                resize(cr, w, h, filter), resize(alpha, w, h, filter));
    }

    private float[] resize(float[] in, int w, int h, Filter filter) {
        float[][] across = weights(width, w, filter);
        float[] narrow = new float[w * height];
        for (int row = 0; row < height; row++) {
            for (int x = 0; x < w; x++) {
                float[] k = across[x];
                int from = row * width + (int) k[0];
                float sum = 0;
                for (int i = 1; i < k.length; i++) {
                    sum += k[i] * in[from + i - 1];
                }
                narrow[row * w + x] = sum;
            }
        }
        float[][] down = weights(height, h, filter);
        float[] out = new float[w * h];
        for (int row = 0; row < h; row++) {
            float[] k = down[row];
            for (int i = 1; i < k.length; i++) {
                int from = ((int) k[0] + i - 1) * w;
                for (int x = 0; x < w; x++) {
                    out[row * w + x] += k[i] * narrow[from + x];
                }
            }
        }
        return out;
    }

    /** For each output position: the first input position, followed by the weight of it and those after it. */
    private static float[][] weights(int in, int out, Filter filter) {
        double scale = (double) in / out;
        double stretch = Math.max(1, scale);
        double reach = filter.reach * stretch;
        float[][] all = new float[out][];
        for (int i = 0; i < out; i++) {
            double center = (i + 0.5) * scale;
            int first = Math.max(0, (int) (center - reach + 0.5));
            int last = Math.min(in, (int) (center + reach + 0.5));
            float[] k = new float[last - first + 1];
            k[0] = first;
            double sum = 0;
            for (int j = first; j < last; j++) {
                sum += k[j - first + 1] = (float) filter.weight.applyAsDouble((j + 0.5 - center) / stretch);
            }
            for (int j = 1; j < k.length; j++) {
                k[j] /= (float) sum;
            }
            all[i] = k;
        }
        return all;
    }
}
