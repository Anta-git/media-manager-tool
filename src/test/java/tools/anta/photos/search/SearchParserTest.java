package tools.anta.photos.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.anta.photos.search.Query.All;
import tools.anta.photos.search.Query.Any;
import tools.anta.photos.search.Query.Compare;
import tools.anta.photos.search.Query.Not;
import tools.anta.photos.search.Query.Op;
import tools.anta.photos.search.Query.Word;

class SearchParserTest {
    private static final Query CAT = new Word("cat"), DOG = new Word("dog"), OWL = new Word("owl");

    @Test
    void andBindsTighterThanOr() {
        assertEquals(new Any(List.of(CAT, new All(List.of(DOG, OWL)))), SearchParser.parse("cat or dog owl"));
        assertEquals(new All(List.of(new Any(List.of(CAT, DOG)), OWL)), SearchParser.parse("(cat OR dog) and owl"));
    }

    @Test
    void minusAndNotMeanTheSame() {
        assertEquals(new All(List.of(CAT, new Not(DOG))), SearchParser.parse("cat -dog"));
        assertEquals(SearchParser.parse("cat -(dog or owl)"), SearchParser.parse("cat not (dog or owl)"));
    }

    @Test
    void wordsKeepTheirPunctuation() {
        assertEquals(new Word("mercury_(planet)"), SearchParser.parse("mercury_(planet)"));
        assertEquals(new Word("night sky"), SearchParser.parse("\"Night  Sky\""));
        assertEquals(new Word("or"), SearchParser.parse("\"or\""));
        assertEquals(new Word("3:2"), SearchParser.parse("3:2"));
        assertEquals(new Word("black-and-white"), SearchParser.parse("black-and-white"));
    }

    @Test
    void comparisons() {
        assertEquals(new Compare(Field.WIDTH, Op.GREATER_OR_EQUAL, List.of("1920")), SearchParser.parse("width>=1920"));
        assertEquals(new Compare(Field.EXT, Op.IS, List.of("png", "gif")), SearchParser.parse("type:PNG,gif"));
        assertEquals(new Compare(Field.FOLDER, Op.CONTAINS, List.of("my trip")), SearchParser.parse("folder:\"My Trip\""));
    }

    @Test
    void emptySearchMatchesEverything() {
        assertEquals(new All(List.of()), SearchParser.parse("  "));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "(cat           | The ( at character 1 is never closed | 0",
        "cat)           | Unexpected ) at character 4          | 3",
        "cat or         | Something is missing at the end      | -1",
        "cat or or dog  | Something is missing at character 8  | 7",
        "\"cat          | The quote at character 1             | 0",
        "colour>5       | Unknown field: colour                | 0",
        "width>=wide    | width needs a number, not wide       | 0",
        "width>1e999999 | width needs a number                 | 0",
        "name>5         | > only works with numbers            | 0",
        "cat year:      | year needs a value                   | 4",
    })
    void mistakesAreExplained(String text, String message, int position) {
        SearchException e = assertThrows(SearchException.class, () -> SearchParser.parse(text));
        assertEquals(message, e.getMessage().substring(0, Math.min(message.length(), e.getMessage().length())));
        assertEquals(position, e.position);
    }

    @Test
    void absurdSearchesAreRefused() {
        assertThrows(SearchException.class, () -> SearchParser.parse("(".repeat(100_000)));
        assertThrows(SearchException.class, () -> SearchParser.parse("-".repeat(100_000) + "cat"));
    }
}
