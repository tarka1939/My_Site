package io.github.tarka1939.mysite.curator;

/** A run that produced nothing usable. {@link #isWorthRetrying} says whether tomorrow could differ. */
class CuratorException extends RuntimeException {

    private final boolean worthRetrying;

    CuratorException(String message, boolean worthRetrying) {
        super(message);
        this.worthRetrying = worthRetrying;
    }

    boolean isWorthRetrying() {
        return worthRetrying;
    }
}
