package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm_fundamentals.shared.Redact;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * One place that decides which failure becomes which HTTP status, so controllers and services stay free of try/catch.
 *
 * <ul>
 *   <li>{@link IllegalArgumentException} (our validation) and an unreadable JSON body: 400.</li>
 *   <li>Framework errors that already carry a status (404, 405...): left as they are.</li>
 *   <li>Anything else (provider 401, rate limit, rejected parameter...): 502 with a cleaned message, never a stack trace.</li>
 * </ul>
 */
@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class})
    ResponseEntity<Map<String, String>> badInput(RuntimeException e) {
        String msg = e instanceof HttpMessageNotReadableException ? "The request body is not valid JSON for this endpoint." : Redact.message(e);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", msg));
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<?> upstream(RuntimeException e) {
        if (e instanceof ErrorResponse er) return ResponseEntity.status(er.getStatusCode()).body(er.getBody());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", Redact.message(e)));
    }
}
