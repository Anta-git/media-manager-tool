package tools.anta.photos.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import tools.anta.photos.search.SearchException;

@RestControllerAdvice
class SearchErrors {
    record Problem(String message, int position) {
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Problem mistake(SearchException e) {
        return new Problem(e.getMessage(), e.position);
    }
}
