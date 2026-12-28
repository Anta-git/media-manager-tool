package tools.anta.photos.search;

import java.util.List;

/** A parsed search. */
public sealed interface Query {
    record All(List<Query> parts) implements Query {
    }

    record Any(List<Query> parts) implements Query {
    }

    record Not(Query query) implements Query {
    }

    /** A bare word: a tag, or part of a file name. */
    record Word(String text) implements Query {
    }

    /** A comparison such as {@code width>=1920}. Several values mean any of them. */
    record Compare(Field field, Op op, List<String> values) implements Query {
    }

    enum Op {
        IS, IS_NOT, CONTAINS, LESS, LESS_OR_EQUAL, GREATER, GREATER_OR_EQUAL;

        boolean ordered() {
            return ordinal() >= LESS.ordinal();
        }
    }
}
