package io.github.tarka1939.mysite;

/**
 * Thrown when the guest helper got no usable answer. Caught centrally by
 * {@link GlobalExceptionHandler} and translated to a 503 ProblemDetail. The reason is logged where
 * it happened, and is not the visitor's concern.
 */
public class GuestHelperUnavailableException extends RuntimeException {

    public GuestHelperUnavailableException() {
        super("No answer could be written just now. Please try again in a moment.");
    }
}
