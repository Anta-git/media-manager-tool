package tools.anta.photos.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

record Token(Kind kind, String text, int position) {
    enum Kind { OPEN, CLOSE, MINUS, AND, OR, NOT, WORD, QUOTED }

    private static final int MAX_TOKENS = 200;

    static List<Token> split(String text) {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (tokens.size() == MAX_TOKENS) {
                throw new SearchException("That search is too long", i);
            }
            if (c == '(') {
                tokens.add(new Token(Kind.OPEN, "(", i++));
            } else if (c == ')') {
                tokens.add(new Token(Kind.CLOSE, ")", i++));
            } else if (c == '-' && i + 1 < text.length() && !Character.isWhitespace(text.charAt(i + 1))) {
                tokens.add(new Token(Kind.MINUS, "-", i++));
            } else {
                i = word(text, i, tokens);
            }
        }
        return tokens;
    }

    /** Reads one word and returns where it ends. */
    private static int word(String text, int start, List<Token> tokens) {
        StringBuilder word = new StringBuilder();
        int depth = 0;
        int i = start;
        while (i < text.length() && !Character.isWhitespace(text.charAt(i))) {
            char c = text.charAt(i);
            if (c == '"') {
                int end = text.indexOf('"', i + 1);
                if (end < 0) {
                    throw new SearchException("The quote at character " + (i + 1) + " is never closed", i);
                }
                word.append(text, i + 1, end);
                i = end + 1;
                continue;
            }
            // Brackets that open inside a word belong to it, as in mercury_(planet).
            if (c == ')' && depth == 0) {
                break;
            }
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            word.append(c);
            i++;
        }
        Kind kind = text.charAt(start) == '"' ? Kind.QUOTED : switch (word.toString().toLowerCase(Locale.ROOT)) {
            case "and" -> Kind.AND;
            case "or" -> Kind.OR;
            case "not" -> Kind.NOT;
            default -> Kind.WORD;
        };
        tokens.add(new Token(kind, word.toString(), start));
        return i;
    }
}
