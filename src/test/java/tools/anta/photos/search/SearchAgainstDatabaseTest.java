package tools.anta.photos.search;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.anta.photos.AppTest;

/**
 * Builds random searches next to the same condition written as plain Java, and checks that PostgreSQL picks the same
 * photos. This finds wrong brackets, wrong precedence and mishandled NULLs that hand-picked examples miss.
 */
class SearchAgainstDatabaseTest extends AppTest {
    private static final List<String> TAGS = List.of("cat", "dog", "night sky");
    private static final List<String> TYPES = List.of("png", "jpg");

    private record Sample(long id, String ext, Integer width, int year, boolean favorite, Set<String> tags) {
    }

    private record Case(String text, Predicate<Sample> matches) {
    }

    private final Random random = new Random(7);
    private final List<Sample> samples = new ArrayList<>();

    @BeforeEach
    void fill() {
        TAGS.forEach(t -> db.sql("INSERT INTO tags (name) VALUES (?)").param(t).update());
        for (int i = 0; i < 80; i++) {
            Integer width = random.nextInt(4) == 0 ? null : 500 * (1 + random.nextInt(4));
            String ext = pick(TYPES);
            int year = 2020 + random.nextInt(4);
            boolean favorite = random.nextBoolean();
            Set<String> tags = TAGS.stream().filter(t -> random.nextInt(3) == 0).collect(Collectors.toSet());
            long id = db.sql("INSERT INTO photos (path, folder, name, ext, size, modified_ns, width, taken, date_source, "
                            + "favorite) VALUES (?, '/x', ?, ?, 1, 1, ?, ?, 'test', ?) RETURNING id")
                    .params("/x/" + i, "file" + i, ext, width, LocalDateTime.of(year, 5, 1, 0, 0), favorite)
                    .query(Long.class).single();
            tags.forEach(t -> db.sql("INSERT INTO photo_tags SELECT ?, id, 'user' FROM tags WHERE name = ?")
                    .params(id, t).update());
            samples.add(new Sample(id, ext, width, year, favorite, tags));
        }
    }

    @Test
    void randomSearchesAgreeWithPlainJava() {
        for (int i = 0; i < 300; i++) {
            Case c = build(4);
            Set<Long> expected = samples.stream().filter(c.matches).map(Sample::id).collect(Collectors.toCollection(TreeSet::new));
            SqlFilter filter = SqlFilter.of(SearchParser.parse(c.text));
            Set<Long> found = new TreeSet<>(db.sql("SELECT p.id FROM photos p WHERE " + filter.sql())
                    .params(filter.params()).query(Long.class).list());
            assertEquals(expected, found, c.text);
        }
    }

    private Case build(int depth) {
        if (depth == 0 || random.nextInt(4) == 0) {
            return term();
        }
        Case a = build(depth - 1);
        return switch (random.nextInt(3)) {
            case 0 -> new Case((random.nextBoolean() ? "-" : "not ") + "(" + a.text + ")", a.matches.negate());
            case 1 -> {
                Case b = build(depth - 1);
                yield new Case("(" + a.text + (random.nextBoolean() ? ") (" : ") and (") + b.text + ")", a.matches.and(b.matches));
            }
            default -> {
                Case b = build(depth - 1);
                yield new Case("(" + a.text + " or " + b.text + ")", a.matches.or(b.matches));
            }
        };
    }

    private Case term() {
        String tag = pick(TAGS);
        String type = pick(TYPES);
        int width = 500 * (1 + random.nextInt(4));
        int year = 2020 + random.nextInt(4);
        return switch (random.nextInt(7)) {
            case 0 -> new Case("\"" + tag + "\"", s -> s.tags.contains(tag));
            case 1 -> new Case("tag!=\"" + tag + "\"", s -> !s.tags.contains(tag));
            case 2 -> new Case("type:" + type, s -> s.ext.equals(type));
            case 3 -> new Case("width>=" + width, s -> s.width != null && s.width >= width);
            case 4 -> new Case("width!=" + width, s -> s.width == null || s.width != width);
            case 5 -> new Case("year<" + year, s -> s.year < year);
            default -> new Case("favorite:yes", Sample::favorite);
        };
    }

    private <T> T pick(List<T> from) {
        return from.get(random.nextInt(from.size()));
    }
}
