package tools.anta.photos.duplicates;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

/** Finds pairs worth a closer look, without comparing every picture with every other in full. */
final class Signatures {
    private static final int LENGTH = PictureMatcher.SQUARES * PictureMatcher.SQUARES * 4;
    private static final int COARSE = 4 * 4 * 4;

    record Entry(Candidate photo, byte[] signature) {
    }

    record Pair(Candidate a, Candidate b) {
    }

    private record Sketch(Candidate photo, byte[] fine, float[] coarse, float mean) {
        static Sketch of(Entry entry) {
            float[] coarse = new float[COARSE];
            float total = 0;
            for (int i = 0; i < LENGTH; i++) {
                int value = entry.signature[i] & 255;
                int row = i / 4 / PictureMatcher.SQUARES / 4;
                int column = i / 4 % PictureMatcher.SQUARES / 4;
                coarse[(row * 4 + column) * 4 + i % 4] += value / 16f;
                total += value;
            }
            return new Sketch(entry.photo, entry.signature, coarse, total / LENGTH);
        }

        /** The cheapest checks come first, since nearly every pair fails one of them. */
        boolean near(Sketch other) {
            if (!PictureMatcher.sameShape(photo.width(), photo.height(), other.photo.width(), other.photo.height())) {
                return false;
            }
            for (int i = 0; i < COARSE; i++) {
                if (Math.abs(coarse[i] - other.coarse[i]) > 6) {
                    return false;
                }
            }
            for (int i = 0; i < LENGTH; i++) {
                if (Math.abs((fine[i] & 255) - (other.fine[i] & 255)) > 16) {
                    return false;
                }
            }
            return true;
        }
    }

    private Signatures() {
    }

    static List<Pair> pairs(List<Entry> entries) {
        // Copies have nearly the same average, so after sorting by it each picture only needs its close neighbors.
        Sketch[] sorted = entries.stream().map(Sketch::of).toArray(Sketch[]::new);
        Arrays.sort(sorted, (a, b) -> Float.compare(a.mean, b.mean));
        return IntStream.range(0, sorted.length).parallel().boxed().flatMap(i -> {
            List<Pair> near = new ArrayList<>();
            for (int j = i + 1; j < sorted.length && sorted[j].mean - sorted[i].mean <= 2; j++) {
                if (sorted[i].near(sorted[j])) {
                    near.add(new Pair(sorted[i].photo, sorted[j].photo));
                }
            }
            return near.stream();
        }).toList();
    }
}
