package tools.anta.photos.search;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Everything a search can compare, and where it lives in the database. */
public enum Field {
    TAG(Kind.TAG, null, "tag"),
    NAME(Kind.PARTIAL, "p.name", "name", "file"),
    FOLDER(Kind.PARTIAL, "p.folder", "folder"),
    CAMERA(Kind.PARTIAL, "p.camera", "camera"),
    EXT(Kind.TEXT, "p.ext", "ext", "type"),
    ORIENTATION(Kind.TEXT, "CASE WHEN p.width > p.height * 1.05 THEN 'landscape' "
            + "WHEN p.height > p.width * 1.05 THEN 'portrait' WHEN p.width IS NOT NULL THEN 'square' END", "orientation"),
    FAVORITE(Kind.TEXT, "CASE WHEN p.favorite THEN 'yes' ELSE 'no' END", "favorite", "fav"),
    YEAR(Kind.NUMBER, "extract(year FROM p.taken)", "year"),
    MONTH(Kind.NUMBER, "extract(month FROM p.taken)", "month"),
    WIDTH(Kind.NUMBER, "p.width", "width"),
    HEIGHT(Kind.NUMBER, "p.height", "height"),
    SIZE(Kind.NUMBER, "p.size / 1048576.0", "size");

    enum Kind { TAG, TEXT, PARTIAL, NUMBER }

    final Kind kind;
    final String sql;
    final List<String> names;

    Field(Kind kind, String sql, String... names) {
        this.kind = kind;
        this.sql = sql;
        this.names = List.of(names);
    }

    static Optional<Field> named(String name) {
        return Arrays.stream(values()).filter(f -> f.names.contains(name)).findFirst();
    }
}
