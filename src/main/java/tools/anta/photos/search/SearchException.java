package tools.anta.photos.search;

/** A mistake in a search, worded for the person who typed it. */
public class SearchException extends RuntimeException {
    /** Where the mistake is, counted from 0, or -1 for the end of the text. */
    public final int position;

    SearchException(String message, int position) {
        super(message);
        this.position = position;
    }
}
