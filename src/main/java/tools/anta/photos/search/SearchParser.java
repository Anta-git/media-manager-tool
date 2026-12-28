package tools.anta.photos.search;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.anta.photos.search.Query.Op;
import tools.anta.photos.search.Token.Kind;

/**
 * Reads searches such as {@code (cat or dog) -type:png width>=1920}. A recursive descent parser, one method per rule:
 *
 * <pre>
 * either  = both ("or" both)*
 * both    = negated (["and"] negated)*
 * negated = ("-" | "not") negated | "(" either ")" | term
 * term    = word | field operator value
 * </pre>
 */
public final class SearchParser {
    private static final Pattern COMPARISON = Pattern.compile("([a-z]+)(>=|<=|!=|[:=<>])(.*)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private final List<Token> tokens;
    private int at;

    private SearchParser(String text) {
        tokens = Token.split(text);
    }

    /** An empty search matches everything. */
    public static Query parse(String text) {
        SearchParser parser = new SearchParser(text);
        if (parser.tokens.isEmpty()) {
            return new Query.All(List.of());
        }
        Query query = parser.either();
        if (parser.peek() != null) {
            int position = parser.tokens.get(parser.at).position();
            throw new SearchException("Unexpected ) at character " + (position + 1), position);
        }
        return query;
    }

    private Kind peek() {
        return at < tokens.size() ? tokens.get(at).kind() : null;
    }

    private Query either() {
        List<Query> parts = new ArrayList<>(List.of(both()));
        while (peek() == Kind.OR) {
            at++;
            parts.add(both());
        }
        return parts.size() == 1 ? parts.getFirst() : new Query.Any(parts);
    }

    private Query both() {
        List<Query> parts = new ArrayList<>(List.of(negated()));
        while (peek() != null && peek() != Kind.OR && peek() != Kind.CLOSE) {
            if (peek() == Kind.AND) {
                at++;
            }
            parts.add(negated());
        }
        return parts.size() == 1 ? parts.getFirst() : new Query.All(parts);
    }

    private Query negated() {
        if (peek() == Kind.MINUS || peek() == Kind.NOT) {
            at++;
            return new Query.Not(negated());
        }
        return peek() == Kind.OPEN ? group() : term();
    }

    private Query group() {
        int open = tokens.get(at++).position();
        Query query = either();
        if (peek() != Kind.CLOSE) {
            throw new SearchException("The ( at character " + (open + 1) + " is never closed", open);
        }
        at++;
        return query;
    }

    private Query term() {
        if (peek() != Kind.WORD && peek() != Kind.QUOTED) {
            int position = peek() == null ? -1 : tokens.get(at).position();
            throw new SearchException("Something is missing " + (position < 0 ? "at the end" : "at character " + (position + 1))
                    + ". Expected a word, or a field such as year:2023", position);
        }
        Token token = tokens.get(at++);
        Matcher match = COMPARISON.matcher(token.text());
        if (token.kind() == Kind.WORD && match.matches()) {
            Optional<Field> field = Field.named(match.group(1).toLowerCase(Locale.ROOT));
            if (field.isPresent()) {
                return compare(field.get(), match.group(1), match.group(2), match.group(3), token.position());
            }
            if (!match.group(2).equals(":")) { // with a colon it can still be an ordinary word, such as 3:2
                throw new SearchException("Unknown field: " + match.group(1)
                        + ". Try year, month, width, height, size, type, name, folder, camera or tag", token.position());
            }
        }
        return new Query.Word(normalize(token.text()));
    }

    private static Query compare(Field field, String typed, String symbol, String text, int position) {
        Op op = switch (symbol) {
            case ":" -> field.kind == Field.Kind.PARTIAL ? Op.CONTAINS : Op.IS;
            case "!=" -> Op.IS_NOT;
            case "<" -> Op.LESS;
            case "<=" -> Op.LESS_OR_EQUAL;
            case ">" -> Op.GREATER;
            case ">=" -> Op.GREATER_OR_EQUAL;
            default -> Op.IS;
        };
        List<String> values = Arrays.stream(text.split(",")).map(SearchParser::normalize).filter(v -> !v.isEmpty()).toList();
        if (values.isEmpty()) {
            throw new SearchException(typed + " needs a value, such as " + typed + symbol
                    + (field.kind == Field.Kind.NUMBER ? "2000" : "beach"), position);
        }
        if (field.kind == Field.Kind.NUMBER) {
            for (String value : values) {
                // A short plain number: no exponents, which could expand to something huge.
                if (!value.matches("-?\\d{1,12}(\\.\\d{1,6})?")) {
                    throw new SearchException(typed + " needs a number, not " + value, position);
                }
            }
            if (op.ordered() && values.size() > 1) {
                throw new SearchException(typed + symbol + " takes one number", position);
            }
        } else if (op.ordered()) {
            throw new SearchException(symbol + " only works with numbers, and " + typed + " is text", position);
        }
        return new Query.Compare(field, op, values);
    }

    /** Tags are stored this way too, so searches ignore case and extra spaces. */
    public static String normalize(String text) {
        return text.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    static BigDecimal number(String value) {
        return new BigDecimal(value);
    }
}
