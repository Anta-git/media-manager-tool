package tools.anta.photos.search;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A search as a SQL condition on {@code photos p}. Text from the user only ever becomes a parameter, never SQL.
 */
public record SqlFilter(String sql, List<Object> params) {

    public static SqlFilter of(Query query) {
        List<Object> params = new ArrayList<>();
        String sql = write(query, params);
        return new SqlFilter(sql, params);
    }

    private static String write(Query query, List<Object> params) {
        return switch (query) {
            case Query.All(var parts) -> parts.isEmpty() ? "true" : join(parts, " AND ", params);
            case Query.Any(var parts) -> join(parts, " OR ", params);
            // An unknown value is NULL, and NOT NULL is still NULL. "Not wide" should include unknown widths.
            case Query.Not(var inner) -> "NOT coalesce(" + write(inner, params) + ", false)";
            case Query.Word(var text) -> {
                params.add(text);
                params.add(text);
                yield "(" + hasTag("= ?") + " OR strpos(lower(p.name), ?) > 0)";
            }
            case Query.Compare compare -> compare(compare, params);
        };
    }

    private static String join(List<Query> parts, String word, List<Object> params) {
        return parts.stream().map(p -> write(p, params)).collect(Collectors.joining(word, "(", ")"));
    }

    private static String compare(Query.Compare c, List<Object> params) {
        boolean number = c.field().kind == Field.Kind.NUMBER;
        for (String value : c.values()) {
            params.add(number ? SearchParser.number(value) : value);
        }
        String list = "IN (" + String.join(", ", Collections.nCopies(c.values().size(), "?")) + ")";
        if (c.field().kind == Field.Kind.TAG) {
            return (c.op() == Query.Op.IS_NOT ? "NOT " : "") + hasTag(list);
        }
        String value = number ? "(" + c.field().sql + ")" : "lower(" + c.field().sql + ")";
        return switch (c.op()) {
            case IS -> value + " " + list;
            case IS_NOT -> "NOT coalesce(" + value + " " + list + ", false)";
            case CONTAINS -> c.values().stream().map(v -> "strpos(" + value + ", ?) > 0")
                    .collect(Collectors.joining(" OR ", "(", ")"));
            case LESS -> value + " < ?";
            case LESS_OR_EQUAL -> value + " <= ?";
            case GREATER -> value + " > ?";
            case GREATER_OR_EQUAL -> value + " >= ?";
        };
    }

    private static String hasTag(String test) {
        return "EXISTS (SELECT 1 FROM photo_tags pt JOIN tags t ON t.id = pt.tag_id WHERE pt.photo_id = p.id AND t.name "
                + test + ")";
    }
}
